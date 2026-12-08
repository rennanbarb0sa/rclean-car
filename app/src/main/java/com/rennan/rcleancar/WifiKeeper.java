package com.rennan.rcleancar;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

/**
 * "Wi-Fi sempre ativo": segura o Wi-Fi acordado (sem economia de energia) e,
 * se cair, pede para reconectar sozinho. Roda enquanto o RClean Car estiver aberto.
 */
final class WifiKeeper {
    private static final long CHECK_MS = 15000;
    private static WifiManager.WifiLock lock;
    private static Handler handler;
    private static Context app;
    private static int misses;

    private WifiKeeper() {}

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences("wifi", Context.MODE_PRIVATE).getBoolean("keep", true);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences("wifi", Context.MODE_PRIVATE).edit().putBoolean("keep", on).apply();
        if (on) start(c);
        else stop();
    }

    @SuppressWarnings("deprecation")
    static synchronized void start(Context c) {
        if (!isEnabled(c)) return;
        app = c.getApplicationContext();
        WifiManager wm = app.getSystemService(WifiManager.class);
        if (wm == null) return;
        if (lock == null) {
            lock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "rclean:wifi");
            lock.setReferenceCounted(false);
        }
        if (!lock.isHeld()) lock.acquire();
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            handler.postDelayed(WifiKeeper::check, CHECK_MS);
        }
    }

    static synchronized void stop() {
        if (lock != null && lock.isHeld()) lock.release();
        if (handler != null) handler.removeCallbacksAndMessages(null);
        handler = null;
    }

    @SuppressWarnings("deprecation")
    private static void check() {
        Handler h = handler;
        if (h == null || app == null) return;
        try {
            WifiManager wm = app.getSystemService(WifiManager.class);
            if (wm != null && wm.isWifiEnabled() && !wifiConnected()) {
                misses++;
                // Na primeira falha pede reconexão; se continuar, desliga/religa o rádio (a cada ~1 min).
                if (misses == 1 || misses % 4 == 0) wm.reconnect();
                if (misses % 8 == 0) {
                    wm.disconnect();
                    wm.reconnect();
                }
            } else {
                misses = 0;
            }
        } catch (Exception ignored) { }
        h.postDelayed(WifiKeeper::check, CHECK_MS);
    }

    static boolean wifiConnected() {
        try {
            ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }
}
