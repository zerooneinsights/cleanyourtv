package com.gathin.tvhome;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.RouteInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Says over any app when the mains fails (the TV then runs on the inverter) and when it's back, by watching a smart
 * plug on a mains-only socket (PowerState). power.plug in launcher/local.properties is the plug's address on the home
 * network; empty turns this off. Runs in OverlayClockService, so it goes on while another app is in front; the router
 * has to be on the inverter too. Only asks whether the plug is there: it never controls it.
 */
final class PowerMonitor {
    private static final long EVERY_MS = 5_000L;
    private static final long RECHECK_MS = 2_000L;
    private static final int TIMEOUT_MS = 2_000;
    /** The port Tuya-made plugs (Wipro among them) answer on at home; asked only when a ping gets no reply. */
    private static final int PLUG_PORT = 6668;
    private static final long POPUP_MS = 10_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // For Home, main thread only.
    private static int state = PowerState.UNKNOWN;
    private static long since;
    private static Runnable homeListener;

    static int state() {
        return state;
    }

    static long since() {
        return since;
    }

    /** Home's onResume (its refresh) and onPause (null). */
    static void setHomeListener(Runnable listener) {
        homeListener = listener;
        if (listener != null) listener.run();
    }

    private final Context ctx;
    private final String plug;
    /** The overlay's refresh, on the main thread after every change. */
    private final Runnable onChange;
    private final PowerState power = new PowerState();
    private HandlerThread thread;
    private volatile Handler bg;
    private TextView popup;
    private final Runnable hidePopup = this::removePopup;

    PowerMonitor(Context ctx, Runnable onChange) {
        this.ctx = ctx;
        this.onChange = onChange;
        plug = ctx.getString(R.string.power_plug_local).trim();
    }

    void start() {
        if (plug.isEmpty() || thread != null) return;
        thread = new HandlerThread("power");
        thread.start();
        Handler h = new Handler(thread.getLooper());
        bg = h;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (bg != h) return;
                boolean there = answers(plug, PLUG_PORT);
                boolean router = there || routerAnswers();
                int before = power.state();
                if (power.check(there, router, System.currentTimeMillis())) {
                    int now = power.state();
                    long from = power.since(), cut = power.lastCut();
                    MAIN.post(() -> { if (bg == h) changed(before, now, from, cut); });
                }
                if (bg == h) h.postDelayed(this, power.missing() ? RECHECK_MS : EVERY_MS);
            }
        });
    }

    void stop() {
        if (thread == null) return;
        bg.removeCallbacksAndMessages(null);
        bg = null;
        thread.quit();
        thread = null;
        removePopup();
        state = PowerState.UNKNOWN;
        onChange.run();
        if (homeListener != null) homeListener.run();
    }

    // ---- checking --------------------------------------------------------------------------------

    /** A ping, or else any reply on the port: a refusal comes from a device that's on as well. */
    private static boolean answers(String host, int port) {
        try {
            if (InetAddress.getByName(host).isReachable(TIMEOUT_MS)) return true;
        } catch (IOException ignored) {
            // Asked on the port instead.
        }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            return true;
        } catch (IOException e) {
            return String.valueOf(e.getMessage()).contains("ECONNREFUSED");
        }
    }

    private boolean routerAnswers() {
        ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
        Network net = cm == null ? null : cm.getActiveNetwork();
        LinkProperties link = net == null ? null : cm.getLinkProperties(net);
        if (link == null) return false;
        for (RouteInfo r : link.getRoutes()) {
            if (r.isDefaultRoute() && r.getGateway() instanceof java.net.Inet4Address) {
                return answers(r.getGateway().getHostAddress(), 80);
            }
        }
        return false;
    }

    // ---- saying so -------------------------------------------------------------------------------

    private void changed(int before, int now, long from, long cut) {
        state = now;
        since = from;
        onChange.run();
        if (homeListener != null) homeListener.run();
        if (now == PowerState.INVERTER) {
            showPopup("POWER CUT: TV Running on inverter backup", 0xF2B91C1C);
        } else if (before == PowerState.INVERTER) {
            showPopup("Mains power is back · was out for " + PowerState.duration(cut), 0xF215803D);
        }
    }

    private void showPopup(String text, int color) {
        removePopup();
        if (!android.provider.Settings.canDrawOverlays(ctx)) return;
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTextColor(0xFFFFFFFF);
        t.setPadding(Math.round(24 * d), Math.round(13 * d), Math.round(24 * d), Math.round(13 * d));
        GradientDrawable bgShape = new GradientDrawable();
        bgShape.setColor(color);
        bgShape.setCornerRadius(26 * d);
        t.setBackground(bgShape);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Math.round(48 * d);
        ctx.getSystemService(WindowManager.class).addView(t, lp);
        popup = t;
        t.setAlpha(0f);
        t.setTranslationY(20 * d);
        t.animate().alpha(1f).translationY(0f).setDuration(300).start();
        MAIN.postDelayed(hidePopup, POPUP_MS);
    }

    private void removePopup() {
        MAIN.removeCallbacks(hidePopup);
        if (popup == null) return;
        ctx.getSystemService(WindowManager.class).removeView(popup);
        popup = null;
    }
}
