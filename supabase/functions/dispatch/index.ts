import { createClient } from "npm:@supabase/supabase-js@2";
import { timingSafeEqual } from "node:crypto";

const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
async function rpc(name: string, args: Record<string, unknown> = {}) {
  const { data, error } = await db.schema("api").rpc(name, args);
  if (error) throw Error(name);
  return data;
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
    return Response.json({ removed: keys.length });
  } catch {
    return Response.json({ code: "WORKER_FAILED" }, { status: 503 });
  }
});
