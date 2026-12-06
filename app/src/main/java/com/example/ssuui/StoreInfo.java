package com.example.ssuui;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/*
 손님 화면(C3 대기열 참여 등)에 보여 줄 매장 정보
 Firestore stores/{storeId} 문서를 읽기 쉬운 형태로 바꾼 것
 */
public class StoreInfo {

    public String storeId;
    public String name;
    public String intro;                          // 없으면 null
    public List<String> photoUrls = new ArrayList<>();
    public List<Map<String, Object>> menus = new ArrayList<>(); // name, price, photoUrl, representative
    public String notice;                         // 매장 공지, 없으면 null

    public String status;                         // "open" | "paused" | "closed"
    public String pauseReason;                    // 일시중단 사유, 없으면 null
    public int waitingCount;                      // 지금 기다리는 팀 수
    public int maxTeams;
    public int minutesPerTeam;
    public int entryLimitMinutes;
    public String plan;                           // "free" | "pro" (광고 표시 여부)
    public long proRenewAtMillis;                 // Pro 다음 결제일 (O5 화면), Pro 아니면 0

    // 매장 위치 (StoreManager 가 저장하는 lat, lng, booth, locationNote)
    public Double lat;                            // 없으면 null
    public Double lng;
    public boolean booth;                         // 축제 부스 여부
    public String locationNote;                   // 위치 설명, 없으면 null

    // 지금 새로 줄을 설 수 있는지 (C3 '대기열 참여' 버튼 활성화 여부)
    public boolean isAccepting(){
        return "open".equals(status) && waitingCount < maxTeams;
    }

    // 지금 줄을 서면 예상 대기 시간(분)
    public int estimatedMinutes(){
        return waitingCount * minutesPerTeam;
    }

    public boolean isPro(){
        return "pro".equals(plan);
    }

    @SuppressWarnings("unchecked")
    static StoreInfo from(DocumentSnapshot snap){
        StoreInfo s = new StoreInfo();
        s.storeId = snap.getId();
        s.name = snap.getString("name");
        s.intro = snap.getString("intro");
        s.notice = snap.getString("notice");
        s.status = snap.getString("status");
        s.pauseReason = snap.getString("pauseReason");
        s.plan = snap.getString("plan");
        s.waitingCount = toInt(snap.getLong("waitingCount"));
        s.maxTeams = toInt(snap.getLong("maxTeams"));
        s.minutesPerTeam = toInt(snap.getLong("minutesPerTeam"));
        s.entryLimitMinutes = toInt(snap.getLong("entryLimitMinutes"));
        Timestamp renew = snap.getTimestamp("proRenewAt");
        s.proRenewAtMillis = renew == null ? 0 : renew.toDate().getTime();
        s.lat = snap.getDouble("lat");
        s.lng = snap.getDouble("lng");
        s.booth = Boolean.TRUE.equals(snap.getBoolean("booth"));
        s.locationNote = snap.getString("locationNote");

        Object photos = snap.get("photoUrls");
        if(photos instanceof List) s.photoUrls = (List<String>) photos;
        Object menus = snap.get("menu");   // StoreManager 가 "menu" 로 저장함
        if(menus instanceof List) s.menus = (List<Map<String, Object>>) menus;
        return s;
    }

    private static int toInt(Long v){
        return v == null ? 0 : v.intValue();
    }
}
