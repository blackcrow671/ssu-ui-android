package com.example.ssuui;

import android.location.Location;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QueryDocumentSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/*
 C4-1 대기 취소 완료 화면의 '근처 가게 추천'

 기준 (발표자료 11쪽)
   - Pro 매장만 추천 (무료 매장에서 취소했어도 추천은 Pro 매장만)
   - 지금 접수 중이고 자리가 남은 매장
   - 방금 취소한 매장 근처 (손님은 아직 그 매장 근처에 있으므로 위치 권한 없이 그 매장 위치를 기준으로 함)
   - 대기 적은 순, 같으면 가까운 순으로 최대 3곳

 사용 방법 (C4-1 화면)
 RecommendManager.getInstance().findNearby(취소한storeId, new RecommendManager.NearbyCallback() {
    public void onSuccess(List<RecommendManager.NearbyStore> stores) {
        for (NearbyStore n : stores) {
            ... n.store.name, n.distanceMeters (예: "350m"), n.walkMinutes (도보 n분),
                n.store.waitingCount (지금 대기 n팀), n.store.booth (축제 부스 표시) ...
            '바로 줄서기' → startActivity(QueueJoinActivity.newIntent(this, n.store.storeId));
        }
        비어 있으면 추천 영역 숨기기
    }
    public void onFailure(String message) { ... 추천 영역 숨기기 ... }
 });
 */
public class RecommendManager {

    public static class NearbyStore {
        public StoreInfo store;
        public int distanceMeters;
        public int walkMinutes;     // 도보 1분 = 약 80m 로 계산
    }

    public interface NearbyCallback{
        void onSuccess(List<NearbyStore> stores);
        void onFailure(String message);
    }

    private static final String TAG = "RecommendManager";
    private static final int MAX_DISTANCE_METERS = 1500;   // 도보 약 20분 이내
    private static final int MAX_RESULTS = 3;
    private static final int METERS_PER_WALK_MINUTE = 80;

    private static RecommendManager instance;

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    private RecommendManager() {}

    public static synchronized RecommendManager getInstance() {
        if (instance == null) instance = new RecommendManager();
        return instance;
    }

    public void findNearby(@NonNull String cancelledStoreId, NearbyCallback callback){
        db.collection("stores").document(cancelledStoreId).get()
                .addOnSuccessListener(base -> {
                    Double lat = base.getDouble("lat");
                    Double lng = base.getDouble("lng");
                    if (lat == null || lng == null) {
                        callback.onSuccess(new ArrayList<>());   // 기준 위치가 없으면 추천 없음
                        return;
                    }
                    searchAround(cancelledStoreId, lat, lng, callback);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "기준 매장 불러오기 실패", e);
                    callback.onFailure("추천 매장을 불러오지 못했어요.");
                });
    }

    private void searchAround(String excludeId, double lat, double lng, NearbyCallback callback){
        // Pro 이면서 접수 중인 매장 (등호 조건 두 개라 별도 색인 없이 동작)
        db.collection("stores")
                .whereEqualTo("plan", "pro")
                .whereEqualTo("status", "open")
                .get()
                .addOnSuccessListener(query -> {
                    List<NearbyStore> list = new ArrayList<>();
                    float[] dist = new float[1];
                    for (QueryDocumentSnapshot d : query) {
                        if (d.getId().equals(excludeId)) continue;
                        StoreInfo s = StoreInfo.from(d);
                        if (s.lat == null || s.lng == null) continue;
                        if (!s.isAccepting()) continue;   // 자리가 없으면 제외

                        Location.distanceBetween(lat, lng, s.lat, s.lng, dist);
                        if (dist[0] > MAX_DISTANCE_METERS) continue;

                        NearbyStore n = new NearbyStore();
                        n.store = s;
                        n.distanceMeters = Math.round(dist[0]);
                        n.walkMinutes = Math.max(1, Math.round(dist[0] / METERS_PER_WALK_MINUTE));
                        list.add(n);
                    }
                    // 대기 적은 순 → 가까운 순
                    Collections.sort(list, (a, b) -> a.store.waitingCount != b.store.waitingCount
                            ? Integer.compare(a.store.waitingCount, b.store.waitingCount)
                            : Integer.compare(a.distanceMeters, b.distanceMeters));
                    callback.onSuccess(list.size() > MAX_RESULTS ? list.subList(0, MAX_RESULTS) : list);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "추천 매장 검색 실패", e);
                    callback.onFailure("추천 매장을 불러오지 못했어요.");
                });
    }
}
