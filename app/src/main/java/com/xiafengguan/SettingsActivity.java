package com.xiafengguan;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends Activity implements TtsManager.Callback {

    private TextView btnFontNormal;
    private TextView btnFontLarge;
    private TextView btnFontXLarge;
    private TextView btnFontHuge;

    private TextView btnRateSlow;
    private TextView btnRateNormal;
    private TextView btnRateFast;
    private TextView btnTestVoice;

    private LinearLayout layoutApiOptions;
    private LinearLayout layoutCustomApiBox;
    private EditText etCustomApiUrl;
    private final List<TextView> apiOptionViews = new ArrayList<>();
    private final List<String> apiOptionIds = new ArrayList<>();
    private TtsManager ttsManager;
    private int authorClickCount = 0;
    private long lastAuthorClickTime = 0L;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppSettings.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(0xFFFFFFFF);
        setContentView(R.layout.activity_settings);

        ttsManager = new TtsManager(this, this);

        TextView btnBack = findViewById(R.id.btnBack);
        btnBack.setOnClickListener(v -> finish());

        btnFontNormal = findViewById(R.id.btnFontNormal);
        btnFontLarge = findViewById(R.id.btnFontLarge);
        btnFontXLarge = findViewById(R.id.btnFontXLarge);
        btnFontHuge = findViewById(R.id.btnFontHuge);

        btnRateSlow = findViewById(R.id.btnRateSlow);
        btnRateNormal = findViewById(R.id.btnRateNormal);
        btnRateFast = findViewById(R.id.btnRateFast);
        btnTestVoice = findViewById(R.id.btnTestVoice);

        layoutApiOptions = findViewById(R.id.layoutApiOptions);
        layoutCustomApiBox = findViewById(R.id.layoutCustomApiBox);
        etCustomApiUrl = findViewById(R.id.etCustomApiUrl);
        TextView btnSaveCustomApi = findViewById(R.id.btnSaveCustomApi);

        etCustomApiUrl.setText(AppSettings.getCustomApiUrl(this));
        btnSaveCustomApi.setOnClickListener(v -> {
            String url = etCustomApiUrl.getText().toString().trim();
            if (url.isEmpty() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                Toast.makeText(this, "请输入以 http:// 或 https:// 开头的有效地址", Toast.LENGTH_SHORT).show();
                return;
            }
            AppSettings.setCustomApiUrl(this, url);
            AppSettings.setSelectedApiId(this, AppSettings.API_CUSTOM);
            AppSettings.setWeatherProvider(this, "自定义 API");
            refreshSelectionStates();
            Toast.makeText(this, "自定义 API 已保存，返回主页将自动刷新", Toast.LENGTH_SHORT).show();
        });
        setupApiOptions();

        btnFontNormal.setOnClickListener(v -> applyFontScale(AppSettings.FONT_NORMAL));
        btnFontLarge.setOnClickListener(v -> applyFontScale(AppSettings.FONT_LARGE));
        btnFontXLarge.setOnClickListener(v -> applyFontScale(AppSettings.FONT_XLARGE));
        btnFontHuge.setOnClickListener(v -> applyFontScale(AppSettings.FONT_HUGE));

        btnRateSlow.setOnClickListener(v -> applySpeechRate(AppSettings.RATE_SLOW));
        btnRateNormal.setOnClickListener(v -> applySpeechRate(AppSettings.RATE_NORMAL));
        btnRateFast.setOnClickListener(v -> applySpeechRate(AppSettings.RATE_FAST));

        btnTestVoice.setOnClickListener(v -> {
            if (ttsManager.isInitialized() && !ttsManager.isAvailable()) {
                Toast.makeText(this, "当前设备未安装中文语音引擎", Toast.LENGTH_SHORT).show();
            } else {
                ttsManager.speak("遐风观为您播报，当前语速测试正常。");
            }
        });

        TextView tvAuthorCredit = findViewById(R.id.tvAuthorCredit);
        TextView tvContactEmail = findViewById(R.id.tvContactEmail);
        LinearLayout layoutTestSection = findViewById(R.id.layoutTestSection);

        tvAuthorCredit.setOnClickListener(v -> {
            long now = System.currentTimeMillis();
            if (now - lastAuthorClickTime > 2000) {
                authorClickCount = 0;
            }
            lastAuthorClickTime = now;
            authorClickCount++;
            if (authorClickCount >= 5) {
                authorClickCount = 0;
                layoutTestSection.setVisibility(View.VISIBLE);
                Toast.makeText(this, "已进入功能测试（Test）", Toast.LENGTH_SHORT).show();
            }
        });

        tvContactEmail.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("email", "2814034633@qq.com"));
                Toast.makeText(this, "已复制邮箱：2814034633@qq.com", Toast.LENGTH_SHORT).show();
            }
        });

        setupTestButtons();
        setupTestSwitches();
        refreshSelectionStates();
    }

    private interface OnSwitchChanged {
        void onChanged(boolean isChecked);
    }

    /** 功能测试区：各功能的持久化开关（语音播报 / 首次引导 / 悬浮窗 / 通知） */
    private void setupTestSwitches() {
        LinearLayout container = findViewById(R.id.layoutTestSwitches);
        if (container == null) return;
        container.removeAllViews();

        addSwitchRow(container, "语音播报",
                "开启后打开应用自动播报今日天气",
                "已关闭：打开应用不再自动播报",
                AppSettings.isTtsEnabled(this), isChecked -> {
                    AppSettings.setTtsEnabled(this, isChecked);
                    if (isChecked) {
                        ttsManager.speak("语音播报已开启。");
                    } else {
                        ttsManager.stop();
                    }
                    Toast.makeText(this, isChecked ? "语音播报已开启" : "语音播报已关闭",
                            Toast.LENGTH_SHORT).show();
                });

        addSwitchRow(container, "首次使用引导",
                "开启后下次启动会弹出权限引导与新手提示",
                "已关闭：启动不再弹出权限引导与新手提示",
                AppSettings.isOnboardingEnabled(this), isChecked -> {
                    AppSettings.setOnboardingEnabled(this, isChecked);
                    if (isChecked) {
                        // 重新开启时重置完成标记，下次启动重新走一遍引导
                        AppSettings.setOnboardingDone(this, false);
                    }
                    Toast.makeText(this, isChecked ? "首次使用引导已开启（下次启动生效）" : "首次使用引导已关闭",
                            Toast.LENGTH_SHORT).show();
                });

        addSwitchRow(container, "极端天气悬浮窗",
                "检测到极端天气时弹卡片，每天最多一次，其余走通知",
                "已关闭：不再弹出悬浮窗卡片，全部走通知",
                AppSettings.isOverlayAlertEnabled(this), isChecked -> {
                    AppSettings.setOverlayAlertEnabled(this, isChecked);
                    Toast.makeText(this, isChecked ? "极端天气悬浮窗已开启" : "极端天气悬浮窗已关闭",
                            Toast.LENGTH_SHORT).show();
                });

        addSwitchRow(container, "极端天气通知",
                "检测到极端天气时，通知栏推送提醒",
                "已关闭：不再推送通知栏提醒",
                AppSettings.isNotifyAlertEnabled(this), isChecked -> {
                    AppSettings.setNotifyAlertEnabled(this, isChecked);
                    Toast.makeText(this, isChecked ? "极端天气通知已开启" : "极端天气通知已关闭",
                            Toast.LENGTH_SHORT).show();
                });
    }

    private void addSwitchRow(LinearLayout parent, String title, String onHint, String offHint,
                              boolean checked, OnSwitchChanged callback) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(8);
        row.setLayoutParams(rlp);
        row.setBackgroundColor(0xFFF3F3F3);
        row.setPadding(dp(14), dp(8), dp(10), dp(8));

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        textBox.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(0xFF111111);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        textBox.addView(tvTitle);

        final TextView tvHint = new TextView(this);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(2);
        tvHint.setLayoutParams(hlp);
        tvHint.setText(checked ? onHint : offHint);
        tvHint.setTextColor(0xFF666666);
        tvHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        textBox.addView(tvHint);

        row.addView(textBox);

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            tvHint.setText(isChecked ? onHint : offHint);
            callback.onChanged(isChecked);
        });
        row.addView(sw);

        parent.addView(row);
    }

    private void setupApiOptions() {
        String[] ids = new String[] {
                AppSettings.API_TENCENT,
                AppSettings.API_OPEN_METEO,
                AppSettings.API_OPEN_METEO_CMA,
                AppSettings.API_WTTR,
                AppSettings.API_SEVENTIMER,
                AppSettings.API_CUSTOM
        };
        apiOptionViews.clear();
        apiOptionIds.clear();
        layoutApiOptions.removeAllViews();

        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            TextView tv = new TextView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(8);
            tv.setLayoutParams(lp);
            tv.setPadding(dp(14), dp(10), dp(14), dp(10));
            tv.setText(AppSettings.getApiDisplayName(id));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tv.setOnClickListener(v -> {
                AppSettings.setSelectedApiId(this, id);
                if (!AppSettings.API_CUSTOM.equals(id)) {
                    AppSettings.setWeatherProvider(this, AppSettings.getApiDisplayName(id));
                    Toast.makeText(this, "已切换为：" + AppSettings.getApiDisplayName(id), Toast.LENGTH_SHORT).show();
                }
                refreshSelectionStates();
            });
            layoutApiOptions.addView(tv);
            apiOptionViews.add(tv);
            apiOptionIds.add(id);
        }
    }

    private void setupTestButtons() {
        LinearLayout container = findViewById(R.id.layoutTestButtons);
        String[][] tests = new String[][] {
                {"TEST: 极端高温（38°C 红色 + 闪烁5秒）", "test_extreme_heat"},
                {"TEST: 严寒大雪（-6°C 蓝色 + 闪烁5秒）", "test_extreme_cold"},
                {"TEST: 雷暴暴雨大风（绿色 + 高对比度提醒 + 闪烁5秒）", "test_extreme_storm"},
                {"TEST: 重新走一遍首次使用引导（权限 + 新手提示）", "test_onboarding"},
                {"TEST: 断网状态（顶部地区置灰禁止切换）", "test_offline_mode"},
                {"TEST: 数据严重过期（引导打开流量弹窗）", "test_expired_data"},
                {"TEST: 无 TTS 引擎（引导安装语音引擎弹窗）", "test_no_tts"},
                {"TEST: 立即语音播报今日天气", "test_speak_now"},
                {"TEST: 打开系统流量/网络开关面板", "test_open_data_panel"},
                {"恢复真实天气数据", "test_reset_real"}
        };

        int padH = dp(14);
        int padV = dp(11);
        for (int i = 0; i < tests.length; i++) {
            final String label = tests[i][0];
            final String action = tests[i][1];
            boolean isReset = "test_reset_real".equals(action);

            TextView btn = new TextView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(8);
            btn.setLayoutParams(lp);
            btn.setPadding(padH, padV, padH, padV);
            btn.setText(label);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            if (isReset) {
                btn.setBackgroundColor(0xFF111111);
                btn.setTextColor(0xFFFFFFFF);
                btn.setTypeface(null, Typeface.BOLD);
            } else {
                btn.setBackgroundColor(0xFFF3F3F3);
                btn.setTextColor(0xFF111111);
            }
            btn.setOnClickListener(v -> triggerTestInMain(action));
            container.addView(btn);
        }
    }

    private void triggerTestInMain(String testAction) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("xiao_test_action", testAction);
        startActivity(intent);
        finish();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void applyFontScale(float scale) {
        if (Math.abs(AppSettings.getFontScale(this) - scale) < 0.01f) return;
        AppSettings.setFontScale(this, scale);
        recreate();
    }

    private void applySpeechRate(float rate) {
        AppSettings.setSpeechRate(this, rate);
        ttsManager.setSpeechRate(rate);
        refreshSelectionStates();
        Toast.makeText(this, "播报语速已更新", Toast.LENGTH_SHORT).show();
    }

    private void refreshSelectionStates() {
        float curFont = AppSettings.getFontScale(this);
        styleOption(btnFontNormal, Math.abs(curFont - AppSettings.FONT_NORMAL) < 0.05f);
        styleOption(btnFontLarge, Math.abs(curFont - AppSettings.FONT_LARGE) < 0.05f);
        styleOption(btnFontXLarge, Math.abs(curFont - AppSettings.FONT_XLARGE) < 0.05f);
        styleOption(btnFontHuge, Math.abs(curFont - AppSettings.FONT_HUGE) < 0.05f);

        float curRate = AppSettings.getSpeechRate(this);
        styleOption(btnRateSlow, Math.abs(curRate - AppSettings.RATE_SLOW) < 0.05f);
        styleOption(btnRateNormal, Math.abs(curRate - AppSettings.RATE_NORMAL) < 0.05f);
        styleOption(btnRateFast, Math.abs(curRate - AppSettings.RATE_FAST) < 0.05f);

        String curApi = AppSettings.getSelectedApiId(this);
        for (int i = 0; i < apiOptionIds.size(); i++) {
            styleOption(apiOptionViews.get(i), apiOptionIds.get(i).equals(curApi));
        }
        layoutCustomApiBox.setVisibility(AppSettings.API_CUSTOM.equals(curApi) ? View.VISIBLE : View.GONE);
    }

    private void styleOption(TextView tv, boolean selected) {
        if (selected) {
            tv.setBackgroundColor(0xFF111111);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTypeface(null, Typeface.BOLD);
        } else {
            tv.setBackgroundColor(0xFFF3F3F3);
            tv.setTextColor(0xFF222222);
            tv.setTypeface(null, Typeface.NORMAL);
        }
    }

    @Override
    public void onTtsReady() {}

    @Override
    public void onTtsUnavailable(String reason) {}

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ttsManager != null) {
            ttsManager.shutdown();
        }
    }
}
