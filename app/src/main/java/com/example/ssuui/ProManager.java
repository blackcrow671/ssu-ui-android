package com.example.ssuui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/*
 Pro 요금제 기능 (O5 요금제, O6 운영 통계)

 사용 방법

 1. O5 'Pro 시작하기' / '구독 해지' (매장 소유자만 가능, 실제 결제 없이 요금제 값만 바꿈)
 ProManager.getInstance().setPlan(storeId, true, new QueueManager.ResultCallback() {
    public void onSuccess() { ... Pro 이용 중 화면 (다음 결제일: store.proRenewAtMillis) ... }
    public void onFailure(String message) { ... 토스트 ... }
 });

 2. O6 운영 통계 (기간: 1 = 오늘, 7 = 최근 7일, 30 = 최근 30일)
 ProManager.getInstance().loadStats(storeId, 7, new ProManager.StatsCallback() {
    public void onSuccess(StoreStats stats) {
        ... stats.total, stats.avgWaitMinutes, stats.entryRatePercent, stats.cancelled, stats.noShow ...
        ... 시간대별 그래프: stats.hourly[0~23], 가장 붐비는 시간: stats.peakHour ...
    }
    public void onFailure(String message) { ... }
 });

 3. O6 'Excel로 다운로드' : CSV 파일을 만들어 공유 화면을 띄움 (Excel, 구글 시트에서 바로 열림)
 ProManager.getInstance().exportCsv(this, storeId, storeName, 30, new ProManager.ExportCallback() {
    public void onSuccess(Intent share) { startActivity(share); }
    public void onFailure(String message) { ... }
 });

 화면에서 Pro 여부는 StoreInfo.isPro() 로 확인 (무료 매장이면 통계 카드 → O5 요금제 화면)
 */
public class ProManager {

    public interface StatsCallback{
        void onSuccess(StoreStats stats);
        void onFailure(String message);
    }

    public interface ExportCallback{
        void onSuccess(Intent shareIntent);
        void onFailure(String message);
    }

    private static final String TAG = "ProManager";
    private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

    private static ProManager instance;

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    private ProManager() {}

    public static synchronized ProManager getInstance() {
        if (instance == null) instance = new ProManager();
        return instance;
    }

    // ───────────────────────── O5 요금제 ─────────────────────────

    /*
     Pro 시작(pro = true) / 해지(pro = false)
     수업용이라 실제 결제는 없고, 시작하면 다음 결제일을 30일 뒤로 저장만 한다
     Security Rules 에서 plan 은 매장 소유자만 바꿀 수 있음
     */
    public void setPlan(String storeId, boolean pro, QueueManager.ResultCallback callback){
        Map<String, Object> update = new HashMap<>();
        update.put("plan", pro ? "pro" : "free");
        if (pro) {
            update.put("proSince", FieldValue.serverTimestamp());
            update.put("proRenewAt", new Timestamp(new Date(System.currentTimeMillis() + 30 * DAY_MILLIS)));
        } else {
            update.put("proRenewAt", null);
        }

        db.collection("stores").document(storeId).update(update)
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(e -> {
                    Log.e(TAG, "요금제 변경 실패", e);
                    if (isPermissionDenied(e))
                        callback.onFailure("요금제는 매장 소유자만 바꿀 수 있어요.");
                    else
                        callback.onFailure("요금제를 바꾸지 못했어요. 다시 시도해 주세요.");
                });
    }

    // ───────────────────────── O6 운영 통계 ─────────────────────────

    public void loadStats(String storeId, int days, StatsCallback callback){
        if (days != 1 && days != 7 && days != 30) {
            callback.onFailure("기간을 확인해 주세요.");
            return;
        }
        periodQuery(storeId, days).get()
                .addOnSuccessListener(query -> callback.onSuccess(StoreStats.from(query.getDocuments(), days)))
                .addOnFailureListener(e -> {
                    Log.e(TAG, "통계 불러오기 실패", e);
                    callback.onFailure("통계를 불러오지 못했어요.");
                });
    }

    // ───────────────────────── O6 Excel 내보내기 (CSV) ─────────────────────────

    /*
     기간 안의 대기 기록을 CSV 파일로 만들어 공유 화면(Intent)을 돌려준다
     CSV 는 Excel 에서 바로 열리고, 한글이 깨지지 않도록 UTF-8 BOM 을 붙인다
     전화번호는 넣지 않음 (입장·불참·취소 때 이미 삭제됨)
     */
    public void exportCsv(@NonNull Context context, String storeId, String storeName, int days,
                          ExportCallback callback){
        Context app = context.getApplicationContext();
        periodQuery(storeId, days).get()
                .addOnSuccessListener(query -> {
                    try {
                        File file = writeCsv(app, storeName, days, query);
                        Uri uri = FileProvider.getUriForFile(app, app.getPackageName() + ".fileprovider", file);
                        Intent send = new Intent(Intent.ACTION_SEND)
                                .setType("text/csv")
                                .putExtra(Intent.EXTRA_STREAM, uri)
                                .putExtra(Intent.EXTRA_SUBJECT, file.getName())
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        callback.onSuccess(Intent.createChooser(send, "운영 기록 내보내기"));
                    } catch (Exception e) {
                        Log.e(TAG, "CSV 만들기 실패", e);
                        callback.onFailure("파일을 만들지 못했어요.");
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "내보내기 실패", e);
                    callback.onFailure("기록을 불러오지 못했어요.");
                });
    }

    private File writeCsv(Context context, String storeName, int days, QuerySnapshot query) throws Exception {
        File dir = new File(context.getCacheDir(), "exports");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("폴더를 만들 수 없음");

        String today = new SimpleDateFormat("yyyyMMdd", Locale.KOREA).format(new Date());
        String safeName = (storeName == null ? "매장" : storeName).replaceAll("[\\\\/:*?\"<>|\\s]", "_");
        File file = new File(dir, "마음대기_" + safeName + "_" + days + "일_" + today + ".csv");

        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA);
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            w.write('﻿');   // Excel 한글 깨짐 방지
            w.write("대기번호,인원,결과,접수 시각,호출 시각,종료 시각,대기시간(분)\n");
            for (DocumentSnapshot d : query.getDocuments()) {
                Long number = d.getLong("number");
                Long party = d.getLong("partySize");
                Timestamp created = d.getTimestamp("createdAt");
                Timestamp called = d.getTimestamp("calledAt");
                Timestamp ended = d.getTimestamp("endedAt");
                String wait = (created != null && called != null)
                        ? String.valueOf(Math.round((called.toDate().getTime() - created.toDate().getTime()) / 60000f))
                        : "";
                w.write((number == null ? "" : number) + ","
                        + (party == null ? "" : party) + ","
                        + statusName(d.getString("status")) + ","
                        + (created == null ? "" : fmt.format(created.toDate())) + ","
                        + (called == null ? "" : fmt.format(called.toDate())) + ","
                        + (ended == null ? "" : fmt.format(ended.toDate())) + ","
                        + wait + "\n");
            }
        }
        return file;
    }

    // ───────────────────────── 내부 도우미 ─────────────────────────

    // 기간 안에 접수된 대기표 (오늘 = 오늘 0시부터, 7일 = 6일 전 0시부터)
    private Query periodQuery(String storeId, int days){
        Calendar start = Calendar.getInstance();
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        start.add(Calendar.DAY_OF_MONTH, -(days - 1));

        return db.collection("stores").document(storeId).collection("queue")
                .whereGreaterThanOrEqualTo("createdAt", new Timestamp(start.getTime()))
                .orderBy("createdAt", Query.Direction.ASCENDING);
    }

    private static String statusName(String status){
        if ("entered".equals(status)) return "입장";
        if ("cancelled".equals(status)) return "취소";
        if ("noshow".equals(status)) return "불참";
        if ("called".equals(status)) return "호출됨";
        if ("waiting".equals(status)) return "대기 중";
        return status == null ? "" : status;
    }

    private static boolean isPermissionDenied(Exception e){
        return e instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED;
    }
}
