package com.example.ssuui.owner;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.ssuui.R;
import com.example.ssuui.Ticket;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 대기열 관리 손님 카드 목록.
 * 대기 중이면 [입장 처리]만, 호출됨이면 [재호출] [불참] [입장 처리]를 보여 주고,
 * 호출된 카드는 남은 입장 시간(지나면 지연 시간)을 태그에 매초 다시 그린다.
 */
class QueueTicketAdapter extends ListAdapter<Ticket, QueueTicketAdapter.Holder> {

    /** 1초마다 시간·태그만 다시 그릴 때 */
    static final Object PAYLOAD_TICK = new Object();

    interface Actions {
        void onEnter(@NonNull Ticket ticket);
        void onRecall(@NonNull Ticket ticket);
        void onNoShow(@NonNull Ticket ticket);
    }

    private final Actions actions;
    private final Set<String> busyIds = new HashSet<>();
    private int entryLimitMinutes;

    QueueTicketAdapter(@NonNull Actions actions) {
        super(DIFF);
        this.actions = actions;
    }

    /** 매장 입장 제한시간이 바뀌면 남은 시간 계산이 달라지므로 다시 그림 */
    void setEntryLimitMinutes(int minutes) {
        if (entryLimitMinutes == minutes) return;
        entryLimitMinutes = minutes;
        notifyItemRangeChanged(0, getItemCount(), PAYLOAD_TICK);
    }

    /** 요청 중인 카드는 버튼을 막는다 */
    void setBusy(@NonNull String ticketId, boolean busy) {
        boolean changed = busy ? busyIds.add(ticketId) : busyIds.remove(ticketId);
        if (!changed) return;
        List<Ticket> items = getCurrentList();
        for (int i = 0; i < items.size(); i++) {
            if (ticketId.equals(items.get(i).ticketId)) notifyItemChanged(i);
        }
    }

    boolean isBusy(@NonNull String ticketId) {
        return busyIds.contains(ticketId);
    }

    /** 호출된 손님이 있어야 매초 갱신이 필요 */
    boolean hasCalled() {
        for (Ticket ticket : getCurrentList()) {
            if (ticket.isCalled()) return true;
        }
        return false;
    }

    /**
     * 대기표를 복사해서 목록에 넣는다. AdminQueueManager 는 전화번호가 늦게 오면 같은 Ticket 객체를 고쳐서
     * 같은 목록으로 다시 주므로, 복사본이어야 DiffUtil 이 바뀐 카드를 알아챈다.
     */
    void submitTickets(@NonNull List<Ticket> tickets, @NonNull Runnable onCommitted) {
        List<Ticket> copies = new ArrayList<>(tickets.size());
        for (Ticket ticket : tickets) {
            Ticket copy = new Ticket();
            copy.ticketId = ticket.ticketId;
            copy.storeId = ticket.storeId;
            copy.storeName = ticket.storeName;
            copy.number = ticket.number;
            copy.partySize = ticket.partySize;
            copy.status = ticket.status;
            copy.calledAtMillis = ticket.calledAtMillis;
            copy.recalledAtMillis = ticket.recalledAtMillis;
            copy.phoneMasked = ticket.phoneMasked;
            copies.add(copy);
        }
        submitList(copies, onCommitted);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_queue_ticket, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
        if (payloads.contains(PAYLOAD_TICK)) {
            holder.bindTime(getItem(position));
        } else {
            super.onBindViewHolder(holder, position, payloads);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        holder.bind(getItem(position));
    }

    class Holder extends RecyclerView.ViewHolder {
        private final MaterialCardView card;
        private final TextView number;
        private final TextView tag;
        private final TextView party;
        private final TextView phone;
        private final Button recall;
        private final Button noShow;
        private final Button enterCalled;
        private final Button enterWaiting;

        Holder(@NonNull View itemView) {
            super(itemView);
            card = (MaterialCardView) itemView;
            number = itemView.findViewById(R.id.dash_ticket_number);
            tag = itemView.findViewById(R.id.dash_ticket_tag);
            party = itemView.findViewById(R.id.dash_ticket_party);
            phone = itemView.findViewById(R.id.dash_ticket_phone);
            recall = itemView.findViewById(R.id.dash_ticket_recall);
            noShow = itemView.findViewById(R.id.dash_ticket_no_show);
            enterCalled = itemView.findViewById(R.id.dash_ticket_enter_called);
            enterWaiting = itemView.findViewById(R.id.dash_ticket_enter_waiting);

            recall.setOnClickListener(v -> act(actions::onRecall));
            noShow.setOnClickListener(v -> act(actions::onNoShow));
            enterCalled.setOnClickListener(v -> act(actions::onEnter));
            enterWaiting.setOnClickListener(v -> act(actions::onEnter));
        }

        private void act(@NonNull Action action) {
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;
            action.run(getItem(position));
        }

        void bind(@NonNull Ticket ticket) {
            Context context = itemView.getContext();
            number.setText(context.getString(R.string.dash_ticket_number, ticket.number));
            party.setText(context.getString(R.string.dash_party, ticket.partySize));
            phone.setText(ticket.phoneMasked);
            phone.setVisibility(ticket.phoneMasked == null ? View.GONE : View.VISIBLE);

            boolean called = ticket.isCalled();
            recall.setVisibility(called ? View.VISIBLE : View.GONE);
            noShow.setVisibility(called ? View.VISIBLE : View.GONE);
            enterCalled.setVisibility(called ? View.VISIBLE : View.GONE);
            enterWaiting.setVisibility(called ? View.GONE : View.VISIBLE);

            boolean enabled = !busyIds.contains(ticket.ticketId);
            recall.setEnabled(enabled);
            noShow.setEnabled(enabled);
            enterCalled.setEnabled(enabled);
            enterWaiting.setEnabled(enabled);

            bindTime(ticket);
        }

        /** 상태 태그와 카드 테두리 (호출 후 시간이 지나면 지연으로 바뀜) */
        void bindTime(@NonNull Ticket ticket) {
            Context context = itemView.getContext();
            if (!ticket.isCalled()) {
                paintTag(context.getString(R.string.dash_tag_waiting),
                        R.color.primary_container, R.color.primary, R.color.on_primary_container);
                paintStroke(R.color.outline_variant, 1);
            } else if (ticket.isLate(entryLimitMinutes)) {
                long over = -ticket.remainingEntryMillis(entryLimitMinutes);
                paintTag(context.getString(R.string.dash_tag_late, clock(over)),
                        R.color.error_container, R.color.error, R.color.on_error_container);
                paintStroke(R.color.error, 2);
            } else {
                // 호출 시각이 아직 서버에서 안 왔으면 제한시간 전체가 남은 것으로
                long remaining = ticket.remainingEntryMillis(entryLimitMinutes);
                if (remaining == Long.MAX_VALUE) remaining = entryLimitMinutes * 60_000L;
                paintTag(context.getString(R.string.dash_tag_called, clock(remaining)),
                        R.color.accent_container, R.color.accent, R.color.on_accent_container);
                paintStroke(R.color.accent, 2);
            }
        }

        private void paintTag(@NonNull String text, @ColorRes int background, @ColorRes int dot, @ColorRes int content) {
            Context context = itemView.getContext();
            tag.setText(text);
            tag.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(context, background)));
            TextViewCompat.setCompoundDrawableTintList(tag, ColorStateList.valueOf(ContextCompat.getColor(context, dot)));
            tag.setTextColor(ContextCompat.getColor(context, content));
        }

        private void paintStroke(@ColorRes int color, int widthDp) {
            card.setStrokeColor(ContextCompat.getColor(card.getContext(), color));
            card.setStrokeWidth(Math.round(widthDp * card.getResources().getDisplayMetrics().density));
        }
    }

    private interface Action {
        void run(@NonNull Ticket ticket);
    }

    /** m:ss (음수는 0으로, 초는 올림해서 0:00 이 되기 전까지 1초가 남아 보이게) */
    @NonNull
    private static String clock(long millis) {
        long seconds = Math.max(0, (millis + 999) / 1000);
        return String.format(Locale.KOREA, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static final DiffUtil.ItemCallback<Ticket> DIFF = new DiffUtil.ItemCallback<Ticket>() {
        @Override
        public boolean areItemsTheSame(@NonNull Ticket oldItem, @NonNull Ticket newItem) {
            return Objects.equals(oldItem.ticketId, newItem.ticketId);
        }

        @Override
        public boolean areContentsTheSame(@NonNull Ticket oldItem, @NonNull Ticket newItem) {
            return oldItem.number == newItem.number
                    && Objects.equals(oldItem.status, newItem.status)
                    && oldItem.calledAtMillis == newItem.calledAtMillis
                    && oldItem.recalledAtMillis == newItem.recalledAtMillis
                    && Objects.equals(oldItem.phoneMasked, newItem.phoneMasked)
                    && oldItem.partySize == newItem.partySize;
        }
    };
}
