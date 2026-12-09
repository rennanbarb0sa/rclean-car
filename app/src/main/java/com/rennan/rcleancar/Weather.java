package com.rennan.rcleancar;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Address;
import android.location.Geocoder;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;

/**
 * Clima atual pelo Open-Meteo (grátis, sem chave). Atualiza no máximo a cada 30 minutos
 * e guarda o último resultado, para a tela já abrir com o clima.
 */
final class Weather {
    static final long INTERVAL_MS = 30 * 60 * 1000L;
    private static final String URL_FMT = "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
            + "&current=temperature_2m,weather_code&timezone=auto";

    private Weather() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("weather", Context.MODE_PRIVATE);
    }

    static boolean isDue(Context c) {
        return System.currentTimeMillis() - prefs(c).getLong("ts", 0) > INTERVAL_MS;
    }

    /** Busca na internet (rodar fora da thread principal). Retorna true se atualizou. */
    static boolean refresh(Context c, double lat, double lon) {
        SharedPreferences p = prefs(c);
        p.edit().putLong("ts", System.currentTimeMillis()).apply(); // evita repetir se falhar
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(String.format(Locale.US, URL_FMT, lat, lon)).openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            con.setRequestProperty("User-Agent", "RCleanCar/" + BuildConfig.VERSION_NAME);
            if (con.getResponseCode() != 200) return false;
            JSONObject cur = new JSONObject(read(con.getInputStream())).getJSONObject("current");
            int temp = (int) Math.round(cur.getDouble("temperature_2m"));
            int code = cur.optInt("weather_code", -1);
            String city = p.getString("city", null);
            if (city == null || p.getFloat("cityLat", 0) == 0
                    || Math.abs(p.getFloat("cityLat", 0) - lat) > 0.05 || Math.abs(p.getFloat("cityLon", 0) - lon) > 0.05) {
                String found = cityName(c, lat, lon);
                if (found != null) {
                    city = found;
                    p.edit().putString("city", city).putFloat("cityLat", (float) lat).putFloat("cityLon", (float) lon).apply();
                }
            }
            p.edit().putInt("temp", temp).putInt("code", code).putBoolean("has", true).apply();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static String cityName(Context c, double lat, double lon) {
        try {
            if (!Geocoder.isPresent()) return null;
            List<Address> list = new Geocoder(c, new Locale("pt", "BR")).getFromLocation(lat, lon, 1);
            if (list == null || list.isEmpty()) return null;
            Address a = list.get(0);
            String n = a.getLocality();
            if (n == null) n = a.getSubAdminArea();
            return n;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean has(Context c) {
        return prefs(c).getBoolean("has", false);
    }

    static String city(Context c) {
        String n = prefs(c).getString("city", null);
        return n != null ? n : c.getString(R.string.weather_label);
    }

    static String temp(Context c) {
        return prefs(c).getInt("temp", 0) + "°";
    }

    /** Código WMO do Open-Meteo em português. */
    static String describe(Context c) {
        int code = prefs(c).getInt("code", -1);
        int res;
        if (code == 0) res = R.string.w_clear;
        else if (code == 1 || code == 2) res = R.string.w_partly;
        else if (code == 3) res = R.string.w_cloudy;
        else if (code == 45 || code == 48) res = R.string.w_fog;
        else if (code >= 51 && code <= 57) res = R.string.w_drizzle;
        else if (code == 61 || code == 80) res = R.string.w_rain_light;
        else if (code == 63 || code == 66 || code == 81) res = R.string.w_rain;
        else if (code == 65 || code == 67 || code == 82) res = R.string.w_rain_heavy;
        else if (code >= 95) res = R.string.w_storm;
        else res = R.string.w_cloudy;
        return c.getString(res);
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = is.read(b)) != -1) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }
}
