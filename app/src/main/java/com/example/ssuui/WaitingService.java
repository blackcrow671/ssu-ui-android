package com.example.ssuui;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import com.example.ssuui.customer.TurnActivity;
import com.example.ssuui.customer.WaitingActivity;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/*
 손님 대기표를 앱 밖에서도 지켜보는 포그라운드 서비스
 직접 시작하지 말고 WaitingNotifier.watch(...) 로 시작

 - 알림창 고정 알림 : "카페 온기 · 3번 / 앞 2팀 · 약 10분" (여러 매장이면 목록으로)
 - 호출·재호출되면 : 진동·소리 알림 → 누르면 순서 도달 화면(TurnActivity)
 - 불참 처리되면 : 취소 안내 알림
 - 지켜보는 대기표가 모두 끝나면 : 서비스와 고정 알림이 스스로 사라짐
 */
public class WaitingService extends Service {

    private static final String TAG = "WaitingService";

    static final String ACTION_WATCH = "com.example.ssuui.action.WATCH_TICKET";
    static final String EXTRA_STORE_ID = "com.example.ssuui.extra.STORE_ID";
    static final String EXTRA_TICKET_ID = "com.example.ssuui.extra.TICKET_ID";

    private static final int ONGOING_ID = 1001;

    // 지켜보는 대기표 하나
    private static class Watch {
        String storeId;
        String ticketId;
        ListenerRegistration reg;
        Ticket ticket;
        StoreInfo store;
        int ahead;
        int minutes;
        long alertedAt = -1;   // 마지막으로 알린 호출 시각 (재호출이면 바뀜)
    }

    private final Map<String, Watch> watches = new LinkedHashMap<>();

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        WaitingNotifier.createChannels(this);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        // startForegroundService 로 시작되면 5초 안에 반드시 startForeground 를 불러야 함
        startInForeground();

        if (intent != null && ACTION_WATCH.equals(intent.getAction())) {
            String storeId = intent.getStringExtra(EXTRA_STORE_ID);
            String ticketId = intent.getStringExtra(EXTRA_TICKET_ID);
            if (storeId != null && ticketId != null && !watches.containsKey(ticketId)) {
                watch(storeId, ticketId);
            }
        }
        if (watches.isEmpty()) stopNow();

        // 시스템이 서비스를 죽였다가 다시 살리면 받았던 Intent 를 다시 전달받아 이어서 지켜봄
        return START_REDELIVER_INTENT;
    }

    @Override
    public void onDestroy() {
        for (Watch w : watches.values()) {
            if (w.reg != null) w.reg.remove();
        }
        watches.clear();
        super.onDestroy();
    }

    // ───────────────────────── 대기표 지켜보기 ─────────────────────────

    private void watch(String storeId, String ticketId){
        Watch w = new Watch();
        w.storeId = storeId;
        w.ticketId = ticketId;
        watches.put(ticketId, w);

        // 대기 화면(C4)과 같은 Listener 를 그대로 사용
        w.reg = QueueManager.getInstance().listenMyWaiting(storeId, ticketId, new QueueManager.WaitListener() {
            @Override
            public void onUpdate(Ticket ticket, StoreInfo store, int teamsAhead, int estimatedMinutes) {
                if (!watches.containsKey(ticketId)) return;
                w.ticket = ticket;
                w.store = store;
                w.ahead = teamsAhead;
                w.minutes = estimatedMinutes;

                if (ticket.isCalled()) {
                    long calledKey = Math.max(ticket.calledAtMillis, ticket.recalledAtMillis);
                    if (calledKey != w.alertedAt) {
                        w.alertedAt = calledKey;
                        WaitingNotifier.showTurn(WaitingService.this, ticket, store);
                    }
                } else if (!ticket.isActive()) {
                    // 대기 끝 : 불참이면 안내, 입장·취소면 남아 있는 순서 알림 지우기
                    if ("noshow".equals(ticket.status)) {
                        WaitingNotifier.showNoShow(WaitingService.this, ticket, store);
                    } else {
                        WaitingNotifier.dismissTurnAlert(WaitingService.this, ticketId);
                    }
                    unwatch(ticketId);
                    return;
                }
                refreshOngoing();
            }

            @Override
            public void onFailure(String message) {
                Log.e(TAG, "대기표 Listener 실패 (" + ticketId + "): " + message);
                unwatch(ticketId);
            }
        });
    }

    private void unwatch(String ticketId){
        Watch w = watches.remove(ticketId);
        if (w != null && w.reg != null) w.reg.remove();
        if (watches.isEmpty()) stopNow();
        else refreshOngoing();
    }

    private void stopNow(){
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    // ───────────────────────── 고정 알림 ─────────────────────────

    private void startInForeground(){
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
        ServiceCompat.startForeground(this, ONGOING_ID, buildOngoing(), type);
    }

    private void refreshOngoing(){
        WaitingNotifier.notify(this, ONGOING_ID, ongoingBuilder());
    }

    private Notification buildOngoing(){
        return ongoingBuilder().build();
    }

    private NotificationCompat.Builder ongoingBuilder(){
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, WaitingNotifier.CHANNEL_WAITING)
                .setSmallIcon(WaitingNotifier.SMALL_ICON)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS);

        List<Watch> ready = new ArrayList<>();
        for (Watch w : watches.values()) {
            if (w.ticket != null && w.store != null) ready.add(w);
        }

        if (ready.isEmpty()) {
            return b.setContentTitle("마음대기")
                    .setContentText("대기 정보를 불러오는 중이에요");
        }

        if (ready.size() == 1) {
            Watch w = ready.get(0);
            Intent open = w.ticket.isCalled()
                    ? TurnActivity.newIntent(this, w.storeId, w.ticketId)
                    : WaitingActivity.newIntent(this, w.storeId, w.ticketId);
            return b.setContentTitle(w.store.name + " · " + w.ticket.number + "번")
                    .setContentText(statusLine(w))
                    .setContentIntent(PendingIntent.getActivity(this, ONGOING_ID, open,
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }

        // 여러 매장에 대기 중이면 목록으로, 누르면 메인(대기 중인 매장 목록)
        NotificationCompat.InboxStyle inbox = new NotificationCompat.InboxStyle();
        for (Watch w : ready) {
            inbox.addLine(w.store.name + " " + w.ticket.number + "번 · " + statusLine(w));
        }
        Intent main = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return b.setContentTitle("대기 중인 매장 " + ready.size() + "곳")
                .setContentText(ready.get(0).store.name + " · " + statusLine(ready.get(0)))
                .setStyle(inbox)
                .setContentIntent(PendingIntent.getActivity(this, ONGOING_ID, main,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    @NonNull
    private static String statusLine(Watch w){
        if (w.ticket.isCalled()) return "지금 입장할 차례예요!";
        if (w.ahead == 0) return "다음 순서예요";
        return "앞 " + w.ahead + "팀 · 약 " + w.minutes + "분";
    }
}
