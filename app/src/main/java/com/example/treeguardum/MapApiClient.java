package com.example.treeguardum.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.maplibre.android.geometry.LatLngBounds;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class MapApiClient {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final String baseUrl;
    private final MapContracts.AuthTokenProvider tokenProvider;
    private final OkHttpClient http;
    private final Map<String, UUID> flagIdempotencyKeys = new HashMap<>();

    public MapApiClient(String baseUrl, MapContracts.AuthTokenProvider tokenProvider) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.tokenProvider = Objects.requireNonNull(tokenProvider);
        this.http = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build();
    }

    public void fetchZones(@Nullable LatLngBounds bbox, MapContracts.ApiCallback<List<ZoneRecord>> callback) {
        HttpUrl.Builder builder = Objects.requireNonNull(HttpUrl.parse(baseUrl + "/zones"))
                .newBuilder()
                .addQueryParameter("limit", "100");

        if (bbox != null) {
            builder.addQueryParameter("minLng", String.valueOf(bbox.getLongitudeWest()));
            builder.addQueryParameter("minLat", String.valueOf(bbox.getLatitudeSouth()));
            builder.addQueryParameter("maxLng", String.valueOf(bbox.getLongitudeEast()));
            builder.addQueryParameter("maxLat", String.valueOf(bbox.getLatitudeNorth()));
        }

        Request request = new Request.Builder().url(builder.build()).get().build();
        executeAuthorized(request, false, new MapContracts.ApiCallback<String>() {
            @Override
            public void onSuccess(String body) {
                try {
                    List<ZoneRecord> zones = parseZonesJson(body);
                    List<ZoneRecord> active = new ArrayList<>();
                    for (ZoneRecord z : zones) {
                        if (z.state.isActiveOnMap()) active.add(z);
                    }
                    callback.onSuccess(active);
                } catch (Exception e) {
                    callback.onError(500, "PARSE_ERROR", "Unable to parse zones response.");
                }
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                callback.onError(httpCode, code, message);
            }
        });
    }

    public void fetchZoneDetail(String zoneId, MapContracts.ApiCallback<ZoneRecord> callback) {
        Request request = new Request.Builder().url(baseUrl + "/zones/" + zoneId).get().build();
        executeAuthorized(request, false, new MapContracts.ApiCallback<String>() {
            @Override
            public void onSuccess(String body) {
                try {
                    callback.onSuccess(parseSingleZoneJson(body));
                } catch (Exception e) {
                    callback.onError(500, "PARSE_ERROR", "Unable to parse zone detail.");
                }
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                callback.onError(httpCode, code, message);
            }
        });
    }

    public void fetchSignedPhotoUrl(String reportId, MapContracts.ApiCallback<SignedPhotoResponse> callback) {
        Request request = new Request.Builder()
                .url(baseUrl + "/reports/" + reportId + "/photo")
                .get()
                .build();
        executeAuthorized(request, false, new MapContracts.ApiCallback<String>() {
            @Override
            public void onSuccess(String body) {
                try {
                    JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
                    String url = obj.get("signed_url").getAsString();
                    String exp = obj.has("expires_at") && !obj.get("expires_at").isJsonNull()
                            ? obj.get("expires_at").getAsString() : "";
                    callback.onSuccess(new SignedPhotoResponse(url, exp));
                } catch (Exception e) {
                    callback.onError(500, "PARSE_ERROR", "Invalid photo URL payload.");
                }
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                callback.onError(httpCode, code, message);
            }
        });
    }

    public void flagReport(String reportId, FlagReason reason, MapContracts.ApiCallback<Void> callback) {
        String keyMap = reportId + ":" + reason.apiValue;
        UUID idemKey = flagIdempotencyKeys.computeIfAbsent(keyMap, k -> UUID.randomUUID());

        JsonObject payload = new JsonObject();
        payload.addProperty("reason", reason.apiValue);

        Request request = new Request.Builder()
                .url(baseUrl + "/reports/" + reportId + "/flags")
                .header("Idempotency-Key", idemKey.toString())
                .post(RequestBody.create(payload.toString(), JSON))
                .build();

        executeAuthorized(request, false, new MapContracts.ApiCallback<String>() {
            @Override
            public void onSuccess(String body) {
                flagIdempotencyKeys.remove(keyMap);
                callback.onSuccess(null);
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                callback.onError(httpCode, code, message);
            }
        });
    }

    private void executeAuthorized(Request baseRequest, boolean isRetry, MapContracts.ApiCallback<String> callback) {
        tokenProvider.getFreshIdToken(new MapContracts.AuthTokenProvider.TokenCallback() {
            @Override
            public void onSuccess(String bearerToken) {
                Request authed = baseRequest.newBuilder()
                        .header("Authorization", "Bearer " + bearerToken)
                        .header("Cache-Control", "no-store")
                        .build();

                http.newCall(authed).enqueue(new Callback() {
                    @Override
                    public void onFailure(@NonNull Call call, @NonNull IOException e) {
                        callback.onError(503, "NETWORK_ERROR", "Network unreachable; showing cached map.");
                    }

                    @Override
                    public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                        String raw = response.body() != null ? response.body().string() : "";
                        if (response.code() == 401 && !isRetry) {
                            response.close();
                            executeAuthorized(baseRequest, true, callback);
                            return;
                        }
                        if (!response.isSuccessful()) {
                            String errCode = "HTTP_" + response.code();
                            String errMsg = "Request failed (" + response.code() + ").";
                            try {
                                JsonObject err = JsonParser.parseString(raw).getAsJsonObject();
                                if (err.has("code")) errCode = err.get("code").getAsString();
                                if (err.has("message")) errMsg = err.get("message").getAsString();
                            } catch (Exception ignored) {}
                            callback.onError(response.code(), errCode, errMsg);
                            return;
                        }
                        callback.onSuccess(raw);
                    }
                });
            }

            @Override
            public void onError(String message) {
                callback.onError(401, "AUTH_ERROR", message);
            }
        });
    }

    private static List<ZoneRecord> parseZonesJson(String json) {
        JsonElement root = JsonParser.parseString(json);
        JsonArray arr;
        if (root.isJsonArray()) {
            arr = root.getAsJsonArray();
        } else {
            JsonObject obj = root.getAsJsonObject();
            arr = obj.has("items") ? obj.getAsJsonArray("items") : obj.getAsJsonArray("zones");
        }
        List<ZoneRecord> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement el : arr) {
            out.add(parseSingleZoneObject(el.getAsJsonObject()));
        }
        return out;
    }

    private static ZoneRecord parseSingleZoneJson(String json) {
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        if (obj.has("zone") && obj.get("zone").isJsonObject()) {
            obj = obj.getAsJsonObject("zone");
        }
        return parseSingleZoneObject(obj);
    }

    private static ZoneRecord parseSingleZoneObject(JsonObject obj) {
        String id = obj.get("id").getAsString();
        ZoneCategory category = ZoneCategory.fromApi(optString(obj, "category", "other"));
        ZoneState state = ZoneState.fromApi(optString(obj, "state", "community_reported"));
        double lat = obj.has("lat") ? obj.get("lat").getAsDouble() : 0.0;
        double lng = obj.has("lng") ? obj.get("lng").getAsDouble() : 0.0;
        int radius = obj.has("radius_m") ? obj.get("radius_m").getAsInt() : 35;
        int count = obj.has("visible_count") ? obj.get("visible_count").getAsInt() : 1;
        String updated = optString(obj, "updated_at", "");

        List<ZoneReportSummary> reports = new ArrayList<>();
        if (obj.has("reports") && obj.get("reports").isJsonArray()) {
            for (JsonElement rEl : obj.getAsJsonArray("reports")) {
                JsonObject rObj = rEl.getAsJsonObject();
                reports.add(new ZoneReportSummary(
                        optString(rObj, "report_id", ""),
                        rObj.has("photo_available") && rObj.get("photo_available").getAsBoolean(),
                        optString(rObj, "captured_at", "")
                ));
            }
        }
        return new ZoneRecord(id, category, state, lat, lng, radius, count, updated, reports);
    }

    private static String optString(JsonObject obj, String key, String fallback) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : fallback;
    }
}
