package com.rennan.rcleancar;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Configurações da Aura e contatos favoritos (ficam só na central).
 * O arquivo de preferências continua se chamando "jarvis" para não perder a chave do
 * Gemini e os contatos que já estavam salvos.
 */
final class Aura {
    private static final String PREFS = "jarvis";

    private Aura() {}

    static final class Contact {
        final String name;
        final String number;

        Contact(String name, String number) {
            this.name = name;
            this.number = number;
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context c) {
        return prefs(c).getBoolean("enabled", true);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("enabled", on).apply();
    }

    /** Modo econômico (padrão ligado): espera 1 min depois de ligar e não ouve durante vídeos. */
    static boolean isEco(Context c) {
        return prefs(c).getBoolean("eco", true);
    }

    static void setEco(Context c, boolean on) {
        prefs(c).edit().putBoolean("eco", on).apply();
    }

    private static final long ECO_BOOT_DELAY_MS = 60_000L;
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Liga o serviço de escuta, se a Aura estiver ativa e pronta. */
    static void startIfReady(Context c) {
        final Context app = c.getApplicationContext();
        if (!isEnabled(app) || !VoskModel.isInstalled(app) || !hasMic(app)) return;
        long sinceBoot = android.os.SystemClock.elapsedRealtime();
        if (isEco(app) && sinceBoot < ECO_BOOT_DELAY_MS) {
            // Central acabou de ligar: deixa a tela inicial, o Bluetooth e a música subirem primeiro.
            MAIN.removeCallbacksAndMessages(null);
            MAIN.postDelayed(() -> startIfReady(app), ECO_BOOT_DELAY_MS - sinceBoot + 500);
            return;
        }
        Intent it = new Intent(app, AuraService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(it);
            else app.startService(it);
        } catch (Exception ignored) { }
    }

    static void stop(Context c) {
        c.getApplicationContext().stopService(new Intent(c.getApplicationContext(), AuraService.class));
    }

    // ---------- Gemini Live (online) ----------

    static String key(Context c) {
        return prefs(c).getString("gemini_key", "").trim();
    }

    static void setKey(Context c, String k) {
        prefs(c).edit().putString("gemini_key", k == null ? "" : k.trim()).apply();
    }

    /** Chave salva e a opção "usar o Gemini" ligada (padrão ligado). */
    static boolean hasOnline(Context c) {
        return isOnlineOn(c) && !key(c).isEmpty();
    }

    static boolean isOnlineOn(Context c) {
        return prefs(c).getBoolean("gemini_on", true);
    }

    static void setOnline(Context c, boolean on) {
        prefs(c).edit().putBoolean("gemini_on", on).apply();
    }

    /** Voz do Gemini (padrão Kore, a mesma da Aura do PC). */
    static String voice(Context c) {
        return prefs(c).getString("voz", "Kore");
    }

    static void setVoice(Context c, String v) {
        prefs(c).edit().putString("voz", v).apply();
    }

    /** Modelo do Gemini Live que funciona no plano grátis. */
    static String model(Context c) {
        return prefs(c).getString("modelo_live", "gemini-2.5-flash-native-audio-latest");
    }

    /**
     * Confere o formato da chave do Gemini: a antiga (AIza…) ou a nova do AI Studio (AQ.…).
     * Só letras, números e . _ - (sem espaços), com tamanho de chave de verdade.
     */
    static boolean looksLikeKey(String k) {
        if (k == null || k.length() < 30 || k.length() > 400) return false;
        if (!k.matches("[A-Za-z0-9._\\-]+")) return false;
        return k.startsWith("AIza") || k.startsWith("AQ.");
    }

    /** Chave escondida para mostrar na tela: AIza••••••Xq7 / AQ.A••••••Xq7 */
    static String masked(String k) {
        if (k == null || k.length() < 10) return k == null ? "" : k.replaceAll(".", "•");
        return k.substring(0, 4) + "••••••••••••" + k.substring(k.length() - 3);
    }

    /** Tem internet agora (Wi-Fi do celular, chip etc.)? */
    static boolean hasNetwork(Context c) {
        try {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            android.net.Network n = cm.getActiveNetwork();
            android.net.NetworkCapabilities nc = n != null ? cm.getNetworkCapabilities(n) : null;
            return nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean hasMic(Context c) {
        return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canDrawOverApps(Context c) {
        return Settings.canDrawOverlays(c);
    }

    /** Libera via root: microfone, ligação e abrir por cima de outros apps. Rodar fora da thread principal. */
    static void grantWithRoot(Context c) {
        String pkg = c.getPackageName();
        if (!hasMic(c)) Root.run("pm grant " + pkg + " " + Manifest.permission.RECORD_AUDIO, 20);
        if (c.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            Root.run("pm grant " + pkg + " " + Manifest.permission.CALL_PHONE, 20);
        }
        if (!canDrawOverApps(c)) Root.run("appops set " + pkg + " SYSTEM_ALERT_WINDOW allow", 20);
    }

    // ---------- contatos favoritos ----------

    static List<Contact> contacts(Context c) {
        List<Contact> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("contacts", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Contact(o.getString("name"), o.getString("number")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void saveContacts(Context c, List<Contact> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Contact ct : list) arr.put(new JSONObject().put("name", ct.name).put("number", ct.number));
        } catch (Exception ignored) { }
        prefs(c).edit().putString("contacts", arr.toString()).apply();
    }

    static Contact findContact(Context c, String spoken) {
        String s = normalize(spoken);
        Contact best = null;
        for (Contact ct : contacts(c)) {
            String n = normalize(ct.name);
            if (n.isEmpty()) continue;
            if (s.equals(n)) return ct;
            if (s.contains(n) || n.contains(s)) best = ct;
        }
        return best;
    }

    /** Minúsculas, sem acento e sem "minha/meu/o/a" na frente. */
    static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        n = n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        n = n.replaceAll("^(a|o|minha|meu|para|pra|pro) ", "");
        return n;
    }
}
