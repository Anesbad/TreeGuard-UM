package com.example.treeguardum.map;

import androidx.annotation.Nullable;

public enum ZoneCategory {
    LEANING_TREE("leaning_tree", "Leaning tree"),
    BROKEN_BRANCH("broken_branch", "Broken branch"),
    FALLEN_TREE("fallen_tree", "Fallen tree"),
    BLOCKED_ROAD("blocked_road", "Blocked road"),
    OTHER("other", "Other");

    public final String apiValue;
    public final String label;

    ZoneCategory(String apiValue, String label) {
        this.apiValue = apiValue;
        this.label = label;
    }

    public static ZoneCategory fromApi(@Nullable String raw) {
        if (raw == null) return OTHER;
        for (ZoneCategory c : values()) {
            if (c.apiValue.equalsIgnoreCase(raw)) return c;
        }
        return OTHER;
    }
}
