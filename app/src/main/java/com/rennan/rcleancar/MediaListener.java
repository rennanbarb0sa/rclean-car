package com.rennan.rcleancar;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;

/**
 * Deixa o launcher ler a música que está tocando (nome, artista, capa).
 * Desde a 0.8 não lê mais as notificações de mensagens.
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
}
