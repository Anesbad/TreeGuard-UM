package com.example.treeguardum.auth;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.MainActivity;
import com.example.treeguardum.R;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class VerifyEmailActivity extends AppCompatActivity {

    private TextView messageText;
    private Button continueButton;
    private Button resendButton;
    private Button changeEmailButton;
    private FirebaseAuth mAuth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_verify_email);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        messageText = findViewById(R.id.messageText);
        continueButton = findViewById(R.id.continueButton);
        resendButton = findViewById(R.id.resendButton);
        changeEmailButton = findViewById(R.id.changeEmailButton);
        mAuth = FirebaseAuth.getInstance();

        changeEmailButton.setOnClickListener(v -> {
            mAuth.signOut();
            Intent intent = new Intent(this, LoginActivity.class);
            startActivity(intent);
            finish();
        });

        resendButton.setOnClickListener(v -> {
            FirebaseUser user = mAuth.getCurrentUser();
            user.sendEmailVerification()
                    .addOnCompleteListener(this, task -> {
                        if (task.isSuccessful()) {
                            messageText.setText("Email sent");
                        } else {
                            messageText.setText("Could not send the email. Please wait and try again");
                        }
                    });
        });

        continueButton.setOnClickListener(v -> {
            FirebaseUser user = mAuth.getCurrentUser();
            user.reload()
                    .addOnCompleteListener(this, task -> {
                        if (!task.isSuccessful()) {
                            messageText.setText("No internet. Check your connection and try again");
                            return;
                        }

                        if (!user.isEmailVerified()) {
                            messageText.setText("Email not verified yet. Please check your inbox and click the link");
                            return;
                        }

                        user.getIdToken(true)
                                .addOnCompleteListener(this, tokenTask -> {
                                    if (tokenTask.isSuccessful()) {
                                        Intent intent = new Intent(this, MainActivity.class);
                                        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                                        startActivity(intent);
                                        finish();
                                    } else {
                                        messageText.setText("Please try again");
                                    }
                                });
                    });
        });
    }
}