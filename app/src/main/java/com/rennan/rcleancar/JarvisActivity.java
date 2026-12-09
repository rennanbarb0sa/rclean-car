package com.rennan.rcleancar;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;
import org.vosk.Recognizer;
import org.vosk.android.SpeechService;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;

/**
 * A tela do Jarvis: esfera laranja, saudação falada, ouve o comando, responde e executa.
 * Usa o reconhecimento do Google (precisa de internet); sem internet, usa o Vosk offline.
 */
public class JarvisActivity extends Activity {
    /** true enquanto a tela do Jarvis está aberta (o serviço usa para saber se abriu). */
    static volatile boolean running;

    private static final String[] GREETINGS = {
            "Pois não, senhor?", "Às suas ordens, senhor.", "Estou ouvindo, senhor.", "Sim, senhor?"
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private OrbView orb;
    private TextView status, said, action, engine;
    private TextToSpeech tts;
    private boolean ttsReady;
    private SpeechRecognizer google;
    private SpeechService vosk;
    private Recognizer voskRecognizer;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private boolean handled;
    private Runnable pendingAction;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        running = true;
        JarvisService.setPaused(true);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        buildUi();
        duckMusic();

        tts = new TextToSpeech(this, st -> {
            if (st == TextToSpeech.SUCCESS) {
                BrazilVoice.apply(tts);
                tts.setSpeechRate(1.05f);
                tts.setPitch(0.9f);
                ttsReady = true;
            }
            greet();
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onError(String id) { handler.post(() -> afterSpeech(id)); }
            @Override public void onDone(String id) { handler.post(() -> afterSpeech(id)); }
        });

        // Se nada acontecer em 15 s, fecha.
        handler.postDelayed(this::finish, 15000);
    }

    private void buildUi() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(0xF2050826);
        int pad = (int) (24 * d);
        root.setPadding(pad, pad, pad, pad);
        root.setOnClickListener(v -> finish());

        orb = new OrbView(this);
        orb.setMode(OrbView.IDLE);
        root.addView(orb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (16 * d), 0, 0, 0);

        TextView brand = text(12, 0xFF534AB7);
        brand.setText("Jarvis · RClean Car");
        status = text(14, 0xFFAFA9EC);
        status.setLetterSpacing(0.1f);
        said = text(26, 0xFFECEDFB);
        said.setPadding(0, (int) (6 * d), 0, (int) (14 * d));
        action = text(16, 0xFFED93B1);

        col.addView(brand);
        col.addView(status);
        engine = text(11, 0xFF85B7EB);
        engine.setPadding(0, (int) (4 * d), 0, 0);
        col.addView(engine);
        col.addView(said);
        col.addView(action);
        root.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout frame = new FrameLayout(this);
        frame.addView(root);
        setContentView(frame);
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    // ---------- fluxo ----------

    private void greet() {
        String g = GREETINGS[new Random().nextInt(GREETINGS.length)];
        status.setText("ATIVADO");
        said.setText(g);
        orb.setMode(OrbView.SPEAKING);
        speak(g, "greet");
    }

    private void speak(String text, String id) {
        if (ttsReady) {
            Bundle b = new Bundle();
            b.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, id);
        } else {
            handler.postDelayed(() -> afterSpeech(id), 900); // sem voz: segue mesmo assim
        }
    }

    private void afterSpeech(String id) {
        if (isFinishing()) return;
        if ("greet".equals(id)) {
            listen();
        } else if ("reply".equals(id)) {
            Runnable a = pendingAction;
            pendingAction = null;
            if (a != null) {
                try {
                    a.run();
                } catch (Exception ignored) { }
            }
            handler.postDelayed(this::finish, a != null ? 400 : 200);
        }
    }

    private void listen() {
        status.setText("OUVINDO");
        said.setText("…");
        action.setText("");
        orb.setMode(OrbView.LISTENING);
        if (SpeechRecognizer.isRecognitionAvailable(this)) listenGoogle();
        else listenVosk();
    }

    private void listenGoogle() {
        engine.setText("Google pt-BR · online");
        google = SpeechRecognizer.createSpeechRecognizer(this);
        google.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float rms) { orb.setLevel((rms + 2) / 12f); }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() { status.setText("PROCESSANDO"); }
            @Override public void onEvent(int eventType, Bundle params) { }

            @Override
            public void onPartialResults(Bundle partial) {
                String t = first(partial);
                if (t != null && !t.isEmpty()) said.setText("\"" + t + "\"");
            }

            @Override
            public void onResults(Bundle results) {
                handle(first(results));
            }

            @Override
            public void onError(int error) {
                if (handled) return;
                if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                        || error == SpeechRecognizer.ERROR_SERVER) {
                    destroyGoogle();
                    listenVosk(); // sem internet: tenta offline
                } else {
                    handle("");
                }
            }
        });
        Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            google.startListening(it);
        } catch (Exception e) {
            destroyGoogle();
            listenVosk();
        }
    }

    private void listenVosk() {
        engine.setText("Vosk · offline");
        try {
            voskRecognizer = new Recognizer(VoskModel.get(this), 16000.0f);
            vosk = new SpeechService(voskRecognizer, 16000.0f);
            vosk.startListening(new org.vosk.android.RecognitionListener() {
                @Override
                public void onPartialResult(String h) {
                    String t = json(h, "partial");
                    if (!t.isEmpty()) said.setText("\"" + t + "\"");
                }

                @Override
                public void onResult(String h) {
                    String t = json(h, "text");
                    if (!t.isEmpty()) handle(t);
                }

                @Override public void onFinalResult(String h) { handle(json(h, "text")); }
                @Override public void onError(Exception e) { handle(""); }
                @Override public void onTimeout() { handle(""); }
            }, 8000);
        } catch (Exception e) {
            handle("");
        }
    }

    private void handle(String text) {
        if (handled || isFinishing()) return;
        handled = true;
        stopRecognizers();
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::finish, 20000);

        if (text == null || text.trim().isEmpty()) {
            said.setText("…");
            reply(new CommandRouter.Reply("Estou aqui se precisar, senhor.", null));
            return;
        }
        said.setText("\"" + text + "\"");
        CommandRouter.Reply r = CommandRouter.route(getApplicationContext(), text);
        if (r.askAi && GeminiClient.isEnabled(this)) {
            askAi(r.query);
        } else {
            reply(r);
        }
    }

    /** Pergunta livre: vai para o Gemini fora da thread principal e responde falando. */
    private void askAi(final String question) {
        status.setText("PENSANDO");
        engine.setText("Gemini · online");
        action.setText("…");
        orb.setMode(OrbView.LISTENING);
        orb.setLevel(0.3f);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            String answer;
            try {
                answer = GeminiClient.ask(app, question);
            } catch (GeminiClient.AiException e) {
                answer = e.getMessage();
            }
            final String spoken = answer;
            handler.post(() -> {
                if (!isFinishing()) reply(new CommandRouter.Reply(spoken, null));
            });
        }).start();
    }

    private void reply(CommandRouter.Reply r) {
        status.setText("RESPONDENDO");
        action.setText(r.speech);
        orb.setMode(OrbView.SPEAKING);
        pendingAction = r.action;
        speak(r.speech, "reply");
    }

    // ---------- áudio ----------

    private void duckMusic() {
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .build();
        try {
            audio.requestAudioFocus(focus);
        } catch (Exception ignored) { }
    }

    private void stopRecognizers() {
        destroyGoogle();
        if (vosk != null) {
            try {
                vosk.stop();
                vosk.shutdown();
            } catch (Exception ignored) { }
            vosk = null;
        }
        if (voskRecognizer != null) {
            try {
                voskRecognizer.close();
            } catch (Exception ignored) { }
            voskRecognizer = null;
        }
    }

    private void destroyGoogle() {
        if (google != null) {
            try {
                google.destroy();
            } catch (Exception ignored) { }
            google = null;
        }
    }

    @Override
    protected void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        stopRecognizers();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (focus != null) {
            try {
                audio.abandonAudioFocusRequest(focus);
            } catch (Exception ignored) { }
        }
        // devolve o microfone para a escuta do "Jarvis" (com uma folga para a ação abrir)
        new Handler(Looper.getMainLooper()).postDelayed(() -> JarvisService.setPaused(false), 1500);
        super.onDestroy();
    }

    private static String first(Bundle b) {
        if (b == null) return null;
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private static String json(String h, String key) {
        try {
            return new JSONObject(h).optString(key, "").trim();
        } catch (Exception e) {
            return "";
        }
    }
}
