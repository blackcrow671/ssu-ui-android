package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.ssuui.AdStrip;
import com.example.ssuui.AdminQueueManager;
import com.example.ssuui.AuthManager;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.ProManager;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.example.ssuui.StoreStats;
import com.example.ssuui.Ticket;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.List;

/**
 * 사장님 대기열 관리 대시보드 (O4).
 * 위쪽 어두운 영역에서 대기 진행/일시중단을 바꾸고 대기 요약·운영 설정을 보며 다음 손님을 호출하고,
 * 아래 목록에서 손님마다 재호출·불참·입장 처리를 한다. 매장과 대기열은 화면이 보이는 동안 실시간으로 받는다.
 * 운영 통계 카드는 Pro 매장이면 오늘 입장 · 평균 대기를 보여 주고(누르면 운영 통계), 무료 매장이면 잠겨 있다(누르면 요금제).
 * 무료 매장이면 맨 아래 광고 띠를 보인다. 메뉴에서 QR 포스터 · 운영 설정 · 요금제 · 관리자 관리를 연다.
 */
public class QueueDashboardActivity extends MaeumActivity {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.owner.extra.STORE_ID";
    private static final long TICK_MILLIS = 1000;
    private static final long STATS_REFRESH_MILLIS = 30_000; // 대기열이 자주 바뀌어도 오늘 통계는 30초에 한 번까지만 다시 읽음

    private String storeId;

    private MaterialToolbar toolbar;
    private MaterialButton runningButton;
    private MaterialButton pausedButton;
    private TextView pauseReasonText;
    private TextView waitingCountText;
    private TextView summaryText;
    private TextView settingsText;
    private Button settingsEditButton;
    private View statsCard;
    private ImageView statsIcon;
    private TextView statsBody;
    private Button callButton;
    private TextView listTitle;
    private TextView errorText;
    private View emptyView;
    private QueueTicketAdapter adapter;

    @Nullable private ListenerRegistration storeReg;
    @Nullable private ListenerRegistration queueReg;
    @Nullable private StoreInfo store;
    @Nullable private List<Ticket> tickets;
    private boolean statusBusy;
    private boolean callBusy;
    private boolean started;

    // Pro 매장의 오늘 입장 · 평균 대기 (운영 통계 카드)
    @Nullable private StoreStats todayStats;
    private boolean todayStatsFailed;
    private int statsRequest;         // 마지막으로 보낸 요청 번호 (늦게 온 이전 응답은 버림)
    private long statsRequestedAt;    // 마지막 요청 시각 (SystemClock.elapsedRealtime), 0 이면 바로 읽음

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            adapter.notifyItemRangeChanged(0, adapter.getItemCount(), QueueTicketAdapter.PAYLOAD_TICK);
            handler.postDelayed(this, TICK_MILLIS);
        }
    };
    private final Runnable loadStatsLater = this::loadTodayStats;

    @NonNull
    static Intent newIntent(@NonNull Context context, @NonNull String storeId) {
        return new Intent(context, QueueDashboardActivity.class).putExtra(EXTRA_STORE_ID, storeId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storeId = getIntent().getStringExtra(EXTRA_STORE_ID);
        if (storeId == null) {
            finish();
            return;
        }
        Screens.setContentView(this, R.layout.activity_queue_dashboard);

        // 어두운 화면이라 상태 표시줄 아이콘은 밝게
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);

        toolbar = findViewById(R.id.dash_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_poster) {
                startActivity(QrPosterActivity.newIntent(this, storeId));
                return true;
            }
            if (item.getItemId() == R.id.action_queue_settings) {
                openQueueSettings();
                return true;
            }
            if (item.getItemId() == R.id.action_plan) {
                startActivity(PlanActivity.newIntent(this, storeId));
                return true;
            }
            if (item.getItemId() == R.id.action_admins) {
                startActivity(AdminsActivity.newIntent(this, storeId));
                return true;
            }
            if (item.getItemId() == R.id.action_logout) {
                AuthManager.getInstance().signOut();
                finish();
                return true;
            }
            return false;
        });

        runningButton = findViewById(R.id.dash_running);
        pausedButton = findViewById(R.id.dash_paused);
        pauseReasonText = findViewById(R.id.dash_pause_reason);
        waitingCountText = findViewById(R.id.dash_waiting_count);
        summaryText = findViewById(R.id.dash_summary);
        settingsText = findViewById(R.id.dash_settings);
        settingsEditButton = findViewById(R.id.dash_settings_edit);
        statsCard = findViewById(R.id.dash_stats);
        statsIcon = findViewById(R.id.dash_stats_icon);
        statsBody = findViewById(R.id.dash_stats_body);
        callButton = findViewById(R.id.dash_call_next);
        listTitle = findViewById(R.id.dash_list_title);
        errorText = findViewById(R.id.dash_error);
        emptyView = findViewById(R.id.dash_empty);

        runningButton.setOnClickListener(v -> resume());
        pausedButton.setOnClickListener(v -> askPause());
        callButton.setOnClickListener(v -> callNext());
        settingsEditButton.setOnClickListener(v -> openQueueSettings());
        statsCard.setOnClickListener(v -> openStats());

        adapter = new QueueTicketAdapter(new QueueTicketAdapter.Actions() {
            @Override
            public void onEnter(@NonNull Ticket ticket) {
                confirmEnter(ticket);
            }

            @Override
            public void onRecall(@NonNull Ticket ticket) {
                recall(ticket);
            }

            @Override
            public void onNoShow(@NonNull Ticket ticket) {
                confirmNoShow(ticket);
            }
        });
        RecyclerView list = findViewById(R.id.dash_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        renderStore();
        renderTickets();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        statsRequestedAt = 0; // 화면에 돌아올 때마다 오늘 통계를 새로 읽음
        AdminQueueManager manager = AdminQueueManager.getInstance();
        storeReg = manager.listenStore(storeId, new AdminQueueManager.StoreListener() {
            @Override
            public void onUpdate(StoreInfo info) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                store = info;
                if (!info.isPro()) {
                    todayStats = null; // 다시 Pro 가 되면 새로 읽음
                    todayStatsFailed = false;
                }
                Screens.showError(errorText, null);
                adapter.setEntryLimitMinutes(info.entryLimitMinutes);
                renderStore();
                AdStrip.show(findViewById(R.id.ad_strip), storeId, info.isPro());
                refreshTodayStats();
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                Screens.showError(errorText, message);
            }
        });
        queueReg = manager.listenQueue(storeId, new AdminQueueManager.QueueListener() {
            @Override
            public void onUpdate(List<Ticket> list) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                tickets = list;
                Screens.showError(errorText, null);
                adapter.submitTickets(list, () -> updateTicking());
                renderTickets();
                refreshTodayStats(); // 입장 · 호출 · 새 대기로 오늘 기록이 바뀜
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                Screens.showError(errorText, message);
            }
        });
        updateTicking();
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        if (storeReg != null) storeReg.remove();
        if (queueReg != null) queueReg.remove();
        storeReg = null;
        queueReg = null;
        handler.removeCallbacks(loadStatsLater);
        updateTicking();
    }

    /** 위쪽 영역: 진행/일시중단 토글, 대기 요약 (항상 서버에서 받은 마지막 매장 정보 기준) */
    private void renderStore() {
        StoreInfo info = store;
        boolean paused = info != null && "paused".equals(info.status);
        boolean running = info != null && "open".equals(info.status);
        // MaterialButton 은 꺼져 있으면 setChecked 를 무시하므로, 켠 상태에서 선택을 맞춘 뒤 잠근다
        runningButton.setEnabled(true);
        pausedButton.setEnabled(true);
        runningButton.setChecked(running);
        pausedButton.setChecked(paused);
        runningButton.setEnabled(info != null && !statusBusy);
        pausedButton.setEnabled(info != null && !statusBusy);

        if (paused && info.pauseReason != null) {
            pauseReasonText.setText(getString(R.string.dash_paused_reason, info.pauseReason));
            pauseReasonText.setVisibility(View.VISIBLE);
        } else {
            pauseReasonText.setVisibility(View.GONE);
        }

        if (info == null) return;
        if (info.name != null) toolbar.setTitle(info.name);
        waitingCountText.setText(getString(R.string.dash_waiting_count, info.waitingCount));
        summaryText.setText(getString(R.string.dash_summary, info.estimatedMinutes(), info.maxTeams));
        settingsText.setText(getString(R.string.dash_settings, info.minutesPerTeam, info.entryLimitMinutes));
        settingsEditButton.setEnabled(true);
        renderStatsCard();
    }

    /** 운영 설정 수정: 마지막으로 받은 매장 값으로 채워서 연다 (받기 전에는 열지 않음) */
    private void openQueueSettings() {
        StoreInfo info = store;
        if (info == null) return;
        startActivity(QueueSettingsActivity.newIntent(this, storeId, info));
    }

    /** 운영 통계 카드: Pro 면 오늘 입장 · 평균 대기 (누르면 운영 통계), 무료면 잠김 (누르면 요금제) */
    private void renderStatsCard() {
        StoreInfo info = store;
        if (info == null) return;
        boolean pro = info.isPro();
        statsCard.setVisibility(View.VISIBLE);
        statsIcon.setImageResource(pro ? R.drawable.ic_bar_chart : R.drawable.ic_lock);
        StoreStats today = todayStats;
        if (!pro) {
            statsBody.setText(R.string.dash_stats_body);
        } else if (today != null) {
            statsBody.setText(getString(R.string.dash_stats_today, today.entered, today.avgWaitMinutes));
        } else {
            statsBody.setText(todayStatsFailed ? R.string.dash_stats_open : R.string.dash_stats_loading);
        }
    }

    private void openStats() {
        StoreInfo info = store;
        if (info == null) return;
        startActivity(info.isPro()
                ? StatsActivity.newIntent(this, storeId, info.name)
                : PlanActivity.newIntent(this, storeId));
    }

    /** Pro 매장의 오늘 기록을 다시 읽는다. 바뀔 때마다 부르되 30초에 한 번까지만 (마지막 변화는 늦게라도 반영) */
    private void refreshTodayStats() {
        handler.removeCallbacks(loadStatsLater);
        StoreInfo info = store;
        if (!started || info == null || !info.isPro()) return;
        long wait = statsRequestedAt == 0 ? 0
                : statsRequestedAt + STATS_REFRESH_MILLIS - SystemClock.elapsedRealtime();
        if (wait <= 0) {
            loadTodayStats();
        } else {
            handler.postDelayed(loadStatsLater, wait);
        }
    }

    private void loadTodayStats() {
        statsRequestedAt = SystemClock.elapsedRealtime();
        int sent = ++statsRequest;
        ProManager.getInstance().loadStats(storeId, 1, new ProManager.StatsCallback() {
            @Override
            public void onSuccess(StoreStats stats) {
                if (Screens.isGone(QueueDashboardActivity.this) || sent != statsRequest) return;
                todayStats = stats;
                todayStatsFailed = false;
                renderStatsCard();
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(QueueDashboardActivity.this) || sent != statsRequest) return;
                todayStatsFailed = true;
                renderStatsCard();
            }
        });
    }

    /** 아래 목록 제목·빈 화면과 호출 버튼 상태 */
    private void renderTickets() {
        int count = tickets == null ? 0 : tickets.size();
        listTitle.setText(getString(R.string.dash_list_title, count));
        emptyView.setVisibility(tickets != null && count == 0 ? View.VISIBLE : View.GONE);
        renderCallButton();
    }

    private void renderCallButton() {
        boolean hasWaiting = false;
        if (tickets != null) {
            for (Ticket ticket : tickets) {
                if ("waiting".equals(ticket.status)) {
                    hasWaiting = true;
                    break;
                }
            }
        }
        callButton.setEnabled(hasWaiting && !callBusy);
    }

    /** 호출된 손님이 있고 화면이 보일 때만 1초마다 남은 시간을 다시 그림 */
    private void updateTicking() {
        handler.removeCallbacks(tick);
        if (started && adapter.hasCalled()) handler.postDelayed(tick, TICK_MILLIS);
    }

    private void askPause() {
        StoreInfo info = store;
        if (info == null || !"open".equals(info.status)) {
            renderStore();
            return;
        }
        // 고르기 전까지 토글은 서버 상태(진행 중) 그대로
        renderStore();
        String[] reasons = AdminQueueManager.PAUSE_REASONS.toArray(new String[0]);
        int[] picked = {0};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dash_pause_reason_title)
                .setSingleChoiceItems(reasons, 0, (dialog, which) -> picked[0] = which)
                .setPositiveButton(R.string.dash_pause_confirm, (dialog, which) -> setPaused(true, reasons[picked[0]]))
                .setNegativeButton(R.string.owner_cancel, null)
                .show();
    }

    private void resume() {
        StoreInfo info = store;
        if (info == null || !"paused".equals(info.status)) {
            renderStore();
            return;
        }
        setPaused(false, null);
    }

    private void setPaused(boolean paused, @Nullable String reason) {
        statusBusy = true;
        renderStore();
        AdminQueueManager.getInstance().setPaused(storeId, paused, reason, new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                statusBusy = false;
                renderStore();
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                statusBusy = false;
                renderStore();
                snack(message);
            }
        });
    }

    private void callNext() {
        callBusy = true;
        renderCallButton();
        AdminQueueManager.getInstance().callNext(storeId, new AdminQueueManager.CallCallback() {
            @Override
            public void onSuccess(int number) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                callBusy = false;
                renderCallButton();
                snack(getString(R.string.dash_called, number));
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                callBusy = false;
                renderCallButton();
                snack(message);
            }
        });
    }

    private void confirmEnter(@NonNull Ticket ticket) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.dash_enter_title, ticket.number))
                .setPositiveButton(R.string.dash_enter, (dialog, which) -> runTicket(ticket, Op.ENTER))
                .setNegativeButton(R.string.owner_cancel, null)
                .show();
    }

    private void confirmNoShow(@NonNull Ticket ticket) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.dash_no_show_title, ticket.number))
                .setMessage(R.string.dash_no_show_message)
                .setPositiveButton(R.string.dash_no_show, (dialog, which) -> runTicket(ticket, Op.NO_SHOW))
                .setNegativeButton(R.string.owner_cancel, null)
                .show();
    }

    private void recall(@NonNull Ticket ticket) {
        runTicket(ticket, Op.RECALL);
    }

    private enum Op { ENTER, RECALL, NO_SHOW }

    /** 카드 하나의 요청: 끝날 때까지 그 카드 버튼을 막는다 */
    private void runTicket(@NonNull Ticket ticket, @NonNull Op op) {
        String ticketId = ticket.ticketId;
        if (ticketId == null || adapter.isBusy(ticketId)) return;
        adapter.setBusy(ticketId, true);
        QueueManager.ResultCallback callback = new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                adapter.setBusy(ticketId, false);
                if (op == Op.RECALL) snack(getString(R.string.dash_recalled, ticket.number));
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(QueueDashboardActivity.this)) return;
                adapter.setBusy(ticketId, false);
                snack(message);
            }
        };
        AdminQueueManager manager = AdminQueueManager.getInstance();
        switch (op) {
            case ENTER:
                manager.markEntered(storeId, ticketId, callback);
                break;
            case RECALL:
                manager.recall(storeId, ticketId, callback);
                break;
            case NO_SHOW:
                manager.markNoShow(storeId, ticketId, callback);
                break;
        }
    }

    private void snack(@Nullable String message) {
        if (message == null) return;
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show();
    }
}
