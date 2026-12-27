package com.example.treeguardum.report;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
import com.example.treeguardum.core.*;
import java.io.*;
import java.util.concurrent.TimeUnit;

public final class ReportWorker extends Worker {
    public ReportWorker(@NonNull Context ctx, @NonNull WorkerParameters params) { super(ctx, params); }

    static File photo(Context ctx, String id) {
        return new File(ctx.getNoBackupFilesDir(), "m2-" + id + ".jpg");
    }

    static void schedule(Context ctx, ReportStore.Entry e) {
        Data input = new Data.Builder().putString("owner",e.owner).putString("id",e.id).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(ReportWorker.class)
                .setInputData(input)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.SECONDS).build();
        WorkManager.getInstance(ctx).enqueueUniqueWork("m2-" + e.id,ExistingWorkPolicy.KEEP,request);
    }

    public static void discardOwner(Context context,String uid) {
        ReportStore.Rows rows=ReportStore.open(context);
        for(ReportStore.Entry row:rows.all())if(uid.equals(row.owner)){
            WorkManager.getInstance(context).cancelUniqueWork("m2-"+row.id);
            rows.delete(row);
            photo(context,row.id).delete();
        }
    }

    public static void recover(Context ctx) {
        Context app = ctx.getApplicationContext();
        AppContainer.getInstance().getIoExecutor().execute(() -> {
            ReportStore.Rows rows = ReportStore.open(app);
            long cutoff = System.currentTimeMillis() - 7 * ReportData.DAY;
            for (ReportStore.Entry e : rows.all()) {
                File f = photo(app,e.id);
                if (e.created < cutoff) {
                    rows.delete(e);
                    f.delete();
                } else if ("sent".equals(e.state)) {
                    f.delete();
                } else if (!f.exists()) {
                    rows.missing(e.owner,e.id);
                } else if ("pending".equals(e.state)) {
                    schedule(app,e);
                }
            }
            File[] raw = new File(app.getCacheDir(), "m2camera").listFiles((d,n) -> n.startsWith("capture-"));
            if (raw != null) for (File f : raw) if (f.lastModified()<System.currentTimeMillis()-ReportData.DAY) f.delete();
            for (File dir : new File[]{app.getCacheDir(),app.getNoBackupFilesDir()}) {
                File[] files = dir.listFiles((d,n) -> n.startsWith("m2-"));
                if (files != null) for (File f : files) if (f.lastModified()<cutoff) f.delete();
            }
        });
    }

    @NonNull @Override public Result doWork() {
        Context ctx = getApplicationContext();
        ReportStore.Rows rows = ReportStore.open(ctx);
        String owner = getInputData().getString("owner");
        ReportStore.Entry e = rows.get(owner,getInputData().getString("id"));
        if (e == null || !"pending".equals(e.state)) return Result.success();
        File file = photo(ctx,e.id);
        if (System.currentTimeMillis()<e.retryAt) return Result.retry();
        if (!file.isFile()) return fail(rows,e,"Photo missing. Select a replacement.");
        if (!owner.equals(AppContainer.getInstance().getSessionProvider().cachedUid()) || !AppContainer.getInstance().getSessionProvider().isSignedIn()) return Result.success();
        try {
            ReportData.Receipt ack = new ReportGateway().publish(e,file);
            e.receipt=ReportData.JSON.toJson(ack);
            e.state="sent";
            e.error=null;
            rows.update(e);
            file.delete();
            return Result.success();
        } catch (ApiError error) {
            int status=error.getStatusCode();
            if (status == 401) {
                e.error="Sign in again with the original account to resume.";
                rows.update(e);
                return Result.success();
            }
            if (ReportData.retryable(status)) {
                e.retryAt=System.currentTimeMillis()+1000L*error.getRetryAfterSeconds();
                e.error="Waiting to retry (" + error.getCode() + ")";
                rows.update(e);
                return Result.retry();
            }
            return fail(rows,e,error.getMessage()+" ("+error.getCode()+")");
        }
    }

    private Result fail(ReportStore.Rows rows, ReportStore.Entry e, String reason) {
        e.state="failed";
        e.error=reason;
        rows.update(e);
        return Result.failure();
    }
}
