package com.example.treeguardum.admin;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.treeguardum.R;
import com.google.android.material.chip.ChipGroup;

import java.text.NumberFormat;
import java.util.Map;

/** FR6.3. Only the server's aggregate CSV is written, using a user-selected document URI. */
public final class AdminStatsFragment extends Fragment {
    private AdminStatsViewModel model;
    private final ActivityResultLauncher<String> picker = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("text/csv"), uri -> {
                if (uri != null) model.export(requireContext().getContentResolver(), uri);
            });

    public AdminStatsFragment() {
        super(R.layout.fragment_admin_stats);
    }

    @Override
    public void onViewCreated(@NonNull View root, @Nullable Bundle state) {
        model = new ViewModelProvider(this).get(AdminStatsViewModel.class);
        ChipGroup range = root.findViewById(R.id.stats_window);
        ChipGroup dimension = root.findViewById(R.id.stats_dimension);
        range.check(model.days == 1 ? R.id.stats_range_day :
                model.days == 30 ? R.id.stats_range_month : R.id.stats_range_week);
        dimension.check(R.id.stats_category);
        range.setOnCheckedStateChangeListener((group, ids) -> {
            int id = group.getCheckedChipId();
            int days = id == R.id.stats_range_day ? 1 : id == R.id.stats_range_month ? 30 : 7;
            if (days != model.days) model.load(days);
        });
        dimension.setOnCheckedStateChangeListener((group, ids) -> render(root));
        root.findViewById(R.id.stats_refresh).setOnClickListener(v -> {
            if (model.denied) requireActivity().finish();
            else model.load(model.days);
        });
        root.findViewById(R.id.stats_export).setOnClickListener(v -> {
            try {
                picker.launch("TreeGuard-UM-" + model.window.toIso.substring(0, 10)
                        + "-" + model.days + "d.csv");
            } catch (ActivityNotFoundException error) {
                Toast.makeText(requireContext(), R.string.stats_picker_error, Toast.LENGTH_LONG).show();
            }
        });
        root.findViewById(R.id.stats_share).setOnClickListener(v -> share());
        model.saved.observe(getViewLifecycleOwner(), uri -> {
            root.findViewById(R.id.stats_share).setVisibility(uri == null ? View.GONE : View.VISIBLE);
            if (uri != null && Boolean.TRUE.equals(model.busy.getValue())) {
                Toast.makeText(requireContext(), R.string.stats_saved, Toast.LENGTH_SHORT).show();
            }
        });
        model.busy.observe(getViewLifecycleOwner(), busy -> render(root));
        if (model.window == null) model.load(model.days);
    }

    private void share() {
        Uri uri = model.saved.getValue();
        if (uri == null) return;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/csv")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, getString(R.string.stats_share)));
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(requireContext(), R.string.stats_picker_error, Toast.LENGTH_LONG).show();
        }
    }

    private void render(View root) {
        AdminModels.AdminStatsResponse stats = model.data.getValue();
        boolean busy = Boolean.TRUE.equals(model.busy.getValue());
        root.findViewById(R.id.stats_progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.stats_content).setVisibility(stats == null ? View.GONE : View.VISIBLE);
        ChipGroup range = root.findViewById(R.id.stats_window);
        for (int i = 0; i < range.getChildCount(); i++) {
            range.getChildAt(i).setEnabled(!busy && !model.denied);
        }
        TextView refresh = root.findViewById(R.id.stats_refresh);
        refresh.setEnabled(!busy);
        refresh.setText(model.denied ? R.string.admin_back_to_account :
                model.failure.getValue() != null && stats == null ? R.string.admin_retry : R.string.admin_refresh);
        root.findViewById(R.id.stats_export).setEnabled(!busy && stats != null);
        TextView message = root.findViewById(R.id.stats_error);
        message.setText(model.failure.getValue());
        message.setVisibility(model.failure.getValue() == null ? View.GONE : View.VISIBLE);
        if (model.window != null) {
            text(root, R.id.stats_period, getString(R.string.stats_period,
                    AdminLabels.formatTimestamp(model.window.fromIso),
                    AdminLabels.formatTimestamp(model.window.toIso)));
        }
        if (stats == null) return;
        text(root, R.id.stats_reports, Integer.toString(stats.totalReports));
        text(root, R.id.stats_resolved, Integer.toString(stats.resolvedCount));
        text(root, R.id.stats_expired, Integer.toString(stats.expiredCount));
        TextView median = root.findViewById(R.id.stats_median);
        median.setTextSize(stats.medianMinutes == null ? 15 : 24);
        text(root, R.id.stats_median, stats.medianMinutes == null
                ? getString(R.string.stats_no_resolution)
                : getString(R.string.stats_minutes, NumberFormat.getInstance().format(stats.medianMinutes)));

        LinearLayout rows = root.findViewById(R.id.stats_rows);
        rows.removeAllViews();
        ChipGroup group = root.findViewById(R.id.stats_dimension);
        int id = group.getCheckedChipId();
        AdminStats.Dimension dimension = id == R.id.stats_area ? AdminStats.Dimension.AREA :
                id == R.id.stats_status ? AdminStats.Dimension.STATUS : AdminStats.Dimension.CATEGORY;
        for (Map.Entry<String, Integer> row : AdminStats.breakdown(stats, dimension)) {
            View item = getLayoutInflater().inflate(R.layout.item_admin_stat, rows, false);
            text(item, R.id.stat_label, row.getKey());
            text(item, R.id.stat_count, row.getValue().toString());
            ProgressBar bar = item.findViewById(R.id.stat_bar);
            bar.setMax(Math.max(1, stats.totalReports));
            bar.setProgress(row.getValue());
            rows.addView(item);
        }
        if (rows.getChildCount() == 0) {
            TextView empty = new TextView(requireContext());
            empty.setText(R.string.stats_empty);
            rows.addView(empty);
        }
    }

    private static void text(View root, int id, String value) {
        ((TextView) root.findViewById(id)).setText(value);
    }
}
