package com.example.treeguardum.admin;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.lifecycle.ViewModelProvider;
import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.treeguardum.R;
import com.example.treeguardum.core.ApiClient;
import com.example.treeguardum.core.ApiError;
import com.example.treeguardum.core.AppContainer;
import com.example.treeguardum.core.SessionProfile;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * FR6.2 Admin Report Review & Moderation screen.
 *
 * <p>Every privileged action is enforced server-side via {@code api.m6_moderate} with an
 * idempotency key, explicit reason code, and transactional zone/alert propagation.</p>
 */
public final class AdminReviewActivity extends AppCompatActivity {
    public static final String EXTRA_REPORT = "extra_admin_report";
    private static final String STATE_REPORT = "state_admin_report";
    private static final String STATE_MODIFIED = "state_admin_modified";
    private static final String STATE_REVOKED = "state_admin_revoked";
    private static final int MAX_PHOTO_BYTES = 512 * 1024;

    private AppContainer container;
    private AdminRepository repository;
    private AdminReviewViewModel review;
    private OkHttpClient photoHttpClient;

    private AdminModels.AdminReportItem report;
    private int photoGeneration;
    private boolean actionInFlight;
    private boolean modified;
    private boolean accessRevoked;

    private LinearLayout feedbackBanner;
    private ProgressBar feedbackProgress;
    private TextView feedbackText;

    private TextView categoryView;
    private TextView visibilityBadge;
    private TextView areaTimeView;
    private TextView zoneStateView;
    private TextView idsView;
    private TextView noteView;

    private ProgressBar photoProgress;
    private ImageView photoImage;
    private TextView photoStatusView;
    private MaterialButton retryPhotoButton;

    private TextView flagsHeader;
    private TextView noFlagsView;
    private LinearLayout flagsContainer;

    private MaterialButton hidePhotoButton;
    private MaterialButton hideReportButton;
    private MaterialButton removeReportButton;
    private MaterialButton resolveZoneButton;

    @NonNull
    public static Intent createIntent(@NonNull Context context, @NonNull AdminModels.AdminReportItem item) {
        Intent intent = new Intent(context, AdminReviewActivity.class);
        intent.putExtra(EXTRA_REPORT, item);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        container = AppContainer.getInstance();
        SessionProfile profile = container.getCurrentProfile();
        if (!container.getSessionProvider().isSignedIn() || (profile == null || !profile.isAdmin())) {
            Toast.makeText(this, R.string.admin_access_denied_title, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        if (savedInstanceState != null) {
            report = readSerializable(savedInstanceState, STATE_REPORT);
            modified = savedInstanceState.getBoolean(STATE_MODIFIED, false);
            accessRevoked = savedInstanceState.getBoolean(STATE_REVOKED, false);
        } else {
            report = readSerializable(getIntent().getExtras(), EXTRA_REPORT);
        }

        if (report == null || report.id == null || report.zoneId == null) {
            Toast.makeText(this, R.string.admin_review_missing, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        if (modified) {
            setResult(RESULT_OK);
        }

        repository = new AdminRepository(container.getApiClient());
        photoHttpClient = ApiClient.defaultHttpClient();

        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_admin_review);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.review_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.review_toolbar);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        feedbackBanner = findViewById(R.id.banner_review_feedback);
        feedbackProgress = findViewById(R.id.progress_review_action);
        feedbackText = findViewById(R.id.text_review_feedback);

        categoryView = findViewById(R.id.text_review_category);
        visibilityBadge = findViewById(R.id.text_review_visibility);
        areaTimeView = findViewById(R.id.text_review_area_time);
        zoneStateView = findViewById(R.id.text_review_zone_state);
        idsView = findViewById(R.id.text_review_ids);
        noteView = findViewById(R.id.text_review_note);

        photoProgress = findViewById(R.id.progress_review_photo);
        photoImage = findViewById(R.id.image_review_photo);
        photoStatusView = findViewById(R.id.text_review_photo_status);
        retryPhotoButton = findViewById(R.id.button_retry_photo);

        flagsHeader = findViewById(R.id.text_review_flags_header);
        noFlagsView = findViewById(R.id.text_review_no_flags);
        flagsContainer = findViewById(R.id.container_review_flags);

        hidePhotoButton = findViewById(R.id.button_action_hide_photo);
        hideReportButton = findViewById(R.id.button_action_hide_report);
        removeReportButton = findViewById(R.id.button_action_remove_report);
        resolveZoneButton = findViewById(R.id.button_action_resolve_zone);

        retryPhotoButton.setOnClickListener(v -> loadPhoto());
        hidePhotoButton.setOnClickListener(v -> promptModerationReason(
                AdminModerationHelper.ACTION_HIDE_PHOTO,
                R.string.admin_action_hide_photo,
                R.string.admin_confirm_hide_photo
        ));
        hideReportButton.setOnClickListener(v -> promptModerationReason(
                AdminModerationHelper.ACTION_HIDE_REPORT,
                R.string.admin_action_hide_report,
                R.string.admin_confirm_hide_report
        ));
        removeReportButton.setOnClickListener(v -> promptModerationReason(
                AdminModerationHelper.ACTION_REMOVE_REPORT,
                R.string.admin_action_remove_report,
                R.string.admin_confirm_remove_report
        ));
        resolveZoneButton.setOnClickListener(v -> confirmResolveZone());

        renderReport();
        review = new ViewModelProvider(this).get(AdminReviewViewModel.class);
        OnBackPressedCallback waitForWrite = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                Toast.makeText(AdminReviewActivity.this, R.string.admin_review_submitting,
                        Toast.LENGTH_SHORT).show();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, waitForWrite);
        review.busy.observe(this, busy -> {
            waitForWrite.setEnabled(busy);
            setBusy(busy, busy ? getString(R.string.admin_review_submitting) : null);
        });
        review.success.observe(this, response -> {
            if (response == null) return;
            review.success.setValue(null);
            applyActionSuccess(review.action, review.flagId, response);
        });
        review.error.observe(this, error -> {
            if (error == null) return;
            review.error.setValue(null);
            handleActionError(error);
        });
        loadPhoto();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putSerializable(STATE_REPORT, report);
        outState.putBoolean(STATE_MODIFIED, modified);
        outState.putBoolean(STATE_REVOKED, accessRevoked);
    }

    private void renderReport() {
        String areaLabel = report.area != null && !report.area.trim().isEmpty()
                ? report.area
                : getString(R.string.admin_unassigned_area);
        categoryView.setText(AdminLabels.category(report.category));
        areaTimeView.setText(getString(
                R.string.admin_item_meta_format,
                areaLabel,
                AdminLabels.formatTimestamp(report.receivedAt)
        ));
        zoneStateView.setText(getString(R.string.admin_item_zone_format, AdminLabels.zoneState(report.zoneState)));
        idsView.setText(getString(R.string.admin_review_ids_format, shortId(report.id), shortId(report.zoneId)));

        visibilityBadge.setText(AdminLabels.visibility(report.visibility));
        if ("visible".equals(report.visibility)) {
            styleBadge(visibilityBadge, R.color.tg_badge_visible_bg, R.color.tg_badge_visible_fg);
        } else if ("hidden".equals(report.visibility)) {
            styleBadge(visibilityBadge, R.color.tg_badge_warn_bg, R.color.tg_badge_warn_fg);
        } else {
            styleBadge(visibilityBadge, R.color.tg_badge_muted_bg, R.color.tg_badge_muted_fg);
        }

        if (report.note != null && !report.note.trim().isEmpty()) {
            noteView.setText(report.note.trim());
        } else {
            noteView.setText(R.string.admin_review_no_note);
        }

        renderFlags();
        updateActionButtons();
    }

    private void renderFlags() {
        List<AdminModels.AdminFlag> openFlags = report.safeFlags();
        flagsContainer.removeAllViews();
        flagsHeader.setText(getString(R.string.admin_review_flags_count, openFlags.size()));
        if (openFlags.isEmpty()) {
            noFlagsView.setVisibility(View.VISIBLE);
            return;
        }
        noFlagsView.setVisibility(View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (AdminModels.AdminFlag flag : openFlags) {
            View row = inflater.inflate(R.layout.item_admin_flag, flagsContainer, false);
            TextView reasonView = row.findViewById(R.id.text_flag_reason);
            TextView idView = row.findViewById(R.id.text_flag_id);
            MaterialButton dismissButton = row.findViewById(R.id.button_dismiss_flag);

            reasonView.setText(AdminLabels.flagReason(flag.reason));
            idView.setText(getString(R.string.admin_review_flag_id_format, shortId(flag.id)));
            dismissButton.setEnabled(!actionInFlight && !accessRevoked && flag.id != null);
            dismissButton.setOnClickListener(v -> confirmDismissFlag(flag));
            flagsContainer.addView(row);
        }
    }

    private void updateActionButtons() {
        boolean interactive = !actionInFlight && !accessRevoked;
        hidePhotoButton.setEnabled(interactive && AdminModerationHelper.canHidePhoto(report));
        hideReportButton.setEnabled(interactive && AdminModerationHelper.canHideReport(report));
        removeReportButton.setEnabled(interactive && AdminModerationHelper.canRemoveReport(report));
        resolveZoneButton.setEnabled(interactive && AdminModerationHelper.canResolveZone(report.zoneState));
    }

    private void loadPhoto() {
        retryPhotoButton.setVisibility(View.GONE);
        photoImage.setVisibility(View.GONE);
        if ("removed".equals(report.visibility)) {
            photoProgress.setVisibility(View.GONE);
            photoStatusView.setText(R.string.admin_review_photo_unavailable);
            return;
        }
        if (!report.hasPhoto) {
            photoProgress.setVisibility(View.GONE);
            photoStatusView.setText(R.string.admin_review_photo_none);
            return;
        }

        photoProgress.setVisibility(View.VISIBLE);
        photoStatusView.setText(report.photoHidden
                ? R.string.admin_review_photo_hidden_loading
                : R.string.admin_review_photo_loading);

        final String reportId = report.id;
        int generation = ++photoGeneration;
        container.getIoExecutor().execute(() -> {
            try {
                AdminModels.AdminPhotoResponse meta = repository.fetchReportPhoto(reportId);
                if (meta.url == null || meta.url.trim().isEmpty()) {
                    postPhotoMessage(getString(R.string.admin_review_photo_unavailable), false);
                    return;
                }
                Bitmap bitmap = downloadPhotoBitmap(meta.url);
                container.getMainHandler().post(() -> {
                    if (generation != photoGeneration || isFinishing() || isDestroyed()) {
                        return;
                    }
                    photoProgress.setVisibility(View.GONE);
                    if (bitmap != null) {
                        photoImage.setImageBitmap(bitmap);
                        photoImage.setVisibility(View.VISIBLE);
                        photoStatusView.setText(report.photoHidden
                                ? R.string.admin_review_photo_hidden_loaded
                                : R.string.admin_review_photo_loaded);
                    } else {
                        photoStatusView.setText(R.string.admin_review_photo_unavailable);
                    }
                });
            } catch (ApiError error) {
                if (error.isUnauthorized() || "ADMIN_REQUIRED".equals(error.getCode())) {
                    container.getMainHandler().post(() -> {
                        if (!isFinishing() && !isDestroyed()) handleActionError(error);
                    });
                } else if (error.getStatusCode() == 404 || error.isForbidden()) {
                    int msgRes = report.photoHidden
                            ? R.string.admin_review_photo_hidden_unavailable
                            : R.string.admin_review_photo_unavailable;
                    postPhotoMessage(getString(msgRes), false);
                } else {
                    postPhotoMessage(error.getMessage(), true);
                }
            } catch (IOException error) {
                postPhotoMessage(getString(R.string.admin_review_photo_load_failed), true);
            }
        });
    }

    @Nullable
    private Bitmap downloadPhotoBitmap(@NonNull String signedUrl) throws IOException {
        okhttp3.HttpUrl url = okhttp3.HttpUrl.parse(signedUrl);
        if (url == null || !url.username().isEmpty() || !url.password().isEmpty()) return null;
        boolean localFixture = com.example.treeguardum.BuildConfig.DEBUG
                && "http://127.0.0.1:8786/v1".equals(container.getApiClient().getBaseUrl())
                && "127.0.0.1".equals(url.host()) && url.port() == 8786
                && url.encodedPath().startsWith("/v1/fixture-photo/");
        okhttp3.HttpUrl api = okhttp3.HttpUrl.get(container.getApiClient().getBaseUrl());
        if (!localFixture && (!url.isHttps() || !api.host().equals(url.host()) || api.port() != url.port())) {
            return null;
        }
        Request request = new Request.Builder()
                .url(url)
                .get()
                .header("Cache-Control", "no-store")
                .build();
        try (Response response = photoHttpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                return null;
            }
            ResponseBody body = response.body();
            if (body == null) {
                return null;
            }
            long length = body.contentLength();
            if (length > MAX_PHOTO_BYTES) {
                return null;
            }
            byte[] bytes = response.peekBody(MAX_PHOTO_BYTES + 1L).bytes();
            if (bytes.length == 0 || bytes.length > MAX_PHOTO_BYTES) {
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, 1280);
            opts.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        }
    }

    private static int computeSampleSize(int width, int height, int maxDim) {
        int sample = 1;
        int largest = Math.max(width, height);
        while (largest / sample > maxDim) {
            sample *= 2;
        }
        return sample;
    }

    private void postPhotoMessage(@NonNull String message, boolean showRetry) {
        container.getMainHandler().post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            photoProgress.setVisibility(View.GONE);
            photoImage.setVisibility(View.GONE);
            photoStatusView.setText(message);
            retryPhotoButton.setVisibility(showRetry ? View.VISIBLE : View.GONE);
        });
    }

    private void confirmDismissFlag(@NonNull AdminModels.AdminFlag flag) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.admin_dialog_dismiss_flag_title)
                .setMessage(getString(R.string.admin_dialog_dismiss_flag_body, AdminLabels.flagReason(flag.reason)))
                .setNegativeButton(R.string.admin_cancel, null)
                .setPositiveButton(R.string.admin_action_dismiss_flag, (d, w) ->
                        executeReportAction(
                                AdminModerationHelper.ACTION_DISMISS_FLAG,
                                AdminModerationHelper.REASON_FLAG_REVIEWED,
                                flag.id
                        ))
                .show();
    }

    private void promptModerationReason(@NonNull String action, int titleRes, int bodyRes) {
        String[] labels = new String[AdminModerationHelper.MODERATION_REASONS.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = AdminLabels.flagReason(AdminModerationHelper.MODERATION_REASONS[i]);
        }
        final int[] selectedIndex = {0};
        new MaterialAlertDialogBuilder(this)
                .setTitle(titleRes)
                .setSingleChoiceItems(labels, 0, (dialog, which) -> selectedIndex[0] = which)
                .setNegativeButton(R.string.admin_cancel, null)
                .setPositiveButton(R.string.admin_continue, (dialog, which) -> {
                    String reason = AdminModerationHelper.MODERATION_REASONS[selectedIndex[0]];
                    confirmReportAction(action, titleRes, bodyRes, reason);
                })
                .show();
    }

    private void confirmReportAction(
            @NonNull String action,
            int titleRes,
            int bodyRes,
            @NonNull String reason
    ) {
        String message = getString(bodyRes, AdminLabels.flagReason(reason));
        new MaterialAlertDialogBuilder(this)
                .setTitle(titleRes)
                .setMessage(message)
                .setNegativeButton(R.string.admin_cancel, null)
                .setPositiveButton(R.string.admin_confirm, (d, w) -> executeReportAction(action, reason, null))
                .show();
    }

    private void confirmResolveZone() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.admin_action_resolve_zone)
                .setMessage(R.string.admin_confirm_resolve_zone)
                .setNegativeButton(R.string.admin_cancel, null)
                .setPositiveButton(R.string.admin_action_resolve_zone, (d, w) -> executeResolveZone())
                .show();
    }

    private void executeReportAction(
            @NonNull String action,
            @NonNull String reason,
            @Nullable String flagId
    ) {
        if (actionInFlight || accessRevoked) {
            return;
        }
        review.submit(report.id, action, reason, flagId);
    }

    private void executeResolveZone() {
        if (!accessRevoked) {
            review.submit(report.zoneId, AdminModerationHelper.ACTION_RESOLVE,
                    AdminModerationHelper.REASON_HAZARD_CLEARED, null);
        }
    }

    private void applyActionSuccess(
            @NonNull String action,
            @Nullable String flagId,
            @NonNull AdminModels.AdminActionResponse response
    ) {
        // A no-op may mean a second moderator removed the item while this screen was open.
        modified = true;
        setResult(RESULT_OK);
        if (!response.changed) {
            Toast.makeText(this, getString(R.string.admin_review_action_noop,
                    AdminLabels.zoneState(response.zoneState)), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (response.zoneState != null) {
            report.zoneState = response.zoneState;
        }
        if (AdminModerationHelper.ACTION_HIDE_PHOTO.equals(action)) {
            ++photoGeneration;
            photoProgress.setVisibility(View.GONE);
            retryPhotoButton.setVisibility(View.GONE);
            photoImage.setImageDrawable(null);
            report.photoHidden = true;
            photoImage.setVisibility(View.GONE);
            photoStatusView.setText(R.string.admin_review_photo_hidden_unavailable);
        } else if (AdminModerationHelper.ACTION_HIDE_REPORT.equals(action)) {
            report.visibility = "hidden";
        } else if (AdminModerationHelper.ACTION_REMOVE_REPORT.equals(action)) {
            report.visibility = "removed";
            ++photoGeneration;
            photoImage.setImageDrawable(null);
            loadPhoto();
        } else if (AdminModerationHelper.ACTION_DISMISS_FLAG.equals(action) && flagId != null) {
            List<AdminModels.AdminFlag> remaining = new ArrayList<>();
            for (AdminModels.AdminFlag flag : report.safeFlags()) {
                if (!flagId.equals(flag.id)) {
                    remaining.add(flag);
                }
            }
            report.flags = remaining;
        }

        String zoneText = AdminLabels.zoneState(report.zoneState);
        String msg = getString(R.string.admin_review_action_done, zoneText);
        setBusy(false, msg);
        showFeedback(msg, R.color.tg_badge_visible_bg, R.color.tg_badge_visible_fg, false);
        renderReport();
    }

    private void handleActionError(@NonNull ApiError error) {
        if (error.isUnauthorized() || error.isForbidden()) {
            container.setCurrentProfile(null);
            accessRevoked = true;
            setResult(RESULT_OK);
            Toast.makeText(this, R.string.admin_access_denied_title, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (error.isConflict() || error.getStatusCode() == 404) {
            setResult(RESULT_OK);
            Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String text = error.getRequestId() != null
                ? error.getMessage() + " (Ref: " + shortId(error.getRequestId()) + ")"
                : error.getMessage();
        setBusy(false, null);
        showFeedback(text, R.color.tg_badge_flag_bg, R.color.tg_badge_flag_fg, false);
    }

    private void setBusy(boolean busy, @Nullable String progressMessage) {
        actionInFlight = busy;
        updateActionButtons();
        renderFlags();
        if (busy && progressMessage != null) {
            showFeedback(progressMessage, R.color.tg_surface_variant, R.color.tg_text_secondary, true);
        }
    }

    private void showFeedback(
            @NonNull String message,
            @ColorRes int bgRes,
            @ColorRes int fgRes,
            boolean showSpinner
    ) {
        feedbackBanner.setBackgroundColor(ContextCompat.getColor(this, bgRes));
        feedbackText.setText(message);
        feedbackText.setTextColor(ContextCompat.getColor(this, fgRes));
        feedbackProgress.setVisibility(showSpinner ? View.VISIBLE : View.GONE);
        feedbackBanner.setVisibility(View.VISIBLE);
        if (!showSpinner) {
            feedbackBanner.post(() -> ((android.widget.ScrollView)
                    findViewById(R.id.review_scroll)).smoothScrollTo(0, 0));
        }
    }

    private void styleBadge(@NonNull TextView view, @ColorRes int bgRes, @ColorRes int fgRes) {
        Drawable bg = view.getBackground();
        if (bg != null) {
            Drawable wrapped = DrawableCompat.wrap(bg.mutate());
            DrawableCompat.setTint(wrapped, ContextCompat.getColor(this, bgRes));
            view.setBackground(wrapped);
        }
        view.setTextColor(ContextCompat.getColor(this, fgRes));
    }

    @NonNull
    private static String shortId(@Nullable String id) {
        if (id == null) {
            return "unknown";
        }
        return id.length() > 8 ? id.substring(id.length() - 8) : id;
    }

    @SuppressWarnings("deprecation")
    @Nullable
    private static AdminModels.AdminReportItem readSerializable(@Nullable Bundle bundle, @NonNull String key) {
        if (bundle == null) {
            return null;
        }
        Object value = bundle.getSerializable(key);
        return value instanceof AdminModels.AdminReportItem ? (AdminModels.AdminReportItem) value : null;
    }
}
