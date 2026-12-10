package com.xiafengguan;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.xiafengguan.WeatherModels.CityOption;
import com.xiafengguan.WeatherModels.DailyForecast;
import com.xiafengguan.WeatherModels.LaborAdvice;
import com.xiafengguan.WeatherModels.WeatherData;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements TtsManager.Callback, LocationListener {

    private static final int REQ_LOCATION = 1001;
    private static final int REQ_LOCATION_ONBOARD = 1101;
    private static final int REQ_NOTIFICATION_ONBOARD = 1102;
    private static final int REQ_OVERLAY_ONBOARD = 1103;
    private static final long GPS_TIMEOUT_MS = 8000L;

    private static class NetStateCallback extends ConnectivityManager.NetworkCallback {
        private final MainActivity host;
        NetStateCallback(MainActivity host) {
            this.host = host;
        }
        @Override
        public void onAvailable(Network network) {
            host.onNetworkStateChanged(true);
        }
        @Override
        public void onLost(Network network) {
            host.onNetworkStateChanged(false);
        }
    }

    private LinearLayout layoutTopHero;
    private TextView tvCity;
    private TextView btnToggleTts;
    private TextView btnRefresh;
    private ImageView btnSettings;
    private TextView tvCurrentTemp;
    private TextView tvWeatherLine;
    private TextView tvLunarDate;
    private LinearLayout layoutExtremeAlert;
    private TextView tvExtremeAlert;
    private LinearLayout layoutStaleBanner;
    private TextView tvStaleText;
    private TextView btnOpenData;
    private LinearLayout layoutForecastList;
    private TextView tvLaborVerdict;
    private TextView tvLaborSummary;
    private LinearLayout layoutPrecautions;
    private LinearLayout layoutTtsBanner;
    private TextView tvTtsBannerText;

    private WeatherRepository repository;
    private TtsManager ttsManager;
    private LocationManager locationManager;
    private ConnectivityManager connectivityManager;
    private NetStateCallback netStateCallback;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private WeatherData currentWeather;
    private LaborAdvice currentAdvice;
    private boolean hasAutoSpoken = false;
    private boolean ttsPausedTemporarily = false; // 默认开启播报，顶部可暂时关闭
    private boolean appliedTtsEnabled = true;     // 设置页“语音播报总开关”的当前值
    private boolean hasShownTtsDialog = false;
    private boolean hasShownExpiredDialog = false;
    private boolean waitingForGps = false;
    private boolean simulatedOffline = false;
    private float appliedFontScale = AppSettings.FONT_LARGE;
    private String appliedApiId = AppSettings.API_TENCENT;
    private String appliedCustomApiUrl = "";
    private int flashStep = 0;
    private boolean weatherFlowStarted = false;
    private String lastExtremeAlertKey = "";
    private long lastExtremeAlertAt = 0L;
    private ExtremeWeatherAlert extremeAlert;

    private final Runnable extremeFlashTask = this::stepExtremeFlash;

    private void stepExtremeFlash() {
        if (isFinishing() || isDestroyed() || layoutExtremeAlert == null) return;
        if (flashStep >= 20) {
            // 闪烁满 5 秒（20 * 250ms）后稳定停留在高对比度红底白字
            layoutExtremeAlert.setBackgroundColor(0xFFC62828);
            tvExtremeAlert.setTextColor(0xFFFFFFFF);
            return;
        }
        if (flashStep % 2 == 0) {
            layoutExtremeAlert.setBackgroundColor(0xFFFFD600);
            tvExtremeAlert.setTextColor(0xFF111111);
        } else {
            layoutExtremeAlert.setBackgroundColor(0xFFC62828);
            tvExtremeAlert.setTextColor(0xFFFFFFFF);
        }
        flashStep++;
        mainHandler.postDelayed(extremeFlashTask, 250L);
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppSettings.wrapContext(newBase));
    }

    private final Runnable gpsTimeoutTask = () -> {
        if (!waitingForGps) return;
        stopGpsListening();
        Location fallbackLoc = getBestLastKnownLocation();
        if (fallbackLoc != null) {
            resolveAndLoadLocation(fallbackLoc.getLatitude(), fallbackLoc.getLongitude());
        } else {
            CityOption fallbackCity = repository.getSavedCity();
            loadWeatherForCity(fallbackCity, true);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appliedFontScale = AppSettings.getFontScale(this);
        appliedApiId = AppSettings.getSelectedApiId(this);
        appliedCustomApiUrl = AppSettings.getCustomApiUrl(this);
        appliedTtsEnabled = AppSettings.isTtsEnabled(this);
        ttsPausedTemporarily = !appliedTtsEnabled; // 总开关关闭时，本次启动不自动播报
        setContentView(R.layout.activity_main);

        bindViews();
        tvLunarDate.setText(LunarCalendarUtil.getTodayLunarDisplay());

        repository = new WeatherRepository(this);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        registerNetworkCallback();
        ttsManager = new TtsManager(this, this);

        // 先根据当前联网状态更新顶部地区是否可切换（断网置灰且禁止切换）
        updateCitySwitchState(isNetworkConnected());

        // 先展示本地多天离线缓存（自动对齐到今天）
        WeatherData cached = repository.loadCachedWeather();
        if (cached != null) {
            renderWeather(cached);
        }

        extremeAlert = new ExtremeWeatherAlert(this);

        // 首次使用：先走权限引导 + 新手提示，完成后再取天气（可在设置-功能测试里关闭）
        if (!AppSettings.isOnboardingDone(this) && AppSettings.isOnboardingEnabled(this)) {
            startOnboarding();
        } else {
            startWeatherFlow();
        }
    }

    /**
     * 首次使用引导：定位 → 通知 → 悬浮窗 → 新手提示。
     * 每一步都可跳过，全部走完后才开始取天气。
     */
    private void startOnboarding() {
        new AlertDialog.Builder(this)
                .setTitle("欢迎使用遐风观")
                .setMessage("先花 10 秒完成 3 项权限设置，天气提醒才能正常显示。\n\n"
                        + "① 定位：显示你所在位置的天气（不授权默认显示荆州石首市）\n"
                        + "② 通知：极端天气时在通知栏提醒\n"
                        + "③ 悬浮窗：极端天气时在屏幕上弹出提醒卡片")
                .setPositiveButton("开始设置", (d, w) -> showOnboardingLocationStep())
                .setNegativeButton("直接进入", (d, w) -> finishOnboarding())
                .setCancelable(false)
                .show();
    }

    private void showOnboardingLocationStep() {
        if (hasLocationPermission()) {
            showOnboardingNotificationStep();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("第 1 步 / 3：定位权限")
                .setMessage("用于自动显示你所在位置的天气。\n不授权也可以手动点左上角切换城市。")
                .setPositiveButton("允许定位", (d, w) -> requestPermissions(new String[] {
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                }, REQ_LOCATION_ONBOARD))
                .setNegativeButton("暂不授权", (d, w) -> showOnboardingNotificationStep())
                .setCancelable(false)
                .show();
    }

    private void showOnboardingNotificationStep() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            showOnboardingOverlayStep();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("第 2 步 / 3：通知权限")
                .setMessage("出现高温、严寒、暴雨、雷暴、大风等极端天气时，在通知栏提醒你。")
                .setPositiveButton("允许通知", (d, w) -> requestPermissions(
                        new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIFICATION_ONBOARD))
                .setNegativeButton("暂不授权", (d, w) -> showOnboardingOverlayStep())
                .setCancelable(false)
                .show();
    }

    private void showOnboardingOverlayStep() {
        if (ExtremeWeatherAlert.canDrawOverlay(this)) {
            showOnboardingTips();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("第 3 步 / 3：悬浮窗权限")
                .setMessage("检测到极端天气时，会在屏幕上方弹出提醒卡片，说明是哪种极端天气，点「我知道了」即可关闭。\n\n"
                        + "在接下来打开的页面里找到「遐风观」，打开「允许显示在其他应用上层」。")
                .setPositiveButton("去开启", (d, w) -> openOverlayPermissionPage())
                .setNegativeButton("暂不开启", (d, w) -> showOnboardingTips())
                .setCancelable(false)
                .show();
    }

    private void openOverlayPermissionPage() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_OVERLAY_ONBOARD);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开悬浮窗设置页，请到系统设置中手动开启", Toast.LENGTH_LONG).show();
            showOnboardingTips();
        }
    }

    /** 新手提示：说明背景色含义、极端天气闪烁、位置切换入口 */
    private void showOnboardingTips() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(6), dp(20), dp(6));

        addTipRow(box, 0xFF2E7D32, "背景色随气温变化：越舒适越接近绿色");
        addTipRow(box, 0xFF1565C0, "越冷越接近蓝色");
        addTipRow(box, 0xFFC62828, "越热越接近红色");
        addTipRow(box, 0xFFFFB300, "出现极端天气时，顶部提醒会红黄闪烁");
        addTipRow(box, 0xFF111111, "天气位置在左上角点城市名即可切换");

        new AlertDialog.Builder(this)
                .setTitle("新手提示")
                .setView(box)
                .setPositiveButton("我知道了", (d, w) -> finishOnboarding())
                .setCancelable(false)
                .show();
    }

    private void addTipRow(LinearLayout parent, int dotColor, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(9);
        row.setLayoutParams(rlp);

        View dot = new View(this);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dlp.topMargin = dp(6);
        dot.setLayoutParams(dlp);
        android.graphics.drawable.GradientDrawable oval = new android.graphics.drawable.GradientDrawable();
        oval.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        oval.setColor(dotColor);
        dot.setBackground(oval);
        row.addView(dot);

        TextView tv = new TextView(this);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(10);
        tv.setLayoutParams(tlp);
        tv.setText(text);
        tv.setTextColor(0xFF222222);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setLineSpacing(dp(3), 1f);
        row.addView(tv);

        parent.addView(row);
    }

    private void finishOnboarding() {
        AppSettings.setOnboardingDone(this, true);
        startWeatherFlow();
    }

    /** 引导结束（或老用户启动）后真正开始取天气 */
    private void startWeatherFlow() {
        if (weatherFlowStarted) return;
        weatherFlowStarted = true;

        if (!repository.hasManualCity()) {
            if (hasLocationPermission()) {
                startGpsLocationAndFetch();
            } else {
                // 引导阶段已询问过，不再重复弹窗，直接兜底默认城市
                repository.saveCity(WeatherRepository.DEFAULT_CITY, false);
                loadWeatherForCity(WeatherRepository.DEFAULT_CITY, true);
            }
        } else {
            loadWeatherForCity(repository.getSavedCity(), true);
        }
    }

    private void bindViews() {
        layoutTopHero = findViewById(R.id.layoutTopHero);
        tvCity = findViewById(R.id.tvCity);
        btnToggleTts = findViewById(R.id.btnToggleTts);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnSettings = findViewById(R.id.btnSettings);
        tvCurrentTemp = findViewById(R.id.tvCurrentTemp);
        tvWeatherLine = findViewById(R.id.tvWeatherLine);
        tvLunarDate = findViewById(R.id.tvLunarDate);
        layoutExtremeAlert = findViewById(R.id.layoutExtremeAlert);
        tvExtremeAlert = findViewById(R.id.tvExtremeAlert);
        layoutStaleBanner = findViewById(R.id.layoutStaleBanner);
        tvStaleText = findViewById(R.id.tvStaleText);
        btnOpenData = findViewById(R.id.btnOpenData);
        layoutForecastList = findViewById(R.id.layoutForecastList);
        tvLaborVerdict = findViewById(R.id.tvLaborVerdict);
        tvLaborSummary = findViewById(R.id.tvLaborSummary);
        layoutPrecautions = findViewById(R.id.layoutPrecautions);
        layoutTtsBanner = findViewById(R.id.layoutTtsBanner);
        tvTtsBannerText = findViewById(R.id.tvTtsBannerText);

        tvCity.setOnClickListener(v -> {
            if (!isNetworkConnected()) {
                updateCitySwitchState(false);
                return;
            }
            showCityPickerDialog();
        });

        btnToggleTts.setOnClickListener(v -> {
            if (!ttsPausedTemporarily) {
                ttsPausedTemporarily = true;
                ttsManager.stop();
                updateTtsToggleLabel();
                Toast.makeText(MainActivity.this, "已暂时关闭播报", Toast.LENGTH_SHORT).show();
            } else {
                ttsPausedTemporarily = false;
                updateTtsToggleLabel();
                speakTodayWeather(true);
            }
        });

        btnRefresh.setOnClickListener(v -> {
            simulatedOffline = false;
            CityOption city = repository.getSavedCity();
            Toast.makeText(MainActivity.this, "正在刷新天气...", Toast.LENGTH_SHORT).show();
            loadWeatherForCity(city, false);
        });

        btnSettings.setOnClickListener(v -> startActivity(new Intent(MainActivity.this, SettingsActivity.class)));

        btnOpenData.setOnClickListener(v -> openMobileDataSettings());
        layoutTtsBanner.setOnClickListener(v -> showInstallTtsDialog(ttsManager.getUnavailableReason()));

        updateTtsToggleLabel();
    }

    private void updateTtsToggleLabel() {
        if (btnToggleTts == null) return;
        btnToggleTts.setText(ttsPausedTemporarily ? "开启播报" : "关闭播报");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra("xiao_test_action")) {
            String action = intent.getStringExtra("xiao_test_action");
            intent.removeExtra("xiao_test_action");
            if (!TextUtils.isEmpty(action)) {
                runTestScenario(action);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Math.abs(AppSettings.getFontScale(this) - appliedFontScale) > 0.01f) {
            recreate();
            return;
        }
        updateCitySwitchState(!simulatedOffline && isNetworkConnected());
        // 设置页关闭“极端天气悬浮窗”后，回到主页立即收起已显示的浮窗
        if (extremeAlert != null && !AppSettings.isOverlayAlertEnabled(this)) {
            extremeAlert.dismissOverlay();
        }
        if (ttsManager != null) {
            ttsManager.setSpeechRate(AppSettings.getSpeechRate(this));
        }
        // 设置页里的“语音播报总开关”变化后，回到主页立即生效
        boolean ttsEnabledNow = AppSettings.isTtsEnabled(this);
        if (ttsEnabledNow != appliedTtsEnabled) {
            appliedTtsEnabled = ttsEnabledNow;
            ttsPausedTemporarily = !ttsEnabledNow;
            if (!ttsEnabledNow && ttsManager != null) {
                ttsManager.stop();
            }
            updateTtsToggleLabel();
        }
        String nowApi = AppSettings.getSelectedApiId(this);
        String nowCustomUrl = AppSettings.getCustomApiUrl(this);
        if (!nowApi.equals(appliedApiId) || !nowCustomUrl.equals(appliedCustomApiUrl)) {
            appliedApiId = nowApi;
            appliedCustomApiUrl = nowCustomUrl;
            if (!simulatedOffline) {
                Toast.makeText(this, "正在使用新天气源刷新...", Toast.LENGTH_SHORT).show();
                loadWeatherForCity(repository.getSavedCity(), false);
            }
        }
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null) return;
        try {
            netStateCallback = new NetStateCallback(this);
            NetworkRequest req = new NetworkRequest.Builder().build();
            connectivityManager.registerNetworkCallback(req, netStateCallback);
        } catch (Exception ignored) {
        }
    }

    void onNetworkStateChanged(boolean available) {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            boolean online = available && isNetworkConnected();
            updateCitySwitchState(online);
            if (online) {
                // 恢复联网后，自动刷新当前城市并后台缓存全部 4 个预设地点
                loadWeatherForCity(repository.getSavedCity(), false);
            }
        });
    }

    private void updateCitySwitchState(boolean online) {
        String cityLabel = currentWeather != null
                ? currentWeather.cityName
                : (repository != null ? repository.getSavedCity().name : WeatherRepository.DEFAULT_CITY.name);
        if (online) {
            tvCity.setText(cityLabel + " ▾");
            tvCity.setTextColor(0xFFFFFFFF);
            tvCity.setAlpha(1.0f);
            tvCity.setEnabled(true);
            tvCity.setClickable(true);
        } else {
            tvCity.setText(cityLabel);
            tvCity.setTextColor(0xFFBDBDBD);
            tvCity.setAlpha(0.75f);
            tvCity.setEnabled(false);
            tvCity.setClickable(false);
        }
    }

    @Override
    public void onTtsReady() {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            layoutTtsBanner.setVisibility(View.GONE);
            if (currentWeather != null && !hasAutoSpoken && !ttsPausedTemporarily) {
                speakTodayWeather(false);
            }
        });
    }

    @Override
    public void onTtsUnavailable(final String reason) {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            layoutTtsBanner.setVisibility(View.VISIBLE);
            tvTtsBannerText.setText(reason);
            if (!hasShownTtsDialog) {
                hasShownTtsDialog = true;
                showInstallTtsDialog(reason);
            }
        });
    }

    private void requestLocationOrFallback() {
        if (hasLocationPermission()) {
            startGpsLocationAndFetch();
        } else {
            requestPermissions(new String[] {
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            }, REQ_LOCATION);
        }
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION_ONBOARD) {
            showOnboardingNotificationStep();
            return;
        }
        if (requestCode == REQ_NOTIFICATION_ONBOARD) {
            showOnboardingOverlayStep();
            return;
        }
        if (requestCode == REQ_LOCATION) {
            if (hasLocationPermission()) {
                startGpsLocationAndFetch();
            } else {
                repository.saveCity(WeatherRepository.DEFAULT_CITY, false);
                Toast.makeText(this, "未获取定位权限，已默认显示荆州石首市天气", Toast.LENGTH_SHORT).show();
                loadWeatherForCity(WeatherRepository.DEFAULT_CITY, true);
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY_ONBOARD) {
            if (ExtremeWeatherAlert.canDrawOverlay(this)) {
                Toast.makeText(this, "悬浮窗权限已开启", Toast.LENGTH_SHORT).show();
            }
            showOnboardingTips();
        }
    }

    private void startGpsLocationAndFetch() {
        if (!hasLocationPermission() || locationManager == null) {
            loadWeatherForCity(repository.getSavedCity(), true);
            return;
        }

        Location gpsLast = getLastKnownSafe(LocationManager.GPS_PROVIDER);
        long now = System.currentTimeMillis();
        if (gpsLast != null && (now - gpsLast.getTime()) <= 30L * 60L * 1000L) {
            resolveAndLoadLocation(gpsLast.getLatitude(), gpsLast.getLongitude());
            return;
        }

        boolean requested = false;
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 10f, this, Looper.getMainLooper());
                requested = true;
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 10f, this, Looper.getMainLooper());
                requested = true;
            }
        } catch (SecurityException ignored) {
        }

        if (requested) {
            waitingForGps = true;
            tvWeatherLine.setText("正在通过 GPS 获取位置...");
            mainHandler.removeCallbacks(gpsTimeoutTask);
            mainHandler.postDelayed(gpsTimeoutTask, GPS_TIMEOUT_MS);
        } else {
            Location best = getBestLastKnownLocation();
            if (best != null) {
                resolveAndLoadLocation(best.getLatitude(), best.getLongitude());
            } else {
                loadWeatherForCity(repository.getSavedCity(), true);
            }
        }
    }

    private void stopGpsListening() {
        waitingForGps = false;
        mainHandler.removeCallbacks(gpsTimeoutTask);
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(this);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onLocationChanged(Location location) {
        if (!waitingForGps || location == null) return;
        stopGpsListening();
        resolveAndLoadLocation(location.getLatitude(), location.getLongitude());
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {}

    @Override
    public void onProviderEnabled(String provider) {}

    @Override
    public void onProviderDisabled(String provider) {}

    private Location getLastKnownSafe(String provider) {
        if (!hasLocationPermission() || locationManager == null) return null;
        try {
            return locationManager.getLastKnownLocation(provider);
        } catch (Exception e) {
            return null;
        }
    }

    private Location getBestLastKnownLocation() {
        if (!hasLocationPermission() || locationManager == null) return null;
        Location best = null;
        try {
            List<String> providers = locationManager.getProviders(true);
            for (String p : providers) {
                Location l = getLastKnownSafe(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) {
                    best = l;
                }
            }
        } catch (Exception ignored) {
        }
        return best;
    }

    private void resolveAndLoadLocation(final double lat, final double lon) {
        tvWeatherLine.setText("已定位，正在获取天气...");
        executor.execute(() -> {
            CityOption resolved = repository.resolveCityFromCoordinates(lat, lon);
            repository.saveCity(resolved, false);
            fetchWeatherInBackground(resolved, true);
        });
    }

    private void loadWeatherForCity(final CityOption city, final boolean autoSpeak) {
        boolean online = isNetworkConnected();
        updateCitySwitchState(online);
        if (!online) {
            handleOfflineOrFetchError(autoSpeak, "当前手机未联网");
            return;
        }
        if (currentWeather == null) {
            tvWeatherLine.setText("正在获取天气...");
        }
        executor.execute(() -> fetchWeatherInBackground(city, autoSpeak));
    }

    private void fetchWeatherInBackground(final CityOption city, final boolean autoSpeak) {
        try {
            final WeatherData data = repository.fetchWeather(city);
            // 每次有网时，后台静默把全部 4 个预设地点的数据都缓存下来兜底
            executor.execute(() -> repository.prefetchAllPresetCities());
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                simulatedOffline = false;
                layoutStaleBanner.setVisibility(View.GONE);
                renderWeather(data);
                updateCitySwitchState(true);
                checkAndFlashExtremeWeather(data, true);
                if (autoSpeak && !hasAutoSpoken && !ttsPausedTemporarily) {
                    speakTodayWeather(false);
                }
            });
        } catch (final Exception e) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                updateCitySwitchState(isNetworkConnected());
                handleOfflineOrFetchError(autoSpeak, "网络请求失败");
            });
        }
    }

    private void handleOfflineOrFetchError(boolean autoSpeak, String reason) {
        if (currentWeather == null) {
            currentWeather = repository.loadCachedWeather();
            if (currentWeather != null) {
                renderWeather(currentWeather);
            }
        }

        if (currentWeather != null) {
            updateStaleBanner(currentWeather, true);
            if (currentWeather.isSeverelyExpired && !hasShownExpiredDialog) {
                hasShownExpiredDialog = true;
                showExpiredDataDialog(currentWeather);
            }
            if (autoSpeak && !hasAutoSpoken && !ttsPausedTemporarily) {
                speakTodayWeather(false);
            }
        } else {
            tvWeatherLine.setText(reason + "，请打开流量后刷新");
            showNoDataOfflineDialog();
        }
    }

    private void updateStaleBanner(WeatherData data, boolean networkFailed) {
        if (!data.isFromCache && !networkFailed) {
            layoutStaleBanner.setVisibility(View.GONE);
            return;
        }

        layoutStaleBanner.setVisibility(View.VISIBLE);
        if (data.isSeverelyExpired) {
            int days = Math.max(2, data.staleHours / 24);
            layoutStaleBanner.setBackgroundColor(0xFFFFEFEF);
            tvStaleText.setText("天气数据已过期（超 " + days + " 天未更新），建议打开流量更新");
            tvStaleText.setTextColor(0xFFB81D24);
            btnOpenData.setText("去开流量");
            btnOpenData.setTextColor(0xFFB81D24);
        } else {
            String ageText = data.staleHours >= 24
                    ? (data.staleHours / 24) + " 天前"
                    : Math.max(1, data.staleHours) + " 小时前";
            layoutStaleBanner.setBackgroundColor(0xFFFFF8E6);
            tvStaleText.setText("当前无网络，已使用离线缓存天气（更新于 " + ageText + "）");
            tvStaleText.setTextColor(0xFF9C5D00);
            btnOpenData.setText("开流量更新");
            btnOpenData.setTextColor(0xFF1565C0);
        }
    }

    /**
     * 根据气温平滑计算顶部背景纯色：
     * 越冷越蓝（<=0℃深蓝），适宜温度（16℃~25℃）为绿色，越热越红（>=36℃深红）
     */
    private int getColorForTemperature(double temp) {
        final double[] stops = {-5.0, 5.0, 15.0, 22.0, 28.0, 36.0};
        final int[] colors = {
                0xFF0D47A1, // -5℃ 及以下：深蓝
                0xFF1976D2, //  5℃：冷蓝
                0xFF2E7D32, // 15℃：适宜绿
                0xFF388E3C, // 22℃：舒适绿
                0xFFE65100, // 28℃：偏热橙红
                0xFFC62828  // 36℃ 及以上：酷热红
        };

        if (temp <= stops[0]) return colors[0];
        if (temp >= stops[stops.length - 1]) return colors[colors.length - 1];

        for (int i = 0; i < stops.length - 1; i++) {
            if (temp >= stops[i] && temp <= stops[i + 1]) {
                float ratio = (float) ((temp - stops[i]) / (stops[i + 1] - stops[i]));
                return blendColor(colors[i], colors[i + 1], ratio);
            }
        }
        return colors[2];
    }

    private int blendColor(int c1, int c2, float ratio) {
        int r = Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * ratio);
        int g = Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * ratio);
        int b = Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * ratio);
        return Color.rgb(r, g, b);
    }

    private void renderWeather(WeatherData data) {
        currentWeather = data;
        currentAdvice = LaborAdvisor.evaluate(data);

        // 顶部温感纯色（同步状态栏颜色）
        int topColor = getColorForTemperature(data.currentTemp);
        layoutTopHero.setBackgroundColor(topColor);
        getWindow().setStatusBarColor(topColor);

        // 1. 顶部：城市 + 居中大号气温 + 紧挨整天气温/天气状态/风向风速 + 农历日期
        updateCitySwitchState(!simulatedOffline && isNetworkConnected());
        tvCurrentTemp.setText(Math.round(data.currentTemp) + "°");

        String desc = !TextUtils.isEmpty(data.weatherText)
                ? data.weatherText
                : WeatherModels.getWeatherText(data.weatherCode);
        String wind = !TextUtils.isEmpty(data.windDesc)
                ? data.windDesc
                : WeatherModels.getWindDesc(data.windSpeed);

        DailyForecast today = data.getToday();
        StringBuilder lineSb = new StringBuilder();
        if (today != null) {
            lineSb.append(Math.round(today.minTemp)).append("°~").append(Math.round(today.maxTemp)).append("°  ");
        }
        lineSb.append(desc);
        if (!TextUtils.isEmpty(wind)) {
            lineSb.append("  ").append(wind);
        }
        tvWeatherLine.setText(lineSb.toString());

        String lunarText = LunarCalendarUtil.getTodayLunarDisplay();
        if (data.isFromCache && data.isOfflineShifted) {
            tvLunarDate.setText(lunarText + "  ·  离线预报");
        } else if (data.isFromCache) {
            tvLunarDate.setText(lunarText + "  ·  缓存于 " + data.updateTime);
        } else {
            tvLunarDate.setText(lunarText);
        }

        if (data.isSeverelyExpired) {
            updateStaleBanner(data, true);
        }

        // 2. 中间：近几日天气（纯白底、无装饰）
        layoutForecastList.removeAllViews();
        int count = Math.min(data.dailyList.size(), 7);
        for (int i = 0; i < count; i++) {
            DailyForecast df = data.dailyList.get(i);
            layoutForecastList.addView(buildForecastRow(df, i == 0));
            if (i < count - 1) {
                View divider = new View(this);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
                divider.setLayoutParams(dlp);
                divider.setBackgroundColor(0xFFF0F0F0);
                layoutForecastList.addView(divider);
            }
        }

        // 3. 下面：今日外出劳动建议（纯白底、无装饰）
        tvLaborVerdict.setText(currentAdvice.verdictTitle);
        tvLaborVerdict.setTextColor(currentAdvice.badgeTextColor);
        tvLaborSummary.setText(currentAdvice.verdictSummary);

        layoutPrecautions.removeAllViews();
        for (String tip : currentAdvice.precautions) {
            TextView tvTip = new TextView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            tvTip.setLayoutParams(lp);
            tvTip.setText("· " + tip);
            tvTip.setTextColor(0xFF333333);
            tvTip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvTip.setLineSpacing(dp(3), 1.0f);
            layoutPrecautions.addView(tvTip);
        }
    }

    private View buildForecastRow(DailyForecast df, boolean isToday) {
        LinearLayout rowWrap = new LinearLayout(this);
        rowWrap.setOrientation(LinearLayout.VERTICAL);
        rowWrap.setPadding(0, dp(11), 0, dp(11));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvDay = new TextView(this);
        LinearLayout.LayoutParams lpDay = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tvDay.setLayoutParams(lpDay);
        tvDay.setMinWidth(dp(56));
        tvDay.setPadding(0, 0, dp(12), 0);
        tvDay.setSingleLine(true);
        tvDay.setText(df.dayLabel);
        tvDay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvDay.setTextColor(isToday ? 0xFF111111 : 0xFF333333);
        if (isToday) {
            tvDay.setTypeface(null, Typeface.BOLD);
        }
        topRow.addView(tvDay);

        TextView tvCond = new TextView(this);
        LinearLayout.LayoutParams lpCond = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tvCond.setLayoutParams(lpCond);
        tvCond.setPadding(0, 0, dp(8), 0);
        String wText = !TextUtils.isEmpty(df.weatherText)
                ? df.weatherText
                : WeatherModels.getWeatherText(df.weatherCode);
        tvCond.setText(wText);
        tvCond.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvCond.setTextColor(0xFF333333);
        topRow.addView(tvCond);

        TextView tvRange = new TextView(this);
        LinearLayout.LayoutParams lpRange = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tvRange.setLayoutParams(lpRange);
        tvRange.setSingleLine(true);
        tvRange.setText(Math.round(df.minTemp) + "° / " + Math.round(df.maxTemp) + "°");
        tvRange.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvRange.setTextColor(0xFF111111);
        tvRange.setTypeface(null, Typeface.BOLD);
        topRow.addView(tvRange);

        rowWrap.addView(topRow);

        // 第二行：公历 + 农历日期 + 常规风向风速参数
        int windLevel = WeatherModels.getWindLevel(df.maxWindSpeed);
        String windText = !TextUtils.isEmpty(df.windDesc) ? df.windDesc : WeatherModels.getWindDesc(df.maxWindSpeed);
        String dateLunar = LunarCalendarUtil.getSolarAndLunarForDate(df.date);

        StringBuilder infoSb = new StringBuilder();
        if (!TextUtils.isEmpty(dateLunar)) {
            infoSb.append(dateLunar);
        }
        if (!TextUtils.isEmpty(windText)) {
            if (infoSb.length() > 0) infoSb.append("  ·  ");
            infoSb.append(windText);
        }
        if (df.precipProb >= 20) {
            if (infoSb.length() > 0) infoSb.append("  ·  ");
            infoSb.append("降水 ").append(df.precipProb).append("%");
        }
        if (infoSb.length() > 0) {
            TextView tvInfo = new TextView(this);
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            infoLp.topMargin = dp(4);
            tvInfo.setLayoutParams(infoLp);
            tvInfo.setText(infoSb.toString());
            tvInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvInfo.setTextColor(0xFF666666);
            rowWrap.addView(tvInfo);
        }

        // 第三行（仅在有需注意事项时显示）：高对比度强调标签
        LinearLayout tagRow = new LinearLayout(this);
        tagRow.setOrientation(LinearLayout.HORIZONTAL);
        tagRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = dp(5);
        tagRow.setLayoutParams(tagLp);

        if (df.weatherCode >= 95) {
            addContrastTag(tagRow, "雷暴防雷", 0xFFC62828, 0xFFFFFFFF);
        } else if (df.weatherCode == 82 || df.weatherCode == 65 || df.weatherCode == 56 || df.weatherCode == 57
                || df.weatherCode == 66 || df.weatherCode == 67) {
            addContrastTag(tagRow, "强降雨防滑", 0xFFC62828, 0xFFFFFFFF);
        } else if (df.weatherCode == 75 || df.weatherCode == 86) {
            addContrastTag(tagRow, "大雪防冻滑", 0xFFC62828, 0xFFFFFFFF);
        } else if (df.weatherCode == 63 || df.weatherCode == 81 || df.weatherCode == 73
                || df.weatherCode == 61 || df.weatherCode == 80 || df.weatherCode == 51
                || df.weatherCode == 53 || df.weatherCode == 55 || df.weatherCode == 71 || df.precipProb >= 50) {
            String rainLabel = df.precipProb >= 20 ? ("有雨 " + df.precipProb + "%") : "有雨带伞";
            addContrastTag(tagRow, rainLabel, 0xFF1565C0, 0xFFFFFFFF);
        }

        if (windLevel >= 5) {
            addContrastTag(tagRow, "大风 " + windLevel + "级", 0xFFD84315, 0xFFFFFFFF);
        }

        if (df.maxTemp >= 35.0) {
            addContrastTag(tagRow, "高温防暑", 0xFFB71C1C, 0xFFFFFFFF);
        } else if (df.minTemp <= 0.0) {
            addContrastTag(tagRow, "低温防冻", 0xFF0D47A1, 0xFFFFFFFF);
        }

        if (tagRow.getChildCount() > 0) {
            rowWrap.addView(tagRow);
        }

        return rowWrap;
    }

    private void addContrastTag(LinearLayout parent, String text, int bgColor, int textColor) {
        TextView tag = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        tag.setLayoutParams(lp);
        tag.setPadding(dp(7), dp(2), dp(7), dp(2));
        tag.setBackgroundColor(bgColor);
        tag.setText(text);
        tag.setTextColor(textColor);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tag.setTypeface(null, Typeface.BOLD);
        parent.addView(tag);
    }

    /**
     * 联网获取天气时，若今天或近日存在极端天气，高亮展示并闪烁 2 秒提醒
     */
    private void checkAndFlashExtremeWeather(WeatherData data, boolean isOnline) {
        mainHandler.removeCallbacks(extremeFlashTask);
        if (!isOnline || data == null) {
            layoutExtremeAlert.setVisibility(View.GONE);
            return;
        }

        StringBuilder alertSb = new StringBuilder();
        int checkCount = Math.min(data.dailyList.size(), 4);
        for (int i = 0; i < checkCount; i++) {
            DailyForecast df = data.dailyList.get(i);
            String hazard = detectExtremeHazard(df, i == 0 ? data.currentTemp : df.maxTemp, i == 0 ? data.windSpeed : df.maxWindSpeed);
            if (hazard != null) {
                if (alertSb.length() > 0) alertSb.append("；");
                alertSb.append(df.dayLabel).append(" ").append(hazard);
            }
        }

        if (alertSb.length() == 0) {
            layoutExtremeAlert.setVisibility(View.GONE);
            return;
        }

        tvExtremeAlert.setText("极端天气提醒：" + alertSb.toString() + "，请注意安全防护！");
        layoutExtremeAlert.setVisibility(View.VISIBLE);
        flashStep = 0;
        mainHandler.post(extremeFlashTask);

        maybeShowExtremeAlert(alertSb.toString());
    }

    /**
     * 极端天气提醒策略：
     * 1) 悬浮窗每天最多弹出 1 次（跨天自动重置），避免反复遮挡屏幕；
     * 2) 其余情况一律走通知栏，同一内容的通知 2 小时内不重复，防止刷新时刷屏；
     * 3) 未授予悬浮窗/通知权限或对应开关关闭时，各自静默跳过。
     */
    private void maybeShowExtremeAlert(String hazardSummary) {
        if (TextUtils.isEmpty(hazardSummary)) return;
        long now = System.currentTimeMillis();
        if (lastExtremeAlertAt <= 0L) {
            // 冷启动时恢复上次提醒记录，避免每次打开应用都重复推送同样内容
            lastExtremeAlertKey = AppSettings.getLastAlertText(this);
            lastExtremeAlertAt = AppSettings.getLastAlertAt(this);
        }
        boolean sameContent = hazardSummary.equals(lastExtremeAlertKey);
        String detail = hazardSummary + "，请注意安全防护。";

        if (extremeAlert == null) {
            extremeAlert = new ExtremeWeatherAlert(this);
        }

        // 通知：每天不限次数，但同样内容 2 小时内不重复提醒
        if (AppSettings.isNotifyAlertEnabled(this)
                && !(sameContent && now - lastExtremeAlertAt < 2L * 60L * 60L * 1000L)) {
            extremeAlert.postNotification(detail);
        }

        // 悬浮窗：每天只弹一次
        if (AppSettings.isOverlayAlertEnabled(this) && !hasShownOverlayToday()) {
            extremeAlert.showOverlay(detail);
            AppSettings.setLastOverlayDate(this, todayKey());
        }

        lastExtremeAlertKey = hazardSummary;
        lastExtremeAlertAt = now;
        AppSettings.setLastAlert(this, hazardSummary, now);
    }

    private boolean hasShownOverlayToday() {
        return todayKey().equals(AppSettings.getLastOverlayDate(this));
    }

    private String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    private String detectExtremeHazard(DailyForecast df, double tempCheck, double windCheck) {
        int code = df.weatherCode;
        int windLv = WeatherModels.getWindLevel(Math.max(windCheck, df.maxWindSpeed));
        if (code >= 95) return "雷暴/冰雹";
        if (code == 82 || code == 65 || code == 56 || code == 57 || code == 66 || code == 67) return "暴雨/冻雨";
        if (code == 75 || code == 86) return "大雪/暴雪";
        if (windLv >= 6) return "大风(" + windLv + "级)";
        if (df.maxTemp >= 35.0 || tempCheck >= 35.0) return "极端高温(" + Math.round(Math.max(df.maxTemp, tempCheck)) + "°C)";
        if (df.minTemp <= -5.0 || tempCheck <= -5.0) return "严寒低温(" + Math.round(Math.min(df.minTemp, tempCheck)) + "°C)";
        return null;
    }

    private void runTestScenario(String action) {
        if ("test_reset_real".equals(action)) {
            simulatedOffline = false;
            layoutExtremeAlert.setVisibility(View.GONE);
            layoutStaleBanner.setVisibility(View.GONE);
            if (extremeAlert != null) extremeAlert.dismissOverlay();
            lastExtremeAlertKey = "";
            lastExtremeAlertAt = 0L;
            AppSettings.setLastAlert(this, "", 0L);
            AppSettings.setLastOverlayDate(this, ""); // 测试用：重置“悬浮窗每天一次”的限制
            hasAutoSpoken = false;
            Toast.makeText(this, "已恢复真实天气数据（浮窗每日限制已重置）", Toast.LENGTH_SHORT).show();
            loadWeatherForCity(repository.getSavedCity(), false);
            return;
        }
        if ("test_onboarding".equals(action)) {
            AppSettings.setOnboardingDone(this, false);
            weatherFlowStarted = false;
            startOnboarding();
            return;
        }
        if ("test_open_data_panel".equals(action)) {
            openMobileDataSettings();
            return;
        }
        if ("test_no_tts".equals(action)) {
            showInstallTtsDialog("【测试模拟】当前设备未安装中文 TTS 语音引擎。");
            return;
        }
        if ("test_speak_now".equals(action)) {
            ttsPausedTemporarily = false;
            updateTtsToggleLabel();
            speakTodayWeather(true);
            return;
        }
        if ("test_offline_mode".equals(action)) {
            simulatedOffline = true;
            layoutExtremeAlert.setVisibility(View.GONE);
            updateCitySwitchState(false);
            if (currentWeather != null) {
                currentWeather.isFromCache = true;
                currentWeather.isSeverelyExpired = false;
                currentWeather.staleHours = 5;
                updateStaleBanner(currentWeather, true);
            }
            Toast.makeText(this, "【测试】已切换为断网状态，顶部地区已置灰禁点", Toast.LENGTH_SHORT).show();
            return;
        }
        if ("test_expired_data".equals(action)) {
            simulatedOffline = true;
            layoutExtremeAlert.setVisibility(View.GONE);
            updateCitySwitchState(false);
            WeatherData fake = buildMockWeather("荆州石首市", 18, 12, 20, "多云", 2, 12, "东南风 2级");
            fake.isFromCache = true;
            fake.isSeverelyExpired = true;
            fake.staleHours = 75;
            fake.updateTime = "3天前";
            renderWeather(fake);
            updateStaleBanner(fake, true);
            showExpiredDataDialog(fake);
            return;
        }

        simulatedOffline = false;
        layoutStaleBanner.setVisibility(View.GONE);
        lastExtremeAlertKey = "";
        lastExtremeAlertAt = 0L;
        AppSettings.setLastAlert(this, "", 0L);
        WeatherData mock;
        if ("test_extreme_heat".equals(action)) {
            mock = buildMockWeather("荆州石首市", 38, 29, 39, "晴", 0, 15, "南风 3级");
        } else if ("test_extreme_cold".equals(action)) {
            mock = buildMockWeather("武清区", -6, -9, -2, "大雪", 75, 45, "北风 6级");
        } else {
            // test_extreme_storm
            mock = buildMockWeather("沅陵县", 22, 18, 24, "雷暴冰雹", 96, 52, "西南风 7级");
        }
        renderWeather(mock);
        updateCitySwitchState(true);
        checkAndFlashExtremeWeather(mock, true);
        if (!ttsPausedTemporarily) {
            speakTodayWeather(true);
        }
    }

    private WeatherData buildMockWeather(String city, double cur, double min, double max,
                                         String wText, int code, double windKmh, String windDesc) {
        WeatherData data = new WeatherData();
        data.cityName = city;
        data.currentTemp = cur;
        data.apparentTemp = cur;
        data.humidity = 68;
        data.weatherText = wText;
        data.weatherCode = code;
        data.windSpeed = windKmh;
        data.windDesc = windDesc;
        data.updateTime = "测试模拟";
        data.fetchedAtMillis = System.currentTimeMillis();
        data.isFromCache = false;

        String[] labels = {"今天", "明天", "后天", "周三", "周四"};
        int[] codes = {code, 65, 61, 2, 0};
        String[] texts = {wText, "大雨", "小雨", "多云", "晴"};
        double[] winds = {windKmh, 42, 22, 14, 10};
        String[] wDescs = {windDesc, "北风 6级", "东风 4级", "东南风 3级", "微风"};
        int[] probs = {90, 80, 55, 10, 0};

        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        for (int i = 0; i < labels.length; i++) {
            DailyForecast df = new DailyForecast();
            df.date = sdf.format(cal.getTime());
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
            df.dayLabel = labels[i];
            df.weatherCode = codes[i];
            df.weatherText = texts[i];
            df.minTemp = i == 0 ? min : min + i;
            df.maxTemp = i == 0 ? max : max - i;
            df.maxWindSpeed = winds[i];
            df.windDesc = wDescs[i];
            df.precipProb = probs[i];
            data.dailyList.add(df);
        }
        return data;
    }

    private void speakTodayWeather(boolean userTriggered) {
        if (ttsPausedTemporarily && !userTriggered) {
            return;
        }
        if (currentWeather == null) {
            if (userTriggered) {
                Toast.makeText(this, "天气数据加载中，请稍候", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        if (ttsManager.isInitialized() && !ttsManager.isAvailable()) {
            if (userTriggered) {
                showInstallTtsDialog(ttsManager.getUnavailableReason());
            }
            return;
        }

        hasAutoSpoken = true;
        String wText = !TextUtils.isEmpty(currentWeather.weatherText)
                ? currentWeather.weatherText
                : WeatherModels.getWeatherText(currentWeather.weatherCode);

        StringBuilder sb = new StringBuilder();
        sb.append("遐风观为您播报。");
        sb.append(currentWeather.cityName).append("，");
        sb.append("今天").append(wText).append("，");
        if (!currentWeather.isOfflineShifted) {
            sb.append("当前气温").append(Math.round(currentWeather.currentTemp)).append("度");
        }

        DailyForecast today = currentWeather.getToday();
        if (today != null) {
            if (!currentWeather.isOfflineShifted) sb.append("，");
            sb.append("最高气温").append(Math.round(today.maxTemp)).append("度");
            sb.append("，最低气温").append(Math.round(today.minTemp)).append("度");
        }
        if (currentAdvice != null) {
            sb.append("。今天").append(currentAdvice.verdictTitle).append("。");
        }
        if (currentWeather.isSeverelyExpired) {
            sb.append("提醒您，当前天气数据已过期，建议打开手机流量更新。");
        }

        ttsManager.speak(sb.toString());
    }

    private void showExpiredDataDialog(WeatherData data) {
        if (isFinishing() || isDestroyed()) return;
        int days = Math.max(2, data.staleHours / 24);
        new AlertDialog.Builder(this)
                .setTitle("天气数据已过期，建议打开流量更新")
                .setMessage("当前手机未联网，天气数据距离上次更新已超过 " + days + " 天（上次更新：" + data.updateTime + "）。\n\n为了准确判断今天是否适合外出劳动，建议您打开手机移动流量（或连接 Wi-Fi）后刷新天气，更新完成后即可关闭流量，软件会自动缓存未来一周天气。")
                .setPositiveButton("去打开流量", (d, w) -> openMobileDataSettings())
                .setNeutralButton("立即刷新", (d, w) -> loadWeatherForCity(repository.getSavedCity(), false))
                .setNegativeButton("先看旧数据", null)
                .show();
    }

    private void showNoDataOfflineDialog() {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle("当前未联网，无法获取天气")
                .setMessage("手机当前未连接网络，且本地还没有缓存过天气数据。\n\n请先打开手机移动流量（或连接 Wi-Fi）刷新一次，软件会自动帮您把未来 7 天的天气存到手机里，之后断网也能看！")
                .setPositiveButton("去打开流量", (d, w) -> openMobileDataSettings())
                .setNeutralButton("重试刷新", (d, w) -> loadWeatherForCity(repository.getSavedCity(), true))
                .setNegativeButton("知道了", null)
                .show();
    }

    private void openMobileDataSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent panel = new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY);
                startActivity(panel);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(Settings.ACTION_DATA_ROAMING_SETTINGS));
            return;
        } catch (ActivityNotFoundException ignored) {
        }
        try {
            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "请从屏幕顶部下拉，点击打开“移动数据/流量”开关", Toast.LENGTH_LONG).show();
        }
    }

    private boolean isNetworkConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    private void showInstallTtsDialog(String reason) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle("建议安装语音朗读引擎（TTS）")
                .setMessage(reason + "\n\n为了在打开「遐风观」时自动播报今日气温，建议您安装并启用中文语音引擎（如：讯飞语记 / 微软语音 / Google 文字转语音，或在系统设置中开启文字转语音）。")
                .setPositiveButton("安装语音数据", (dialog, which) -> {
                    boolean opened = TtsManager.openInstallTtsData(MainActivity.this);
                    if (!opened) {
                        Toast.makeText(MainActivity.this, "无法自动打开安装页面，请前往应用商店搜索“语音引擎”安装", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("系统语音设置", (dialog, which) -> {
                    boolean opened = TtsManager.openTtsSettings(MainActivity.this);
                    if (!opened) {
                        Toast.makeText(MainActivity.this, "请在手机“设置 -> 辅助功能/系统 -> 文字转语音”中配置", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("知道了", null)
                .show();
    }

    /** 限制最大高度、超出后可滚动的容器，避免联想结果把弹窗撑出屏幕 */
    private static class MaxHeightScrollView extends ScrollView {
        private int maxHeightPx = 0;

        MaxHeightScrollView(Context context) {
            super(context);
        }

        void setMaxHeight(int px) {
            maxHeightPx = px;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            if (maxHeightPx > 0 && getMeasuredHeight() > maxHeightPx) {
                setMeasuredDimension(getMeasuredWidth(), maxHeightPx);
            }
        }
    }

    /** 一次城市选择弹窗的搜索上下文，用于丢弃过期的联想结果 */
    private static class CitySearchSession {
        final LinearLayout resultContainer;
        final MaxHeightScrollView resultScroll;
        final LinearLayout hotContainer;
        final AlertDialog dialog;
        int seq = 0;

        CitySearchSession(LinearLayout resultContainer, MaxHeightScrollView resultScroll,
                          LinearLayout hotContainer, AlertDialog dialog) {
            this.resultContainer = resultContainer;
            this.resultScroll = resultScroll;
            this.hotContainer = hotContainer;
            this.dialog = dialog;
        }
    }

    /** 输入即联想：250ms 防抖，只输入一个字也会弹出建议 */
    private static class CitySearchWatcher implements TextWatcher {
        private final MainActivity host;
        private final CitySearchSession session;
        private Runnable pending;

        CitySearchWatcher(MainActivity host, CitySearchSession session) {
            this.host = host;
            this.session = session;
        }

        void cancelPending() {
            if (pending != null) {
                host.mainHandler.removeCallbacks(pending);
                pending = null;
            }
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            cancelPending();
            final String q = s.toString().trim();
            if (q.isEmpty()) {
                session.seq++;
                session.resultContainer.removeAllViews();
                session.resultScroll.setVisibility(View.GONE);
                session.hotContainer.setVisibility(View.VISIBLE);
                return;
            }
            pending = () -> host.startCitySearch(q, session);
            host.mainHandler.postDelayed(pending, 250L);
        }

        @Override
        public void afterTextChanged(Editable s) {}
    }

    private void showCityPickerDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(18), dp(12), dp(18), dp(6));

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText etSearch = new EditText(this);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        etSearch.setLayoutParams(etLp);
        etSearch.setHint("输入城市或地区");
        etSearch.setSingleLine(true);
        etSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchRow.addView(etSearch);

        Button btnSearch = new Button(this);
        btnSearch.setText("搜索");
        searchRow.addView(btnSearch);
        container.addView(searchRow);

        final LinearLayout resultContainer = new LinearLayout(this);
        resultContainer.setOrientation(LinearLayout.VERTICAL);

        final MaxHeightScrollView resultScroll = new MaxHeightScrollView(this);
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        resultScroll.setMaxHeight(Math.max(dp(180), Math.round(screenHeight * 0.40f)));
        resultScroll.setVisibility(View.GONE);
        resultScroll.addView(resultContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        container.addView(resultScroll);

        final LinearLayout hotContainer = new LinearLayout(this);
        hotContainer.setOrientation(LinearLayout.VERTICAL);
        container.addView(hotContainer);

        TextView btnRelocate = new TextView(this);
        btnRelocate.setText("使用 GPS 自动定位");
        btnRelocate.setTextColor(0xFF1565C0);
        btnRelocate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btnRelocate.setTypeface(null, Typeface.BOLD);
        btnRelocate.setPadding(dp(4), dp(10), dp(4), dp(10));
        hotContainer.addView(btnRelocate);

        TextView tvHot = new TextView(this);
        tvHot.setText("常用城市");
        tvHot.setTextColor(0xFF666666);
        tvHot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvHot.setPadding(dp(4), dp(6), dp(4), dp(6));
        hotContainer.addView(tvHot);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("切换城市")
                .setView(container)
                .setNegativeButton("取消", null)
                .create();

        final CitySearchSession session = new CitySearchSession(resultContainer, resultScroll, hotContainer, dialog);

        btnRelocate.setOnClickListener(v -> {
            dialog.dismiss();
            hasAutoSpoken = false;
            requestLocationOrFallback();
        });

        for (int i = 0; i < WeatherRepository.PRESET_CITIES.length; i += 2) {
            LinearLayout gridRow = new LinearLayout(this);
            gridRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < 2 && (i + j) < WeatherRepository.PRESET_CITIES.length; j++) {
                final CityOption opt = WeatherRepository.PRESET_CITIES[i + j];
                TextView chip = new TextView(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                chip.setLayoutParams(lp);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(6), dp(11), dp(6), dp(11));
                chip.setText(opt.name.equals("荆州石首市") ? "石首市" : opt.name);
                chip.setTextColor(0xFF111111);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                chip.setBackgroundColor(0xFFF5F5F5);
                chip.setOnClickListener(v -> {
                    dialog.dismiss();
                    repository.saveCity(opt, true);
                    hasAutoSpoken = false;
                    loadWeatherForCity(opt, true);
                });
                gridRow.addView(chip);
            }
            hotContainer.addView(gridRow);
        }

        // 输入即联想（250ms 防抖），只输入一个字也会弹出建议
        final CitySearchWatcher watcher = new CitySearchWatcher(this, session);
        etSearch.addTextChangedListener(watcher);

        btnSearch.setOnClickListener(v -> {
            String q = etSearch.getText().toString().trim();
            if (q.isEmpty()) {
                Toast.makeText(MainActivity.this, "请先输入城市或区县名称", Toast.LENGTH_SHORT).show();
                return;
            }
            watcher.cancelPending();
            startCitySearch(q, session);
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            String q = etSearch.getText().toString().trim();
            if (!q.isEmpty()) {
                startCitySearch(q, session);
            }
            return true;
        });

        dialog.show();
        etSearch.requestFocus();
    }

    private void startCitySearch(final String query, final CitySearchSession session) {
        final int mySeq = ++session.seq;
        session.resultScroll.setVisibility(View.VISIBLE);
        session.hotContainer.setVisibility(View.GONE);
        session.resultContainer.removeAllViews();
        addCitySearchHint(session.resultContainer, "正在搜索「" + query + "」...", 0xFF999999);

        executor.execute(() -> {
            List<CityOption> list = new ArrayList<>();
            boolean failed = false;
            try {
                list = repository.searchCities(query);
            } catch (Exception e) {
                failed = true;
            }
            final List<CityOption> results = list;
            final boolean hasError = failed;
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (mySeq != session.seq) return; // 已有更新的输入，丢弃过期结果
                session.resultContainer.removeAllViews();
                if (results.isEmpty()) {
                    if (hasError) {
                        addCitySearchHint(session.resultContainer, "搜索失败，请检查网络连接", 0xFFB81D24);
                    } else {
                        addCitySearchHint(session.resultContainer,
                                "未找到「" + query + "」，可只输入第一个字再试，如「闵」", 0xFF888888);
                    }
                    return;
                }
                for (int i = 0; i < results.size(); i++) {
                    session.resultContainer.addView(
                            buildCityResultRow(results.get(i), query, session));
                    if (i < results.size() - 1) {
                        View divider = new View(MainActivity.this);
                        divider.setLayoutParams(new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
                        divider.setBackgroundColor(0xFFF0F0F0);
                        session.resultContainer.addView(divider);
                    }
                }
            });
        });
    }

    private void addCitySearchHint(LinearLayout parent, String text, int color) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tv.setLayoutParams(lp);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setPadding(dp(4), dp(8), dp(4), dp(8));
        parent.addView(tv);
    }

    private View buildCityResultRow(final CityOption item, String query, final CitySearchSession session) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(4), dp(10), dp(4), dp(10));

        TextView tvMain = new TextView(this);
        tvMain.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        tvMain.setText(highlightQuery(item.name, query));
        tvMain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvMain.setTextColor(0xFF111111);
        row.addView(tvMain);

        String path = buildCityPath(item);
        if (!TextUtils.isEmpty(path)) {
            TextView tvSub = new TextView(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(3);
            tvSub.setLayoutParams(slp);
            tvSub.setText(path);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(0xFF888888);
            row.addView(tvSub);
        }

        row.setOnClickListener(v -> {
            session.dialog.dismiss();
            repository.saveCity(item, true);
            hasAutoSpoken = false;
            loadWeatherForCity(item, true);
        });
        return row;
    }

    private CharSequence highlightQuery(String name, String query) {
        if (TextUtils.isEmpty(name) || TextUtils.isEmpty(query)) return name;
        String n = name;
        String q = query.trim();
        int idx = n.indexOf(q);
        if (idx < 0) {
            String stripped = q;
            String[] suffixes = {"特别行政区", "自治区", "自治州", "自治县", "地区", "新区", "省", "市", "区", "县", "旗", "盟"};
            for (String suf : suffixes) {
                if (stripped.length() > suf.length() && stripped.endsWith(suf)) {
                    stripped = stripped.substring(0, stripped.length() - suf.length());
                    break;
                }
            }
            idx = stripped.isEmpty() ? -1 : n.indexOf(stripped);
            q = stripped;
        }
        if (idx < 0 || q.isEmpty()) return n;
        SpannableString span = new SpannableString(n);
        span.setSpan(new StyleSpan(Typeface.BOLD), idx, Math.min(n.length(), idx + q.length()),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return span;
    }

    private String buildCityPath(CityOption item) {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(item.province)) {
            sb.append(item.province);
        }
        if (!TextUtils.isEmpty(item.city) && !item.city.equals(item.province)) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(item.city);
        }
        if (!TextUtils.isEmpty(item.county) && !item.name.contains(item.county)) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(item.county);
        }
        return sb.toString();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(extremeFlashTask);
        stopGpsListening();
        if (extremeAlert != null) {
            extremeAlert.dismissOverlay();
        }
        if (connectivityManager != null && netStateCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(netStateCallback);
            } catch (Exception ignored) {
            }
        }
        if (ttsManager != null) {
            ttsManager.shutdown();
        }
        executor.shutdownNow();
    }
}
