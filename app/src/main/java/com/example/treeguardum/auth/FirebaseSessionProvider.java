package com.example.treeguardum.auth;

import androidx.annotation.Nullable;

import com.example.treeguardum.core.AuthSessionProvider;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class FirebaseSessionProvider
        implements AuthSessionProvider {

    private FirebaseAuth mAuth;
    private volatile String token;

    public FirebaseSessionProvider() {
        mAuth = FirebaseAuth.getInstance();

        mAuth.addIdTokenListener((FirebaseAuth.IdTokenListener) auth -> {
            FirebaseUser user = auth.getCurrentUser();
            if (user == null) {
                token = null;
                return;
            }
            user.getIdToken(false).addOnSuccessListener(result -> {
                if (user.getUid().equals(cachedUid())) {
                    token = result.getToken();
                }
            });
        });
    }

    @Nullable
    @Override
    public String getAccessToken() {
        return token;
    }

    @Override
    public void clearSession() {
        token = null;
        mAuth.signOut();
    }

    @Override
    public String cachedUid() {
        FirebaseUser user = mAuth.getCurrentUser();
        if (user == null) {
            return null;
        }
        return user.getUid();
    }

    @Nullable
    @Override
    public String refreshAccessToken() {
        FirebaseUser user = mAuth.getCurrentUser();
        if (user == null) {
            return null;
        }
        try {
            token = Tasks.await(user.getIdToken(true)).getToken();
            return token;
        } catch (Exception e) {
            return null;
        }
    }
}