package com.example.ssuui.owner;

import android.app.Activity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.example.ssuui.AuthManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * 휴대전화 번호 + 문자 인증번호 입력 (view_phone_code.xml). 회원가입 · 아이디 찾기 · 비밀번호 재설정 화면이 같이 쓴다.
 * 「인증번호 받기」를 누르면 AuthManager 로 문자를 보내고 인증번호 칸을 보여 준다. 한 번 보낸 뒤에는 「다시 받기」.
 * 기기가 문자를 바로 읽으면 자동으로 인증된다. 입력한 인증번호는 각 화면이 AuthManager 의 가입·찾기 함수에 넘긴다.
 */
final class PhoneCodeForm {

    private final Activity activity;
    private final TextView errorView;
    private final TextInputEditText phoneInput;
    private final Button sendButton;
    private final View codeGroup;
    private final TextInputLayout codeLayout;
    private final TextInputEditText codeInput;
    private boolean enabled = true;
    private boolean sending;
    private boolean requested;

    /** onCodeDone: 인증번호 칸에서 키보드의 완료를 눌렀을 때 (다음 칸으로 가거나 제출) */
    PhoneCodeForm(@NonNull Activity activity, @NonNull TextView errorView, @NonNull Runnable onCodeDone) {
        this.activity = activity;
        this.errorView = errorView;
        phoneInput = activity.findViewById(R.id.phone_input);
        sendButton = activity.findViewById(R.id.phone_send_code);
        codeGroup = activity.findViewById(R.id.phone_code_group);
        codeLayout = activity.findViewById(R.id.phone_code_layout);
        codeInput = activity.findViewById(R.id.phone_code);

        // 번호를 다 쓰면 인증번호 받기
        phoneInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            sendCode();
            return true;
        });
        codeInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            onCodeDone.run();
            return true;
        });
        sendButton.setOnClickListener(v -> sendCode());
    }

    @NonNull
    String phone() {
        return Screens.text(phoneInput);
    }

    @NonNull
    String code() {
        return Screens.text(codeInput);
    }

    /** 제출하는 동안 입력과 버튼을 잠근다 */
    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        phoneInput.setEnabled(enabled);
        codeInput.setEnabled(enabled);
        renderSendButton();
    }

    private void sendCode() {
        if (sending || !enabled) return;
        Screens.showError(errorView, null);
        sending = true;
        renderSendButton();
        AuthManager.CodeCallback callback = new AuthManager.CodeCallback() {
            @Override
            public void onCodeSent() {
                if (Screens.isGone(activity)) return;
                showCodeInput(R.string.phone_code_helper);
                codeInput.requestFocus();
            }

            @Override
            public void onAutoVerified(@Nullable String smsCode) {
                if (Screens.isGone(activity)) return;
                if (smsCode != null) codeInput.setText(smsCode);
                showCodeInput(R.string.phone_code_auto);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(activity)) return;
                sending = false;
                renderSendButton();
                Screens.showError(errorView, message);
            }
        };
        if (requested) AuthManager.getInstance().resendCode(activity, phone(), callback);
        else AuthManager.getInstance().sendCode(activity, phone(), callback);
    }

    private void showCodeInput(@StringRes int helper) {
        requested = true;
        sending = false;
        renderSendButton();
        codeLayout.setHelperText(activity.getString(helper));
        codeGroup.setVisibility(View.VISIBLE);
    }

    private void renderSendButton() {
        sendButton.setEnabled(enabled && !sending);
        sendButton.setText(sending ? R.string.phone_code_sending
                : requested ? R.string.phone_code_resend : R.string.phone_code_send);
    }
}
