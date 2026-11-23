package com.example.ssuui.map;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentManager;

import com.example.ssuui.R;
import com.example.ssuui.Screens;
import com.google.android.material.appbar.MaterialToolbar;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.CameraPosition;
import com.naver.maps.map.LocationTrackingMode;
import com.naver.maps.map.MapFragment;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.NaverMapOptions;
import com.naver.maps.map.OnMapReadyCallback;
import com.naver.maps.map.UiSettings;
import com.naver.maps.map.util.FusedLocationSource;
import com.naver.maps.map.widget.LocationButtonView;

// 매장 등록 1/3에서 여는 위치 고르기: 지도를 움직여 가운데 핀을 매장 위치에 맞춘다
public class LocationPickActivity extends AppCompatActivity implements OnMapReadyCallback {

    public static final String EXTRA_LAT = "com.example.ssuui.map.extra.LAT";
    public static final String EXTRA_LNG = "com.example.ssuui.map.extra.LNG";

    private static final LatLng CAMPUS = new LatLng(37.4963, 126.9575);
    private static final double ZOOM = 17;
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1001;

    @Nullable private LatLng start;
    @Nullable private NaverMap naverMap;
    private FusedLocationSource locationSource;

    @NonNull
    public static Intent newIntent(@NonNull Context context, @Nullable Double lat, @Nullable Double lng) {
        Intent intent = new Intent(context, LocationPickActivity.class);
        if (lat != null && lng != null) {
            intent.putExtra(EXTRA_LAT, lat.doubleValue()).putExtra(EXTRA_LNG, lng.doubleValue());
        }
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Screens.setContentView(this, R.layout.activity_location_pick);

        MaterialToolbar toolbar = findViewById(R.id.pick_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        Intent intent = getIntent();
        if (intent.hasExtra(EXTRA_LAT) && intent.hasExtra(EXTRA_LNG)) {
            start = new LatLng(intent.getDoubleExtra(EXTRA_LAT, 0), intent.getDoubleExtra(EXTRA_LNG, 0));
        }

        locationSource = new FusedLocationSource(this, LOCATION_PERMISSION_REQUEST_CODE);
        findViewById(R.id.pick_confirm).setOnClickListener(v -> confirm());
        attachMap();
    }

    private void attachMap() {
        FragmentManager fm = getSupportFragmentManager();
        MapFragment mapFragment = (MapFragment) fm.findFragmentById(R.id.pick_map_container);
        if (mapFragment == null) {
            NaverMapOptions options = new NaverMapOptions()
                    .camera(new CameraPosition(start != null ? start : CAMPUS, ZOOM))
                    .zoomControlEnabled(false);
            mapFragment = MapFragment.newInstance(options);
            fm.beginTransaction().add(R.id.pick_map_container, mapFragment).commit();
        }
        mapFragment.getMapAsync(this);
    }

    @Override
    public void onMapReady(@NonNull NaverMap map) {
        naverMap = map;

        UiSettings ui = map.getUiSettings();
        ui.setZoomControlEnabled(false);
        ui.setScaleBarEnabled(false);
        ui.setTiltGesturesEnabled(false);
        ui.setRotateGesturesEnabled(false);
        ui.setLocationButtonEnabled(false);

        LocationButtonView locationButton = findViewById(R.id.pick_location_button);
        locationButton.setMap(map);

        // 처음 고를 때는 지금 내 위치로 옮겨 둔다 (부스 앞에서 등록하면 바로 정하면 됨)
        map.setLocationSource(locationSource);
        map.setLocationTrackingMode(start == null ? LocationTrackingMode.Follow : LocationTrackingMode.NoFollow);
    }

    private void confirm() {
        if (naverMap == null) return;
        LatLng target = naverMap.getCameraPosition().target;
        setResult(RESULT_OK, new Intent()
                .putExtra(EXTRA_LAT, target.latitude)
                .putExtra(EXTRA_LNG, target.longitude));
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        if (locationSource.onRequestPermissionsResult(requestCode, permissions, grantResults)) {
            if (!locationSource.isActivated() && naverMap != null) {
                naverMap.setLocationTrackingMode(LocationTrackingMode.None);
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
}
