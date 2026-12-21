package com.example.treeguardum.admin;

import com.example.treeguardum.core.ApiClient;
import com.google.gson.Gson;

import org.junit.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AdminQueueTest {

    @Test
    public void dateWindow_producesValidUtcIsoBoundedTo30Days() {
        long fixedNow = 1_766_206_800_000L; // 2025-12-20T05:00:00Z
        AdminDateWindow w7 = AdminDateWindow.lastDaysFrom(7, fixedNow);
        assertTrue(w7.fromIso.matches("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$"));
        assertTrue(w7.toIso.matches("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$"));
        assertTrue(AdminLabels.parseIso(w7.toIso).getTime() > AdminLabels.parseIso(w7.fromIso).getTime());

        // Clamps above 30 days and stays strictly <= 30 days.
        AdminDateWindow w99 = AdminDateWindow.lastDaysFrom(99, fixedNow);
        long diffMs = AdminLabels.parseIso(w99.toIso).getTime() - AdminLabels.parseIso(w99.fromIso).getTime();
        assertTrue(diffMs > 0);
        assertEquals(30L * 86_400_000L, diffMs);
    }

    @Test
    public void queueFilter_buildsExpectedQueryParametersAndCursorPair() {
        AdminDateWindow window = new AdminDateWindow("2026-12-13T00:00:00Z", "2026-12-20T00:00:00Z");

        AdminQueueFilter defaults = AdminQueueFilter.defaults();
        assertFalse(defaults.hasActiveFilters());
        Map<String, String> defaultQuery = defaults.toQueryMap(window, null);
        assertEquals("newest", defaultQuery.get("sort"));
        assertNull(defaultQuery.get("status"));
        assertNull(defaultQuery.get("category"));
        assertNull(defaultQuery.get("area"));
        assertNull(defaultQuery.get("cursor_at"));

        AdminQueueFilter filtered = new AdminQueueFilter("flagged", "fallen_tree", "library", "oldest", 30);
        assertTrue(filtered.hasActiveFilters());
        assertEquals(5, filtered.activeFilterCount());

        AdminModels.AdminCursor cursor = new AdminModels.AdminCursor();
        cursor.at = "2026-12-19T12:00:00.123456+00:00";
        cursor.id = "00000000-0000-4000-8000-000000000012";

        Map<String, String> query = filtered.toQueryMap(window, cursor);
        assertEquals("flagged", query.get("status"));
        assertEquals("fallen_tree", query.get("category"));
        assertEquals("library", query.get("area"));
        assertEquals("oldest", query.get("sort"));
        assertEquals(cursor.at, query.get("cursor_at"));
        assertEquals(cursor.id, query.get("cursor_id"));
    }

    @Test
    public void labels_formatKnownValuesAndFallbackSafely() {
        assertEquals("Fallen tree", AdminLabels.category("fallen_tree"));
        assertEquals("Broken branch", AdminLabels.category("broken_branch"));
        assertEquals("Leaning tree", AdminLabels.category("leaning_tree"));
        assertEquals("Blocked road", AdminLabels.category("blocked_road"));
        assertEquals("Other", AdminLabels.category("other"));
        assertEquals("Custom type", AdminLabels.category("custom_type"));

        assertEquals("Community reported", AdminLabels.zoneState("community_reported"));
        assertEquals("Corroborated", AdminLabels.zoneState("corroborated"));
        assertEquals("Resolved", AdminLabels.zoneState("resolved"));
        assertEquals("Personal info", AdminLabels.flagReason("personal_info"));
        assertEquals("Flagged", AdminLabels.visibility("flagged"));
        assertEquals("Oldest first", AdminLabels.sortOrder("oldest"));
        assertNotNull(AdminLabels.parseIso("2026-12-20T04:15:30.123456+00:00"));
        assertNotNull(AdminLabels.parseIso("2026-12-20T04:15:30+00"));
    }

    @Test
    public void repository_fetchQueue_parsesBackendJsonContract() throws Exception {
        AtomicReference<String> capturedQuery = new AtomicReference<>();
        String payload = "{"
                + "\"reports\":[{"
                + "\"id\":\"00000000-0000-4000-8000-000000000012\","
                + "\"zone_id\":\"00000000-0000-4000-8000-000000000001\","
                + "\"category\":\"fallen_tree\","
                + "\"received_at\":\"2026-12-20T04:15:00+00:00\","
                + "\"visibility\":\"visible\","
                + "\"note\":\"Blocking walkway\","
                + "\"area_id\":\"library\","
                + "\"area\":\"Library approach\","
                + "\"zone_state\":\"corroborated\","
                + "\"has_photo\":true,"
                + "\"photo_hidden\":false,"
                + "\"flags\":[{\"id\":\"00000000-0000-4000-8000-000000000021\",\"reason\":\"personal_info\"}]"
                + "}],"
                + "\"next\":{\"at\":\"2026-12-20T04:15:00+00:00\",\"id\":\"00000000-0000-4000-8000-000000000012\"},"
                + "\"areas\":[{\"id\":\"library\",\"label\":\"Library approach\"},{\"id\":\"unassigned\",\"label\":\"Unassigned area\"}]"
                + "}";

        OkHttpClient http = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Request req = chain.request();
                    capturedQuery.set(req.url().encodedQuery());
                    return new Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "application/json")
                            .body(ResponseBody.create(payload, MediaType.get("application/json")))
                            .build();
                })
                .build();

        AdminRepository repo = new AdminRepository(new ApiClient(http, "https://example.test/v1", () -> "tok", new Gson()));
        AdminDateWindow window = new AdminDateWindow("2026-12-13T00:00:00Z", "2026-12-20T05:00:00Z");
        AdminModels.AdminQueueResponse res = repo.fetchQueue(
                AdminQueueFilter.defaults().withStatus("flagged"),
                window,
                null
        );

        assertTrue(capturedQuery.get().contains("status=flagged"));
        assertTrue(capturedQuery.get().contains("sort=newest"));
        assertEquals(1, res.safeReports().size());
        AdminModels.AdminReportItem item = res.safeReports().get(0);
        assertEquals("fallen_tree", item.category);
        assertEquals("Library approach", item.area);
        assertTrue(item.hasPhoto);
        assertFalse(item.photoHidden);
        assertTrue(item.hasOpenFlags());
        assertEquals("personal_info", item.safeFlags().get(0).reason);
        assertNotNull(res.next);
        assertEquals(2, res.safeAreas().size());
    }
}
