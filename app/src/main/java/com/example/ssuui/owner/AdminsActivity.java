package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.example.ssuui.AdminManager;
import com.example.ssuui.AdminQueueManager;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.List;

/**
 * 관리자 관리 (O7).
 * 매장 관리자(소유자 포함 최대 5명)와 수락 대기 중인 초대를 실시간으로 보여 준다.
 * 소유자만 관리자 초대(Pro 요금제) · 내보내기 · 초대 취소를 할 수 있고, 다른 관리자에게는 버튼을 숨긴다.
 * 접속 상태 정보는 서버에 없어 "접속 중 / 오프라인" 표시는 하지 않는다.
 */
public class AdminsActivity extends MaeumActivity {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.owner.extra.STORE_ID";

    private String storeId;

    private View content;
    private View progress;
    private View errorGroup;
    private TextView errorText;
    private TextView noticeBody;
    private View planButton;
    private TextView countText;
    private LinearLayout list;
    private View actions;
    private TextView limitText;
    private Button inviteButton;

    @Nullable private ListenerRegistration adminsReg;
    @Nullable private ListenerRegistration storeReg;

    // 마지막으로 받은 상태 (null 이면 아직 못 받음)
    @Nullable private List<AdminManager.Member> admins;
    @Nullable private List<AdminManager.Invite> pending;
    private boolean iAmOwner;
    @Nullable private Boolean pro;

    @NonNull
    static Intent newIntent(@NonNull Context context, @NonNull String storeId) {
        return new Intent(context, AdminsActivity.class).putExtra(EXTRA_STORE_ID, storeId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        storeId = getIntent().getStringExtra(EXTRA_STORE_ID);
        if (storeId == null) {
            finish();
            return;
        }
        Screens.setContentView(this, R.layout.activity_admins);

        MaterialToolbar toolbar = findViewById(R.id.admins_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        content = findViewById(R.id.admins_content);
        progress = findViewById(R.id.admins_progress);
        errorGroup = findViewById(R.id.admins_error_group);
        errorText = findViewById(R.id.admins_error);
        noticeBody = findViewById(R.id.admins_notice_body);
        planButton = findViewById(R.id.admins_plan);
        countText = findViewById(R.id.admins_count);
        list = findViewById(R.id.admins_list);
        actions = findViewById(R.id.admins_actions);
        limitText = findViewById(R.id.admins_limit);
        inviteButton = findViewById(R.id.admins_invite);

        planButton.setOnClickListener(v -> startActivity(PlanActivity.newIntent(this, storeId)));
        inviteButton.setOnClickListener(v -> askInvite());
        findViewById(R.id.admins_retry).setOnClickListener(v -> {
            stopListening();
            errorGroup.setVisibility(View.GONE);
            progress.setVisibility(View.VISIBLE);
            startListening();
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        startListening();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopListening();
    }

    private void startListening() {
        adminsReg = AdminManager.getInstance().listenAdmins(storeId, new AdminManager.AdminsListener() {
            @Override
            public void onUpdate(List<AdminManager.Member> members, List<AdminManager.Invite> invites, boolean owner) {
                if (Screens.isGone(AdminsActivity.this)) return;
                admins = members;
                pending = invites;
                iAmOwner = owner;
                Screens.showError(errorText, null);
                errorGroup.setVisibility(View.GONE);
                progress.setVisibility(View.GONE);
                content.setVisibility(View.VISIBLE);
                render();
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(AdminsActivity.this)) return;
                if (admins == null) {
                    // 처음 불러오기 실패: 다시 시도 버튼과 함께 보임
                    progress.setVisibility(View.GONE);
                    Screens.showError(errorText, message);
                    errorGroup.setVisibility(View.VISIBLE);
                } else {
                    snack(message);
                }
            }
        });
        storeReg = AdminQueueManager.getInstance().listenStore(storeId, new AdminQueueManager.StoreListener() {
            @Override
            public void onUpdate(StoreInfo store) {
                if (Screens.isGone(AdminsActivity.this)) return;
                pro = store.isPro();
                render();
            }

            @Override
            public void onFailure(String message) {
                // 요금제를 모르면 초대 버튼은 꺼 둔 채로 (목록 오류는 관리자 목록 쪽에서 알림)
            }
        });
    }

    private void stopListening() {
        if (adminsReg != null) adminsReg.remove();
        if (storeReg != null) storeReg.remove();
        adminsReg = null;
        storeReg = null;
    }

    /** 받은 상태로 안내 카드 · 목록 · 아래 버튼을 다시 그림 */
    private void render() {
        boolean free = pro != null && !pro;
        noticeBody.setText(free ? R.string.admins_notice_free : R.string.admins_notice_pro);
        planButton.setVisibility(free ? View.VISIBLE : View.GONE);

        List<AdminManager.Member> members = admins;
        List<AdminManager.Invite> invites = pending;
        if (members == null || invites == null) return;

        countText.setText(getString(R.string.admins_count, members.size()));
        list.removeAllViews();
        for (AdminManager.Member member : members) addMemberRow(member);
        for (AdminManager.Invite invite : invites) addInviteRow(invite);

        // 버튼은 소유자에게만. 초대는 Pro 이고 자리가 남았을 때만
        actions.setVisibility(iAmOwner ? View.VISIBLE : View.GONE);
        boolean full = members.size() + invites.size() >= AdminManager.MAX_ADMINS;
        limitText.setVisibility(full ? View.VISIBLE : View.GONE);
        inviteButton.setEnabled(Boolean.TRUE.equals(pro) && !full);
    }

    private void addMemberRow(@NonNull AdminManager.Member member) {
        View row = newRow();
        String name = displayName(member);
        ((TextView) row.findViewById(R.id.admin_name))
                .setText(member.me ? getString(R.string.admins_me, name) : name);
        String role = getString(member.owner ? R.string.admins_role_owner : R.string.admins_role_admin);
        ((TextView) row.findViewById(R.id.admin_meta)).setText(member.phoneMasked == null
                ? role : getString(R.string.admins_meta, role, member.phoneMasked));

        if (iAmOwner && !member.owner) {
            Button action = row.findViewById(R.id.admin_action);
            action.setText(R.string.admins_remove);
            action.setContentDescription(getString(R.string.admins_remove_title, name));
            action.setVisibility(View.VISIBLE);
            action.setOnClickListener(v -> askRemove(member, name));
        }
    }

    private void addInviteRow(@NonNull AdminManager.Invite invite) {
        View row = newRow();
        ((ImageView) row.findViewById(R.id.admin_avatar)).setImageResource(R.drawable.ic_person_add);
        ((TextView) row.findViewById(R.id.admin_name)).setText(invite.phoneMasked);
        row.findViewById(R.id.admin_meta).setVisibility(View.GONE);
        row.findViewById(R.id.admin_pending).setVisibility(View.VISIBLE);

        if (iAmOwner) {
            Button action = row.findViewById(R.id.admin_action);
            action.setText(R.string.admins_cancel_invite);
            action.setVisibility(View.VISIBLE);
            action.setOnClickListener(v -> {
                action.setEnabled(false);
                AdminManager.getInstance().cancelInvite(storeId, invite.phone, resultCallback(action));
            });
        }
    }

    /** 목록에 한 줄 붙이기 (첫 줄은 위 구분선 없음) */
    @NonNull
    private View newRow() {
        View row = getLayoutInflater().inflate(R.layout.item_admin, list, false);
        row.findViewById(R.id.admin_divider).setVisibility(list.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        list.addView(row);
        return row;
    }

    @NonNull
    private String displayName(@NonNull AdminManager.Member member) {
        return member.loginId == null ? getString(R.string.admins_default_name) : member.loginId;
    }

    private void askRemove(@NonNull AdminManager.Member member, @NonNull String name) {
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.admins_remove_title, name))
                .setMessage(R.string.admins_remove_message)
                .setPositiveButton(R.string.admins_remove, (d, which) ->
                        AdminManager.getInstance().removeAdmin(storeId, member.uid, resultCallback(null)))
                .setNegativeButton(R.string.owner_cancel, null)
                .show();
        // 되돌릴 수 없는 동작이라 확인 버튼을 빨간색으로
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ContextCompat.getColor(this, R.color.error));
    }

    /** 내보내기 · 초대 취소 결과: 성공하면 목록이 실시간으로 바뀌고, 실패하면 알림 */
    @NonNull
    private QueueManager.ResultCallback resultCallback(@Nullable View button) {
        return new QueueManager.ResultCallback() {
            @Override
            public void onSuccess() {
            }

            @Override
            public void onFailure(String message) {
                if (Screens.isGone(AdminsActivity.this)) return;
                if (button != null) button.setEnabled(true);
                snack(message);
            }
        };
    }

    /** 번호 입력 창. 실패하면 창을 닫지 않고 입력칸에 오류를 보임 */
    private void askInvite() {
        TextInputLayout field = new TextInputLayout(this);
        TextInputEditText input = new TextInputEditText(field.getContext());
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setHint(R.string.admins_invite_hint);
        input.setMaxLines(1);
        field.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 대화상자 본문과 같은 좌우 여백
        FrameLayout box = new FrameLayout(this);
        int side = Math.round(24 * getResources().getDisplayMetrics().density);
        int top = Math.round(8 * getResources().getDisplayMetrics().density);
        box.setPadding(side, top, side, 0);
        box.addView(field);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.admins_invite)
                .setMessage(R.string.admins_invite_message)
                .setView(box)
                .setPositiveButton(R.string.admins_invite_confirm, null)
                .setNegativeButton(R.string.owner_cancel, null)
                .show();

        Button send = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        send.setOnClickListener(v -> {
            field.setError(null);
            send.setEnabled(false);
            AdminManager.getInstance().invite(storeId, Screens.text(input), new QueueManager.ResultCallback() {
                @Override
                public void onSuccess() {
                    if (Screens.isGone(AdminsActivity.this)) return;
                    dialog.dismiss();
                    snack(getString(R.string.admins_invited));
                }

                @Override
                public void onFailure(String message) {
                    if (Screens.isGone(AdminsActivity.this) || !dialog.isShowing()) return;
                    send.setEnabled(true);
                    field.setError(message);
                }
            });
        });
        input.requestFocus();
    }

    private void snack(@Nullable String message) {
        if (message == null) return;
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show();
    }
}
