package com.example.treeguardum.admin;

import com.example.treeguardum.core.ApiClient;
import com.google.gson.Gson;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class AdminModerationTest {

    @Test
    public void actionAvailability_respectsReportAndZoneState() {
        AdminModels.AdminReportItem item = new AdminModels.AdminReportItem();
        item.visibility = "visible";
        item.hasPhoto = true;
        item.photoHidden = false;
        item.zoneState = "corroborated";

        assertTrue(AdminModerationHelper.canHidePhoto(item));
        assertTrue(AdminModerationHelper.canHideReport(item));
        assertTrue(AdminModerationHelper.canRemoveReport(item));
        assertTrue(AdminModerationHelper.canResolveZone(item.zoneState));

        item.photoHidden = true;
        assertFalse(AdminModerationHelper.canHidePhoto(item));

        item.visibility = "hidden";
        assertFalse(AdminModerationHelper.canHideReport(item));
        assertTrue(AdminModerationHelper.canRemoveReport(item));

        item.visibility = "removed";
        item.photoHidden = false;
        assertFalse(AdminModerationHelper.canHidePhoto(item));
        assertFalse(AdminModerationHelper.canHideReport(item));
        assertFalse(AdminModerationHelper.canRemoveReport(item));

        assertTrue(AdminModerationHelper.canResolveZone("community_reported"));
        assertFalse(AdminModerationHelper.canResolveZone("resolved"));
        assertFalse(AdminModerationHelper.canResolveZone("expired"));
        assertFalse(AdminModerationHelper.canResolveZone("removed"));
    }

    @Test
    public void reasonValidation_acceptsOnlyDocumentedReasons() {
        assertTrue(AdminModerationHelper.isValidModerationReason("personal_info"));
        assertTrue(AdminModerationHelper.isValidModerationReason("unrelated"));
        assertTrue(AdminModerationHelper.isValidModerationReason("unsafe_content"));
        assertTrue(AdminModerationHelper.isValidModerationReason("invalid_report"));
        assertFalse(AdminModerationHelper.isValidModerationReason("hazard_cleared"));
        assertFalse(AdminModerationHelper.isValidModerationReason("arbitrary_reason"));
        assertFalse(AdminModerationHelper.isValidModerationReason(null));
    }

    @Test
    public void idempotencyKey_reusesOnRetryAndRotatesAfterClearOrChange() {
        AdminModerationHelper helper = new AdminModerationHelper();

        String k1 = helper.keyFor("r1", "hide_photo", "personal_info", null);
        String k2 = helper.keyFor("r1", "hide_photo", "personal_info", null);
        assertEquals(k1, k2);

        // Changing action or reason rotates to a fresh UUID.
        String k3 = helper.keyFor("r1", "hide_report", "personal_info", null);
        assertNotEquals(k1, k3);

        // Clearing after success or terminal 4xx rotates even for identical inputs.
        helper.clearPendingKey();
        String k4 = helper.keyFor("r1", "hide_report", "personal_info", null);
        assertNotEquals(k3, k4);
    }

    @Test
    public void repository_moderateAndResolve_sendExpectedContract() throws Exception {
        AtomicReference<String> capturedPath = new AtomicReference<>();
        AtomicReference<String> capturedKey = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();

        OkHttpClient http = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Request req = chain.request();
                    capturedPath.set(req.url().encodedPath());
                    capturedKey.set(req.header("Idempotency-Key"));
                    Buffer buf = new Buffer();
                    req.body().writeTo(buf);
                    capturedBody.set(buf.readUtf8());
                    String reply = "{\"changed\":true,\"zone_id\":\"z-1\",\"zone_state\":\"community_reported\"}";
                    return new Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "application/json")
                            .body(ResponseBody.create(reply, MediaType.get("application/json")))
                            .build();
                })
                .build();

        AdminRepository repo = new AdminRepository(
                new ApiClient(http, "https://example.test/v1", () -> "tok", new Gson())
        );

        AdminModels.AdminActionResponse modRes = repo.moderateReport(
                "r-1",
                new AdminModels.AdminActionRequest("dismiss_flag", "flag_reviewed", "f-1"),
                "idem-1"
        );
        assertEquals("/v1/admin/reports/r-1/actions", capturedPath.get());
        assertEquals("idem-1", capturedKey.get());
        assertTrue(capturedBody.get().contains("\"dismiss_flag\""));
        assertTrue(capturedBody.get().contains("\"flag_id\":\"f-1\""));
        assertTrue(modRes.changed);
        assertEquals("community_reported", modRes.zoneState);

        repo.resolveZone("z-1", "idem-2");
        assertEquals("/v1/admin/zones/z-1/resolve", capturedPath.get());
        assertEquals("idem-2", capturedKey.get());
        assertTrue(capturedBody.get().contains("\"hazard_cleared\""));
    }
}
