package com.rennan.aura;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.UiModeManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Fica rodando em segundo plano. Só liga o microfone quando o celular está conectado
 * no Bluetooth do carro (ou o Android Auto está aberto), e aí fica ouvindo a palavra
 * "Aura" offline, com o Vosk. Ouviu: começa uma {@link Sessao} com o Gemini Live.
 * Fora do carro, o microfone fica desligado.
 */
public class AuraService extends Service implements RecognitionListener {

    static final String ACTION_TALK = "com.rennan.aura.CONVERSAR";
    static final String ACTION_REFRESH = "com.rennan.aura.ATUALIZAR";
    private static final String CHANNEL = "aura";
    private static final int NOTIF_ID = 7;

    private static final String GRAMMAR = "[\"aura\", \"ei aura\", \"oi aura\", \"[unk]\"]";

    static volatile boolean running;
    static volatile String status = "";
    /** Última vez que ouviu algo parecido com "Aura" (mostrado no app para ajustar). */
    static volatile String lastHeard = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> connectedCars = new HashSet<>();
    private Recognizer recognizer;
    private SpeechService speech;
    private boolean listening, carMode;
    private Sessao sessao;
    private long lastTrigger;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Aura", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);

        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(UiModeManager.ACTION_ENTER_CAR_MODE);
        f.addAction(UiModeManager.ACTION_EXIT_CAR_MODE);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(receiver, f);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(NOTIF_ID, notification("Esperando o carro"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } catch (Exception e) {
            // O Android não deixa ligar o microfone em segundo plano (ex.: depois de reiniciar).
            avisarReligar();
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        if (intent != null && ACTION_TALK.equals(intent.getAction())) {
            handler.post(this::startSession);
        } else {
            checkConnectedCars();
            refresh();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(receiver);
        } catch (Exception ignored) { }
        if (sessao != null) sessao.stop();
        stopListening();
        super.onDestroy();
    }

    // ---------- carro conectado? ----------

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent i) {
            String a = i.getAction();
            if (UiModeManager.ACTION_ENTER_CAR_MODE.equals(a)) carMode = true;
            else if (UiModeManager.ACTION_EXIT_CAR_MODE.equals(a)) carMode = false;
            else {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d == null) return;
                String addr = d.getAddress();
                if (!Ajustes.carDevices(ctx).contains(addr)) return;
                if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)) connectedCars.add(addr);
                else connectedCars.remove(addr);
            }
            refresh();
        }
    };

    /** Na hora de ligar, vê se o carro já está conectado (rádio/viva-voz). */
    private void checkConnectedCars() {
        UiModeManager um = getSystemService(UiModeManager.class);
        carMode = um != null && um.getCurrentModeType() == Configuration.UI_MODE_TYPE_CAR;
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm != null ? bm.getAdapter() : null;
        if (ad == null || !ad.isEnabled()) return;
        final Set<String> cars = Ajustes.carDevices(this);
        int[] profiles = {BluetoothProfile.A2DP, BluetoothProfile.HEADSET};
        for (int prof : profiles) {
            ad.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int p, BluetoothProfile proxy) {
                    try {
                        List<BluetoothDevice> list = proxy.getConnectedDevices();
                        for (BluetoothDevice d : list) if (cars.contains(d.getAddress())) connectedCars.add(d.getAddress());
                    } catch (Exception ignored) { }
                    ad.closeProfileProxy(p, proxy);
                    handler.post(AuraService.this::refresh);
                }

                @Override
                public void onServiceDisconnected(int p) { }
            }, prof);
        }
    }

    private boolean inCar() {
        return !connectedCars.isEmpty() || carMode;
    }

    /** Liga ou desliga a escuta do nome conforme o estado. */
    private void refresh() {
        if (sessao != null) return;
        boolean should = (inCar() || Ajustes.alwaysListen(this)) && VoskModel.isInstalled(this)
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (should && !listening) startListening();
        else if (!should && listening) stopListening();
        String st = !VoskModel.isInstalled(this) ? "Falta baixar a escuta do nome (abra o app)"
                : listening ? (inCar() ? "No carro: diga \"Aura\"" : "Ouvindo \"Aura\" (modo teste)")
                : "Esperando o carro";
        setStatus(st);
    }

    // ---------- escuta do "Aura" (Vosk, offline) ----------

    private void startListening() {
        try {
            recognizer = new Recognizer(VoskModel.get(this), 16000.0f, GRAMMAR);
            recognizer.setWords(true);
            speech = new SpeechService(recognizer, 16000.0f);
            listening = speech.startListening(this);
        } catch (Exception e) {
            stopListening();
            setStatus("Erro na escuta: " + e.getMessage());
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

    @Override
    public void onPartialResult(String hypothesis) {
        // parcial ignorado: com a lista curta, qualquer som vira "aura" no meio da frase
    }

    @Override
    public void onResult(String hypothesis) {
        check(hypothesis);
    }

    @Override
    public void onFinalResult(String hypothesis) {
        check(hypothesis);
    }

    @Override
    public void onError(Exception e) {
        stopListening();
        handler.postDelayed(this::refresh, 2000);
    }

    @Override
    public void onTimeout() {
        stopListening();
        handler.post(this::refresh);
    }

    /**
     * Aceita "aura" como 1ª ou 2ª palavra ("Aura…", "Ei, Aura…") com a confiança mínima
     * da sensibilidade escolhida no app (sem disparar com barulho).
     */
    private void check(String json) {
        try {
            JSONObject o = new JSONObject(json);
            String text = o.optString("text", "").trim();
            if (text.isEmpty()) return;
            String[] words = text.split("\\s+");
            int pos = words[0].equals("aura") ? 0 : words.length > 1 && words[1].equals("aura") ? 1 : -1;
            if (pos < 0) return;
            double conf = 1;
            JSONArray res = o.optJSONArray("result");
            if (res != null) {
                for (int i = 0; i < res.length() && i <= pos + 1; i++) {
                    JSONObject w = res.getJSONObject(i);
                    if ("aura".equals(w.optString("word"))) {
                        conf = w.optDouble("conf", 0);
                        break;
                    }
                }
            }
            double min = Ajustes.minConfidence(this);
            String hora = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date());
            lastHeard = String.format(java.util.Locale.ROOT, "%s · \"%s\" · %d%% %s", hora, text,
                    Math.round(conf * 100), conf >= min ? "✓ aceito" : "✗ abaixo do mínimo de " + Math.round(min * 100) + "%");
            if (conf < min) return;
            long now = System.currentTimeMillis();
            if (now - lastTrigger < 3000) return;
            lastTrigger = now;
            handler.post(this::startSession);
        } catch (Exception ignored) { }
    }

    // ---------- conversa ----------

    private void startSession() {
        if (sessao != null) return;
        stopListening(); // libera o microfone para a conversa
        sessao = new Sessao(this, new Sessao.Ouvinte() {
            @Override
            public void onEstado(String estado) {
                setStatus("Aura: " + estado);
            }

            @Override
            public void onFim() {
                sessao = null;
                handler.postDelayed(AuraService.this::refresh, 600);
            }
        });
        sessao.start();
    }

    // ---------- notificação ----------

    private void setStatus(String s) {
        status = s;
        getSystemService(NotificationManager.class).notify(NOTIF_ID, notification(s));
    }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent talk = PendingIntent.getService(this, 1, new Intent(this, AuraService.class).setAction(ACTION_TALK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Aura")
                .setContentText(text)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Conversar", talk).build())
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private void avisarReligar() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(NOTIF_ID + 1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("A Aura parou")
                .setContentText("Toque para religar")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }
}
