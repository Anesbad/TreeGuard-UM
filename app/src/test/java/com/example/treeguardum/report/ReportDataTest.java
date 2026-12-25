package com.example.treeguardum.report;

import com.example.treeguardum.core.*;
import com.google.gson.Gson;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReportDataTest {
    @Test public void timestampLimitsAndUtc(){
        long now=1700000000000L;
        assertTrue(ReportData.fresh(now-86400000L,now));
        assertFalse(ReportData.fresh(now-86400001L,now));
        assertTrue(ReportData.fresh(now+300000L,now));
        assertFalse(ReportData.fresh(now+300001L,now));
        assertEquals("2023-11-14T22:13:20.000Z",ReportData.utc(now));
    }
    @Test public void separatesPermanentErrorsFromRetry(){
        for(int n:new int[]{0,408,429,503})assertTrue(ReportData.retryable(n));
        for(int n:new int[]{400,401,403,409,413,422})assertFalse(ReportData.retryable(n));
    }
    @Test public void switchedAccountNeverReceivesUpload() throws Exception {
        AtomicInteger sent=new AtomicInteger();
        OkHttpClient http=new OkHttpClient.Builder().addInterceptor(chain->{
            if(chain.request().method().equals("POST"))sent.incrementAndGet();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create("{\"uid\":\"another\"}",MediaType.get("application/json"))).build();
        }).build();
        ApiClient api=new ApiClient(http,"https://demo.test/v1",()->"session",new Gson());
        try{
            api.postForOwner("/reports",RequestBody.create("data",null),"report-id","original",ReportData.Receipt.class);
            fail("Expected account mismatch");
        }catch(ApiError e){assertTrue(e.isUnauthorized());}
        assertEquals(0,sent.get());
    }
    @Test public void canonicalFieldsSurviveQueueRoundTrip(){
        ReportData d=new ReportData();d.report_id="fixed-id";d.category="broken_branch";
        d.lat=3.12846;d.lng=101.65057;d.fallback_reason="model_unavailable";
        String stored=ReportData.JSON.toJson(d);
        assertTrue(stored.contains("\"ai_score\":null"));
        assertEquals(stored,ReportData.JSON.toJson(ReportData.JSON.fromJson(stored,ReportData.class)));
    }
}
