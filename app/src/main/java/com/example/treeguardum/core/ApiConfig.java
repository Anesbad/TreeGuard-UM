package com.example.treeguardum.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.treeguardum.BuildConfig;

/**
 * Provides the normalized TreeGuard API base URL (no trailing slash).
 */
public final class ApiConfig {
    private ApiConfig() {
    }

    @NonNull
    public static String baseUrl() {
        return normalizeBaseUrl(BuildConfig.API_BASE_URL);
    }

    @NonNull
    public static String normalizeBaseUrl(@Nullable String rawUrl) {
        if (rawUrl == null) {
            throw new IllegalArgumentException("API base URL must not be null");
        }
        String trimmed = rawUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("API base URL must not be empty");
        }
        return trimmed;
    }
}
