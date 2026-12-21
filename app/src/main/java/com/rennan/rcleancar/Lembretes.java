package com.rennan.rcleancar;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Lembretes do carro (troca de óleo, revisão, IPVA...): nome + data. Ficam só na central. */
final class Lembretes {
    /** Mostra o aviso na tela inicial quando faltam até 15 dias. */
    static final int AVISO_DIAS = 15;

    static final class Item {
        String nome;
        long data; // meia-noite do dia, em ms

        Item(String nome, long data) {
            this.nome = nome;
            this.data = data;
        }
    }

    private Lembretes() {}

    static List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences("lembretes", Context.MODE_PRIVATE).getString("lista", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Item(o.getString("n"), o.getLong("d")));
            }
        } catch (Exception ignored) { }
        out.sort((x, y) -> Long.compare(x.data, y.data));
        return out;
    }

    static void save(Context c, List<Item> list) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : list) a.put(new JSONObject().put("n", it.nome).put("d", it.data));
        } catch (Exception ignored) { }
        c.getSharedPreferences("lembretes", Context.MODE_PRIVATE).edit().putString("lista", a.toString()).apply();
    }

    static long day(int year, int month, int dayOfMonth) {
        Calendar cal = Calendar.getInstance();
        cal.clear();
        cal.set(year, month, dayOfMonth);
        return cal.getTimeInMillis();
    }

    static long today() {
        Calendar cal = Calendar.getInstance();
        return day(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH));
    }

    /** Dias até a data (negativo = já venceu). */
    static int daysLeft(Item it) {
        return (int) Math.round((it.data - today()) / 86400000.0);
    }

    /** O mais urgente que já merece aviso (vencido ou em até 15 dias); null se nenhum. */
    static Item urgent(Context c) {
        for (Item it : load(c)) if (daysLeft(it) <= AVISO_DIAS) return it;
        return null;
    }

    static String when(Item it) {
        int d = daysLeft(it);
        if (d < -1) return "venceu há " + (-d) + " dias";
        if (d == -1) return "venceu ontem";
        if (d == 0) return "é hoje";
        if (d == 1) return "amanhã";
        return "em " + d + " dias";
    }
}
