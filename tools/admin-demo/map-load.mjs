// Disposable read workload for rehearsal only. No HTTP, production accounts or remote writes.
import {createFixture} from "./demo.mjs";
import {handleCampus} from "../../supabase/functions/_shared/campus.mjs";

const {db,rpc}=await createFixture();
try {
    const actors=Array.from({length:100},(_,i)=>"load-"+i);
    for(const actor of actors)await rpc("m1_me",{actor});
    for(const count of [50,100]){
        const start=performance.now();
        const results=await Promise.allSettled(actors.slice(0,count).map(async actor=>{
            const then=performance.now();
            async function read(path){
                const res=await handleCampus(new Request("http://localhost/v1"+path),path,actor,rpc,[]);
                if(!res.ok)throw Error("HTTP "+res.status);
                return res.json();
            }
            const feed=await read("/zones");
            const mapMs=performance.now()-then;
            const detail=await read("/zones/"+feed.zones[0].id);
            if(!detail.reports.length)throw Error("Missing report");
            return mapMs;
        }));
        const times=results.filter(r=>r.status==="fulfilled").map(r=>r.value).sort((a,b)=>a-b);
        console.log(JSON.stringify({users:count,successfulPairs:times.length,
            mapReadP95ms:Math.round(times[Math.ceil(times.length*.95)-1]),
            batchMs:Math.round(performance.now()-start)}));
        if(times.length!==count)process.exitCode=1;
    }
} finally {
    await db.close();
}
