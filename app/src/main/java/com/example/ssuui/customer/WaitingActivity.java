package com.example.ssuui.customer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;

import com.example.ssuui.AdStrip;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.MainActivity;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.RecommendManager;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.example.ssuui.Ticket;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 대기 현황 (손님). 대기 번호, 내 앞 대기 팀, 예상 대기 시간을 실시간으로 보여 주고 대기를 취소할 수 있다.
 * 대기 등록이 끝나면 열리고, 닫아도 메인의 「대기 중인 매장」에서 다시 열 수 있다.
 * 사장님이 호출하면 순서 도달 화면(TurnActivity)으로 넘어가고, 대기가 끝나면(취소 · 불참 · 입장) 결과를 보여 준다.
 * 앱을 닫아도 WaitingNotifier 가 알림으로 순서를 알리고, 이 화면이 보이면 고른 방법(진동 · 화면 빛 · 음성)으로도 알린다.
 * 대기를 취소하면 근처에서 지금 바로 갈 수 있는 Pro 매장을 추천한다 (C4-1).
 */
public class WaitingActivity extends MaeumActivity {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.customer.extra.STORE_ID";
    private static final String EXTRA_TICKET_ID = "com.example.ssuui.customer.extra.TICKET_ID";

    private String storeId;
    private String ticketId;
    @Nullable private ListenerRegistration waitReg;
    private boolean cancelling;
    private boolean leaving;

    private View root;
    private View content;
    private View progress;
    private View ended;
    private View errorGroup;
    private TextView errorText;
    private TextView statusTag;
    private TextView storeView;
    private TextView numberView;
    private TextView aheadView;
    private TextView timeView;
    private TextView partyView;
    private View entryCard;
    private TextView entryNotice;
    private View noticeCard;
    private TextView noticeText;
    private ImageView endedIcon;
    private TextView endedTitle;
    private TextView endedBody;
    private TextView endedTicket;
    private Button cancelButton;
    private Button homeButton;
    private TextView alertNotice;
    private View easyCard;
    private TextView easyText;
    private ImageButton adStrip;
    private Button alertEnableButton;
    private View recommendSection;
    private LinearLayout recommendList;
    private boolean recommendRequested;
    // 마지막으로 받은 매장 이름 · 대기 번호 (대기가 끝난 화면에 보여 줌)
    @Nullable private String lastStoreName;
    private int lastNumber;

    /** 대기 등록 직후, 또는 메인의 「대기 중인 매장」에서 열 때 */
    @NonNull
    public static Intent newIntent(@NonNull Context context, @NonNull String storeId, @NonNull String ticketId) {
        return new Intent(context, WaitingActivity.class)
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
        Screens.setContentView(this, R.layout.activity_waiting);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        MaterialToolbar toolbar = findViewById(R.id.wait_toolbar);
        toolbar.setNavigationOnClickListener(v -> openMain(this));
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_wait_scan) {
                // 다른 매장 줄서기. 이 대기는 그대로 두고, 메인의 「대기 중인 매장」에서 다시 열 수 있다
                startActivity(new Intent(this, QrScanActivity.class));
                return true;
            }
            if (item.getItemId() == R.id.action_wait_settings) {
                startActivity(SettingsActivity.newIntent(this));
                return true;
            }
            return false;
        });
        // 뒤로 가기도 메인으로 (대기 등록 · QR 스캔 화면으로 돌아가지 않게)
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                openMain(WaitingActivity.this);
            }
        });

        root = findViewById(R.id.wait_root);
        content = findViewById(R.id.wait_content);
        progress = findViewById(R.id.wait_progress);
        ended = findViewById(R.id.wait_ended);
        errorGroup = findViewById(R.id.wait_error);
        errorText = findViewById(R.id.wait_error_text);
        statusTag = findViewById(R.id.wait_status);
        storeView = findViewById(R.id.wait_store);
        numberView = findViewById(R.id.wait_number);
        aheadView = findViewById(R.id.wait_ahead);
        timeView = findViewById(R.id.wait_time);
        partyView = findViewById(R.id.wait_party);
        entryCard = findViewById(R.id.wait_entry_card);
        entryNotice = findViewById(R.id.wait_entry_notice);
        noticeCard = findViewById(R.id.wait_notice_card);
        noticeText = findViewById(R.id.wait_notice_text);
        endedIcon = findViewById(R.id.wait_ended_icon);
        endedTitle = findViewById(R.id.wait_ended_title);
        endedBody = findViewById(R.id.wait_ended_body);
        endedTicket = findViewById(R.id.wait_ended_ticket);
        cancelButton = findViewById(R.id.wait_cancel);
        homeButton = findViewById(R.id.wait_home);
        alertNotice = findViewById(R.id.wait_alert_notice);
        easyCard = findViewById(R.id.wait_easy_card);
        easyText = findViewById(R.id.wait_easy_text);
        adStrip = findViewById(R.id.ad_strip);
        alertEnableButton = findViewById(R.id.wait_alert_enable);
        recommendSection = findViewById(R.id.wait_recommend);
        recommendList = findViewById(R.id.wait_recommend_list);
        alertEnableButton.setOnClickListener(v -> openNotificationSettings());

        cancelButton.setOnClickListener(v -> {
            if (!cancelling) confirmCancel(this, this::cancel);
        });
        homeButton.setOnClickListener(v -> openMain(this));
        findViewById(R.id.wait_retry).setOnClickListener(v -> listen());

        showState(progress);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 접근성 · 알림 설정이나 휴대폰 알림 설정을 바꾸고 돌아올 수 있으므로 보일 때마다 다시 그린다
        renderAlertNotice();
        if (ended.getVisibility() != View.VISIBLE) listen();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopListening();
    }

    // ───────────────────────────── 실시간 대기 정보 ─────────────────────────────

    private void listen() {
        stopListening();
        if (content.getVisibility() != View.VISIBLE) showState(progress);
        waitReg = QueueManager.getInstance().listenMyWaiting(storeId, ticketId, new QueueManager.WaitListener() {
            @Override
            public void onUpdate(Ticket ticket, StoreInfo store, int teamsAhead, int estimatedMinutes) {
                if (Screens.isGone(WaitingActivity.this)) return;
                render(ticket, store, teamsAhead, estimatedMinutes);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(WaitingActivity.this)) return;
                // 실패한 Listener 는 다시 붙여야 함. 보던 대기표가 있으면 그대로 두고 다시 시도만 묻는다
                stopListening();
                if (content.getVisibility() == View.VISIBLE) {
                    Snackbar.make(root, message, Snackbar.LENGTH_INDEFINITE)
                            .setAction(R.string.wait_retry, v -> listen())
                            .show();
                } else {
                    errorText.setText(message);
                    showState(errorGroup);
                }
            }
        });
    }

    private void stopListening() {
        if (waitReg != null) {
            waitReg.remove();
            waitReg = null;
        }
    }

    private void render(@NonNull Ticket ticket, @NonNull StoreInfo store, int teamsAhead, int estimatedMinutes) {
        if (leaving) return;
        lastStoreName = store.name;
        lastNumber = ticket.number;
        if (ticket.isCalled()) {
            // 사장님이 호출함 → 순서 도달 화면
            leaving = true;
            startActivity(TurnActivity.newIntent(this, storeId, ticketId));
            finish();
            return;
        }
        if (!ticket.isActive()) {
            showEnded(ticket.status);
            return;
        }

        storeView.setText(store.name);
        numberView.setText(String.valueOf(ticket.number));
        aheadView.setText(getString(R.string.wait_ahead_value, teamsAhead));
        timeView.setText(teamsAhead == 0
                ? getString(R.string.wait_time_now)
                : getString(R.string.wait_time_value, estimatedMinutes));
        partyView.setText(getString(R.string.join_party_value, ticket.partySize));
        if (teamsAhead == 0) {
            paintStatus(R.string.wait_status_next, R.color.success_container, R.color.success, R.color.on_success_container);
        } else {
            paintStatus(R.string.wait_status_waiting, R.color.primary_container, R.color.primary, R.color.on_primary_container);
        }

        if (store.entryLimitMinutes > 0) {
            entryNotice.setText(getString(R.string.wait_entry_notice, store.entryLimitMinutes));
            entryCard.setVisibility(View.VISIBLE);
        } else {
            entryCard.setVisibility(View.GONE);
        }
        if (AlertModes.easyGuide(this)) {
            easyText.setText(store.entryLimitMinutes > 0
                    ? getString(R.string.wait_easy_guide, store.entryLimitMinutes)
                    : getString(R.string.wait_easy_guide_no_limit));
            easyCard.setVisibility(View.VISIBLE);
        } else {
            easyCard.setVisibility(View.GONE);
        }
        noticeText.setText(store.notice);
        noticeCard.setVisibility(store.notice == null ? View.GONE : View.VISIBLE);
        AdStrip.show(adStrip, storeId, store.isPro());
        showState(content);
    }

    /** 상태 태그 (StatusTag.Info / Success 와 같은 색 짝) */
    private void paintStatus(@StringRes int text, @ColorRes int background, @ColorRes int dot, @ColorRes int textColor) {
        statusTag.setText(text);
        paintTag(statusTag, background, dot, textColor);
    }

    /** 태그 색 짝 (배경 · 점 · 글자)을 코드에서 다시 칠함 */
    private void paintTag(@NonNull TextView tag, @ColorRes int background, @ColorRes int dot, @ColorRes int textColor) {
        tag.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, background)));
        TextViewCompat.setCompoundDrawableTintList(tag, ColorStateList.valueOf(ContextCompat.getColor(this, dot)));
        tag.setTextColor(ContextCompat.getColor(this, textColor));
    }

    /** 고른 알림 방법 이름 (예: "진동 · 화면 빛") */
    @NonNull
    private String alertModeNames() {
        Set<String> modes = AlertModes.load(this);
        List<String> names = new ArrayList<>();
        if (modes.contains(AlertModes.VIBRATE)) names.add(getString(R.string.join_alert_vibrate));
        if (modes.contains(AlertModes.LIGHT)) names.add(getString(R.string.join_alert_light));
        if (modes.contains(AlertModes.VOICE)) names.add(getString(R.string.join_alert_voice));
        return TextUtils.join(getString(R.string.wait_alert_separator), names);
    }

    /** 알림이 켜져 있으면 앱을 닫아도 알림으로 알린다고, 꺼져 있으면 이 화면을 켜 둬야 한다고 안내하고 「알림 켜기」 */
    private void renderAlertNotice() {
        boolean notificationsOn = NotificationManagerCompat.from(this).areNotificationsEnabled();
        alertNotice.setText(getString(notificationsOn ? R.string.wait_alert_notice_background : R.string.wait_alert_notice,
                alertModeNames()));
        alertEnableButton.setVisibility(notificationsOn ? View.GONE : View.VISIBLE);
    }

    /** 이 앱의 알림 설정 화면 (돌아오면 onStart 에서 안내를 다시 그림) */
    private void openNotificationSettings() {
        Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null));
        startActivity(intent);
    }

    // ───────────────────────────── 대기 끝 (취소 · 불참 · 입장) ─────────────────────────────

    private void cancel() {
        setCancelling(true);
        QueueManager.getInstance().cancelMyTicket(storeId, ticketId, new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(WaitingActivity.this)) return;
                setCancelling(false);
                showEnded("cancelled");
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(WaitingActivity.this)) return;
                setCancelling(false);
                Snackbar.make(root, message, Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void setCancelling(boolean cancelling) {
        this.cancelling = cancelling;
        cancelButton.setEnabled(!cancelling);
        cancelButton.setText(cancelling ? R.string.wait_cancelling : R.string.wait_cancel);
    }

    /** 내가 취소함 / 사장님이 불참 처리함 / 입장 처리됨. 더 받을 소식이 없으므로 Listener 와 화면 켜 두기를 끈다 */
    private void showEnded(@Nullable String status) {
        stopListening();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if ("entered".equals(status)) {
            setEnded(R.drawable.ic_check_circle, R.color.success, R.string.wait_entered_title, R.string.wait_entered_body);
        } else if ("noshow".equals(status)) {
            setEnded(R.drawable.ic_event_busy, R.color.error, R.string.wait_noshow_title, R.string.wait_noshow_body);
        } else {
            setEnded(R.drawable.ic_close, R.color.on_surface_variant, R.string.wait_cancelled_title, R.string.wait_cancelled_body);
            loadRecommendations();
        }
        if (lastStoreName != null) {
            endedTicket.setText(getString(R.string.wait_ended_ticket, lastStoreName, lastNumber));
            endedTicket.setVisibility(View.VISIBLE);
        }
        showState(ended);
    }

    private void setEnded(@DrawableRes int icon, @ColorRes int tint, @StringRes int title, @StringRes int body) {
        endedIcon.setImageResource(icon);
        endedIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, tint)));
        endedTitle.setText(title);
        endedBody.setText(body);
    }

    // ───────────────────────────── 취소 후 근처 가게 추천 (C4-1) ─────────────────────────────

    /** 근처에서 지금 바로 갈 수 있는 Pro 매장 (대기 적은 순, 최대 3곳). 없거나 불러오지 못하면 영역을 숨긴 채로 둔다 */
    private void loadRecommendations() {
        if (recommendRequested) return;
        recommendRequested = true;
        RecommendManager.getInstance().findNearby(storeId, new RecommendManager.NearbyCallback() {
            @Override
            public void onSuccess(List<RecommendManager.NearbyStore> stores) {
                if (Screens.isGone(WaitingActivity.this)) return;
                recommendList.removeAllViews();
                for (RecommendManager.NearbyStore nearby : stores) {
                    recommendList.addView(createRecommendRow(nearby));
                }
                recommendSection.setVisibility(stores.isEmpty() ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(WaitingActivity.this)) return;
                recommendSection.setVisibility(View.GONE);
            }
        });
    }

    /** 추천 매장 한 곳: 이름 · 도보 거리 · 지금 대기 팀 · 「바로 줄서기」(그 매장 대기 등록 화면) */
    @NonNull
    private View createRecommendRow(@NonNull RecommendManager.NearbyStore nearby) {
        StoreInfo store = nearby.store;
        View row = getLayoutInflater().inflate(R.layout.item_recommend_store, recommendList, false);
        ((TextView) row.findViewById(R.id.recommend_name)).setText(store.name);

        String distance = nearby.distanceMeters >= 1000
                ? getString(R.string.wait_recommend_km, nearby.distanceMeters / 1000f)
                : getString(R.string.wait_recommend_m, nearby.distanceMeters);
        String meta = getString(R.string.wait_recommend_walk, nearby.walkMinutes, distance);
        if (store.booth) meta += getString(R.string.wait_alert_separator) + getString(R.string.wait_recommend_booth);
        ((TextView) row.findViewById(R.id.recommend_meta)).setText(meta);

        TextView waiting = row.findViewById(R.id.recommend_waiting);
        waiting.setText(getString(R.string.wait_recommend_waiting, store.waitingCount));
        if (store.waitingCount == 0) {
            paintTag(waiting, R.color.success_container, R.color.success, R.color.on_success_container);
        }

        Button join = row.findViewById(R.id.recommend_join);
        join.setContentDescription(getString(R.string.wait_recommend_join_description, store.name));
        join.setOnClickListener(v -> startActivity(QueueJoinActivity.newIntent(this, store.storeId)));
        return row;
    }

    /** 불러오는 중 / 대기표 / 대기 끝 / 오류 중 하나만. 대기 중에는 취소 버튼, 끝나면 메인으로 버튼 */
    private void showState(@NonNull View visible) {
        progress.setVisibility(visible == progress ? View.VISIBLE : View.GONE);
        errorGroup.setVisibility(visible == errorGroup ? View.VISIBLE : View.GONE);
        ended.setVisibility(visible == ended ? View.VISIBLE : View.GONE);
        content.setVisibility(visible == content ? View.VISIBLE : View.INVISIBLE);
        cancelButton.setVisibility(visible == content ? View.VISIBLE : View.GONE);
        homeButton.setVisibility(visible == ended ? View.VISIBLE : View.GONE);
    }

    // ───────────────────────────── 대기 현황 · 순서 도달 화면 공통 ─────────────────────────────

    /** 대기 취소는 되돌릴 수 없으므로 한 번 묻는다 */
    static void confirmCancel(@NonNull Activity activity, @NonNull Runnable onCancel) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.wait_cancel_title)
                .setMessage(R.string.wait_cancel_message)
                .setPositiveButton(R.string.wait_cancel_confirm, (dialog, which) -> onCancel.run())
                .setNegativeButton(R.string.wait_cancel_keep, null)
                .show();
    }

    /** 메인으로 (QR 링크로 바로 들어와 메인이 없던 경우에도 메인을 연다) */
    static void openMain(@NonNull Activity activity) {
        activity.startActivity(new Intent(activity, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        activity.finish();
    }
}
