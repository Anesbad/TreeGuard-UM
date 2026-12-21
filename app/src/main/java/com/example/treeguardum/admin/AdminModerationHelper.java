package com.example.treeguardum.admin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java rules for FR6.2 moderation availability, reason codes,
 * and idempotency-key reuse across retries.
 */
public final class AdminModerationHelper {
    public static final String ACTION_HIDE_PHOTO = "hide_photo";
    public static final String ACTION_HIDE_REPORT = "hide_report";
    public static final String ACTION_REMOVE_REPORT = "remove_report";
    public static final String ACTION_DISMISS_FLAG = "dismiss_flag";
    public static final String ACTION_RESOLVE = "resolve";

    public static final String REASON_FLAG_REVIEWED = "flag_reviewed";
    public static final String REASON_HAZARD_CLEARED = "hazard_cleared";

    public static final String[] MODERATION_REASONS = {
            "personal_info",
            "unrelated",
            "unsafe_content",
            "invalid_report"
    };

    private String pendingSignature;
    private String pendingKey;

    public static boolean canHidePhoto(@NonNull AdminModels.AdminReportItem item) {
        return item.hasPhoto && !item.photoHidden && !"removed".equals(item.visibility);
    }

    public static boolean canHideReport(@NonNull AdminModels.AdminReportItem item) {
        return "visible".equals(item.visibility);
    }

    public static boolean canRemoveReport(@NonNull AdminModels.AdminReportItem item) {
        return !"removed".equals(item.visibility);
    }

    public static boolean canResolveZone(@Nullable String zoneState) {
        return "community_reported".equals(zoneState) || "corroborated".equals(zoneState);
    }

    public static boolean isValidModerationReason(@Nullable String reason) {
        if (reason == null) {
            return false;
        }
        for (String candidate : MODERATION_REASONS) {
            if (candidate.equals(reason)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns a stable idempotency UUID for the same logical operation until
     * {@link #clearPendingKey()} is called (e.g. after success or terminal 4xx).
     */
    @NonNull
    public String keyFor(
            @NonNull String targetId,
            @NonNull String action,
            @NonNull String reason,
            @Nullable String flagId
    ) {
        String signature = targetId + "|" + action + "|" + reason + "|" + (flagId == null ? "" : flagId);
        if (!Objects.equals(signature, pendingSignature) || pendingKey == null) {
            pendingSignature = signature;
            pendingKey = UUID.randomUUID().toString();
        }
        return pendingKey;
    }

    public void clearPendingKey() {
        pendingSignature = null;
        pendingKey = null;
    }
}
