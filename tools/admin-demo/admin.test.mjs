import assert from "node:assert/strict";
import test from "node:test";
import { createFixture } from "./demo.mjs";
import { adminPostgrest, handleAdmin } from "../../supabase/functions/_shared/admin.ts";

const ADMIN = "Bearer treeguard-fixture-admin";
const REPORTER = "Bearer treeguard-fixture-reporter";
const BASE = "http://127.0.0.1:8786/v1";

function windowQuery(daysBack = 7, daysForward = 1) {
    const from = new Date(Date.now() - daysBack * 86400000).toISOString();
    const to = new Date(Date.now() + daysForward * 86400000).toISOString();
    return { from, to, qs: `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}` };
}

function request(path, { method = "GET", token = ADMIN, headers = {}, body } = {}) {
    const hdrs = { ...headers };
    if (token !== null) hdrs.authorization = token;
    const init = { method, headers: hdrs };
    if (body !== undefined) {
        init.body = typeof body === "string" ? body : JSON.stringify(body);
        if (!Object.keys(hdrs).some(k => k.toLowerCase() === "content-type")) {
            hdrs["content-type"] = "application/json";
        }
    }
    return new Request(BASE + path, init);
}

async function readJson(response) {
    const text = await response.text();
    return text ? JSON.parse(text) : null;
}

function assertErrorEnvelope(body, expectedCode) {
    assert.equal(body.code, expectedCode);
    assert.equal(typeof body.message, "string");
    assert.ok(body.message.length > 0, "error message must be non-empty");
    assert.match(body.request_id, /^[0-9a-f-]{36}$/i);
}

function parseCsv(csv) {
    const rows = [];
    let row = [];
    let field = "";
    let quoted = false;
    for (let i = 0; i < csv.length; i++) {
        const ch = csv[i];
        if (quoted) {
            if (ch === '"' && csv[i + 1] === '"') {
                field += '"';
                i++;
            } else if (ch === '"') {
                quoted = false;
            } else {
                field += ch;
            }
        } else if (ch === '"') {
            quoted = true;
        } else if (ch === ",") {
            row.push(field);
            field = "";
        } else if (ch === "\r" && csv[i + 1] === "\n") {
            row.push(field);
            rows.push(row);
            row = [];
            field = "";
            i++;
        } else if (ch === "\n") {
            row.push(field);
            rows.push(row);
            row = [];
            field = "";
        } else {
            field += ch;
        }
    }
    if (field.length > 0 || row.length > 0) {
        row.push(field);
        rows.push(row);
    }
    return rows;
}

test("M6 auth & RBAC enforce active admin server-side", async () => {
    const { db, respond } = await createFixture();
    const { qs } = windowQuery();

    // Missing token -> 401
    for (const [method, path] of [
        ["GET", `/admin/reports?${qs}`],
        ["GET", `/admin/stats?${qs}`],
        ["GET", `/admin/stats.csv?${qs}`],
        ["POST", "/admin/zones/00000000-0000-4000-8000-000000000001/resolve"],
    ]) {
        const res = await respond(request(path, {
            method,
            token: null,
            headers: method === "POST" ? { "idempotency-key": crypto.randomUUID() } : {},
            body: method === "POST" ? { reason: "hazard_cleared" } : undefined,
        }));
        assert.equal(res.status, 401, `${method} ${path} should reject anonymous`);
        assert.equal(res.headers.get("cache-control"), "no-store");
        assertErrorEnvelope(await readJson(res), "SIGN_IN_REQUIRED");
    }

    // Reporter token -> 403
    for (const [method, path] of [
        ["GET", `/admin/reports?${qs}`],
        ["GET", `/admin/stats?${qs}`],
        ["GET", `/admin/stats.csv?${qs}`],
        ["POST", "/admin/reports/00000000-0000-4000-8000-000000000011/actions"],
        ["POST", "/admin/zones/00000000-0000-4000-8000-000000000001/resolve"],
    ]) {
        const res = await respond(request(path, {
            method,
            token: REPORTER,
            headers: method === "POST" ? { "idempotency-key": crypto.randomUUID() } : {},
            body: method === "POST"
                ? (path.includes("/zones/")
                    ? { reason: "hazard_cleared" }
                    : { action: "hide_photo", reason: "personal_info" })
                : undefined,
        }));
        assert.equal(res.status, 403, `${method} ${path} should reject reporter`);
        assertErrorEnvelope(await readJson(res), "ADMIN_REQUIRED");
    }

    // Revoked/disabled admin -> 403 immediately on next request
    await db.query("update treeguard.profiles set state='disabled' where uid='demo-admin'");
    const res = await respond(request(`/admin/reports?${qs}`));
    assert.equal(res.status, 403);
    assertErrorEnvelope(await readJson(res), "ADMIN_REQUIRED");

    // Non-M6 admin route falls through to router (null -> 404 in fixture)
    const fallthrough = await respond(request("/admin/unknown-route"));
    assert.equal(fallthrough.status, 404);
    await db.close();
});

test("M6 database grants block anon and authenticated from RPCs and admin_areas", async () => {
    const { db } = await createFixture();
    for (const role of ["anon", "authenticated"]) {
        await assert.rejects(
            () => db.transaction(async tx => {
                await tx.exec(`set local role ${role}`);
                await tx.query("select * from treeguard.admin_areas");
            }),
            /permission denied/i,
        );
        await assert.rejects(
            () => db.transaction(async tx => {
                await tx.exec(`set local role ${role}`);
                await tx.query("select api.m6_stats($1, now()-interval '1 day', now())", ["demo-admin"]);
            }),
            /permission denied/i,
        );
    }
    await db.close();
});

test("FR6.1 queue filters, sorts, strips private fields, and rejects bad queries", async () => {
    const { db, respond } = await createFixture();
    const { qs } = windowQuery();

    // Default newest first
    const allRes = await respond(request(`/admin/reports?${qs}`));
    assert.equal(allRes.status, 200);
    assert.equal(allRes.headers.get("cache-control"), "no-store");
    const allBody = await readJson(allRes);
    assert.equal(allBody.reports.length, 5);
    assert.equal(allBody.reports[0].id, "00000000-0000-4000-8000-000000000012");
    assert.equal(allBody.reports[4].id, "00000000-0000-4000-8000-000000000015");
    assert.equal(allBody.next, null);
    assert.deepEqual(
        allBody.areas.map(a => a.id),
        ["library", "residential", "unassigned"],
    );

    // No raw coordinates, owner_uid, or storage object_key in queue items
    for (const item of allBody.reports) {
        assert.equal("point" in item, false);
        assert.equal("lat" in item, false);
        assert.equal("lng" in item, false);
        assert.equal("owner_uid" in item, false);
        assert.equal("object_key" in item, false);
    }

    // Oldest sort
    const oldest = await readJson(await respond(request(`/admin/reports?${qs}&sort=oldest`)));
    assert.equal(oldest.reports[0].id, "00000000-0000-4000-8000-000000000015");
    assert.equal(oldest.reports[4].id, "00000000-0000-4000-8000-000000000012");

    // Category filter
    const fallen = await readJson(await respond(request(`/admin/reports?${qs}&category=fallen_tree`)));
    assert.equal(fallen.reports.length, 2);
    assert.ok(fallen.reports.every(r => r.category === "fallen_tree"));

    // Area filter
    const residential = await readJson(await respond(request(`/admin/reports?${qs}&area=residential`)));
    assert.deepEqual(
        residential.reports.map(r => r.id).sort(),
        ["00000000-0000-4000-8000-000000000013", "00000000-0000-4000-8000-000000000015"],
    );

    // Status filter: flagged
    const flagged = await readJson(await respond(request(`/admin/reports?${qs}&status=flagged`)));
    assert.deepEqual(
        flagged.reports.map(r => r.id),
        ["00000000-0000-4000-8000-000000000012", "00000000-0000-4000-8000-000000000011"],
    );
    assert.equal(flagged.reports[0].flags[0].reason, "personal_info");

    // Status filter: hidden
    const hidden = await readJson(await respond(request(`/admin/reports?${qs}&status=hidden`)));
    assert.deepEqual(hidden.reports.map(r => r.id), ["00000000-0000-4000-8000-000000000015"]);

    // Unassigned area report
    await db.query(
        `insert into treeguard.reports values
         ('00000000-0000-4000-8000-000000000099','demo-reporter','00000000-0000-4000-8000-000000000002',
          'SRID=4326;POINT(101.670 3.140)',now()-interval '2 min',now()-interval '1 min','other',null,null,null,'visible')`,
    );
    const unassigned = await readJson(await respond(request(`/admin/reports?${qs}&area=unassigned`)));
    assert.deepEqual(unassigned.reports.map(r => r.id), ["00000000-0000-4000-8000-000000000099"]);
    assert.equal(unassigned.reports[0].area, "Unassigned area");

    // Validation errors -> 422
    const tooWide = windowQuery(31, 1);
    let bad = await respond(request(`/admin/reports?${tooWide.qs}`));
    assert.equal(bad.status, 422);
    assertErrorEnvelope(await readJson(bad), "INVALID_DATE_RANGE");

    bad = await respond(request(`/admin/reports?${qs}&cursor_at=${encodeURIComponent(new Date().toISOString())}`));
    assert.equal(bad.status, 422);
    assertErrorEnvelope(await readJson(bad), "INVALID_CURSOR");

    bad = await respond(request(`/admin/reports?${qs}&category=not_real`));
    assert.equal(bad.status, 422);
    assertErrorEnvelope(await readJson(bad), "INVALID_FILTER");

    bad = await respond(request(`/admin/reports?${qs}&area=BAD-AREA`));
    assert.equal(bad.status, 422);
    assertErrorEnvelope(await readJson(bad), "INVALID_FILTER");

    await db.close();
});

test("FR6.1 cursor pagination walks >20 reports without skips or duplicates", async () => {
    const { db, respond } = await createFixture();
    const { qs } = windowQuery();

    // Add 21 more reports (total 26), including two with identical received_at to verify ID tie-break.
    const sameTs = new Date(Date.now() - 5 * 60000).toISOString();
    for (let i = 1; i <= 21; i++) {
        const id = `00000000-0000-4000-8000-0000000001${String(i).padStart(2, "0")}`;
        const ts = i <= 3 ? `'${sameTs}'::timestamptz` : `now() - interval '${i + 10} minutes'`;
        await db.query(
            `insert into treeguard.reports values
             ('${id}','demo-reporter','00000000-0000-4000-8000-000000000002',
              'SRID=4326;POINT(101.648 3.116)',${ts},${ts},'other',null,null,null,'visible')`,
        );
    }

    const page1 = await readJson(await respond(request(`/admin/reports?${qs}`)));
    assert.equal(page1.reports.length, 20);
    assert.ok(page1.next && page1.next.at && page1.next.id);

    const page2 = await readJson(await respond(request(
        `/admin/reports?${qs}&cursor_at=${encodeURIComponent(page1.next.at)}&cursor_id=${page1.next.id}`,
    )));
    assert.equal(page2.reports.length, 6);
    assert.equal(page2.next, null);

    const combined = [...page1.reports, ...page2.reports].map(r => r.id);
    assert.equal(new Set(combined).size, 26);

    await db.close();
});

test("FR6.2 dismiss_flag, hide_photo downgrade, alert cancellation, and idempotency", async () => {
    const { db, respond } = await createFixture();
    const { qs } = windowQuery();

    // Dismiss flag 0021 on report 0012
    const dismissKey = crypto.randomUUID();
    const dismissRes = await respond(request("/admin/reports/00000000-0000-4000-8000-000000000012/actions", {
        method: "POST",
        headers: { "idempotency-key": dismissKey },
        body: { action: "dismiss_flag", reason: "flag_reviewed", flag_id: "00000000-0000-4000-8000-000000000021" },
    }));
    assert.equal(dismissRes.status, 200);
    assert.deepEqual(await readJson(dismissRes), {
        changed: true,
        zone_id: "00000000-0000-4000-8000-000000000001",
        zone_state: "corroborated",
    });

    // Exact replay returns cached result without extra audit rows
    const replay = await respond(request("/admin/reports/00000000-0000-4000-8000-000000000012/actions", {
        method: "POST",
        headers: { "idempotency-key": dismissKey },
        body: { action: "dismiss_flag", reason: "flag_reviewed", flag_id: "00000000-0000-4000-8000-000000000021" },
    }));
    assert.equal(replay.status, 200);
    assert.equal((await readJson(replay)).changed, true);

    // Same key with different payload -> 409 IDEMPOTENCY_CONFLICT
    const conflict = await respond(request("/admin/reports/00000000-0000-4000-8000-000000000012/actions", {
        method: "POST",
        headers: { "idempotency-key": dismissKey },
        body: { action: "hide_photo", reason: "personal_info" },
    }));
    assert.equal(conflict.status, 409);
    assertErrorEnvelope(await readJson(conflict), "IDEMPOTENCY_CONFLICT");

    // Repeating dismiss_flag with a new key is a safe no-op
    const repeatDismiss = await readJson(await respond(request(
        "/admin/reports/00000000-0000-4000-8000-000000000012/actions",
        {
            method: "POST",
            headers: { "idempotency-key": crypto.randomUUID() },
            body: { action: "dismiss_flag", reason: "flag_reviewed", flag_id: "00000000-0000-4000-8000-000000000021" },
        },
    )));
    assert.equal(repeatDismiss.changed, false);

    // Flagged list now excludes report 0012
    const flagged = await readJson(await respond(request(`/admin/reports?${qs}&status=flagged`)));
    assert.deepEqual(flagged.reports.map(r => r.id), ["00000000-0000-4000-8000-000000000011"]);

    // Wrong report/flag pair -> 404 FLAG_NOT_FOUND
    const wrongPair = await respond(request("/admin/reports/00000000-0000-4000-8000-000000000011/actions", {
        method: "POST",
        headers: { "idempotency-key": crypto.randomUUID() },
        body: { action: "dismiss_flag", reason: "flag_reviewed", flag_id: "00000000-0000-4000-8000-000000000021" },
    }));
    assert.equal(wrongPair.status, 404);
    assertErrorEnvelope(await readJson(wrongPair), "FLAG_NOT_FOUND");

    const previewPath = "/reports/00000000-0000-4000-8000-000000000012/photo";
    assert.equal((await respond(request(previewPath, {token: REPORTER}))).status, 404);
    assert.equal((await respond(request(previewPath, {token: null}))).status, 401);
    const preview = await readJson(await respond(request(previewPath)));
    const image = await respond(new Request(preview.url));
    assert.equal(image.headers.get("content-type"), "image/jpeg");
    assert.equal(image.headers.get("cache-control"), "no-store");
    assert.ok((await image.arrayBuffer()).byteLength > 100);
    assert.equal((await respond(new Request(preview.url + "bad"))).status, 404);

    // hide_photo with explicit JSON flag_id: null downgrades zone 0001 and cancels unsent alerts
    const hidePhoto = await respond(request("/admin/reports/00000000-0000-4000-8000-000000000012/actions", {
        method: "POST",
        headers: { "idempotency-key": crypto.randomUUID() },
        body: { action: "hide_photo", reason: "personal_info", flag_id: null },
    }));
    assert.equal(hidePhoto.status, 200);
    assert.deepEqual(await readJson(hidePhoto), {
        changed: true,
        zone_id: "00000000-0000-4000-8000-000000000001",
        zone_state: "community_reported",
    });

    const eventRow = await db.query("select state from treeguard.alert_events where id='00000000-0000-4000-8000-000000000031'");
    assert.equal(eventRow.rows[0].state, "cancelled");

    const attempts = await db.query("select device_id, state from treeguard.push_attempts order by device_id");
    assert.deepEqual(attempts.rows, [
        { device_id: "00000000-0000-4000-8000-000000000033", state: "cancelled" },
        { device_id: "00000000-0000-4000-8000-000000000034", state: "sent" },
    ]);

    // Audit has exactly 2 rows (initial dismiss + hide_photo) and stores no note/coordinates
    const audits = await db.query("select action, detail from treeguard.admin_audit order by created_at");
    assert.equal(audits.rows.length, 2);
    assert.deepEqual(audits.rows.map(r => r.action), ["dismiss_flag", "hide_photo"]);
    for (const row of audits.rows) {
        assert.equal("note" in row.detail, false);
        assert.equal("point" in row.detail, false);
    }

    await db.close();
});

test("FR6.2 remove_report closes empty zone and resolve validates zone lifecycle", async () => {
    const { db, respond } = await createFixture();

    // Removing the only visible report in zone 0002 closes the zone as removed
    const removed = await readJson(await respond(request(
        "/admin/reports/00000000-0000-4000-8000-000000000013/actions",
        {
            method: "POST",
            headers: { "idempotency-key": crypto.randomUUID() },
            body: { action: "remove_report", reason: "invalid_report" },
        },
    )));
    assert.deepEqual(removed, {
        changed: true,
        zone_id: "00000000-0000-4000-8000-000000000002",
        zone_state: "removed",
    });

    // Resolve cannot be sent to /admin/reports/{id}/actions
    const wrongEndpoint = await respond(request("/admin/reports/00000000-0000-4000-8000-000000000011/actions", {
        method: "POST",
        headers: { "idempotency-key": crypto.randomUUID() },
        body: { action: "resolve", reason: "hazard_cleared" },
    }));
    assert.equal(wrongEndpoint.status, 422);
    assertErrorEnvelope(await readJson(wrongEndpoint), "INVALID_MODERATION_ACTION");

    // Resolve active zone 0001 succeeds and cancels pending targeted alerts
    const resolved = await readJson(await respond(request(
        "/admin/zones/00000000-0000-4000-8000-000000000001/resolve",
        {
            method: "POST",
            headers: { "idempotency-key": crypto.randomUUID() },
            body: { reason: "hazard_cleared" },
        },
    )));
    assert.deepEqual(resolved, {
        changed: true,
        zone_id: "00000000-0000-4000-8000-000000000001",
        zone_state: "resolved",
    });

    const eventRow = await db.query("select state from treeguard.alert_events where id='00000000-0000-4000-8000-000000000031'");
    assert.equal(eventRow.rows[0].state, "cancelled");

    // Re-resolving already-resolved zone is a no-op
    const repeatResolve = await readJson(await respond(request(
        "/admin/zones/00000000-0000-4000-8000-000000000001/resolve",
        {
            method: "POST",
            headers: { "idempotency-key": crypto.randomUUID() },
            body: { reason: "hazard_cleared" },
        },
    )));
    assert.equal(repeatResolve.changed, false);
    assert.equal(repeatResolve.zone_state, "resolved");

    // Resolving an expired zone returns 409 ZONE_ALREADY_CLOSED
    const expired = await respond(request("/admin/zones/00000000-0000-4000-8000-000000000004/resolve", {
        method: "POST",
        headers: { "idempotency-key": crypto.randomUUID() },
        body: { reason: "hazard_cleared" },
    }));
    assert.equal(expired.status, 409);
    assertErrorEnvelope(await readJson(expired), "ZONE_ALREADY_CLOSED");

    // Oversized body (>2 KiB) and wrong content-type -> 413 and 400
    const big = await respond(request("/admin/zones/00000000-0000-4000-8000-000000000001/resolve", {
        method: "POST",
        headers: { "idempotency-key": crypto.randomUUID() },
        body: JSON.stringify({ reason: "hazard_cleared", pad: "x".repeat(2200) }),
    }));
    assert.equal(big.status, 413);
    assertErrorEnvelope(await readJson(big), "ACTION_BODY_TOO_LARGE");

    const plainText = await respond(request("/admin/zones/00000000-0000-4000-8000-000000000001/resolve", {
        method: "POST",
        headers: { "idempotency-key": crypto.randomUUID(), "content-type": "text/plain" },
        body: '{"reason":"hazard_cleared"}',
    }));
    assert.equal(plainText.status, 400);
    assertErrorEnvelope(await readJson(plainText), "INVALID_ACTION_BODY");

    await db.close();
});

test("FR6.3 stats and aggregate CSV match seeded counts and neutralise formula injection", async () => {
    const { db, respond } = await createFixture();
    const { qs } = windowQuery();

    const statsRes = await respond(request(`/admin/stats?${qs}`));
    assert.equal(statsRes.status, 200);
    assert.equal(statsRes.headers.get("cache-control"), "no-store");
    const stats = await readJson(statsRes);

    assert.equal(stats.total_reports, 5);
    assert.equal(stats.resolved_count, 1);
    assert.equal(stats.expired_count, 1);
    assert.equal(stats.median_minutes, 120); // activated 1d ago, closed 22h ago = 120 min
    assert.equal(stats.buckets.reduce((sum, b) => sum + b.count, 0), 5);

    const csvRes = await respond(request(`/admin/stats.csv?${qs}`));
    assert.equal(csvRes.status, 200);
    assert.equal(csvRes.headers.get("content-type"), "text/csv; charset=utf-8");
    assert.equal(csvRes.headers.get("cache-control"), "no-store");
    assert.match(csvRes.headers.get("content-disposition"), /treeguard-admin-stats\.csv/);

    const csv = await csvRes.text();
    const rows = parseCsv(csv);
    assert.deepEqual(rows[0], [
        "from", "to", "category", "area", "status", "count",
        "resolved_zones", "expired_zones", "median_minutes",
    ]);
    assert.equal(rows[1][4], "total");
    assert.equal(rows[1][5], "5");
    assert.equal(rows[1][6], "1");
    assert.equal(rows[1][7], "1");
    assert.equal(rows[1][8], "120");
    assert.equal(rows.length, 2 + stats.buckets.length);

    // No personal data, notes, photo keys, or coordinates leaked into CSV
    assert.equal(csv.includes("demo-reporter"), false);
    assert.equal(csv.includes("fixture-11.jpg"), false);
    assert.equal(csv.includes("walkway"), false);
    assert.equal(csv.includes("101.655"), false);

    // Formula injection in area label is prefixed with single quote
    await db.query(
        `insert into treeguard.admin_areas(id,label,bounds,priority) values
         ('formula','=SUM(A1:A2)',extensions.st_makeenvelope(101.654,3.122,101.656,3.124,4326),1)`,
    );
    const injectedCsv = await (await respond(request(`/admin/stats.csv?${qs}`))).text();
    const injectedRows = parseCsv(injectedCsv);
    assert.ok(injectedRows.some(r => r[3] === "'=SUM(A1:A2)"));

    // Window with zero resolved zones yields null median_minutes
    const emptyWin = windowQuery(0.01, 0.02);
    const emptyStats = await readJson(await respond(request(`/admin/stats?${emptyWin.qs}`)));
    assert.equal(emptyStats.resolved_count, 0);
    assert.equal(emptyStats.median_minutes, null);

    await db.close();
});

test("adminPostgrest validates HTTPS config and handles non-JSON upstream errors", async () => {
    assert.throws(() => adminPostgrest("http://example.com", "key"));
    assert.throws(() => adminPostgrest("https://example.com", ""));

    const fakeFetch = async () => new Response("Bad Gateway", { status: 502 });
    const rpc = adminPostgrest("https://example.supabase.co", "service-key", fakeFetch);
    const res = await handleAdmin(
        request(`/admin/stats?${windowQuery().qs}`),
        "/admin/stats",
        "demo-admin",
        rpc,
    );
    assert.equal(res.status, 503);
    assertErrorEnvelope(await readJson(res), "ADMIN_SERVICE_UNAVAILABLE");
});

test("M6 rejects calendar overflows, lookalike media types and malformed upstream success", async () => {
    const unused = async () => { throw new Error("RPC should not be called"); };
    const invalid = new Request("https://local.invalid/admin/stats?to=2026-02-31T00:00:00Z");
    const res = await handleAdmin(invalid, "/admin/stats", "demo-admin", unused);
    assert.equal(res.status, 422);
    assertErrorEnvelope(await readJson(res), "INVALID_DATE_RANGE");
    const path = "/admin/zones/00000000-0000-4000-8000-000000000001/resolve";
    const post = new Request("https://local.invalid" + path, {
        method: "POST", body: JSON.stringify({reason: "hazard_cleared"}),
        headers: {"Idempotency-Key": crypto.randomUUID(), "Content-Type": "application/jsonp"},
    });
    const badMedia = await handleAdmin(post, path, "demo-admin", unused);
    assert.equal(badMedia.status, 400);
    assertErrorEnvelope(await readJson(badMedia), "INVALID_ACTION_BODY");
    const rpc = adminPostgrest("https://example.test", "fixture", async () => new Response("invalid"));
    const broken = await handleAdmin(request("/admin/stats"), "/admin/stats", "demo-admin", rpc);
    assert.equal(broken.status, 503);
    assert.equal(broken.headers.get("Retry-After"), "30");
    assertErrorEnvelope(await readJson(broken), "ADMIN_SERVICE_UNAVAILABLE");
});
