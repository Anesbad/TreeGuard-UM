import { createRemoteJWKSet, jwtVerify } from "npm:jose@5";

const PROJECT_ID = "treeguard-um";
const JWKS = createRemoteJWKSet(
  new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"),
);

function jsonError(status: number, code: string, message: string) {
  return Response.json(
    { code, message, request_id: crypto.randomUUID() },
    { status, headers: { "cache-control": "no-store" } },
  );
}

Deno.serve(async (req) => {
  const url = new URL(req.url);

  // Only handle GET /v1/me
  if (req.method !== "GET" || !url.pathname.endsWith("/v1/me")) {
    return jsonError(404, "NOT_FOUND", "Not found");
  }

  // Grab bearer token from header
  const authHeader = req.headers.get("Authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    return jsonError(401, "MISSING_TOKEN", "Missing bearer token");
  }
  const token = authHeader.slice(7).trim();
  if (!token) {
    return jsonError(401, "MISSING_TOKEN", "Missing bearer token");
  }

  // Verify Firebase ID token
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

  // Both timestamps must already have happened (like a birthday in the past)
  const now = Math.floor(Date.now() / 1000);

  // iat = when the token was issued
  if (typeof payload.iat !== "number" || !Number.isFinite(payload.iat) || payload.iat > now) {
    return jsonError(401, "INVALID_CLAIMS", "Token time is wrong");
  }

  // auth_time = when the user last signed in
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

  return Response.json({ uid: payload.sub });
});