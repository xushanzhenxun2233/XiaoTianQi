package com.xiafengguan;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * 极端天气提醒：悬浮窗（顶部卡片 + “我知道了”）与通知栏提醒。
 * 两者都依赖首次使用引导里申请到的权限，未授权时自动降级跳过，不抛异常。
 */
public class ExtremeWeatherAlert {

    private static final String CHANNEL_ID = "extreme_weather_alerts";
    private static final int NOTIFICATION_ID = 20260101;

    private final Context context;
    private WindowManager windowManager;
    private View overlayView;
    private boolean showing = false;

    public ExtremeWeatherAlert(Context context) {
        this.context = context.getApplicationContext();
    }

    /** 悬浮窗权限是否已授予 */
    public static boolean canDrawOverlay(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(ctx);
        }
        return true;
    }

    /** 通知权限（Android 13+ 需运行时授权）是否可用 */
    public static boolean canPostNotification(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.areNotificationsEnabled();
    }

    /** 悬浮窗展示极端天气类别，底部“我知道了”关闭 */
    public void showOverlay(String hazardText) {
        if (!canDrawOverlay(context)) return;
        if (windowManager == null) {
            windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        }
        if (windowManager == null) return;
        dismissOverlay();

        View view = LayoutInflater.from(context).inflate(R.layout.overlay_extreme_alert, null);
        TextView tvDetail = view.findViewById(R.id.tvOverlayDetail);
        if (tvDetail != null) {
            tvDetail.setText(hazardText);
        }
        View btnOk = view.findViewById(R.id.btnOverlayOk);
        if (btnOk != null) {
            btnOk.setOnClickListener(v -> dismissOverlay());
        }

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(44);

        try {
            windowManager.addView(view, lp);
            overlayView = view;
            showing = true;
        } catch (Exception ignored) {
            overlayView = null;
            showing = false;
        }
    }

    public void dismissOverlay() {
        if (overlayView == null || windowManager == null) {
            overlayView = null;
            showing = false;
            return;
        }
        try {
            windowManager.removeView(overlayView);
        } catch (Exception ignored) {
        }
        overlayView = null;
        showing = false;
    }

    public boolean isShowing() {
        return showing;
    }

    /** 通知中心弹出极端天气提醒，点击可回到 App */
    public void postNotification(String hazardText) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "极端天气提醒", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("出现高温、严寒、暴雨、雷暴、大风等极端天气时提醒");
            channel.enableVibration(true);
            nm.createNotificationChannel(channel);
        }
        if (!canPostNotification(context)) return;

        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(context, 0, intent, piFlags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
        }
        builder.setSmallIcon(R.drawable.ic_alert)
                .setContentTitle("极端天气提醒")
                .setContentText(hazardText)
                .setStyle(new Notification.BigTextStyle().bigText(hazardText))
                .setPriority(Notification.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        try {
            nm.notify(NOTIFICATION_ID, builder.build());
        } catch (Exception ignored) {
        }
    }

    private int overlayWindowType() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        }
        return WindowManager.LayoutParams.TYPE_PHONE;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
