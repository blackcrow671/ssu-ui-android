package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.example.ssuui.AdminQueueManager;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.ProManager;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.ListenerRegistration;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 요금제 (O5).
 * 매장의 현재 요금제(일반/Pro)와 Pro 다음 결제일을 실시간으로 보여 주고, 마음대기 Pro 가격과 혜택을 안내한다.
 * 「Pro 시작하기」와 「구독 관리」의 구독 해지는 ProManager.setPlan 으로 요금제를 바꾼다 (매장 소유자만, 실제 결제는 없음).
 * 바뀐 요금제는 매장 실시간 갱신으로 이 화면 · 대시보드 운영 통계 · 손님 화면 광고에 바로 반영된다.
 */
public class PlanActivity extends MaeumActivity {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.owner.extra.STORE_ID";

    private String storeId;

    private View content;
    private View progress;
    private TextView errorText;
    private View actions;
    private TextView currentText;
    private View featuresText;
    private TextView renewText;
    private TextView adsText;
    private Button startProButton;
    private Button manageButton;

    @Nullable private ListenerRegistration storeReg;
    @Nullable private StoreInfo store;
    private boolean changing;

    @NonNull
    static Intent newIntent(@NonNull Context context, @NonNull String storeId) {
        return new Intent(context, PlanActivity.class).putExtra(EXTRA_STORE_ID, storeId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storeId = getIntent().getStringExtra(EXTRA_STORE_ID);
        if (storeId == null) {
            finish();
            return;
        }
        Screens.setContentView(this, R.layout.activity_plan);

        MaterialToolbar toolbar = findViewById(R.id.plan_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        content = findViewById(R.id.plan_content);
        progress = findViewById(R.id.plan_progress);
        errorText = findViewById(R.id.plan_error);
        actions = findViewById(R.id.plan_actions);
        currentText = findViewById(R.id.plan_current);
        featuresText = findViewById(R.id.plan_features);
        renewText = findViewById(R.id.plan_renew);
        adsText = findViewById(R.id.plan_ads);
        startProButton = findViewById(R.id.plan_start_pro);
        manageButton = findViewById(R.id.plan_manage);

        startProButton.setOnClickListener(v -> confirmStart());
        manageButton.setOnClickListener(v -> showSubscription());
    }

    @Override
    protected void onStart() {
        super.onStart();
        storeReg = AdminQueueManager.getInstance().listenStore(storeId, new AdminQueueManager.StoreListener() {
            @Override
            public void onUpdate(StoreInfo info) {
                if (Screens.isGone(PlanActivity.this)) return;
                store = info;
                render();
                Screens.showError(errorText, null);
                progress.setVisibility(View.GONE);
                content.setVisibility(View.VISIBLE);
                actions.setVisibility(View.VISIBLE);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(PlanActivity.this)) return;
                progress.setVisibility(View.GONE);
                // 이미 보여 준 내용은 두고 오류만 알린다
                if (store == null) Screens.showError(errorText, message);
            }
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (storeReg != null) storeReg.remove();
        storeReg = null;
    }

    /** 현재 요금제 카드와 아래 버튼 (일반: Pro 시작하기 / Pro: 구독 관리). 바꾸는 동안에는 버튼을 막는다 */
    private void render() {
        StoreInfo info = store;
        if (info == null) return;
        boolean pro = info.isPro();
        currentText.setText(pro ? R.string.plan_pro_current : R.string.plan_free_current);
        featuresText.setVisibility(pro ? View.GONE : View.VISIBLE);
        String renew = pro ? renewDate(info) : null;
        renewText.setText(renew == null ? null : getString(R.string.plan_renew, renew));
        renewText.setVisibility(renew == null ? View.GONE : View.VISIBLE);
        adsText.setText(pro ? R.string.plan_pro_ads : R.string.plan_free_ads);

        startProButton.setVisibility(pro ? View.GONE : View.VISIBLE);
        manageButton.setVisibility(pro ? View.VISIBLE : View.GONE);
        startProButton.setEnabled(!changing);
        manageButton.setEnabled(!changing);
        startProButton.setText(changing ? R.string.plan_changing : R.string.plan_start_pro);
        manageButton.setText(changing ? R.string.plan_changing : R.string.plan_manage);
    }

    /** Pro 다음 결제일 (예: 2027년 1월 6일), 모르면 null */
    @Nullable
    private static String renewDate(@NonNull StoreInfo info) {
        if (info.proRenewAtMillis <= 0) return null;
        return DateFormat.getDateInstance(DateFormat.LONG, Locale.KOREA).format(new Date(info.proRenewAtMillis));
    }

    private void confirmStart() {
        if (changing) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.plan_start_title)
                .setMessage(R.string.plan_start_message)
                .setPositiveButton(R.string.plan_start_confirm, (dialog, which) -> changePlan(true))
                .setNegativeButton(R.string.owner_cancel, null)
                .show();
    }

    /** 구독 관리: 요금제 · 다음 결제일을 보여 주고, 여기서 해지할 수 있다 */
    private void showSubscription() {
        StoreInfo info = store;
        if (changing || info == null) return;
        String renew = renewDate(info);
        String message = getString(R.string.plan_manage_summary)
                + (renew == null ? "" : "\n" + getString(R.string.plan_renew, renew));
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.plan_manage)
                .setMessage(message)
                .setPositiveButton(R.string.owner_close, null)
                .setNeutralButton(R.string.plan_cancel, (d, which) -> confirmCancel())
                .show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(ContextCompat.getColor(this, R.color.error));
    }

    /** 해지하면 바로 일반 요금제가 되므로 한 번 더 묻는다 */
    private void confirmCancel() {
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.plan_cancel_title)
                .setMessage(R.string.plan_cancel_message)
                .setPositiveButton(R.string.plan_cancel_confirm, (d, which) -> changePlan(false))
                .setNegativeButton(R.string.plan_cancel_keep, null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ContextCompat.getColor(this, R.color.error));
    }

    /** 요금제 바꾸기. 화면은 매장 실시간 갱신으로 바뀌고, 결과는 아래 버튼 위에 알린다 */
    private void changePlan(boolean pro) {
        if (changing) return;
        changing = true;
        render();
        ProManager.getInstance().setPlan(storeId, pro, new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(PlanActivity.this)) return;
                changing = false;
                render();
                snack(getString(pro ? R.string.plan_started : R.string.plan_cancelled));
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(PlanActivity.this)) return;
                changing = false;
                render();
                snack(message);
            }
        });
    }

    private void snack(@NonNull String message) {
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG)
                .setAnchorView(actions)
                .show();
    }
}
