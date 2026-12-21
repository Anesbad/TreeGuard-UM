package com.example.treeguardum.admin;

import android.content.ContentResolver;
import android.net.Uri;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;

import java.io.IOException;
import java.io.OutputStream;

/** Keeps the same reporting window while the document picker or a rotation interrupts the UI. */
public final class AdminStatsViewModel extends ViewModel {
    private final AppContainer app = AppContainer.getInstance();
    private final AdminRepository repository = new AdminRepository(app.getApiClient());
    final MutableLiveData<AdminModels.AdminStatsResponse> data = new MutableLiveData<>();
    final MutableLiveData<String> failure = new MutableLiveData<>();
    final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    final MutableLiveData<Uri> saved = new MutableLiveData<>();
    int days = 7;
    boolean denied;
    AdminDateWindow window;

    void load(int range) {
        if (Boolean.TRUE.equals(busy.getValue()) || denied) return;
        days = range;
        window = AdminDateWindow.lastDays(days);
        data.setValue(null);
        saved.setValue(null);
        failure.setValue(null);
        busy.setValue(true);
        app.getIoExecutor().execute(() -> {
            try {
                AdminModels.AdminStatsResponse result = repository.fetchStats(window);
                app.getMainHandler().post(() -> {
                    data.setValue(result);
                    busy.setValue(false);
                });
            } catch (ApiError error) {
                onError(error);
            }
        });
    }

    void export(ContentResolver resolver, Uri uri) {
        if (denied || data.getValue() == null || Boolean.TRUE.equals(busy.getValue())) return;
        saved.setValue(null);
        failure.setValue(null);
        busy.setValue(true);
        app.getIoExecutor().execute(() -> {
            try {
                byte[] bytes = AdminStats.csvBytes(repository.downloadStatsCsv(window));
                try (OutputStream stream = resolver.openOutputStream(uri, "wt")) {
                    if (stream == null) throw new IOException("Missing output stream");
                    stream.write(bytes);
                }
                app.getMainHandler().post(() -> {
                    saved.setValue(uri);
                    busy.setValue(false);
                });
            } catch (ApiError error) {
                onError(error);
            } catch (IOException | RuntimeException error) {
                app.getMainHandler().post(() -> {
                    failure.setValue("Could not save the CSV. Choose another folder and try again.");
                    busy.setValue(false);
                });
            }
        });
    }

    private void onError(ApiError error) {
        app.getMainHandler().post(() -> {
            denied = error.isUnauthorized() || error.isForbidden();
            if (denied) {
                app.setCurrentProfile(null);
                data.setValue(null);
                saved.setValue(null);
            }
            failure.setValue(error.getMessage());
            busy.setValue(false);
        });
    }
}
