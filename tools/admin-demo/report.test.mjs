import test from "node:test";
import assert from "node:assert/strict";
import jpeg from "jpeg-js";
import {createFixture} from "./demo.mjs";

const base="http://127.0.0.1:8786/v1";
const image=jpeg.encode({width:16,height:16,data:Buffer.alloc(16*16*4,125)},80).data;
const auth=who=>({"Authorization":"Bearer treeguard-fixture-"+who});
const data=()=>({report_id:crypto.randomUUID(),captured_at:new Date().toISOString(),lat:3.12846,lng:101.65057,
    location_source:"manual",category:"leaning_tree",note:"Test observation",photo_share_consent_version:"m2-v1",
    fallback_reason:"model_unavailable"});
function upload(d,who="reporter",bytes=image){
    const body=new FormData();
    body.set("report",JSON.stringify(d));body.set("photo",new Blob([bytes],{type:"image/jpeg"}),"test.jpg");
    return new Request(base+"/reports",{method:"POST",headers:{...auth(who),"Idempotency-Key":d.report_id},body});
}
const get=(path,who="reporter")=>new Request(base+path,{headers:auth(who)});

test("M2 and M6 on a single temporary PostGIS database",async t=>{
    const {respond,db,media}=await createFixture();
    t.after(()=>db.close());
    const d=data();
    let ack;
    await t.test("rejects missing session, invalid input, outside campus and stale captures",async()=>{
        assert.equal((await respond(get("/reports/mine","unknown"))).status,401);
        for(const changes of [{lat:0},{photo_share_consent_version:null},{note:"a".repeat(301)},
            {captured_at:new Date(Date.now()-90000000).toISOString()},{captured_at:new Date(Date.now()+600000).toISOString()}]){
            const r=await respond(upload({...data(),...changes}));
            assert.equal(r.status,422,JSON.stringify(await r.json()));
        }
        assert.equal((await respond(upload(data(),"reporter",Buffer.from("invalid")))).status,422);
        assert.equal((await respond(upload(data(),"reporter",Buffer.alloc(524289)))).status,413);
    });
    await t.test("lost response followed by two retries publishes one report and one linked photo",async()=>{
        // Malformed requests consumed a separate per-minute staging budget in the previous case.
        await db.exec("delete from treeguard.rate_windows where route='upload'");
        const first=await respond(upload(d));
        ack=await first.json();
        assert.equal(first.status,201,JSON.stringify(ack));assert.equal(ack.zone_state,"community_reported");
        const replay=await Promise.all([respond(upload(d)),respond(upload(d))]);
        for(const r of replay){assert.equal(r.status,200);assert.equal((await r.json()).zone_id,ack.zone_id);}
        const rows=await db.query("select object_key from treeguard.reports where id=$1",[d.report_id]);
        assert.equal(rows.rows.length,1);
        assert.ok(media.has(rows.rows[0].object_key));
        assert.equal([...media.keys()].filter(k=>k.includes(d.report_id)).length,1);
        assert.equal((await respond(upload({...d,note:"edited"}))).status,409);
        assert.equal((await respond(upload(d,"admin"))).status,409);
    });
    await t.test("history is owner scoped and paginated, photo URL returns an image",async()=>{
        const mine=await (await respond(get("/reports/mine?limit=1"))).json();
        assert.equal(mine.reports[0].report_id,d.report_id);
        const page=await (await respond(get("/reports/mine?cursor="+mine.next_cursor))).json();
        assert.ok(page.reports.length>0 && page.reports.every(r=>r.report_id!==d.report_id));
        const other=await (await respond(get("/reports/mine","admin"))).json();
        assert.ok(!other.reports.some(r=>r.report_id===d.report_id));
        const ticket=await (await respond(get("/reports/"+d.report_id+"/photo"))).json();
        const photo=await respond(new Request(ticket.url));
        assert.equal(photo.headers.get("content-type"),"image/jpeg");
        assert.equal(jpeg.decode(Buffer.from(await photo.arrayBuffer())).width,16);
    });
    await t.test("second distinct account corroborates, M6 can suppress, M2 refresh reflects it",async()=>{
        const same=await (await respond(upload(data()))).json();
        assert.equal(same.zone_state,"community_reported");
        const second=await (await respond(upload(data(),"admin"))).json();
        assert.equal(second.zone_id,ack.zone_id);assert.equal(second.zone_state,"corroborated");
        const req=new Request(base+"/admin/reports/"+d.report_id+"/actions",{method:"POST",
            headers:{...auth("admin"),"Content-Type":"application/json","Idempotency-Key":crypto.randomUUID()},
            body:JSON.stringify({action:"hide_photo",reason:"personal_info"})});
        const r=await respond(req);assert.equal(r.status,200,JSON.stringify(await r.json()));
        assert.equal((await respond(get("/reports/"+d.report_id+"/photo"))).status,404);
        const mine=await (await respond(get("/reports/mine"))).json();
        assert.ok(mine.reports.find(a=>a.report_id===d.report_id).photo_hidden);
    });
    await t.test("replays stay valid at the hourly limit",async()=>{
        // The seed already contains one report by demo-reporter within the last hour.
        const count=await db.query("select count(*)::int n from treeguard.reports where owner_uid='demo-reporter' and received_at>now()-interval '1 hour'");
        assert.equal(count.rows[0].n,3);
        assert.equal((await respond(upload(data()))).status,429);
        assert.equal((await respond(upload(d))).status,200);
    });
});
