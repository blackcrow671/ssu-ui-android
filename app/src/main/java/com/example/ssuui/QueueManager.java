package com.example.ssuui;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QueryDocumentSnapshot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/*
 손님 쪽 대기열 처리 (C3 참여, C4 대기 화면, C5 순서 도달, 취소, 앱 재시작 복구)
 손님은 로그인 화면이 없지만, 각 함수가 내부에서 익명 로그인을 자동으로 처리함

 Firestore 구조
   stores/{storeId}                      매장 (lastNumber, waitingCount 카운터 포함)
   stores/{storeId}/queue/{ticketId}     대기표 (손님들도 읽음 → 전화번호 없음)
   stores/{storeId}/contacts/{ticketId}  전화번호 (관리자만 읽음, 입장·불참·취소 시 삭제)

 사용 방법

 1. C3 화면 진입 시 매장 정보 불러오기
 QueueManager.getInstance().getStore(storeId, new QueueManager.StoreCallback() {
    public void onSuccess(StoreInfo store) {
        ... 사진, 소개, store.waitingCount, store.estimatedMinutes() 표시 ...
        ... store.isAccepting()이 false면 접수 중단 화면 (사유: store.pauseReason) ...
    }
    public void onFailure(String message) { ... 토스트 후 C1로 ... }
 });

 2. '대기열 참여' 버튼
 QueueManager.getInstance().joinQueue(storeId, 동반인원, 폰넘버, 알림방법리스트, new QueueManager.JoinCallback() {
    public void onSuccess(Ticket ticket, int teamsAhead, int estimatedMinutes) { ... C4로 이동 (storeId, ticketId 전달) ... }
    public void onFailure(String message) { ... 토스트 ... }
 });
 알림방법리스트 예: Arrays.asList("vibrate", "light", "voice")

 3. C4 대기 화면 실시간 갱신 (화면을 떠날 때 반드시 remove)
 private ListenerRegistration waitReg;

 onStart():
 waitReg = QueueManager.getInstance().listenMyWaiting(storeId, ticketId, new QueueManager.WaitListener() {
    public void onUpdate(Ticket ticket, StoreInfo store, int teamsAhead, int estimatedMinutes) {
        if(ticket.isCalled())                    ... C5 순서 도달 화면 ...
        else if("noshow".equals(ticket.status))  ... 순서 취소 안내 ...
        else                                     ... 번호, 남은 팀, 예상 시간, store.notice 표시 ...
    }
    public void onFailure(String message) { ... }
 });

 onStop():
 if(waitReg != null) waitReg.remove();

 4. '대기 취소하기' (확인창에서)
 QueueManager.getInstance().cancelMyTicket(storeId, ticketId, new QueueManager.ResultCallback() {
    public void onSuccess() { ... C4-1 취소 완료 화면 ... }
    public void onFailure(String message) { ... 토스트 ... }
 });

 5. 앱 시작 시 (C1) 진행 중인 대기표가 있으면 C4로 바로 보내기
 QueueManager.getInstance().getMyActiveTickets(new QueueManager.TicketsCallback() {
    public void onSuccess(List<Ticket> tickets) { if(!tickets.isEmpty()) ... C4로 이동 ... }
    public void onFailure(String message) { ... }
 });
 */
public class QueueManager {

    public interface StoreCallback{
        void onSuccess(StoreInfo store);
        void onFailure(String message);
    }

    public interface JoinCallback{
        void onSuccess(Ticket ticket, int teamsAhead, int estimatedMinutes);
        void onFailure(String message);
    }

    public interface TicketsCallback{
        void onSuccess(List<Ticket> tickets);
        void onFailure(String message);
    }

    // 결과값 없이 성공/실패만 알려 주는 콜백 (취소, 입장 처리 등)
    public interface ResultCallback{
        void onSuccess();
        void onFailure(String message);
    }

    // C4 대기 화면 실시간 갱신용
    public interface WaitListener{
        void onUpdate(Ticket ticket, StoreInfo store, int teamsAhead, int estimatedMinutes);
        void onFailure(String message);
    }

    // 내부용: 익명 로그인 완료 후 실행할 작업
    private interface UserReady{
        void run(String uid);
    }

    private interface FailureListener{
        void onFailure(String message);
    }

    static final List<String> ACTIVE_STATUS = Arrays.asList("waiting", "called");

    private static QueueManager instance;

    private final FirebaseAuth mAuth = FirebaseAuth.getInstance();
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    private QueueManager() {}

    public static synchronized QueueManager getInstance() {
        if (instance == null) instance = new QueueManager();
        return instance;
    }

    // 로그인된 사용자가 없으면 익명 로그인 후 실행 (앱을 다시 켜도 같은 uid 유지)
    private void withUser(UserReady task, FailureListener onFail){
        FirebaseUser user = mAuth.getCurrentUser();
        if(user != null){
            task.run(user.getUid());
            return;
        }
        mAuth.signInAnonymously()
                .addOnSuccessListener(result -> task.run(result.getUser().getUid()))
                .addOnFailureListener(e -> onFail.onFailure("인터넷 연결을 확인해 주세요."));
    }

    // ───────────────────────── C3 대기열 참여 ─────────────────────────

    // 매장 정보 불러오기
    public void getStore(String storeId, StoreCallback callback){
        if(storeId == null || storeId.isEmpty()){
            callback.onFailure("사용할 수 없는 QR이에요.");
            return;
        }
        withUser(uid -> db.collection("stores").document(storeId).get()
                        .addOnSuccessListener(snap -> {
                            if(!snap.exists()){
                                callback.onFailure("사용할 수 없는 QR이에요.");
                                return;
                            }
                            callback.onSuccess(StoreInfo.from(snap));
                        })
                        .addOnFailureListener(e -> callback.onFailure("매장 정보를 불러오지 못했어요.")),
                callback::onFailure);
    }

    // 대기열 참여
    public void joinQueue(String storeId, int partySize, String phone, List<String> alertModes,
                          JoinCallback callback){
        if(partySize < 1 || partySize > 20){
            callback.onFailure("동반 인원을 확인해 주세요.");
            return;
        }
        String digits = phone == null ? "" : phone.replaceAll("[^0-9]", "");
        if(!digits.matches("01[0-9]{8,9}")){
            callback.onFailure("휴대전화 번호를 확인해 주세요.");
            return;
        }

        withUser(uid -> {
            DocumentReference storeRef = db.collection("stores").document(storeId);

            // 1. 같은 매장에 이미 대기 중인지 확인 (버튼 연타는 화면에서 버튼 잠금으로 막기)
            storeRef.collection("queue")
                    .whereEqualTo("customerUid", uid)
                    .whereIn("status", ACTIVE_STATUS)
                    .limit(1)
                    .get()
                    .addOnSuccessListener(query -> {
                        if(!query.isEmpty()){
                            callback.onFailure("이미 이 매장에 대기 중이에요.");
                            return;
                        }
                        runJoinTransaction(uid, storeRef, partySize, digits, alertModes, callback);
                    })
                    .addOnFailureListener(e -> callback.onFailure("인터넷 연결을 확인해 주세요."));
        }, callback::onFailure);
    }

    // 2. 번호 발급 Transaction : 매장 문서를 읽고 -> 확인하고 -> 번호 +1, 대기 팀 +1, 대기표 생성을 한 번에
    //    두 손님이 동시에 참여하면 Firestore가 한쪽을 자동으로 다시 실행해서 번호가 겹치지 않음
    private void runJoinTransaction(String uid, DocumentReference storeRef, int partySize, String phone,
                                    List<String> alertModes, JoinCallback callback){
        DocumentReference ticketRef = storeRef.collection("queue").document();
        DocumentReference contactRef = storeRef.collection("contacts").document(ticketRef.getId());

        db.runTransaction(tx -> {
                    DocumentSnapshot store = tx.get(storeRef);
                    if(!store.exists()) throw stop("사용할 수 없는 QR이에요.");
                    if(!"open".equals(store.getString("status"))) throw stop("지금은 대기 접수가 잠시 중단됐어요.");

                    long waiting = getLong(store, "waitingCount");
                    long max = getLong(store, "maxTeams");
                    long last = getLong(store, "lastNumber");
                    long minutes = getLong(store, "minutesPerTeam");
                    if(waiting >= max) throw stop("대기가 가득 찼어요. 잠시 후 다시 시도해 주세요.");

                    long number = last + 1;

                    Map<String, Object> ticket = new HashMap<>();
                    ticket.put("number", number);
                    ticket.put("partySize", partySize);
                    ticket.put("status", "waiting");
                    ticket.put("customerUid", uid);
                    ticket.put("storeName", store.getString("name"));   // '함께 대기 중' 표시용
                    ticket.put("alertModes", alertModes == null ? new ArrayList<>() : alertModes);
                    ticket.put("createdAt", FieldValue.serverTimestamp());
                    ticket.put("calledAt", null);      // 호출된 시각 (입장 제한시간 계산용)
                    ticket.put("recalledAt", null);    // 마지막 재호출 시각
                    ticket.put("endedAt", null);       // 입장·불참·취소된 시각

                    tx.update(storeRef, "lastNumber", number, "waitingCount", waiting + 1);
                    tx.set(ticketRef, ticket);
                    tx.set(contactRef, Collections.singletonMap("phone", phone));

                    // 결과: {번호, 앞 팀 수, 예상 시간}
                    return new long[]{ number, waiting, waiting * minutes };
                })
                .addOnSuccessListener(result -> {
                    Ticket t = new Ticket();
                    t.ticketId = ticketRef.getId();
                    t.storeId = storeRef.getId();
                    t.number = (int) result[0];
                    t.partySize = partySize;
                    t.status = "waiting";
                    callback.onSuccess(t, (int) result[1], (int) result[2]);
                })
                .addOnFailureListener(e -> callback.onFailure(
                        stopMessage(e, "대기열에 참여하지 못했어요. 다시 시도해 주세요.")));
    }

    // ───────────────────────── C4 대기 화면 ─────────────────────────

    /*
     내 대기표, 매장 정보, 내 앞 팀 수를 실시간으로 받는다
     Listener 3개(대기표, 매장, 앞 팀)를 붙이고, remove() 한 번으로 전부 떼어 낼 수 있게 묶어서 돌려줌
     */
    public ListenerRegistration listenMyWaiting(String storeId, String ticketId, WaitListener listener){
        DocumentReference storeRef = db.collection("stores").document(storeId);
        DocumentReference ticketRef = storeRef.collection("queue").document(ticketId);
        WaitState state = new WaitState();

        state.storeReg = storeRef.addSnapshotListener((snap, e) -> {
            if(e != null){ listener.onFailure("매장 정보를 불러오지 못했어요."); return; }
            if(snap == null || !snap.exists()) return;
            state.store = StoreInfo.from(snap);
            state.emit(listener);
        });

        state.ticketReg = ticketRef.addSnapshotListener((snap, e) -> {
            if(e != null){ listener.onFailure("대기 정보를 불러오지 못했어요."); return; }
            if(snap == null || !snap.exists()) return;
            state.ticket = Ticket.from(snap);

            // 내 번호를 알게 된 뒤 한 번만: '나보다 번호가 작은 진행 중 대기표' 수 = 앞 팀 수
            if(state.aheadReg == null && state.ticket.number > 0){
                state.aheadReg = storeRef.collection("queue")
                        .whereIn("status", ACTIVE_STATUS)
                        .whereLessThan("number", state.ticket.number)
                        .addSnapshotListener((query, e2) -> {
                            if(e2 != null){ listener.onFailure("대기 정보를 불러오지 못했어요."); return; }
                            if(query == null) return;
                            state.ahead = query.size();
                            state.emit(listener);
                        });
            }
            state.emit(listener);
        });

        return state::removeAll;
    }

    // listenMyWaiting의 상태 보관용
    private static class WaitState{
        Ticket ticket;
        StoreInfo store;
        Integer ahead;
        ListenerRegistration storeReg, ticketReg, aheadReg;

        // 세 가지가 다 모였을 때만 화면에 알림
        void emit(WaitListener listener){
            if(ticket == null || store == null) return;
            if(ticket.isActive() && ahead == null) return;
            int a = ahead == null ? 0 : ahead;
            listener.onUpdate(ticket, store, a, a * store.minutesPerTeam);
        }

        void removeAll(){
            if(storeReg != null) storeReg.remove();
            if(ticketReg != null) ticketReg.remove();
            if(aheadReg != null) aheadReg.remove();
        }
    }

    // 손님이 직접 대기 취소
    public void cancelMyTicket(String storeId, String ticketId, ResultCallback callback){
        endTicket(storeId, ticketId, "cancelled", callback);
    }

    // ───────────────────────── 공통: 대기 끝내기 ─────────────────────────

    /*
     대기표를 끝난 상태(entered / noshow / cancelled)로 바꾸는 Transaction
     - 아직 진행 중인 대기표만 처리 (두 번 눌러도 대기 팀 수가 두 번 줄지 않음)
     - 대기 팀 수 -1
     - 전화번호 삭제 (입장하면 번호 자동 삭제)
     관리자 쪽(AdminQueueManager)의 입장·불참 처리도 이 함수를 사용
     */
    void endTicket(String storeId, String ticketId, String newStatus, ResultCallback callback){
        DocumentReference storeRef = db.collection("stores").document(storeId);
        DocumentReference ticketRef = storeRef.collection("queue").document(ticketId);
        DocumentReference contactRef = storeRef.collection("contacts").document(ticketId);

        db.runTransaction(tx -> {
                    DocumentSnapshot t = tx.get(ticketRef);
                    if(!t.exists()) throw stop("대기 정보를 찾을 수 없어요.");
                    if(!ACTIVE_STATUS.contains(t.getString("status"))) throw stop("이미 처리된 대기예요.");

                    tx.update(ticketRef, "status", newStatus, "endedAt", FieldValue.serverTimestamp());
                    tx.update(storeRef, "waitingCount", FieldValue.increment(-1));
                    tx.delete(contactRef);
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> callback.onFailure(stopMessage(e, "처리하지 못했어요. 다시 시도해 주세요.")));
    }

    // ───────────────────────── 앱 재시작 복구 ─────────────────────────

    // 진행 중인 내 대기표 전부 (여러 매장 포함)
    public void getMyActiveTickets(TicketsCallback callback){
        withUser(uid -> db.collectionGroup("queue")
                        .whereEqualTo("customerUid", uid)
                        .whereIn("status", ACTIVE_STATUS)
                        .get()
                        .addOnSuccessListener(query -> {
                            List<Ticket> tickets = new ArrayList<>();
                            for(QueryDocumentSnapshot doc : query) tickets.add(Ticket.from(doc));
                            callback.onSuccess(tickets);
                        })
                        .addOnFailureListener(e -> callback.onFailure("대기 정보를 불러오지 못했어요.")),
                callback::onFailure);
    }

    // ───────────────────────── 내부 도우미 ─────────────────────────

    // Transaction을 멈추고 사용자에게 보여 줄 문구를 담는 예외
    static FirebaseFirestoreException stop(String message){
        return new FirebaseFirestoreException(message, FirebaseFirestoreException.Code.FAILED_PRECONDITION);
    }

    // stop()으로 직접 멈춘 경우는 그 문구, 아니면 기본 문구
    static String stopMessage(Exception e, String defaultMessage){
        if(e instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.FAILED_PRECONDITION)
            return e.getMessage();
        return defaultMessage;
    }

    static long getLong(DocumentSnapshot snap, String field){
        Long v = snap.getLong(field);
        return v == null ? 0 : v;
    }
}
