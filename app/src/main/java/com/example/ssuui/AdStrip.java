package com.example.ssuui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

/**
 * 무료 요금제 매장 화면 맨 아래 광고 띠 (발표 자료 25쪽: C3 대기열 참여 · C4 대기 중 · O4 관리 대시보드 하단 고정 띠).
 * Pro 매장이면 숨긴다. 순서 도달 화면(C5)에는 입장 안내를 가리지 않게 넣지 않는다.
 * 같은 매장에서는 늘 같은 광고가 보이도록 매장 id 로 고르고, 누르면 광고 페이지를 연다.
 *
 * 레이아웃: <include layout="@layout/view_ad_strip" />  (id: ad_strip, 기본은 숨김)
 * 코드:    AdStrip.show(findViewById(R.id.ad_strip), storeId, store.isPro());
 */
public final class AdStrip {

    private enum Ad {
        SSU(R.drawable.img_ad_ssu_strip, R.string.ad_ssu, "https://ssu.ac.kr/"),
        ANDROID_STUDIO(R.drawable.img_ad_android_studio_strip, R.string.ad_android_studio,
                "https://developer.android.com/studio");

        @DrawableRes final int image;
        @StringRes final int title;
        final Uri page;

        Ad(@DrawableRes int image, @StringRes int title, @NonNull String page) {
            this.image = image;
            this.title = title;
            this.page = Uri.parse(page);
        }
    }

    private AdStrip() {
    }

    /** 무료 매장이면 광고 띠를 보이고, Pro 매장이면 숨긴다 */
    public static void show(@NonNull ImageButton strip, @NonNull String storeId, boolean pro) {
        if (pro) {
            strip.setVisibility(View.GONE);
            return;
        }
        Ad ad = Ad.values()[Math.floorMod(storeId.hashCode(), Ad.values().length)];
        Context context = strip.getContext();
        strip.setImageResource(ad.image);
        strip.setContentDescription(context.getString(R.string.ad_strip_description, context.getString(ad.title)));
        strip.setOnClickListener(v -> open(v.getContext(), ad.page));
        strip.setVisibility(View.VISIBLE);
    }

    private static void open(@NonNull Context context, @NonNull Uri page) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, page));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.ad_open_failed, Toast.LENGTH_SHORT).show();
        }
    }
}
