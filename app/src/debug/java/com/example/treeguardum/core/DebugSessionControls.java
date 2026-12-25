package com.example.treeguardum.core;

import android.content.Context;

import com.example.treeguardum.R;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textview.MaterialTextView;

/**
 * Debug-only fixture account selector backed by {@code tools/admin-demo}.
 * Placed under {@code src/debug/} so fixture bearer tokens are excluded from release builds.
 */
public final class DebugSessionControls {
    private static final String TOKEN_ADMIN = "treeguard-fixture-admin";
    private static final String TOKEN_REPORTER = "treeguard-fixture-reporter";

    private static volatile String activeToken;

    public static void restore(Context context, AppContainer container) {
        if (!"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl())) return;
        String role = context.getSharedPreferences("fixture",0).getString("role","");
        activeToken = role.equals("reporter") ? TOKEN_REPORTER : role.equals("admin") ? TOKEN_ADMIN : null;
        installSessionProvider(container);
    }

    private DebugSessionControls() {
    }

    public static void installSessionProvider(@NonNull AppContainer container) {
        if (!"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl())) return;
        container.setSessionProvider(new AuthSessionProvider() {
            @Nullable
            @Override
            public String getAccessToken() {
                return activeToken;
            }

            @Override public String cachedUid() { return TOKEN_REPORTER.equals(activeToken) ? "demo-reporter" : TOKEN_ADMIN.equals(activeToken) ? "demo-admin" : null; }

            @Override
            public void clearSession() {
                activeToken = null;
            }
        });
    }

    public static void attach(
            @NonNull Context context,
            @NonNull LinearLayout host,
            @NonNull Runnable onSessionChanged
    ) {
        host.removeAllViews();
        if (!"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl())) {
            host.setVisibility(View.GONE);
            return;
        }
        host.setVisibility(View.VISIBLE);

        MaterialTextView heading = new MaterialTextView(context);
        heading.setText(R.string.fixture_heading);
        heading.setPadding(0, 0, 0, dp(context, 8));
        host.addView(heading);

        MaterialTextView endpoint = new MaterialTextView(context);
        endpoint.setText(context.getString(R.string.fixture_info));
        endpoint.setPadding(0, 0, 0, dp(context, 12));
        host.addView(endpoint);

        host.addView(createButton(context, "Use fixture Admin", () -> {
            activeToken = TOKEN_ADMIN;
            context.getSharedPreferences("fixture",0).edit().putString("role","admin").apply();
            onSessionChanged.run();
        }));
        host.addView(createButton(context, "Use fixture Reporter", () -> {
            activeToken = TOKEN_REPORTER;
            context.getSharedPreferences("fixture",0).edit().putString("role","reporter").apply();
            onSessionChanged.run();
        }));
        host.addView(createButton(context, "Sign out", () -> {
            activeToken = null;
            context.getSharedPreferences("fixture",0).edit().putString("role","").apply();
            onSessionChanged.run();
        }));
    }

    private static MaterialButton createButton(
            @NonNull Context context,
            @NonNull String label,
            @NonNull Runnable onClick
    ) {
        MaterialButton button = new MaterialButton(
                context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
        );
        button.setText(label);
        button.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(context, 8);
        button.setLayoutParams(lp);
        button.setOnClickListener(v -> onClick.run());
        return button;
    }

    private static int dp(@NonNull Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
