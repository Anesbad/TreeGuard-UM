import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, jwtVerify } from "npm:jose@5";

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

Deno.serve(async (req) => {
  const url = new URL(req.url);

  // only support GET /v1/me for now
  if (req.method !== "GET" || !url.pathname.endsWith("/v1/me")) {
    return jsonError(404, "NOT_FOUND", "Not found");
  }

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
  if (typeof payload.iat !== "number" || !Number.isFinite(payload.iat) || payload.iat > now) {
    return jsonError(401, "INVALID_CLAIMS", "Token time is wrong");
  }
  if (
    typeof payload.auth_time !== "number" ||
    !Number.isFinite(payload.auth_time) ||
    payload.auth_time > now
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
  if (profile?.state !== "active") {
    return jsonError(403, "ACCOUNT_DISABLED", "Your account is disabled");
  }

  return Response.json({
    uid: payload.sub,
    role: profile.role,
    targeted_enabled: profile.targeted_enabled,
    broadcast_enabled: profile.broadcast_enabled,
  }, { headers: { "cache-control": "no-store" } });
});