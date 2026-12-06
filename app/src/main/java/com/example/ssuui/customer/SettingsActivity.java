package com.example.ssuui.customer;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.ssuui.AccessibilitySettings;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 접근성 · 알림 설정 (손님, C6). 메인(C1)과 대기 현황(C4)의 톱니바퀴로 연다.
 * 글자 크기 3단계와 고대비 모드는 바꾸는 즉시 이 화면부터 다시 그리고, 돌아가면 이전 화면도 다시 그려진다 (MaeumActivity).
 * 순서 알림 방법은 대기 등록 때 고르는 값과 같은 설정이고, 쉬운 말 안내는 대기 현황 · 순서 도달 화면에 문구를 덧붙인다.
 * 모두 이 기기에만 저장한다.
 */
public class SettingsActivity extends MaeumActivity {

    /** 글자 크기 칩 (AccessibilitySettings.TEXT_NORMAL · TEXT_LARGE · TEXT_EXTRA_LARGE 순서) */
    private static final int[] TEXT_SIZE_CHIPS = {R.id.a11y_text_normal, R.id.a11y_text_large, R.id.a11y_text_extra_large};

    private MaterialSwitch vibrateSwitch;
    private MaterialSwitch lightSwitch;
    private MaterialSwitch voiceSwitch;
    private TextView alertError;

    @NonNull
    public static Intent newIntent(@NonNull Context context) {
        return new Intent(context, SettingsActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Screens.setContentView(this, R.layout.activity_settings);
        MaterialToolbar toolbar = findViewById(R.id.a11y_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        ChipGroup textSize = findViewById(R.id.a11y_text_size);
        textSize.check(TEXT_SIZE_CHIPS[AccessibilitySettings.textSize(this)]);
        textSize.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int size = textSizeOf(checkedIds.get(0));
            if (size == AccessibilitySettings.textSize(this)) return;
            AccessibilitySettings.setTextSize(this, size);
            recreate(); // 바꾼 글자 크기로 이 화면부터 다시 그림
        });

        MaterialSwitch highContrast = findViewById(R.id.a11y_high_contrast);
        highContrast.setChecked(AccessibilitySettings.highContrast(this));
        highContrast.setOnCheckedChangeListener((button, on) -> {
            if (on == AccessibilitySettings.highContrast(this)) return;
            AccessibilitySettings.setHighContrast(this, on);
            recreate();
        });

        Set<String> modes = AlertModes.load(this);
        vibrateSwitch = findViewById(R.id.a11y_alert_vibrate);
        lightSwitch = findViewById(R.id.a11y_alert_light);
        voiceSwitch = findViewById(R.id.a11y_alert_voice);
        alertError = findViewById(R.id.a11y_alert_error);
        vibrateSwitch.setChecked(modes.contains(AlertModes.VIBRATE));
        lightSwitch.setChecked(modes.contains(AlertModes.LIGHT));
        voiceSwitch.setChecked(modes.contains(AlertModes.VOICE));
        CompoundButton.OnCheckedChangeListener onAlertChanged = (button, on) -> saveAlertModes(button);
        vibrateSwitch.setOnCheckedChangeListener(onAlertChanged);
        lightSwitch.setOnCheckedChangeListener(onAlertChanged);
        voiceSwitch.setOnCheckedChangeListener(onAlertChanged);

        MaterialSwitch easyGuide = findViewById(R.id.a11y_easy_guide);
        easyGuide.setChecked(AlertModes.easyGuide(this));
        easyGuide.setOnCheckedChangeListener((button, on) -> AlertModes.setEasyGuide(this, on));
    }

    private static int textSizeOf(int chipId) {
        for (int size = 0; size < TEXT_SIZE_CHIPS.length; size++) {
            if (TEXT_SIZE_CHIPS[size] == chipId) return size;
        }
        return AccessibilitySettings.TEXT_NORMAL;
    }

    /** 진동 · 화면 빛 · 음성 안내 중 하나는 켜져 있어야 순서가 왔을 때 알 수 있으므로 마지막 하나는 끄지 못하게 한다 */
    private void saveAlertModes(@NonNull CompoundButton changed) {
        List<String> modes = new ArrayList<>();
        if (vibrateSwitch.isChecked()) modes.add(AlertModes.VIBRATE);
        if (lightSwitch.isChecked()) modes.add(AlertModes.LIGHT);
        if (voiceSwitch.isChecked()) modes.add(AlertModes.VOICE);
        if (modes.isEmpty()) {
            changed.setChecked(true); // 다시 켜면서 이 메서드가 한 번 더 불려 그대로 저장된다
            Screens.showError(alertError, getString(R.string.a11y_alert_needed));
            // 글자가 크면 오류 문구가 화면 밖에 있을 수 있어 보이게 스크롤
            alertError.post(() -> alertError.requestRectangleOnScreen(
                    new Rect(0, 0, alertError.getWidth(), alertError.getHeight())));
            return;
        }
        Screens.showError(alertError, null);
        AlertModes.save(this, modes);
    }
}
