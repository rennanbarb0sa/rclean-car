package com.rennan.rcleancar;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.List;

/**
 * Quando o celular conecta no Bluetooth do carro:
 * - volta a tocar o que estava tocando NA CENTRAL (ex.: YT Music), se ligado;
 * - abre o Android Auto, só se "Abrir Android Auto ao conectar" estiver ligado (padrão: desligado).
 */
public class BluetoothAutoPlay extends BroadcastReceiver {
    private static long lastRun;

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences("autoplay", Context.MODE_PRIVATE).getBoolean("on", true);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences("autoplay", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply();
    }

    /** Abrir o app de Android Auto/CarPlay ao conectar o celular (padrão: desligado). */
    static boolean isAutoOpen(Context c) {
        return c.getSharedPreferences("autoplay", Context.MODE_PRIVATE).getBoolean("abrir_aa", false);
    }

    static void setAutoOpen(Context c, boolean on) {
        c.getSharedPreferences("autoplay", Context.MODE_PRIVATE).edit().putBoolean("abrir_aa", on).apply();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final boolean play = isEnabled(app);
        final boolean openAuto = isAutoOpen(app);
        if (!play && !openAuto) return;
        BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (dev != null) {
            try {
                BluetoothClass cls = dev.getBluetoothClass();
                if (cls != null && cls.getMajorDeviceClass() != BluetoothClass.Device.Major.PHONE) return;
            } catch (Exception ignored) { }
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastRun < 60000) return; // evita repetir se o Bluetooth oscilar
        lastRun = now;

        final PendingResult pr = goAsync();
        // Espera o áudio do carro se acomodar antes de dar play.
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (openAuto) {
                    Intent aa = new Shortcuts(app).intentFor(Shortcuts.AUTO);
                    if (aa != null) {
                        try {
                            app.startActivity(aa);
                        } catch (Exception ignored) { }
                    }
                }
                // com o Android Auto aberto, a música vem do celular: não dá play na central
                if (play && !openAuto) resume(app);
            } finally {
                pr.finish();
            }
        }, 5000);
    }

    static void resume(Context c) {
        SharedPreferences media = c.getSharedPreferences("media", Context.MODE_PRIVATE);
        String pkg = media.getString("pkg", Shortcuts.PKG_YT_MUSIC);
        // 1) sessão ativa do app que estava tocando
        try {
            MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
            List<MediaController> list = msm.getActiveSessions(new ComponentName(c, MediaListener.class));
            for (MediaController mc : list) {
                if (mc.getPackageName().equals(pkg)) {
                    mc.getTransportControls().play();
                    return;
                }
            }
        } catch (SecurityException ignored) { }
        // 2) botão de play direto para o app (funciona mesmo com ele fechado, ex.: YT Music)
        if (pkg != null) {
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                Intent btn = new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg)
                        .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY));
                c.sendBroadcast(btn);
            }
            return;
        }
        // 3) último recurso: tecla de play do sistema
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY));
    }
}
