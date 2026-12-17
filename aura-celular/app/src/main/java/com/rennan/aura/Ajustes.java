package com.rennan.aura;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Ajustes da Aura do celular (ficam só no celular). */
final class Ajustes {
    private Ajustes() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("aura", Context.MODE_PRIVATE);
    }

    // ---------- Gemini ----------

    static String key(Context c) {
        return p(c).getString("gemini_key", "").trim();
    }

    static void setKey(Context c, String k) {
        p(c).edit().putString("gemini_key", k == null ? "" : k.trim()).apply();
    }

    static String voice(Context c) {
        return p(c).getString("voz", "Kore");
    }

    static String model(Context c) {
        return p(c).getString("modelo_live", "gemini-2.5-flash-native-audio-latest");
    }

    /** Formato da chave: a antiga (AIza…) ou a nova do AI Studio (AQ.…). */
    static boolean looksLikeKey(String k) {
        if (k == null || k.length() < 30 || k.length() > 400) return false;
        if (!k.matches("[A-Za-z0-9._\\-]+")) return false;
        return k.startsWith("AIza") || k.startsWith("AQ.");
    }

    static String masked(String k) {
        if (k == null || k.length() < 10) return "";
        return k.substring(0, 4) + "••••••••••••" + k.substring(k.length() - 3);
    }

    // ---------- quando ouvir ----------

    /** A Aura ligada (o serviço deve estar rodando). */
    static boolean enabled(Context c) {
        return p(c).getBoolean("ligada", false);
    }

    static void setEnabled(Context c, boolean on) {
        p(c).edit().putBoolean("ligada", on).apply();
    }

    /** Endereços Bluetooth do carro (escolhidos na tela). */
    static Set<String> carDevices(Context c) {
        return new HashSet<>(p(c).getStringSet("carros", new HashSet<>()));
    }

    static void setCarDevices(Context c, Set<String> addrs) {
        p(c).edit().putStringSet("carros", new HashSet<>(addrs)).apply();
    }

    /** Ouvir o "Aura" sempre, não só no carro (para testar em casa). */
    static boolean alwaysListen(Context c) {
        return p(c).getBoolean("sempre", false);
    }

    static void setAlwaysListen(Context c, boolean on) {
        p(c).edit().putBoolean("sempre", on).apply();
    }

    /** Sensibilidade do "Aura": 0 baixa, 1 média (padrão), 2 alta. */
    static int sensitivity(Context c) {
        return p(c).getInt("sensibilidade", 1);
    }

    static void setSensitivity(Context c, int s) {
        p(c).edit().putInt("sensibilidade", s).apply();
    }

    /** Confiança mínima do Vosk para aceitar o "Aura", conforme a sensibilidade. */
    static double minConfidence(Context c) {
        switch (sensitivity(c)) {
            case 0: return 0.75;
            case 2: return 0.45;
            default: return 0.60;
        }
    }

    // ---------- texto ----------

    static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        n = n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        n = n.replaceAll("^(a|o|minha|meu|para|pra|pro) ", "");
        return n;
    }
}
