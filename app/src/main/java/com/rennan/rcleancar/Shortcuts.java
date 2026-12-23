package com.rennan.rcleancar;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.provider.Settings;

/**
 * Atalhos da barra lateral e da grade de apps. Cada um tem um app padrão e pode ser
 * trocado segurando o botão na tela inicial.
 */
final class Shortcuts {
    static final String AUTO = "auto";
    static final String MUSIC = "music";
    static final String BLUETOOTH = "bluetooth";
    static final String RADIO = "radio";
    static final String VIDEOS = "videos";
    static final String APPS = "apps";
    static final String NAV = "nav";
    static final String SETTINGS = "settings";

    static final String PKG_YT_MUSIC = "com.google.android.apps.youtube.music";
    static final String PKG_MAPS = "com.google.android.apps.maps";
    static final String PKG_VLC = "org.videolan.vlc";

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
            case NAV: return "Google Maps";
            case SETTINGS: return ctx.getString(R.string.label_settings);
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
            case NAV: return AppList.isInstalled(ctx, PKG_MAPS) ? PKG_MAPS : null;
            case VIDEOS: return AppList.isInstalled(ctx, PKG_VLC) ? PKG_VLC : null; // sem VLC: tela própria
            default: return null; // Bluetooth usa a tela do sistema; Vídeos usa a tela própria; Apps abre a gaveta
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
        if (VIDEOS.equals(slot)) return new Intent(ctx, VideosActivity.class);
        if (SETTINGS.equals(slot)) return new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return null;
    }

    /** Ícones da barra lateral (v0.9): desenhos simples coloridos, sem fundo. */
    Drawable sideIcon(String slot) {
        int res;
        switch (slot) {
            case NAV: res = R.drawable.ic_side_maps; break;
            case AUTO: res = R.drawable.ic_side_auto; break;
            case MUSIC: res = R.drawable.ic_side_music; break;
            case VIDEOS: res = R.drawable.ic_side_vlc; break;
            case SETTINGS: res = R.drawable.ic_side_settings; break;
            default: return icon(slot);
        }
        return ctx.getDrawable(res);
    }

    /** O usuário trocou o app deste atalho? (então mostra o ícone do app escolhido) */
    boolean isCustom(String slot) {
        String chosen = prefs.getString(slot, null);
        return chosen != null && AppList.isInstalled(ctx, chosen);
    }

    /** Ícones próprios do RClean Car (v0.4), grandes e sem quadrado. */
    Drawable icon(String slot) {
        int res;
        switch (slot) {
            case AUTO: res = R.drawable.ic_tile_auto; break;
            case MUSIC: res = R.drawable.ic_tile_ytm; break;
            case BLUETOOTH: res = R.drawable.ic_tile_bt; break;
            case RADIO: res = R.drawable.ic_tile_radio; break;
            case VIDEOS: res = R.drawable.ic_tile_videos; break;
            case NAV: res = R.drawable.ic_tile_nav; break;
            default: res = R.drawable.ic_tile_apps; break;
        }
        return ctx.getDrawable(res);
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
