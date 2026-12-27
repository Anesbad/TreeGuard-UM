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
    private volatile String tokenUid;

    public void load(FirebaseUser user, Runnable ready) {
        user.getIdToken(false).addOnCompleteListener(result -> {
            if (user.getUid().equals(cachedUid())) {
                if(result.isSuccessful()){
                    token=result.getResult().getToken();
                    tokenUid=user.getUid();
                }
                ready.run();
            }
        });
    }

    public FirebaseSessionProvider() {
        mAuth = FirebaseAuth.getInstance();

        mAuth.addIdTokenListener((FirebaseAuth.IdTokenListener) auth -> {
            FirebaseUser user = auth.getCurrentUser();
            if (user == null) {
                token = null;
                return;
            }
            load(user,()->{});
        });
    }

    @Nullable
    @Override
    public String getAccessToken() {
        String uid=cachedUid();
        return uid!=null && uid.equals(tokenUid) ? token : null;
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
            String refreshed=Tasks.await(user.getIdToken(true)).getToken();
            if (!user.getUid().equals(cachedUid())) return null;
            token=refreshed;
            tokenUid=user.getUid();
            return refreshed;
        } catch (Exception e) {
            return null;
        }
    }
}