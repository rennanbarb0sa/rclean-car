package com.rennan.rcleancar;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * Conversa em tempo real com o Gemini Live (a mesma tecnologia da Aura do PC):
 * manda o microfone em PCM 16 kHz e recebe a voz em PCM 24 kHz pela mesma conexão.
 * As ferramentas do carro (Waze, ligar, música...) chegam como "toolCall" e são
 * respondidas com {@link #sendToolResponse}.
 *
 * Os eventos chegam na thread principal, menos o áudio, que vai direto para o player
 * (sem passar pela thread da tela, para não engasgar).
 */
final class AuraLive {

    interface Listener {
        void onReady();

        /** Voz da Aura: PCM 16 bits, mono, 24 kHz. Chamado fora da thread principal. */
        void onAudio(byte[] pcm);

        void onInterrupted();

        void onUserText(String text);

        void onModelText(String text);

        void onTurnComplete();

        void onToolCall(String id, String name, JSONObject args);

        /** A conexão fechou. {@code beforeReady}: caiu antes de ficar pronta (erro de chave, cota, rede). */
        void onClosed(String reason, boolean beforeReady);
    }

    private static final String URL = "wss://generativelanguage.googleapis.com/ws/"
            + "google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent";

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .build();

    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebSocket ws;
    private volatile boolean ready;
    private volatile boolean closed;

    AuraLive(Listener listener) {
        this.listener = listener;
    }

    boolean isReady() {
        return ready && !closed;
    }

    void connect(String key, final JSONObject setup) {
        // A chave vai no cabeçalho x-goog-api-key, que aceita os dois formatos (AQ. e AIza).
        // As antigas (AIza) também vão no endereço, como sempre funcionou no PC.
        String url = key.startsWith("AIza") ? URL + "?key=" + key : URL;
        Request req = new Request.Builder().url(url).header("x-goog-api-key", key).build();
        ws = HTTP.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                try {
                    webSocket.send(new JSONObject().put("setup", setup).toString());
                } catch (Exception e) {
                    webSocket.cancel();
                }
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                handle(text);
            }

            @Override
            public void onMessage(WebSocket webSocket, ByteString bytes) {
                handle(bytes.utf8()); // o Gemini às vezes manda o JSON como binário
            }

            @Override
            public void onClosing(WebSocket webSocket, int code, String reason) {
                webSocket.close(1000, null);
                finish(code + " " + reason);
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                finish(code + " " + reason);
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                String why = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                if (response != null) why = response.code() + " " + why;
                finish(why);
            }
        });
    }

    private void finish(final String reason) {
        if (closed) return;
        closed = true;
        final boolean before = !ready;
        main.post(() -> listener.onClosed(reason == null ? "" : reason, before));
    }

    /** Pedaço do microfone (PCM 16 bits, mono, 16 kHz). */
    void sendAudio(byte[] pcm, int len) {
        if (!isReady() || ws == null) return;
        try {
            JSONObject audio = new JSONObject()
                    .put("data", Base64.encodeToString(pcm, 0, len, Base64.NO_WRAP))
                    .put("mimeType", "audio/pcm;rate=16000");
            ws.send(new JSONObject().put("realtimeInput", new JSONObject().put("audio", audio)).toString());
        } catch (Exception ignored) { }
    }

    void sendToolResponse(String id, String name, JSONObject response) {
        if (ws == null || closed) return;
        try {
            JSONObject fr = new JSONObject().put("name", name).put("response", response);
            if (id != null) fr.put("id", id);
            JSONObject msg = new JSONObject().put("toolResponse",
                    new JSONObject().put("functionResponses", new JSONArray().put(fr)));
            ws.send(msg.toString());
        } catch (Exception ignored) { }
    }

    void close() {
        closed = true;
        if (ws != null) {
            try {
                ws.close(1000, "fim");
            } catch (Exception ignored) { }
        }
    }

    // ---------- mensagens do servidor ----------

    private void handle(String json) {
        final JSONObject m;
        try {
            m = new JSONObject(json);
        } catch (Exception e) {
            return;
        }

        if (m.has("setupComplete")) {
            ready = true;
            main.post(listener::onReady);
        }

        JSONObject sc = m.optJSONObject("serverContent");
        if (sc != null) {
            JSONObject turn = sc.optJSONObject("modelTurn");
            JSONArray parts = turn != null ? turn.optJSONArray("parts") : null;
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject inline = parts.optJSONObject(i) != null ? parts.optJSONObject(i).optJSONObject("inlineData") : null;
                    String data = inline != null ? inline.optString("data", "") : "";
                    if (!data.isEmpty()) {
                        try {
                            listener.onAudio(Base64.decode(data, Base64.DEFAULT));
                        } catch (Exception ignored) { }
                    }
                }
            }
            final String user = text(sc.optJSONObject("inputTranscription"));
            final String model = text(sc.optJSONObject("outputTranscription"));
            if (!user.isEmpty()) main.post(() -> listener.onUserText(user));
            if (!model.isEmpty()) main.post(() -> listener.onModelText(model));
            if (sc.optBoolean("interrupted")) main.post(listener::onInterrupted);
            if (sc.optBoolean("turnComplete")) main.post(listener::onTurnComplete);
        }

        JSONObject tc = m.optJSONObject("toolCall");
        JSONArray calls = tc != null ? tc.optJSONArray("functionCalls") : null;
        if (calls != null) {
            for (int i = 0; i < calls.length(); i++) {
                final JSONObject fc = calls.optJSONObject(i);
                if (fc == null) continue;
                final String id = fc.has("id") ? fc.optString("id") : null;
                final String name = fc.optString("name");
                final JSONObject args = fc.optJSONObject("args") != null ? fc.optJSONObject("args") : new JSONObject();
                main.post(() -> listener.onToolCall(id, name, args));
            }
        }
    }

    private static String text(JSONObject o) {
        return o == null ? "" : o.optString("text", "");
    }
}
