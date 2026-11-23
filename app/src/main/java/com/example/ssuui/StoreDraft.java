package com.example.ssuui;

import android.view.Menu;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/*
 사용 방법
 StoreDraft sd = new StoreDraft();

 sd.name = "~식당";
 sd.intro = "~~ 입니다.";
 ...
 sd.menus.add(new StoreDraft.Menu(메뉴이름, 가격, 사진uri, 대표 메뉴 유무))
 ...

 필드 기본값 전부 설정하기.
 */

// 대기열 만들기 단계 화면(Activity)끼리 Intent 로 주고받으려고 Serializable
public class StoreDraft implements Serializable {

    // 매장 정보
    public String name;
    public String intro;
    public List<String> photoUris = new ArrayList<>();

    // 매장 위치 (지도에서 고름)
    public Double lat;
    public Double lng;
    public boolean booth;          // 축제 부스이면 true
    public String locationNote;    // 예: 학생회관 앞 3번 부스

    // 메뉴 등록
    public List<Menu> menus = new ArrayList<>();

    // 운영 설정
    public int minutesPerTeam;
    public int maxTeams;
    public int entryLimitMinutes;
    public String notice;

    public static class Menu implements Serializable {
        public String name;
        public Integer price;
        public String photoUri;
        public boolean representative;

        public Menu() {}

        public Menu(String name, Integer price, String photoUri, boolean representative){
            this.name = name;
            this.price = price;
            this.photoUri = photoUri;
            this.representative = representative;
        }
    }
}
