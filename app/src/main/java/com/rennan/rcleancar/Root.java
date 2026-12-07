package com.rennan.rcleancar;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Roda comandos como root. A central já vem com su de fábrica. */
final class Root {
    private Root() {}

    static boolean run(String command, long timeoutSeconds) {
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
