package com.example.ssuui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import androidx.annotation.NonNull;

/**
 * 접근성 설정 (C6 접근성 · 알림 설정): 글자 크기 3단계와 고대비 모드. 로그인 없이 이 기기에만 저장한다.
 * MaeumActivity 가 화면을 만들 때 읽어서 적용한다 (글자 크기는 fontScale, 고대비는 ThemeOverlay.Maeum.HighContrast).
 */
public final class AccessibilitySettings {

    public static final int TEXT_NORMAL = 0;
    public static final int TEXT_LARGE = 1;
    public static final int TEXT_EXTRA_LARGE = 2;

    // 보통 / 크게 / 아주 크게. 기기 글자 크기 설정 위에 곱한다
    private static final float[] TEXT_SCALES = {1f, 1.15f, 1.3f};

    private static final String PREFS = "accessibility";
    private static final String KEY_TEXT_SIZE = "textSize";
    private static final String KEY_HIGH_CONTRAST = "highContrast";

    private AccessibilitySettings() {
    }

    public static int textSize(@NonNull Context context) {
        int size = prefs(context).getInt(KEY_TEXT_SIZE, TEXT_NORMAL);
        return size >= TEXT_NORMAL && size <= TEXT_EXTRA_LARGE ? size : TEXT_NORMAL;
    }

    public static void setTextSize(@NonNull Context context, int size) {
        prefs(context).edit().putInt(KEY_TEXT_SIZE, size).apply();
    }

    public static boolean highContrast(@NonNull Context context) {
        return prefs(context).getBoolean(KEY_HIGH_CONTRAST, false);
    }

    public static void setHighContrast(@NonNull Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_HIGH_CONTRAST, on).apply();
    }

    /** 고른 글자 크기를 적용한 context (보통이면 그대로) */
    @NonNull
    static Context withTextSize(@NonNull Context base, int size) {
        if (size == TEXT_NORMAL) return base;
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.fontScale *= TEXT_SCALES[size];
        return base.createConfigurationContext(config);
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
