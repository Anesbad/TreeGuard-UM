package com.example.treeguardum.core;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;

/**
 * Release no-op: fixture accounts are never bundled in release builds.
 * M1 will attach Firebase Auth via {@link AppContainer#setSessionProvider}.
 */
public final class DebugSessionControls {
    public static void restore(Context context, AppContainer container) {}

    private DebugSessionControls() {
    }

    public static void installSessionProvider(@NonNull AppContainer container) {
        // Intentionally empty in release; M1 installs Firebase Auth here.
    }

    public static void attach(
            @NonNull Context context,
            @NonNull LinearLayout host,
            @NonNull Runnable onSessionChanged
    ) {
        host.removeAllViews();
        host.setVisibility(View.GONE);
    }
}
