package com.example.treeguardum.admin;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.example.treeguardum.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Adapter rendering FR6.1 Admin Report Queue items with icon+text badges
 * so status is never communicated by colour alone.
 */
public final class AdminQueueAdapter extends RecyclerView.Adapter<AdminQueueAdapter.ReportViewHolder> {

    public interface OnReportClickListener {
        void onReportClick(@NonNull AdminModels.AdminReportItem item);
    }

    private final List<AdminModels.AdminReportItem> items = new ArrayList<>();
    private final OnReportClickListener listener;

    public AdminQueueAdapter(@NonNull OnReportClickListener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<AdminModels.AdminReportItem> updated) {
        final List<AdminModels.AdminReportItem> previous = new ArrayList<>(items);
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return previous.size();
            }

            @Override
            public int getNewListSize() {
                return updated.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPos, int newPos) {
                return Objects.equals(previous.get(oldPos).id, updated.get(newPos).id);
            }

            @Override
            public boolean areContentsTheSame(int oldPos, int newPos) {
                AdminModels.AdminReportItem a = previous.get(oldPos);
                AdminModels.AdminReportItem b = updated.get(newPos);
                return Objects.equals(a.visibility, b.visibility)
                        && Objects.equals(a.zoneState, b.zoneState)
                        && Objects.equals(a.category, b.category)
                        && Objects.equals(a.area, b.area)
                        && Objects.equals(a.receivedAt, b.receivedAt)
                        && Objects.equals(a.note, b.note)
                        && a.hasPhoto == b.hasPhoto
                        && a.photoHidden == b.photoHidden
                        && Objects.equals(a.zoneId, b.zoneId)
                        && a.safeFlags().equals(b.safeFlags());
            }
        });
        items.clear();
        items.addAll(updated);
        diff.dispatchUpdatesTo(this);
    }

    @NonNull
    @Override
    public ReportViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_report, parent, false);
        return new ReportViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ReportViewHolder holder, int position) {
        holder.bind(items.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class ReportViewHolder extends RecyclerView.ViewHolder {
        private final TextView categoryView;
        private final TextView flagBadgeView;
        private final TextView statusBadgeView;
        private final TextView metaView;
        private final TextView zoneStateView;
        private final TextView photoStateView;
        private final TextView noteView;
        private final TextView flagReasonsView;

        ReportViewHolder(@NonNull View itemView) {
            super(itemView);
            categoryView = itemView.findViewById(R.id.text_item_category);
            flagBadgeView = itemView.findViewById(R.id.text_item_flag_badge);
            statusBadgeView = itemView.findViewById(R.id.text_item_status_badge);
            metaView = itemView.findViewById(R.id.text_item_meta);
            zoneStateView = itemView.findViewById(R.id.text_item_zone_state);
            photoStateView = itemView.findViewById(R.id.text_item_photo_state);
            noteView = itemView.findViewById(R.id.text_item_note);
            flagReasonsView = itemView.findViewById(R.id.text_item_flag_reasons);
        }

        void bind(@NonNull AdminModels.AdminReportItem item, @NonNull OnReportClickListener listener) {
            Context context = itemView.getContext();
            String categoryLabel = AdminLabels.category(item.category);
            String visibilityLabel = AdminLabels.visibility(item.visibility);
            String areaLabel = item.area != null && !item.area.trim().isEmpty()
                    ? item.area
                    : context.getString(R.string.admin_unassigned_area);
            String timeLabel = AdminLabels.formatTimestamp(item.receivedAt);
            String zoneLabel = AdminLabels.zoneState(item.zoneState);

            categoryView.setText(categoryLabel);
            metaView.setText(context.getString(R.string.admin_item_meta_format, areaLabel, timeLabel));
            zoneStateView.setText(context.getString(R.string.admin_item_zone_format, zoneLabel));

            // Status pill with distinct text and contrast
            statusBadgeView.setText(visibilityLabel);
            if ("visible".equals(item.visibility)) {
                styleBadge(context, statusBadgeView, R.color.tg_badge_visible_bg, R.color.tg_badge_visible_fg);
            } else if ("hidden".equals(item.visibility)) {
                styleBadge(context, statusBadgeView, R.color.tg_badge_warn_bg, R.color.tg_badge_warn_fg);
            } else {
                styleBadge(context, statusBadgeView, R.color.tg_badge_muted_bg, R.color.tg_badge_muted_fg);
            }

            // Photo indicator
            if (!item.hasPhoto) {
                photoStateView.setText(R.string.admin_photo_none);
            } else if (item.photoHidden) {
                photoStateView.setText(R.string.admin_photo_hidden);
            } else {
                photoStateView.setText(R.string.admin_photo_available);
            }

            // Optional note preview
            if (item.note != null && !item.note.trim().isEmpty()) {
                noteView.setText(item.note.trim());
                noteView.setVisibility(View.VISIBLE);
            } else {
                noteView.setVisibility(View.GONE);
            }

            // Open flags badge and reason list
            List<AdminModels.AdminFlag> openFlags = item.safeFlags();
            if (!openFlags.isEmpty()) {
                int count = openFlags.size();
                flagBadgeView.setText(context.getResources().getQuantityString(R.plurals.admin_flag_count, count, count));
                styleBadge(context, flagBadgeView, R.color.tg_badge_flag_bg, R.color.tg_badge_flag_fg);
                TextViewCompat.setCompoundDrawableTintList(
                        flagBadgeView,
                        ColorStateList.valueOf(ContextCompat.getColor(context, R.color.tg_badge_flag_fg))
                );
                flagBadgeView.setVisibility(View.VISIBLE);

                StringBuilder reasons = new StringBuilder();
                for (int i = 0; i < Math.min(openFlags.size(), 3); i++) {
                    if (i > 0) {
                        reasons.append(", ");
                    }
                    reasons.append(AdminLabels.flagReason(openFlags.get(i).reason));
                }
                if (openFlags.size() > 3) {
                    reasons.append(" +").append(openFlags.size() - 3);
                }
                flagReasonsView.setText(context.getString(R.string.admin_open_flags_format, reasons.toString()));
                flagReasonsView.setVisibility(View.VISIBLE);
            } else {
                flagBadgeView.setVisibility(View.GONE);
                flagReasonsView.setVisibility(View.GONE);
            }

            StringBuilder desc = new StringBuilder()
                    .append(categoryLabel).append(", ").append(visibilityLabel)
                    .append(", ").append(areaLabel)
                    .append(", ").append(timeLabel)
                    .append(", zone ").append(zoneLabel);
            if (!openFlags.isEmpty()) {
                desc.append(", ").append(openFlags.size()).append(" open flag");
            }
            itemView.setContentDescription(desc.toString());
            itemView.setOnClickListener(v -> listener.onReportClick(item));
        }

        private static void styleBadge(
                @NonNull Context context,
                @NonNull TextView view,
                @ColorRes int bgRes,
                @ColorRes int fgRes
        ) {
            Drawable bg = view.getBackground();
            if (bg != null) {
                Drawable wrapped = DrawableCompat.wrap(bg.mutate());
                DrawableCompat.setTint(wrapped, ContextCompat.getColor(context, bgRes));
                view.setBackground(wrapped);
            }
            view.setTextColor(ContextCompat.getColor(context, fgRes));
        }
    }
}
