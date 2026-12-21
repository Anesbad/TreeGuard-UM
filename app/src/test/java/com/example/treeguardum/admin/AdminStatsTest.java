package com.example.treeguardum.admin;

import com.example.treeguardum.core.ApiClient;
import com.example.treeguardum.core.BinaryResponse;
import com.google.gson.Gson;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;

public class AdminStatsTest {
    private static final String RESULTS = "{\"total_reports\":6,\"resolved_count\":2,"
            + "\"expired_count\":1,\"median_minutes\":42.5,\"buckets\":["
            + "{\"category\":\"other\",\"area\":\"North\",\"status\":\"hidden\",\"count\":1},"
            + "{\"category\":\"fallen_tree\",\"area\":\"North\",\"status\":\"visible\",\"count\":3},"
            + "{\"category\":\"fallen_tree\",\"area\":\"West\",\"status\":\"hidden\",\"count\":2}]}";

    @Test public void combinesBucketsWithoutDoubleCounting() {
        AdminModels.AdminStatsResponse stats = new Gson().fromJson(RESULTS, AdminModels.AdminStatsResponse.class);
        for (AdminStats.Dimension dim : AdminStats.Dimension.values()) {
            List<Map.Entry<String, Integer>> rows = AdminStats.breakdown(stats, dim);
            assertEquals(2, rows.size());
            assertEquals(6, rows.get(0).getValue() + rows.get(1).getValue());
        }
        assertEquals("Fallen tree=5", AdminStats.breakdown(stats, AdminStats.Dimension.CATEGORY).get(0).toString());
        assertEquals("North=4", AdminStats.breakdown(stats, AdminStats.Dimension.AREA).get(0).toString());
        assertEquals("Hidden=3", AdminStats.breakdown(stats, AdminStats.Dimension.STATUS).get(0).toString());
    }

    @Test public void emptyWindowKeepsMedianUndefined() {
        AdminModels.AdminStatsResponse stats = new Gson().fromJson("{\"median_minutes\":null}",
                AdminModels.AdminStatsResponse.class);
        assertNull(stats.medianMinutes);
        assertTrue(AdminStats.breakdown(stats, AdminStats.Dimension.AREA).isEmpty());
    }

    @Test public void exportUsesExactWindowAndRequiresAuth() throws Exception {
        AdminDateWindow range = AdminDateWindow.lastDaysFrom(30, 1797753600000L);
        String csv = "\"from\",\"to\",\"count\"\r\n";
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain -> {
            okhttp3.Request req = chain.request();
            assertEquals("Bearer fixture", req.header("Authorization"));
            assertEquals(range.fromIso, req.url().queryParameter("from"));
            assertEquals(range.toIso, req.url().queryParameter("to"));
            boolean export = req.url().encodedPath().endsWith(".csv");
            String mime = export ? "text/csv" : "application/json";
            assertEquals(mime, req.header("Accept"));
            assertEquals(export ? "/v1/admin/stats.csv" : "/v1/admin/stats", req.url().encodedPath());
            return new Response.Builder().request(req).code(200).message("ok").header("Content-Type", mime + "; charset=utf-8").protocol(Protocol.HTTP_1_1)
                    .body(ResponseBody.create(export ? csv : RESULTS, MediaType.get(mime))).build();
        }).build();
        AdminRepository repo = new AdminRepository(new ApiClient(http, "https://example.test/v1",
                () -> "fixture", new Gson()));
        AdminModels.AdminStatsResponse result = repo.fetchStats(range);
        assertEquals(42.5, result.medianMinutes, 0.01);
        assertEquals(2, result.resolvedCount);
        assertEquals(1, result.expiredCount);
        assertArrayEquals(csv.getBytes(StandardCharsets.UTF_8), AdminStats.csvBytes(repo.downloadStatsCsv(range)));
    }

    @Test public void exportRefusesEmptyOrUnexpectedResponse() {
        assertThrows(IOException.class, () -> AdminStats.csvBytes(new BinaryResponse(new byte[0], "text/csv", null)));
        assertThrows(IOException.class, () -> AdminStats.csvBytes(new BinaryResponse(new byte[3], "text/html", null)));
    }
}
