package com.rennan.rcleancar;

import android.content.Context;

import java.io.File;

/**
 * 0.8: a Aura saiu da central (agora fica no celular, pelo Android Auto).
 * Apaga uma vez o que ela deixou: modelo de voz (~60 MB), chave do Gemini, contatos e clima.
 */
final class Legacy {
    private Legacy() {}

    static void cleanup(Context c) {
        final Context app = c.getApplicationContext();
        if (app.getSharedPreferences("legacy", Context.MODE_PRIVATE).getBoolean("aura_removed", false)) return;
        new Thread(() -> {
            deleteTree(new File(app.getFilesDir(), "vosk-pt"));
            new File(app.getCacheDir(), "vosk-pt.zip").delete();
            new File(app.getCacheDir(), "vosk-import.zip").delete();
            for (String p : new String[]{"jarvis", "aura", "weather", "messages", "phone"}) {
                try {
                    app.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit();
                    app.deleteSharedPreferences(p);
                } catch (Exception ignored) { }
            }
            app.getSharedPreferences("legacy", Context.MODE_PRIVATE).edit().putBoolean("aura_removed", true).apply();
        }).start();
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
