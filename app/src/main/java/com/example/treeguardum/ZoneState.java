package com.example.treeguardum.map;

import androidx.annotation.Nullable;

public enum ZoneState {
    COMMUNITY_REPORTED("community_reported", "Community reported"),
    CORROBORATED("corroborated", "Corroborated by users"),
    RESOLVED("resolved", "Resolved"),
    EXPIRED("expired", "Expired");

    public final String apiValue;
    public final String label;

    ZoneState(String apiValue, String label) {
        this.apiValue = apiValue;
        this.label = label;
    }

    public static ZoneState fromApi(@Nullable String raw) {
        if (raw == null) return COMMUNITY_REPORTED;
        for (ZoneState s : values()) {
            if (s.apiValue.equalsIgnoreCase(raw)) return s;
        }
        return COMMUNITY_REPORTED;
    }

    public boolean isActiveOnMap() {
        return this == COMMUNITY_REPORTED || this == CORROBORATED;
    }
}
