package com.example.ssuui.customer;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * 순서 도달 알림 방법 (진동 · 화면 빛 · 음성 안내).
 * 대기 등록 때 고른 값을 기기에 저장해 두고, 순서 도달 화면이 같은 값으로 알린다.
 * 값은 QueueManager.joinQueue 의 알림방법리스트와 같다 ("vibrate", "light", "voice").
 */
final class AlertModes {

    static final String VIBRATE = "vibrate";
    static final String LIGHT = "light";
    static final String VOICE = "voice";

    private static final String PREFS = "customer_alert";
    private static final String KEY_MODES = "modes";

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

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
