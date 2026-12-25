package com.example.treeguardum.auth;

import android.content.Intent;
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
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;

public class RegisterActivity extends AppCompatActivity {

    private EditText emailInput;
    private EditText nameInput;
    private EditText passwordInput;
    private EditText confirmPasswordInput;
    private Button registerButton;
    private TextView errorText;
    private TextView loginLink;
    private FirebaseAuth mAuth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_register);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        emailInput = findViewById(R.id.emailInput);
        nameInput = findViewById(R.id.nameInput);
        passwordInput = findViewById(R.id.passwordInput);
        confirmPasswordInput = findViewById(R.id.confirmPasswordInput);
        registerButton = findViewById(R.id.registerButton);
        errorText = findViewById(R.id.errorText);
        loginLink = findViewById(R.id.loginLink);
        mAuth = FirebaseAuth.getInstance();

        loginLink.setOnClickListener(v -> {
            finish();
        });

        registerButton.setOnClickListener(v -> {
            errorText.setText("");

            String email = emailInput.getText().toString().trim();
            String name = nameInput.getText().toString().trim();
            String password = passwordInput.getText().toString();
            String confirmPassword = confirmPasswordInput.getText().toString();

            if (name.isEmpty() || email.isEmpty() || password.isEmpty() || confirmPassword.isEmpty()) {
                errorText.setText("Please fill in all the boxes");
                return;
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                errorText.setText("Please enter a valid email");
                return;
            }

            if (!password.equals(confirmPassword)) {
                errorText.setText("The passwords do not match");
                return;
            }

            registerButton.setEnabled(false);
            mAuth.createUserWithEmailAndPassword(email, password)
                    .addOnCompleteListener(this, task -> {
                        registerButton.setEnabled(true);

                        if (task.isSuccessful()) {
                            FirebaseUser user = mAuth.getCurrentUser();
                            UserProfileChangeRequest profileUpdates = new UserProfileChangeRequest.Builder()
                                    .setDisplayName(name)
                                    .build();
                            user.updateProfile(profileUpdates);
                            user.sendEmailVerification();
                            Intent intent = new Intent(this, VerifyEmailActivity.class);
                            startActivity(intent);
                            finish();
                        } else {
                            Exception error = task.getException();

                            if (error instanceof FirebaseAuthUserCollisionException) {
                                errorText.setText("This email already has an account");
                            } else if (error instanceof FirebaseAuthWeakPasswordException) {
                                errorText.setText("The password is too weak. Use at least 6 characters");
                            } else if (error instanceof FirebaseNetworkException) {
                                errorText.setText("No internet. Check your connection and try again");
                            } else {
                                errorText.setText("Something went wrong. Please try again");
                            }
                        }
                    });
        });
    }
}