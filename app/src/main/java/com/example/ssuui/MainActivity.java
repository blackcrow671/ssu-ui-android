package com.example.ssuui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.ssuui.customer.QrScanActivity;
import com.example.ssuui.customer.SettingsActivity;
import com.example.ssuui.customer.TurnActivity;
import com.example.ssuui.customer.WaitingActivity;
import com.example.ssuui.map.MapActivity;
import com.example.ssuui.owner.OwnerLoginActivity;

import java.util.List;

public class MainActivity extends MaeumActivity {

    private View activeCard;
    private TextView activeTitle;
    private TextView activeBody;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 「로그인 상태 유지」를 끄고 로그인한 사장님 계정은 앱을 새로 켤 때 로그아웃
        KeepLogin.applyOnAppStart(this);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // 손님 메인: QR 찍고 줄서기 → QR 스캔 → 대기 등록
        findViewById(R.id.main_scan).setOnClickListener(v ->
                startActivity(new Intent(this, QrScanActivity.class)));
        findViewById(R.id.main_open_map).setOnClickListener(v ->
                startActivity(new Intent(this, MapActivity.class)));
        // 사장님 화면 시작: 로그인 (이미 로그인했으면 로그인 화면이 바로 내 매장으로 넘겨 줌)
        findViewById(R.id.main_owner_start).setOnClickListener(v ->
                startActivity(new Intent(this, OwnerLoginActivity.class)));
        // 접근성 · 알림 설정 (글자 크기 · 고대비 · 순서 알림 방법)
        findViewById(R.id.main_settings).setOnClickListener(v ->
                startActivity(SettingsActivity.newIntent(this)));

        activeCard = findViewById(R.id.main_active);
        activeTitle = findViewById(R.id.main_active_title);
        activeBody = findViewById(R.id.main_active_body);
    }

    @Override
    protected void onStart() {
        super.onStart();
        showActiveTicket();
    }

    /** 진행 중인 대기표가 있으면 맨 위에 보여 주고, 누르면 대기 현황(호출됐으면 순서 도달) 화면을 다시 연다 */
    private void showActiveTicket() {
        QueueManager.getInstance().getMyActiveTickets(new QueueManager.TicketsCallback() {
            @Override
            public void onSuccess(List<Ticket> tickets) {
                // 앱을 다시 켰을 때 진행 중인 대기를 다시 지켜봄 (앱을 닫아도 순서 알림)
                for (Ticket t : tickets) WaitingNotifier.watch(getApplicationContext(), t.storeId, t.ticketId);
                if (Screens.isGone(MainActivity.this)) return;
                renderActiveTicket(tickets);
            }

            @Override
            public void onFailure(String message) {
                // 불러오지 못하면 카드 없이 평소 메인 그대로
                if (Screens.isGone(MainActivity.this)) return;
                activeCard.setVisibility(View.GONE);
            }
        });
    }

    private void renderActiveTicket(@NonNull List<Ticket> tickets) {
        if (tickets.isEmpty()) {
            activeCard.setVisibility(View.GONE);
            return;
        }
        // 여러 매장에 줄을 섰으면 호출된 곳을 먼저
        Ticket chosen = tickets.get(0);
        for (Ticket t : tickets) {
            if (t.isCalled()) {
                chosen = t;
                break;
            }
        }
        Ticket ticket = chosen;
        activeTitle.setText(ticket.isCalled() ? R.string.main_active_called : R.string.main_active_waiting);
        activeBody.setText(ticket.storeName == null
                ? getString(R.string.main_active_number, ticket.number)
                : getString(R.string.main_active_store_number, ticket.storeName, ticket.number));
        activeCard.setOnClickListener(v -> startActivity(ticket.isCalled()
                ? TurnActivity.newIntent(this, ticket.storeId, ticket.ticketId)
                : WaitingActivity.newIntent(this, ticket.storeId, ticket.ticketId)));
        activeCard.setVisibility(View.VISIBLE);
    }
}

