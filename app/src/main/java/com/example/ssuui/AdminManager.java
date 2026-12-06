package com.example.ssuui;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/*
 O7 관리자 관리 (Pro) : 최대 5명(소유자 포함)이 각자 기기로 같은 매장을 운영

 흐름
   소유자 : 휴대전화 번호로 초대 → stores/{storeId}/invites/{+8210...} 문서 생성
   초대받은 사람 : 그 번호로 문자 인증해서 가입한 사장님 계정으로 로그인
                  → 로그인 화면이 내 초대를 찾아 '수락' → 그 매장 관리자가 됨
   소유자 : 관리자 내보내기, 초대 취소

 문자 인증으로 계정에 연결된 번호(토큰의 phone_number)와 초대 번호가 같아야만
 초대를 볼 수 있고 수락할 수 있다 (Security Rules 에서 확인)

 Firestore 구조 (추가)
   stores/{storeId}/invites/{+8210xxxxxxxx}  대기 중인 초대
   stores/{storeId}/members/{uid}            관리자 목록 표시용 (아이디, 가린 번호)

 사용 방법

 1. 로그인 직후 화면 분기 (OwnerLoginActivity.openMyStore 를 이걸로 교체)
 AdminManager.getInstance().resolveMyStore(new StoreManager.StoreIdCallback() {
    public void onResult(String storeId) {
        if (storeId != null) → 대시보드
        else → findMyInvites 로 초대 확인 → 있으면 수락 창, 없으면 대기열 만들기(1/3)
    }
    public void onFailure(String message) { ... }
 });

 2. 초대 확인 · 수락 · 거절
 AdminManager.getInstance().findMyInvites(callback)   → List<Invite> (invite.storeName 으로 "OO에서 초대했어요")
 AdminManager.getInstance().accept(invite, callback)  → 성공하면 invite.storeId 대시보드로
 AdminManager.getInstance().decline(invite, callback)

 3. O7 관리자 관리 화면 (화면을 떠날 때 remove)
 reg = AdminManager.getInstance().listenAdmins(storeId, new AdminManager.AdminsListener() {
    public void onUpdate(List<Member> admins, List<Invite> pending, boolean iAmOwner) {
        ... admins : 소유자가 맨 앞, member.loginId / member.phoneMasked / member.owner / member.me
        ... pending : 수락 대기 중인 초대 (invite.phoneMasked)
        ... iAmOwner 가 false 면 초대·내보내기 버튼 숨기기
    }
    public void onFailure(String message) { ... }
 });

 4. 소유자 버튼
 invite(storeId, 폰넘버, callback)            '관리자 초대하기'
 cancelInvite(storeId, invite.phone, callback) 초대 취소
 removeAdmin(storeId, member.uid, callback)    '내보내기' (소유자는 내보낼 수 없음)
 */
public class AdminManager {

    public static final int MAX_ADMINS = 5;   // 소유자 포함

    // 초대 하나
    public static class Invite {
        public String storeId;
        public String storeName;
        public String phone;          // +821012345678 (문서 ID와 같음)
        public String phoneMasked;    // 010-****-5678
        public long invitedAtMillis;

        static Invite from(DocumentSnapshot d){
            Invite i = new Invite();
            i.phone = d.getId();
            i.storeId = d.getString("storeId");
            i.storeName = d.getString("storeName");
            i.phoneMasked = Ticket.maskPhone(toDigits(i.phone));
            Timestamp at = d.getTimestamp("createdAt");
            i.invitedAtMillis = at == null ? 0 : at.toDate().getTime();
            return i;
        }
    }

    // 관리자 한 명
    public static class Member {
        public String uid;
        public String loginId;        // 모르면 null ("관리자"로 표시)
        public String phoneMasked;    // 모르면 null
        public boolean owner;         // 소유자
        public boolean me;            // 지금 로그인한 나
    }

    public interface InvitesCallback{
        void onSuccess(List<Invite> invites);
        void onFailure(String message);
    }

    public interface AdminsListener{
        void onUpdate(List<Member> admins, List<Invite> pending, boolean iAmOwner);
        void onFailure(String message);
    }

    private static AdminManager instance;

    private final FirebaseAuth mAuth = FirebaseAuth.getInstance();
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    private AdminManager() {}

    public static synchronized AdminManager getInstance() {
        if (instance == null) instance = new AdminManager();
        return instance;
    }

    private DocumentReference storeRef(String storeId){
        return db.collection("stores").document(storeId);
    }

    // ───────────────────────── 로그인 직후 화면 분기 ─────────────────────────

    /*
     내 매장 ID (없으면 null)
     관리자에서 내보내진 경우 users.storeId 가 남아 있으므로, 매장의 adminUids 에 내가 있는지 확인하고
     없으면 users.storeId 를 비운 뒤 null 을 돌려준다
     */
    public void resolveMyStore(StoreManager.StoreIdCallback callback){
        FirebaseUser me = mAuth.getCurrentUser();
        if (me == null) {
            callback.onFailure("로그인이 필요해요.");
            return;
        }
        DocumentReference userRef = db.collection("users").document(me.getUid());
        userRef.get()
                .addOnSuccessListener(user -> {
                    String storeId = user.getString("storeId");
                    if (storeId == null) {
                        callback.onResult(null);
                        return;
                    }
                    storeRef(storeId).get()
                            .addOnSuccessListener(store -> {
                                List<String> admins = adminUids(store);
                                if (store.exists() && admins.contains(me.getUid())) {
                                    callback.onResult(storeId);
                                } else {
                                    userRef.update("storeId", null);   // 내보내진 매장 연결 끊기
                                    callback.onResult(null);
                                }
                            })
                            .addOnFailureListener(e -> callback.onFailure("매장 정보를 불러오지 못했어요."));
                })
                .addOnFailureListener(e -> callback.onFailure("계정 정보를 불러오지 못했어요."));
    }

    // ───────────────────────── 초대받은 사람 ─────────────────────────

    // 내 번호(문자 인증으로 계정에 연결된 번호)로 온 초대 목록
    public void findMyInvites(InvitesCallback callback){
        FirebaseUser me = mAuth.getCurrentUser();
        String phone = me == null ? null : me.getPhoneNumber();
        if (phone == null || phone.isEmpty()) {
            callback.onSuccess(new ArrayList<>());
            return;
        }
        db.collectionGroup("invites")
                .whereEqualTo("phone", phone)
                .get()
                .addOnSuccessListener(query -> {
                    List<Invite> list = new ArrayList<>();
                    for (QueryDocumentSnapshot d : query) list.add(Invite.from(d));
                    callback.onSuccess(list);
                })
                .addOnFailureListener(e -> {
                    android.util.Log.e("AdminManager", "초대 찾기 실패", e);
                    callback.onFailure("초대를 확인하지 못했어요.");
                });
    }

    /*
     초대 수락 Transaction
     매장 adminUids 에 나 추가 + 관리자 목록용 members 문서 + 초대 삭제 + 내 users.storeId 연결을 한 번에
     */
    public void accept(@NonNull Invite invite, QueueManager.ResultCallback callback){
        FirebaseUser me = mAuth.getCurrentUser();
        if (me == null) {
            callback.onFailure("로그인이 필요해요.");
            return;
        }
        String uid = me.getUid();
        DocumentReference store = storeRef(invite.storeId);
        DocumentReference inviteRef = store.collection("invites").document(invite.phone);
        DocumentReference memberRef = store.collection("members").document(uid);
        DocumentReference userRef = db.collection("users").document(uid);

        db.runTransaction(tx -> {
            DocumentSnapshot s = tx.get(store);
            DocumentSnapshot inv = tx.get(inviteRef);
            DocumentSnapshot user = tx.get(userRef);

            if (!inv.exists()) throw QueueManager.stop("초대가 취소됐거나 이미 처리됐어요.");
            if (!s.exists()) throw QueueManager.stop("매장을 찾을 수 없어요.");
            String myStore = user.getString("storeId");
            if (myStore != null && !myStore.equals(invite.storeId))
                throw QueueManager.stop("이미 다른 매장을 운영 중이에요.");

            List<String> admins = adminUids(s);
            if (!admins.contains(uid)) {
                if (admins.size() >= MAX_ADMINS) throw QueueManager.stop("관리자 자리가 가득 찼어요.");
                tx.update(store, "adminUids", FieldValue.arrayUnion(uid));
            }

            Map<String, Object> member = new HashMap<>();
            member.put("loginId", user.getString("loginId"));
            member.put("phoneMasked", Ticket.maskPhone(user.getString("phone")));
            member.put("joinedAt", FieldValue.serverTimestamp());
            tx.set(memberRef, member);

            tx.delete(inviteRef);
            tx.update(userRef, "storeId", invite.storeId);
            return null;
        })
        .addOnSuccessListener(unused -> callback.onSuccess())
        .addOnFailureListener(e -> {
            android.util.Log.e("AdminManager", "초대 수락 실패", e);
            callback.onFailure(QueueManager.stopMessage(e, "초대를 수락하지 못했어요. 다시 시도해 주세요."));
        });
    }

    public void decline(@NonNull Invite invite, QueueManager.ResultCallback callback){
        storeRef(invite.storeId).collection("invites").document(invite.phone).delete()
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> callback.onFailure("처리하지 못했어요. 다시 시도해 주세요."));
    }

    // ───────────────────────── 소유자 ─────────────────────────

    // 관리자 초대 (Pro 매장, 소유자만, 소유자 포함 최대 5명 = 관리자 + 대기 중인 초대)
    public void invite(String storeId, String phone, QueueManager.ResultCallback callback){
        FirebaseUser me = mAuth.getCurrentUser();
        String digits = toDigits(phone);
        if (me == null) {
            callback.onFailure("로그인이 필요해요.");
            return;
        }
        if (!digits.matches("01[0-9]{8,9}")) {
            callback.onFailure("휴대전화 번호를 확인해 주세요.");
            return;
        }
        String e164 = "+82" + digits.substring(1);
        if (e164.equals(me.getPhoneNumber())) {
            callback.onFailure("내 번호는 초대할 수 없어요.");
            return;
        }

        DocumentReference store = storeRef(storeId);
        store.get().addOnSuccessListener(s -> {
            if (!me.getUid().equals(s.getString("ownerUid"))) {
                callback.onFailure("관리자 초대는 매장 소유자만 할 수 있어요.");
                return;
            }
            if (!"pro".equals(s.getString("plan"))) {
                callback.onFailure("관리자 초대는 Pro 요금제에서 쓸 수 있어요.");
                return;
            }
            int adminCount = adminUids(s).size();
            store.collection("invites").get().addOnSuccessListener(invites -> {
                for (QueryDocumentSnapshot d : invites) {
                    if (d.getId().equals(e164)) {
                        callback.onFailure("이미 초대한 번호예요.");
                        return;
                    }
                }
                if (adminCount + invites.size() >= MAX_ADMINS) {
                    callback.onFailure("관리자는 소유자를 포함해 최대 " + MAX_ADMINS + "명까지예요.");
                    return;
                }
                Map<String, Object> data = new HashMap<>();
                data.put("phone", e164);
                data.put("storeId", storeId);
                data.put("storeName", s.getString("name"));
                data.put("invitedBy", me.getUid());
                data.put("createdAt", FieldValue.serverTimestamp());
                store.collection("invites").document(e164).set(data)
                        .addOnSuccessListener(unused -> callback.onSuccess())
                        .addOnFailureListener(e -> callback.onFailure("초대하지 못했어요. 다시 시도해 주세요."));
            }).addOnFailureListener(e -> callback.onFailure("초대 목록을 불러오지 못했어요."));
        }).addOnFailureListener(e -> callback.onFailure("매장 정보를 불러오지 못했어요."));
    }

    public void cancelInvite(String storeId, String phoneE164, QueueManager.ResultCallback callback){
        storeRef(storeId).collection("invites").document(phoneE164).delete()
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> callback.onFailure("초대를 취소하지 못했어요."));
    }

    // 관리자 내보내기 (소유자만, 소유자 자신은 불가)
    // 내보내진 사람의 users.storeId 는 다음 로그인 때 resolveMyStore 가 정리함
    public void removeAdmin(String storeId, String uid, QueueManager.ResultCallback callback){
        DocumentReference store = storeRef(storeId);
        store.get().addOnSuccessListener(s -> {
            FirebaseUser me = mAuth.getCurrentUser();
            String owner = s.getString("ownerUid");
            if (me == null || !me.getUid().equals(owner)) {
                callback.onFailure("관리자 내보내기는 매장 소유자만 할 수 있어요.");
                return;
            }
            if (uid.equals(owner)) {
                callback.onFailure("소유자는 내보낼 수 없어요.");
                return;
            }
            WriteBatch batch = db.batch();
            batch.update(store, "adminUids", FieldValue.arrayRemove(uid));
            batch.delete(store.collection("members").document(uid));
            batch.commit()
                    .addOnSuccessListener(unused -> callback.onSuccess())
                    .addOnFailureListener(e -> callback.onFailure("내보내지 못했어요. 다시 시도해 주세요."));
        }).addOnFailureListener(e -> callback.onFailure("매장 정보를 불러오지 못했어요."));
    }

    // ───────────────────────── O7 관리자 목록 (실시간) ─────────────────────────

    public ListenerRegistration listenAdmins(String storeId, AdminsListener listener){
        FirebaseUser me = mAuth.getCurrentUser();
        String myUid = me == null ? "" : me.getUid();
        AdminsState state = new AdminsState(myUid);
        DocumentReference store = storeRef(storeId);

        state.storeReg = store.addSnapshotListener((snap, e) -> {
            if (e != null) { listener.onFailure("매장 정보를 불러오지 못했어요."); return; }
            if (snap == null || !snap.exists()) return;
            state.ownerUid = snap.getString("ownerUid");
            state.adminUids = adminUids(snap);
            state.storeLoaded = true;
            ensureOwnerMember(store, state);
            state.emit(listener);
        });

        state.membersReg = store.collection("members").addSnapshotListener((query, e) -> {
            if (e != null) { listener.onFailure("관리자 목록을 불러오지 못했어요."); return; }
            if (query == null) return;
            Map<String, DocumentSnapshot> map = new HashMap<>();
            for (QueryDocumentSnapshot d : query) map.put(d.getId(), d);
            state.members = map;
            ensureOwnerMember(store, state);
            state.emit(listener);
        });

        state.invitesReg = store.collection("invites").addSnapshotListener((query, e) -> {
            if (e != null) { listener.onFailure("초대 목록을 불러오지 못했어요."); return; }
            if (query == null) return;
            List<Invite> list = new ArrayList<>();
            for (QueryDocumentSnapshot d : query) list.add(Invite.from(d));
            state.invites = list;
            state.emit(listener);
        });

        return state::removeAll;
    }

    // 소유자 자신의 members 문서가 없으면 한 번 만들어 둠 (매장 만들 때는 members 를 안 만들기 때문)
    private void ensureOwnerMember(DocumentReference store, AdminsState state){
        if (state.ownerDocRequested || !state.storeLoaded || state.members == null) return;
        if (!state.myUid.equals(state.ownerUid) || state.members.containsKey(state.myUid)) return;
        state.ownerDocRequested = true;

        db.collection("users").document(state.myUid).get().addOnSuccessListener(user -> {
            Map<String, Object> member = new HashMap<>();
            member.put("loginId", user.getString("loginId"));
            member.put("phoneMasked", Ticket.maskPhone(user.getString("phone")));
            member.put("joinedAt", FieldValue.serverTimestamp());
            store.collection("members").document(state.myUid).set(member);
        });
    }

    private static class AdminsState {
        final String myUid;
        String ownerUid;
        List<String> adminUids = new ArrayList<>();
        boolean storeLoaded;
        boolean ownerDocRequested;
        Map<String, DocumentSnapshot> members;
        List<Invite> invites;
        ListenerRegistration storeReg, membersReg, invitesReg;

        AdminsState(String myUid){ this.myUid = myUid; }

        void emit(AdminsListener listener){
            if (!storeLoaded || members == null || invites == null) return;
            List<Member> list = new ArrayList<>();
            for (String uid : adminUids) {
                Member m = new Member();
                m.uid = uid;
                m.owner = uid.equals(ownerUid);
                m.me = uid.equals(myUid);
                DocumentSnapshot d = members.get(uid);
                if (d != null) {
                    m.loginId = d.getString("loginId");
                    m.phoneMasked = d.getString("phoneMasked");
                }
                if (m.owner) list.add(0, m);   // 소유자를 맨 앞에
                else list.add(m);
            }
            listener.onUpdate(list, invites, myUid.equals(ownerUid));
        }

        void removeAll(){
            if (storeReg != null) storeReg.remove();
            if (membersReg != null) membersReg.remove();
            if (invitesReg != null) invitesReg.remove();
        }
    }

    // ───────────────────────── 내부 도우미 ─────────────────────────

    @SuppressWarnings("unchecked")
    private static List<String> adminUids(DocumentSnapshot store){
        Object raw = store.get("adminUids");
        List<String> list = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<Object>) raw) if (o instanceof String) list.add((String) o);
        }
        return list;
    }

    // "+821012345678" / "010-1234-5678" → "01012345678"
    private static String toDigits(@Nullable String phone){
        if (phone == null) return "";
        String d = phone.replaceAll("[^0-9]", "");
        if (d.startsWith("82")) d = "0" + d.substring(2);
        return d;
    }
}
