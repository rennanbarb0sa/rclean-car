package com.rennan.rcleancar;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Desativa (não apaga) os apps pesados que o Rennan aprovou.
 * Usa "pm disable-user" via root, então dá para reativar depois.
 */
final class Debloat {
    /** Nomes como aparecem na gaveta da central (aprovados em 07/12/2026; 0.9: Waze no lugar do Maps). */
    private static final Set<String> LABELS = new HashSet<>(Arrays.asList(
            "netflix", "youtube", "spotify", "chrome", "waze",
            "here wego", "net navi", "deepnity ai", "dab+"));

    /** Pacotes conhecidos dos mesmos apps, caso o nome na gaveta seja diferente. */
    private static final Set<String> PACKAGES = new HashSet<>(Arrays.asList(
            "com.netflix.mediaclient", "com.google.android.youtube", "com.spotify.music",
            "com.android.chrome", "com.waze", "com.here.app.maps"));

    /** Nunca desativar estes, mesmo que o nome bata. */
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            Shortcuts.PKG_YT_MUSIC, Shortcuts.PKG_MAPS, "org.videolan.vlc", "com.android.vending",
            "com.android.settings", "com.termux"));

    private static final Pattern SAFE_PKG = Pattern.compile("^[A-Za-z0-9_.]+$");
    private static final String PREFS = "debloat";

    private Debloat() {}

    static List<AppList.Entry> findTargets(Context c) {
        List<AppList.Entry> out = new ArrayList<>();
        for (AppList.Entry e : AppList.load(c, false)) {
            if (NEVER.contains(e.pkg) || e.pkg.equals(c.getPackageName())) continue;
            String label = e.label.trim().toLowerCase(new Locale("pt", "BR"));
            if (LABELS.contains(label) || PACKAGES.contains(e.pkg)) out.add(e);
        }
        return out;
    }

    /** @return quantos foram desativados. Rodar fora da thread principal. */
    static int disable(Context c, List<AppList.Entry> targets) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> done = new HashSet<>(p.getStringSet("disabled", new HashSet<>()));
        int count = 0;
        for (AppList.Entry e : targets) {
            if (!SAFE_PKG.matcher(e.pkg).matches()) continue;
            if (Root.run("pm disable-user --user 0 " + e.pkg, 30)) {
                done.add(e.pkg);
                count++;
            }
        }
        p.edit().putStringSet("disabled", done).apply();
        return count;
    }

    /** Reativa tudo que o RClean Car desativou. Rodar fora da thread principal. */
    static int reenableAll(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> done = new HashSet<>(p.getStringSet("disabled", new HashSet<>()));
        int count = 0;
        Set<String> left = new HashSet<>();
        for (String pkg : done) {
            if (SAFE_PKG.matcher(pkg).matches() && Root.run("pm enable " + pkg, 30)) count++;
            else left.add(pkg);
        }
        p.edit().putStringSet("disabled", left).apply();
        return count;
    }

    /** Comandos para desativar pelo ADB quando não há root. */
    static String adbCommands(List<AppList.Entry> targets) {
        StringBuilder sb = new StringBuilder();
        for (AppList.Entry e : targets) {
            if (!SAFE_PKG.matcher(e.pkg).matches()) continue;
            sb.append("adb shell pm disable-user --user 0 ").append(e.pkg).append("   # ").append(e.label).append('\n');
        }
        return sb.toString().trim();
    }

    static boolean wasPrompted(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("prompted", false);
    }

    static void setPrompted(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("prompted", true).apply();
    }
}
