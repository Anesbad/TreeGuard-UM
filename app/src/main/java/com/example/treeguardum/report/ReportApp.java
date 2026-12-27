package com.example.treeguardum.report;

import android.app.Application;
import com.example.treeguardum.auth.FirebaseSessionProvider;
import com.example.treeguardum.core.*;

public final class ReportApp extends Application {
    public FirebaseSessionProvider auth;
    @Override public void onCreate() {
        super.onCreate();
        AppContainer app = AppContainer.getInstance();
        auth=new FirebaseSessionProvider();
        app.setSessionProvider(auth);
        DebugSessionControls.restore(this, app);
        ReportWorker.recover(this);
    }
}