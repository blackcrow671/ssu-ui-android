package com.example.ssuui;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

/*
 대기표 하나 (stores/{storeId}/queue/{ticketId} 문서)
 C4 대기 화면, C5 순서 도달, O4 대시보드 카드, '함께 대기 중' 목록에 사용
 */
public class Ticket {

    public String ticketId;
    public String storeId;
    public String storeName;
    public int number;              // 대기 번호
    public int partySize;           // 동반 인원
    public String status;           // "waiting" | "called" | "entered" | "noshow" | "cancelled"
    public long calledAtMillis;     // 호출된 시각 (호출 전이면 0)
    public long recalledAtMillis;   // 마지막 재호출 시각 (없으면 0) → 바뀌면 손님 앱에서 다시 알림
    public String phoneMasked;      // 관리자 화면용 "010-****-5678" (손님 쪽에서는 null)

    public boolean isActive(){
        return "waiting".equals(status) || "called".equals(status);
    }

    public boolean isCalled(){
        return "called".equals(status);
    }

    /*
     입장 제한시간까지 남은 시간(밀리초)
     양수: 남은 시간 (C5 카운트다운), 음수: 늦은 시간 (C5 '+1분 12초', O4 '지연' 태그)
     호출 전이면 Long.MAX_VALUE
     */
    public long remainingEntryMillis(int entryLimitMinutes){
        if(calledAtMillis == 0) return Long.MAX_VALUE;
        long deadline = calledAtMillis + entryLimitMinutes * 60_000L;
        return deadline - System.currentTimeMillis();
    }

    public boolean isLate(int entryLimitMinutes){
        return isCalled() && remainingEntryMillis(entryLimitMinutes) < 0;
    }

    static Ticket from(DocumentSnapshot snap){
        Ticket t = new Ticket();
        t.ticketId = snap.getId();
        // queue 문서의 부모의 부모 = stores/{storeId}
        t.storeId = snap.getReference().getParent().getParent().getId();
        t.storeName = snap.getString("storeName");
        Long number = snap.getLong("number");
        Long party = snap.getLong("partySize");
        t.number = number == null ? 0 : number.intValue();
        t.partySize = party == null ? 1 : party.intValue();
        t.status = snap.getString("status");
        // ESTIMATE : 서버 시각이 아직 안 정해진 순간(방금 호출)에도 null 대신 추정값을 줌
        t.calledAtMillis = toMillis(snap.getTimestamp("calledAt",
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE));
        t.recalledAtMillis = toMillis(snap.getTimestamp("recalledAt",
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE));
        return t;
    }

    private static long toMillis(Timestamp ts){
        return ts == null ? 0 : ts.toDate().getTime();
    }

    // 01012345678 -> 010-****-5678
    static String maskPhone(String digits){
        if(digits == null || digits.length() < 10) return null;
        return digits.substring(0, 3) + "-****-" + digits.substring(digits.length() - 4);
    }
}
