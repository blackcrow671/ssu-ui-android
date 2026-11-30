package com.example.ssuui;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.FirebaseException;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.AdditionalUserInfo;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/*
 사용 방법

 1. 인증번호 발송 (회원가입, 아이디 찾기, 비밀번호 찾기 공통)
 AuthManager.getInstance().sendCode(this, 폰넘버, new AuthManager.CodeCallback() {
    public void onCodeSent() { ... 인증번호 입력칸 보여 주기 ... }
    public void onAutoVerified(String smsCode) { ... 자동 인증됨, smsCode가 있으면 입력칸에 채우기 ... }
    public void onFailure(String message) { ... 실패 시 처리( 토스트 등 ) ... }
 });
 '인증번호 다시 받기' 버튼은 sendCode 대신 resendCode (사용법 같음)

 2. 회원가입
 AuthManager.getInstance().signUp(아이디, 패스워드, 폰넘버, 인증번호, new AuthManager.AuthCallback() {
    public void onSuccess(FirebaseUser user) { ... 성공 시 처리( O2 화면으로 이동 등 ) ... }
    public void onFailure(String message) { ... 실패 시 처리( 토스트 등 ) ... }
 });

 3. 아이디 찾기 (sendCode로 인증번호 받은 뒤)
 AuthManager.getInstance().findId(인증번호, new AuthManager.IdCallback() {
    public void onSuccess(String loginId) { ... 찾은 아이디 보여 주기 ... }
    public void onFailure(String message) { ... 실패 시 처리( 토스트 등 ) ... }
 });

 4. 비밀번호 찾기 (sendCode로 인증번호 받은 뒤)
 AuthManager.getInstance().resetPassword(아이디, 인증번호, 새패스워드, new AuthManager.AuthCallback() {
    public void onSuccess(FirebaseUser user) { ... 로그인 화면으로 이동 ... }
    public void onFailure(String message) { ... 실패 시 처리( 토스트 등 ) ... }
 });

 */

public class AuthManager {

    // 로그인, 회원가입, 비밀번호 재설정 결과
    public interface AuthCallback{
        void onSuccess(FirebaseUser user);
        void onFailure(String message);
    }

    // 인증번호 발송 결과
    public interface CodeCallback{
        void onCodeSent();                              // 문자 발송됨
        void onAutoVerified(@Nullable String smsCode);  // 기기가 문자를 자동으로 읽어 인증 완료됨
        void onFailure(String message);
    }

    // 아이디 찾기 결과
    public interface IdCallback{
        void onSuccess(String loginId);
        void onFailure(String message);
    }

    private static AuthManager instance;

    private final FirebaseAuth mAuth = FirebaseAuth.getInstance();
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    // 문자 인증 진행 상태 (가장 최근에 sendCode 한 것 기준)
    private String verificationId;                          // 인증번호 확인에 필요한 ID
    private PhoneAuthProvider.ForceResendingToken resendToken; // 다시 보내기용
    private PhoneAuthCredential autoCredential;             // 자동 인증 결과
    private String codeSentPhone;                           // 인증번호를 보낸 번호 (숫자만)

    private AuthManager() {
        mAuth.setLanguageCode("ko");    // 인증 문자를 한국어로
    }

    public static synchronized AuthManager getInstance() {
        if (instance == null) instance = new AuthManager();
        return instance;
    }

    // 인증번호 발송
    public void sendCode(Activity activity, String phone, CodeCallback callback){
        sendCodeInternal(activity, phone, false, callback);
    }

    // 인증번호 다시 발송
    public void resendCode(Activity activity, String phone, CodeCallback callback){
        sendCodeInternal(activity, phone, true, callback);
    }

    private void sendCodeInternal(Activity activity, String phone, boolean resend, CodeCallback callback){
        if(!isValidPhone(phone)){
            callback.onFailure("휴대전화 번호를 확인해 주세요.");
            return;
        }
        String digits = digitsOnly(phone);

        // 다른 번호로 새로 보내면 이전 인증 상태는 버림
        if(!digits.equals(codeSentPhone)) clearPhoneState();
        autoCredential = null;

        PhoneAuthOptions.Builder builder = PhoneAuthOptions.newBuilder(mAuth)
                .setPhoneNumber(toE164(digits))
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)      // reCAPTCHA 확인 화면이 필요할 때 사용
                .setCallbacks(new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    @Override
                    public void onCodeSent(@NonNull String id,
                                           @NonNull PhoneAuthProvider.ForceResendingToken token) {
                        verificationId = id;
                        resendToken = token;
                        codeSentPhone = digits;
                        callback.onCodeSent();
                    }

                    @Override
                    public void onVerificationCompleted(@NonNull PhoneAuthCredential credential) {
                        autoCredential = credential;
                        codeSentPhone = digits;
                        callback.onAutoVerified(credential.getSmsCode());
                    }

                    @Override
                    public void onVerificationFailed(@NonNull FirebaseException e) {
                        if (e instanceof FirebaseAuthInvalidCredentialsException)
                            callback.onFailure("휴대전화 번호를 확인해 주세요.");
                        else
                            callback.onFailure(toMessage(e));
                    }
                });

        if(resend && resendToken != null) builder.setForceResendingToken(resendToken);
        PhoneAuthProvider.verifyPhoneNumber(builder.build());
    }

    // 입력한 인증번호(또는 자동 인증 결과)로 전화번호 인증서 생성, 문제가 있으면 null 반환 + errorOut[0]에 오류 문구
    private PhoneAuthCredential buildPhoneCredential(String phone, String code, String[] errorOut){
        if(codeSentPhone == null){
            errorOut[0] = "인증번호를 먼저 받아 주세요.";
            return null;
        }
        if(phone != null && !digitsOnly(phone).equals(codeSentPhone)){
            errorOut[0] = "번호가 바뀌었어요. 인증번호를 다시 받아 주세요.";
            return null;
        }
        if(autoCredential != null) return autoCredential;
        if(verificationId == null){
            errorOut[0] = "인증번호를 먼저 받아 주세요.";
            return null;
        }
        if(code == null || !code.trim().matches("[0-9]{6}")){
            errorOut[0] = "인증번호 6자리를 입력해 주세요.";
            return null;
        }
        return PhoneAuthProvider.getCredential(verificationId, code.trim());
    }

    // 회원가입 : 계정 생성 -> 전화번호 연결 -> Firestore 저장, 중간에 실패하면 만든 계정 삭제
    public void signUp(String id, String password, String phone, String code, AuthCallback callback){
        String error = validataSignUp(id, password, phone);
        if(error != null){
            callback.onFailure(error);
            return;
        }
        String[] credError = new String[1];
        PhoneAuthCredential phoneCredential = buildPhoneCredential(phone, code, credError);
        if(phoneCredential == null){
            callback.onFailure(credError[0]);
            return;
        }

        mAuth.createUserWithEmailAndPassword(toEmail(id), password)
                .addOnSuccessListener(result -> {
                    FirebaseUser user = result.getUser();
                    linkPhone(user, phoneCredential, id, phone, callback);
                })
                .addOnFailureListener(e -> callback.onFailure(toMessage(e)));
    }

    // 계정에 전화번호 연결 (나중에 이 번호로 문자 인증하면 같은 계정으로 로그인됨)
    private void linkPhone(FirebaseUser user, PhoneAuthCredential phoneCredential,
                           String id, String phone, AuthCallback callback){
        user.linkWithCredential(phoneCredential)
                .addOnSuccessListener(result -> saveUserDoc(user, id, phone, callback))
                .addOnFailureListener(e -> {
                    user.delete();  // 아이디만 만들어진 계정 정리
                    if (e instanceof FirebaseAuthUserCollisionException)
                        callback.onFailure("이미 다른 계정에 등록된 번호예요.");
                    else
                        callback.onFailure(toCodeMessage(e));
                });
    }

    // Firestore로 회원 정보 저장
    private void saveUserDoc(FirebaseUser user, String id, String phone, AuthCallback callback){
        Map<String, Object> data = new HashMap<>();
        data.put("loginId", normalizeId(id));
        data.put("phone", digitsOnly(phone));
        data.put("storeId", null);
        data.put("createdAt", FieldValue.serverTimestamp());

        db.collection("users").document(user.getUid())
                .set(data)
                .addOnSuccessListener(unused -> {
                    clearPhoneState();
                    callback.onSuccess(user);
                })
                .addOnFailureListener(e -> {
                    user.delete();
                    callback.onFailure("가입 정보를 저장하지 못했어요. 다시 시도해 주세요");
                });
    }

    // 아이디 찾기 : 문자 인증으로 연결된 계정에 로그인 -> 아이디 읽기 -> 로그아웃
    public void findId(String code, IdCallback callback){
        String[] credError = new String[1];
        PhoneAuthCredential credential = buildPhoneCredential(null, code, credError);
        if(credential == null){
            callback.onFailure(credError[0]);
            return;
        }

        signInWithLinkedPhone(credential, new AuthCallback() {
            @Override
            public void onSuccess(FirebaseUser user) {
                db.collection("users").document(user.getUid()).get()
                        .addOnSuccessListener(snap -> {
                            String loginId = snap.getString("loginId");
                            mAuth.signOut();
                            clearPhoneState();
                            if(loginId == null) callback.onFailure("가입된 계정이 없어요.");
                            else callback.onSuccess(loginId);
                        })
                        .addOnFailureListener(e -> {
                            mAuth.signOut();
                            callback.onFailure("계정 정보를 불러오지 못했어요.");
                        });
            }

            @Override
            public void onFailure(String message) {
                callback.onFailure(message);
            }
        });
    }

    // 비밀번호 찾기 : 문자 인증으로 로그인 -> 아이디 일치 확인 -> 새 비밀번호로 변경 -> 로그아웃
    public void resetPassword(String id, String code, String newPassword, AuthCallback callback){
        if(isEmpty(id)){
            callback.onFailure("아이디를 입력해 주세요.");
            return;
        }
        if(isEmpty(newPassword) || newPassword.length() < 6){
            callback.onFailure("비밀번호는 6자 이상으로 입력해 주세요.");
            return;
        }
        String[] credError = new String[1];
        PhoneAuthCredential credential = buildPhoneCredential(null, code, credError);
        if(credential == null){
            callback.onFailure(credError[0]);
            return;
        }

        signInWithLinkedPhone(credential, new AuthCallback() {
            @Override
            public void onSuccess(FirebaseUser user) {
                db.collection("users").document(user.getUid()).get()
                        .addOnSuccessListener(snap -> {
                            String loginId = snap.getString("loginId");
                            if(loginId == null || !loginId.equals(normalizeId(id))){
                                mAuth.signOut();
                                callback.onFailure("아이디와 전화번호가 일치하지 않아요.");
                                return;
                            }
                            // 방금 문자 인증으로 로그인했으므로 비밀번호 변경 가능
                            user.updatePassword(newPassword)
                                    .addOnSuccessListener(unused -> {
                                        mAuth.signOut();
                                        clearPhoneState();
                                        callback.onSuccess(user);
                                    })
                                    .addOnFailureListener(e -> {
                                        mAuth.signOut();
                                        callback.onFailure("비밀번호를 바꾸지 못했어요. 다시 시도해 주세요.");
                                    });
                        })
                        .addOnFailureListener(e -> {
                            mAuth.signOut();
                            callback.onFailure("계정 정보를 불러오지 못했어요.");
                        });
            }

            @Override
            public void onFailure(String message) {
                callback.onFailure(message);
            }
        });
    }

    // 전화번호로 로그인, 연결된 계정이 없으면 Firebase가 새 계정을 만들어 버리므로 바로 삭제 후 실패 처리
    private void signInWithLinkedPhone(PhoneAuthCredential credential, AuthCallback callback){
        mAuth.signInWithCredential(credential)
                .addOnSuccessListener(result -> {
                    FirebaseUser user = result.getUser();
                    AdditionalUserInfo info = result.getAdditionalUserInfo();
                    if(info != null && info.isNewUser()){
                        user.delete();
                        clearPhoneState();
                        callback.onFailure("이 번호로 가입된 계정이 없어요.");
                        return;
                    }
                    callback.onSuccess(user);
                })
                .addOnFailureListener(e -> callback.onFailure(toCodeMessage(e)));
    }

    // 로그인
    public void signIn(String id, String password, AuthCallback callback){
        if(isEmpty(id) || isEmpty(password)){
            callback.onFailure("아이디와 비밀번호를 입력해 주세요");
            return;
        }
        mAuth.signInWithEmailAndPassword(toEmail(id), password)
                .addOnSuccessListener(result -> callback.onSuccess(result.getUser()))
                .addOnFailureListener(e -> callback.onFailure(toMessage(e)));
    }

    // 로그아웃
    public void signOut(){
        mAuth.signOut();
    }

    // 현재 Firebase 상의 유저 정보 가져오기
    public FirebaseUser getCurrentUser(){
        return mAuth.getCurrentUser();
    }

    // 현재 관리자로 로그인 중인지 상태 반환 (손님 익명 계정은 로그아웃 상태로 취급)
    public boolean isLoggedIn(){
        FirebaseUser user = mAuth.getCurrentUser();
        return user != null && !user.isAnonymous();
    }

    // 문자 인증 상태 초기화
    private void clearPhoneState(){
        verificationId = null;
        resendToken = null;
        autoCredential = null;
        codeSentPhone = null;
    }

    // id 일반화
    private String normalizeId(String id){
        return id.trim().toLowerCase();
    }

    // id -> 임의의 email 형식으로 변환
    private String toEmail(String id){
        return normalizeId(id) + "@maeumdaegi.app";
    }

    // 전화번호에서 숫자만 남기기 (010-1234-5678 -> 01012345678)
    private String digitsOnly(String phone){
        return phone == null ? "" : phone.replaceAll("[^0-9]", "");
    }

    private boolean isValidPhone(String phone){
        return digitsOnly(phone).matches("01[0-9]{8,9}");
    }

    // 01012345678 -> +821012345678 (Firebase는 국제 형식만 받음)
    private String toE164(String digits){
        return "+82" + digits.substring(1);
    }

    // id, password, phone 조건 확인
    private String validataSignUp(String id, String password, String phone){
        if (isEmpty(id) || !id.trim().matches("[A-Za-z0-9]{4,12}"))
            return "아이디는 영문, 숫자 4~12자로 입력해 주세요.";
        if (isEmpty(password) || password.length() < 6)
            return "비밀번호는 6자 이상으로 입력해 주세요.";
        if (!isValidPhone(phone))
            return "휴대전화 번호를 확인해 주세요.";
        return null;
    }

    // 회원가입 및 로그인 시 오류 메시지 반환
    private String toMessage(Exception e) {
        android.util.Log.e("AuthManager", "Firebase 오류", e);
        if (e instanceof FirebaseAuthUserCollisionException)
            return "이미 사용 중인 아이디예요.";
        if (e instanceof FirebaseAuthInvalidCredentialsException
                || e instanceof FirebaseAuthInvalidUserException)
            return "아이디 또는 비밀번호가 올바르지 않아요.";
        if (e instanceof FirebaseNetworkException)
            return "인터넷 연결을 확인해 주세요.";
        if (e instanceof FirebaseTooManyRequestsException)
            return "요청이 너무 많아요. 잠시 후 다시 시도해 주세요.";
        return "오류가 발생했어요. 잠시 후 다시 시도해 주세요.";
    }

    // 인증번호 확인 시 오류 메시지 반환
    private String toCodeMessage(Exception e) {
        if (e instanceof FirebaseAuthInvalidCredentialsException)
            return "인증번호가 올바르지 않거나 만료됐어요.";
        if (e instanceof FirebaseNetworkException)
            return "인터넷 연결을 확인해 주세요.";
        if (e instanceof FirebaseTooManyRequestsException)
            return "요청이 너무 많아요. 잠시 후 다시 시도해 주세요.";
        return "인증에 실패했어요. 다시 시도해 주세요.";
    }

    private boolean isEmpty(String s){
        return s == null || s.trim().isEmpty();
    }
}