package com.example.ssuui;

import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/*
 사장님 쪽 대기열 관리 (O4 관리 대시보드)

 사용 방법

 1. 대시보드 실시간 갱신 (화면을 떠날 때 반드시 remove)
 private ListenerRegistration storeReg, queueReg;

 onStart():
 storeReg = AdminQueueManager.getInstance().listenStore(storeId, new AdminQueueManager.StoreListener() {
    public void onUpdate(StoreInfo store) { ... 대기 팀 수, 예상 시간, 진행/일시중단 표시 ... }
    public void onFailure(String message) { ... }
 });
 queueReg = AdminQueueManager.getInstance().listenQueue(storeId, new AdminQueueManager.QueueListener() {
    public void onUpdate(List<Ticket> tickets) {
        ... 번호순 손님 카드 목록, ticket.status / ticket.isLate(제한시간)로 태그, ticket.phoneMasked 표시 ...
    }
    public void onFailure(String message) { ... }
 });

 onStop():
 if(storeReg != null) storeReg.remove();
 if(queueReg != null) queueReg.remove();

 2. 버튼들
 '다음 손님 호출'      callNext(storeId, CallCallback)   → onSuccess(int number)
 '재호출'             recall(storeId, ticketId, ResultCallback)
 '입장 처리' (확인창)  markEntered(storeId, ticketId, ResultCallback)
 '불참' (확인창)       markNoShow(storeId, ticketId, ResultCallback)
 '일시중단' 켜기/끄기   setPaused(storeId, true, "재료 소진", ResultCallback) / setPaused(storeId, false, null, ResultCallback)
 연필 버튼 (설정 수정)  updateSettings(storeId, 팀당분, 제한분, 최대팀, 공지, ResultCallback)
 */
public class AdminQueueManager {

    public interface StoreListener{
        void onUpdate(StoreInfo store);
        void onFailure(String message);
    }

    public interface QueueListener{
        void onUpdate(List<Ticket> tickets);   // 진행 중(waiting, called) 대기표, 번호순
        void onFailure(String message);
    }

    public interface CallCallback{
        void onSuccess(int number);            // 호출한 대기 번호
        void onFailure(String message);
    }

    public static final List<String> PAUSE_REASONS = Arrays.asList("재료 소진", "휴식 시간", "영업 마감");
    private static final List<Integer> ENTRY_LIMIT_OPTIONS = Arrays.asList(3, 5, 10);

    private static AdminQueueManager instance;

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    private AdminQueueManager() {}

    public static synchronized AdminQueueManager getInstance() {
        if (instance == null) instance = new AdminQueueManager();
        return instance;
    }

    private DocumentReference storeRef(String storeId){
        return db.collection("stores").document(storeId);
    }

    // ───────────────────────── 실시간 Listener ─────────────────────────

    // 매장 상태 (상단 요약, 진행/일시중단 버튼)
    public ListenerRegistration listenStore(String storeId, StoreListener listener){
        return storeRef(storeId).addSnapshotListener((snap, e) -> {
            if(e != null){ listener.onFailure("매장 정보를 불러오지 못했어요."); return; }
            if(snap == null || !snap.exists()) return;
            listener.onUpdate(StoreInfo.from(snap));
        });
    }

    /*
     진행 중인 대기표 목록 + 전화번호(가운데 가림)
     대기표 Listener와 연락처 Listener 2개를 합쳐서 하나로 돌려줌
     */
    public ListenerRegistration listenQueue(String storeId, QueueListener listener){
        QueueState state = new QueueState();

        state.queueReg = storeRef(storeId).collection("queue")
                .whereIn("status", QueueManager.ACTIVE_STATUS)
                .orderBy("number", Query.Direction.ASCENDING)
                .addSnapshotListener((query, e) -> {
                    if(e != null){ listener.onFailure("대기 목록을 불러오지 못했어요."); return; }
                    if(query == null) return;
                    List<Ticket> list = new ArrayList<>();
                    for(QueryDocumentSnapshot doc : query) list.add(Ticket.from(doc));
                    state.tickets = list;
                    state.emit(listener);
                });

        state.contactReg = storeRef(storeId).collection("contacts")
                .addSnapshotListener((query, e) -> {
                    if(e != null) return;   // 번호를 못 불러와도 목록은 보여 줌
                    if(query == null) return;
                    Map<String, String> phones = new HashMap<>();
                    for(QueryDocumentSnapshot doc : query) phones.put(doc.getId(), doc.getString("phone"));
                    state.phones = phones;
                    state.emit(listener);
                });

        return state::removeAll;
    }

    private static class QueueState{
        List<Ticket> tickets;
        Map<String, String> phones = new HashMap<>();
        ListenerRegistration queueReg, contactReg;

        void emit(QueueListener listener){
            if(tickets == null) return;
            for(Ticket t : tickets) t.phoneMasked = Ticket.maskPhone(phones.get(t.ticketId));
            listener.onUpdate(tickets);
        }

        void removeAll(){
            if(queueReg != null) queueReg.remove();
            if(contactReg != null) contactReg.remove();
        }
    }

    // ───────────────────────── 호출 ─────────────────────────

    // 다음 손님 호출 : 기다리는 손님 중 번호가 가장 작은 팀을 '호출됨'으로
    public void callNext(String storeId, CallCallback callback){
        storeRef(storeId).collection("queue")
                .whereEqualTo("status", "waiting")
                .orderBy("number", Query.Direction.ASCENDING)
                .limit(1)
                .get()
                .addOnSuccessListener(query -> {
                    if(query.isEmpty()){
                        callback.onFailure("기다리는 손님이 없어요.");
                        return;
                    }
                    DocumentReference ticketRef = query.getDocuments().get(0).getReference();

                    // 다른 관리자가 같은 순간에 호출했을 수 있으므로 Transaction으로 한 번 더 확인
                    db.runTransaction(tx -> {
                                DocumentSnapshot t = tx.get(ticketRef);
                                if(!"waiting".equals(t.getString("status")))
                                    throw QueueManager.stop("방금 다른 곳에서 처리됐어요. 다시 눌러 주세요.");
                                tx.update(ticketRef, "status", "called", "calledAt", FieldValue.serverTimestamp());
                                return QueueManager.getLong(t, "number");
                            })
                            .addOnSuccessListener(number -> callback.onSuccess(number.intValue()))
                            .addOnFailureListener(e -> callback.onFailure(
                                    QueueManager.stopMessage(e, "호출하지 못했어요. 다시 시도해 주세요.")));
                })
                .addOnFailureListener(e -> callback.onFailure("인터넷 연결을 확인해 주세요."));
    }

    // 재호출 : 이미 호출된 손님에게 다시 알림 (recalledAt이 바뀌면 손님 앱이 다시 울림)
    public void recall(String storeId, String ticketId, QueueManager.ResultCallback callback){
        DocumentReference ticketRef = storeRef(storeId).collection("queue").document(ticketId);
        db.runTransaction(tx -> {
                    DocumentSnapshot t = tx.get(ticketRef);
                    if(!"called".equals(t.getString("status"))) throw QueueManager.stop("호출된 손님만 재호출할 수 있어요.");
                    tx.update(ticketRef, "recalledAt", FieldValue.serverTimestamp());
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> callback.onFailure(
                        QueueManager.stopMessage(e, "재호출하지 못했어요. 다시 시도해 주세요.")));
    }

    // ───────────────────────── 입장 / 불참 ─────────────────────────

    // 입장 처리 : 목록에서 빠지고 대기 팀 -1, 전화번호 삭제
    public void markEntered(String storeId, String ticketId, QueueManager.ResultCallback callback){
        QueueManager.getInstance().endTicket(storeId, ticketId, "entered", callback);
    }

    // 불참 처리 : 손님 화면에 '순서 취소 안내'가 뜸 (C5)
    public void markNoShow(String storeId, String ticketId, QueueManager.ResultCallback callback){
        QueueManager.getInstance().endTicket(storeId, ticketId, "noshow", callback);
    }

    // ───────────────────────── 접수 상태 / 설정 ─────────────────────────

    // 일시중단 켜기(paused=true, 사유 필수) / 끄기(paused=false)
    public void setPaused(String storeId, boolean paused, String reason, QueueManager.ResultCallback callback){
        if(paused && !PAUSE_REASONS.contains(reason)){
            callback.onFailure("중단 사유를 골라 주세요.");
            return;
        }
        storeRef(storeId)
                .update("status", paused ? "paused" : "open",
                        "pauseReason", paused ? reason : null)
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> callback.onFailure("상태를 바꾸지 못했어요. 다시 시도해 주세요."));
    }

    // 운영 설정 수정 (연필 버튼), 바꾸지 않는 값은 현재 값을 그대로 넘기면 됨
    public void updateSettings(String storeId, int minutesPerTeam, int entryLimitMinutes, int maxTeams,
                               String notice, QueueManager.ResultCallback callback){
        if(minutesPerTeam < 1 || minutesPerTeam > 120){
            callback.onFailure("1팀당 소요시간을 확인해 주세요.");
            return;
        }
        if(!ENTRY_LIMIT_OPTIONS.contains(entryLimitMinutes)){
            callback.onFailure("입장 제한시간은 3, 5, 10분 중에서 골라 주세요.");
            return;
        }
        if(maxTeams < 1 || maxTeams > 500){
            callback.onFailure("최대 팀 수를 확인해 주세요.");
            return;
        }
        String cleanNotice = (notice == null || notice.trim().isEmpty()) ? null : notice.trim();

        storeRef(storeId)
                .update("minutesPerTeam", minutesPerTeam,
                        "entryLimitMinutes", entryLimitMinutes,
                        "maxTeams", maxTeams,
                        "notice", cleanNotice)
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> callback.onFailure("설정을 저장하지 못했어요. 다시 시도해 주세요."));
    }
}

/*
     2026 / 11 / 29 까지의 기록
     AuthManager.java 수정
     QueueManager.java
     StoreInfo.java
     Ticket.java
     QrHelper.java
     AdminQueueManager.java
     구현
     */