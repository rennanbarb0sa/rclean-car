package com.rennan.aura;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/**
 * Mensagens que chegam por notificação (WhatsApp, WhatsApp Business e Telegram).
 * Ficam só na memória da central enquanto ela está ligada: nada é salvo nem enviado
 * para fora. Responder usa o próprio botão "Responder" da notificação.
 */
final class Messages {
    private Messages() {}

    static final class Msg {
        final String key, pkg, from, text;
        final long time;
        final Notification.Action reply;
        boolean read;

        Msg(String key, String pkg, String from, String text, long time, Notification.Action reply) {
            this.key = key;
            this.pkg = pkg;
            this.from = from;
            this.text = text;
            this.time = time;
            this.reply = reply;
        }

        String appName() {
            return pkg.startsWith("org.telegram") ? "Telegram"
                    : pkg.endsWith("w4b") ? "WhatsApp Business" : "WhatsApp";
        }
    }

    interface Listener {
        void onChanged();
    }

    static final String[] APPS = {"com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger"};
    private static final int MAX = 40;
    private static final List<Msg> LIST = new ArrayList<>();
    private static Listener listener;

    static boolean isMessaging(String pkg) {
        for (String p : APPS) if (p.equals(pkg)) return true;
        return false;
    }

    static synchronized List<Msg> all() {
        return new ArrayList<>(LIST);
    }

    static synchronized int unread() {
        int n = 0;
        for (Msg m : LIST) if (!m.read) n++;
        return n;
    }

    static synchronized void setListener(Listener l) {
        listener = l;
    }

    private static void changed() {
        Listener l;
        synchronized (Messages.class) {
            l = listener;
        }
        if (l != null) l.onChanged();
    }

    /** Chamado pelo MediaListener quando chega uma notificação. */
    static void onPosted(StatusBarNotification sbn) {
        if (sbn == null || !isMessaging(sbn.getPackageName())) return;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle ex = n.extras;
        if (ex == null) return;
        CharSequence title = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        if (title == null) title = ex.getCharSequence(Notification.EXTRA_TITLE);
        String from = title == null ? "" : title.toString().trim();
        String text = lastText(ex);
        if (from.isEmpty() || text.isEmpty()) return;
        // resumos tipo "5 mensagens de 3 conversas" não são mensagens
        if (from.equalsIgnoreCase("WhatsApp") || text.matches("^\\d+ (novas )?mensage.*")) return;

        Notification.Action reply = null;
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) {
                    reply = a;
                    break;
                }
            }
        }
        synchronized (Messages.class) {
            // a mesma mensagem pode chegar de novo (notificação atualizada)
            for (Msg m : LIST) {
                if (m.from.equals(from) && m.text.equals(text)) return;
            }
            LIST.add(0, new Msg(sbn.getKey(), sbn.getPackageName(), from, text, sbn.getPostTime(), reply));
            while (LIST.size() > MAX) LIST.remove(LIST.size() - 1);
            // mantém o botão de responder mais novo para as mensagens antigas da mesma pessoa
            if (reply != null) {
                for (int i = 1; i < LIST.size(); i++) {
                    Msg m = LIST.get(i);
                    if (m.from.equals(from) && m.pkg.equals(sbn.getPackageName())) {
                        LIST.set(i, copyWithReply(m, reply));
                    }
                }
            }
        }
        changed();
    }

    private static Msg copyWithReply(Msg m, Notification.Action reply) {
        Msg c = new Msg(m.key, m.pkg, m.from, m.text, m.time, reply);
        c.read = m.read;
        return c;
    }

    private static String lastText(Bundle ex) {
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
            CharSequence t = ((Bundle) msgs[msgs.length - 1]).getCharSequence("text");
            CharSequence sender = ((Bundle) msgs[msgs.length - 1]).getCharSequence("sender");
            if (t != null) {
                String s = t.toString().trim();
                // em grupo, inclui quem mandou
                if (sender != null && android.os.Build.VERSION.SDK_INT >= 28
                        && ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) {
                    s = sender + ": " + s;
                }
                return s;
            }
        }
        CharSequence t = ex.getCharSequence(Notification.EXTRA_TEXT);
        return t == null ? "" : t.toString().trim();
    }

    static synchronized void markRead(Msg m) {
        m.read = true;
    }

    static synchronized void clear() {
        LIST.clear();
    }

    /** Última mensagem de alguém cujo nome contém o que foi falado (para responder). */
    static synchronized Msg findFrom(String spoken) {
        String q = Ajustes.normalize(spoken == null ? "" : spoken);
        if (q.isEmpty()) return null;
        for (Msg m : LIST) {
            if (m.reply != null && Ajustes.normalize(m.from).contains(q)) return m;
        }
        for (Msg m : LIST) {
            if (m.reply != null && q.contains(Ajustes.normalize(m.from))) return m;
        }
        return null;
    }

    /** Responde pela própria notificação. @return true se enviou. */
    static boolean reply(Context c, Msg m, String text) {
        if (m == null || m.reply == null || text == null || text.trim().isEmpty()) return false;
        try {
            RemoteInput[] inputs = m.reply.getRemoteInputs();
            Intent fill = new Intent();
            Bundle results = new Bundle();
            for (RemoteInput ri : inputs) results.putCharSequence(ri.getResultKey(), text.trim());
            RemoteInput.addResultsToIntent(inputs, fill, results);
            PendingIntent pi = m.reply.actionIntent;
            pi.send(c, 0, fill);
            markRead(m);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
