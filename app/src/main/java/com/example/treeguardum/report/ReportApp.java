package com.example.treeguardum.report;

import android.app.Application;
import com.example.treeguardum.auth.FirebaseSessionProvider;
import com.example.treeguardum.core.*;

public final class ReportApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        AppContainer app = AppContainer.getInstance();
        app.setSessionProvider(new FirebaseSessionProvider());
        DebugSessionControls.restore(this, app);
        ReportWorker.recover(this);
    }
}