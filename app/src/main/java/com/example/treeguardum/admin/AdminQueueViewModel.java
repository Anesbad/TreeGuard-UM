package com.example.treeguardum.admin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Holds state for the FR6.1 Admin Report Queue across configuration changes.
 */
public final class AdminQueueViewModel extends ViewModel {
    private final AppContainer container = AppContainer.getInstance();
    private final AdminRepository repository = new AdminRepository(container.getApiClient());

    private final MutableLiveData<List<AdminModels.AdminReportItem>> reports =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<List<AdminModels.AdminArea>> areas =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<AdminQueueFilter> filter =
            new MutableLiveData<>(AdminQueueFilter.defaults());
    private final MutableLiveData<AdminModels.AdminCursor> nextCursor = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> loadingMore = new MutableLiveData<>(false);
    private final MutableLiveData<String> errorMessage = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> accessDenied = new MutableLiveData<>(false);

    private AdminDateWindow activeWindow;
    private boolean hasLoaded;
    private boolean requestInFlight;
    private int generation;

    public LiveData<List<AdminModels.AdminReportItem>> getReports() {
        return reports;
    }

    public LiveData<List<AdminModels.AdminArea>> getAreas() {
        return areas;
    }

    public LiveData<AdminQueueFilter> getFilter() {
        return filter;
    }

    public LiveData<AdminModels.AdminCursor> getNextCursor() {
        return nextCursor;
    }

    public LiveData<Boolean> getLoading() {
        return loading;
    }

    public LiveData<Boolean> getLoadingMore() {
        return loadingMore;
    }

    public LiveData<String> getErrorMessage() {
        return errorMessage;
    }

    public LiveData<Boolean> getAccessDenied() {
        return accessDenied;
    }

    @NonNull
    public AdminQueueFilter currentFilter() {
        AdminQueueFilter value = filter.getValue();
        return value == null ? AdminQueueFilter.defaults() : value;
    }

    public void loadIfNeeded() {
        if (!hasLoaded && !requestInFlight) {
            refresh();
        }
    }

    public void applyFilter(@NonNull AdminQueueFilter newFilter) {
        reports.setValue(Collections.emptyList());
        nextCursor.setValue(null);
        filter.setValue(newFilter);
        refresh();
    }

    public void resetFilters() {
        applyFilter(AdminQueueFilter.defaults());
    }

    public void refresh() {
        AdminQueueFilter activeFilter = currentFilter();
        activeWindow = AdminDateWindow.lastDays(activeFilter.windowDays);
        final int runId = ++generation;
        requestInFlight = true;
        loading.setValue(true);
        loadingMore.setValue(false);
        errorMessage.setValue(null);
        accessDenied.setValue(false);

        final AdminDateWindow window = activeWindow;
        container.getIoExecutor().execute(() -> {
            try {
                AdminModels.AdminQueueResponse response = repository.fetchQueue(activeFilter, window, null);
                container.getMainHandler().post(() -> {
                    if (runId != generation) {
                        return;
                    }
                    hasLoaded = true;
                    requestInFlight = false;
                    loading.setValue(false);
                    reports.setValue(new ArrayList<>(response.safeReports()));
                    if (!response.safeAreas().isEmpty()) {
                        areas.setValue(new ArrayList<>(response.safeAreas()));
                    }
                    nextCursor.setValue(response.next);
                });
            } catch (ApiError error) {
                container.getMainHandler().post(() -> {
                    if (runId != generation) {
                        return;
                    }
                    requestInFlight = false;
                    loading.setValue(false);
                    handleError(error);
                });
            }
        });
    }

    public void loadMore() {
        AdminModels.AdminCursor cursor = nextCursor.getValue();
        if (requestInFlight || cursor == null || activeWindow == null) {
            return;
        }
        final int runId = generation;
        final AdminQueueFilter activeFilter = currentFilter();
        final AdminDateWindow window = activeWindow;
        requestInFlight = true;
        loadingMore.setValue(true);
        errorMessage.setValue(null);

        container.getIoExecutor().execute(() -> {
            try {
                AdminModels.AdminQueueResponse response = repository.fetchQueue(activeFilter, window, cursor);
                container.getMainHandler().post(() -> {
                    if (runId != generation) {
                        return;
                    }
                    requestInFlight = false;
                    loadingMore.setValue(false);
                    List<AdminModels.AdminReportItem> merged = new ArrayList<>();
                    List<AdminModels.AdminReportItem> existing = reports.getValue();
                    if (existing != null) {
                        merged.addAll(existing);
                    }
                    merged.addAll(response.safeReports());
                    reports.setValue(merged);
                    nextCursor.setValue(response.next);
                });
            } catch (ApiError error) {
                container.getMainHandler().post(() -> {
                    if (runId != generation) {
                        return;
                    }
                    requestInFlight = false;
                    loadingMore.setValue(false);
                    handleError(error);
                });
            }
        });
    }

    private void handleError(@NonNull ApiError error) {
        if (error.isUnauthorized() || error.isForbidden()) {
            reports.setValue(Collections.emptyList());
            nextCursor.setValue(null);
            container.setCurrentProfile(null);
            accessDenied.setValue(true);
            errorMessage.setValue(error.getMessage());
            return;
        }
        errorMessage.setValue(formatError(error));
    }

    @NonNull
    private static String formatError(@NonNull ApiError error) {
        if (error.getRequestId() != null) {
            return error.getMessage() + " (Ref: " + shortId(error.getRequestId()) + ")";
        }
        return error.getMessage();
    }

    @Nullable
    private static String shortId(@NonNull String id) {
        return id.length() > 8 ? id.substring(0, 8) : id;
    }
}
