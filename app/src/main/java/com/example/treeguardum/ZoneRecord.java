package com.example.treeguardum.map;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class ZoneRecord {
    public final String id;
    public final ZoneCategory category;
    public final ZoneState state;
    public final double lat;
    public final double lng;
    public final int radiusMeters;
    public final int visibleCount;
    public final String updatedAtIso;
    public final List<ZoneReportSummary> reports;

    public ZoneRecord(
            String id,
            ZoneCategory category,
            ZoneState state,
            double lat,
            double lng,
            int radiusMeters,
            int visibleCount,
            String updatedAtIso,
            List<ZoneReportSummary> reports
    ) {
        this.id = Objects.requireNonNull(id);
        this.category = Objects.requireNonNull(category);
        this.state = Objects.requireNonNull(state);
        this.lat = lat;
        this.lng = lng;
        this.radiusMeters = radiusMeters > 0 ? radiusMeters : 35;
        this.visibleCount = Math.max(0, visibleCount);
        this.updatedAtIso = updatedAtIso;
        this.reports = reports != null ? reports : Collections.emptyList();
    }

    public String badgeText() {
        return String.format(
                Locale.US,
                "%s · %d %s",
                state.label,
                visibleCount,
                visibleCount == 1 ? "report" : "reports"
        );
    }
}
