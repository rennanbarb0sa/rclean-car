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
        return deepFind(root(c), 3);
    }

    private static boolean looksLikeModel(File d) {
        // formato novo (am/, conf/) ou antigo, tudo numa pasta só (final.mdl), como o small-pt-0.3
        return new File(d, "am").isDirectory() || new File(d, "conf").isDirectory()
                || new File(d, "final.mdl").isFile();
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

        try {
            unzip(c, zip);
        } finally {
            zip.delete();
        }
        if (progress != null) progress.onProgress(100);
    }

    /**
     * Descompacta o zip do modelo para a pasta da central (sobrescreve a anterior).
     * Usa ZipFile (lê o índice do zip), que é mais confiável que ler em sequência.
     */
    private static void unzip(Context c, File zipFile) throws IOException {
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

        int entries = 0, files = 0;
        StringBuilder seen = new StringBuilder();
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(zipFile)) {
            java.util.Enumeration<? extends ZipEntry> all = zf.entries();
            byte[] buf = new byte[32768];
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                entries++;
                String name = e.getName().replace('\\', '/');
                if (seen.length() < 120) seen.append(name).append("; ");
                // proteção contra caminhos maliciosos (../ ou caminho absoluto)
                if (name.startsWith("/") || name.contains("../") || name.equals("..")) continue;
                File f = new File(dest, name);
                if (e.isDirectory() || name.endsWith("/")) {
                    f.mkdirs();
                    continue;
                }
                File parent = f.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = zf.getInputStream(e); OutputStream out = new FileOutputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
                files++;
            }
        } catch (java.util.zip.ZipException ze) {
            throw new IOException("o arquivo não é um zip válido ou está incompleto (" + ze.getMessage() + ")");
        }
        if (entries == 0) throw new IOException("o zip está vazio");
        if (!isInstalled(c)) {
            throw new IOException("descompactei " + files + " arquivos, mas não achei a pasta do modelo. Conteúdo: " + seen);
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

    /** Instala a voz a partir do zip do pendrive/Download. Rodar fora da thread principal. */
    static void importFrom(Context c, File zip) throws IOException {
        unzip(c, zip);
    }

    /** Instala a voz a partir de um arquivo escolhido no seletor (copia para o cache antes). */
    static void importFrom(Context c, InputStream in) throws IOException {
        File tmp = new File(c.getCacheDir(), "vosk-import.zip");
        try (OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) != -1) out.write(b, 0, n);
        }
        try {
            unzip(c, tmp);
        } finally {
            tmp.delete();
        }
    }

    /** Procura a pasta do modelo também um nível abaixo (alguns zips têm pasta dentro de pasta). */
    private static File deepFind(File d, int depth) {
        if (d == null || depth < 0 || !d.isDirectory()) return null;
        if (looksLikeModel(d)) return d;
        File[] kids = d.listFiles();
        if (kids != null) for (File k : kids) {
            File r = deepFind(k, depth - 1);
            if (r != null) return r;
        }
        return null;
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }
}
