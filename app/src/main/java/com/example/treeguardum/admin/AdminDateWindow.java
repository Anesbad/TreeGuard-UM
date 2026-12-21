package com.example.treeguardum.admin;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Generates UTC ISO-8601 date ranges bounded to the M6 30-day API limit.
 */
public final class AdminDateWindow {
    public static final int MIN_DAYS = 1;
    public static final int MAX_DAYS = 30;
    private static final long MILLIS_PER_DAY = 86_400_000L;

    public final String fromIso;
    public final String toIso;

    public AdminDateWindow(@NonNull String fromIso, @NonNull String toIso) {
        this.fromIso = fromIso;
        this.toIso = toIso;
    }

    @NonNull
    public static AdminDateWindow lastDays(int days) {
        return lastDaysFrom(days, System.currentTimeMillis());
    }

    @NonNull
    public static AdminDateWindow lastDaysFrom(int days, long nowMillis) {
        int clamped = Math.max(MIN_DAYS, Math.min(MAX_DAYS, days));
        long spanMillis = clamped * MILLIS_PER_DAY;
        // Exclusive upper bound. Round up so the current second is included.
        long endMillis = nowMillis + 1000L;
        long startMillis = endMillis - spanMillis;
        return new AdminDateWindow(formatUtc(startMillis), formatUtc(endMillis));
    }

    @NonNull
    public static String formatUtc(long millis) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date(millis));
    }
}
