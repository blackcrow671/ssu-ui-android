package com.example.ssuui;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/*
 O1 '로그인 상태 유지' 체크박스

 Firebase 는 원래 로그인 상태를 계속 유지한다.
 그래서 체크를 '안 했을 때' 앱을 다시 켜면 로그아웃시키는 처리를 여기서 한다.
 (손님 익명 계정은 건드리지 않음)

 사용 방법
 1. 사장님 로그인 성공 시 (OwnerLoginActivity → signIn onSuccess)
    KeepLogin.set(this, keepCheckBox.isChecked());
    회원가입 직후에는 KeepLogin.set(this, true);

 2. 앱 시작 시 한 번 (MainActivity.onCreate 맨 앞, super.onCreate 바로 다음)
    KeepLogin.applyOnAppStart(this);
 */
public final class KeepLogin {

    private static final String PREFS = "keep_login";
    private static final String KEY_KEEP = "keep";

    // 앱 프로세스가 새로 시작됐을 때 한 번만 검사 (화면 회전 등으로 다시 불려도 무시)
    private static boolean appliedThisProcess = false;

    private KeepLogin() {}

    public static void set(@NonNull Context context, boolean keep){
        prefs(context).edit().putBoolean(KEY_KEEP, keep).apply();
    }

    public static boolean isKept(@NonNull Context context){
        return prefs(context).getBoolean(KEY_KEEP, true);
    }

    public static void applyOnAppStart(@NonNull Context context){
        if (appliedThisProcess) return;
        appliedThisProcess = true;

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null && !user.isAnonymous() && !isKept(context)) {
            FirebaseAuth.getInstance().signOut();
        }
    }

    private static SharedPreferences prefs(@NonNull Context context){
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
