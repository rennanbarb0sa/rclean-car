package com.rennan.rcleancar;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mapa real da região (OpenStreetMap), em tema escuro, com o ponto azul de onde o carro está.
 * Os pedaços do mapa ficam guardados na central (cache), então só baixa o que ainda não tem.
 * Dados do mapa © colaboradores do OpenStreetMap.
 */
public class MapTileView extends View {
    private static final int ZOOM = 16;
    private static final int TILE = 256;
    private static final String TILE_URL = "https://tile.openstreetmap.org/%d/%d/%d.png";
    private static final long MAX_AGE_MS = 30L * 24 * 3600 * 1000; // renova pedaços com mais de 30 dias

    private final LruCache<String, Bitmap> memory = new LruCache<>(24);
    private final Set<String> loading = new HashSet<>();
    private final ExecutorService net = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect dst = new Rect();
    private final float density;

    private double lat = Double.NaN, lon = Double.NaN;
    private LocationManager lm;

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { moveTo(l); }
        @Override public void onStatusChanged(String p, int s, Bundle e) { }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
    };

    public MapTileView(Context c) {
        this(c, null);
    }

    public MapTileView(Context c, AttributeSet a) {
        super(c, a);
        density = getResources().getDisplayMetrics().density;
        tilePaint.setColorFilter(new ColorMatrixColorFilter(darkMatrix()));
        dot.setColor(0xFF2F7FE0);
        halo.setColor(0x2E7FD3F5);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0xFFFFFFFF);
        ring.setStrokeWidth(2.5f * density);
        text.setColor(0xFF9FC6DA);
        text.setTextSize(13 * density);
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Inverte as cores e gira o matiz 180°: mapa escuro, água ainda azulada. */
    private static ColorMatrix darkMatrix() {
        ColorMatrix invert = new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0});
        ColorMatrix hue = new ColorMatrix(new float[]{
                -0.574f, 1.430f, 0.144f, 0, 0,
                0.426f, 0.430f, 0.144f, 0, 0,
                0.426f, 1.430f, -0.856f, 0, 0,
                0, 0, 0, 1, 0});
        ColorMatrix dim = new ColorMatrix();
        dim.setScale(0.78f, 0.8f, 0.95f, 1f);
        invert.postConcat(hue);
        invert.postConcat(dim);
        return invert;
    }

    /** Pega a localização (rodar quando a tela inicial aparece). */
    @SuppressWarnings("MissingPermission")
    void refreshLocation() {
        Context c = getContext();
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            invalidate();
            return;
        }
        if (lm == null) lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        try {
            Location best = null;
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null) setLocation(best);
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (lm.isProviderEnabled(p)) lm.requestSingleUpdate(p, listener, Looper.getMainLooper());
            }
        } catch (Exception ignored) { }
    }

    /** Posição nova do GPS: só redesenha se o carro andou uns 20 m (economiza processador). */
    void moveTo(Location l) {
        if (!Double.isNaN(lat)) {
            float[] d = new float[1];
            Location.distanceBetween(lat, lon, l.getLatitude(), l.getLongitude(), d);
            if (d[0] < 20) return;
        }
        setLocation(l);
    }

    double lat() {
        return lat;
    }

    double lon() {
        return lon;
    }

    private void setLocation(Location l) {
        lat = l.getLatitude();
        lon = l.getLongitude();
        getContext().getSharedPreferences("map", Context.MODE_PRIVATE).edit()
                .putString("lat", String.valueOf(lat)).putString("lon", String.valueOf(lon)).apply();
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // última posição conhecida, para já abrir com mapa
        try {
            String la = getContext().getSharedPreferences("map", Context.MODE_PRIVATE).getString("lat", null);
            String lo = getContext().getSharedPreferences("map", Context.MODE_PRIVATE).getString("lon", null);
            if (la != null && lo != null) {
                lat = Double.parseDouble(la);
                lon = Double.parseDouble(lo);
            }
        } catch (Exception ignored) { }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (lm != null) {
            try {
                lm.removeUpdates(listener);
            } catch (Exception ignored) { }
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(0xFF10293A);
        if (Double.isNaN(lat)) {
            c.drawText(getContext().getString(R.string.map_waiting), w / 2f, h / 2f, text);
            return;
        }
        double n = 1 << ZOOM;
        double xt = (lon + 180.0) / 360.0 * n;
        double latRad = Math.toRadians(lat);
        double yt = (1 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2 * n;

        float scale = density * 0.85f; // tamanho do pedaço na tela
        float size = TILE * scale;
        int cxTile = (int) Math.floor(xt), cyTile = (int) Math.floor(yt);
        float offX = w / 2f - (float) ((xt - cxTile) * size);
        float offY = h / 2f - (float) ((yt - cyTile) * size);
        int rx = (int) Math.ceil(w / size / 2) + 1, ry = (int) Math.ceil(h / size / 2) + 1;
        boolean missing = false;
        for (int dx = -rx; dx <= rx; dx++) {
            for (int dy = -ry; dy <= ry; dy++) {
                int tx = cxTile + dx, ty = cyTile + dy;
                float left = offX + dx * size, top = offY + dy * size;
                if (left > w || top > h || left + size < 0 || top + size < 0) continue;
                Bitmap b = tile(tx, ty);
                if (b == null) {
                    missing = true;
                    continue;
                }
                dst.set((int) left, (int) top, (int) Math.ceil(left + size), (int) Math.ceil(top + size));
                c.drawBitmap(b, null, dst, tilePaint);
            }
        }
        float px = w / 2f, py = h / 2f;
        c.drawCircle(px, py, 22 * density, halo);
        c.drawCircle(px, py, 7 * density, dot);
        c.drawCircle(px, py, 7 * density, ring);
        if (missing && !hasNetwork()) {
            c.drawText(getContext().getString(R.string.map_offline), w / 2f, h * 0.2f, text);
        }
    }

    private Bitmap tile(final int x, final int y) {
        final String key = ZOOM + "_" + x + "_" + y;
        Bitmap b = memory.get(key);
        if (b != null) return b;
        synchronized (loading) {
            if (loading.contains(key)) return null;
            loading.add(key);
        }
        final File f = new File(new File(getContext().getCacheDir(), "tiles"), key + ".png");
        net.execute(() -> {
            Bitmap bmp = null;
            try {
                boolean fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE_MS;
                if (!fresh && hasNetwork()) download(String.format(java.util.Locale.US, TILE_URL, ZOOM, x, y), f);
                if (f.exists()) bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
            } catch (Exception ignored) { }
            final Bitmap result = bmp;
            main.post(() -> {
                synchronized (loading) {
                    loading.remove(key);
                }
                if (result != null) {
                    memory.put(key, result);
                    invalidate();
                }
            });
        });
        return null;
    }

    private static void download(String url, File out) throws Exception {
        File dir = out.getParentFile();
        if (dir != null) dir.mkdirs();
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(15000);
        // Política do OpenStreetMap: identificar o app; uso leve e com cache.
        con.setRequestProperty("User-Agent", "RCleanCar/" + BuildConfig.VERSION_NAME + " (uso pessoal; github.com/rennanbarb0sa/rclean-car)");
        try {
            if (con.getResponseCode() != 200) return;
            File tmp = new File(out.getPath() + ".tmp");
            try (InputStream in = con.getInputStream(); OutputStream os = new FileOutputStream(tmp)) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) != -1) os.write(b, 0, n);
            }
            tmp.renameTo(out);
        } finally {
            con.disconnect();
        }
    }

    private boolean hasNetwork() {
        try {
            android.net.ConnectivityManager cm = getContext().getSystemService(android.net.ConnectivityManager.class);
            android.net.Network n = cm.getActiveNetwork();
            return n != null && cm.getNetworkCapabilities(n) != null;
        } catch (Exception e) {
            return false;
        }
    }
}
