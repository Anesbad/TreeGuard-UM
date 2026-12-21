package com.example.treeguardum.admin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.treeguardum.core.ApiClient;
import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.BinaryResponse;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Data access layer for M6 Admin Triage (FR6.1–FR6.3).
 */
public final class AdminRepository {
    private final ApiClient apiClient;

    public AdminRepository(@NonNull ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    @NonNull
    public AdminModels.AdminQueueResponse fetchQueue(
            @NonNull AdminQueueFilter filter,
            @NonNull AdminDateWindow window,
            @Nullable AdminModels.AdminCursor cursor
    ) throws ApiError {
        Map<String, String> query = filter.toQueryMap(window, cursor);
        return apiClient.getJson("/admin/reports", query, AdminModels.AdminQueueResponse.class);
    }

    @NonNull
    public AdminModels.AdminActionResponse moderateReport(
            @NonNull String reportId,
            @NonNull AdminModels.AdminActionRequest request,
            @NonNull String idempotencyKey
    ) throws ApiError {
        return apiClient.postJson(
                "/admin/reports/" + reportId + "/actions",
                request,
                idempotencyKey,
                AdminModels.AdminActionResponse.class
        );
    }

    @NonNull
    public AdminModels.AdminActionResponse resolveZone(
            @NonNull String zoneId,
            @NonNull String idempotencyKey
    ) throws ApiError {
        return apiClient.postJson(
                "/admin/zones/" + zoneId + "/resolve",
                new AdminModels.AdminResolveRequest("hazard_cleared"),
                idempotencyKey,
                AdminModels.AdminActionResponse.class
        );
    }

    @NonNull
    public AdminModels.AdminPhotoResponse fetchReportPhoto(@NonNull String reportId) throws ApiError {
        return apiClient.getJson(
                "/reports/" + reportId + "/photo",
                Collections.emptyMap(),
                AdminModels.AdminPhotoResponse.class
        );
    }

    @NonNull
    public AdminModels.AdminStatsResponse fetchStats(@NonNull AdminDateWindow window) throws ApiError {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("from", window.fromIso);
        query.put("to", window.toIso);
        return apiClient.getJson("/admin/stats", query, AdminModels.AdminStatsResponse.class);
    }

    @NonNull
    public BinaryResponse downloadStatsCsv(@NonNull AdminDateWindow window) throws ApiError {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("from", window.fromIso);
        query.put("to", window.toIso);
        return apiClient.getBytes("/admin/stats.csv", query, "text/csv");
    }
}
