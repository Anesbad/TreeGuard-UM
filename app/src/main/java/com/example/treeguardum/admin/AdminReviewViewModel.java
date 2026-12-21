package com.example.treeguardum.admin;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;

/** An in-flight write and its retry key belong to the review, not one activity instance. */
public final class AdminReviewViewModel extends ViewModel {
    private final AdminModerationHelper keys = new AdminModerationHelper();
    final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    final MutableLiveData<AdminModels.AdminActionResponse> success = new MutableLiveData<>();
    final MutableLiveData<ApiError> error = new MutableLiveData<>();
    String action;
    String flagId;

    void submit(String targetId, String operation, String reason, String flag) {
        if (Boolean.TRUE.equals(busy.getValue())) return;
        action = operation;
        flagId = flag;
        String key = keys.keyFor(targetId, operation, reason, flag);
        busy.setValue(true);
        AppContainer app = AppContainer.getInstance();
        AdminRepository repository = new AdminRepository(app.getApiClient());
        app.getIoExecutor().execute(() -> {
            try {
                AdminModels.AdminActionResponse result = AdminModerationHelper.ACTION_RESOLVE.equals(operation)
                        ? repository.resolveZone(targetId, key)
                        : repository.moderateReport(targetId,
                                new AdminModels.AdminActionRequest(operation, reason, flag), key);
                app.getMainHandler().post(() -> {
                    keys.clearPendingKey();
                    busy.setValue(false);
                    success.setValue(result);
                });
            } catch (ApiError failure) {
                app.getMainHandler().post(() -> {
                    if (failure.getStatusCode() >= 400 && failure.getStatusCode() < 500) {
                        keys.clearPendingKey();
                    }
                    busy.setValue(false);
                    error.setValue(failure);
                });
            }
        });
    }
}
