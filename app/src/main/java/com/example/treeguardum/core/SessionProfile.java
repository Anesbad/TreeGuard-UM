package com.example.treeguardum.core;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

/**
 * Response DTO for {@code GET /v1/me}.
 */
public final class SessionProfile {
    @SerializedName("uid")
    public String uid;

    @SerializedName("role")
    public String role;

    @SerializedName("unread_alerts")
    public int unreadAlerts;

    public boolean isAdmin() {
        return "admin".equalsIgnoreCase(role);
    }

    @Nullable
    public String displayRole() {
        if (role == null || role.trim().isEmpty()) {
            return null;
        }
        return isAdmin() ? "Admin" : "Reporter";
    }
}
