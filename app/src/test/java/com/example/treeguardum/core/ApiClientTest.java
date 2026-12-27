package com.example.treeguardum.core;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ApiClientTest {

    private static final String BASE_URL = "https://example.test/v1";

    @Test
    public void normalizeBaseUrl_trimsTrailingSlashes() {
        assertEquals("https://example.com/v1", ApiConfig.normalizeBaseUrl("https://example.com/v1///"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void normalizeBaseUrl_rejectsBlank() {
        ApiConfig.normalizeBaseUrl("   ");
    }

    @Test
    public void getMe_sendsBearerTokenAndParsesProfile() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();

        ApiClient client = clientWith(() -> "token-123", chain -> {
            Request req = chain.request();
            authHeader.set(req.header("Authorization"));
            path.set(req.url().encodedPath());
            return reply(req, 200, "application/json", "{\"uid\":\"admin-1\",\"role\":\"admin\"}");
        });

        SessionProfile profile = client.getMe();

        assertEquals("Bearer token-123", authHeader.get());
        assertEquals("/v1/me", path.get());
        assertEquals("admin-1", profile.uid);
        assertTrue(profile.isAdmin());
        assertEquals("Admin", profile.displayRole());
    }

    @Test
    public void parkingWrites_preserveKeyAndUseTheCorrectVerb() throws Exception {
        AtomicReference<Request> sent=new AtomicReference<>();
        ApiClient api=clientWith(()->"owner",chain->{
            sent.set(chain.request());
            return reply(chain.request(),200,"application/json","{}");
        });
        api.change("PUT","/parking/spot",Collections.singletonMap("lat",3.12),"same-key",Object.class);
        assertEquals("PUT",sent.get().method());
        assertEquals("same-key",sent.get().header("Idempotency-Key"));
        assertEquals("Bearer owner",sent.get().header("Authorization"));
        api.change("PATCH","/me/alerts",Collections.singletonMap("targeted_enabled",false),null,Object.class);
        assertEquals("PATCH",sent.get().method());
        assertNull(sent.get().header("Idempotency-Key"));
        api.change("DELETE","/parking/spot",null,null,Object.class);
        assertEquals("DELETE",sent.get().method());
        assertNull(sent.get().body());
    }

    @Test
    public void getMe_whenSignedOut_throws401WithoutHttpCall() {
        AtomicInteger calls = new AtomicInteger();
        ApiClient client = clientWith(() -> null, chain -> {
            calls.incrementAndGet();
            return reply(chain.request(), 200, "application/json", "{}");
        });

        try {
            client.getMe();
            fail("Expected ApiError");
        } catch (ApiError error) {
            assertTrue(error.isUnauthorized());
            assertEquals("SIGN_IN_REQUIRED", error.getCode());
            assertEquals(0, calls.get());
        }
    }

    @Test
    public void request_refreshesTokenOnceOn401AndSucceeds() throws Exception {
        AtomicInteger refreshCount = new AtomicInteger();
        AtomicInteger hitCount = new AtomicInteger();

        AuthSessionProvider provider = new AuthSessionProvider() {
            private String token = "old-token";

            @Override
            public String getAccessToken() {
                return token;
            }

            @Override
            public String refreshAccessToken() {
                refreshCount.incrementAndGet();
                token = "new-token";
                return token;
            }
        };

        ApiClient client = clientWith(provider, chain -> {
            hitCount.incrementAndGet();
            Request req = chain.request();
            if ("Bearer old-token".equals(req.header("Authorization"))) {
                return reply(req, 401, "application/json",
                        "{\"code\":\"SIGN_IN_REQUIRED\",\"message\":\"Expired\",\"request_id\":\"r1\"}");
            }
            return reply(req, 200, "application/json", "{\"uid\":\"u1\",\"role\":\"reporter\"}");
        });

        SessionProfile profile = client.getMe();
        assertEquals("u1", profile.uid);
        assertFalse(profile.isAdmin());
        assertEquals(1, refreshCount.get());
        assertEquals(2, hitCount.get());
    }

    @Test
    public void request_stopsAfterSingleRefreshWhen401Persists() {
        AtomicInteger hitCount = new AtomicInteger();
        AuthSessionProvider provider = new AuthSessionProvider() {
            @Override
            public String getAccessToken() {
                return "t1";
            }

            @Override
            public String refreshAccessToken() {
                return "t2";
            }
        };

        ApiClient client = clientWith(provider, chain -> {
            hitCount.incrementAndGet();
            return reply(chain.request(), 401, "application/json",
                    "{\"code\":\"SIGN_IN_REQUIRED\",\"message\":\"Denied\",\"request_id\":\"r2\"}");
        });

        try {
            client.getMe();
            fail("Expected ApiError");
        } catch (ApiError error) {
            assertEquals(401, error.getStatusCode());
            assertEquals("r2", error.getRequestId());
            assertEquals(2, hitCount.get());
        }
    }

    @Test
    public void postJson_sendsIdempotencyKeyBodyAndParsesErrorEnvelope() {
        AtomicReference<String> idemHeader = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> bodyText = new AtomicReference<>();

        ApiClient client = clientWith(() -> "admin-token", chain -> {
            Request req = chain.request();
            idemHeader.set(req.header("Idempotency-Key"));
            contentType.set(req.body().contentType().toString());
            Buffer buffer = new Buffer();
            req.body().writeTo(buffer);
            bodyText.set(buffer.readUtf8());
            return reply(req, 409, "application/json",
                    "{\"code\":\"ZONE_ALREADY_CLOSED\",\"message\":\"Already closed.\",\"request_id\":\"req-9\"}");
        });

        try {
            client.postJson(
                    "/admin/zones/z1/resolve",
                    Collections.singletonMap("reason", "hazard_cleared"),
                    "key-abc",
                    SimpleReply.class
            );
            fail("Expected 409 ApiError");
        } catch (ApiError error) {
            assertTrue(error.isConflict());
            assertEquals("ZONE_ALREADY_CLOSED", error.getCode());
            assertEquals("Already closed.", error.getMessage());
            assertEquals("req-9", error.getRequestId());
            assertEquals("key-abc", idemHeader.get());
            assertTrue(contentType.get().startsWith("application/json"));
            assertTrue(bodyText.get().contains("\"hazard_cleared\""));
        }
    }

    @Test
    public void getBytes_readsCsvQueryAndContentDisposition() throws Exception {
        AtomicReference<String> sortParam = new AtomicReference<>();
        ApiClient client = clientWith(() -> "admin-token", chain -> {
            Request req = chain.request();
            sortParam.set(req.url().queryParameter("sort"));
            return new Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/csv; charset=utf-8")
                    .header("Content-Disposition", "attachment; filename=\"treeguard-admin-stats.csv\"")
                    .body(ResponseBody.create("from,to\r\n1,2\r\n", MediaType.get("text/csv; charset=utf-8")))
                    .build();
        });

        BinaryResponse response = client.getBytes("/admin/stats.csv", Map.of("sort", "newest"), "text/csv");

        assertEquals("newest", sortParam.get());
        assertEquals("from,to\r\n1,2\r\n", new String(response.getBytes(), StandardCharsets.UTF_8));
        assertTrue(response.getContentDisposition().contains("treeguard-admin-stats.csv"));
        assertTrue(response.getContentType().startsWith("text/csv"));
    }

    @Test
    public void nonJsonServerError_usesSafeFallbackMessage() {
        ApiClient client = clientWith(() -> "admin-token", chain ->
                reply(chain.request(), 502, "text/html", "<html>secret stack trace</html>"));

        try {
            client.getJson("/admin/stats", Collections.emptyMap(), SimpleReply.class);
            fail("Expected ApiError");
        } catch (ApiError error) {
            assertEquals(502, error.getStatusCode());
            assertEquals("HTTP_502", error.getCode());
            assertFalse(error.getMessage().contains("secret"));
            assertNull(error.getRequestId());
        }
    }

    @Test
    public void ioFailureAndTimeout_mapToTypedErrors() {
        ApiClient offlineClient = clientWith(() -> "admin-token", chain -> {
            throw new IOException("No route to host");
        });
        try {
            offlineClient.getMe();
            fail("Expected offline ApiError");
        } catch (ApiError error) {
            assertTrue(error.isOffline());
            assertEquals("NETWORK_ERROR", error.getCode());
        }

        ApiClient timeoutClient = clientWith(() -> "admin-token", chain -> {
            throw new SocketTimeoutException("Read timed out");
        });
        try {
            timeoutClient.getMe();
            fail("Expected timeout ApiError");
        } catch (ApiError error) {
            assertTrue(error.isOffline());
            assertEquals("REQUEST_TIMEOUT", error.getCode());
        }
    }

    private static ApiClient clientWith(AuthSessionProvider provider, Interceptor interceptor) {
        OkHttpClient httpClient = new OkHttpClient.Builder()
                .addInterceptor(interceptor)
                .build();
        return new ApiClient(httpClient, BASE_URL, provider, new Gson());
    }

    private static Response reply(Request request, int code, String contentType, String body) {
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(code < 400 ? "OK" : "Error")
                .header("Content-Type", contentType)
                .body(ResponseBody.create(body, MediaType.get(contentType)))
                .build();
    }

    private static final class SimpleReply {
        @SerializedName("changed")
        boolean changed;
    }
}
