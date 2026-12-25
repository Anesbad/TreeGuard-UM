import jpeg from "jpeg-js";
import {handleReports,sanitiseJpeg} from "../../supabase/functions/_shared/reports.mjs";
import { readFile } from "node:fs/promises";
import { createServer } from "node:http";
import { Readable } from "node:stream";
import { pathToFileURL } from "node:url";
import { PGlite } from "@electric-sql/pglite";
import { postgis } from "@electric-sql/pglite-postgis";
import { handleAdmin } from "../../supabase/functions/_shared/admin.ts";

export async function createFixture() {
    const db = new PGlite({extensions: {postgis}});
    for (const path of ["schema.sql", "../../supabase/admin/install.sql", "seed.sql", "../../supabase/report/install.sql"]) {
        await db.exec(await readFile(new URL(path, import.meta.url), "utf8"));
    }
    // One WASM database connection. Protect the role-scoped fixture transaction from interleaving.
    const calls = {
        m2_publish: ["actor","body","digest","photo_key"],
        m2_mine: ["actor","after_id","amount"],
        m2_photo: ["actor","target"],
        m6_queue: ["actor", "filters"],
        m6_stats: ["actor", "starting", "ending"],
        m6_moderate: ["actor", "target", "action", "reason", "request_key", "flag"],
    };
    const rpc = (name, args) => db.transaction(async tx => {
        if (!Object.hasOwn(calls, name)) throw new Error("Unexpected fixture RPC");
        await tx.exec("set local role service_role");
        const keys = calls[name];
        const params = keys.map(k => (k === "filters" || k === "body") ? JSON.stringify(args[k]) : args[k]);
        const placeholders = keys.map((_, i) => "$" + (i + 1)).join(",");
        const reply = await tx.query("select api." + name + "(" + placeholders + ") as result", params);
        return reply.rows[0].result;
    });
    const tickets = new Map();
    const media = new Map();
    const {boundary} = JSON.parse(await readFile(new URL("../../app/src/main/assets/m2_campus.json",import.meta.url),"utf8"));
    const services = {
        boundary, rpc, sanitise: bytes=>sanitiseJpeg(bytes,jpeg),
        stage: async (key,bytes)=>{ if(!media.has(key))media.set(key,bytes); },
        sign: async (key,actor)=>{
            // The original M6 illustration is an admin-only fixture, not a shared user upload.
            if(key.startsWith("fixture-") && actor!=="demo-admin")return null;
            if(!media.has(key) && !key.startsWith("fixture-"))return null;
            for(const [id,t] of tickets)if(t.expires<=Date.now())tickets.delete(id);
            const ticket=crypto.randomUUID(), expires=Date.now()+60000;
            tickets.set(ticket,{key,expires});
            return {url:"http://127.0.0.1:8786/v1/fixture-photo/"+ticket,expires_at:new Date(expires).toISOString()};
        }
    };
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
        if (path.startsWith("/fixture-photo/") && request.method==="GET") {
            const entry=tickets.get(path.slice("/fixture-photo/".length));
            if(!entry||entry.expires<=Date.now()) return new Response(null,{status:404});
            const actual=media.get(entry.key);
            const picture=actual || await readFile(new URL("./sample.jpg",import.meta.url));
            return new Response(picture,{headers:{"content-type":"image/jpeg","cache-control":"no-store"}});
        }
        const report=await handleReports(request,path,uid,services);
        if(report)return report;
        return (await handleAdmin(request, path, uid, rpc)) ?? Response.json({code:"NOT_FOUND"}, {status:404});
    }
    return {db, respond, media};
}

export async function startDemo() {
    const fixture = await createFixture();
    let dropNext = process.env.M2_DROP_ACK === "1";
    const server = createServer(async (incoming, outgoing) => {
        try {
            const init = {method:incoming.method, headers:incoming.headers};
            if (incoming.method === "POST") Object.assign(init, {body:Readable.toWeb(incoming), duplex:"half"});
            const response = await fixture.respond(new Request("http://127.0.0.1:8786" + incoming.url, init));
            if(incoming.url==="/v1/reports" && incoming.method==="POST"){
                const ack=await response.clone().json();
                console.log("M2",response.status,ack.report_id || ack.code);
                if(dropNext && response.status===201){
                    dropNext=false;
                    console.log("M2 test: dropped first acknowledgement after database commit");
                    outgoing.destroy();
                    return;
                }
            }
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
