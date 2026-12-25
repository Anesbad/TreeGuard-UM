package com.example.treeguardum.report;

import android.app.Application;
import com.example.treeguardum.core.*;

public final class ReportApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        AppContainer app = AppContainer.getInstance();
        DebugSessionControls.restore(this, app);
        ReportWorker.recover(this);
    }
}
