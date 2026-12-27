package com.example.treeguardum.auth;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.R;
import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;
import com.example.treeguardum.core.SessionProfile;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.Collections;

public class ChangeRolesActivity extends AppCompatActivity {

    private AppContainer container;
    private EditText userIdInput;
    private EditText passwordInput;
    private Button makeAdminButton;
    private Button makeReporterButton;
    private TextView messageText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_change_roles);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // 1. Only an Admin can stay on this page
        container = AppContainer.getInstance();
        SessionProfile profile = container.getCurrentProfile();
        if (profile == null || !profile.isAdmin()) {
            finish();
            return;
        }

        userIdInput = findViewById(R.id.userIdInput);
        passwordInput = findViewById(R.id.passwordInput);
        makeAdminButton = findViewById(R.id.makeAdminButton);
        makeReporterButton = findViewById(R.id.makeReporterButton);
        messageText = findViewById(R.id.messageText);

        // 2. Which role does each button give?
        makeAdminButton.setOnClickListener(v -> changeRole("admin"));
        makeReporterButton.setOnClickListener(v -> changeRole("reporter"));
    }

    private void changeRole(String newRole) {
        String userId = userIdInput.getText().toString().trim();
        String password = passwordInput.getText().toString();

        // 3. Is a box empty?
        if (!userId.matches("[a-zA-Z0-9_-]{1,128}") || password.isEmpty()) {
            messageText.setText("Enter a valid user ID and your password.");
            return;
        }

        new AlertDialog.Builder(this)
                .setMessage("Make this user " + newRole + "?")
                .setPositiveButton("Yes", (dialog, which) -> sendRole(userId, password, newRole))
                .setNegativeButton("No", null)
                .show();
    }

    private void sendRole(String userId, String password, String newRole) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }

        setButtons(false);
        messageText.setText("Please wait...");

        user.reauthenticate(EmailAuthProvider.getCredential(user.getEmail(), password))
                .addOnCompleteListener(this, task -> {
                    if (!task.isSuccessful()) {
                        setButtons(true);
                        // 4. No internet, or wrong password?
                        if (task.getException() instanceof FirebaseNetworkException) {
                            messageText.setText("No internet. Check your connection and try again");
                        } else {
                            messageText.setText("Wrong password");
                        }
                        return;
                    }

                    container.getIoExecutor().execute(() -> {
                        String result;
                        try {
                            if (container.getSessionProvider().refreshAccessToken()==null)
                                throw ApiError.signedOut();
                            container.getApiClient().putJson("/admin/users/" + userId + "/role",
                                    Collections.singletonMap("role", newRole), SessionProfile.class);
                            // 5. Text for success
                            result = "Done. The new role is " + newRole;
                        } catch (ApiError error) {
                            // 6. The message from the server
                            result = error.getMessage();
                        }
                        String message = result;
                        container.getMainHandler().post(() -> {
                            messageText.setText(message);
                            passwordInput.setText("");
                            setButtons(true);
                        });
                    });
                });
    }

    private void setButtons(boolean on) {
        makeAdminButton.setEnabled(on);
        makeReporterButton.setEnabled(on);
    }
}