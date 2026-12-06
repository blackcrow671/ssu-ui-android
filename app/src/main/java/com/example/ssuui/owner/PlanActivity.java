package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.ssuui.AdminQueueManager;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.firebase.firestore.ListenerRegistration;

/**
 * 요금제 (O5).
 * 매장의 현재 요금제(일반/Pro)를 실시간으로 받아 보여 주고, 마음대기 Pro 가격과 혜택을 안내한다.
 * 요금제를 바꾸는 서버 기능이 아직 없어 "Pro 시작하기" · "구독 관리" 버튼은 꺼 두고 준비 중 안내를 보인다.
 * 결제 정보가 없으므로 결제일은 보이지 않는다.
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
    private TextView adsText;
    private View startProButton;
    private View manageButton;

    @Nullable private ListenerRegistration storeReg;
    private boolean loaded;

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
        adsText = findViewById(R.id.plan_ads);
        startProButton = findViewById(R.id.plan_start_pro);
        manageButton = findViewById(R.id.plan_manage);
    }

    @Override
    protected void onStart() {
        super.onStart();
        storeReg = AdminQueueManager.getInstance().listenStore(storeId, new AdminQueueManager.StoreListener() {
            @Override
            public void onUpdate(StoreInfo store) {
                if (Screens.isGone(PlanActivity.this)) return;
                loaded = true;
                render(store.isPro());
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
                if (!loaded) Screens.showError(errorText, message);
            }
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (storeReg != null) storeReg.remove();
        storeReg = null;
    }

    /** 현재 요금제 카드와 아래 버튼 (버튼은 결제 기능이 생기기 전까지 꺼진 채로 둠) */
    private void render(boolean pro) {
        currentText.setText(pro ? R.string.plan_pro_current : R.string.plan_free_current);
        featuresText.setVisibility(pro ? View.GONE : View.VISIBLE);
        adsText.setText(pro ? R.string.plan_pro_ads : R.string.plan_free_ads);
        startProButton.setVisibility(pro ? View.GONE : View.VISIBLE);
        manageButton.setVisibility(pro ? View.VISIBLE : View.GONE);
    }
}
