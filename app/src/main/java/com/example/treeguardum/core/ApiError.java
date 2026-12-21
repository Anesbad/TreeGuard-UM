package com.example.treeguardum.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;

/**
 * Typed error representing network, timeout, HTTP, or API-envelope failures.
 */
public final class ApiError extends IOException {
    private final int statusCode;
    private final String code;
    private final String requestId;
    private final int retryAfterSeconds;

    public ApiError(
            int statusCode,
            @NonNull String code,
            @NonNull String message,
            @Nullable String requestId,
            int retryAfterSeconds,
            @Nullable Throwable cause
    ) {
        super(message, cause);
        this.statusCode = statusCode;
        this.code = code;
        this.requestId = requestId;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static ApiError offline(@NonNull Throwable cause) {
        return new ApiError(
                0,
                "NETWORK_ERROR",
                "Unable to reach the server. Check your connection and try again.",
                null,
                0,
                cause
        );
    }

    public static ApiError timeout(@NonNull Throwable cause) {
        return new ApiError(
                0,
                "REQUEST_TIMEOUT",
                "The request timed out. Please try again.",
                null,
                0,
                cause
        );
    }

    public static ApiError signedOut() {
        return new ApiError(
                401,
                "SIGN_IN_REQUIRED",
                "Sign in with a verified account to continue.",
                null,
                0,
                null
        );
    }

    public int getStatusCode() {
        return statusCode;
    }

    @NonNull
    public String getCode() {
        return code;
    }

    @Nullable
    public String getRequestId() {
        return requestId;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public boolean isOffline() {
        return statusCode == 0;
    }

    public boolean isUnauthorized() {
        return statusCode == 401;
    }

    public boolean isForbidden() {
        return statusCode == 403;
    }

    public boolean isConflict() {
        return statusCode == 409;
    }
}
