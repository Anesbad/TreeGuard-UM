type RpcArgs = Record<string, unknown>;
export type AdminRpc = (name: string, args: RpcArgs) => Promise<unknown>;

const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const categories = new Set(["leaning_tree", "broken_branch", "fallen_tree", "blocked_road", "other"]);
const statuses = new Set(["visible", "hidden", "removed", "flagged"]);
const dateTime = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,6})?(?:Z|[+-]\d{2}:\d{2})$/;
const timeLimit = 30 * 86400000;

class InvalidInput extends Error {}

function identifier(value: unknown): string {
    if (typeof value !== "string" || !uuid.test(value)) throw new InvalidInput("INVALID_ID");
    return value.toLowerCase();
}

function date(value: unknown): string {
    if (typeof value !== "string" || !dateTime.test(value) || !Number.isFinite(Date.parse(value))) {
        throw new InvalidInput("INVALID_DATE_RANGE");
    }
    // Date.parse normalizes impossible dates such as 31 February.
    const day = new Date(value.slice(0, 10) + "T00:00:00Z");
    if (!Number.isFinite(day.getTime()) || day.toISOString().slice(0, 10) !== value.slice(0, 10)
        || Number(value.slice(11, 13)) > 23) throw new InvalidInput("INVALID_DATE_RANGE");
    // Keep full database precision in queue cursors.
    return value;
}

function windowFor(params: URLSearchParams): { from: string; to: string } {
    const to = date(params.get("to") ?? new Date().toISOString());
    const from = date(params.get("from") ?? new Date(Date.parse(to) - 7 * 86400000).toISOString());
    const duration = Date.parse(to) - Date.parse(from);
    if (duration <= 0 || duration > timeLimit) throw new InvalidInput("INVALID_DATE_RANGE");
    return { from, to };
}

function optionalChoice(value: string | null, choices: Set<string>): string | null {
    if (value !== null && !choices.has(value)) throw new InvalidInput("INVALID_FILTER");
    return value;
}

const errorMessages: Record<string, string> = {
    SIGN_IN_REQUIRED: "Sign in with a verified account to access admin tools.",
    ADMIN_REQUIRED: "An active admin account is required for this action.",
    INVALID_ID: "A valid UUID identifier is required.",
    INVALID_DATE_RANGE: "Provide a valid ISO timestamp range of at most 30 days.",
    INVALID_FILTER: "One or more filter values are not supported.",
    INVALID_CURSOR: "Provide both cursor_at and cursor_id together.",
    INVALID_ACTION_BODY: "Send a valid JSON object with Content-Type: application/json.",
    ACTION_BODY_TOO_LARGE: "Request body exceeds the 2 KiB limit.",
    INVALID_MODERATION_ACTION: "Moderation action, reason, or flag ID combination is invalid.",
    REPORT_NOT_FOUND: "The requested report could not be found.",
    ZONE_NOT_FOUND: "The requested zone could not be found.",
    FLAG_NOT_FOUND: "The requested flag could not be found for this report.",
    ZONE_ALREADY_CLOSED: "This zone is already closed or expired.",
    IDEMPOTENCY_CONFLICT: "This Idempotency-Key was already used with different parameters.",
    ADMIN_SERVICE_UNAVAILABLE: "Admin service is temporarily unavailable.",
};

function json(status: number, payload: unknown): Response {
    return Response.json(payload, {status, headers: {"cache-control": "no-store"}});
}

function errorResponse(status: number, code: string, requestId: string): Response {
    const message = errorMessages[code] ?? "Request could not be completed.";
    const response = json(status, {code, message, request_id: requestId});
    if (status === 503) response.headers.set("Retry-After", "30");
    return response;
}

function spreadsheetField(value: unknown): string {
    let text = value == null ? "" : String(value);
    if (/^[\s\uFEFF]*[=+@-]|^[\t\r\n]/u.test(text)) text = "'" + text;
    return '"' + text.replaceAll('"', '""') + '"';
}

type Bucket = {category: string; area: string; status: string; count: number};
type Metrics = {from: string; to: string; total_reports: number; resolved_count: number;
    expired_count: number; median_minutes: number | null; buckets: Bucket[]};

function asCsv(metrics: Metrics): string {
    const rows: unknown[][] = [
        ["from", "to", "category", "area", "status", "count", "resolved_zones", "expired_zones", "median_minutes"],
        [metrics.from, metrics.to, "", "", "total", metrics.total_reports,
            metrics.resolved_count, metrics.expired_count, metrics.median_minutes],
        ...metrics.buckets.map(b => [metrics.from, metrics.to, b.category, b.area, b.status, b.count, "", "", ""]),
    ];
    return rows.map(row => row.map(spreadsheetField).join(",")).join("\r\n") + "\r\n";
}

async function actionBody(request: Request): Promise<Record<string, unknown>> {
    const contentType = request.headers.get("content-type")?.toLowerCase() ?? "";
    if (!request.body || contentType.split(";", 1)[0].trim() !== "application/json") {
        throw new InvalidInput("INVALID_ACTION_BODY");
    }
    const reader = request.body.getReader();
    const decoder = new TextDecoder("utf-8", {fatal: true});
    let input = "";
    let size = 0;
    try {
        for (;;) {
            const {done, value} = await reader.read();
            if (done) break;
            size += value.byteLength;
            if (size > 2048) {
                await reader.cancel();
                throw new InvalidInput("ACTION_BODY_TOO_LARGE");
            }
            input += decoder.decode(value, {stream: true});
        }
        input += decoder.decode();
        const body = JSON.parse(input);
        if (body === null || typeof body !== "object" || Array.isArray(body)) {
            throw new InvalidInput("INVALID_ACTION_BODY");
        }
        return body;
    } catch (error) {
        if (error instanceof InvalidInput) throw error;
        throw new InvalidInput("INVALID_ACTION_BODY");
    } finally {
        reader.releaseLock();
    }
}

// Call only after the shared gateway has verified Firebase identity and email ownership.
// The verified UID is passed separately from the request. Every RPC rechecks the active admin role.
export async function handleAdmin(request: Request, path: string, verifiedUid: string | null,
    rpc: AdminRpc): Promise<Response | null> {
    if (!path.startsWith("/admin/")) return null;
    const requestId = crypto.randomUUID();
    if (!verifiedUid) return errorResponse(401, "SIGN_IN_REQUIRED", requestId);

    try {
        const params = new URL(request.url).searchParams;
        if (request.method === "GET" && path === "/admin/reports") {
            const range = windowFor(params);
            const area = params.get("area");
            if (area !== null && !/^[a-z][a-z0-9_]{0,31}$/.test(area)) throw new InvalidInput("INVALID_FILTER");
            const cursorAt = params.get("cursor_at");
            const cursorId = params.get("cursor_id");
            if ((cursorAt === null) !== (cursorId === null)) throw new InvalidInput("INVALID_CURSOR");
            return json(200, await rpc("m6_queue", {
                actor: verifiedUid,
                filters: {
                    ...range, area,
                    status: optionalChoice(params.get("status"), statuses),
                    category: optionalChoice(params.get("category"), categories),
                    sort: optionalChoice(params.get("sort"), new Set(["oldest", "newest"])),
                    cursor_at: cursorAt === null ? null : date(cursorAt),
                    cursor_id: cursorId === null ? null : identifier(cursorId),
                },
            }));
        }
        if (request.method === "GET" && ["/admin/stats", "/admin/stats.csv"].includes(path)) {
            const range = windowFor(params);
            const stats = await rpc("m6_stats", {actor: verifiedUid, starting: range.from, ending: range.to}) as Metrics;
            if (path.endsWith(".csv")) {
                return new Response(asCsv(stats), {headers: {
                    "content-type": "text/csv; charset=utf-8", "cache-control": "no-store",
                    "content-disposition": 'attachment; filename="treeguard-admin-stats.csv"',
                }});
            }
            return json(200, stats);
        }
        const report = path.match(/^\/admin\/reports\/([^/]+)\/actions$/);
        const zone = path.match(/^\/admin\/zones\/([^/]+)\/resolve$/);
        if (request.method === "POST" && (report || zone)) {
            const key = identifier(request.headers.get("idempotency-key"));
            const body = await actionBody(request);
            const action = zone ? "resolve" : body.action;
            if ((report && action === "resolve") || typeof action !== "string"
                || typeof body.reason !== "string" || action.length > 30 || body.reason.length > 30) {
                throw new InvalidInput("INVALID_MODERATION_ACTION");
            }
            const result = await rpc("m6_moderate", {
                actor: verifiedUid, target: identifier((report ?? zone)![1]),
                action, reason: body.reason, request_key: key,
                flag: body.flag_id === undefined || body.flag_id === null ? null : identifier(body.flag_id),
            });
            return json(200, result);
        }
        // The common router can handle M1 role delegation and M5 broadcast.
        return null;
    } catch (error) {
        if (error instanceof InvalidInput) {
            const status = error.message === "ACTION_BODY_TOO_LARGE" ? 413
                : error.message === "INVALID_ACTION_BODY" ? 400 : 422;
            return errorResponse(status, error.message, requestId);
        }
        const failure = (error ?? {}) as {code?: string; message?: string};
        if (failure.code && ["PT403", "PT404", "PT409", "PT422"].includes(failure.code)
            && failure.message && /^[A-Z_]+$/.test(failure.message)) {
            return errorResponse(Number(failure.code.slice(2)), failure.message, requestId);
        }
        console.error(JSON.stringify({request_id: requestId, component: "m6", error_code: failure.code ?? "UNKNOWN"}));
        return errorResponse(503, "ADMIN_SERVICE_UNAVAILABLE", requestId);
    }
}

// Keep this adapter on the Edge runtime with a server-only service_role JWT.
export function adminPostgrest(projectUrl: string, serviceRole: string, fetcher = fetch): AdminRpc {
    const endpoint = new URL("/rest/v1/rpc/", projectUrl);
    if (endpoint.protocol !== "https:" || !serviceRole) throw new Error("Invalid admin RPC configuration");
    return async (name, args) => {
        if (!["m6_queue", "m6_stats", "m6_moderate"].includes(name)) throw new Error("Unknown M6 RPC");
        const result = await fetcher(new URL(name, endpoint), {
            method: "POST",
            headers: {apikey: serviceRole, Authorization: "Bearer " + serviceRole,
                "Content-Type": "application/json", "Content-Profile": "api"},
            body: JSON.stringify(args),
            redirect: "error",
            signal: AbortSignal.timeout(12000),
        });
        const data = await result.json().catch(() => null);
        if (!data || typeof data !== "object" || Array.isArray(data)) throw new Error("Invalid RPC response");
        if (!result.ok) throw data;
        return data;
    };
}
