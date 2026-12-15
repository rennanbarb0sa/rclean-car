package com.rennan.rcleancar;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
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
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Recognizer;
import org.vosk.android.SpeechService;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * A tela flutuante da Aura, por cima de qualquer app (Waze, música...).
 *
 * Online: conversa em tempo real pelo Gemini Live com a voz Kore (a mesma da Aura do PC).
 * As ações do carro (rota no Waze, ligar, música, volume) são ferramentas que o Gemini
 * chama; rota, ligação e música só acontecem depois que ela termina de falar, e aí a
 * tela fecha sozinha.
 *
 * Sem internet ou sem chave: modo offline de antes (Google/Vosk + comandos fixos + voz
 * do Android).
 */
public class AuraActivity extends Activity {
    /** true enquanto a tela da Aura está aberta (o serviço usa para saber se abriu). */
    static volatile boolean running;

    private static final String[] GREETINGS = {"Oi! Pode falar.", "Estou ouvindo.", "Pois não?", "Sim?"};

    private static final int GOLD = 0xFFF5B841, GOLD_LIGHT = 0xFFFFD98A, GOLD_DIM = 0xFFB8862E, CREAM = 0xFFFFF4DE;

    /** Fecha depois de tanto tempo sem ninguém falar. */
    private static final long IDLE_MS = 12000;
    /** Microfone fica mudo um pouco depois que ela termina de falar (o eco do som do carro). */
    private static final long TAIL_MS = 450;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private OrbView orb;
    private TextView status, said, action, engine;
    private AudioManager audioManager;
    private AudioFocusRequest focus;
    private Runnable pendingAction;

    // ---------- online ----------
    private AuraLive live;
    private AuraAudio audio;
    private boolean triedWithoutThinking;
    private volatile boolean muted;
    private volatile float micLevel;
    private final List<byte[]> preBuffer = new ArrayList<>();
    private boolean thinking, wasSpeaking, turnDone, closeAfterSpeech;
    private long tailUntil, lastActivity;
    private final StringBuilder modelText = new StringBuilder();
    private final StringBuilder userText = new StringBuilder();
    /** Resposta esperando confirmação (só envia numa segunda chamada, em até 90 s). */
    private String pendingReplyTo, pendingReplyText;
    private long pendingReplyAt;

    // ---------- offline ----------
    private TextToSpeech tts;
    private boolean ttsReady;
    private SpeechRecognizer google;
    private SpeechService vosk;
    private Recognizer voskRecognizer;
    private boolean handled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        running = true;
        AuraService.setPaused(true);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        buildUi();
        duckMusic();

        Context app = getApplicationContext();
        if (Aura.hasOnline(app) && Aura.hasNetwork(app)) {
            startLive(true);
        } else {
            startOffline();
            // diz por que está offline, para saber o que arrumar
            int why = !Aura.isOnlineOn(app) ? R.string.offline_off
                    : Aura.key(app).isEmpty() ? R.string.offline_no_key : R.string.offline_no_net;
            engine.setText(getString(R.string.offline_mode, getString(why)));
        }
    }

    private void buildUi() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF2140C03, 0xE60B0702, 0xD9060402});
        root.setBackground(bg);
        int pad = (int) (24 * d);
        root.setPadding(pad, pad, pad, pad);
        root.setOnClickListener(v -> finish());

        orb = new OrbView(this);
        orb.setMode(OrbView.IDLE);
        root.addView(orb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (16 * d), 0, 0, 0);

        TextView brand = text(12, GOLD_DIM);
        brand.setText("AURA · RClean Car");
        brand.setLetterSpacing(0.2f);
        status = text(14, GOLD);
        status.setLetterSpacing(0.15f);
        engine = text(11, GOLD_DIM);
        engine.setPadding(0, (int) (4 * d), 0, 0);
        said = text(26, CREAM);
        said.setPadding(0, (int) (6 * d), 0, (int) (14 * d));
        action = text(17, GOLD_LIGHT);
        action.setMaxLines(6);

        col.addView(brand);
        col.addView(status);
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

    // =====================================================================
    // Online: Gemini Live
    // =====================================================================

    private void startLive(boolean withThinking) {
        status.setText("CONECTANDO");
        engine.setText("Gemini Live · voz " + Aura.voice(this));
        said.setText("Oi! Pode falar.");
        action.setText("");
        orb.setMode(OrbView.THINKING);
        lastActivity = System.currentTimeMillis();

        if (audio == null) {
            audio = new AuraAudio();
            audio.startPlayer();
            boolean ok = audio.startMic((pcm, len, nivel) -> {
                micLevel = nivel;
                if (muted) return;
                AuraLive l = live;
                if (l != null && l.isReady()) {
                    l.sendAudio(pcm, len);
                } else {
                    // guarda o que você falar enquanto conecta ("Aura, me leva pra casa" de uma vez)
                    byte[] copy = new byte[len];
                    System.arraycopy(pcm, 0, copy, 0, len);
                    synchronized (preBuffer) {
                        preBuffer.add(copy);
                        if (preBuffer.size() > 40) preBuffer.remove(0); // no máximo 4 s
                    }
                }
            });
            if (!ok) {
                audio.release();
                audio = null;
                fallbackOffline("Não consegui abrir o microfone.");
                return;
            }
            handler.post(ticker);
        }

        live = new AuraLive(liveListener);
        live.connect(Aura.key(this), setup(withThinking));
    }

    private final AuraLive.Listener liveListener = new AuraLive.Listener() {
        @Override
        public void onReady() {
            status.setText("OUVINDO");
            orb.setMode(OrbView.LISTENING);
            List<byte[]> copy;
            synchronized (preBuffer) {
                copy = new ArrayList<>(preBuffer);
                preBuffer.clear();
            }
            for (byte[] b : copy) live.sendAudio(b, b.length);
        }

        @Override
        public void onAudio(byte[] pcm) {
            if (audio != null) audio.play(pcm);
        }

        @Override
        public void onInterrupted() {
            if (audio != null) audio.flush();
            modelText.setLength(0);
        }

        @Override
        public void onUserText(String t) {
            if (turnDone) { // começou uma nova fala sua
                userText.setLength(0);
                turnDone = false;
            }
            userText.append(t);
            said.setText("\"" + userText.toString().trim() + "\"");
            thinking = true;
            lastActivity = System.currentTimeMillis();
        }

        @Override
        public void onModelText(String t) {
            thinking = false;
            modelText.append(t);
            action.setText(modelText.toString().trim());
            lastActivity = System.currentTimeMillis();
        }

        @Override
        public void onTurnComplete() {
            turnDone = true;
            thinking = false;
            modelText.setLength(0);
            lastActivity = System.currentTimeMillis();
        }

        @Override
        public void onToolCall(String id, String name, JSONObject args) {
            thinking = true;
            lastActivity = System.currentTimeMillis();
            JSONObject res = runTool(name, args);
            if (live != null) live.sendToolResponse(id, name, res);
        }

        @Override
        public void onClosed(String reason, boolean beforeReady) {
            if (isFinishing()) return;
            if (beforeReady && !triedWithoutThinking && reason.contains("thinking")) {
                triedWithoutThinking = true; // modelo sem "thinkingConfig": tenta de novo sem
                startLive(false);
                return;
            }
            if (beforeReady) {
                String r = reason.toLowerCase(Locale.ROOT);
                String why = r.contains("api key") || r.contains("401") || r.contains("403") || r.contains("1007")
                        ? "A chave do Gemini não foi aceita."
                        : r.contains("quota") || r.contains("1011") || r.contains("429")
                        ? "A cota grátis do Gemini acabou por hoje."
                        : "Não consegui falar com o Gemini.";
                fallbackOffline(why);
                return;
            }
            // caiu no meio da conversa: espera ela terminar de falar e fecha
            closeAfterSpeech = true;
            turnDone = true;
        }
    };

    /** Roda a cada 100 ms: estado da esfera, microfone mudo, ação depois da fala, tempo sem uso. */
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || audio == null) return;
            long now = System.currentTimeMillis();
            boolean speaking = audio.isSpeaking();
            if (speaking) {
                tailUntil = now + TAIL_MS;
                lastActivity = now;
                thinking = false;
            }
            muted = speaking || now < tailUntil;

            if (speaking) {
                orb.setMode(OrbView.SPEAKING);
                orb.setLevel(audio.outLevel());
                status.setText("RESPONDENDO");
            } else if (thinking) {
                orb.setMode(OrbView.THINKING);
                status.setText("PENSANDO");
            } else if (live != null && live.isReady()) {
                orb.setMode(OrbView.LISTENING);
                orb.setLevel(micLevel);
                status.setText("OUVINDO");
                if (micLevel > 0.12f) lastActivity = now;
            }

            // terminou de falar: executa a ação pendente (Waze, ligação...) e fecha
            if (!speaking && now >= tailUntil && turnDone && (pendingAction != null || closeAfterSpeech)) {
                runPendingAndClose();
                return;
            }
            if (!speaking && !thinking && now - lastActivity > IDLE_MS) {
                finish();
                return;
            }
            wasSpeaking = speaking;
            handler.postDelayed(this, 100);
        }
    };

    private void runPendingAndClose() {
        Runnable a = pendingAction;
        pendingAction = null;
        if (a != null) {
            try {
                a.run();
            } catch (Exception ignored) { }
        }
        handler.postDelayed(this::finish, a != null ? 400 : 150);
    }

    private void fallbackOffline(String why) {
        offlineReason = why;
        if (live != null) {
            live.close();
            live = null;
        }
        if (audio != null) {
            audio.release();
            audio = null;
        }
        handler.removeCallbacks(ticker);
        action.setText(why + " Usando o modo offline.");
        startOffline();
    }

    // ---------- configuração da sessão ----------

    private JSONObject setup(boolean withThinking) {
        try {
            JSONObject gen = new JSONObject()
                    .put("responseModalities", new JSONArray().put("AUDIO"))
                    .put("speechConfig", new JSONObject().put("voiceConfig", new JSONObject()
                            .put("prebuiltVoiceConfig", new JSONObject().put("voiceName", Aura.voice(this)))));
            if (withThinking) gen.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));

            return new JSONObject()
                    .put("model", "models/" + Aura.model(this))
                    .put("generationConfig", gen)
                    .put("systemInstruction", new JSONObject().put("parts",
                            new JSONArray().put(new JSONObject().put("text", persona()))))
                    .put("tools", new JSONArray()
                            .put(new JSONObject().put("googleSearch", new JSONObject()))
                            .put(new JSONObject().put("functionDeclarations", tools())))
                    .put("realtimeInputConfig", new JSONObject().put("automaticActivityDetection", new JSONObject()
                            .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                            .put("silenceDurationMs", 600)))
                    .put("inputAudioTranscription", new JSONObject())
                    .put("outputAudioTranscription", new JSONObject());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private String persona() {
        StringBuilder fav = new StringBuilder();
        for (Aura.Contact ct : Aura.contacts(this)) {
            if (fav.length() > 0) fav.append(", ");
            fav.append(ct.name);
        }
        return "Você é a Aura, assistente de voz feminina dentro do carro do Rennan, em Macapá (Amapá, Brasil). "
                + "Fale sempre em português do Brasil, com simpatia e de forma bem curta: o motorista está dirigindo, "
                + "então responda em uma ou duas frases, sem listas longas e sem ler links ou símbolos. "
                + "Não chame o motorista de senhor. "
                + "Use as ferramentas para agir no carro: navegar (rota no Waze), ligar (só para os contatos favoritos), "
                + "tocar_musica, midia, volume e hora_atual. Confirme em poucas palavras o que vai fazer, por exemplo "
                + "\"Traçando rota para casa.\" A rota, a ligação e a música começam quando você termina de falar. "
                + "Para notícias, clima, placares ou qualquer coisa atual, use a busca do Google. "
                + "Mensagens: ler_mensagens lê as novas do WhatsApp; para responder, use responder_mensagem, leia o texto "
                + "de volta e só envie depois que o motorista confirmar. Leia as mensagens de forma natural e curta. "
                + "Se o motorista se despedir ou disser que é só isso, chame encerrar_conversa. "
                + "Nunca incentive mexer no celular dirigindo e, se algo parecer perigoso, avise com calma. "
                + (fav.length() > 0 ? "Contatos favoritos para ligar: " + fav + ". " : "Ainda não há contatos favoritos salvos. ");
    }

    private static JSONArray tools() throws Exception {
        return new JSONArray()
                .put(fn("navegar", "Traça uma rota no Waze. Para casa ou trabalho use \"casa\" ou \"trabalho\".",
                        props("destino", "string", "Para onde ir: casa, trabalho, um endereço ou um lugar"), "destino"))
                .put(fn("ligar", "Liga para um dos contatos favoritos salvos na central.",
                        props("nome", "string", "Nome do contato favorito"), "nome"))
                .put(fn("tocar_musica", "Toca uma música, artista, álbum ou playlist no app de música.",
                        props("busca", "string", "O que tocar"), "busca"))
                .put(fn("midia", "Controla o que está tocando.",
                        enumProp("acao", new String[]{"pausar", "continuar", "proxima", "anterior"}), "acao"))
                .put(fn("volume", "Aumenta ou diminui o volume do som do carro.",
                        enumProp("direcao", new String[]{"aumentar", "diminuir"}), "direcao"))
                .put(fn("ler_mensagens", "Lê as mensagens novas do WhatsApp/Telegram que chegaram na central.", null, null))
                .put(fn("responder_mensagem", "Responde a última mensagem de uma pessoa. Primeiro chame sem confirmado, "
                                + "leia o texto para o motorista e pergunte se pode enviar; só depois do sim chame de novo com confirmado=true.",
                        replyProps(), null))
                .put(fn("hora_atual", "Diz a hora e a data de agora.", null, null))
                .put(fn("encerrar_conversa", "Fecha a Aura depois da resposta, quando o motorista se despede.", null, null));
    }

    private static JSONObject fn(String name, String desc, JSONObject props, String required) throws Exception {
        JSONObject f = new JSONObject().put("name", name).put("description", desc);
        if (props != null) {
            JSONObject params = new JSONObject().put("type", "OBJECT").put("properties", props);
            if (required != null) params.put("required", new JSONArray().put(required));
            f.put("parameters", params);
        }
        return f;
    }

    private static JSONObject props(String name, String type, String desc) throws Exception {
        return new JSONObject().put(name, new JSONObject().put("type", type.toUpperCase(Locale.ROOT)).put("description", desc));
    }

    private static JSONObject replyProps() throws Exception {
        return new JSONObject()
                .put("contato", new JSONObject().put("type", "STRING").put("description", "Nome de quem mandou a mensagem"))
                .put("texto", new JSONObject().put("type", "STRING").put("description", "O que responder"))
                .put("confirmado", new JSONObject().put("type", "BOOLEAN").put("description", "true só depois que o motorista disse sim"));
    }

    private static JSONObject enumProp(String name, String[] values) throws Exception {
        JSONArray e = new JSONArray();
        for (String v : values) e.put(v);
        return new JSONObject().put(name, new JSONObject().put("type", "STRING").put("enum", e));
    }

    // ---------- ferramentas do carro (lista fechada) ----------

    private JSONObject runTool(String name, JSONObject args) {
        final Context c = getApplicationContext();
        JSONObject r = new JSONObject();
        try {
            switch (name) {
                case "navegar": {
                    String dest = args.optString("destino", "").trim();
                    if (dest.isEmpty()) return r.put("erro", "Faltou o destino.");
                    pendingAction = CommandRouter.navigateAction(c, dest);
                    action.setText("Rota: " + CommandRouter.destName(dest));
                    return r.put("ok", true).put("aviso", "A rota abre no Waze quando você terminar de falar.");
                }
                case "ligar": {
                    Aura.Contact ct = Aura.findContact(c, args.optString("nome", ""));
                    if (ct == null) {
                        StringBuilder fav = new StringBuilder();
                        for (Aura.Contact x : Aura.contacts(c)) fav.append(fav.length() > 0 ? ", " : "").append(x.name);
                        return r.put("erro", "Esse contato não está nos favoritos.")
                                .put("favoritos", fav.length() > 0 ? fav.toString() : "nenhum");
                    }
                    final String number = ct.number;
                    pendingAction = () -> CommandRouter.call(c, number);
                    action.setText("Ligando para " + ct.name);
                    return r.put("ok", true).put("contato", ct.name);
                }
                case "tocar_musica": {
                    final String q = args.optString("busca", "").trim();
                    if (q.isEmpty()) return r.put("erro", "Faltou o que tocar.");
                    pendingAction = () -> CommandRouter.playSearch(c, q);
                    action.setText("Tocar: " + q);
                    return r.put("ok", true);
                }
                case "midia": {
                    String a = args.optString("acao", "");
                    int key = "pausar".equals(a) ? KeyEvent.KEYCODE_MEDIA_PAUSE
                            : "continuar".equals(a) ? KeyEvent.KEYCODE_MEDIA_PLAY
                            : "proxima".equals(a) ? KeyEvent.KEYCODE_MEDIA_NEXT
                            : "anterior".equals(a) ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : 0;
                    if (key == 0) return r.put("erro", "Ação desconhecida.");
                    if (key == KeyEvent.KEYCODE_MEDIA_PAUSE) CommandRouter.transport(c, key);
                    else {
                        final int k = key;
                        pendingAction = () -> CommandRouter.transport(c, k);
                    }
                    return r.put("ok", true);
                }
                case "volume": {
                    boolean up = "aumentar".equals(args.optString("direcao"));
                    CommandRouter.volume(c, up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER);
                    return r.put("ok", true);
                }
                case "ler_mensagens": {
                    JSONArray out = new JSONArray();
                    List<Messages.Msg> all = Messages.all();
                    for (int i = all.size() - 1; i >= 0 && out.length() < 6; i--) {
                        Messages.Msg m = all.get(i);
                        if (m.read) continue;
                        out.put(new JSONObject().put("de", m.from).put("texto", m.text).put("app", m.appName()));
                        Messages.markRead(m);
                    }
                    if (!MediaListener.isEnabled(c)) return r.put("erro", "A central ainda não tem acesso às notificações.");
                    return r.put("mensagens", out).put("total_novas", out.length());
                }
                case "responder_mensagem": {
                    String who = args.optString("contato", "").trim();
                    String txt = args.optString("texto", "").trim();
                    Messages.Msg m = Messages.findFrom(who);
                    if (m == null) return r.put("erro", "Não há mensagem recente dessa pessoa para responder. Só dá para responder quem mandou mensagem.");
                    if (txt.isEmpty()) return r.put("erro", "Faltou o texto da resposta.");
                    long now = System.currentTimeMillis();
                    // Trava no código: só envia se já houve um pedido igual, sem confirmação, há menos de 90 s.
                    boolean confirmed = args.optBoolean("confirmado", false)
                            && m.from.equals(pendingReplyTo) && txt.equals(pendingReplyText)
                            && now - pendingReplyAt < 90_000;
                    if (!confirmed) {
                        pendingReplyTo = m.from;
                        pendingReplyText = txt;
                        pendingReplyAt = now;
                        action.setText("Responder " + m.from + ": \"" + txt + "\"?");
                        return r.put("precisa_confirmar", true).put("para", m.from).put("texto", txt)
                                .put("instrucao", "Leia o texto para o motorista e pergunte se pode enviar.");
                    }
                    pendingReplyTo = null;
                    boolean ok = Messages.reply(c, m, txt);
                    action.setText(ok ? "Enviado para " + m.from : "Não consegui enviar");
                    return ok ? r.put("ok", true).put("enviado_para", m.from)
                            : r.put("erro", "O WhatsApp não aceitou a resposta pela notificação.");
                }
                case "hora_atual": {
                    Calendar cal = Calendar.getInstance();
                    return r.put("agora", String.format(new Locale("pt", "BR"), "%02d:%02d de %td/%tm/%tY",
                            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal, cal, cal));
                }
                case "encerrar_conversa":
                    closeAfterSpeech = true;
                    return r.put("ok", true);
                default:
                    return r.put("erro", "Ferramenta desconhecida.");
            }
        } catch (Exception e) {
            try {
                return r.put("erro", "Não consegui fazer isso agora.");
            } catch (Exception ignored) {
                return r;
            }
        }
    }

    // =====================================================================
    // Offline: Google/Vosk + comandos fixos + voz do Android
    // =====================================================================

    private String offlineReason;

    private void startOffline() {
        engine.setText(offlineReason != null ? "Modo offline · " + offlineReason : "Modo offline");
        tts = new TextToSpeech(this, st -> {
            if (st == TextToSpeech.SUCCESS) {
                BrazilVoice.apply(tts);
                tts.setSpeechRate(1.05f);
                tts.setPitch(1.05f);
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

    private void greet() {
        String g = GREETINGS[new Random().nextInt(GREETINGS.length)];
        status.setText("ATIVADA");
        said.setText(g);
        orb.setMode(OrbView.SPEAKING);
        orb.setLevel(0.5f);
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
        orb.setMode(OrbView.LISTENING);
        if (SpeechRecognizer.isRecognitionAvailable(this)) listenGoogle();
        else listenVosk();
    }

    private void listenGoogle() {
        if (offlineReason == null && engine.getText().toString().equals("Modo offline")) engine.setText("Modo offline · reconhecimento Google");
        google = SpeechRecognizer.createSpeechRecognizer(this);
        google.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float rms) { orb.setLevel((rms + 2) / 12f); }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() {
                status.setText("PENSANDO");
                orb.setMode(OrbView.THINKING);
            }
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
        if (engine.getText().toString().equals("Modo offline")) engine.setText("Modo offline · Vosk");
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
            reply(new CommandRouter.Reply("Estou aqui se precisar.", null));
            return;
        }
        said.setText("\"" + text + "\"");
        CommandRouter.Reply r = CommandRouter.route(getApplicationContext(), text);
        if (r.askAi) {
            reply(new CommandRouter.Reply("Sem internet eu só consigo rotas, ligações, música e volume.", null));
        } else {
            reply(r);
        }
    }

    private void reply(CommandRouter.Reply r) {
        status.setText("RESPONDENDO");
        action.setText(r.speech);
        orb.setMode(OrbView.SPEAKING);
        orb.setLevel(0.5f);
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
            audioManager.requestAudioFocus(focus);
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
        if (live != null) live.close();
        if (audio != null) audio.release();
        stopRecognizers();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (focus != null) {
            try {
                audioManager.abandonAudioFocusRequest(focus);
            } catch (Exception ignored) { }
        }
        // devolve o microfone para a escuta do "Aura" (com uma folga para a ação abrir)
        new Handler(Looper.getMainLooper()).postDelayed(() -> AuraService.setPaused(false), 1500);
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
