package com.example.treeguardum.core;

import androidx.annotation.Nullable;

/**
 * Integration seam for M1 (Firebase Authentication) to supply bearer tokens
 * without coupling feature modules to the identity SDK.
 *
 * <p>Methods may be called on background threads.</p>
 */
public interface AuthSessionProvider {

    /**
     * Returns the current ID/access token, or {@code null} when signed out.
     */
    @Nullable
    String getAccessToken();

    /**
     * Attempts to refresh the token once after a {@code 401} response.
     * Return a new non-empty token to retry the request once, or {@code null}
     * to require sign-in.
     */
    @Nullable
    default String refreshAccessToken() {
        return null;
    }

    /**
     * Clears any local session token on sign-out.
     */
    default void clearSession() {
    }

    default String cachedUid() { return null; }

    default boolean isSignedIn() {
        String token = getAccessToken();
        return token != null && !token.trim().isEmpty();
    }
}
