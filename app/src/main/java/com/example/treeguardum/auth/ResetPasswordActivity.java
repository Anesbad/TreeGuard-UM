package com.example.treeguardum.auth;

import android.os.Bundle;
import android.util.Patterns;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.R;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;

public class ResetPasswordActivity extends AppCompatActivity {

    private TextView messageText;
    private EditText emailInput;
    private Button sendButton;
    private Button backButton;
    private FirebaseAuth mAuth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_reset_password);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        messageText = findViewById(R.id.messageText);
        emailInput = findViewById(R.id.emailInput);
        sendButton = findViewById(R.id.sendButton);
        backButton = findViewById(R.id.backButton);
        mAuth = FirebaseAuth.getInstance();

        backButton.setOnClickListener(v -> {
            finish();
        });

        sendButton.setOnClickListener(v -> {
            messageText.setText("");

            String email = emailInput.getText().toString().trim();
            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                messageText.setText("Please enter a valid email");
                return;
            }

            sendButton.setEnabled(false);
            mAuth.sendPasswordResetEmail(email)
                    .addOnCompleteListener(this, task -> {
                        sendButton.setEnabled(true);
                        if (task.getException() instanceof FirebaseNetworkException) {
                            messageText.setText("No internet. Check your connection and try again");
                        } else {
                            messageText.setText("If this email has an account, we sent a link.");
                        }
                    });
        });
    }
}