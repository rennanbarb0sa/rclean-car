package com.rennan.rcleancar;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.provider.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Limpeza leve: fecha apps de usuário que ficaram em segundo plano.
 * Não mexe em apps do sistema (MCU, CAN bus, rádio, câmera, Bluetooth, CarPlay)
 * nem no que está tocando, no Google Maps, no YT Music ou nos atalhos da tela.
 */
final class Cleaner {
    private static final long MIN_INTERVAL_MS = 5 * 60 * 1000L;

    private Cleaner() {}

    /** Roda no máximo a cada 5 minutos, quando a tela inicial aparece. */
    static void maybeClean(Context c, Runnable done) {
        SharedPreferences p = c.getSharedPreferences("cleaner", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (now - p.getLong("last", 0) < MIN_INTERVAL_MS) return;
        p.edit().putLong("last", now).apply();
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            clean(app);
            if (done != null) done.run();
        }).start();
    }

    static int clean(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        PackageManager pm = c.getPackageManager();
        Set<String> keep = protectedPackages(c);
        int count = 0;
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if ((ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) continue;
            if ((ai.flags & ApplicationInfo.FLAG_STOPPED) != 0) continue; // já está fechado
            if (keep.contains(ai.packageName)) continue;
            try {
                am.killBackgroundProcesses(ai.packageName);
                count++;
            } catch (Exception ignored) { }
        }
        return count;
    }

    private static Set<String> protectedPackages(Context c) {
        Set<String> keep = new HashSet<>();
        keep.add(c.getPackageName());
        keep.add(Shortcuts.PKG_MAPS); // nunca fecha a navegação
        keep.add(Shortcuts.PKG_YT_MUSIC);
        keep.add("com.termux");
        // Último app de música (o Bluetooth retoma por ele): nunca fecha, para a música não parar.
        String lastMedia = c.getSharedPreferences("media", Context.MODE_PRIVATE).getString("pkg", null);
        if (lastMedia != null) keep.add(lastMedia);

        Shortcuts s = new Shortcuts(c);
        for (String slot : new String[]{Shortcuts.NAV, Shortcuts.AUTO, Shortcuts.MUSIC, Shortcuts.BLUETOOTH,
                Shortcuts.RADIO, Shortcuts.VIDEOS}) {
            String pkg = s.packageFor(slot);
            if (pkg != null) keep.add(pkg);
        }

        String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (ime != null && ime.contains("/")) keep.add(ime.substring(0, ime.indexOf('/')));

        try {
            MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
            List<MediaController> sessions = msm.getActiveSessions(new ComponentName(c, MediaListener.class));
            for (MediaController mc : sessions) keep.add(mc.getPackageName());
        } catch (SecurityException ignored) { }
        return keep;
    }
}
