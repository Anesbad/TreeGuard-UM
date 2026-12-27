// Shared by the loopback fixture and a verified gateway. Never derive actor from request JSON.
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const kinds=['leaning_tree','broken_branch','fallen_tree','blocked_road','other'];
const fail=(status,code,message)=>Response.json({code,message,request_id:crypto.randomUUID()},
    {status,headers:status===429?{'Retry-After':'60'}:{}});
export function covers(p,x,y){
    let inside=false;
    for(let i=0,j=p.length-1;i<p.length;j=i++){
        const [u,v]=p[i], [a,b]=p[j];
        if(Math.abs((x-u)*(b-v)-(y-v)*(a-u))<1e-13 && (y-v)*(y-b)<=0 && (x-u)*(x-a)<=0)return true;
        if((v>y)!==(b>y) && x<u+(y-v)*(a-u)/(b-v))inside=!inside;
    }
    return inside;
}
async function hash(data){
    const bytes=new Uint8Array(await crypto.subtle.digest("SHA-256",data));
    return Array.from(bytes,n=>n.toString(16).padStart(2,"0")).join("");
}
async function limitedForm(req){
    const reader=req.body?.getReader();
    if(!reader)throw Error("Missing form");
    const chunks=[];
    let size=0;
    for(;;){
        const {value,done}=await reader.read();
        if(done)break;
        size+=value.length;
        if(size>560000){await reader.cancel();return null;}
        chunks.push(value);
    }
    return new Response(new Blob(chunks),{headers:{"Content-Type":req.headers.get("Content-Type")||""}}).formData();
}
export async function handleReports(request,path,actor,services){
    const photo=path.match(/^\/reports\/([a-f0-9-]{36})\/photo$/i);
    if(!photo && path!=="/reports" && path!=="/reports/mine")return null;
    if(!actor)return fail(401,"SIGN_IN_REQUIRED","Sign in to continue.");
    const {rpc,stage,sign,boundary,sanitise}=services;
    try{
        if(request.method==="GET" && photo && uuid.test(photo[1])){
            const key=await rpc("m2_photo",{actor,target:photo[1]});
            const result=key && await sign(key,actor);
            return result?Response.json(result,{headers:{"Cache-Control":"no-store"}}):
                fail(404,"PHOTO_NOT_AVAILABLE","Photo not available.");
        }
        if(request.method==="GET" && path==="/reports/mine"){
            const q=new URL(request.url).searchParams;
            const amount=Number(q.get("limit")??50), after_id=q.get("cursor");
            if(!Number.isInteger(amount)||amount<1||amount>50||(after_id!==null&&!uuid.test(after_id)))
                return fail(400,"INVALID_PAGE","Choose a valid cursor and limit.");
            return Response.json(await rpc("m2_mine",{actor,after_id,amount}),{headers:{"Cache-Control":"no-store"}});
        }
        if(request.method!=="POST"||path!=="/reports")return fail(405,"METHOD","Unsupported operation.");
        let form,d;
        try{
            form=await limitedForm(request);
            if(!form)return fail(413,"PHOTO_TOO_LARGE","Choose a smaller photo.");
            d=JSON.parse(form.get("report"));
        }catch{return fail(400,"INVALID_FORM","Check the photo and report fields.");}
        if(!d||typeof d.report_id!=="string"||!uuid.test(d.report_id)||request.headers.get("Idempotency-Key")!==d.report_id||
            !kinds.includes(d.category)||!['gps','manual'].includes(d.location_source)||
            (d.accuracy_m!=null && (!Number.isFinite(d.accuracy_m)||d.accuracy_m<0))||
            (d.note!=null && (typeof d.note!=="string"||d.note.length>300))||
            !Number.isFinite(Date.parse(d.captured_at))||typeof d.captured_at!=="string"||
            d.photo_share_consent_version!=="m2-v1"||
            (d.ai_category!=null&&!kinds.includes(d.ai_category))||
            (d.ai_score!=null&&(!Number.isFinite(d.ai_score)||d.ai_score<0||d.ai_score>1))||
            [d.model_version,d.fallback_reason].some(v=>v!=null&&(typeof v!=="string"||v.length>100)))
            return fail(422,"INVALID_REPORT","Check the category, observation time, note and consent.");
        if(!Number.isFinite(d.lat)||!Number.isFinite(d.lng)||!covers(boundary,d.lng,d.lat))
            return fail(422,"PIN_OUT_OF_CAMPUS","Choose a point inside campus.");
        const file=form.get("photo");
        if(form.getAll("photo").length!==1||form.getAll("report").length!==1||file?.type!=="image/jpeg")
            return fail(422,"INVALID_PHOTO","Choose a JPEG image.");
        if(file.size>524288)return fail(413,"PHOTO_TOO_LARGE","Choose a smaller photo.");
        const bytes=new Uint8Array(await file.arrayBuffer());
        let jpeg;
        try{jpeg=sanitise(bytes);}catch{return fail(422,"INVALID_PHOTO","Choose a valid JPEG up to 1280 px.");}
        const body={};
        for(const field of ["report_id","captured_at","lat","lng","location_source","accuracy_m","category","note",
            "ai_category","ai_score","model_version","fallback_reason","photo_share_consent_version"])body[field]=d[field]??null;
        const digest=await hash(new TextEncoder().encode(JSON.stringify(body)+await hash(bytes)));
        const photo_key=await hash(new TextEncoder().encode(actor))+"/"+body.report_id+"/"+digest+".jpg";
        await stage(photo_key,jpeg);
        const result=await rpc("m2_publish",{actor,body,digest,photo_key});
        const {replay,...receipt}=result;
        return Response.json(receipt,{status:replay?200:201});
    }catch(err){
        const messages={PT403:"Sign in again.",PT409:"This report ID has different content.",
            PT422:"Check current conditions and use a fresh image.",PT429:"Report limit reached. Retry later."};
        if(Object.hasOwn(messages,err.code))return fail(Number(err.code.slice(2)),err.message,messages[err.code]);
        return fail(503,"TEMPORARY_FAILURE","Unable to sync right now.");
    }
}

// Decode/re-encode to discard private JPEG metadata. Supply jpeg-js in Node or Deno.
export function sanitiseJpeg(input,codec){
    if(input[0]!==255||input[1]!==216)throw Error("Not JPEG");
    const image=codec.decode(input,{useTArray:true,tolerantDecoding:false,maxResolutionInMP:2,maxMemoryUsageInMB:64});
    if(Math.max(image.width,image.height)>1280)throw Error("Dimensions");
    for(const quality of [90,75,55,35]){
        const out=codec.encode({width:image.width,height:image.height,data:image.data},quality).data;
        if(out.length<=524288)return out;
    }
    throw Error("Photo too large");
}
