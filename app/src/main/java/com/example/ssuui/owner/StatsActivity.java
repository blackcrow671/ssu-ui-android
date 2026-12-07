package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.ssuui.MaeumActivity;
import com.example.ssuui.ProManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreStats;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;

/**
 * 운영 통계 (O6).
 * 오늘 · 최근 7일 · 최근 30일 중 고른 기간의 총 대기, 평균 대기시간, 입장률, 취소 · 불참과
 * 시간대별 대기 팀 그래프를 보여 주고, 같은 기간의 대기 기록을 CSV(Excel)로 내보낸다.
 * 많이 본 메뉴와 지난 기간 대비 비교는 서버에 자료가 없어 보이지 않는다.
 */
public class StatsActivity extends MaeumActivity {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.owner.extra.STORE_ID";
    private static final String EXTRA_STORE_NAME = "com.example.ssuui.owner.extra.STORE_NAME";
    private static final String STATE_DAYS = "days";

    /** 기간 칩과 일 수 (같은 순서) */
    private static final int[] PERIOD_CHIPS = {R.id.stats_period_today, R.id.stats_period_week, R.id.stats_period_month};
    private static final int[] PERIOD_DAYS = {1, 7, 30};

    private String storeId;
    @Nullable private String storeName;
    private int days = 7;

    private View content;
    private View progress;
    private View errorGroup;
    private TextView errorText;
    private View actions;
    private TextView totalText;
    private TextView totalCaption;
    private TextView avgWaitText;
    private TextView entryRateText;
    private TextView entryRateCaption;
    private TextView droppedText;
    private TextView droppedCaption;
    private TextView peakText;
    private HourlyChartView chart;
    private View emptyText;
    private Button exportButton;

    /** 마지막으로 보낸 요청 번호 (기간을 바꾸면 이전 응답은 버림) */
    private int request;
    private boolean loaded;

    @NonNull
    static Intent newIntent(@NonNull Context context, @NonNull String storeId, @Nullable String storeName) {
        return new Intent(context, StatsActivity.class)
                .putExtra(EXTRA_STORE_ID, storeId)
                .putExtra(EXTRA_STORE_NAME, storeName);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storeId = getIntent().getStringExtra(EXTRA_STORE_ID);
        if (storeId == null) {
            finish();
            return;
        }
        storeName = getIntent().getStringExtra(EXTRA_STORE_NAME);
        if (savedInstanceState != null) days = savedInstanceState.getInt(STATE_DAYS, days);
        Screens.setContentView(this, R.layout.activity_stats);

        MaterialToolbar toolbar = findViewById(R.id.stats_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        content = findViewById(R.id.stats_content);
        progress = findViewById(R.id.stats_progress);
        errorGroup = findViewById(R.id.stats_error);
        errorText = findViewById(R.id.stats_error_text);
        actions = findViewById(R.id.stats_actions);
        totalText = findViewById(R.id.stats_total);
        totalCaption = findViewById(R.id.stats_total_caption);
        avgWaitText = findViewById(R.id.stats_avg_wait);
        entryRateText = findViewById(R.id.stats_entry_rate);
        entryRateCaption = findViewById(R.id.stats_entry_rate_caption);
        droppedText = findViewById(R.id.stats_dropped);
        droppedCaption = findViewById(R.id.stats_dropped_caption);
        peakText = findViewById(R.id.stats_peak);
        chart = findViewById(R.id.stats_chart);
        emptyText = findViewById(R.id.stats_empty);
        exportButton = findViewById(R.id.stats_export);

        findViewById(R.id.stats_retry).setOnClickListener(v -> load());
        exportButton.setOnClickListener(v -> export());

        ChipGroup period = findViewById(R.id.stats_period);
        period.check(chipOf(days));
        period.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int picked = daysOf(checkedIds.get(0));
            if (picked == days) return;
            days = picked;
            load();
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        load();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_DAYS, days);
    }

    private static int chipOf(int days) {
        for (int i = 0; i < PERIOD_DAYS.length; i++) {
            if (PERIOD_DAYS[i] == days) return PERIOD_CHIPS[i];
        }
        return R.id.stats_period_week;
    }

    private static int daysOf(int chipId) {
        for (int i = 0; i < PERIOD_CHIPS.length; i++) {
            if (PERIOD_CHIPS[i] == chipId) return PERIOD_DAYS[i];
        }
        return 7;
    }

    /** 고른 기간의 통계를 불러온다 (이미 보여 준 내용은 새 결과가 올 때까지 둠) */
    private void load() {
        int sent = ++request;
        int requestedDays = days;
        if (!loaded) showState(progress);
        ProManager.getInstance().loadStats(storeId, requestedDays, new ProManager.StatsCallback() {
            @Override
            public void onSuccess(StoreStats stats) {
                if (Screens.isGone(StatsActivity.this)) return;
                if (sent != request) return;
                loaded = true;
                render(stats);
                showState(content);
                actions.setVisibility(View.VISIBLE);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(StatsActivity.this)) return;
                if (sent != request) return;
                if (loaded) {
                    snackbar(message).setAction(R.string.stats_retry, v -> load()).show();
                } else {
                    errorText.setText(message);
                    showState(errorGroup);
                }
            }
        });
    }

    private void render(@NonNull StoreStats s) {
        totalText.setText(getString(R.string.stats_teams, s.total));
        totalCaption.setText(getString(R.string.stats_waiting_now, s.waitingNow));
        avgWaitText.setText(getString(R.string.stats_minutes, s.avgWaitMinutes));
        entryRateText.setText(getString(R.string.stats_percent, s.entryRatePercent));
        entryRateCaption.setText(getString(R.string.stats_entered, s.entered));
        droppedText.setText(getString(R.string.stats_teams, s.cancelled + s.noShow));
        droppedCaption.setText(getString(R.string.stats_dropped_detail, s.cancelled, s.noShow));

        if (s.peakHour >= 0) {
            peakText.setText(getString(R.string.stats_peak, s.peakHour, s.peakHour + 1));
            peakText.setVisibility(View.VISIBLE);
        } else {
            peakText.setVisibility(View.GONE);
        }
        chart.setData(s.hourly, s.peakHour);
        emptyText.setVisibility(s.total == 0 ? View.VISIBLE : View.GONE);
    }

    /** 고른 기간의 대기 기록을 CSV 로 만들어 공유 화면을 띄운다 */
    private void export() {
        exportButton.setEnabled(false);
        exportButton.setText(R.string.stats_exporting);
        ProManager.getInstance().exportCsv(this, storeId, storeName, days, new ProManager.ExportCallback() {
            @Override
            public void onSuccess(Intent shareIntent) {
                if (Screens.isGone(StatsActivity.this)) return;
                resetExportButton();
                startActivity(shareIntent);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(StatsActivity.this)) return;
                resetExportButton();
                snackbar(message).show();
            }
        });
    }

    private void resetExportButton() {
        exportButton.setEnabled(true);
        exportButton.setText(R.string.stats_export);
    }

    /** 아래 고정 버튼을 가리지 않도록 버튼 위에 띄움 */
    @NonNull
    private Snackbar snackbar(@NonNull String message) {
        Snackbar snackbar = Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG);
        if (actions.getVisibility() == View.VISIBLE) snackbar.setAnchorView(actions);
        return snackbar;
    }

    /** 내용 · 불러오는 중 · 오류 중 하나만 보인다 */
    private void showState(@NonNull View visible) {
        content.setVisibility(visible == content ? View.VISIBLE : View.INVISIBLE);
        progress.setVisibility(visible == progress ? View.VISIBLE : View.GONE);
        errorGroup.setVisibility(visible == errorGroup ? View.VISIBLE : View.GONE);
    }
}
