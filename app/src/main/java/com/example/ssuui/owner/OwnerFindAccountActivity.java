package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.ssuui.AuthManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseUser;

/**
 * 사장님 아이디 찾기 · 비밀번호 재설정. 로그인 화면에서 연다.
 * 가입할 때 쓴 휴대전화 번호로 문자 인증을 한 뒤, 아이디 찾기는 찾은 아이디를 보여 주고
 * 비밀번호 재설정은 아이디가 그 번호의 계정과 맞으면 새 비밀번호로 바꾼다.
 * 끝나면 그 아이디를 결과로 돌려주고, 로그인 화면이 아이디 칸에 채운다. 판단과 오류 문구는 AuthManager 가 정한다.
 */
public class OwnerFindAccountActivity extends AppCompatActivity {

    static final String EXTRA_LOGIN_ID = "com.example.ssuui.owner.extra.LOGIN_ID";
    static final String EXTRA_PASSWORD_RESET = "com.example.ssuui.owner.extra.PASSWORD_RESET";
    private static final String EXTRA_RESET_MODE = "com.example.ssuui.owner.extra.RESET_MODE";
    private static final String STATE_FOUND_ID = "foundId";

    private boolean resetMode;
    @Nullable private String foundId;

    private View form;
    private TextInputEditText idInput;
    private TextInputEditText newPasswordInput;
    private PhoneCodeForm phoneForm;
    private View resultCard;
    private TextView resultId;
    private TextView errorView;
    private Button submitButton;

    @NonNull
    static Intent newFindIdIntent(@NonNull Context context) {
        return new Intent(context, OwnerFindAccountActivity.class);
    }

    /** loginId: 로그인 화면에 써 둔 아이디가 있으면 미리 채움 */
    @NonNull
    static Intent newResetPasswordIntent(@NonNull Context context, @Nullable String loginId) {
        return new Intent(context, OwnerFindAccountActivity.class)
                .putExtra(EXTRA_RESET_MODE, true)
                .putExtra(EXTRA_LOGIN_ID, loginId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        resetMode = getIntent().getBooleanExtra(EXTRA_RESET_MODE, false);
        Screens.setContentView(this, R.layout.activity_owner_find_account);

        MaterialToolbar toolbar = findViewById(R.id.find_toolbar);
        toolbar.setTitle(resetMode ? R.string.reset_title : R.string.find_id_title);
        toolbar.setNavigationOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.find_heading)).setText(resetMode ? R.string.reset_heading : R.string.find_id_heading);
        ((TextView) findViewById(R.id.find_description))
                .setText(resetMode ? R.string.reset_description : R.string.find_id_description);

        form = findViewById(R.id.find_form);
        idInput = findViewById(R.id.find_id);
        newPasswordInput = findViewById(R.id.find_new_password);
        resultCard = findViewById(R.id.find_result);
        resultId = findViewById(R.id.find_result_id);
        errorView = findViewById(R.id.find_error);
        submitButton = findViewById(R.id.find_submit);

        // 아이디 · 새 비밀번호 칸은 비밀번호 재설정에만
        findViewById(R.id.find_id_group).setVisibility(resetMode ? View.VISIBLE : View.GONE);
        findViewById(R.id.find_new_password_group).setVisibility(resetMode ? View.VISIBLE : View.GONE);
        if (savedInstanceState == null && resetMode) idInput.setText(getIntent().getStringExtra(EXTRA_LOGIN_ID));

        // 인증번호를 다 쓰면 재설정은 새 비밀번호 칸으로, 아이디 찾기는 바로 찾기
        phoneForm = new PhoneCodeForm(this, errorView,
                resetMode ? () -> newPasswordInput.requestFocus() : this::submit);
        newPasswordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            submit();
            return true;
        });
        submitButton.setOnClickListener(v -> {
            if (foundId != null) returnId(foundId, false);
            else submit();
        });

        if (savedInstanceState != null) foundId = savedInstanceState.getString(STATE_FOUND_ID);
        if (foundId != null) showFoundId(foundId);
        else setBusy(false);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_FOUND_ID, foundId);
    }

    private void submit() {
        if (!submitButton.isEnabled()) return;
        Screens.showError(errorView, null);
        setBusy(true);
        if (resetMode) {
            String loginId = Screens.text(idInput);
            AuthManager.getInstance().resetPassword(loginId, phoneForm.code(), Screens.rawText(newPasswordInput),
                    new AuthManager.AuthCallback() {
                        @Override
                        public void onSuccess(FirebaseUser user) {
                            if (Screens.isGone(OwnerFindAccountActivity.this)) return;
                            returnId(loginId, true);
                        }

                        @Override
                        public void onFailure(String message) {
                            if (Screens.isGone(OwnerFindAccountActivity.this)) return;
                            setBusy(false);
                            Screens.showError(errorView, message);
                        }
                    });
        } else {
            AuthManager.getInstance().findId(phoneForm.code(), new AuthManager.IdCallback() {
                @Override
                public void onSuccess(String loginId) {
                    if (Screens.isGone(OwnerFindAccountActivity.this)) return;
                    showFoundId(loginId);
                }

                @Override
                public void onFailure(String message) {
                    if (Screens.isGone(OwnerFindAccountActivity.this)) return;
                    setBusy(false);
                    Screens.showError(errorView, message);
                }
            });
        }
    }

    /** 찾은 아이디를 보여 주고, 아래 버튼은 그 아이디로 로그인하러 가기로 */
    private void showFoundId(@NonNull String loginId) {
        foundId = loginId;
        resultId.setText(loginId);
        form.setVisibility(View.GONE);
        resultCard.setVisibility(View.VISIBLE);
        submitButton.setEnabled(true);
        submitButton.setText(R.string.find_id_login);
    }

    private void returnId(@NonNull String loginId, boolean passwordReset) {
        setResult(RESULT_OK, new Intent()
                .putExtra(EXTRA_LOGIN_ID, loginId)
                .putExtra(EXTRA_PASSWORD_RESET, passwordReset));
        finish();
    }

    private void setBusy(boolean busy) {
        submitButton.setEnabled(!busy);
        idInput.setEnabled(!busy);
        newPasswordInput.setEnabled(!busy);
        phoneForm.setEnabled(!busy);
        if (resetMode) submitButton.setText(busy ? R.string.reset_submitting : R.string.reset_submit);
        else submitButton.setText(busy ? R.string.find_id_submitting : R.string.find_id_submit);
    }
}
