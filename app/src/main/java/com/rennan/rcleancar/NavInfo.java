package com.rennan.rcleancar;

import android.app.Notification;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

/**
 * Navegação do Google Maps lida da notificação fixa que ele mostra enquanto navega
 * (próxima manobra, tempo, distância e chegada). Fica só na memória.
 */
final class NavInfo {
    static final String PKG_MAPS = Shortcuts.PKG_MAPS;

    static volatile String step;   // ex.: "Vire à direita na Av. FAB"
    static volatile String eta;    // ex.: "18 min · 7,4 km · 11:47"
    static volatile Icon icon;     // seta da manobra
    static volatile long version;

    private NavInfo() {}

    static boolean active() {
        return step != null;
    }

    static boolean isNav(StatusBarNotification sbn) {
        if (sbn == null || !PKG_MAPS.equals(sbn.getPackageName())) return false;
        Notification n = sbn.getNotification();
        return (n.flags & Notification.FLAG_ONGOING_EVENT) != 0
                || Notification.CATEGORY_NAVIGATION.equals(n.category);
    }

    static void update(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        Bundle x = n.extras;
        String title = str(x.getCharSequence(Notification.EXTRA_TITLE));
        String text = str(x.getCharSequence(Notification.EXTRA_TEXT));
        String sub = str(x.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String big = str(x.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (title == null && text == null) return;
        // O Maps costuma pôr a distância até a manobra no título e a rua no texto.
        String s = title;
        if (text != null && (s == null || !text.equals(s))) s = s == null ? text : s + " · " + text;
        String e = sub != null ? sub : (big != null && !big.equals(text) ? big : null);
        step = s;
        eta = e;
        Icon ic = n.getLargeIcon();
        if (ic == null) ic = n.getSmallIcon();
        icon = ic;
        version++;
    }

    static void clear() {
        if (step == null) return;
        step = null;
        eta = null;
        icon = null;
        version++;
    }

    static Drawable iconDrawable(Context c) {
        Icon ic = icon;
        if (ic == null) return null;
        try {
            Drawable d = ic.loadDrawable(c);
            if (d != null) d.setTint(c.getColor(R.color.text));
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(CharSequence cs) {
        if (cs == null) return null;
        String s = cs.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
