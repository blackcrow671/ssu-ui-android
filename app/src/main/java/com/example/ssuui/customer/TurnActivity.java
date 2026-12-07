package com.example.ssuui.customer;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.ssuui.MaeumActivity;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.example.ssuui.Ticket;
import com.example.ssuui.WaitingNotifier;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.Locale;
import java.util.Set;

/**
 * 순서 도달 (손님, Figma C6). 사장님이 호출하면 대기 현황 화면에서 넘어온다.
 * 대기 번호와 입장 제한시간 카운트다운 링을 크게 보여 주고, 대기 등록 때 고른 방법(진동 · 화면 빛 · 음성 안내)으로 알린다.
 * 사장님이 다시 호출하면(재호출) 다시 알리고, 입장 · 불참 · 취소로 대기가 끝나면 대기 현황 화면이 결과를 보여 준다.
 */
public class TurnActivity extends MaeumActivity implements TextToSpeech.OnInitListener {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.customer.extra.STORE_ID";
    private static final String EXTRA_TICKET_ID = "com.example.ssuui.customer.extra.TICKET_ID";
    private static final String STATE_ALERTED_AT = "alertedAt";

    private static final long[] VIBRATION_PATTERN = {0, 700, 500}; // 0.7초 울리고 0.5초 쉬기를 반복
    private static final long GLOW_BLINK_MILLIS = 800;              // 화면 발광 깜빡임 간격 (Figma C6)
    private static final long ALERT_DURATION_MILLIS = 60_000;       // 확인을 누르지 않아도 1분 뒤에는 멈춤
    private static final String SPEECH_ID = "turn";

    private String storeId;
    private String ticketId;
    @Nullable private ListenerRegistration waitReg;
    @Nullable private Ticket ticket;
    @Nullable private StoreInfo store;
    private Set<String> modes;
    private long alertedAt = -1;   // 마지막으로 알린 호출 시각. 재호출로 바뀌면 다시 알림
    private boolean alerting;
    private boolean leaving;

    @Nullable private Vibrator vibrator;
    @Nullable private TextToSpeech tts;
    private boolean ttsReady;
    @Nullable private String pendingSpeech;
    @Nullable private ObjectAnimator glowAnimator;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            renderCountdown();
            handler.postDelayed(this, 1000);
        }
    };
    private final Runnable stopAlertsLater = this::stopAlerts;

    private View root;
    private View content;
    private View progress;
    private View glow;
    private TextView storeView;
    private TextView numberView;
    private TextView remainingView;
    private TextView remainingLabel;
    private TextView messageView;
    private CircularProgressIndicator ring;
    private View alarms;
    private View alarmVibrate;
    private View alarmLight;
    private View alarmVoice;
    private Button stopButton;
    private Button cancelButton;
    private View volumeHint;
    private View alertsOff;
    private Button restartButton;

    /** 대기 현황 화면에서 호출을 받았을 때, 또는 메인의 「대기 중인 매장」에서 열 때 */
    @NonNull
    public static Intent newIntent(@NonNull Context context, @NonNull String storeId, @NonNull String ticketId) {
        return new Intent(context, TurnActivity.class)
                .putExtra(EXTRA_STORE_ID, storeId)
                .putExtra(EXTRA_TICKET_ID, ticketId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storeId = getIntent().getStringExtra(EXTRA_STORE_ID);
        ticketId = getIntent().getStringExtra(EXTRA_TICKET_ID);
        if (storeId == null || ticketId == null) {
            finish();
            return;
        }
        // 발광이 시스템 바 뒤까지 덮도록 여백은 내용(turn_body)에만 준다
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_turn);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.turn_body), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        // 카운트다운을 보는 동안 화면이 꺼지지 않게
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setTitle(R.string.turn_badge);

        root = findViewById(R.id.turn_root);
        content = findViewById(R.id.turn_content);
        progress = findViewById(R.id.turn_progress);
        glow = findViewById(R.id.turn_glow);
        storeView = findViewById(R.id.turn_store);
        numberView = findViewById(R.id.turn_number);
        remainingView = findViewById(R.id.turn_remaining);
        remainingLabel = findViewById(R.id.turn_remaining_label);
        messageView = findViewById(R.id.turn_message);
        ring = findViewById(R.id.turn_ring);
        alarms = findViewById(R.id.turn_alarms);
        alarmVibrate = findViewById(R.id.turn_alarm_vibrate);
        alarmLight = findViewById(R.id.turn_alarm_light);
        alarmVoice = findViewById(R.id.turn_alarm_voice);
        stopButton = findViewById(R.id.turn_stop_alerts);
        restartButton = findViewById(R.id.turn_restart_alerts);
        volumeHint = findViewById(R.id.turn_volume_hint);
        alertsOff = findViewById(R.id.turn_alerts_off);
        cancelButton = findViewById(R.id.turn_cancel);

        stopButton.setOnClickListener(v -> stopAlerts());
        restartButton.setOnClickListener(v -> startAlerts()); // 실수로 끈 알림을 바로 다시 켬
        cancelButton.setOnClickListener(v -> WaitingActivity.confirmCancel(this, this::cancel));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                WaitingActivity.openMain(TurnActivity.this);
            }
        });

        modes = AlertModes.load(this);
        findViewById(R.id.turn_easy).setVisibility(AlertModes.easyGuide(this) ? View.VISIBLE : View.GONE);
        vibrator = ContextCompat.getSystemService(this, Vibrator.class);
        if (modes.contains(AlertModes.VOICE)) tts = new TextToSpeech(this, this);
        if (savedInstanceState != null) alertedAt = savedInstanceState.getLong(STATE_ALERTED_AT, -1);
        renderAlarms();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong(STATE_ALERTED_AT, alertedAt);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 이 화면이 직접 알리므로 알림창의 순서 도달 알림은 지움
        WaitingNotifier.dismissTurnAlert(this, ticketId);
        listen();
        handler.post(tick);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopListening();
        handler.removeCallbacks(tick);
        // 화면을 떠나면 진동 · 소리도 멈춘다 (다시 호출되면 돌아왔을 때 다시 알림)
        stopAlerts();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tts != null) tts.shutdown();
    }

    /** 울리는 동안에는 음량 버튼으로도 알림을 끈다 (화면을 보지 않고도 끌 수 있게) */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (alerting && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            stopAlerts();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ───────────────────────────── 실시간 대기 정보 ─────────────────────────────

    private void listen() {
        stopListening();
        waitReg = QueueManager.getInstance().listenMyWaiting(storeId, ticketId, new QueueManager.WaitListener() {
            @Override
            public void onUpdate(Ticket ticket, StoreInfo store, int teamsAhead, int estimatedMinutes) {
                if (Screens.isGone(TurnActivity.this)) return;
                render(ticket, store);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(TurnActivity.this)) return;
                stopListening();
                Snackbar.make(root, message, Snackbar.LENGTH_INDEFINITE)
                        .setAction(R.string.wait_retry, v -> listen())
                        .show();
            }
        });
    }

    private void stopListening() {
        if (waitReg != null) {
            waitReg.remove();
            waitReg = null;
        }
    }

    private void render(@NonNull Ticket ticket, @NonNull StoreInfo store) {
        if (leaving) return;
        if (!ticket.isCalled()) {
            // 대기가 끝났거나(입장 · 불참 · 취소) 호출 전이면 대기 현황 화면이 이어서 보여 준다
            openWaiting();
            return;
        }
        this.ticket = ticket;
        this.store = store;
        storeView.setText(store.name);
        numberView.setText(String.valueOf(ticket.number));
        ring.setMax(Math.max(1, store.entryLimitMinutes * 60));
        renderCountdown();
        content.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);

        // 처음 호출됐을 때와 재호출될 때마다 알린다
        long calledAt = Math.max(ticket.calledAtMillis, ticket.recalledAtMillis);
        if (calledAt != alertedAt) {
            alertedAt = calledAt;
            startAlerts();
        } else {
            renderAlarms(); // 화면을 다시 만든 뒤(회전 등)에도 알림 꺼짐 · 다시 켜기를 맞게 보여 줌
        }
    }

    /** 남은 입장 시간 (링 + m:ss). 제한시간이 지나면 지난 시간을 경고색으로 */
    private void renderCountdown() {
        Ticket t = ticket;
        StoreInfo s = store;
        if (t == null || s == null) return;
        if (s.entryLimitMinutes <= 0 || t.calledAtMillis == 0) {
            ring.setProgressCompat(ring.getMax(), false);
            remainingView.setVisibility(View.GONE);
            remainingLabel.setVisibility(View.GONE);
            messageView.setText(R.string.turn_message_no_limit);
            return;
        }
        remainingView.setVisibility(View.VISIBLE);
        remainingLabel.setVisibility(View.VISIBLE);
        long remaining = t.remainingEntryMillis(s.entryLimitMinutes);
        if (remaining >= 0) {
            long seconds = (remaining + 999) / 1000; // 올림 (0.5초 남았으면 0:01)
            ring.setProgressCompat((int) seconds, false);
            remainingView.setText(getString(R.string.turn_remaining_value, seconds / 60, seconds % 60));
            remainingView.setTextColor(ContextCompat.getColor(this, R.color.glow));
            remainingLabel.setText(R.string.turn_remaining_label);
            messageView.setText(getString(R.string.turn_message, s.entryLimitMinutes));
        } else {
            long seconds = -remaining / 1000;
            ring.setProgressCompat(0, false);
            remainingView.setText(getString(R.string.turn_late_value, seconds / 60, seconds % 60));
            remainingView.setTextColor(ContextCompat.getColor(this, R.color.warning_on_dark));
            remainingLabel.setText(R.string.turn_late_label);
            messageView.setText(R.string.turn_message_late);
        }
    }

    // ───────────────────────────── 다감각 알림 ─────────────────────────────

    private void startAlerts() {
        stopAlerts();
        alerting = true;
        if (modes.contains(AlertModes.VIBRATE)) vibrate();
        if (modes.contains(AlertModes.LIGHT)) startGlow();
        if (modes.contains(AlertModes.VOICE)) speak();
        handler.postDelayed(stopAlertsLater, ALERT_DURATION_MILLIS);
        renderAlarms();
    }

    private void stopAlerts() {
        alerting = false;
        handler.removeCallbacks(stopAlertsLater);
        if (vibrator != null) vibrator.cancel();
        if (glowAnimator != null) {
            glowAnimator.cancel();
            glowAnimator = null;
        }
        glow.setAlpha(0f);
        pendingSpeech = null;
        if (tts != null) tts.stop();
        renderAlarms();
    }

    /** 울리는 동안: 알림 상태 pill · 음량 버튼 안내 · 「알림 끄기」. 호출된 뒤 알림이 멈췄으면: 알림 꺼짐 · 「알림 다시 켜기」 */
    private void renderAlarms() {
        boolean canVibrate = vibrator != null && vibrator.hasVibrator();
        alarmVibrate.setVisibility(alerting && canVibrate && modes.contains(AlertModes.VIBRATE) ? View.VISIBLE : View.GONE);
        alarmLight.setVisibility(alerting && modes.contains(AlertModes.LIGHT) ? View.VISIBLE : View.GONE);
        alarmVoice.setVisibility(alerting && modes.contains(AlertModes.VOICE) ? View.VISIBLE : View.GONE);
        alarms.setVisibility(alerting ? View.VISIBLE : View.GONE);
        volumeHint.setVisibility(alerting ? View.VISIBLE : View.GONE);
        stopButton.setVisibility(alerting ? View.VISIBLE : View.GONE);
        boolean stopped = !alerting && ticket != null;
        alertsOff.setVisibility(stopped ? View.VISIBLE : View.GONE);
        restartButton.setVisibility(stopped ? View.VISIBLE : View.GONE);
    }

    @SuppressWarnings("deprecation") // API 26 미만은 VibrationEffect 가 없어 예전 방식으로
    private void vibrate() {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, 0));
        } else {
            vibrator.vibrate(VIBRATION_PATTERN, 0);
        }
    }

    private void startGlow() {
        glowAnimator = ObjectAnimator.ofFloat(glow, View.ALPHA, 0f, 1f);
        glowAnimator.setDuration(GLOW_BLINK_MILLIS);
        glowAnimator.setRepeatMode(ValueAnimator.REVERSE);
        glowAnimator.setRepeatCount(ValueAnimator.INFINITE);
        glowAnimator.start();
    }

    private void speak() {
        Ticket t = ticket;
        StoreInfo s = store;
        if (t == null || s == null) return;
        String text = s.entryLimitMinutes > 0
                ? getString(R.string.turn_voice, t.number, s.entryLimitMinutes)
                : getString(R.string.turn_voice_no_limit, t.number);
        if (ttsReady && tts != null) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, SPEECH_ID);
        } else {
            pendingSpeech = text; // 음성 엔진이 준비되면 onInit 에서 읽는다
        }
    }

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS || tts == null) return;
        int result = tts.setLanguage(Locale.KOREAN);
        ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED;
        if (ttsReady && pendingSpeech != null) {
            tts.speak(pendingSpeech, TextToSpeech.QUEUE_FLUSH, null, SPEECH_ID);
            pendingSpeech = null;
        }
    }

    // ───────────────────────────── 대기 취소 ─────────────────────────────

    private void cancel() {
        cancelButton.setEnabled(false);
        QueueManager.getInstance().cancelMyTicket(storeId, ticketId, new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(TurnActivity.this)) return;
                openWaiting(); // 대기 현황 화면이 취소 완료를 보여 준다
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(TurnActivity.this)) return;
                cancelButton.setEnabled(true);
                Snackbar.make(root, message, Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void openWaiting() {
        if (leaving) return;
        leaving = true;
        startActivity(WaitingActivity.newIntent(this, storeId, ticketId));
        finish();
    }
}
