package com.rennan.rcleancar;

import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Locale;

/**
 * Recebe a chave do Gemini pelo navegador do celular, para não precisar digitar
 * 39 caracteres na central. Abre uma página simples só na rede local (Wi-Fi/roteador
 * do celular), exige o código de 4 dígitos mostrado na central, aceita uma única chave
 * e desliga sozinho depois de 5 minutos ou assim que recebe. A chave nunca é mostrada
 * de volta na página.
 */
final class KeyReceiver {

    interface Callback {
        /** Chave recebida e válida (já com o formato conferido). Na thread principal. */
        void onKey(String key);

        void onStopped();
    }

    static final int PORT = 8765;
    private static final long LIFETIME_MS = 5 * 60 * 1000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Callback callback;
    final String code;
    private volatile boolean running;
    private ServerSocket server;
    private int wrongTries;

    KeyReceiver(Callback callback) {
        this.callback = callback;
        this.code = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
    }

    /** IP da central na rede local, ou null se não estiver em nenhuma rede. */
    static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    boolean start() {
        try {
            server = new ServerSocket(PORT);
            server.setSoTimeout(1000);
        } catch (Exception e) {
            return false;
        }
        running = true;
        final long until = System.currentTimeMillis() + LIFETIME_MS;
        new Thread(() -> {
            while (running && System.currentTimeMillis() < until) {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(5000);
                    handle(s);
                } catch (SocketTimeoutException ignored) {
                } catch (Exception e) {
                    if (!running) break;
                }
            }
            stop();
        }, "receber-chave").start();
        return true;
    }

    void stop() {
        boolean was = running;
        running = false;
        try {
            if (server != null) server.close();
        } catch (Exception ignored) { }
        if (was) main.post(callback::onStopped);
    }

    private void handle(Socket s) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String first = in.readLine();
        if (first == null) return;
        int length = 0;
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) {
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                try {
                    length = Integer.parseInt(line.substring(15).trim());
                } catch (NumberFormatException ignored) { }
            }
        }
        if (first.startsWith("POST")) {
            length = Math.min(length, 2000);
            char[] buf = new char[length];
            int read = 0;
            while (read < length) {
                int n = in.read(buf, read, length - read);
                if (n < 0) break;
                read += n;
            }
            String body = new String(buf, 0, read);
            String gotCode = field(body, "codigo").trim();
            String key = field(body, "chave").replaceAll("\\s", "");
            if (wrongTries >= 5) {
                reply(s, page("Muitas tentativas. Gere um código novo na central.", false));
                stop();
            } else if (!code.equals(gotCode)) {
                wrongTries++;
                reply(s, page("Código errado. Confira o número na tela da central.", true));
            } else if (!key.startsWith("AIza") || key.length() < 30) {
                reply(s, page("Isso não parece uma chave do Gemini (começa com AIza). Copie de novo no AI Studio.", true));
            } else {
                reply(s, page("Chave recebida! Pode voltar para a central.", false));
                final String k = key;
                main.post(() -> callback.onKey(k));
                stop();
            }
        } else {
            reply(s, page(null, true));
        }
    }

    private static String field(String body, String name) {
        for (String part : body.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(name)) {
                try {
                    return URLDecoder.decode(part.substring(eq + 1), "UTF-8");
                } catch (Exception e) {
                    return "";
                }
            }
        }
        return "";
    }

    private static void reply(Socket s, String html) throws Exception {
        byte[] b = html.getBytes(StandardCharsets.UTF_8);
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n"
                + "Content-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    private static String page(String msg, boolean form) {
        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><html lang=pt-BR><head><meta charset=utf-8>")
                .append("<meta name=viewport content='width=device-width,initial-scale=1'><title>Aura · chave</title>")
                .append("<style>body{font-family:sans-serif;background:#140c03;color:#fff4de;padding:24px;max-width:480px;margin:auto}")
                .append("h1{color:#f5b841;font-size:24px}input{width:100%;box-sizing:border-box;font-size:18px;padding:12px;")
                .append("margin:6px 0 16px;border-radius:10px;border:1px solid #b8862e;background:#1f1407;color:#fff4de}")
                .append("button{width:100%;font-size:18px;padding:14px;border:0;border-radius:24px;background:#f5b841;color:#140c03;font-weight:bold}")
                .append("p{color:#d8bf94}.m{color:#ffd98a;font-weight:bold}</style></head><body><h1>Aura · RClean Car</h1>");
        if (msg != null) h.append("<p class=m>").append(msg).append("</p>");
        if (form) {
            h.append("<p>Cole a chave do Gemini (do AI Studio) e digite o código que aparece na central.</p>")
                    .append("<form method=post action=/>")
                    .append("<label>Código da central</label><input name=codigo inputmode=numeric maxlength=4 autocomplete=off>")
                    .append("<label>Chave do Gemini</label><input name=chave autocomplete=off autocapitalize=off spellcheck=false placeholder='AIza…'>")
                    .append("<button>Enviar para a central</button></form>");
        }
        return h.append("</body></html>").toString();
    }
}
