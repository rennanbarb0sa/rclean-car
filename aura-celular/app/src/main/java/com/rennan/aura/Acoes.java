package com.rennan.aura;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.telecom.TelecomManager;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** As ações que a Aura pode fazer no celular (lista fechada). */
final class Acoes {
    private Acoes() {}

    static final String PKG_WAZE = "com.waze";
    static final String PKG_YT_MUSIC = "com.google.android.apps.youtube.music";

    static final class Contato {
        final String nome, numero;

        Contato(String nome, String numero) {
            this.nome = nome;
            this.numero = numero;
        }
    }

    // ---------- navegação ----------

    static String destName(String dest) {
        String n = Ajustes.normalize(dest);
        if (isHome(n)) return "casa";
        if (isWork(n)) return "o trabalho";
        return dest;
    }

    private static boolean isHome(String n) {
        return n.equals("casa") || n.equals("minha casa") || n.equals("pra casa");
    }

    private static boolean isWork(String n) {
        return n.equals("trabalho") || n.equals("o trabalho") || n.equals("meu trabalho");
    }

    /** Rota no Waze (casa e trabalho usam os favoritos do Waze). */
    static void navegar(Context c, String dest) {
        String n = Ajustes.normalize(dest);
        Uri uri = isHome(n) ? Uri.parse("waze://?favorite=home&navigate=yes")
                : isWork(n) ? Uri.parse("waze://?favorite=work&navigate=yes")
                : Uri.parse("waze://?q=" + Uri.encode(dest) + "&navigate=yes");
        Intent it = new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (installed(c, PKG_WAZE)) it.setPackage(PKG_WAZE);
        else it = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        start(c, it);
    }

    // ---------- ligação ----------

    /**
     * Procura nos contatos do celular. Devolve os contatos cujo nome bate com o que foi
     * falado (o mais parecido primeiro). Vazio se não achar ou sem permissão.
     */
    static List<Contato> buscarContatos(Context c, String falado) {
        List<Contato> out = new ArrayList<>();
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return out;
        String q = Ajustes.normalize(falado);
        if (q.isEmpty()) return out;
        Map<String, String> exatos = new LinkedHashMap<>(), comeca = new LinkedHashMap<>(), contem = new LinkedHashMap<>();
        ContentResolver cr = c.getContentResolver();
        String[] cols = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
        try (Cursor cur = cr.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null, null)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String nome = cur.getString(0), num = cur.getString(1);
                if (nome == null || num == null) continue;
                String n = Ajustes.normalize(nome);
                if (n.equals(q)) exatos.putIfAbsent(nome, num);
                else if (n.startsWith(q + " ") || n.startsWith(q)) comeca.putIfAbsent(nome, num);
                else if (n.contains(" " + q) || n.contains(q)) contem.putIfAbsent(nome, num);
            }
        } catch (Exception ignored) { }
        Map<String, String> best = !exatos.isEmpty() ? exatos : !comeca.isEmpty() ? comeca : contem;
        for (Map.Entry<String, String> e : best.entrySet()) {
            out.add(new Contato(e.getKey(), e.getValue()));
            if (out.size() == 5) break;
        }
        return out;
    }

    /** Liga pelo próprio telefone do celular (funciona no Android Auto). */
    static void ligar(Context c, String numero) {
        Uri uri = Uri.fromParts("tel", numero, null);
        if (c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                c.getSystemService(TelecomManager.class).placeCall(uri, null);
                return;
            } catch (Exception ignored) { }
        }
        start(c, new Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // ---------- música ----------

    static void tocar(Context c, String busca) {
        Intent it = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(android.app.SearchManager.QUERY, busca)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (installed(c, PKG_YT_MUSIC)) it.setPackage(PKG_YT_MUSIC);
        start(c, it);
    }

    /** Tecla de mídia para o que estiver tocando (YT Music, Spotify...). */
    static void midia(Context c, int keyCode) {
        AudioManager am = c.getSystemService(AudioManager.class);
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0));
    }

    static void volume(Context c, boolean up) {
        AudioManager am = c.getSystemService(AudioManager.class);
        for (int i = 0; i < 2; i++) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        }
    }

    // ---------- util ----------

    static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Abre um app a partir do serviço. O Android só deixa se a Aura tiver a permissão
     * "Aparecer sobre outros apps" (pedida na tela de ajustes).
     */
    static boolean start(Context c, Intent it) {
        try {
            c.startActivity(it);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
