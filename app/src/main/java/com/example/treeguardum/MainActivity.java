package com.example.treeguardum;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.admin.AdminActivity;
import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;
import com.example.treeguardum.core.DebugSessionControls;
import com.example.treeguardum.core.SessionProfile;
import com.google.android.material.button.MaterialButton;

public class MainActivity extends AppCompatActivity {

    private int generation;
    private AppContainer container;
    private TextView sessionStatusView;
    private TextView errorView;
    private ProgressBar progressBar;
    private MaterialButton adminButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        container = AppContainer.getInstance();
        if (!container.getSessionProvider().isSignedIn()) {
            DebugSessionControls.installSessionProvider(container);
        }

        sessionStatusView = findViewById(R.id.text_session_status);
        errorView = findViewById(R.id.text_session_error);
        progressBar = findViewById(R.id.progress_session);
        adminButton = findViewById(R.id.button_open_admin);
        LinearLayout debugContainer = findViewById(R.id.container_debug_controls);

        adminButton.setOnClickListener(v ->
                startActivity(new Intent(this, AdminActivity.class)));

        DebugSessionControls.attach(this, debugContainer, this::refreshSession);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSession();
    }

    private void refreshSession() {
        int run = ++generation;
        container.setCurrentProfile(null);
        errorView.setVisibility(View.GONE);
        adminButton.setVisibility(View.GONE);

        if (!container.getSessionProvider().isSignedIn()) {
            container.setCurrentProfile(null);
            progressBar.setVisibility(View.GONE);
            sessionStatusView.setText(R.string.session_signed_out);
            return;
        }

        progressBar.setVisibility(View.VISIBLE);
        sessionStatusView.setText(R.string.session_checking);
        container.getIoExecutor().execute(() -> {
            try {
                SessionProfile profile = container.getApiClient().getMe();
                container.getMainHandler().post(() -> {
                    if (run != generation || isFinishing() || isDestroyed()) {
                        return;
                    }
                    progressBar.setVisibility(View.GONE);
                    container.setCurrentProfile(profile);
                    String role = profile.displayRole() != null ? profile.displayRole() : "Unknown";
                    sessionStatusView.setText(getString(R.string.session_signed_in, role));
                    adminButton.setVisibility(profile.isAdmin() ? View.VISIBLE : View.GONE);
                });
            } catch (ApiError error) {
                container.getMainHandler().post(() -> {
                    if (run != generation || isFinishing() || isDestroyed()) {
                        return;
                    }
                    progressBar.setVisibility(View.GONE);
                    sessionStatusView.setText(R.string.session_unavailable);
                    errorView.setText(error.getMessage());
                    errorView.setVisibility(View.VISIBLE);
                });
            }
        });
    }
}
