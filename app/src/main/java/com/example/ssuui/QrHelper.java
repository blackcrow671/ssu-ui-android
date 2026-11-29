package com.example.ssuui;

import androidx.annotation.Nullable;

/*
 QR 내용 형식을 한 곳에서 관리 (O3 만들기, C2 읽기 모두 이 클래스만 사용)

 O3 QR 인쇄:  String content = QrHelper.makeQrContent(storeId);
              → ZXing으로 content를 QR 그림으로 그리기

 C2 QR 스캔:  String storeId = QrHelper.parseStoreId(스캔한문자열);
              → null이면 "마음대기 QR이 아니에요" 안내, 아니면 C3로 storeId 전달
 */
public class QrHelper {

    private static final String PREFIX = "maeumdaegi://store/";

    // storeId -> QR에 넣을 문자열
    public static String makeQrContent(String storeId){
        return PREFIX + storeId;
    }

    // 스캔한 문자열 -> storeId (마음대기 QR이 아니면 null)
    @Nullable
    public static String parseStoreId(@Nullable String scanned){
        if(scanned == null) return null;
        String s = scanned.trim();
        if(!s.startsWith(PREFIX)) return null;
        String id = s.substring(PREFIX.length());
        // Firestore 자동 ID는 영문·숫자 20자
        if(!id.matches("[A-Za-z0-9]{1,40}")) return null;
        return id;
    }
}
