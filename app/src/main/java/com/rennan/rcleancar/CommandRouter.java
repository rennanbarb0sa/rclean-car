package com.rennan.rcleancar;

import android.Manifest;
import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.KeyEvent;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Entende o comando falado (em português, com regras simples, sem internet nem custo)
 * e devolve o que a Aura responde + a ação a executar. Usado no modo offline (sem internet);
 * online, a Aura (Gemini Live) chama as mesmas ações pelas ferramentas.
 */
final class CommandRouter {

    static final class Reply {
        final String speech;
        final Runnable action;
        /** Não é comando do carro: a pergunta (query) vai para a IA, se estiver ligada. */
        final boolean askAi;
        final String query;

        Reply(String speech, Runnable action) {
            this(speech, action, false, null);
        }

        Reply(String speech, Runnable action, boolean askAi, String query) {
            this.speech = speech;
            this.action = action;
            this.askAi = askAi;
            this.query = query;
        }
    }

    private static final Pattern NAV = Pattern.compile(
            "^(?:eu )?(?:quero ir|queria ir|preciso ir|me leva|me leve|leva|leve|vamos|ir|navegar|navega|rota|tra[cç]a(?:r)? (?:a )?rota|como (?:eu )?chego)"
                    + "(?: (?:pra|para|pro|ate|até|na|no|nas|nos|ao|a|à|em))*(?: (?:a|o))? (.+)$");
    private static final Pattern CALL = Pattern.compile(
            "^(?:liga|ligar|ligue|faz uma liga[cç][aã]o|chama|chamar|telefona|telefonar)(?: (?:pra|para|pro|a|o|com))* (.+)$");
    private static final Pattern PLAY = Pattern.compile(
            "^(?:toca|tocar|toque|coloca|colocar|coloque|bota|botar|p[oõ]e|quero ouvir|ouvir|play)(?: (?:a|o|as|os|uma|um|musica|musicas|m[uú]sica|m[uú]sicas|do|da|dos|das|de))* (.+)$");

    private CommandRouter() {}

    static Reply route(final Context c, String raw) {
        String s = raw == null ? "" : raw.toLowerCase(new Locale("pt", "BR")).trim();
        s = s.replaceAll("^(aura|ei aura|por favor)[ ,]*", "").replaceAll("[.!?]+$", "").trim();
        if (s.isEmpty()) return new Reply("Não ouvi nada.", null);

        // controles de música
        if (s.matches(".*\\b(pausa|pausar|pause|para a m[uú]sica|parar a m[uú]sica|para de tocar|sil[eê]ncio)\\b.*")) {
            return new Reply("Pausado.", () -> transport(c, KeyEvent.KEYCODE_MEDIA_PAUSE));
        }
        if (s.matches(".*\\b(pr[oó]xima|pula|pular|avan[cç]a)\\b.*")) {
            return new Reply("Próxima.", () -> transport(c, KeyEvent.KEYCODE_MEDIA_NEXT));
        }
        if (s.matches(".*\\b(anterior|volta a m[uú]sica|voltar a m[uú]sica|m[uú]sica anterior)\\b.*")) {
            return new Reply("Voltando.", () -> transport(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        }
        if (s.matches("^(continua|continuar|retoma|retomar|play|despausa|volta a tocar)$")) {
            return new Reply("Continuando.", () -> transport(c, KeyEvent.KEYCODE_MEDIA_PLAY));
        }
        if (s.matches(".*\\b(aumenta|aumentar|sobe|subir)\\b.*\\bvolume\\b.*")) {
            return new Reply("Aumentando o volume.", () -> volume(c, AudioManager.ADJUST_RAISE));
        }
        if (s.matches(".*\\b(abaixa|abaixar|diminui|diminuir|baixa|baixar)\\b.*\\bvolume\\b.*")) {
            return new Reply("Abaixando o volume.", () -> volume(c, AudioManager.ADJUST_LOWER));
        }
        if (s.matches(".*\\bque horas s[aã]o\\b.*|^horas$")) {
            String h = new SimpleDateFormat("H 'horas e' m 'minutos'", new Locale("pt", "BR")).format(new Date());
            return new Reply("São " + h + ".", null);
        }

        // navegação
        Matcher m = NAV.matcher(s);
        if (m.matches()) {
            final String dest = m.group(1).trim();
            return new Reply("Traçando rota para " + destName(dest) + ".", navigateAction(c, dest));
        }

        // ligação
        m = CALL.matcher(s);
        if (m.matches()) {
            String who = m.group(1).trim();
            final Aura.Contact ct = Aura.findContact(c, who);
            if (ct == null) {
                return new Reply("Não encontrei " + who + " nos seus contatos favoritos.", null);
            }
            return new Reply("Ligando para " + ct.name + ".", () -> call(c, ct.number));
        }

        // música
        m = PLAY.matcher(s);
        if (m.matches()) {
            final String q = m.group(1).trim();
            return new Reply("Tocando " + q + ".", () -> playSearch(c, q));
        }

        // Não é comando do carro: pergunta livre (vai para a IA, se configurada).
        return new Reply("Desculpe, não entendi. Pode repetir?", null, true, raw.trim());
    }

    // ---------- ações (também usadas pelas ferramentas da Aura) ----------

    private static boolean isHome(String n) {
        return n.equals("casa") || n.equals("minha casa") || n.equals("pra casa");
    }

    private static boolean isWork(String n) {
        return n.equals("trabalho") || n.equals("o trabalho") || n.equals("meu trabalho");
    }

    /** "casa", "o trabalho" ou o próprio destino, para a resposta falada. */
    static String destName(String dest) {
        String n = Aura.normalize(dest);
        if (isHome(n)) return "casa";
        if (isWork(n)) return "o trabalho";
        return dest;
    }

    /** Abre o Waze com rota: casa e trabalho usam os favoritos do Waze; o resto, a busca. */
    static Runnable navigateAction(final Context c, final String dest) {
        String n = Aura.normalize(dest);
        if (isHome(n)) return () -> open(c, Uri.parse("waze://?favorite=home&navigate=yes"));
        if (isWork(n)) return () -> open(c, Uri.parse("waze://?favorite=work&navigate=yes"));
        return () -> open(c, Uri.parse("waze://?q=" + Uri.encode(dest) + "&navigate=yes"));
    }

    static void open(Context c, Uri uri) {
        Intent it = new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(it);
        } catch (Exception e) {
            Intent waze = c.getPackageManager().getLaunchIntentForPackage(Shortcuts.PKG_WAZE);
            if (waze != null) {
                try {
                    c.startActivity(waze.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
            }
        }
    }

    static void call(Context c, String number) {
        String clean = number.replaceAll("[^0-9+]", "");
        Uri tel = Uri.parse("tel:" + clean);
        boolean canCall = c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        Intent it = new Intent(canCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, tel)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(it);
        } catch (Exception e) {
            try {
                c.startActivity(new Intent(Intent.ACTION_DIAL, tel).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) { }
        }
    }

    static void playSearch(Context c, String query) {
        Intent it = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(SearchManager.QUERY, query)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String pkg = new Shortcuts(c).packageFor(Shortcuts.MUSIC);
        if (pkg != null) it.setPackage(pkg);
        try {
            c.startActivity(it);
        } catch (Exception e) {
            it.setPackage(null);
            try {
                c.startActivity(it);
            } catch (Exception ignored) { }
        }
    }

    static void transport(Context c, int keyCode) {
        try {
            MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
            List<MediaController> list = msm.getActiveSessions(new ComponentName(c, MediaListener.class));
            if (!list.isEmpty()) {
                MediaController.TransportControls tc = list.get(0).getTransportControls();
                switch (keyCode) {
                    case KeyEvent.KEYCODE_MEDIA_PAUSE: tc.pause(); return;
                    case KeyEvent.KEYCODE_MEDIA_PLAY: tc.play(); return;
                    case KeyEvent.KEYCODE_MEDIA_NEXT: tc.skipToNext(); return;
                    case KeyEvent.KEYCODE_MEDIA_PREVIOUS: tc.skipToPrevious(); return;
                    default: break;
                }
            }
        } catch (SecurityException ignored) { }
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    static void volume(Context c, int direction) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        for (int i = 0; i < 3; i++) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, i == 2 ? AudioManager.FLAG_SHOW_UI : 0);
        }
    }
}
