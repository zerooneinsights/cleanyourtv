package com.gathin.tvhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * config.xml show_overlay_clock: a small clock in the top-right corner over every app, hidden while Home is on
 * screen (Home has its own), with "INVERTER" in a red box before it for as long as the mains is out
 * (PowerMonitor). Needs the overlay app-op, granted once over ADB:
 * appops set com.gathin.tvhome SYSTEM_ALERT_WINDOW allow
 * A foreground service, so Android 8+ does not stop it while another app is in front.
 */
public final class OverlayClockService extends Service {
    private static final String CHANNEL = "overlay_clock";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** True while MainActivity is resumed. Read and written on the main thread only. */
    private static boolean homeVisible;
    private static OverlayClockService running;

    private WindowManager wm;
    /** The inverter message, then the clock, on one line: below the clock it would cover apps' own corner logos. */
    private LinearLayout overlay;
    private TextView inverter;
    private PowerMonitor power;

    /** Starts the service when the switch is on and the overlay app-op is granted; safe to call repeatedly. */
    static void start(Context ctx) {
        if (running != null || !ctx.getResources().getBoolean(R.bool.show_overlay_clock)) return;
        if (!Settings.canDrawOverlays(ctx)) return;
        ctx.startForegroundService(new Intent(ctx, OverlayClockService.class));
    }

    /** MainActivity's onResume and onPause: the overlay steps aside while Home's own clock is showing. */
    static void setHomeVisible(boolean visible) {
        homeVisible = visible;
        if (running != null) running.applyVisibility();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.app_name),
                NotificationManager.IMPORTANCE_MIN));
        startForeground(1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(getString(R.string.app_name))
                .build());

        TextClock clock = new TextClock(this);
        boolean is24 = ClockFormat.is24(this, Config.load(this).clockFormat);
        clock.setFormat12Hour(is24 ? "HH:mm" : "h:mm a");
        clock.setFormat24Hour(is24 ? "HH:mm" : "h:mm a");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, getResources().getInteger(R.integer.overlay_clock_sp));
        clock.setTextColor(0xCCFFFFFF);
        // A soft shadow keeps it readable over white scenes without a box around it.
        clock.setShadowLayer(4f, 0f, 1f, 0xCC000000);

        inverter = new TextView(this);
        inverter.setText("INVERTER");
        inverter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        inverter.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        inverter.setTextColor(0xFFFFFFFF);
        inverter.setIncludeFontPadding(false);
        // An alert: white on solid red with a thin white edge, so it reads over any picture.
        float dp = getResources().getDisplayMetrics().density;
        inverter.setPadding(Math.round(11 * dp), Math.round(5 * dp), Math.round(11 * dp), Math.round(5 * dp));
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setColor(0xFFD32F2F);
        box.setCornerRadius(6 * dp);
        box.setStroke(Math.max(1, Math.round(dp)), 0xE6FFFFFF);
        inverter.setBackground(box);
        inverter.setVisibility(View.GONE);

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.HORIZONTAL);
        // Room for the box all the time, so the clock doesn't move when it comes and goes.
        overlay.setGravity(Gravity.CENTER_VERTICAL);
        overlay.setMinimumHeight(Math.round(28 * dp));
        LinearLayout.LayoutParams before = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        before.setMarginEnd(Math.round(10 * getResources().getDisplayMetrics().density));
        overlay.addView(inverter, before);
        overlay.addView(clock, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        float density = getResources().getDisplayMetrics().density;
        lp.x = Math.round(24 * density);
        lp.y = Math.round(8 * density);
        wm = getSystemService(WindowManager.class);
        wm.addView(overlay, lp);
        running = this;
        applyVisibility();
        power = new PowerMonitor(this, () -> {
            if (inverter != null) {
                inverter.setVisibility(PowerMonitor.state() == PowerState.INVERTER ? View.VISIBLE : View.GONE);
            }
        });
        power.start();
    }

    private void applyVisibility() {
        MAIN.post(() -> { if (overlay != null) overlay.setVisibility(homeVisible ? View.GONE : View.VISIBLE); });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = null;
        if (power != null) power.stop();
        if (overlay != null) wm.removeView(overlay);
        overlay = null;
        inverter = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
