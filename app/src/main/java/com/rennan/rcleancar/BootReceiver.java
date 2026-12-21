package com.rennan.rcleancar;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        String action = intent.getAction();
        UpdateJob.schedule(app);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            // Central acabou de ligar: bom momento para instalar o que já foi baixado.
            final PendingResult pr = goAsync();
            new Thread(() -> {
                try {
                    Updater.installPending(app, true);
                } finally {
                    pr.finish();
                }
            }).start();
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            Updater.cleanup(app);
            Legacy.cleanup(app); // 0.8: apaga o que sobrou da Aura (voz, chave, contatos)
        }
    }
}
