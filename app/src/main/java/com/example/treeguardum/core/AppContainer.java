package com.example.treeguardum.core;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Process-scoped dependency holder shared across modules.
 * M1 can replace the session provider with Firebase Auth via {@link #setSessionProvider}.
 */
public final class AppContainer {
    private static final Object LOCK = new Object();
    private static volatile AppContainer instance;

    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile MutableSessionProvider sessionProvider;
    private volatile ApiClient apiClient;
    private volatile SessionProfile currentProfile;

    private AppContainer() {
        this.sessionProvider = new MutableSessionProvider(null);
        this.apiClient = new ApiClient(ApiConfig.baseUrl(), this.sessionProvider);
    }

    @NonNull
    public static AppContainer getInstance() {
        AppContainer local = instance;
        if (local == null) {
            synchronized (LOCK) {
                local = instance;
                if (local == null) {
                    local = new AppContainer();
                    instance = local;
                }
            }
        }
        return local;
    }

    public void setSessionProvider(@NonNull AuthSessionProvider provider) {
        this.sessionProvider.setDelegate(provider);
        this.currentProfile = null;
    }

    @NonNull
    public AuthSessionProvider getSessionProvider() {
        return sessionProvider;
    }

    @NonNull
    public ApiClient getApiClient() {
        return apiClient;
    }

    @NonNull
    public ExecutorService getIoExecutor() {
        return ioExecutor;
    }

    @NonNull
    public Handler getMainHandler() {
        return mainHandler;
    }

    @Nullable
    public SessionProfile getCurrentProfile() {
        return currentProfile;
    }

    public void setCurrentProfile(@Nullable SessionProfile profile) {
        this.currentProfile = profile;
    }

    public void clearSession() {
        this.sessionProvider.clearSession();
        this.currentProfile = null;
    }

    private static final class MutableSessionProvider implements AuthSessionProvider {
        @Nullable
        private volatile AuthSessionProvider delegate;

        MutableSessionProvider(@Nullable AuthSessionProvider delegate) {
            this.delegate = delegate;
        }

        void setDelegate(@Nullable AuthSessionProvider delegate) {
            this.delegate = delegate;
        }

        @Nullable
        @Override
        public String getAccessToken() {
            AuthSessionProvider d = delegate;
            return d == null ? null : d.getAccessToken();
        }

        @Nullable
        @Override
        public String refreshAccessToken() {
            AuthSessionProvider d = delegate;
            return d == null ? null : d.refreshAccessToken();
        }

        @Override public String cachedUid() { AuthSessionProvider d=delegate; return d==null ? null : d.cachedUid(); }

        @Override
        public void clearSession() {
            AuthSessionProvider d = delegate;
            if (d != null) {
                d.clearSession();
            }
        }
    }
}
