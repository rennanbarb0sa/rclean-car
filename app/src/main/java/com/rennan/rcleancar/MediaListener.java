package com.rennan.rcleancar;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Deixa o launcher ler a música que está tocando (nome, artista, capa) e, desde a v0.7,
 * as mensagens do WhatsApp/Telegram para a Aura ler e responder (ficam só na memória).
 */
public class MediaListener extends NotificationListenerService {

    @Override
    public void onListenerConnected() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) for (StatusBarNotification sbn : active) Messages.onPosted(sbn);
        } catch (Exception ignored) { }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            Messages.onPosted(sbn);
        } catch (Exception ignored) { }
    }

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
}
