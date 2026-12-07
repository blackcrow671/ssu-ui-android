package com.example.ssuui.owner;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.ssuui.AdminManager;
import com.example.ssuui.AuthManager;
import com.example.ssuui.KeepLogin;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseUser;

import java.util.List;

/**
 * 사장님 로그인 (사장님 화면의 시작).
 * 로그인되면 내 매장(소유하거나 관리자로 들어간 매장)이 있으면 그 매장의 대기열 관리 화면으로 가고,
 * 없으면 받은 관리자 초대를 확인해 수락할지 묻고, 초대도 없으면 대기열 만들기(1 / 3)로 간다.
 * 「로그인 상태 유지」를 끄고 로그인하면 다음에 앱을 새로 켤 때 로그아웃된다 (KeepLogin).
 * 이미 로그인한 상태로 들어오면 폼 없이 바로 넘어간다. 아이디 찾기 · 비밀번호 재설정도 여기서 연다.
 */
public class OwnerLoginActivity extends MaeumActivity {

    private View form;
    private View actions;
    private View checking;
    private TextInputEditText idInput;
    private TextInputEditText passwordInput;
    private TextView errorView;
    private CheckBox keepCheck;
    private Button submitButton;
    private Button signUpButton;
    private Button findIdButton;
    private Button findPasswordButton;

    // 회원가입을 마치면 가입한 계정으로 로그인된 상태라 바로 내 매장으로 이어 간다 (가입 직후에는 로그인 상태 유지)
    private final ActivityResultLauncher<Intent> signUp = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK) {
                    KeepLogin.set(this, true);
                    setBusy(true);
                    openMyStore();
                }
            });

    // 아이디 찾기 · 비밀번호 재설정을 마치면 그 아이디를 채우고 비밀번호 칸으로
    private final ActivityResultLauncher<Intent> findAccount = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent data = result.getData();
                if (result.getResultCode() != RESULT_OK || data == null) return;
                idInput.setText(data.getStringExtra(OwnerFindAccountActivity.EXTRA_LOGIN_ID));
                passwordInput.setText(null);
                passwordInput.requestFocus();
                if (data.getBooleanExtra(OwnerFindAccountActivity.EXTRA_PASSWORD_RESET, false)) {
                    Snackbar.make(form, R.string.login_password_reset_done, Snackbar.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Screens.setContentView(this, R.layout.activity_owner_login);

        MaterialToolbar toolbar = findViewById(R.id.login_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        form = findViewById(R.id.login_form);
        actions = findViewById(R.id.login_actions);
        checking = findViewById(R.id.login_checking);
        idInput = findViewById(R.id.login_id);
        passwordInput = findViewById(R.id.login_password);
        errorView = findViewById(R.id.login_error);
        keepCheck = findViewById(R.id.login_keep);
        submitButton = findViewById(R.id.login_submit);
        signUpButton = findViewById(R.id.login_sign_up);
        findIdButton = findViewById(R.id.login_find_id);
        findPasswordButton = findViewById(R.id.login_find_password);

        passwordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            submit();
            return true;
        });
        submitButton.setOnClickListener(v -> submit());
        signUpButton.setOnClickListener(v ->
                signUp.launch(new Intent(this, OwnerSignUpActivity.class)));
        findIdButton.setOnClickListener(v ->
                findAccount.launch(OwnerFindAccountActivity.newFindIdIntent(this)));
        findPasswordButton.setOnClickListener(v ->
                findAccount.launch(OwnerFindAccountActivity.newResetPasswordIntent(this, Screens.textOrNull(idInput))));

        // QR 링크 등으로 메인을 거치지 않고 들어와도 「로그인 상태 유지」를 끈 계정은 앱을 새로 켤 때 로그아웃
        KeepLogin.applyOnAppStart(this);
        if (AuthManager.getInstance().isLoggedIn()) {
            showChecking(true);
            openMyStore();
        }
    }

    private void submit() {
        if (!submitButton.isEnabled()) return;
        Screens.showError(errorView, null);
        setBusy(true);
        AuthManager.getInstance().signIn(Screens.text(idInput), Screens.rawText(passwordInput),
                new AuthManager.AuthCallback() {
                    @Override
                    public void onSuccess(FirebaseUser user) {
                        if (Screens.isGone(OwnerLoginActivity.this)) return;
                        KeepLogin.set(OwnerLoginActivity.this, keepCheck.isChecked());
                        openMyStore();
                    }

                    @Override
                    public void onFailure(String message) {
                        if (Screens.isGone(OwnerLoginActivity.this)) return;
                        setBusy(false);
                        Screens.showError(errorView, message);
                    }
                });
    }

    /** 로그인된 계정의 매장으로: 내 매장이 있으면 대기열 관리, 없으면 받은 관리자 초대 확인 */
    private void openMyStore() {
        AdminManager.getInstance().resolveMyStore(new StoreManager.StoreIdCallback() {
            @Override
            public void onResult(@Nullable String storeId) {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                if (storeId != null) {
                    openDashboard(storeId);
                } else {
                    checkInvites();
                }
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                showChecking(false);
                setBusy(false);
                Screens.showError(errorView, message);
            }
        });
    }

    /** 이 계정 번호로 온 관리자 초대. 확인하지 못하면 대기열 만들기로 간다 (초대는 다음 로그인 때 다시 확인) */
    private void checkInvites() {
        AdminManager.getInstance().findMyInvites(new AdminManager.InvitesCallback() {
            @Override
            public void onSuccess(List<AdminManager.Invite> invites) {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                askInvite(invites, 0);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                openNewStore();
            }
        });
    }

    /** 초대를 하나씩 묻는다. 모두 거절하면 대기열 만들기로 */
    private void askInvite(@NonNull List<AdminManager.Invite> invites, int index) {
        if (index >= invites.size()) {
            openNewStore();
            return;
        }
        AdminManager.Invite invite = invites.get(index);
        String storeName = invite.storeName != null ? invite.storeName : getString(R.string.login_invite_store_unknown);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.login_invite_title)
                .setMessage(getString(R.string.login_invite_message, storeName))
                .setCancelable(false)
                .setPositiveButton(R.string.login_invite_accept, (dialog, which) -> acceptInvite(invites, index))
                .setNegativeButton(R.string.login_invite_decline, (dialog, which) -> declineInvite(invites, index))
                .show();
    }

    private void acceptInvite(@NonNull List<AdminManager.Invite> invites, int index) {
        AdminManager.Invite invite = invites.get(index);
        AdminManager.getInstance().accept(invite, new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                openDashboard(invite.storeId);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                // 초대가 취소됐거나 자리가 찼으면 알리고 다음 초대로
                new MaterialAlertDialogBuilder(OwnerLoginActivity.this)
                        .setMessage(message)
                        .setCancelable(false)
                        .setPositiveButton(R.string.login_invite_ok, (dialog, which) -> askInvite(invites, index + 1))
                        .show();
            }
        });
    }

    /** 거절하지 못해도 초대만 남을 뿐이라 다음으로 넘어간다 (다음 로그인 때 다시 물음) */
    private void declineInvite(@NonNull List<AdminManager.Invite> invites, int index) {
        AdminManager.getInstance().decline(invites.get(index), new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                askInvite(invites, index + 1);
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(OwnerLoginActivity.this)) return;
                askInvite(invites, index + 1);
            }
        });
    }

    private void openDashboard(@NonNull String storeId) {
        startActivity(QueueDashboardActivity.newIntent(this, storeId));
        finish();
    }

    private void openNewStore() {
        startActivity(new Intent(this, StoreInfoActivity.class));
        finish();
    }

    /** 이미 로그인한 계정을 확인하는 동안 폼 대신 진행 표시 */
    private void showChecking(boolean show) {
        checking.setVisibility(show ? View.VISIBLE : View.GONE);
        form.setVisibility(show ? View.GONE : View.VISIBLE);
        actions.setVisibility(show ? View.GONE : View.VISIBLE);
    }

    private void setBusy(boolean busy) {
        submitButton.setEnabled(!busy);
        signUpButton.setEnabled(!busy);
        findIdButton.setEnabled(!busy);
        findPasswordButton.setEnabled(!busy);
        idInput.setEnabled(!busy);
        passwordInput.setEnabled(!busy);
        keepCheck.setEnabled(!busy);
        submitButton.setText(busy ? R.string.login_submitting : R.string.login_submit);
    }
}
