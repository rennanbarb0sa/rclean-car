package com.rennan.rcleancar;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

/**
 * Três destinos favoritos da tela inicial. Casa e Trabalho usam os favoritos do próprio Waze
 * enquanto o endereço estiver vazio; o terceiro precisa de um endereço.
 */
final class Destinos {
    static final int COUNT = 3;
    private static final String[] DEFAULT_NAMES = {"Casa", "Trabalho", "Mãe"};
    private static final String[] WAZE_FAVORITE = {"home", "work", null};

    private Destinos() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("destinos", Context.MODE_PRIVATE);
    }

    static String name(Context c, int i) {
        String n = prefs(c).getString("nome" + i, null);
        return n == null || n.trim().isEmpty() ? DEFAULT_NAMES[i] : n.trim();
    }

    static String address(Context c, int i) {
        return prefs(c).getString("end" + i, "").trim();
    }

    static boolean usesWazeFavorite(int i) {
        return WAZE_FAVORITE[i] != null;
    }

    static void save(Context c, int i, String name, String address) {
        prefs(c).edit().putString("nome" + i, name == null ? "" : name.trim())
                .putString("end" + i, address == null ? "" : address.trim()).apply();
    }

    /** Intent do Waze já navegando; null se o destino ainda não tem endereço. */
    static Intent wazeIntent(Context c, int i) {
        String addr = address(c, i);
        String url;
        if (!addr.isEmpty()) url = "waze://?q=" + Uri.encode(addr) + "&navigate=yes";
        else if (WAZE_FAVORITE[i] != null) url = "waze://?favorite=" + WAZE_FAVORITE[i] + "&navigate=yes";
        else return null;
        return new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
