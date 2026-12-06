package com.example.ssuui.owner;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.ssuui.AdminQueueManager;
import com.example.ssuui.MaeumActivity;
import com.example.ssuui.QueueManager;
import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.example.ssuui.StoreInfo;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * 운영 설정 수정 (대시보드 연필 버튼).
 * 대기열 만들기 3 / 3 과 같은 칸(1팀당 소요시간, 최대 대기 팀 수, 입장 제한시간, 공지사항)을
 * 대시보드가 받은 현재 값으로 채워 열고, "저장하기"를 누르면 AdminQueueManager.updateSettings 로 저장한다.
 * 저장되면 닫고, 바뀐 값은 대시보드의 실시간 갱신으로 보인다.
 */
public class QueueSettingsActivity extends MaeumActivity {

    private static final String EXTRA_STORE_ID = "com.example.ssuui.owner.extra.STORE_ID";
    private static final String EXTRA_MINUTES_PER_TEAM = "com.example.ssuui.owner.extra.MINUTES_PER_TEAM";
    private static final String EXTRA_MAX_TEAMS = "com.example.ssuui.owner.extra.MAX_TEAMS";
    private static final String EXTRA_ENTRY_LIMIT_MINUTES = "com.example.ssuui.owner.extra.ENTRY_LIMIT_MINUTES";
    private static final String EXTRA_NOTICE = "com.example.ssuui.owner.extra.NOTICE";

    private String storeId;

    private TextInputLayout minutesLayout;
    private TextInputEditText minutesInput;
    private TextInputLayout maxTeamsLayout;
    private TextInputEditText maxTeamsInput;
    private ChipGroup entryGroup;
    private TextInputEditText noticeInput;
    private TextView errorView;
    private LinearProgressIndicator progress;
    private Button saveButton;

    private boolean saving;

    @NonNull
    static Intent newIntent(@NonNull Context context, @NonNull String storeId, @NonNull StoreInfo current) {
        return new Intent(context, QueueSettingsActivity.class)
                .putExtra(EXTRA_STORE_ID, storeId)
                .putExtra(EXTRA_MINUTES_PER_TEAM, current.minutesPerTeam)
                .putExtra(EXTRA_MAX_TEAMS, current.maxTeams)
                .putExtra(EXTRA_ENTRY_LIMIT_MINUTES, current.entryLimitMinutes)
                .putExtra(EXTRA_NOTICE, current.notice);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        storeId = intent.getStringExtra(EXTRA_STORE_ID);
        if (storeId == null) {
            finish();
            return;
        }
        Screens.setContentView(this, R.layout.activity_queue_settings);

        // 저장하는 동안에는 뒤로 가기를 막는다
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (saving) return;
                finish();
            }
        });
        MaterialToolbar toolbar = findViewById(R.id.queue_settings_toolbar);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        minutesLayout = findViewById(R.id.settings_minutes_layout);
        minutesInput = findViewById(R.id.settings_minutes);
        maxTeamsLayout = findViewById(R.id.settings_max_teams_layout);
        maxTeamsInput = findViewById(R.id.settings_max_teams);
        entryGroup = findViewById(R.id.settings_entry_group);
        noticeInput = findViewById(R.id.settings_notice);
        errorView = findViewById(R.id.settings_error);
        progress = findViewById(R.id.settings_progress);
        saveButton = findViewById(R.id.settings_submit);

        // 화면을 다시 만들 때(회전 등)는 칸이 입력값을 스스로 되살리므로 처음에만 채운다
        if (savedInstanceState == null) {
            minutesInput.setText(String.valueOf(intent.getIntExtra(EXTRA_MINUTES_PER_TEAM, 0)));
            maxTeamsInput.setText(String.valueOf(intent.getIntExtra(EXTRA_MAX_TEAMS, 0)));
            checkEntryLimit(intent.getIntExtra(EXTRA_ENTRY_LIMIT_MINUTES, 0));
            noticeInput.setText(intent.getStringExtra(EXTRA_NOTICE));
        }

        saveButton.setOnClickListener(v -> save());
    }

    private void save() {
        if (saving) return;
        int minutesPerTeam = number(minutesInput);
        int maxTeams = number(maxTeamsInput);
        if (!checkInputs(minutesPerTeam, maxTeams)) return;
        View checked = entryGroup.findViewById(entryGroup.getCheckedChipId());
        int entryLimitMinutes = checked == null ? 0 : Integer.parseInt((String) checked.getTag());

        setSaving(true);
        Screens.showError(errorView, null);
        // 범위 검사는 updateSettings 가 하고, 문구는 그대로 아래에 보여 준다
        AdminQueueManager.getInstance().updateSettings(storeId, minutesPerTeam, entryLimitMinutes, maxTeams,
                Screens.textOrNull(noticeInput), new QueueManager.ResultCallback() {
                    @Override
                    public void onSuccess() {
                        if (Screens.isGone(QueueSettingsActivity.this)) return;
                        finish();
                    }

                    @Override
                    public void onFailure(String message) {
                        if (Screens.isGone(QueueSettingsActivity.this)) return;
                        setSaving(false);
                        Screens.showError(errorView, message);
                    }
                });
    }

    /** 비었거나 숫자가 아닌 칸만 칸 아래에 바로 오류를 보여 준다 */
    private boolean checkInputs(int minutesPerTeam, int maxTeams) {
        boolean minutesOk = minutesPerTeam >= 0;
        boolean teamsOk = maxTeams >= 0;
        minutesLayout.setError(minutesOk ? null : getString(R.string.settings_minutes_error));
        maxTeamsLayout.setError(teamsOk ? null : getString(R.string.settings_max_teams_error));
        if (!minutesOk) {
            minutesInput.requestFocus();
        } else if (!teamsOk) {
            maxTeamsInput.requestFocus();
        }
        return minutesOk && teamsOk;
    }

    private void checkEntryLimit(int minutes) {
        View chip = entryGroup.findViewWithTag(String.valueOf(minutes));
        entryGroup.check(chip != null ? chip.getId() : R.id.settings_entry_3);
    }

    private void setSaving(boolean saving) {
        this.saving = saving;
        progress.setVisibility(saving ? View.VISIBLE : View.GONE);
        saveButton.setEnabled(!saving);
        saveButton.setText(saving ? R.string.queue_settings_saving : R.string.queue_settings_save);
        minutesInput.setEnabled(!saving);
        maxTeamsInput.setEnabled(!saving);
        noticeInput.setEnabled(!saving);
        for (int i = 0; i < entryGroup.getChildCount(); i++) {
            entryGroup.getChildAt(i).setEnabled(!saving);
        }
    }

    /** 숫자 칸 값, 비었거나 숫자가 아니면 -1 (범위는 updateSettings 가 검사) */
    private static int number(TextInputEditText input) {
        String text = Screens.text(input);
        try {
            return text.isEmpty() ? -1 : Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
