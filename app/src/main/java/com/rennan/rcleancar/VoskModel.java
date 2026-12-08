package com.rennan.rcleancar;

import android.content.Context;

import org.vosk.Model;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Modelo de voz em português do Vosk (~31 MB). Baixado UMA vez e guardado na central;
 * as atualizações do RClean Car não baixam ele de novo.
 */
final class VoskModel {
    static final String URL_PT = "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip";

    interface Progress {
        void onProgress(int percent);
    }

    private static Model model;

    private VoskModel() {}

    private static File root(Context c) {
        return new File(c.getFilesDir(), "vosk-pt");
    }

    /** Pasta do modelo (a que tem "conf" ou "am" dentro), ou null. */
    static File modelDir(Context c) {
        File r = root(c);
        if (looksLikeModel(r)) return r;
        File[] kids = r.listFiles();
        if (kids != null) {
            for (File k : kids) if (k.isDirectory() && looksLikeModel(k)) return k;
        }
        return null;
    }

    private static boolean looksLikeModel(File d) {
        return new File(d, "am").isDirectory() || new File(d, "conf").isDirectory();
    }

    static boolean isInstalled(Context c) {
        return modelDir(c) != null;
    }

    /** Carrega o modelo uma vez e reaproveita (escuta e comandos). */
    static synchronized Model get(Context c) throws IOException {
        if (model != null) return model;
        File dir = modelDir(c);
        if (dir == null) throw new IOException("modelo de voz não baixado");
        model = new Model(dir.getAbsolutePath());
        return model;
    }

    /** Baixa e descompacta. Rodar fora da thread principal. */
    static void download(Context c, Progress progress) throws IOException {
        File zip = new File(c.getCacheDir(), "vosk-pt.zip");
        HttpURLConnection con = (HttpURLConnection) new URL(URL_PT).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(60000);
        con.setRequestProperty("User-Agent", "rclean-car");
        try {
            if (con.getResponseCode() != 200) throw new IOException("servidor respondeu " + con.getResponseCode());
            long total = con.getContentLengthLong();
            try (InputStream in = new BufferedInputStream(con.getInputStream());
                 OutputStream out = new FileOutputStream(zip)) {
                byte[] buf = new byte[32768];
                long done = 0;
                int n, last = -1;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    done += n;
                    if (total > 0 && progress != null) {
                        int p = (int) (done * 90 / total);
                        if (p != last) progress.onProgress(last = p);
                    }
                }
            }
        } finally {
            con.disconnect();
        }

        try (InputStream zin = new FileInputStream(zip)) {
            unzip(c, zin);
        } finally {
            zip.delete();
        }
        if (!isInstalled(c)) throw new IOException("arquivo do modelo incompleto");
        if (progress != null) progress.onProgress(100);
    }

    /** Descompacta o zip do modelo para a pasta da central (sobrescreve a anterior). */
    private static void unzip(Context c, InputStream raw) throws IOException {
        synchronized (VoskModel.class) {
            if (model != null) {
                // dá tempo do serviço do Jarvis parar de usar o modelo antigo
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException ignored) { }
                try {
                    model.close();
                } catch (Exception ignored) { }
                model = null;
            }
        }
        File dest = root(c);
        deleteRecursive(dest);
        if (!dest.mkdirs()) throw new IOException("não consegui criar a pasta do modelo");
        String destPath = dest.getCanonicalPath() + File.separator;
        try (ZipInputStream zin = new ZipInputStream(new BufferedInputStream(raw))) {
            ZipEntry e;
            byte[] buf = new byte[32768];
            while ((e = zin.getNextEntry()) != null) {
                File f = new File(dest, e.getName());
                if (!f.getCanonicalPath().startsWith(destPath)) continue; // proteção contra caminhos maliciosos
                if (e.isDirectory()) {
                    f.mkdirs();
                } else {
                    File parent = f.getParentFile();
                    if (parent != null) parent.mkdirs();
                    try (OutputStream out = new FileOutputStream(f)) {
                        int n;
                        while ((n = zin.read(buf)) != -1) out.write(buf, 0, n);
                    }
                }
            }
        }
    }

    /** Procura o zip da voz (vosk-model*.zip) na raiz do pendrive, cartão ou memória da central. */
    static File findOnStorage() {
        java.util.List<File> roots = new java.util.ArrayList<>();
        File storage = new File("/storage");
        File[] vols = storage.listFiles();
        if (vols != null) for (File v : vols) roots.add(v);
        roots.add(new File("/storage/emulated/0"));
        roots.add(new File("/storage/emulated/0/Download"));
        roots.add(new File("/mnt/usb_storage"));
        roots.add(new File("/mnt/media_rw"));
        for (File r : roots) {
            File[] files = r.listFiles();
            if (files == null) continue;
            for (File f : files) {
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                if (f.isFile() && n.startsWith("vosk-model") && n.endsWith(".zip")) return f;
            }
        }
        return null;
    }

    /** Instala a voz a partir de um zip (arquivo do pendrive). Rodar fora da thread principal. */
    static void importFrom(Context c, InputStream zip) throws IOException {
        unzip(c, zip);
        if (!isInstalled(c)) throw new IOException("esse arquivo não é o modelo de voz do Vosk");
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }
}
