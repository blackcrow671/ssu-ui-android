package com.example.ssuui.map;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.ssuui.R;

import java.util.Collections;
import java.util.List;

public class StoreListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    static final int BUSY_FROM_TEAMS = 6; // 이 팀 수부터 주황 태그
    private static final int AD_POSITION = 1; // 첫 매장 바로 아래

    public static final class Row {
        public final MapStore store;
        public final int walkMinutes;

        public Row(@NonNull MapStore store, int walkMinutes) {
            this.store = store;
            this.walkMinutes = walkMinutes;
        }
    }

    public interface OnRowClickListener {
        void onRowClick(@NonNull Row row);
    }

    private List<Row> rows = Collections.emptyList();
    private boolean hasAd;
    private final OnRowClickListener listener;
    private final Runnable onAdClick;

    public StoreListAdapter(@NonNull OnRowClickListener listener, @NonNull Runnable onAdClick) {
        this.listener = listener;
        this.onAdClick = onAdClick;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void submit(@NonNull List<Row> newRows, boolean showAd) {
        rows = newRows;
        hasAd = showAd && !rows.isEmpty();
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return hasAd && position == AD_POSITION ? R.layout.item_map_ad : R.layout.item_map_store;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(viewType, parent, false);
        if (viewType == R.layout.item_map_ad) {
            view.setOnClickListener(v -> onAdClick.run());
            return new RecyclerView.ViewHolder(view) {};
        }
        return new Holder(view, listener);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof Holder) {
            int rowIndex = hasAd && position > AD_POSITION ? position - 1 : position;
            ((Holder) holder).bind(rows.get(rowIndex));
        }
    }

    @Override
    public int getItemCount() {
        return rows.size() + (hasAd ? 1 : 0);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        private final TextView name;
        private final TextView meta;
        private final TextView tag;
        private Row boundRow;

        Holder(@NonNull View itemView, @NonNull OnRowClickListener listener) {
            super(itemView);
            name = itemView.findViewById(R.id.row_name);
            meta = itemView.findViewById(R.id.row_meta);
            tag = itemView.findViewById(R.id.row_tag);
            itemView.setOnClickListener(v -> listener.onRowClick(boundRow));
        }

        void bind(@NonNull Row row) {
            boundRow = row;
            Context context = itemView.getContext();
            MapStore store = row.store;

            name.setText(store.getName());
            String note = store.getLocationNote();
            meta.setText(note == null || note.trim().isEmpty()
                    ? context.getString(R.string.map_row_meta, row.walkMinutes, store.getMinutesPerTeam())
                    : context.getString(R.string.map_row_meta_note, note.trim(), row.walkMinutes, store.getMinutesPerTeam()));

            if (!store.acceptsQueue()) {
                tag.setText(R.string.map_tag_paused);
                paintTag(R.color.surface_container, R.color.outline, R.color.on_surface_variant);
                return;
            }

            int teams = store.getWaitingCount();
            tag.setText(context.getString(R.string.map_tag_waiting, teams));
            if (teams == 0) {
                paintTag(R.color.success_container, R.color.success, R.color.on_success_container);
            } else if (teams < BUSY_FROM_TEAMS) {
                paintTag(R.color.primary_container, R.color.primary, R.color.on_primary_container);
            } else {
                paintTag(R.color.accent_container, R.color.accent, R.color.on_accent_container);
            }
        }

        private void paintTag(@ColorRes int background, @ColorRes int dot, @ColorRes int text) {
            Context context = itemView.getContext();
            tag.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(context, background)));
            tag.setCompoundDrawableTintList(ColorStateList.valueOf(ContextCompat.getColor(context, dot)));
            tag.setTextColor(ContextCompat.getColor(context, text));
        }
    }
}
