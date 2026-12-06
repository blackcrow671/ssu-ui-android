package com.example.ssuui;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

/**
 * 손님 · 사장님 화면의 공통 부모. 접근성 설정(C6)의 글자 크기와 고대비 모드를 화면에 적용한다.
 * 글자 크기는 화면을 만들 때 fontScale 로, 고대비는 테마 위에 ThemeOverlay.Maeum.HighContrast 를 덧씌워 바꾼다.
 * 설정 화면에서 바꾸고 돌아오면(onRestart) 다시 만들어 새 설정을 반영한다.
 */
public abstract class MaeumActivity extends AppCompatActivity {

    private int appliedTextSize;
    private boolean appliedHighContrast;

    @Override
    protected void attachBaseContext(Context newBase) {
        appliedTextSize = AccessibilitySettings.textSize(newBase);
        super.attachBaseContext(AccessibilitySettings.withTextSize(newBase, appliedTextSize));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        // 화면을 그리기(setContentView) 전에 테마를 바꿔야 고대비 색이 들어감
        appliedHighContrast = AccessibilitySettings.highContrast(this);
        if (appliedHighContrast) getTheme().applyStyle(R.style.ThemeOverlay_Maeum_HighContrast, true);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (appliedTextSize != AccessibilitySettings.textSize(this)
                || appliedHighContrast != AccessibilitySettings.highContrast(this)) {
            recreate();
        }
    }
}
