import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, jwtVerify } from "npm:jose@5";
import { handleCampus } from "../_shared/campus.mjs";
import polygon from "../_shared/m2-boundary.json" with { type: "json" };
import { handleAdmin } from "../_shared/admin.ts";
import { m2Routes } from "../_shared/m2-gateway.ts";

const PROJECT_ID = "treeguard-um";
const JWKS = createRemoteJWKSet(
  new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"),
);

const db = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
);

function jsonError(status: number, code: string, message: string) {
  return Response.json(
    { code, message, request_id: crypto.randomUUID() },
    { status, headers: { "cache-control": "no-store" } },
  );
}

async function callSql(name: string, args: Record<string, unknown>) {
  const { data, error } = await db.schema("api").rpc(name, args);
  if (error) {
    throw error;
  }
  return data;
}

async function gateway(req: Request) {
  const url = new URL(req.url);
  const path = url.pathname.slice(url.pathname.lastIndexOf("/v1/") + 3);

  // decide which request this is
  const isMe = req.method === "GET" && url.pathname.endsWith("/v1/me");
  const roleMatch = url.pathname.match(/\/v1\/admin\/users\/([^/]+)\/role$/);
  const isSetRole = req.method === "PUT" && roleMatch !== null;
  const isReports = path.startsWith("/reports");
  const isAdmin = path.startsWith("/admin/");

  // get bearer token
  const authHeader = req.headers.get("Authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    return jsonError(401, "MISSING_TOKEN", "Missing bearer token");
  }
  const token = authHeader.slice(7).trim();
  if (!token) {
    return jsonError(401, "MISSING_TOKEN", "Missing bearer token");
  }

  // verify firebase token signature + issuer/audience
  let payload;
  try {
    const res = await jwtVerify(token, JWKS, {
      requiredClaims: ["exp", "iat", "sub"],
      algorithms: ["RS256"],
      audience: PROJECT_ID,
      issuer: `https://securetoken.google.com/${PROJECT_ID}`,
    });
    payload = res.payload;
  } catch {
    return jsonError(401, "INVALID_TOKEN", "Invalid or expired token");
  }

  if (!payload.sub) {
    return jsonError(401, "INVALID_CLAIMS", "Missing user id");
  }

  // timestamps can't be in the future (like a birthday)
  const now = Math.floor(Date.now() / 1000);
  if (typeof payload.iat !== "number" || !Number.isFinite(payload.iat) || payload.iat > now + 60) {
    return jsonError(401, "INVALID_CLAIMS", "Token time is wrong");
  }
  if (
    typeof payload.auth_time !== "number" ||
    !Number.isFinite(payload.auth_time) ||
    payload.auth_time > now + 60
  ) {
    return jsonError(401, "INVALID_CLAIMS", "Token time is wrong");
  }

  if (payload.email_verified !== true) {
    return jsonError(403, "EMAIL_NOT_VERIFIED", "Verify your email first");
  }

  // auto-create profile if first login and fetch it
  const { data: profile, error } = await db
    .schema("api")
    .rpc("m1_me", { actor: payload.sub });

  if (error) {
    return jsonError(500, "SERVER_ERROR", "Please try again later");
  }

  // block disabled accounts even if their firebase token is still valid
  if (profile?.state !== "active" && !(path === "/me" && req.method === "DELETE")) {
    return jsonError(403, "ACCOUNT_DISABLED", "Your account is disabled");
  }

  if (path === "/me" && req.method === "DELETE" && now - payload.auth_time > 300) {
    return jsonError(401, "RECENT_SIGN_IN_REQUIRED", "Sign in again before deleting your account.");
  }
  const campus = await handleCampus(req, path, payload.sub, callSql, polygon.coordinates[0]);
  if (campus) return campus;

  if (isSetRole) {
    if (profile?.role !== "admin") {
      return jsonError(403, "ADMIN_REQUIRED", "Admin access required");
    }

    if (now - Number(payload.auth_time) > 600) {
      return jsonError(401, "RECENT_SIGN_IN_REQUIRED", "Please sign in again");
    }

    const body = await req.json().catch(() => null);
    const newRole = body?.role;
    if (newRole !== "admin" && newRole !== "reporter") {
      return jsonError(400, "INVALID_ROLE", "Role must be admin or reporter");
    }

    const { data: changed, error: roleError } = await db
      .schema("api")
      .rpc("m1_set_role", {
        actor: payload.sub,
        target: roleMatch![1],
        new_role: newRole,
      });

    if (roleError) {
      const msg = roleError.message;
      if (msg === "ADMIN_REQUIRED") {
        return jsonError(403, "ADMIN_REQUIRED", "Admin access required");
      }
      if (msg === "USER_NOT_FOUND") {
        return jsonError(404, "USER_NOT_FOUND", "User not found");
      }
      if (msg === "TARGET_DISABLED") {
        return jsonError(409, "TARGET_DISABLED", "This account is disabled");
      }
      if (msg === "LAST_ADMIN") {
        return jsonError(409, "LAST_ADMIN", "Cannot remove the last active admin");
      }
      return jsonError(500, "SERVER_ERROR", "Please try again later");
    }

    return Response.json(changed, { headers: { "cache-control": "no-store" } });
  }

  if (isReports) {
    const answer = await m2Routes(
      req,
      path,
      payload.sub,
      db,
      "report-photos",
      new URL(Deno.env.get("SUPABASE_URL")!).origin,
    );
    if (answer) {
      return answer;
    }
  }

  if (isAdmin) {
    const answer = await handleAdmin(req, path, payload.sub, callSql);
    if (answer) {
      return answer;
    }
  }

  if (!isMe) {
    return jsonError(404, "NOT_FOUND", "Not found");
  }

  return Response.json({
    uid: payload.sub,
    role: profile.role,
    targeted_enabled: profile.targeted_enabled,
    broadcast_enabled: profile.broadcast_enabled,
    unread_alerts: profile.unread_alerts,
  }, { headers: { "cache-control": "no-store" } });
}

Deno.serve(async (req) => {
  const start = Date.now();
  const res = await gateway(req).catch(() => jsonError(503, "SERVER_ERROR", "Try again later."));
  console.log(JSON.stringify({ method: req.method, status: res.status, ms: Date.now() - start }));
  return res;
});
