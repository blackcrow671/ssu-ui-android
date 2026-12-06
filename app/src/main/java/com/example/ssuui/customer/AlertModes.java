package com.example.ssuui.customer;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * 순서 도달 알림 방법 (진동 · 화면 빛 · 음성 안내)과 쉬운 말 안내.
 * 대기 등록 때 고르거나 접근성 · 알림 설정에서 바꾼 값을 기기에 저장해 두고, 순서 도달 화면이 같은 값으로 알린다.
 * 알림 방법 값은 QueueManager.joinQueue 의 알림방법리스트와 같다 ("vibrate", "light", "voice").
 * 쉬운 말 안내는 화면 문구만 바꾸므로 서버에 보내지 않는다.
 */
final class AlertModes {

    static final String VIBRATE = "vibrate";
    static final String LIGHT = "light";
    static final String VOICE = "voice";

    private static final String PREFS = "customer_alert";
    private static final String KEY_MODES = "modes";
    private static final String KEY_EASY_GUIDE = "easyGuide";

    private AlertModes() {
    }

    /** 지난번에 고른 알림 방법. 처음이면 진동 + 화면 빛 */
    @NonNull
    static Set<String> load(@NonNull Context context) {
        Set<String> saved = prefs(context).getStringSet(KEY_MODES, null);
        return saved == null ? new HashSet<>(Arrays.asList(VIBRATE, LIGHT)) : new HashSet<>(saved);
    }

    static void save(@NonNull Context context, @NonNull Collection<String> modes) {
        prefs(context).edit().putStringSet(KEY_MODES, new HashSet<>(modes)).apply();
    }

    /** 쉬운 말 안내 (대기 현황 · 순서 도달 화면에 기다리는 방법을 쉬운 말로 덧붙임). 처음에는 켜 둠 */
    static boolean easyGuide(@NonNull Context context) {
        return prefs(context).getBoolean(KEY_EASY_GUIDE, true);
    }

    static void setEasyGuide(@NonNull Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_EASY_GUIDE, on).apply();
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
