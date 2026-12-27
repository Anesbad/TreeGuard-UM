import { covers } from "./reports.mjs";

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const messages = {
  NOT_FOUND: "That item is no longer available.",
  ADMIN_REQUIRED: "An active admin account is required.",
  AREA_LIMIT: "You can save up to three parking areas.",
  RATE_LIMIT: "Too many requests. Please try again later.",
  BROADCAST_LIMIT: "Wait 30 minutes between campus broadcasts.",
  LAST_ADMIN: "Assign another admin before deleting your account.",
  IDEMPOTENCY_CONFLICT: "This request ID was already used.",
  INVALID_INPUT: "Check the location and required fields.",
  SIGN_IN_REQUIRED: "Sign in again to continue.",
  SERVER_ERROR: "Service temporarily unavailable. Try again.",
};
const headers = { "Cache-Control": "no-store" };
function fail(status, code) {
  return Response.json({ code, message: messages[code], request_id: crypto.randomUUID() }, {
    status,
    headers: status === 429 || status === 503 ? { ...headers, "Retry-After": "60" } : headers,
  });
}
async function readBody(request) {
  if (!/^application\/json\b/i.test(request.headers.get("content-type") || "")) return null;
  const reader = request.body?.getReader();
  if (!reader) return null;
  const decoder = new TextDecoder();
  let size = 0, text = "";
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    if ((size += value.length) > 4096) {
      await reader.cancel();
      return null;
    }
    text += decoder.decode(value, { stream: true });
  }
  try {
    return JSON.parse(text + decoder.decode());
  } catch {
    return null;
  }
}
export async function handleCampus(req, path, actor, rpc, boundary) {
  const method = req.method;
  const match = path.match(
    /^\/(zones|parking\/areas|devices|alerts|reports)\/([^/]+)(\/read|\/flags)?$/,
  );
  const target = match?.[2] ?? null;
  const route = method + " " + (match ? "/" + match[1] + "/id" + (match[3] || "") : path);
  const op = {
    "PUT /parking/areas/id": "area",
    "DELETE /parking/areas/id": "delete_area",
    "PUT /parking/spot": "spot",
    "DELETE /parking/spot": "delete_spot",
    "PUT /devices/id": "device",
    "DELETE /devices/id": "delete_device",
    "PATCH /me/alerts": "preferences",
    "PUT /alerts/id/read": "read",
    "POST /admin/broadcasts": "broadcast",
    "POST /reports/id/flags": "flag",
    "GET /zones": "zones",
    "GET /zones/id": "zones",
    "GET /parking": "parking",
    "GET /alerts": "alerts",
    "DELETE /me": "remove",
  }[route];
  const quota = method === "POST" && path === "/reports"
    ? "upload"
    : method === "GET" && /^\/reports\/[^/]+\/photo$/.test(path)
    ? "photo"
    : op === "zones"
    ? "zones"
    : null;
  if (!op && !quota) return null;
  if (!actor) return fail(401, "SIGN_IN_REQUIRED");
  const invalid = () => fail(422, "INVALID_INPUT");
  if (target !== null && !uuid.test(target)) return invalid();
  const ok = (data, status = 200) => Response.json(data, { status, headers });
  try {
    if (quota) await rpc("consume_quota", { actor, route_name: quota });
    if (!op) return null;
    if (op === "parking") return ok(await rpc("parking_state", { actor }));
    if (op === "remove") return ok(await rpc("remove_profile", { actor }));
    if (op === "alerts" || op === "zones") {
      const q = new URL(req.url).searchParams;
      const after_id = q.get("cursor"),
        amount = Number(q.get("limit") ?? (op === "alerts" ? 30 : target ? 10 : 100));
      if (
        (after_id !== null && !uuid.test(after_id)) || !Number.isInteger(amount) || amount < 1 ||
        amount > (op === "alerts" ? 50 : target ? 10 : 100)
      ) return invalid();
      if (op === "alerts") return ok(await rpc("alert_inbox", { actor, after_id, amount }));
      const bbox = q.has("bbox")
        ? q.get("bbox").split(",").map((x) => x.trim() ? Number(x) : NaN)
        : null;
      if (
        bbox &&
        (bbox.length !== 4 || !bbox.every(Number.isFinite) || bbox[0] >= bbox[2] || bbox[1] >= bbox[3] ||
          bbox[0] < -180 || bbox[2] > 180 || bbox[1] < -90 || bbox[3] > 90)
      ) return invalid();
      return ok(await rpc("campus_zones", { actor, target, after_id, amount, bbox }));
    }
    const body = method === "DELETE" || op === "read" ? {} : await readBody(req);
    if (!body || typeof body !== "object" || Array.isArray(body)) return invalid();
    const request_key = ["spot", "broadcast"].includes(op) ? req.headers.get("idempotency-key") : null;
    if (["spot", "broadcast"].includes(op) && !uuid.test(request_key)) return invalid();
    if (op === "flag") {
      if (!["personal_info", "unrelated", "unsafe_content"].includes(body.reason)) return invalid();
      return ok(await rpc("flag_photo", { actor, target, reason_code: body.reason }));
    }
    if (
      ["spot", "area"].includes(op) &&
      (!Number.isFinite(body.lat) || !Number.isFinite(body.lng) || !covers(boundary, body.lng, body.lat))
    ) return invalid();
    const valid = (s, max) =>
      typeof s === "string" && s.trim().length > 0 && s.length <= max && !/[\x00-\x1f]/.test(s);
    if (
      op === "area" && !valid(body.label, 40) || op === "broadcast" && !valid(body.message, 140) ||
      op === "device" && !valid(body.token, 2048) || op === "preferences" &&
        (typeof body.targeted_enabled !== "boolean" || typeof body.broadcast_enabled !== "boolean")
    ) return invalid();
    return ok(
      await rpc("campus_change", { actor, op, target, body, request_key }),
      op === "broadcast" ? 202 : 200,
    );
  } catch (e) {
    if (/^PT4\d\d$/.test(e.code) && Object.hasOwn(messages, e.message)) {
      return fail(Number(e.code.slice(2)), e.message);
    }
    return fail(503, "SERVER_ERROR");
  }
}
