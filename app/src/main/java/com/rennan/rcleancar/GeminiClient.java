package com.rennan.rcleancar;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Perguntas livres do Jarvis pela API do Gemini (plano grátis do Google AI Studio).
 * A chave fica só na central (SharedPreferences). Respostas curtas, faladas, em pt-BR.
 * Lembra a conversa por alguns minutos para perguntas de continuação.
 */
final class GeminiClient {
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    /** Modelos do plano grátis, do mais leve ao maior; usa o primeiro que responder. */
    private static final String[] DEFAULT_MODELS = {"gemini-flash-lite-latest", "gemini-flash-latest"};
    private static String[] MODELS = DEFAULT_MODELS;
    private static boolean discovered;
    private static final long MEMORY_MS = 5 * 60 * 1000L;
    private static final int MAX_TURNS = 6;

    private static final List<String[]> history = new ArrayList<>(); // {role, text}
    private static long lastTurn;
    private static int workingModel;

    private GeminiClient() {}

    static final class AiException extends Exception {
        AiException(String spoken) {
            super(spoken);
        }
    }

    // ---------- configurações ----------

    static String key(Context c) {
        return Jarvis.prefs(c).getString("gemini_key", "").trim();
    }

    static void setKey(Context c, String k) {
        Jarvis.prefs(c).edit().putString("gemini_key", k == null ? "" : k.trim()).apply();
    }

    static boolean isEnabled(Context c) {
        return Jarvis.prefs(c).getBoolean("gemini_on", true) && !key(c).isEmpty();
    }

    static boolean isSwitchOn(Context c) {
        return Jarvis.prefs(c).getBoolean("gemini_on", true);
    }

    static void setSwitch(Context c, boolean on) {
        Jarvis.prefs(c).edit().putBoolean("gemini_on", on).apply();
    }

    /** Chave escondida para mostrar na tela: AIza••••••Xq7 */
    static String masked(String k) {
        if (k == null || k.length() < 10) return k == null ? "" : k.replaceAll(".", "•");
        return k.substring(0, 4) + "••••••••••••" + k.substring(k.length() - 3);
    }

    static int usedToday(Context c) {
        SharedPreferences p = Jarvis.prefs(c);
        return today().equals(p.getString("ai_day", "")) ? p.getInt("ai_count", 0) : 0;
    }

    private static void countUse(Context c) {
        SharedPreferences p = Jarvis.prefs(c);
        String d = today();
        int n = d.equals(p.getString("ai_day", "")) ? p.getInt("ai_count", 0) : 0;
        p.edit().putString("ai_day", d).putInt("ai_count", n + 1).apply();
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    // ---------- pergunta ----------

    /** Faz a pergunta e devolve a resposta pronta para falar. Rodar fora da thread principal. */
    static synchronized String ask(Context c, String question) throws AiException {
        String k = key(c);
        if (k.isEmpty()) throw new AiException("A inteligência ainda não foi configurada, senhor.");

        long now = System.currentTimeMillis();
        if (now - lastTurn > MEMORY_MS) history.clear();

        JSONObject body;
        try {
            body = buildBody(question);
        } catch (Exception e) {
            throw new AiException("Não consegui montar a pergunta, senhor.");
        }

        for (int i = workingModel; i < MODELS.length; i++) {
            int code;
            String resp;
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(BASE + MODELS[i] + ":generateContent").openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(15000);
                con.setDoOutput(true);
                con.setRequestMethod("POST");
                con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                con.setRequestProperty("x-goog-api-key", k);
                try (OutputStream os = con.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                code = con.getResponseCode();
                resp = read(code >= 400 ? con.getErrorStream() : con.getInputStream());
                con.disconnect();
            } catch (IOException e) {
                throw new AiException("Estou sem internet agora, senhor.");
            }

            if (code == 404) continue; // modelo indisponível: tenta o próximo
            if (code == 429) throw new AiException("Atingi o limite grátis por agora, senhor. Tente daqui a pouco.");
            if (code == 400 || code == 401 || code == 403) {
                throw new AiException("A chave da inteligência não foi aceita, senhor. Confira nas configurações.");
            }
            if (code != 200) throw new AiException("A inteligência não respondeu agora, senhor.");

            String text = parse(resp);
            if (text == null || text.isEmpty()) throw new AiException("Não tenho uma resposta para isso, senhor.");
            workingModel = i;
            remember("user", question);
            remember("model", text);
            lastTurn = now;
            countUse(c);
            return text;
        }
        // Nenhum nome conhecido respondeu: pergunta ao Google quais modelos a chave pode usar e tenta de novo.
        if (!discovered) {
            discovered = true;
            String found = discoverModel(k);
            if (found != null) {
                MODELS = new String[]{found};
                workingModel = 0;
                return ask(c, question);
            }
        }
        throw new AiException("A inteligência não está disponível agora, senhor.");
    }

    /** Lista os modelos da chave e escolhe um "flash" (de preferência lite) que gere texto. */
    private static String discoverModel(String k) {
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(BASE.substring(0, BASE.length() - 1) + "?pageSize=200").openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(15000);
            con.setRequestProperty("x-goog-api-key", k);
            if (con.getResponseCode() != 200) return null;
            JSONArray models = new JSONObject(read(con.getInputStream())).optJSONArray("models");
            con.disconnect();
            if (models == null) return null;
            String lite = null, flash = null;
            for (int i = 0; i < models.length(); i++) {
                JSONObject m = models.getJSONObject(i);
                String name = m.optString("name", "").replace("models/", "");
                JSONArray methods = m.optJSONArray("supportedGenerationMethods");
                if (methods == null || !methods.toString().contains("generateContent")) continue;
                if (!name.contains("flash") || name.contains("image") || name.contains("tts")
                        || name.contains("audio") || name.contains("live")) continue;
                if (name.contains("lite") && lite == null) lite = name;
                if (flash == null) flash = name;
            }
            return lite != null ? lite : flash;
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject buildBody(String question) throws Exception {
        String hora = new SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy, HH:mm", new Locale("pt", "BR")).format(new Date());
        String sys = "Você é o Jarvis, assistente de voz dentro de um carro, no Brasil (Macapá, Amapá). "
                + "Agora é " + hora + ". "
                + "Responda SEMPRE em português do Brasil, em no máximo duas frases curtas, como fala natural. "
                + "Não use markdown, listas, emojis nem símbolos; números por extenso quando for mais natural falar. "
                + "Trate o usuário por 'senhor', com educação e um toque de mordomo. "
                + "O motorista está dirigindo: seja direto e nunca peça para ele ler algo na tela. "
                + "Se a pergunta depender de informação em tempo real que você não tem (trânsito, clima atual, se uma loja está aberta), "
                + "diga isso em uma frase.";
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", sys))));
        JSONArray contents = new JSONArray();
        for (String[] t : history) {
            contents.put(new JSONObject().put("role", t[0])
                    .put("parts", new JSONArray().put(new JSONObject().put("text", t[1]))));
        }
        contents.put(new JSONObject().put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", question))));
        body.put("contents", contents);
        body.put("generationConfig", new JSONObject().put("maxOutputTokens", 160).put("temperature", 0.7));
        return body;
    }

    private static String parse(String resp) {
        try {
            JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return null;
            JSONArray parts = cands.getJSONObject(0).getJSONObject("content").getJSONArray("parts");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text", ""));
            // limpa qualquer formatação que escape
            return sb.toString().replaceAll("[*_#`>]", "").replaceAll("\\s+", " ").trim();
        } catch (Exception e) {
            return null;
        }
    }

    private static void remember(String role, String text) {
        history.add(new String[]{role, text});
        while (history.size() > MAX_TURNS * 2) history.remove(0);
    }

    static synchronized void forget() {
        history.clear();
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream is = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
