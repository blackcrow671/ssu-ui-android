package com.example.ssuui.map;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.PointF;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.ssuui.MaeumActivity;
import com.example.ssuui.R;
import com.example.ssuui.customer.QueueJoinActivity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.chip.Chip;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.CameraPosition;
import com.naver.maps.map.LocationTrackingMode;
import com.naver.maps.map.MapFragment;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.NaverMapOptions;
import com.naver.maps.map.OnMapReadyCallback;
import com.naver.maps.map.UiSettings;
import com.naver.maps.map.overlay.Marker;
import com.naver.maps.map.util.FusedLocationSource;
import com.naver.maps.map.widget.LocationButtonView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;


public class MapActivity extends MaeumActivity implements OnMapReadyCallback {

    private static final LatLng CAMPUS = new LatLng(37.4963, 126.9575); // 숭실대
    // true: 내 위치를 숭실대로 고정 (에뮬레이터 시연용). 실제 GPS는 false
    private static final boolean USE_DEMO_LOCATION = false;
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1000;
    // true: 서버 대신 테스트 매장 6곳 (Firestore 없이 화면만 볼 때)
    private static final boolean USE_TEST_STORES = false;
    private static final String TAG = "MapActivity";
    private static final double START_ZOOM = 15.5;
    private static final int SHEET_PEEK_DP = 340; // 접힌 시트 높이: 제목 + 목록 3줄 정도 (activity_map.xml과 같은 값)
    private static final float WALK_METERS_PER_MINUTE = 67f; // 시속 약 4km
    private static final float MIN_MOVE_TO_REFRESH_METERS = 30f;
    private static final int WALK_FILTER_MINUTES = 10; // 「도보 10분」 칩
    private static final Uri SCHOOL_HOMEPAGE = Uri.parse("https://ssu.ac.kr/");

    private View root;
    private View topPanel;
    private View sheet;
    private TextView countView;
    private TextView emptyView;
    private RecyclerView storeList;
    private View locationButtonHolder;
    private int listBasePaddingBottom;
    private Chip sortWaitChip;
    private Chip walkChip;
    private Chip boothChip;

    private BottomSheetBehavior<View> sheetBehavior;
    private StoreListAdapter adapter;
    private MarkerIconFactory iconFactory;
    @Nullable private NaverMap naverMap;
    @Nullable private FusedLocationSource fusedLocationSource;

    private final List<MapStore> allStores = new ArrayList<>();
    private final List<StoreListAdapter.Row> visibleRows = new ArrayList<>();
    private final List<Marker> markers = new ArrayList<>();
    @Nullable private ListenerRegistration storesListener;
    @Nullable private Marker adMarker;
    private final float[] distanceMeters = new float[1];

    private double myLat = CAMPUS.latitude;
    private double myLng = CAMPUS.longitude;
    private boolean hasLocationFix = false;
    @Nullable private String bestId;
    private boolean showAd;
    @StringRes private int noStoresText; // 첫 응답 전에는 빈 상태를 표시하지 않는다

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow()); // MainActivity와 같은 방식: 지도가 상태 표시줄 뒤까지
        setContentView(R.layout.activity_map);

        root = findViewById(R.id.map_root);
        topPanel = findViewById(R.id.map_top_panel);
        sheet = findViewById(R.id.map_bottom_sheet);
        countView = findViewById(R.id.map_store_count);
        emptyView = findViewById(R.id.map_empty);
        storeList = findViewById(R.id.map_store_list);
        locationButtonHolder = findViewById(R.id.map_location_button_holder);

        MaterialToolbar toolbar = findViewById(R.id.map_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        setUpList();
        setUpChips();
        setUpBottomSheet();
        setUpInsets();

        iconFactory = new MarkerIconFactory(this);
        if (!USE_DEMO_LOCATION) {
            fusedLocationSource = new FusedLocationSource(this, LOCATION_PERMISSION_REQUEST_CODE);
        }
        attachMap();
    }

    // 다른 화면에 갔다 와도 다시 실시간으로 받도록 화면이 보일 때마다 붙이고, 안 보이면 뗀다
    @Override
    protected void onStart() {
        super.onStart();
        listenStores();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (storesListener != null) {
            storesListener.remove();
            storesListener = null;
        }
    }

    // ───────────────────────────── 화면 준비 ─────────────────────────────

    private void setUpList() {
        adapter = new StoreListAdapter(row -> openStore(row.store), this::openAd);
        storeList.setLayoutManager(new LinearLayoutManager(this));
        storeList.setAdapter(adapter);
        listBasePaddingBottom = storeList.getPaddingBottom();
    }

    // 칩은 각각 따로 켜고 끈다 (대기 적은 순 = 정렬, 도보 10분·축제 부스 = 걸러내기)
    private void setUpChips() {
        sortWaitChip = findViewById(R.id.map_chip_sort_wait);
        walkChip = findViewById(R.id.map_chip_walk);
        boothChip = findViewById(R.id.map_chip_booth);
        sortWaitChip.setOnCheckedChangeListener((chip, checked) -> submitSortedRows());
        walkChip.setOnCheckedChangeListener((chip, checked) -> refresh());
        boothChip.setOnCheckedChangeListener((chip, checked) -> refresh());
    }

    private void setUpBottomSheet() {
        sheetBehavior = BottomSheetBehavior.from(sheet);
        sheetBehavior.setHideable(false);
        sheetBehavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
        sheetBehavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override
            public void onStateChanged(@NonNull View bottomSheet, int newState) {
                updateMapPadding();
            }

            @Override
            public void onSlide(@NonNull View bottomSheet, float slideOffset) {
                updateMapPadding();
                // 시트를 끝까지 올리면 현위치 버튼이 칩과 겹쳐서 숨긴다
                locationButtonHolder.setVisibility(slideOffset > 0.5f ? View.INVISIBLE : View.VISIBLE);
            }
        });
        root.addOnLayoutChangeListener((v, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight, oldBottom) -> root.post(this::fitSheetToScreen));
    }


    private void fitSheetToScreen() {
        int rootHeight = root.getHeight();
        if (rootHeight == 0) return;

        int peek = Math.min(dp(SHEET_PEEK_DP), rootHeight / 2);
        if (sheetBehavior.getPeekHeight() != peek) {
            sheetBehavior.setPeekHeight(peek);
        }

        int sheetHeight = rootHeight - topPanel.getBottom();
        ViewGroup.LayoutParams params = sheet.getLayoutParams();
        if (sheetHeight > 0 && params.height != sheetHeight) {
            params.height = sheetHeight;
            sheet.setLayoutParams(params);
        }
        updateMapPadding();
    }

    /** 상태 표시줄·내비게이션 바 높이만큼 상단 바와 목록 끝에 여백을 준다. */
    private void setUpInsets() {
        View titleBar = findViewById(R.id.map_title_bar);
        ViewCompat.setOnApplyWindowInsetsListener(topPanel, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            titleBar.setPadding(bars.left, bars.top, bars.right, 0);
            storeList.setPadding(storeList.getPaddingLeft(), storeList.getPaddingTop(),
                    storeList.getPaddingRight(), listBasePaddingBottom + bars.bottom);
            return insets;
        });
    }

    // ───────────────────────────── 지도 ─────────────────────────────

    private void attachMap() {
        FragmentManager fm = getSupportFragmentManager();
        MapFragment mapFragment = (MapFragment) fm.findFragmentById(R.id.map_container);
        if (mapFragment == null) {
            NaverMapOptions options = new NaverMapOptions()
                    .camera(new CameraPosition(CAMPUS, START_ZOOM))
                    .zoomControlEnabled(false);
            mapFragment = MapFragment.newInstance(options);
            fm.beginTransaction().add(R.id.map_container, mapFragment).commit();
        }
        mapFragment.getMapAsync(this);
    }

    @Override
    public void onMapReady(@NonNull NaverMap map) {
        naverMap = map;

        UiSettings ui = map.getUiSettings();
        ui.setZoomControlEnabled(false);
        ui.setScaleBarEnabled(false);
        ui.setCompassEnabled(false);
        ui.setTiltGesturesEnabled(false);
        ui.setRotateGesturesEnabled(false);
        ui.setLocationButtonEnabled(false);

        LocationButtonView locationButton = findViewById(R.id.map_location_button);
        locationButton.setMap(map);

        map.addOnLocationChangeListener(this::onMyLocationChanged);
        map.setLocationSource(USE_DEMO_LOCATION ? new DemoLocationSource(CAMPUS) : fusedLocationSource);
        map.setLocationTrackingMode(LocationTrackingMode.Follow);

        updateMapPadding();
        renderMarkers();
    }


    private void updateMapPadding() {
        if (naverMap == null || root.getHeight() == 0) return;
        int top = topPanel.getBottom();
        int bottom = Math.max(0, root.getHeight() - sheet.getTop());
        naverMap.setContentPadding(0, top, 0, bottom);
        naverMap.getUiSettings().setLogoMargin(dp(12), 0, 0, bottom + dp(8));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        // 네이버 지도 가이드 방식: 권한 결과를 FusedLocationSource에 먼저 넘긴다
        if (fusedLocationSource != null
                && fusedLocationSource.onRequestPermissionsResult(requestCode, permissions, grantResults)) {
            if (!fusedLocationSource.isActivated() && naverMap != null) {
                naverMap.setLocationTrackingMode(LocationTrackingMode.None);
                Toast.makeText(this, R.string.map_location_denied, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private void onMyLocationChanged(@NonNull Location location) {
        if (hasLocationFix) {
            Location.distanceBetween(myLat, myLng, location.getLatitude(), location.getLongitude(), distanceMeters);
            if (distanceMeters[0] < MIN_MOVE_TO_REFRESH_METERS) return;
        }
        hasLocationFix = true;
        myLat = location.getLatitude();
        myLng = location.getLongitude();
        refresh();
    }

    private void renderMarkers() {
        if (naverMap == null) return;

        for (Marker marker : markers) {
            marker.setMap(null);
        }
        markers.clear();

        for (StoreListAdapter.Row row : visibleRows) {
            MapStore store = row.store;
            MarkerIconFactory.Style style = styleOf(store);

            Marker marker = new Marker(new LatLng(store.getLat(), store.getLng()));
            marker.setIcon(iconFactory.create(markerLabel(store), style));
            marker.setZIndex(style == MarkerIconFactory.Style.BEST ? 2
                    : style == MarkerIconFactory.Style.PAUSED ? 0 : 1);
            marker.setOnClickListener(overlay -> {
                openStore(store);
                return true;
            });
            marker.setMap(naverMap);
            markers.add(marker);
        }

        if (showAd && adMarker == null) {
            adMarker = new Marker(CAMPUS);
            // 같은 좌표의 매장 마커는 핀 위에, 광고는 핀 아래에 표시한다.
            adMarker.setAnchor(new PointF(0.5f, 0f));
            adMarker.setIcon(iconFactory.create(getString(R.string.map_ad_marker), MarkerIconFactory.Style.AD));
            adMarker.setZIndex(-1);
            adMarker.setOnClickListener(overlay -> {
                openAd();
                return true;
            });
            adMarker.setMap(naverMap);
        } else if (!showAd && adMarker != null) {
            adMarker.setMap(null);
            adMarker = null;
        }
    }

    @NonNull
    private MarkerIconFactory.Style styleOf(@NonNull MapStore store) {
        if (!store.acceptsQueue()) return MarkerIconFactory.Style.PAUSED;
        if (store.getId().equals(bestId)) return MarkerIconFactory.Style.BEST;
        return MarkerIconFactory.Style.NORMAL;
    }

    @NonNull
    private String markerLabel(@NonNull MapStore store) {
        return store.acceptsQueue()
                ? getString(R.string.map_marker_waiting, store.getName(), store.getWaitingCount())
                : getString(R.string.map_marker_paused, store.getName());
    }

    // ───────────────────────────── 데이터 → 화면 ─────────────────────────────

    // stores 컬렉션을 실시간으로 받는다. 대기 팀 수가 바뀌면 마커와 목록이 바로 다시 그려진다
    private void listenStores() {
        if (USE_TEST_STORES) {
            showStores(DummyStores.load(), R.string.map_empty);
            return;
        }
        if (storesListener != null) return;
        storesListener = FirebaseFirestore.getInstance().collection("stores")
                .whereIn("status", Arrays.asList(MapStore.STATUS_OPEN, MapStore.STATUS_PAUSED))
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null || snapshot == null) {
                        Log.w(TAG, "매장 목록을 불러오지 못함", error);
                        showStores(Collections.emptyList(), R.string.map_load_error);
                        return;
                    }
                    List<MapStore> stores = new ArrayList<>();
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        // 위치를 안 넣은 매장(위치 입력 전에 만든 매장)은 지도에 찍을 수 없어서 뺀다
                        if (doc.getDouble("lat") == null || doc.getDouble("lng") == null) continue;
                        MapStore store = doc.toObject(MapStore.class);
                        if (store == null) continue;
                        store.setId(doc.getId());
                        stores.add(store);
                    }
                    showStores(stores, R.string.map_empty);
                });
    }

    // 마커나 목록 줄을 누르면 그 매장의 대기 등록 화면(C3)으로
    private void openStore(@NonNull MapStore store) {
        startActivity(QueueJoinActivity.newIntent(this, store.getId()));
    }

    // 광고 마커·배너를 누르면 학교 홈페이지로
    private void openAd() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, SCHOOL_HOMEPAGE));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.map_ad_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void showStores(@NonNull List<MapStore> stores, @StringRes int noStoresText) {
        this.noStoresText = noStoresText;
        allStores.clear();
        showAd = false;
        for (MapStore store : stores) {
            if (store.hiddenOnMap()) continue;
            allStores.add(store);
            if ("free".equals(store.getPlan())) showAd = true;
        }
        refresh();
    }

    private void refresh() {
        if (noStoresText == 0) return;
        boolean boothsOnly = boothChip.isChecked();
        boolean withinTenMinutes = walkChip.isChecked();
        visibleRows.clear();
        for (MapStore store : allStores) {
            if (boothsOnly && !store.isBooth()) continue;
            int walkMinutes = walkMinutesTo(store);
            if (withinTenMinutes && walkMinutes > WALK_FILTER_MINUTES) continue;
            visibleRows.add(new StoreListAdapter.Row(store, walkMinutes));
        }
        submitSortedRows();
        bestId = findBestId(visibleRows);

        countView.setText(getString(R.string.map_store_count, visibleRows.size()));
        emptyView.setText(allStores.isEmpty() ? noStoresText : R.string.map_empty_filtered);
        emptyView.setVisibility(visibleRows.isEmpty() ? View.VISIBLE : View.GONE);
        renderMarkers();
    }

    private void submitSortedRows() {
        visibleRows.sort(sortWaitChip.isChecked() ? MapActivity::compareRows : MapActivity::compareRowsByWalk);
        adapter.submit(visibleRows, showAd);
    }

    // 접수중단은 맨 아래, 나머지는 대기 적은 순 → 가까운 순
    private static int compareRows(@NonNull StoreListAdapter.Row a, @NonNull StoreListAdapter.Row b) {
        if (a.store.acceptsQueue() != b.store.acceptsQueue()) {
            return a.store.acceptsQueue() ? -1 : 1;
        }
        int byTeams = Integer.compare(a.store.getWaitingCount(), b.store.getWaitingCount());
        return byTeams != 0 ? byTeams : Integer.compare(a.walkMinutes, b.walkMinutes);
    }

    // 「대기 적은 순」을 끄면: 접수중단은 맨 아래, 나머지는 가까운 순 → 대기 적은 순
    private static int compareRowsByWalk(@NonNull StoreListAdapter.Row a, @NonNull StoreListAdapter.Row b) {
        if (a.store.acceptsQueue() != b.store.acceptsQueue()) {
            return a.store.acceptsQueue() ? -1 : 1;
        }
        int byWalk = Integer.compare(a.walkMinutes, b.walkMinutes);
        return byWalk != 0 ? byWalk : Integer.compare(a.store.getWaitingCount(), b.store.getWaitingCount());
    }

    @Nullable
    private static String findBestId(@NonNull List<StoreListAdapter.Row> rows) {
        StoreListAdapter.Row best = null;
        for (StoreListAdapter.Row row : rows) {
            if (!row.store.acceptsQueue()) continue;
            if (best == null
                    || row.store.getWaitingCount() < best.store.getWaitingCount()
                    || (row.store.getWaitingCount() == best.store.getWaitingCount()
                        && row.walkMinutes < best.walkMinutes)) {
                best = row;
            }
        }
        return best == null ? null : best.store.getId();
    }

    private int walkMinutesTo(@NonNull MapStore store) {
        Location.distanceBetween(myLat, myLng, store.getLat(), store.getLng(), distanceMeters);
        return Math.max(1, Math.round(distanceMeters[0] / WALK_METERS_PER_MINUTE));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}