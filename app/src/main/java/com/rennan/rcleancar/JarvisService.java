package com.rennan.rcleancar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONObject;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

/**
 * Fica ouvindo a palavra "Jarvis" usando o Vosk, offline.
 * Quando ouve, abre o JarvisActivity (a esfera) e para de ouvir até ele fechar.
 * Pausa sozinho durante ligações.
 */
public class JarvisService extends Service implements RecognitionListener {
    private static final String CHANNEL = "jarvis";
    private static final int NOTIF_ID = 42;

    /** Variações aceitas: o modelo em português nem sempre conhece "jarvis". */
    private static final String[] WAKE = {"jarvis", "jarbas", "jarvi", "jarves", "jarbis", "javis"};
    private static final String GRAMMAR =
            "[\"jarvis\", \"jarbas\", \"jarvi\", \"jarves\", \"jarbis\", \"javis\", \"[unk]\"]";

    private static JarvisService instance;
    private static volatile boolean paused;
    /** Um vídeo está tocando (modo econômico: não ouve para o vídeo não engasgar). */
    private static volatile boolean videoHold;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechService speech;
    private Recognizer recognizer;
    private boolean listening;
    private long lastTrigger;

    /** Pausa (true) ou retoma (false) a escuta. Chamado pelo JarvisActivity. */
    static void setPaused(boolean p) {
        paused = p;
        JarvisService s = instance;
        if (s != null) s.handler.post(s::refresh);
    }

    static void setVideoPlaying(boolean playing) {
        videoHold = playing;
        JarvisService s = instance;
        if (s != null) s.handler.post(s::refresh);
    }

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 3000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        startForeground(NOTIF_ID, buildNotification());
        handler.post(watchdog);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        handler.post(this::refresh);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopListening();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Liga ou desliga o microfone conforme o estado (pausado, em ligação, desativado). */
    private void refresh() {
        boolean shouldListen = !paused && !inCall() && Jarvis.isEnabled(this) && Jarvis.hasMic(this)
                && !(videoHold && Jarvis.isEco(this));
        if (shouldListen && !listening) startListening();
        else if (!shouldListen && listening) stopListening();
        if (!Jarvis.isEnabled(this)) stopSelf();
    }

    private boolean inCall() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int mode = am.getMode();
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
                || mode == AudioManager.MODE_RINGTONE;
    }

    private void startListening() {
        try {
            recognizer = new Recognizer(VoskModel.get(this), 16000.0f, GRAMMAR);
            speech = new SpeechService(recognizer, 16000.0f);
            listening = speech.startListening(this);
        } catch (Exception e) {
            listening = false;
            stopListening();
        }
    }

    private void stopListening() {
        listening = false;
        if (speech != null) {
            try {
                speech.stop();
                speech.shutdown();
            } catch (Exception ignored) { }
            speech = null;
        }
        if (recognizer != null) {
            try {
                recognizer.close();
            } catch (Exception ignored) { }
            recognizer = null;
        }
    }

    private void check(String json, String key) {
        String text;
        try {
            text = new JSONObject(json).optString(key, "");
        } catch (Exception e) {
            return;
        }
        if (text.isEmpty()) return;
        for (String w : WAKE) {
            if (text.contains(w)) {
                trigger();
                return;
            }
        }
    }

    private void trigger() {
        long now = System.currentTimeMillis();
        if (now - lastTrigger < 3000) return;
        lastTrigger = now;
        paused = true;
        stopListening(); // libera o microfone para a tela do Jarvis
        Intent it = new Intent(this, JarvisActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(it);
        } catch (Exception e) {
            paused = false;
        }
        // Se o Android bloqueou a abertura (falta "abrir por cima de outros apps"), volta a ouvir.
        handler.postDelayed(() -> {
            if (!JarvisActivity.running) {
                paused = false;
                refresh();
            }
        }, 4000);
    }

    // ---------- Vosk ----------

    @Override
    public void onPartialResult(String hypothesis) {
        check(hypothesis, "partial");
    }

    @Override
    public void onResult(String hypothesis) {
        check(hypothesis, "text");
    }

    @Override
    public void onFinalResult(String hypothesis) {
        check(hypothesis, "text");
    }

    @Override
    public void onError(Exception exception) {
        stopListening();
    }

    @Override
    public void onTimeout() {
        stopListening();
    }

    // ---------- notificação obrigatória do serviço ----------

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.jarvis_channel),
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, JarvisSettingsActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(getString(R.string.jarvis_listening_title))
                .setContentText(getString(R.string.jarvis_listening_text))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }
}
