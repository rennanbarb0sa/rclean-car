package com.rennan.rcleancar;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.media.AudioManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;

/**
 * Atualização automática pelo GitHub Releases de rennanbarb0sa/rclean-car.
 *
 * 1. Lê o último Release e compara a versão com a instalada.
 * 2. Baixa o rclean-car.apk.
 * 3. Só aceita se o APK for do mesmo app, mais novo e assinado com a MESMA chave.
 * 4. Instala via root quando a tela inicial não está aberta e nada está tocando
 *    (ou na hora, se o usuário pedir em "Atualizar agora").
 */
final class Updater {
    static final String LATEST_URL = "https://api.github.com/repos/rennanbarb0sa/rclean-car/releases/latest";
    static final String ASSET_NAME = "rclean-car.apk";

    private static final String PREFS = "updater";
    private static final String KEY_PENDING_CODE = "pending_code";
    private static final String KEY_PENDING_NAME = "pending_name";

    private Updater() {}

    /** Mesma conta do app/build.gradle: 1.2.3 -> 10203. */
    static int codeFromVersion(String v) {
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        String[] parts = s.split("\\.");
        int[] n = new int[3];
        for (int i = 0; i < 3 && i < parts.length; i++) {
            String digits = parts[i].replaceAll("\\D.*$", "");
            n[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
        }
        return n[0] * 10000 + n[1] * 100 + n[2];
    }

    static File pendingFile(Context c) {
        return new File(c.getFilesDir(), "update.apk");
    }

    /**
     * Confere o GitHub e baixa a versão nova se houver.
     * @return nome da versão pronta para instalar, ou null se já está atualizado.
     */
    static synchronized String checkAndDownload(Context c) throws Exception {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject release = new JSONObject(httpGetString(LATEST_URL));
        String tag = release.getString("tag_name");
        int remoteCode = codeFromVersion(tag);
        if (remoteCode <= BuildConfig.VERSION_CODE) {
            cleanup(c);
            return null;
        }

        File apk = pendingFile(c);
        if (apk.exists() && p.getInt(KEY_PENDING_CODE, 0) == remoteCode) {
            return p.getString(KEY_PENDING_NAME, tag);
        }

        String url = null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if (ASSET_NAME.equals(a.getString("name"))) {
                url = a.getString("browser_download_url");
                break;
            }
        }
        if (url == null) throw new IOException("o Release " + tag + " não tem o " + ASSET_NAME);

        File tmp = new File(c.getFilesDir(), "update.tmp");
        download(url, tmp);
        if (!isTrusted(c, tmp)) {
            tmp.delete();
            throw new SecurityException(c.getString(R.string.update_bad_sig));
        }
        apk.delete();
        if (!tmp.renameTo(apk)) throw new IOException("não consegui salvar o APK");

        String name = tag.startsWith("v") ? tag.substring(1) : tag;
        p.edit().putInt(KEY_PENDING_CODE, remoteCode).putString(KEY_PENDING_NAME, name).apply();
        return name;
    }

    /** Existe uma versão baixada e conferida, esperando para instalar? */
    static boolean hasPending(Context c) {
        return pendingFile(c).exists()
                && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_PENDING_CODE, 0) > BuildConfig.VERSION_CODE;
    }

    static String pendingName(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PENDING_NAME, "");
    }

    /**
     * Instala a atualização baixada via root (sem perguntar), se houver root.
     * Sem root, retorna false e a tela inicial oferece instalar com a confirmação do Android.
     * @param force true = instala já (pedido do usuário, boot ou tela apagada).
     */
    static synchronized boolean installPending(Context c, boolean force) {
        File apk = pendingFile(c);
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!apk.exists()) return false;
        if (p.getInt(KEY_PENDING_CODE, 0) <= BuildConfig.VERSION_CODE) {
            cleanup(c);
            return false;
        }
        if (!force) {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (MainActivity.inForeground || am.isMusicActive()) return false;
        }
        // Confere de novo antes de instalar (o arquivo pode ter sido trocado).
        if (!isTrusted(c, apk)) {
            cleanup(c);
            return false;
        }
        String tmp = "/data/local/tmp/rclean-car-update.apk";
        String cmd = "cp " + Root.quote(apk.getAbsolutePath()) + " " + tmp
                + " && chmod 644 " + tmp
                + " && pm install -r " + tmp
                + "; rc=$?; rm -f " + tmp + "; exit $rc";
        // Se der certo, o Android fecha este app para trocar a versão.
        return Root.run(cmd, 120);
    }

    /**
     * Instala pelo instalador do próprio Android: aparece a tela "Instalar?" e o usuário confirma.
     * Funciona sem root. Rodar fora da thread principal.
     */
    static boolean installWithSystem(Context c) {
        File apk = pendingFile(c);
        if (!hasPending(c) || !isTrusted(c, apk)) return false;
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        PackageInstaller.Session session = null;
        try {
            int id = installer.createSession(params);
            session = installer.openSession(id);
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("rclean-car", 0, apk.length())) {
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) != -1) out.write(b, 0, n);
                session.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent result = PendingIntent.getBroadcast(c, id, new Intent(c, InstallReceiver.class), flags);
            session.commit(result.getIntentSender());
            return true;
        } catch (Exception e) {
            if (session != null) session.abandon();
            return false;
        } finally {
            if (session != null) session.close();
        }
    }

    /** Apaga o APK baixado quando ele já foi instalado ou não serve mais. */
    static void cleanup(Context c) {
        pendingFile(c).delete();
        new File(c.getFilesDir(), "update.tmp").delete();
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_PENDING_CODE).remove(KEY_PENDING_NAME).apply();
    }

    /** "Atualizar agora": confere, baixa e instala na hora. Retorna a mensagem para mostrar. */
    static String updateNow(Context c) {
        try {
            String name = checkAndDownload(c);
            if (name == null) return c.getString(R.string.up_to_date);
            if (installPending(c, true)) return c.getString(R.string.update_installing, name);
            if (installWithSystem(c)) return c.getString(R.string.update_confirm, name);
            return c.getString(R.string.update_no_root, name);
        } catch (SecurityException e) {
            return e.getMessage();
        } catch (Exception e) {
            return c.getString(R.string.update_error, String.valueOf(e.getMessage()));
        }
    }

    // ---------- verificação ----------

    private static boolean isTrusted(Context c, File apk) {
        try {
            PackageManager pm = c.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo update = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (update == null) return false;
            if (!c.getPackageName().equals(update.packageName)) return false;
            if (versionCodeOf(update) <= BuildConfig.VERSION_CODE) return false;

            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), flags);
            Signature[] a = signers(update);
            Signature[] b = signers(mine);
            if (a == null || b == null || a.length == 0 || b.length == 0) return false;
            return new HashSet<>(Arrays.asList(a)).equals(new HashSet<>(Arrays.asList(b)));
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static long versionCodeOf(PackageInfo info) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            SigningInfo si = info.signingInfo;
            if (si == null) return null;
            return si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
        }
        return info.signatures;
    }

    // ---------- rede ----------

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", "rclean-car/" + BuildConfig.VERSION_NAME);
        con.setRequestProperty("Accept", "application/vnd.github+json");
        return con;
    }

    private static String httpGetString(String url) throws IOException {
        HttpURLConnection con = open(url);
        try {
            int code = con.getResponseCode();
            if (code == 404) throw new IOException("ainda não existe nenhum Release publicado");
            if (code != 200) throw new IOException("GitHub respondeu " + code);
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) != -1) buf.write(b, 0, n);
                return new String(buf.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            con.disconnect();
        }
    }

    private static void download(String url, File out) throws IOException {
        HttpURLConnection con = open(url);
        con.setRequestProperty("Accept", "application/octet-stream");
        try {
            int code = con.getResponseCode();
            if (code != 200) throw new IOException("download respondeu " + code);
            try (InputStream in = con.getInputStream(); OutputStream os = new FileOutputStream(out)) {
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) != -1) os.write(b, 0, n);
            }
        } finally {
            con.disconnect();
        }
    }
}
