package com.rennan.rcleancar;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.provider.Settings;

/**
 * Os 6 botões da grade. Cada um tem um app padrão e pode ser trocado
 * segurando o botão na tela inicial.
 */
final class Shortcuts {
    static final String AUTO = "auto";
    static final String MUSIC = "music";
    static final String BLUETOOTH = "bluetooth";
    static final String RADIO = "radio";
    static final String VIDEOS = "videos";
    static final String APPS = "apps";

    static final String PKG_YT_MUSIC = "com.google.android.apps.youtube.music";
    static final String PKG_WAZE = "com.waze";

    // Apps de CarPlay/Android Auto e rádio mais comuns nessas centrais chinesas.
    // Se nenhum for o da sua, segure o botão e escolha.
    private static final String[] AUTO_CANDIDATES = {
            "com.zjinnova.zlink", "com.carletter.car", "com.suding.speedplay",
            "com.autokit.android", "net.easyconn", "com.syu.carlink",
            "com.ts.carplay", "com.fyt.carlink", "com.android.carlink"
    };
    private static final String[] RADIO_CANDIDATES = {
            "com.syu.radio", "com.android.fmradio", "com.ts.radio",
            "com.microntek.radio", "com.fyt.radio", "com.car.radio", "com.android.radio"
    };
    private static final String[] VIDEO_CANDIDATES = {
            "org.videolan.vlc", "com.mxtech.videoplayer.ad"
    };

    private final Context ctx;
    private final SharedPreferences prefs;

    Shortcuts(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences("shortcuts", Context.MODE_PRIVATE);
    }

    String label(String slot) {
        switch (slot) {
            case AUTO: return ctx.getString(R.string.label_auto);
            case MUSIC: return ctx.getString(R.string.label_music);
            case BLUETOOTH: return ctx.getString(R.string.label_bt);
            case RADIO: return ctx.getString(R.string.label_radio);
            case VIDEOS: return ctx.getString(R.string.label_videos);
            default: return ctx.getString(R.string.label_apps);
        }
    }

    /** Pacote escolhido pelo usuário ou o padrão instalado (pode ser null). */
    String packageFor(String slot) {
        String chosen = prefs.getString(slot, null);
        if (chosen != null && AppList.isInstalled(ctx, chosen)) return chosen;
        switch (slot) {
            case AUTO: return firstInstalled(AUTO_CANDIDATES);
            case MUSIC: return AppList.isInstalled(ctx, PKG_YT_MUSIC) ? PKG_YT_MUSIC : null;
            case RADIO: return firstInstalled(RADIO_CANDIDATES);
            case VIDEOS: return firstInstalled(VIDEO_CANDIDATES);
            default: return null; // Bluetooth usa a tela do sistema; Apps abre a gaveta
        }
    }

    Intent intentFor(String slot) {
        if (APPS.equals(slot)) return new Intent(ctx, AppsActivity.class);
        String pkg = packageFor(slot);
        if (pkg != null) {
            Intent it = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (it != null) {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                return it;
            }
        }
        if (BLUETOOTH.equals(slot)) {
            return new Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return null;
    }

    Drawable icon(String slot) {
        if (!APPS.equals(slot)) {
            String pkg = packageFor(slot);
            Drawable d = pkg != null ? AppList.iconOf(ctx, pkg) : null;
            if (d != null) return d;
        }
        int res;
        switch (slot) {
            case AUTO: res = android.R.drawable.ic_menu_directions; break;
            case MUSIC: res = android.R.drawable.ic_media_play; break;
            case BLUETOOTH: res = android.R.drawable.stat_sys_data_bluetooth; break;
            case RADIO: res = android.R.drawable.ic_lock_silent_mode_off; break;
            case VIDEOS: res = android.R.drawable.ic_menu_slideshow; break;
            default: res = android.R.drawable.ic_menu_sort_by_size; break;
        }
        Drawable d = ctx.getDrawable(res).mutate();
        d.setTint(ctx.getColor(R.color.text));
        return d;
    }

    void set(String slot, String pkg) {
        prefs.edit().putString(slot, pkg).apply();
    }

    void reset(String slot) {
        prefs.edit().remove(slot).apply();
    }

    private String firstInstalled(String[] pkgs) {
        for (String p : pkgs) if (AppList.isInstalled(ctx, p)) return p;
        return null;
    }
}
