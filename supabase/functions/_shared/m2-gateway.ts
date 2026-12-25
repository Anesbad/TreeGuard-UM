// Call only from the shared authenticated Edge Function AFTER Firebase verification and rate limits.
// The map is kept in this directory as an importable GeoJSON boundary for the hosted function.
import jpeg from "npm:jpeg-js@0.4.4";
import polygon from "./m2-boundary.json" with {type:"json"};
import {handleReports, sanitiseJpeg} from "./reports.mjs";
import type {SupabaseClient} from "npm:@supabase/supabase-js@2";

export function m2Routes(request: Request, path: string, verifiedUid: string,
                         client: SupabaseClient, bucketName = "report-photos",
                         publicApiOrigin = new URL(request.url).origin) {
    const bucket = client.storage.from(bucketName);
    const api = client.schema("api");
    return handleReports(request, path, verifiedUid, {
        boundary: polygon.coordinates[0],
        sanitise: (bytes: Uint8Array) => sanitiseJpeg(bytes, jpeg),
        rpc: async (name: string, args: Record<string, unknown>) => {
            const {data, error} = await api.rpc(name,args);
            if (error) throw error;
            return data;
        },
        stage: async (key: string, bytes: Uint8Array) => {
            const {error} = await bucket.upload(key, bytes, {contentType:"image/jpeg", upsert:false});
            if (error && !["Duplicate","ResourceAlreadyExists"].includes(String((error as {error?:string}).error))
                && String((error as {statusCode?:string}).statusCode)!=="409") throw error;
        },
        sign: async (key: string) => {
            const {data,error} = await bucket.createSignedUrl(key,300);
            if (error || !data) return null;
            const url = new URL(data.signedUrl);
            if (url.protocol!=="https:" || url.origin!==publicApiOrigin) return null;
            return {url:url.href,expires_at:new Date(Date.now()+300000).toISOString()};
        }
    });
}
