package com.example.treeguardum.report;

import java.util.*;
import java.text.SimpleDateFormat;
import com.google.gson.Gson;

public final class ReportData {
    public static final String[] TYPES = {"leaning_tree","broken_branch","fallen_tree","blocked_road","other"};
    public static final long DAY = 86400000L;
    public static final Gson JSON = new com.google.gson.GsonBuilder().serializeNulls().create();
    public String report_id, captured_at, location_source, category, note;
    public String ai_category, model_version, fallback_reason, photo_share_consent_version;
    public Double accuracy_m, ai_score;
    public double lat, lng;

    public static String utc(long time) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(time));
    }

    public static boolean fresh(long time, long now) {
        return time >= now - DAY && time <= now + 300000L;
    }

    public static boolean retryable(int status) {
        return status == 0 || status == 408 || status == 429 || status >= 500;
    }

    static String label(String key) {
        if (key == null || key.isEmpty()) return "Unknown";
        return key.substring(0,1).toUpperCase(Locale.ROOT) + key.substring(1).replace('_',' ');
    }

    public static class Receipt {
        public String report_id, zone_id, zone_state, visibility, received_at, category, captured_at;
        public boolean photo_hidden;
    }

    public static class Page {
        public List<Receipt> reports;
        public String next_cursor;
    }
}
