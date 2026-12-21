package com.example.treeguardum.admin;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.R;
import com.example.treeguardum.core.AppContainer;
import com.example.treeguardum.core.SessionProfile;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/**
 * Host activity for M6 Admin Triage (FR6.1 queue, FR6.2 review, FR6.3 statistics).
 * Server-side RPCs enforce active admin role on every request; this activity also
 * checks local session state as a UI gate.
 */
public final class AdminActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AppContainer container = AppContainer.getInstance();
        SessionProfile profile = container.getCurrentProfile();
        if (!container.getSessionProvider().isSignedIn() || (profile == null || !profile.isAdmin())) {
            Toast.makeText(this, R.string.admin_access_denied_title, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_admin);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.admin_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.admin_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        BottomNavigationView bottomNav = findViewById(R.id.admin_bottom_nav);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.admin_fragment_container, new AdminQueueFragment())
                    .commit();
        }

        if (getSupportFragmentManager().findFragmentById(R.id.admin_fragment_container)
                instanceof AdminStatsFragment) toolbar.setTitle(R.string.admin_tab_stats);

        bottomNav.setOnItemSelectedListener(item -> {
            if (container.getCurrentProfile() == null || !container.getCurrentProfile().isAdmin()) {
                finish();
                return false;
            }
            int id = item.getItemId();
            if (id == R.id.nav_admin_queue) {
                toolbar.setTitle(R.string.admin_title);
                if (!(getSupportFragmentManager().findFragmentById(R.id.admin_fragment_container)
                        instanceof AdminQueueFragment)) {
                    getSupportFragmentManager().beginTransaction()
                            .replace(R.id.admin_fragment_container, new AdminQueueFragment())
                            .commit();
                }
                return true;
            }
            if (id == R.id.nav_admin_stats) {
                toolbar.setTitle(R.string.admin_tab_stats);
                if (!(getSupportFragmentManager().findFragmentById(R.id.admin_fragment_container)
                        instanceof AdminStatsFragment)) {
                    getSupportFragmentManager().beginTransaction()
                            .replace(R.id.admin_fragment_container, new AdminStatsFragment())
                            .commit();
                }
                return true;
            }
            return false;
        });
    }
}
