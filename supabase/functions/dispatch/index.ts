import { createClient } from "npm:@supabase/supabase-js@2";
import { importPKCS8, SignJWT } from "npm:jose@5";
import { timingSafeEqual } from "node:crypto";

const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
async function rpc(name: string, args: Record<string, unknown> = {}) {
  const { data, error } = await db.schema("api").rpc(name, args);
  if (error) throw Error(name);
  return data;
}
async function accessToken(account: { private_key: string; client_email: string }) {
  const endpoint = "https://oauth2.googleapis.com/token";
  const key = await importPKCS8(account.private_key, "RS256");
  const assertion = await new SignJWT({ scope: "https://www.googleapis.com/auth/firebase.messaging" })
    .setProtectedHeader({ alg: "RS256" }).setIssuedAt().setIssuer(account.client_email)
    .setAudience(endpoint).setExpirationTime("10m").sign(key);
  const result = await fetch(endpoint, {
    method: "POST",
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
    signal: AbortSignal.timeout(8000),
  });
  if (!result.ok) throw Error("FCM credentials");
  return (await result.json()).access_token;
}
async function send(lease: string, bearer: string) {
  const target = await rpc("push_target", { lease });
  let outcome = "cancelled", delay_seconds = 0;
  if (target) {
    outcome = "pending";
    try {
      const response = await fetch("https://fcm.googleapis.com/v1/projects/treeguard-um/messages:send", {
        method: "POST",
        headers: { Authorization: "Bearer " + bearer, "Content-Type": "application/json" },
        body: JSON.stringify({
          message: {
            token: target.token,
            android: { ttl: "60s" },
            data: { alert_id: target.alert_id, uid: target.uid },
          },
        }),
        signal: AbortSignal.timeout(8000),
      });
      if (response.ok) outcome = "sent";
      else {
        const retry = response.headers.get("retry-after");
        delay_seconds = retry
          ? Math.max(0, Number(retry) || Math.ceil((Date.parse(retry) - Date.now()) / 1000) || 60)
          : 60;
        const body = await response.json();
        if (body.error?.details?.some((d: { errorCode: string }) => d.errorCode === "UNREGISTERED")) {
          outcome = "invalid";
        } else if (response.status === 400) outcome = "dead";
      }
    } catch { /* Lease retry is bounded by the original send deadline. */ }
  }
  await rpc("finish_push", { lease, outcome, registration: target?.token ?? null, delay_seconds });
}
Deno.serve(async (req) => {
  const secret = Deno.env.get("DISPATCH_SECRET");
  const encode = new TextEncoder();
  const supplied = encode.encode(req.headers.get("authorization") ?? "");
  const expected = encode.encode("Bearer " + secret);
  if (
    !secret || req.method !== "POST" || supplied.length !== expected.length ||
    !timingSafeEqual(supplied, expected)
  ) {
    return new Response(null, { status: 401 });
  }
  try {
    const keys = await rpc("sweep_media", { deleted: [] });
    if (keys.length) {
      const { error } = await db.storage.from("report-photos").remove(keys);
      if (error) throw Error("Storage cleanup");
      await rpc("sweep_media", { deleted: keys });
    }
    const leases: string[] = await rpc("claim_push");
    if (leases.length) {
      const bearer = await accessToken(JSON.parse(Deno.env.get("FCM_SERVICE_ACCOUNT")!));
      for (let i = 0; i < leases.length; i += 5) {
        await Promise.all(leases.slice(i, i + 5).map((l) => send(l, bearer)));
      }
    }
    return Response.json({ claimed: leases.length, removed: keys.length });
  } catch {
    return Response.json({ code: "WORKER_FAILED" }, { status: 503 });
  }
});
