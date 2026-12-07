package com.rennan.rcleancar;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Roda comandos como root, QUANDO existe root liberado para apps.
 * Na Soarfly o root de fábrica (test-keys) só vale pelo ADB, então isAvailable() costuma ser false
 * e o app usa os caminhos normais do Android.
 */
final class Root {
    private static volatile Boolean available;

    private Root() {}

    /** Testa uma vez por execução do app. Rodar fora da thread principal. */
    static boolean isAvailable() {
        Boolean a = available;
        if (a != null) return a;
        boolean ok = exec("id | grep -q 'uid=0'", 10);
        available = ok;
        return ok;
    }

    /** Resultado já conhecido (null = ainda não testado). Seguro na thread principal. */
    static Boolean known() {
        return available;
    }

    static boolean run(String command, long timeoutSeconds) {
        if (!isAvailable()) return false;
        return exec(command, timeoutSeconds);
    }

    private static boolean exec(String command, long timeoutSeconds) {
        Process p = null;
        try {
            p = new ProcessBuilder("su").redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            Thread drain = new Thread(() -> {
                byte[] buf = new byte[4096];
                try {
                    while (in.read(buf) != -1) { /* descarta a saída */ }
                } catch (Exception ignored) { }
            });
            drain.setDaemon(true);
            drain.start();

            OutputStream out = p.getOutputStream();
            out.write((command + "\nexit $?\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.close();

            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroy();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception e) {
            if (p != null) p.destroy();
            return false;
        }
    }

    /** Coloca aspas simples seguras em volta de um caminho. */
    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
