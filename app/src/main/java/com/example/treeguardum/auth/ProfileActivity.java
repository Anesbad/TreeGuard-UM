package com.example.treeguardum.auth;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.firebase.auth.EmailAuthProvider;
import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.parking.AlertsService;
import com.example.treeguardum.report.ReportWorker;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.R;
import com.example.treeguardum.core.AppContainer;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class ProfileActivity extends AppCompatActivity {

    private TextView nameText;
    private TextView userIdText;
    private Button copyIdButton;
    private Button signOutButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_profile);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        nameText = findViewById(R.id.nameText);
        userIdText = findViewById(R.id.userIdText);
        copyIdButton = findViewById(R.id.copyIdButton);
        signOutButton = findViewById(R.id.signOutButton);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }

        nameText.setText(user.getDisplayName());
        userIdText.setText(user.getUid());

        copyIdButton.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("User ID", user.getUid()));
        });

        signOutButton.setOnClickListener(v -> {
            signOutButton.setEnabled(false);
            AlertsService.unregister(this,user.getUid(),this::leave);
        });
        findViewById(R.id.delete_account).setOnClickListener(v -> {
            EditText password=new EditText(this);
            password.setHint("Confirm password");
            password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            new AlertDialog.Builder(this).setTitle("Delete account permanently?")
                .setMessage("This removes your reports, parking and queued drafts. Media cleanup may take a few minutes.")
                .setView(password).setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                    String value=password.getText().toString();
                    if(value.isEmpty()||user.getEmail()==null){error("Enter your password.");return;}
                    findViewById(R.id.delete_account).setEnabled(false);
                    signOutButton.setEnabled(false);
                    user.reauthenticate(EmailAuthProvider.getCredential(user.getEmail(),value))
                        .addOnSuccessListener(result->delete(user))
                        .addOnFailureListener(e->error("Could not verify password. Check your connection and try again."));
                }).show();
        });
    }

    private void delete(FirebaseUser user){
        AppContainer app=AppContainer.getInstance();
        app.getIoExecutor().execute(()->{
            try{
                if(!user.getUid().equals(app.getSessionProvider().cachedUid())||app.getSessionProvider().refreshAccessToken()==null)
                    throw ApiError.signedOut();
                app.getApiClient().change("DELETE","/me",null,null,Object.class);
            }catch(ApiError e){
                runOnUiThread(()->error(e.getMessage()));return;
            }
            ReportWorker.discardOwner(getApplicationContext(),user.getUid());
            user.delete().addOnSuccessListener(v->leave()).addOnFailureListener(e->
                error("Profile disabled. Firebase deletion failed. Retry Delete account."));
        });
    }

    private void error(String message){
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();
        signOutButton.setEnabled(true);
        findViewById(R.id.delete_account).setEnabled(true);
    }

    private void leave(){
        getSharedPreferences("m2_session",0).edit().clear().apply();
        getSystemService(android.app.NotificationManager.class).cancelAll();
        AppContainer.getInstance().clearSession();
        Intent intent = new Intent(this,LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
