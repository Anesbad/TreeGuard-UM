package com.example.treeguardum;

import android.content.Intent;
import com.example.treeguardum.report.*;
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
import com.example.treeguardum.auth.ChangeRolesActivity;
import com.example.treeguardum.auth.LoginActivity;
import com.example.treeguardum.auth.ProfileActivity;
import com.example.treeguardum.auth.VerifyEmailActivity;
import com.example.treeguardum.core.ApiConfig;
import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;
import com.example.treeguardum.core.DebugSessionControls;
import com.example.treeguardum.core.SessionProfile;
import com.google.android.material.button.MaterialButton;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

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
        if (!"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl())) {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user == null) {
                Intent intent = new Intent(this, LoginActivity.class);
                startActivity(intent);
                finish();
                return;
            }
            if (!user.isEmailVerified()) {
                Intent intent = new Intent(this, VerifyEmailActivity.class);
                startActivity(intent);
                finish();
                return;
            }
            com.example.treeguardum.report.ReportApp application=(com.example.treeguardum.report.ReportApp)getApplication();
            application.auth.load(user,()->{if(!isFinishing()&&!isDestroyed()&&sessionStatusView!=null)refreshSession();});
        } else if (!container.getSessionProvider().isSignedIn()) {
            DebugSessionControls.installSessionProvider(container);
        }

        sessionStatusView = findViewById(R.id.text_session_status);
        errorView = findViewById(R.id.text_session_error);
        progressBar = findViewById(R.id.progress_session);
        adminButton = findViewById(R.id.button_open_admin);
        LinearLayout debugContainer = findViewById(R.id.container_debug_controls);

        adminButton.setOnClickListener(v ->
                startActivity(new Intent(this, AdminActivity.class)));

        findViewById(R.id.m2_create).setOnClickListener(v ->
                startActivity(new Intent(this, ReportActivity.class)));
        findViewById(R.id.m2_history).setOnClickListener(v ->
                startActivity(new Intent(this, HistoryActivity.class)));
        findViewById(R.id.profileButton).setOnClickListener(v ->
                startActivity(new Intent(this, ProfileActivity.class)));
        findViewById(R.id.changeRolesButton).setOnClickListener(v ->
                startActivity(new Intent(this, ChangeRolesActivity.class)));
        findViewById(R.id.campus_map).setOnClickListener(v ->
                startActivity(new Intent(this, com.example.treeguardum.map.MapActivity.class)));
        findViewById(R.id.parking).setOnClickListener(v ->
                startActivity(new Intent(this, com.example.treeguardum.parking.ParkingActivity.class)));
        findViewById(R.id.inbox).setOnClickListener(v ->
                startActivity(new Intent(this, com.example.treeguardum.parking.InboxActivity.class)));
        findViewById(R.id.profileButton).setVisibility(!"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl()) ? View.VISIBLE : View.GONE);
        findViewById(R.id.text_session_error).setOnClickListener(v->{
            FirebaseUser user=FirebaseAuth.getInstance().getCurrentUser();
            if(user!=null&&!"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl())){
                ((com.example.treeguardum.report.ReportApp)getApplication()).auth.load(user,()->{
                    if(!isFinishing()&&!isDestroyed())refreshSession();
                });
            }else refreshSession();
        });
        DebugSessionControls.attach(this, debugContainer, this::refreshSession);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sessionStatusView==null || isFinishing()) {
            return;
        }
        refreshSession();
    }

    private void refreshSession() {
        int run = ++generation;
        findViewById(R.id.m2_actions).setVisibility(View.GONE);
        String cached = getSharedPreferences("m2_session",0).getString("uid",null);
        if (container.getSessionProvider().cachedUid()==null) {
            getSharedPreferences("m2_session",0).edit().clear().apply();
            cached = null;
        }
        String localUid = container.getSessionProvider().cachedUid();
        if (cached != null && cached.equals(localUid)) {
            SessionProfile local = new SessionProfile();
            local.uid = cached;
            container.setCurrentProfile(local);
            findViewById(R.id.m2_actions).setVisibility(View.VISIBLE);
        } else container.setCurrentProfile(null);
        errorView.setVisibility(View.GONE);
        adminButton.setVisibility(View.GONE);
        findViewById(R.id.changeRolesButton).setVisibility(View.GONE);

        if (!container.getSessionProvider().isSignedIn()) {
            progressBar.setVisibility(View.GONE);
            if(localUid==null){
                container.setCurrentProfile(null);
                sessionStatusView.setText(R.string.session_signed_out);
            }else{
                sessionStatusView.setText(R.string.session_unavailable);
                errorView.setText("Offline or session unavailable. Tap to retry.");
                errorView.setVisibility(View.VISIBLE);
            }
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
                    getSharedPreferences("m2_session",0).edit().putString("uid",profile.uid).apply();
                    findViewById(R.id.m2_actions).setVisibility(View.VISIBLE);
                    String alert=getIntent().getStringExtra("alert_id");
                    getIntent().removeExtra("alert_id");
                    if(alert!=null&&profile.uid.equals(getIntent().getStringExtra("alert_owner"))){
                        startActivity(new Intent(this,com.example.treeguardum.parking.InboxActivity.class).putExtra("alert_id",alert));
                    }
                    ReportWorker.recover(this);
                    com.example.treeguardum.parking.AlertsService.sync(this,profile);
                    String role = profile.displayRole() != null ? profile.displayRole() : "Unknown";
                    sessionStatusView.setText(getString(R.string.session_signed_in, role));
                    adminButton.setVisibility(profile.isAdmin() ? View.VISIBLE : View.GONE);
                    findViewById(R.id.changeRolesButton).setVisibility(profile.isAdmin() && !"http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl()) ? View.VISIBLE : View.GONE);
                });
            } catch (ApiError error) {
                container.getMainHandler().post(() -> {
                    if (run != generation || isFinishing() || isDestroyed()) {
                        return;
                    }
                    progressBar.setVisibility(View.GONE);
                    if (error.isUnauthorized() || error.isForbidden()) {
                        container.setCurrentProfile(null);
                        findViewById(R.id.m2_actions).setVisibility(View.GONE);
                        getSharedPreferences("m2_session",0).edit().clear().apply();
                    }
                    sessionStatusView.setText(R.string.session_unavailable);
                    errorView.setText(error.getMessage()+" Tap to retry.");
                    errorView.setVisibility(View.VISIBLE);
                });
            }
        });
    }
}