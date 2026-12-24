import { readFile } from "node:fs/promises";
import { createServer } from "node:http";
import { Readable } from "node:stream";
import { pathToFileURL } from "node:url";
import { PGlite } from "@electric-sql/pglite";
import { postgis } from "@electric-sql/pglite-postgis";
import { handleAdmin } from "../../supabase/functions/_shared/admin.ts";

export async function createFixture() {
    const db = new PGlite({extensions: {postgis}});
    for (const path of ["schema.sql", "../../supabase/admin/install.sql", "seed.sql"]) {
        await db.exec(await readFile(new URL(path, import.meta.url), "utf8"));
    }
    // One WASM database connection. Protect the role-scoped fixture transaction from interleaving.
    const calls = {
        m6_queue: ["actor", "filters"],
        m6_stats: ["actor", "starting", "ending"],
        m6_moderate: ["actor", "target", "action", "reason", "request_key", "flag"],
    };
    const rpc = (name, args) => db.transaction(async tx => {
        if (!Object.hasOwn(calls, name)) throw new Error("Unexpected fixture RPC");
        await tx.exec("set local role service_role");
        const keys = calls[name];
        const params = keys.map(k => k === "filters" ? JSON.stringify(args[k]) : args[k]);
        const placeholders = keys.map((_, i) => "$" + (i + 1)).join(",");
        const reply = await tx.query("select api." + name + "(" + placeholders + ") as result", params);
        return reply.rows[0].result;
    });
    const tickets = new Map();
    async function respond(request) {
        const pathname = new URL(request.url).pathname;
        if (!pathname.startsWith("/v1/")) return Response.json({code:"NOT_FOUND"}, {status:404});
        const path = pathname.slice(3);
        const uid = {
            "Bearer treeguard-fixture-admin": "demo-admin",
            "Bearer treeguard-fixture-reporter": "demo-reporter",
        }[request.headers.get("authorization")] ?? null;
        if (path === "/me" && uid) {
            const result = await db.query("select uid, role from treeguard.profiles where uid=$1 and state='active'", [uid]);
            if (result.rows.length) return Response.json(result.rows[0]);
        }
        if (path === "/me") return Response.json({code:"SIGN_IN_REQUIRED"}, {status:401});
        // This local-only sample simulates a short-lived storage URL without real user media.
        if (path.startsWith("/fixture-photo/") && request.method === "GET") {
            const ticket = path.slice("/fixture-photo/".length);
            if ((tickets.get(ticket) ?? 0) <= Date.now()) return new Response(null, {status:404});
            const picture = await readFile(new URL("./sample.jpg", import.meta.url));
            return new Response(picture, {headers: {"content-type":"image/jpeg","cache-control":"no-store"}});
        }
        const photo = path.match(/^\/reports\/([a-f0-9-]{36})\/photo$/i);
        if (photo && request.method === "GET") {
            if (!uid) return Response.json({code:"SIGN_IN_REQUIRED"}, {status:401});
            const allowed = await db.query(
                "select 1 from treeguard.profiles p, treeguard.reports r " +
                "where p.uid=$1 and p.state='active' and p.role='admin' and r.id::text=$2 " +
                "and r.object_key is not null and r.visibility <> 'removed'", [uid, photo[1]]);
            if (!allowed.rows.length) return Response.json({code:"PHOTO_NOT_AVAILABLE"}, {status:404});
            for (const [key, end] of tickets) if (end <= Date.now()) tickets.delete(key);
            const ticket = crypto.randomUUID();
            const expires = Date.now() + 60000;
            tickets.set(ticket, expires);
            return Response.json({url:"http://127.0.0.1:8786/v1/fixture-photo/" + ticket,
                expires_at:new Date(expires).toISOString()}, {headers:{"cache-control":"no-store"}});
        }
        return (await handleAdmin(request, path, uid, rpc)) ?? Response.json({code:"NOT_FOUND"}, {status:404});
    }
    return {db, respond};
}

export async function startDemo() {
    const fixture = await createFixture();
    const server = createServer(async (incoming, outgoing) => {
        try {
            const init = {method:incoming.method, headers:incoming.headers};
            if (incoming.method === "POST") Object.assign(init, {body:Readable.toWeb(incoming), duplex:"half"});
            const response = await fixture.respond(new Request("http://127.0.0.1:8786" + incoming.url, init));
            outgoing.writeHead(response.status, Object.fromEntries(response.headers));
            outgoing.end(Buffer.from(await response.arrayBuffer()));
        } catch {
            outgoing.writeHead(500, {"content-type":"application/json"});
            outgoing.end('{"code":"DEMO_FAILURE"}');
        }
    });
    await new Promise((resolve, reject) => {
        server.once("error", reject);
        server.listen(8786, "127.0.0.1", resolve);
    });
    console.log("TreeGuard fixture ready at http://127.0.0.1:8786/v1");
}

if (process.argv[1] && pathToFileURL(process.argv[1]).href === import.meta.url) await startDemo();
