package com.example.treeguardum.admin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable filter and sort specification for {@code GET /v1/admin/reports} (FR6.1).
 */
public final class AdminQueueFilter {
    public static final String SORT_NEWEST = "newest";
    public static final String SORT_OLDEST = "oldest";
    public static final int DEFAULT_WINDOW_DAYS = 7;

    @Nullable
    public final String status;
    @Nullable
    public final String category;
    @Nullable
    public final String area;
    @NonNull
    public final String sort;
    public final int windowDays;

    public AdminQueueFilter(
            @Nullable String status,
            @Nullable String category,
            @Nullable String area,
            @Nullable String sort,
            int windowDays
    ) {
        this.status = emptyToNull(status);
        this.category = emptyToNull(category);
        this.area = emptyToNull(area);
        this.sort = SORT_OLDEST.equals(sort) ? SORT_OLDEST : SORT_NEWEST;
        this.windowDays = Math.max(AdminDateWindow.MIN_DAYS, Math.min(AdminDateWindow.MAX_DAYS, windowDays));
    }

    @NonNull
    public static AdminQueueFilter defaults() {
        return new AdminQueueFilter(null, null, null, SORT_NEWEST, DEFAULT_WINDOW_DAYS);
    }

    @NonNull
    public AdminQueueFilter withStatus(@Nullable String newStatus) {
        return new AdminQueueFilter(newStatus, category, area, sort, windowDays);
    }

    public int activeFilterCount() {
        int count = 0;
        if (status != null) count++;
        if (category != null) count++;
        if (area != null) count++;
        if (!SORT_NEWEST.equals(sort)) count++;
        if (windowDays != DEFAULT_WINDOW_DAYS) count++;
        return count;
    }

    public boolean hasActiveFilters() {
        return activeFilterCount() > 0;
    }

    @NonNull
    public Map<String, String> toQueryMap(
            @NonNull AdminDateWindow window,
            @Nullable AdminModels.AdminCursor cursor
    ) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("from", window.fromIso);
        query.put("to", window.toIso);
        query.put("sort", sort);
        if (status != null) {
            query.put("status", status);
        }
        if (category != null) {
            query.put("category", category);
        }
        if (area != null) {
            query.put("area", area);
        }
        if (cursor != null && cursor.at != null && cursor.id != null) {
            query.put("cursor_at", cursor.at);
            query.put("cursor_id", cursor.id);
        }
        return query;
    }

    @Nullable
    private static String emptyToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AdminQueueFilter)) return false;
        AdminQueueFilter that = (AdminQueueFilter) o;
        return windowDays == that.windowDays
                && Objects.equals(status, that.status)
                && Objects.equals(category, that.category)
                && Objects.equals(area, that.area)
                && sort.equals(that.sort);
    }

    @Override
    public int hashCode() {
        return Objects.hash(status, category, area, sort, windowDays);
    }
}
