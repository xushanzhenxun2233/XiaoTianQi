package com.xiafengguan;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.util.DisplayMetrics;

public final class AppSettings {

    private static final String PREFS_NAME = "xiao_app_settings";
    private static final String KEY_FONT_SCALE = "app_font_scale";
    private static final String KEY_SPEECH_RATE = "tts_speech_rate";
    private static final String KEY_TTS_ENABLED = "tts_enabled";
    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_ONBOARDING_ENABLED = "onboarding_enabled";
    private static final String KEY_OVERLAY_ALERT_ENABLED = "extreme_overlay_enabled";
    private static final String KEY_NOTIFY_ALERT_ENABLED = "extreme_notify_enabled";
    private static final String KEY_LAST_OVERLAY_DATE = "last_overlay_date";
    private static final String KEY_LAST_ALERT_TEXT = "last_alert_text";
    private static final String KEY_LAST_ALERT_AT = "last_alert_at";
    private static final String KEY_PROVIDER = "weather_provider_name";
    private static final String KEY_API_ID = "selected_weather_api_id";
    private static final String KEY_CUSTOM_API_URL = "custom_weather_api_url";

    public static final String API_TENCENT = "tencent";
    public static final String API_OPEN_METEO = "open_meteo";
    public static final String API_OPEN_METEO_CMA = "open_meteo_cma";
    public static final String API_WTTR = "wttr";
    public static final String API_SEVENTIMER = "seventimer";
    public static final String API_CUSTOM = "custom";

    public static final float FONT_NORMAL = 0.95f;
    public static final float FONT_LARGE = 1.15f;     // 默认更大更清晰
    public static final float FONT_XLARGE = 1.30f;
    public static final float FONT_HUGE = 1.45f;

    public static final float RATE_SLOW = 0.75f;
    public static final float RATE_NORMAL = 0.95f;
    public static final float RATE_FAST = 1.20f;

    private AppSettings() {}

    public static float getFontScale(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getFloat(KEY_FONT_SCALE, FONT_LARGE);
    }

    public static void setFontScale(Context context, float scale) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putFloat(KEY_FONT_SCALE, scale)
                .apply();
    }

    public static float getSpeechRate(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getFloat(KEY_SPEECH_RATE, RATE_NORMAL);
    }

    public static void setSpeechRate(Context context, float rate) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putFloat(KEY_SPEECH_RATE, rate)
                .apply();
    }

    /**
     * 语音播报总开关（设置页“功能测试”里可切换）：
     * 关闭后打开应用不再自动播报，主页顶部的“开启播报”仍可临时手动播报一次。
     */
    public static boolean isTtsEnabled(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_TTS_ENABLED, true);
    }

    public static void setTtsEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_TTS_ENABLED, enabled)
                .apply();
    }

    /** 首次使用引导（定位/通知/悬浮窗权限 + 新手提示）是否已完成 */
    public static boolean isOnboardingDone(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ONBOARDING_DONE, false);
    }

    public static void setOnboardingDone(Context context, boolean done) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ONBOARDING_DONE, done)
                .apply();
    }

    /** 首次使用引导（权限引导 + 新手提示）总开关 */
    public static boolean isOnboardingEnabled(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ONBOARDING_ENABLED, true);
    }

    public static void setOnboardingEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ONBOARDING_ENABLED, enabled)
                .apply();
    }

    /** 极端天气悬浮窗提醒开关 */
    public static boolean isOverlayAlertEnabled(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_OVERLAY_ALERT_ENABLED, true);
    }

    public static void setOverlayAlertEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_OVERLAY_ALERT_ENABLED, enabled)
                .apply();
    }

    /** 极端天气通知栏提醒开关 */
    public static boolean isNotifyAlertEnabled(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_NOTIFY_ALERT_ENABLED, true);
    }

    public static void setNotifyAlertEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_NOTIFY_ALERT_ENABLED, enabled)
                .apply();
    }

    /** 记录最近一次弹出极端天气悬浮窗的日期（yyyy-MM-dd），用于「每天最多一次」限制 */
    public static String getLastOverlayDate(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_OVERLAY_DATE, "");
    }

    public static void setLastOverlayDate(Context context, String date) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_OVERLAY_DATE, date != null ? date : "")
                .apply();
    }

    /** 上次极端天气提醒的文本与时间，用于跨启动去重（同内容 2 小时内不重复通知） */
    public static String getLastAlertText(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_ALERT_TEXT, "");
    }

    public static long getLastAlertAt(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_ALERT_AT, 0L);
    }

    public static void setLastAlert(Context context, String text, long at) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_ALERT_TEXT, text != null ? text : "")
                .putLong(KEY_LAST_ALERT_AT, at)
                .apply();
    }

    public static String getWeatherProvider(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PROVIDER, "腾讯天气（中国大陆直连）");
    }

    public static void setWeatherProvider(Context context, String provider) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PROVIDER, provider)
                .apply();
    }

    public static String getSelectedApiId(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_API_ID, API_TENCENT);
    }

    public static void setSelectedApiId(Context context, String apiId) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_API_ID, apiId)
                .apply();
    }

    public static String getCustomApiUrl(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CUSTOM_API_URL, "");
    }

    public static void setCustomApiUrl(Context context, String url) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CUSTOM_API_URL, url != null ? url.trim() : "")
                .apply();
    }

    public static String getApiDisplayName(String apiId) {
        if (API_OPEN_METEO.equals(apiId)) return "Open-Meteo — 全球覆盖，支持10天预报";
        if (API_OPEN_METEO_CMA.equals(apiId)) return "Open-Meteo CMA — 中国气象局数值模型";
        if (API_WTTR.equals(apiId)) return "wttr.in — 免Key，实时体感与湿度全";
        if (API_SEVENTIMER.equals(apiId)) return "7Timer! — 极简轻量最省流量";
        if (API_CUSTOM.equals(apiId)) return "自定义 API — 自由接入第三方接口";
        return "腾讯天气 — 国内直连最快，支持县级市";
    }

    /**
     * 同时锁定系统“显示大小（densityDpi）”与“字体大小（fontScale）”，
     * 避免系统调到最大显示+最大字体时挤压布局导致按钮或内容消失；
     * 全 App 文字大小严格只由本软件内部设置控制。
     */
    public static Context wrapContext(Context base) {
        float appScale = getFontScale(base);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        if (DisplayMetrics.DENSITY_DEVICE_STABLE > 0) {
            config.densityDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
        }
        config.fontScale = appScale;
        return base.createConfigurationContext(config);
    }
}
