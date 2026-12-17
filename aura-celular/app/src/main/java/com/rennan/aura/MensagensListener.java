package com.rennan.aura;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lê as notificações do WhatsApp/Telegram para a Aura ler e responder.
 * As mensagens ficam só na memória do celular, nada é salvo nem enviado para fora.
 */
public class MensagensListener extends NotificationListenerService {

    static boolean isEnabled(Context c) {
        String flat = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(c, MensagensListener.class).flattenToString());
    }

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
}
