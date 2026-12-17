package com.rennan.aura;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Uma conversa com a Aura, sem tela: toca um aviso, ouve, responde pelo Gemini Live
 * com a voz Kore e executa as ações. Rota, ligação e música só começam depois que ela
 * termina de falar. Acaba sozinha depois de 12 s sem ninguém falar.
 */
final class Sessao {

    interface Ouvinte {
        /** Texto curto para a notificação ("Ouvindo", "Respondendo"...). */
        void onEstado(String estado);

        void onFim();
    }

    private static final long IDLE_MS = 12000;
    private static final long TAIL_MS = 450;

    private final Context c;
    private final Ouvinte ouvinte;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioManager am;
    private AudioFocusRequest focus;

    private AuraLive live;
    private AuraAudio audio;
    private TextToSpeech tts;
    private boolean triedWithoutThinking, ended;
    private volatile boolean muted;
    private volatile float micLevel;
    private final List<byte[]> preBuffer = new ArrayList<>();
    private boolean thinking, turnDone, closeAfterSpeech;
    private long tailUntil, lastActivity;
    private Runnable pendingAction;
    private String estado = "";

    /** Resposta de mensagem esperando confirmação (só envia na 2ª chamada, em até 90 s). */
    private String pendingReplyTo, pendingReplyText;
    private long pendingReplyAt;

    Sessao(Context c, Ouvinte ouvinte) {
        this.c = c.getApplicationContext();
        this.ouvinte = ouvinte;
        this.am = c.getSystemService(AudioManager.class);
    }

    void start() {
        lastActivity = System.currentTimeMillis();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .build();
        try {
            am.requestAudioFocus(focus);
        } catch (Exception ignored) { }

        if (Ajustes.key(c).isEmpty()) {
            falarErro("Falta a chave do Gemini. Abra o app da Aura no celular para colocar.");
            return;
        }

        audio = new AuraAudio();
        audio.startPlayer();
        audio.playChime();
        boolean ok = audio.startMic((pcm, len, nivel) -> {
            micLevel = nivel;
            if (muted) return;
            AuraLive l = live;
            if (l != null && l.isReady()) {
                l.sendAudio(pcm, len);
            } else {
                byte[] copy = new byte[len];
                System.arraycopy(pcm, 0, copy, 0, len);
                synchronized (preBuffer) {
                    preBuffer.add(copy);
                    if (preBuffer.size() > 40) preBuffer.remove(0);
                }
            }
        });
        if (!ok) {
            falarErro("Não consegui abrir o microfone.");
            return;
        }
        estado("Conectando");
        handler.post(ticker);
        connect(true);
    }

    private void connect(boolean withThinking) {
        live = new AuraLive(liveListener);
        live.connect(Ajustes.key(c), setup(withThinking));
    }

    void stop() {
        if (ended) return;
        ended = true;
        handler.removeCallbacksAndMessages(null);
        if (live != null) live.close();
        if (audio != null) audio.release();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        try {
            if (focus != null) am.abandonAudioFocusRequest(focus);
        } catch (Exception ignored) { }
        ouvinte.onFim();
    }

    private void estado(String e) {
        if (!e.equals(estado)) {
            estado = e;
            ouvinte.onEstado(e);
        }
    }

    // ---------- Gemini Live ----------

    private final AuraLive.Listener liveListener = new AuraLive.Listener() {
        @Override
        public void onReady() {
            estado("Ouvindo");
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
        }

        @Override
        public void onUserText(String t) {
            turnDone = false;
            thinking = true;
            lastActivity = System.currentTimeMillis();
        }

        @Override
        public void onModelText(String t) {
            thinking = false;
            lastActivity = System.currentTimeMillis();
        }

        @Override
        public void onTurnComplete() {
            turnDone = true;
            thinking = false;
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
            if (ended) return;
            if (beforeReady && !triedWithoutThinking && reason.contains("thinking")) {
                triedWithoutThinking = true;
                connect(false);
                return;
            }
            if (beforeReady) {
                String r = reason.toLowerCase(Locale.ROOT);
                falarErro(r.contains("api key") || r.contains("401") || r.contains("403") || r.contains("1007")
                        ? "A chave do Gemini não foi aceita."
                        : r.contains("quota") || r.contains("1011") || r.contains("429")
                        ? "A cota grátis do Gemini acabou por hoje."
                        : "Não consegui falar com o Gemini. Confira a internet do celular.");
                return;
            }
            closeAfterSpeech = true;
            turnDone = true;
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (ended || audio == null) return;
            long now = System.currentTimeMillis();
            boolean speaking = audio.isSpeaking();
            if (speaking) {
                tailUntil = now + TAIL_MS;
                lastActivity = now;
                thinking = false;
            }
            muted = speaking || now < tailUntil;

            if (speaking) estado("Respondendo");
            else if (thinking) estado("Pensando");
            else if (live != null && live.isReady()) {
                estado("Ouvindo");
                if (micLevel > 0.12f) lastActivity = now;
            }

            if (!speaking && now >= tailUntil && turnDone && (pendingAction != null || closeAfterSpeech)) {
                Runnable a = pendingAction;
                pendingAction = null;
                if (a != null) {
                    try {
                        a.run();
                    } catch (Exception ignored) { }
                }
                handler.postDelayed(Sessao.this::stop, 300);
                return;
            }
            if (!speaking && !thinking && now - lastActivity > IDLE_MS) {
                stop();
                return;
            }
            handler.postDelayed(this, 100);
        }
    };

    /** Sem Gemini: avisa com a voz do celular e encerra. */
    private void falarErro(final String msg) {
        if (live != null) {
            live.close();
            live = null;
        }
        if (audio != null) {
            audio.release();
            audio = null;
        }
        handler.removeCallbacks(ticker);
        estado("Erro: " + msg);
        tts = new TextToSpeech(c, st -> {
            if (st != TextToSpeech.SUCCESS) {
                handler.post(this::stop);
                return;
            }
            tts.setLanguage(new Locale("pt", "BR"));
            tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { handler.post(Sessao.this::stop); }
                @Override public void onError(String id) { handler.post(Sessao.this::stop); }
            });
            tts.speak(msg, TextToSpeech.QUEUE_FLUSH, new Bundle(), "erro");
        });
        handler.postDelayed(this::stop, 12000);
    }

    // ---------- configuração da conversa ----------

    private JSONObject setup(boolean withThinking) {
        try {
            JSONObject gen = new JSONObject()
                    .put("responseModalities", new JSONArray().put("AUDIO"))
                    .put("speechConfig", new JSONObject().put("voiceConfig", new JSONObject()
                            .put("prebuiltVoiceConfig", new JSONObject().put("voiceName", Ajustes.voice(c)))));
            if (withThinking) gen.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
            return new JSONObject()
                    .put("model", "models/" + Ajustes.model(c))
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

    private static String persona() {
        return "Você é a Aura, assistente de voz feminina do Rennan, rodando no celular dele, em Macapá (Amapá, Brasil). "
                + "Normalmente ele está dirigindo com o Android Auto: fale sempre em português do Brasil, com simpatia e "
                + "bem curto, em uma ou duas frases, sem listas longas e sem ler links ou símbolos. Não o chame de senhor. "
                + "Ferramentas: navegar (rota no Waze), ligar (contatos do celular), tocar_musica, midia, volume, "
                + "hora_atual, ler_mensagens e responder_mensagem. Confirme em poucas palavras o que vai fazer, por exemplo "
                + "\"Traçando rota para casa.\" A rota, a ligação e a música começam quando você termina de falar. "
                + "Se ligar achar mais de um contato, pergunte qual. "
                + "Mensagens: para responder, chame responder_mensagem sem confirmar, leia o texto de volta e só envie "
                + "depois que ele disser sim. Leia as mensagens de forma natural e curta. "
                + "Para notícias, clima, placares ou qualquer coisa atual, use a busca do Google. "
                + "Se ele se despedir ou disser que é só isso, chame encerrar_conversa. "
                + "Nunca incentive mexer no celular dirigindo; se algo parecer perigoso, avise com calma.";
    }

    private static JSONArray tools() throws Exception {
        return new JSONArray()
                .put(fn("navegar", "Traça uma rota no Waze. Para casa ou trabalho use \"casa\" ou \"trabalho\".",
                        props("destino", "Para onde ir: casa, trabalho, um endereço ou um lugar"), "destino"))
                .put(fn("ligar", "Liga para um contato do celular pelo nome.",
                        props("nome", "Nome do contato como está na agenda"), "nome"))
                .put(fn("tocar_musica", "Toca uma música, artista, álbum ou playlist no YouTube Music.",
                        props("busca", "O que tocar"), "busca"))
                .put(fn("midia", "Controla o que está tocando.",
                        enumProp("acao", new String[]{"pausar", "continuar", "proxima", "anterior"}), "acao"))
                .put(fn("volume", "Aumenta ou diminui o volume da música.",
                        enumProp("direcao", new String[]{"aumentar", "diminuir"}), "direcao"))
                .put(fn("hora_atual", "Diz a hora e a data de agora.", null, null))
                .put(fn("ler_mensagens", "Lê as mensagens novas do WhatsApp/Telegram.", null, null))
                .put(fn("responder_mensagem", "Responde a última mensagem de uma pessoa. Primeiro chame sem confirmado, "
                                + "leia o texto para o motorista e pergunte se pode enviar; só depois do sim chame de novo com confirmado=true.",
                        new JSONObject()
                                .put("contato", new JSONObject().put("type", "STRING").put("description", "Nome de quem mandou a mensagem"))
                                .put("texto", new JSONObject().put("type", "STRING").put("description", "O que responder"))
                                .put("confirmado", new JSONObject().put("type", "BOOLEAN").put("description", "true só depois que o motorista disse sim")),
                        null))
                .put(fn("encerrar_conversa", "Encerra a conversa depois da resposta, quando ele se despede.", null, null));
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

    private static JSONObject props(String name, String desc) throws Exception {
        return new JSONObject().put(name, new JSONObject().put("type", "STRING").put("description", desc));
    }

    private static JSONObject enumProp(String name, String[] values) throws Exception {
        JSONArray e = new JSONArray();
        for (String v : values) e.put(v);
        return new JSONObject().put(name, new JSONObject().put("type", "STRING").put("enum", e));
    }

    // ---------- ferramentas (lista fechada) ----------

    private JSONObject runTool(String name, JSONObject args) {
        JSONObject r = new JSONObject();
        try {
            switch (name) {
                case "navegar": {
                    final String dest = args.optString("destino", "").trim();
                    if (dest.isEmpty()) return r.put("erro", "Faltou o destino.");
                    pendingAction = () -> Acoes.navegar(c, dest);
                    return r.put("ok", true).put("destino", Acoes.destName(dest));
                }
                case "ligar": {
                    List<Acoes.Contato> found = Acoes.buscarContatos(c, args.optString("nome", ""));
                    if (found.isEmpty()) return r.put("erro", "Não achei esse nome nos contatos do celular.");
                    if (found.size() > 1) {
                        JSONArray names = new JSONArray();
                        for (Acoes.Contato ct : found) names.put(ct.nome);
                        return r.put("varios", names).put("instrucao", "Pergunte qual deles.");
                    }
                    final Acoes.Contato ct = found.get(0);
                    pendingAction = () -> Acoes.ligar(c, ct.numero);
                    return r.put("ok", true).put("contato", ct.nome);
                }
                case "tocar_musica": {
                    final String q = args.optString("busca", "").trim();
                    if (q.isEmpty()) return r.put("erro", "Faltou o que tocar.");
                    pendingAction = () -> Acoes.tocar(c, q);
                    return r.put("ok", true);
                }
                case "midia": {
                    String a = args.optString("acao", "");
                    final int key = "pausar".equals(a) ? KeyEvent.KEYCODE_MEDIA_PAUSE
                            : "continuar".equals(a) ? KeyEvent.KEYCODE_MEDIA_PLAY
                            : "proxima".equals(a) ? KeyEvent.KEYCODE_MEDIA_NEXT
                            : "anterior".equals(a) ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : 0;
                    if (key == 0) return r.put("erro", "Ação desconhecida.");
                    if (key == KeyEvent.KEYCODE_MEDIA_PAUSE) Acoes.midia(c, key);
                    else pendingAction = () -> Acoes.midia(c, key);
                    return r.put("ok", true);
                }
                case "volume":
                    Acoes.volume(c, "aumentar".equals(args.optString("direcao")));
                    return r.put("ok", true);
                case "hora_atual": {
                    Calendar cal = Calendar.getInstance();
                    return r.put("agora", String.format(new Locale("pt", "BR"), "%02d:%02d de %td/%tm/%tY",
                            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal, cal, cal));
                }
                case "ler_mensagens": {
                    if (!MensagensListener.isEnabled(c)) {
                        return r.put("erro", "A Aura ainda não tem acesso às notificações. Libere no app da Aura.");
                    }
                    JSONArray out = new JSONArray();
                    List<Messages.Msg> all = Messages.all();
                    for (int i = all.size() - 1; i >= 0 && out.length() < 6; i--) {
                        Messages.Msg m = all.get(i);
                        if (m.read) continue;
                        out.put(new JSONObject().put("de", m.from).put("texto", m.text).put("app", m.appName()));
                        Messages.markRead(m);
                    }
                    return r.put("mensagens", out).put("total_novas", out.length());
                }
                case "responder_mensagem": {
                    String who = args.optString("contato", "").trim();
                    String txt = args.optString("texto", "").trim();
                    Messages.Msg m = Messages.findFrom(who);
                    if (m == null) return r.put("erro", "Não há mensagem recente dessa pessoa para responder.");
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
                        return r.put("precisa_confirmar", true).put("para", m.from).put("texto", txt)
                                .put("instrucao", "Leia o texto para o motorista e pergunte se pode enviar.");
                    }
                    pendingReplyTo = null;
                    boolean ok = Messages.reply(c, m, txt);
                    return ok ? r.put("ok", true).put("enviado_para", m.from)
                            : r.put("erro", "O WhatsApp não aceitou a resposta pela notificação.");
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
}
