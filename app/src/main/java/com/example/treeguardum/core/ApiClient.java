package com.example.treeguardum.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.SerializedName;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Thread-safe HTTP client for the TreeGuard UM {@code /v1} API.
 *
 * <p>Attaches the caller's bearer token, performs at most one token refresh on {@code 401},
 * parses the documented {@code {code, message, request_id}} error envelope, and avoids
 * logging tokens, notes, or raw coordinates.</p>
 */
public final class ApiClient {
    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");
    private static final int MAX_ERROR_BODY_BYTES = 16 * 1024;

    private final OkHttpClient httpClient;
    private final String baseUrl;
    private final AuthSessionProvider sessionProvider;
    private final Gson gson;

    public ApiClient(@NonNull String baseUrl, @NonNull AuthSessionProvider sessionProvider) {
        this(defaultHttpClient(), baseUrl, sessionProvider, new Gson());
    }

    public ApiClient(
            @NonNull OkHttpClient httpClient,
            @NonNull String baseUrl,
            @NonNull AuthSessionProvider sessionProvider,
            @NonNull Gson gson
    ) {
        this.httpClient = httpClient;
        this.baseUrl = ApiConfig.normalizeBaseUrl(baseUrl);
        this.sessionProvider = sessionProvider;
        this.gson = gson;
    }

    @NonNull
    public static OkHttpClient defaultHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .cache(null)
                .build();
    }

    @NonNull
    public String getBaseUrl() {
        return baseUrl;
    }

    @NonNull
    public SessionProfile getMe() throws ApiError {
        return getJson("/me", Collections.emptyMap(), SessionProfile.class);
    }

    @NonNull
    public <T> T getJson(
            @NonNull String path,
            @NonNull Map<String, String> query,
            @NonNull Class<T> responseType
    ) throws ApiError {
        HttpUrl url = buildUrl(path, query);
        return executeWithAuthRetry(token -> new Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .build(), response -> {
            String raw = readBodyString(response);
            try {
                T parsed = gson.fromJson(raw, responseType);
                if (parsed == null) {
                    throw new ApiError(
                            response.code(),
                            "EMPTY_RESPONSE",
                            "The server returned an empty response.",
                            null,
                            0,
                            null
                    );
                }
                return parsed;
            } catch (JsonSyntaxException e) {
                throw new ApiError(
                        response.code(),
                        "INVALID_RESPONSE",
                        "Unable to parse the server response.",
                        null,
                        0,
                        e
                );
            }
        });
    }

    @NonNull
    public BinaryResponse getBytes(
            @NonNull String path,
            @NonNull Map<String, String> query,
            @NonNull String acceptHeader
    ) throws ApiError {
        HttpUrl url = buildUrl(path, query);
        return executeWithAuthRetry(token -> new Request.Builder()
                .url(url)
                .get()
                .header("Accept", acceptHeader)
                .header("Authorization", "Bearer " + token)
                .build(), response -> {
            ResponseBody body = response.body();
            final int limit = 2 * 1024 * 1024;
            byte[] bytes = body == null ? new byte[0] : response.peekBody(limit + 1L).bytes();
            if (bytes.length > limit) {
                throw new ApiError(200, "RESPONSE_TOO_LARGE", "Choose a shorter export period.", null, 0, null);
            }
            return new BinaryResponse(
                    bytes,
                    response.header("Content-Type"),
                    response.header("Content-Disposition")
            );
        });
    }

    @NonNull
    public <T> T postJson(
            @NonNull String path,
            @NonNull Object payload,
            @Nullable String idempotencyKey,
            @NonNull Class<T> responseType
    ) throws ApiError {
        HttpUrl url = buildUrl(path, Collections.emptyMap());
        String encoded = gson.toJson(payload);
        return executeWithAuthRetry(token -> {
            Request.Builder builder = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(encoded, JSON_MEDIA_TYPE))
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + token);
            if (idempotencyKey != null && !idempotencyKey.trim().isEmpty()) {
                builder.header("Idempotency-Key", idempotencyKey.trim());
            }
            return builder.build();
        }, response -> {
            String raw = readBodyString(response);
            try {
                T parsed = gson.fromJson(raw, responseType);
                if (parsed == null) {
                    throw new ApiError(
                            response.code(),
                            "EMPTY_RESPONSE",
                            "The server returned an empty response.",
                            null,
                            0,
                            null
                    );
                }
                return parsed;
            } catch (JsonSyntaxException e) {
                throw new ApiError(
                        response.code(),
                        "INVALID_RESPONSE",
                        "Unable to parse the server response.",
                        null,
                        0,
                        e
                );
            }
        });
    }
    @NonNull
    public <T> T putJson(String path, Object payload, Class<T> type) throws ApiError {
        HttpUrl url = buildUrl(path, Collections.emptyMap());
        String encoded = gson.toJson(payload);
        return executeWithAuthRetry(token -> new Request.Builder()
                .url(url)
                .put(RequestBody.create(encoded, JSON_MEDIA_TYPE))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .build(), response -> decode(response, type));
    }

    /** Bind an upload to the verified owner even if the account changes during a retry. */
    public <T> T postForOwner(String path, RequestBody body, String key, String owner,
                              Class<T> type) throws ApiError {
        HttpUrl me = buildUrl("/me", Collections.emptyMap());
        HttpUrl target = buildUrl(path, Collections.emptyMap());
        return executeWithAuthRetry(token -> {
            Request who = new Request.Builder().url(me).header("Authorization","Bearer " + token).build();
            SessionProfile profile = executeOnce(who, r -> decode(r, SessionProfile.class));
            if (profile == null || !owner.equals(profile.uid)) throw ApiError.signedOut();
            return new Request.Builder().url(target).post(body)
                    .header("Authorization", "Bearer " + token)
                    .header("Idempotency-Key", key).build();
        }, r -> decode(r, type));
    }

    private <T> T decode(Response response, Class<T> type) throws IOException {
        try {
            T value = gson.fromJson(readBodyString(response), type);
            if (value != null) return value;
        } catch (JsonSyntaxException ignored) { }
        throw new ApiError(502, "INVALID_RESPONSE", "Invalid server response.", null, 0, null);
    }

    private <T> T executeWithAuthRetry(
            @NonNull RequestFactory factory,
            @NonNull ResponseParser<T> parser
    ) throws ApiError {
        String token = sessionProvider.getAccessToken();
        if (token == null || token.trim().isEmpty()) {
            throw ApiError.signedOut();
        }
        try {
            return executeOnce(factory.create(token.trim()), parser);
        } catch (ApiError firstError) {
            if (!firstError.isUnauthorized()) {
                throw firstError;
            }
            String refreshed = sessionProvider.refreshAccessToken();
            if (refreshed == null || refreshed.trim().isEmpty() || refreshed.trim().equals(token.trim())) {
                throw firstError;
            }
            return executeOnce(factory.create(refreshed.trim()), parser);
        }
    }

    private <T> T executeOnce(
            @NonNull Request request,
            @NonNull ResponseParser<T> parser
    ) throws ApiError {
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw parseError(response);
            }
            return parser.parse(response);
        } catch (ApiError error) {
            throw error;
        } catch (SocketTimeoutException e) {
            throw ApiError.timeout(e);
        } catch (IOException e) {
            throw ApiError.offline(e);
        }
    }

    @NonNull
    private HttpUrl buildUrl(@NonNull String path, @NonNull Map<String, String> query) {
        String normalizedPath = path.startsWith("/") ? path : "/" + path;
        HttpUrl parsed = HttpUrl.parse(baseUrl + normalizedPath);
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid API path: " + path);
        }
        if (query.isEmpty()) {
            return parsed;
        }
        HttpUrl.Builder builder = parsed.newBuilder();
        for (Map.Entry<String, String> entry : query.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                builder.addQueryParameter(entry.getKey(), entry.getValue());
            }
        }
        return builder.build();
    }

    @NonNull
    private ApiError parseError(@NonNull Response response) {
        int status = response.code();
        int retryAfter = parseRetryAfter(response.header("Retry-After"));
        String raw = "";
        try {
            ResponseBody body = response.body();
            if (body != null) {
                raw = response.peekBody(MAX_ERROR_BODY_BYTES).string();
            }
        } catch (IOException ignored) {
            // Fall through to status-based default message.
        }

        ErrorEnvelope envelope = null;
        if (!raw.isEmpty()) {
            try {
                envelope = gson.fromJson(raw, ErrorEnvelope.class);
            } catch (JsonSyntaxException ignored) {
                // Do not expose raw non-JSON upstream payloads.
            }
        }

        String code = envelope != null && nonEmpty(envelope.code)
                ? envelope.code
                : "HTTP_" + status;
        String message = envelope != null && nonEmpty(envelope.message)
                ? envelope.message
                : defaultMessageForStatus(status);
        String requestId = envelope != null && nonEmpty(envelope.requestId)
                ? envelope.requestId
                : null;
        return new ApiError(status, code, message, requestId, retryAfter, null);
    }

    private static int parseRetryAfter(@Nullable String header) {
        if (header == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(header.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    @NonNull
    private static String readBodyString(@NonNull Response response) throws IOException {
        ResponseBody body = response.body();
        return body == null ? "" : body.string();
    }

    private static boolean nonEmpty(@Nullable String value) {
        return value != null && !value.trim().isEmpty();
    }

    @NonNull
    private static String defaultMessageForStatus(int status) {
        if (status == 401) {
            return "Sign in with a verified account to continue.";
        }
        if (status == 403) {
            return "You do not have permission to perform this action.";
        }
        if (status == 404) {
            return "The requested item could not be found.";
        }
        if (status == 409) {
            return "The request conflicted with the current server state.";
        }
        if (status == 422) {
            return "Please review the provided details and try again.";
        }
        if (status == 429) {
            return "Too many requests. Please wait a moment and try again.";
        }
        return "The server could not complete this request right now.";
    }

    @FunctionalInterface
    private interface RequestFactory {
        Request create(String token) throws ApiError;
    }

    @FunctionalInterface
    private interface ResponseParser<T> {
        T parse(Response response) throws IOException;
    }

    private static final class ErrorEnvelope {
        @SerializedName("code")
        String code;

        @SerializedName("message")
        String message;

        @SerializedName("request_id")
        String requestId;
    }
}
