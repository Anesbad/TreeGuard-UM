package com.example.treeguardum.map;

public enum FlagReason {
    PERSONAL_INFO("personal_info", "Contains faces, plates, or personal info"),
    UNRELATED("unrelated", "Unrelated to campus hazard"),
    UNSAFE_CONTENT("unsafe_content", "Unsafe or inappropriate content");

    public final String apiValue;
    public final String label;

    FlagReason(String apiValue, String label) {
        this.apiValue = apiValue;
        this.label = label;
    }
}
