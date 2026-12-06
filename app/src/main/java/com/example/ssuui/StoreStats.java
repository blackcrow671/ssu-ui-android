package com.example.ssuui;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.Calendar;
import java.util.List;

/*
 운영 통계 결과 (O6 화면에 그대로 표시)
 ProManager.loadStats 가 기간 안의 대기표를 읽어서 계산해 준다
 */
public class StoreStats {

    public int days;              // 1 = 오늘, 7 = 최근 7일, 30 = 최근 30일

    public int total;             // 총 대기 팀 (기간 안에 접수된 대기표 수)
    public int entered;           // 입장
    public int cancelled;         // 손님 취소
    public int noShow;            // 불참
    public int waitingNow;        // 아직 대기·호출 중

    public int entryRatePercent;  // 입장률 = 입장 / (입장 + 취소 + 불참), 끝난 대기가 없으면 0
    public int avgWaitMinutes;    // 평균 대기시간 = 접수 → 호출까지, 호출된 적 있는 대기만

    public int[] hourly = new int[24];  // 시간대별 접수 팀 수 (0시 ~ 23시)
    public int peakHour = -1;           // 가장 붐빈 시간 (없으면 -1), 예: 18 → "18~19시"

    static StoreStats from(List<DocumentSnapshot> docs, int days){
        StoreStats s = new StoreStats();
        s.days = days;

        long waitSum = 0;
        int waitCount = 0;
        Calendar cal = Calendar.getInstance();

        for (DocumentSnapshot d : docs) {
            s.total++;
            String status = d.getString("status");
            if ("entered".equals(status)) s.entered++;
            else if ("cancelled".equals(status)) s.cancelled++;
            else if ("noshow".equals(status)) s.noShow++;
            else s.waitingNow++;

            Timestamp created = d.getTimestamp("createdAt");
            Timestamp called = d.getTimestamp("calledAt");
            if (created != null) {
                cal.setTime(created.toDate());
                s.hourly[cal.get(Calendar.HOUR_OF_DAY)]++;
                if (called != null) {
                    long diff = called.toDate().getTime() - created.toDate().getTime();
                    if (diff >= 0) {
                        waitSum += diff;
                        waitCount++;
                    }
                }
            }
        }

        int finished = s.entered + s.cancelled + s.noShow;
        s.entryRatePercent = finished == 0 ? 0 : Math.round(s.entered * 100f / finished);
        s.avgWaitMinutes = waitCount == 0 ? 0 : Math.round(waitSum / 60000f / waitCount);

        int max = 0;
        for (int h = 0; h < 24; h++) {
            if (s.hourly[h] > max) {
                max = s.hourly[h];
                s.peakHour = h;
            }
        }
        return s;
    }
}
