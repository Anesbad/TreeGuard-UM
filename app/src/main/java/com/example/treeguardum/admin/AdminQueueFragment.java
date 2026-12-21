package com.example.treeguardum.admin;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.example.treeguardum.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * FR6.1 Admin Report Queue screen with status, category, area, time-range, and sort controls,
 * cursor pagination, pull-to-refresh, and explicit loading/empty/offline/access-denied states.
 */
public final class AdminQueueFragment extends Fragment {

    private static final String[] STATUS_OPTIONS = {"visible", "hidden", "removed", "flagged"};
    private static final String[] CATEGORY_OPTIONS = {
            "leaning_tree", "broken_branch", "fallen_tree", "blocked_road", "other"
    };
    private static final int[] WINDOW_OPTIONS = {1, 7, 30};

    private AdminQueueViewModel viewModel;
    private AdminQueueAdapter adapter;

    private TextView summaryView;
    private Chip quickFlaggedChip;
    private Chip activeSummaryChip;
    private Chip clearFiltersChip;
    private LinearLayout errorBanner;
    private TextView errorBannerText;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView recyclerView;
    private LinearLayout footerLoadMore;
    private ProgressBar progressLoadMore;
    private MaterialButton buttonLoadMore;

    private LinearLayout stateLayout;
    private ProgressBar stateProgress;
    private ImageView stateImage;
    private TextView stateTitle;
    private TextView stateBody;
    private MaterialButton stateActionButton;

    private List<AdminModels.AdminArea> latestAreas = Collections.emptyList();
    private boolean updatingChipProgrammatically;

    private final ActivityResultLauncher<Intent> reviewLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && viewModel != null) {
                    viewModel.refresh();
                }
            }
    );

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        return inflater.inflate(R.layout.fragment_admin_queue, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        summaryView = view.findViewById(R.id.text_queue_summary);
        MaterialButton filterButton = view.findViewById(R.id.button_filter_sort);
        quickFlaggedChip = view.findViewById(R.id.chip_quick_flagged);
        activeSummaryChip = view.findViewById(R.id.chip_active_summary);
        clearFiltersChip = view.findViewById(R.id.chip_clear_filters);
        errorBanner = view.findViewById(R.id.banner_queue_error);
        errorBannerText = view.findViewById(R.id.text_queue_error_banner);
        MaterialButton bannerRetry = view.findViewById(R.id.button_banner_retry);
        swipeRefresh = view.findViewById(R.id.swipe_queue);
        recyclerView = view.findViewById(R.id.recycler_admin_reports);
        footerLoadMore = view.findViewById(R.id.footer_load_more);
        progressLoadMore = view.findViewById(R.id.progress_load_more);
        buttonLoadMore = view.findViewById(R.id.button_load_more);

        stateLayout = view.findViewById(R.id.layout_queue_state);
        stateProgress = view.findViewById(R.id.progress_queue_initial);
        stateImage = view.findViewById(R.id.image_queue_state);
        stateTitle = view.findViewById(R.id.text_queue_state_title);
        stateBody = view.findViewById(R.id.text_queue_state_body);
        stateActionButton = view.findViewById(R.id.button_queue_state_action);

        adapter = new AdminQueueAdapter(this::onReportSelected);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        recyclerView.setAdapter(adapter);

        viewModel = new ViewModelProvider(requireActivity()).get(AdminQueueViewModel.class);

        filterButton.setOnClickListener(v -> showFilterDialog());
        activeSummaryChip.setOnClickListener(v -> showFilterDialog());
        clearFiltersChip.setOnClickListener(v -> viewModel.resetFilters());
        quickFlaggedChip.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingChipProgrammatically) {
                return;
            }
            AdminQueueFilter current = viewModel.currentFilter();
            String nextStatus = isChecked ? "flagged" : ("flagged".equals(current.status) ? null : current.status);
            viewModel.applyFilter(current.withStatus(nextStatus));
        });

        swipeRefresh.setColorSchemeResources(R.color.tg_primary);
        swipeRefresh.setOnRefreshListener(() -> viewModel.refresh());
        bannerRetry.setOnClickListener(v -> viewModel.refresh());
        buttonLoadMore.setOnClickListener(v -> viewModel.loadMore());

        observeViewModel();
        viewModel.loadIfNeeded();
    }

    private void observeViewModel() {
        viewModel.getReports().observe(getViewLifecycleOwner(), list -> {
            adapter.submitList(list);
            renderState();
        });
        viewModel.getAreas().observe(getViewLifecycleOwner(), list -> {
            latestAreas = list == null ? Collections.emptyList() : list;
            renderFilterBar(viewModel.currentFilter());
        });
        viewModel.getFilter().observe(getViewLifecycleOwner(), this::renderFilterBar);
        viewModel.getNextCursor().observe(getViewLifecycleOwner(), cursor -> {
            footerLoadMore.setVisibility(cursor != null ? View.VISIBLE : View.GONE);
            renderState();
        });
        viewModel.getLoading().observe(getViewLifecycleOwner(), isLoading -> {
            boolean loadingNow = Boolean.TRUE.equals(isLoading);
            if (!loadingNow) {
                swipeRefresh.setRefreshing(false);
            }
            renderState();
        });
        viewModel.getLoadingMore().observe(getViewLifecycleOwner(), isLoadingMore -> {
            boolean busy = Boolean.TRUE.equals(isLoadingMore);
            progressLoadMore.setVisibility(busy ? View.VISIBLE : View.GONE);
            buttonLoadMore.setEnabled(!busy);
            buttonLoadMore.setText(busy ? R.string.admin_loading_more : R.string.admin_load_more);
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), msg -> renderState());
        viewModel.getAccessDenied().observe(getViewLifecycleOwner(), denied -> renderState());
    }

    private void renderFilterBar(@NonNull AdminQueueFilter active) {
        updatingChipProgrammatically = true;
        quickFlaggedChip.setChecked("flagged".equals(active.status));
        updatingChipProgrammatically = false;

        int activeCount = active.activeFilterCount();
        if (activeCount > 0) {
            List<String> parts = new ArrayList<>();
            if (active.status != null && !"flagged".equals(active.status)) {
                parts.add(AdminLabels.visibility(active.status));
            }
            if (active.category != null) {
                parts.add(AdminLabels.category(active.category));
            }
            if (active.area != null) {
                parts.add(areaLabelFor(active.area));
            }
            if (active.windowDays != AdminQueueFilter.DEFAULT_WINDOW_DAYS) {
                parts.add(active.windowDays + "d");
            }
            if (!AdminQueueFilter.SORT_NEWEST.equals(active.sort)) {
                parts.add(AdminLabels.sortOrder(active.sort));
            }
            if (!parts.isEmpty()) {
                activeSummaryChip.setText(android.text.TextUtils.join(" · ", parts));
                activeSummaryChip.setVisibility(View.VISIBLE);
            } else {
                activeSummaryChip.setVisibility(View.GONE);
            }
            clearFiltersChip.setVisibility(View.VISIBLE);
        } else {
            activeSummaryChip.setVisibility(View.GONE);
            clearFiltersChip.setVisibility(View.GONE);
        }
    }

    private void renderState() {
        List<AdminModels.AdminReportItem> items = viewModel.getReports().getValue();
        int count = items == null ? 0 : items.size();
        boolean loading = Boolean.TRUE.equals(viewModel.getLoading().getValue());
        boolean denied = Boolean.TRUE.equals(viewModel.getAccessDenied().getValue());
        String error = viewModel.getErrorMessage().getValue();
        AdminQueueFilter active = viewModel.currentFilter();

        if (denied) {
            summaryView.setText(R.string.admin_access_denied_title);
            swipeRefresh.setVisibility(View.GONE);
            errorBanner.setVisibility(View.GONE);
            stateLayout.setVisibility(View.VISIBLE);
            stateProgress.setVisibility(View.GONE);
            stateImage.setVisibility(View.VISIBLE);
            stateTitle.setText(R.string.admin_access_denied_title);
            stateBody.setText(error != null ? error : getString(R.string.admin_access_denied_body));
            stateActionButton.setText(R.string.admin_back_to_account);
            stateActionButton.setVisibility(View.VISIBLE);
            stateActionButton.setOnClickListener(v -> requireActivity().finish());
            return;
        }

        if (loading && count == 0) {
            summaryView.setText(R.string.admin_queue_loading);
            swipeRefresh.setVisibility(View.GONE);
            errorBanner.setVisibility(View.GONE);
            stateLayout.setVisibility(View.VISIBLE);
            stateProgress.setVisibility(View.VISIBLE);
            stateImage.setVisibility(View.GONE);
            stateTitle.setText(R.string.admin_queue_loading);
            stateBody.setText(active.windowDays == 1 ? getString(R.string.admin_window_24h)
                    : getResources().getQuantityString(R.plurals.admin_window_days, active.windowDays, active.windowDays));
            stateActionButton.setVisibility(View.GONE);
            return;
        }

        if (error != null && count == 0) {
            summaryView.setText(R.string.admin_queue_error_title);
            swipeRefresh.setVisibility(View.GONE);
            errorBanner.setVisibility(View.GONE);
            stateLayout.setVisibility(View.VISIBLE);
            stateProgress.setVisibility(View.GONE);
            stateImage.setVisibility(View.VISIBLE);
            stateTitle.setText(R.string.admin_queue_error_title);
            stateBody.setText(error);
            stateActionButton.setText(R.string.admin_retry);
            stateActionButton.setVisibility(View.VISIBLE);
            stateActionButton.setOnClickListener(v -> viewModel.refresh());
            return;
        }

        if (count == 0) {
            summaryView.setText(getString(R.string.admin_queue_count_zero));
            swipeRefresh.setVisibility(View.GONE);
            errorBanner.setVisibility(View.GONE);
            stateLayout.setVisibility(View.VISIBLE);
            stateProgress.setVisibility(View.GONE);
            stateImage.setVisibility(View.VISIBLE);
            stateTitle.setText(R.string.admin_queue_empty_title);
            stateBody.setText(active.hasActiveFilters()
                    ? R.string.admin_queue_empty_filtered
                    : R.string.admin_queue_empty_body);
            if (active.hasActiveFilters()) {
                stateActionButton.setText(R.string.admin_clear_filters);
                stateActionButton.setVisibility(View.VISIBLE);
                stateActionButton.setOnClickListener(v -> viewModel.resetFilters());
            } else {
                stateActionButton.setText(R.string.admin_refresh);
                stateActionButton.setVisibility(View.VISIBLE);
                stateActionButton.setOnClickListener(v -> viewModel.refresh());
            }
            return;
        }

        // Loaded data visible
        boolean hasMore = viewModel.getNextCursor().getValue() != null;
        String range = active.windowDays == 1 ? getString(R.string.admin_window_24h)
                : getResources().getQuantityString(R.plurals.admin_window_days, active.windowDays, active.windowDays);
        summaryView.setText(getResources().getQuantityString(R.plurals.admin_queue_size,
                count, count, hasMore ? "+" : "", range));
        stateLayout.setVisibility(View.GONE);
        swipeRefresh.setVisibility(View.VISIBLE);
        if (error != null) {
            errorBannerText.setText(error);
            errorBanner.setVisibility(View.VISIBLE);
        } else {
            errorBanner.setVisibility(View.GONE);
        }
    }

    private void showFilterDialog() {
        AdminQueueFilter current = viewModel.currentFilter();
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        View sheet = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_admin_filters, (ViewGroup) requireView(), false);
        dialog.setContentView(sheet);

        ChipGroup statusGroup = sheet.findViewById(R.id.chips_filter_status);
        ChipGroup categoryGroup = sheet.findViewById(R.id.chips_filter_category);
        ChipGroup areaGroup = sheet.findViewById(R.id.chips_filter_area);
        ChipGroup windowGroup = sheet.findViewById(R.id.chips_filter_window);
        ChipGroup sortGroup = sheet.findViewById(R.id.chips_filter_sort);

        // Status chips
        addFilterChip(statusGroup, getString(R.string.admin_all), null, current.status == null);
        for (String status : STATUS_OPTIONS) {
            addFilterChip(statusGroup, AdminLabels.visibility(status), status, status.equals(current.status));
        }

        // Category chips
        addFilterChip(categoryGroup, getString(R.string.admin_all), null, current.category == null);
        for (String category : CATEGORY_OPTIONS) {
            addFilterChip(categoryGroup, AdminLabels.category(category), category, category.equals(current.category));
        }

        // Area chips (server-supplied + unassigned)
        addFilterChip(areaGroup, getString(R.string.admin_all), null, current.area == null);
        for (AdminModels.AdminArea area : latestAreas) {
            if (area.id != null && area.label != null) {
                addFilterChip(areaGroup, area.label, area.id, area.id.equals(current.area));
            }
        }

        // Time window chips (<= 30 days)
        for (int days : WINDOW_OPTIONS) {
            String label = days == 1
                    ? getString(R.string.admin_window_24h)
                    : getResources().getQuantityString(R.plurals.admin_window_days, days, days);
            addFilterChip(windowGroup, label, String.valueOf(days), current.windowDays == days);
        }

        // Sort order chips
        addFilterChip(sortGroup, getString(R.string.admin_sort_newest), AdminQueueFilter.SORT_NEWEST,
                AdminQueueFilter.SORT_NEWEST.equals(current.sort));
        addFilterChip(sortGroup, getString(R.string.admin_sort_oldest), AdminQueueFilter.SORT_OLDEST,
                AdminQueueFilter.SORT_OLDEST.equals(current.sort));

        sheet.findViewById(R.id.button_dialog_reset).setOnClickListener(v -> {
            dialog.dismiss();
            viewModel.resetFilters();
        });
        sheet.findViewById(R.id.button_dialog_apply).setOnClickListener(v -> {
            String selectedStatus = selectedTag(statusGroup);
            String selectedCategory = selectedTag(categoryGroup);
            String selectedArea = selectedTag(areaGroup);
            String selectedWindow = selectedTag(windowGroup);
            String selectedSort = selectedTag(sortGroup);
            int days = AdminQueueFilter.DEFAULT_WINDOW_DAYS;
            if (selectedWindow != null) {
                try {
                    days = Integer.parseInt(selectedWindow);
                } catch (NumberFormatException ignored) {
                    days = AdminQueueFilter.DEFAULT_WINDOW_DAYS;
                }
            }
            dialog.dismiss();
            viewModel.applyFilter(new AdminQueueFilter(
                    selectedStatus,
                    selectedCategory,
                    selectedArea,
                    selectedSort,
                    days
            ));
        });

        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        dialog.show();
    }

    private void addFilterChip(
            @NonNull ChipGroup group,
            @NonNull String label,
            @Nullable String tagValue,
            boolean checked
    ) {
        Chip chip = new Chip(requireContext());
        chip.setId(View.generateViewId());
        chip.setText(label);
        chip.setCheckable(true);
        chip.setCheckedIconVisible(true);
        chip.setTag(tagValue);
        chip.setEnsureMinTouchTargetSize(true);
        chip.setChecked(checked);
        group.addView(chip);
    }

    @Nullable
    private static String selectedTag(@NonNull ChipGroup group) {
        int id = group.getCheckedChipId();
        if (id == View.NO_ID) {
            return null;
        }
        View chip = group.findViewById(id);
        if (chip == null || chip.getTag() == null) {
            return null;
        }
        return chip.getTag().toString();
    }

    @NonNull
    private String areaLabelFor(@NonNull String areaId) {
        for (AdminModels.AdminArea area : latestAreas) {
            if (areaId.equals(area.id) && area.label != null) {
                return area.label;
            }
        }
        return areaId;
    }

    private void onReportSelected(@NonNull AdminModels.AdminReportItem item) {
        reviewLauncher.launch(AdminReviewActivity.createIntent(requireContext(), item));
    }
}
