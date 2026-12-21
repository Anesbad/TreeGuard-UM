package com.example.treeguardum.admin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;
import java.util.Collections;
import java.util.List;

/**
 * DTOs matching the M6 {@code /v1/admin/*} API contract defined in
 * {@code supabase/admin/install.sql} and {@code supabase/functions/_shared/admin.ts}.
 */
public final class AdminModels {
    private AdminModels() {
    }

    public static final class AdminFlag implements Serializable {
        @SerializedName("id")
        public String id;

        @SerializedName("reason")
        public String reason;
    }

    public static final class AdminArea implements Serializable {
        @SerializedName("id")
        public String id;

        @SerializedName("label")
        public String label;
    }

    public static final class AdminCursor implements Serializable {
        @SerializedName("at")
        public String at;

        @SerializedName("id")
        public String id;
    }

    public static final class AdminReportItem implements Serializable {
        @SerializedName("id")
        public String id;

        @SerializedName("zone_id")
        public String zoneId;

        @SerializedName("category")
        public String category;

        @SerializedName("received_at")
        public String receivedAt;

        @SerializedName("visibility")
        public String visibility;

        @Nullable
        @SerializedName("note")
        public String note;

        @SerializedName("area_id")
        public String areaId;

        @SerializedName("area")
        public String area;

        @SerializedName("zone_state")
        public String zoneState;

        @SerializedName("has_photo")
        public boolean hasPhoto;

        @SerializedName("photo_hidden")
        public boolean photoHidden;

        @Nullable
        @SerializedName("flags")
        public List<AdminFlag> flags;

        @NonNull
        public List<AdminFlag> safeFlags() {
            return flags == null ? Collections.emptyList() : flags;
        }

        public boolean hasOpenFlags() {
            return !safeFlags().isEmpty();
        }
    }

    public static final class AdminQueueResponse {
        @Nullable
        @SerializedName("reports")
        public List<AdminReportItem> reports;

        @Nullable
        @SerializedName("next")
        public AdminCursor next;

        @Nullable
        @SerializedName("areas")
        public List<AdminArea> areas;

        @NonNull
        public List<AdminReportItem> safeReports() {
            return reports == null ? Collections.emptyList() : reports;
        }

        @NonNull
        public List<AdminArea> safeAreas() {
            return areas == null ? Collections.emptyList() : areas;
        }
    }

    public static final class AdminActionRequest {
        @SerializedName("action")
        public final String action;

        @SerializedName("reason")
        public final String reason;

        @Nullable
        @SerializedName("flag_id")
        public final String flagId;

        public AdminActionRequest(@NonNull String action, @NonNull String reason, @Nullable String flagId) {
            this.action = action;
            this.reason = reason;
            this.flagId = flagId;
        }
    }

    public static final class AdminResolveRequest {
        @SerializedName("reason")
        public final String reason;

        public AdminResolveRequest(@NonNull String reason) {
            this.reason = reason;
        }
    }

    public static final class AdminActionResponse {
        @SerializedName("changed")
        public boolean changed;

        @SerializedName("zone_id")
        public String zoneId;

        @SerializedName("zone_state")
        public String zoneState;
    }

    public static final class AdminPhotoResponse {
        @Nullable
        @SerializedName("url")
        public String url;

        @Nullable
        @SerializedName("expires_at")
        public String expiresAt;
    }

    public static final class AdminStatsBucket {
        @SerializedName("category")
        public String category;

        @SerializedName("area")
        public String area;

        @SerializedName("status")
        public String status;

        @SerializedName("count")
        public int count;
    }

    public static final class AdminStatsResponse {
        @SerializedName("from")
        public String from;

        @SerializedName("to")
        public String to;

        @SerializedName("total_reports")
        public int totalReports;

        @SerializedName("resolved_count")
        public int resolvedCount;

        @SerializedName("expired_count")
        public int expiredCount;

        @Nullable
        @SerializedName("median_minutes")
        public Double medianMinutes;

        @Nullable
        @SerializedName("buckets")
        public List<AdminStatsBucket> buckets;

        @NonNull
        public List<AdminStatsBucket> safeBuckets() {
            return buckets == null ? Collections.emptyList() : buckets;
        }
    }
}
