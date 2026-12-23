package com.rennan.rcleancar;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Deixa o launcher ler a música que está tocando (nome, artista, capa) e, desde a 0.9,
 * a navegação do Google Maps (só a notificação fixa dele; nada mais é lido).
 */
public class MediaListener extends NotificationListenerService {

    static boolean isEnabled(Context c) {
        ComponentName cn = new ComponentName(c, MediaListener.class);
        String list = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return list != null
                && (list.contains(cn.flattenToString()) || list.contains(cn.flattenToShortString()));
    }

    /** Libera o acesso via root (uma vez). Rodar fora da thread principal. */
    static void ensureEnabled(Context c) {
        if (isEnabled(c)) return;
        ComponentName cn = new ComponentName(c, MediaListener.class);
        Root.run("cmd notification allow_listener " + cn.flattenToString(), 20);
    }

    @Override
    public void onListenerConnected() {
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification sbn : all) if (NavInfo.isNav(sbn)) NavInfo.update(sbn);
        } catch (Exception ignored) { }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (NavInfo.isNav(sbn)) NavInfo.update(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (NavInfo.isNav(sbn)) NavInfo.clear();
    }
}
