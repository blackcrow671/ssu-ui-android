package com.example.ssuui;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/*
 사진 선택기(Photo Picker)로 고른 사진을 앱 전용 폴더로 복사

 사진 선택기가 준 content:// 주소는 '사진을 고른 화면'에만 잠깐 읽기 권한이 있어서,
 다른 화면(대기열 만들기 3단계)에서 업로드하면 SecurityException으로 앱이 죽는다.
 고른 직후에 앱 폴더로 복사해 두면 그 뒤로는 어느 화면에서든 업로드할 수 있다.

 사용 방법 (사진 고르기 결과 콜백 안에서)
 String copied = PhotoFiles.copyToApp(this, uri);
 if (copied == null) { ... "사진을 불러오지 못했어요" 안내 ... return; }
 draft.photoUris.add(copied);   // 또는 photoUri = copied;
 */
public final class PhotoFiles {

    private static final String TAG = "PhotoFiles";
    private static final String DIR = "picked_photos";

    private PhotoFiles() {}

    // content:// 사진 -> 앱 캐시 폴더의 파일로 복사, file:// 주소 문자열 반환 (실패하면 null)
    @Nullable
    public static String copyToApp(@NonNull Context context, @NonNull Uri source){
        File dir = new File(context.getCacheDir(), DIR);
        if(!dir.exists() && !dir.mkdirs()) return null;
        File target = new File(dir, UUID.randomUUID() + ".jpg");

        try(InputStream in = context.getContentResolver().openInputStream(source);
            OutputStream out = new FileOutputStream(target)){
            if(in == null) return null;
            byte[] buffer = new byte[8192];
            int read;
            while((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        } catch(Exception e){
            Log.e(TAG, "사진 복사 실패", e);
            target.delete();
            return null;
        }
        return Uri.fromFile(target).toString();
    }

    // 대기열을 만든 뒤 복사해 둔 사진들 정리 (선택)
    public static void clear(@NonNull Context context){
        File dir = new File(context.getCacheDir(), DIR);
        File[] files = dir.listFiles();
        if(files == null) return;
        for(File f : files) f.delete();
    }
}
