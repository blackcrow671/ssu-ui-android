package com.example.ssuui;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.example.ssuui.customer.TurnActivity;

import java.util.List;

/*
 손님 순서 알림 (Blaze 요금제 없이, 앱 안에서 대기표를 지켜보는 방식)

 대기열에 참여하면 WaitingService(포그라운드 서비스)가 대기표를 실시간으로 듣고,
 알림창에 "3번 · 앞 2팀" 고정 알림을 띄워 두다가, 호출되면 진동·소리 알림을 보낸다.
 대기가 끝나면(입장·불참·취소) 서비스는 알아서 멈춘다.

 사용 방법 (조원 화면)

 1. 대기 등록 화면(QueueJoinActivity) : 알림 권한 요청 + 등록 성공 시 지켜보기 시작
    private final ActivityResultLauncher<String> notifPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {});
    onCreate():  if (WaitingNotifier.needsPermission(this)) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
    joinQueue onSuccess():  WaitingNotifier.watch(this, storeId, ticket.ticketId);

 2. 메인 화면(MainActivity) onStart() : 앱을 다시 켰을 때 진행 중인 대기 다시 지켜보기
    WaitingNotifier.restore(this);

 3. 순서 도달 화면(TurnActivity) onStart() : 화면이 직접 알리고 있으니 알림창의 순서 알림은 지움
    WaitingNotifier.dismissTurnAlert(this, ticketId);
 */
public final class WaitingNotifier {

    private static final String TAG = "WaitingNotifier";

    static final String CHANNEL_WAITING = "waiting";   // 고정 알림 (조용히)
    static final String CHANNEL_TURN = "turn";         // 순서 도달 (진동·소리)

    // 알림 아이콘 (흰색 단색이어야 함). 앱 전용 아이콘이 있으면 R.drawable.xxx 로 바꾸기
    static final int SMALL_ICON = android.R.drawable.ic_popup_reminder;

    private static final long[] TURN_VIBRATION = {0, 700, 500, 700, 500, 700};

    private WaitingNotifier() {}

    // ───────────────────────── 조원이 부르는 함수 ─────────────────────────

    // 이 대기표 지켜보기 시작 (대기 등록 성공 직후)
    public static void watch(@NonNull Context context, @NonNull String storeId, @NonNull String ticketId){
        Intent intent = new Intent(context, WaitingService.class)
                .setAction(WaitingService.ACTION_WATCH)
                .putExtra(WaitingService.EXTRA_STORE_ID, storeId)
                .putExtra(WaitingService.EXTRA_TICKET_ID, ticketId);
        try {
            ContextCompat.startForegroundService(context, intent);
        } catch (Exception e) {
            // 앱이 백그라운드일 때는 Android가 서비스 시작을 막음 → 다음에 앱을 열 때 restore()로 다시 시작
            Log.e(TAG, "서비스 시작 실패", e);
        }
    }

    // 진행 중인 내 대기표를 전부 다시 지켜보기 (앱을 다시 켰을 때, 재부팅 후)
    public static void restore(@NonNull Context context){
        Context app = context.getApplicationContext();
        QueueManager.getInstance().getMyActiveTickets(new QueueManager.TicketsCallback() {
            @Override
            public void onSuccess(List<Ticket> tickets) {
                for (Ticket t : tickets) watch(app, t.storeId, t.ticketId);
            }

            @Override
            public void onFailure(String message) {
                Log.e(TAG, "대기표 복구 실패: " + message);
            }
        });
    }

    // Android 13 이상에서 알림 권한을 아직 안 받았으면 true
    public static boolean needsPermission(@NonNull Context context){
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                   != PackageManager.PERMISSION_GRANTED;
    }

    // 알림창의 순서 도달 알림 지우기
    public static void dismissTurnAlert(@NonNull Context context, @NonNull String ticketId){
        NotificationManagerCompat.from(context).cancel(turnId(ticketId));
    }

    // ───────────────────────── WaitingService 가 쓰는 함수 ─────────────────────────

    static void createChannels(@NonNull Context context){
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);

        NotificationChannel waiting = new NotificationChannel(CHANNEL_WAITING,
                "대기 현황", NotificationManager.IMPORTANCE_LOW);
        waiting.setDescription("대기 번호와 내 앞 팀 수를 알림창에 계속 보여 줘요");
        waiting.setShowBadge(false);

        NotificationChannel turn = new NotificationChannel(CHANNEL_TURN,
                "순서 도달", NotificationManager.IMPORTANCE_HIGH);
        turn.setDescription("내 순서가 되면 진동과 소리로 알려 줘요");
        turn.enableVibration(true);
        turn.setVibrationPattern(TURN_VIBRATION);

        nm.createNotificationChannel(waiting);
        nm.createNotificationChannel(turn);
    }

    // 순서 도달 알림 (처음 호출, 재호출 때마다)
    static void showTurn(@NonNull Context context, @NonNull Ticket ticket, @NonNull StoreInfo store){
        String text = store.entryLimitMinutes > 0
                ? ticket.number + "번 손님, " + store.entryLimitMinutes + "분 안에 매장으로 와 주세요"
                : ticket.number + "번 손님, 매장으로 와 주세요";

        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL_TURN)
                .setSmallIcon(SMALL_ICON)
                .setContentTitle("내 순서예요! · " + store.name)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)    // Android 7 이하용
                .setVibrate(TURN_VIBRATION)                       // Android 7 이하용
                .setDefaults(NotificationCompat.DEFAULT_SOUND)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, turnId(ticket.ticketId),
                        TurnActivity.newIntent(context, ticket.storeId, ticket.ticketId),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        notify(context, turnId(ticket.ticketId), b);
    }

    // 사장님이 불참 처리했을 때 한 번 알림
    static void showNoShow(@NonNull Context context, @NonNull Ticket ticket, @NonNull StoreInfo store){
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL_TURN)
                .setSmallIcon(SMALL_ICON)
                .setContentTitle("순서가 취소됐어요 · " + store.name)
                .setContentText(ticket.number + "번 대기가 불참 처리됐어요")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true);
        notify(context, turnId(ticket.ticketId), b);
    }

    // 알림 권한이 없으면 조용히 무시 (Android 13 이상)
    static void notify(@NonNull Context context, int id, @NonNull NotificationCompat.Builder builder){
        try {
            NotificationManagerCompat.from(context).notify(id, builder.build());
        } catch (SecurityException e) {
            Log.w(TAG, "알림 권한 없음", e);
        }
    }

    static int turnId(@NonNull String ticketId){
        return 2000 + (ticketId.hashCode() & 0xFFFF);
    }
}
