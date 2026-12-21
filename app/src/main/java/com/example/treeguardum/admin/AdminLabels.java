package com.example.treeguardum.admin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Plain-language labels and timestamp formatting for M6 admin screens.
 * Ensures status/category cues always carry readable text alongside colour/icons.
 */
public final class AdminLabels {
    private static final String[] PARSE_PATTERNS = {
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
    };

    private AdminLabels() {
    }

    @NonNull
    public static String category(@Nullable String raw) {
        if (raw == null) {
            return "Unknown category";
        }
        switch (raw) {
            case "leaning_tree":
                return "Leaning tree";
            case "broken_branch":
                return "Broken branch";
            case "fallen_tree":
                return "Fallen tree";
            case "blocked_road":
                return "Blocked road";
            case "other":
                return "Other";
            default:
                return humanize(raw);
        }
    }

    @NonNull
    public static String visibility(@Nullable String raw) {
        if (raw == null) {
            return "Unknown";
        }
        switch (raw) {
            case "visible":
                return "Visible";
            case "hidden":
                return "Hidden";
            case "removed":
                return "Removed";
            case "flagged":
                return "Flagged";
            default:
                return humanize(raw);
        }
    }

    @NonNull
    public static String zoneState(@Nullable String raw) {
        if (raw == null) {
            return "Unknown";
        }
        switch (raw) {
            case "community_reported":
                return "Community reported";
            case "corroborated":
                return "Corroborated";
            case "resolved":
                return "Resolved";
            case "expired":
                return "Expired";
            case "removed":
                return "Removed";
            default:
                return humanize(raw);
        }
    }

    @NonNull
    public static String flagReason(@Nullable String raw) {
        if (raw == null) {
            return "Review requested";
        }
        switch (raw) {
            case "personal_info":
                return "Personal info";
            case "unrelated":
                return "Unrelated photo";
            case "unsafe_content":
                return "Unsafe content";
            case "invalid_report":
                return "Invalid report";
            case "flag_reviewed":
                return "Flag reviewed";
            case "hazard_cleared":
                return "Hazard cleared";
            default:
                return humanize(raw);
        }
    }

    @NonNull
    public static String sortOrder(@Nullable String raw) {
        return "oldest".equals(raw) ? "Oldest first" : "Newest first";
    }

    @NonNull
    public static String formatTimestamp(@Nullable String iso) {
        if (iso == null || iso.trim().isEmpty()) {
            return "Unknown time";
        }
        Date parsed = parseIso(iso.trim());
        if (parsed == null) {
            return iso;
        }
        SimpleDateFormat out = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault());
        return out.format(parsed);
    }

    @Nullable
    static Date parseIso(@NonNull String raw) {
        // Normalize PostgreSQL +00 offset or fractional digits > 3 for API 24 SimpleDateFormat.
        String normalized = raw;
        if (normalized.matches(".*[+-]\\d{2}$")) {
            normalized = normalized + ":00";
        }
        int dot = normalized.indexOf('.');
        if (dot >= 0) {
            int tzStart = Math.max(normalized.indexOf('Z', dot),
                    Math.max(normalized.indexOf('+', dot), normalized.indexOf('-', dot)));
            if (tzStart > dot) {
                String frac = normalized.substring(dot + 1, tzStart);
                if (frac.length() > 3) {
                    frac = frac.substring(0, 3);
                } else {
                    while (frac.length() < 3) {
                        frac = frac + "0";
                    }
                }
                normalized = normalized.substring(0, dot + 1) + frac + normalized.substring(tzStart);
            }
        }
        for (String pattern : PARSE_PATTERNS) {
            SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.US);
            if (pattern.endsWith("'Z'")) {
                fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            }
            fmt.setLenient(false);
            try {
                return fmt.parse(normalized);
            } catch (ParseException ignored) {
                // Try next pattern.
            }
        }
        return null;
    }

    @NonNull
    private static String humanize(@NonNull String value) {
        String spaced = value.replace('_', ' ').trim();
        if (spaced.isEmpty()) {
            return "Unknown";
        }
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
