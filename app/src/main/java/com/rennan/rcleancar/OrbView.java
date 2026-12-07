package com.rennan.rcleancar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * A esfera de energia laranja do Jarvis (mesmo desenho da prévia v3):
 * globo de linhas, partículas, órbitas grossas que mudam de inclinação, raios e núcleo.
 * Se a central engasgar, troca sozinha para o modo leve.
 */
public class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, SPEAKING = 2;

    private static final int ORANGE = 0xFFEF9F27;
    private static final int LIGHT = 0xFFFAC775;

    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint();
    private final Paint ribbon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ribbonLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ray = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();

    private float[][] particles;
    private final float[][] rays = new float[20][4]; // ângulo, comprimento, fase, frequência
    private final float[][] orbits = {
            {1.15f, 0.36f, 5f, 0.7f, 0f}, {1.05f, 0.50f, 4f, -0.9f, 2f},
            {0.95f, 0.28f, 3f, 1.1f, 4f}, {1.25f, 0.20f, 2f, -0.5f, 1f}};

    private int mode = IDLE;
    private float t, burst, level;
    private boolean light;
    private long lastFrame;
    private float avgFrameMs = 16;
    private final float density;

    public OrbView(Context c) {
        this(c, null);
    }

    public OrbView(Context c, AttributeSet a) {
        super(c, a);
        density = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        grid.setStyle(Paint.Style.STROKE);
        grid.setColor(ORANGE);
        grid.setStrokeWidth(1 * density);
        ribbon.setStyle(Paint.Style.STROKE);
        ribbon.setColor(ORANGE);
        ribbonLine.setStyle(Paint.Style.STROKE);
        ribbonLine.setColor(LIGHT);
        ribbonLine.setStrokeWidth(1 * density);
        ray.setStyle(Paint.Style.STROKE);
        ray.setColor(LIGHT);
        ray.setStrokeWidth(2 * density);
        PorterDuffXfermode add = new PorterDuffXfermode(PorterDuff.Mode.ADD);
        grid.setXfermode(add);
        dot.setXfermode(add);
        ribbon.setXfermode(add);
        ribbonLine.setXfermode(add);
        ray.setXfermode(add);

        Random r = new Random(7);
        makeParticles(280, r);
        for (float[] ry : rays) {
            ry[0] = r.nextFloat() * 6.283f;
            ry[1] = 1.0f + r.nextFloat() * 0.6f;
            ry[2] = r.nextFloat() * 6f;
            ry[3] = 2f + r.nextFloat() * 5f;
        }
    }

    private void makeParticles(int n, Random r) {
        particles = new float[n][4];
        for (float[] p : particles) {
            float u = r.nextFloat() * 2 - 1, a = r.nextFloat() * 6.283f, rad = 0.95f + r.nextFloat() * 0.3f;
            float s = (float) Math.sqrt(1 - u * u);
            p[0] = s * (float) Math.cos(a) * rad;
            p[1] = u * rad;
            p[2] = s * (float) Math.sin(a) * rad;
            p[3] = r.nextFloat();
        }
    }

    void setMode(int m) {
        if (m == SPEAKING && mode != SPEAKING) burst = 1f;
        mode = m;
    }

    /** Volume da voz (0..1) para a esfera pulsar enquanto você fala. */
    void setLevel(float l) {
        level = Math.max(0, Math.min(1, l));
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        if (lastFrame > 0) {
            avgFrameMs = avgFrameMs * 0.95f + (now - lastFrame) * 0.05f;
            if (!light && avgFrameMs > 45) {
                light = true; // central engasgando: modo leve
                makeParticles(120, new Random(7));
            }
        }
        lastFrame = now;

        t += mode == IDLE ? 0.005f : 0.012f;
        burst = mode == SPEAKING ? Math.max(0.25f, burst - 0.006f) : Math.max(0, burst - 0.02f);
        float ex = 1 + burst * 0.9f;
        float amp;
        if (mode == IDLE) amp = 0.62f;
        else if (mode == LISTENING) amp = 0.86f + 0.14f * level;
        else amp = 0.95f + 0.06f * (float) Math.sin(t * 14);

        float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
        float R = Math.min(w, h) * 0.3f * amp;
        float tilt = 0.35f + 0.25f * (float) Math.sin(t * 0.7);

        // globo de linhas
        grid.setAlpha(77);
        int lats = light ? 5 : 7, lons = light ? 6 : 10, seg = light ? 18 : 28;
        float gr = R * 0.62f;
        for (int i = 1; i <= lats; i++) {
            double lat = -1.4 + i * (2.8 / (lats + 1));
            path.reset();
            for (int j = 0; j <= seg; j++) {
                double lo = j * 6.283 / seg;
                float[] p = rot((float) (Math.cos(lat) * Math.cos(lo)), (float) Math.sin(lat),
                        (float) (Math.cos(lat) * Math.sin(lo)), t, tilt);
                if (j == 0) path.moveTo(cx + p[0] * gr, cy + p[1] * gr);
                else path.lineTo(cx + p[0] * gr, cy + p[1] * gr);
            }
            c.drawPath(path, grid);
        }
        for (int i = 0; i < lons; i++) {
            double lo = i * Math.PI / lons;
            path.reset();
            for (int j = 0; j <= seg; j++) {
                double lat = -Math.PI / 2 + j * Math.PI / seg;
                float[] p = rot((float) (Math.cos(lat) * Math.cos(lo)), (float) Math.sin(lat),
                        (float) (Math.cos(lat) * Math.sin(lo)), t, tilt);
                if (j == 0) path.moveTo(cx + p[0] * gr, cy + p[1] * gr);
                else path.lineTo(cx + p[0] * gr, cy + p[1] * gr);
            }
            c.drawPath(path, grid);
        }

        // partículas
        float ds = 1.7f * density;
        for (float[] q : particles) {
            float[] p = rot(q[0], q[1], q[2], -t * 0.6f, tilt);
            float e = 1.05f * (1 + burst * (0.6f + q[3] * 1.2f));
            int alpha = (int) (255 * (0.2f + 0.45f * (p[2] + 1.2f) / 2.4f));
            dot.setColor((Math.max(0, Math.min(255, alpha)) << 24) | (ORANGE & 0xFFFFFF));
            float x = cx + p[0] * R * e, y = cy + p[1] * R * e;
            c.drawRect(x, y, x + ds, y + ds, dot);
        }

        // órbitas grossas (fitas)
        for (float[] o : orbits) {
            float rotDeg = (float) Math.toDegrees(o[4] + t * o[3]);
            float squash = o[1] * (0.6f + 0.6f * Math.abs((float) Math.sin(t * 0.5f + o[4])));
            oval.set(cx - R * o[0] * ex, cy - R * squash * ex, cx + R * o[0] * ex, cy + R * squash * ex);
            c.save();
            c.rotate(rotDeg, cx, cy);
            ribbon.setStrokeWidth(o[2] * density);
            ribbon.setAlpha(128);
            c.drawOval(oval, ribbon);
            ribbonLine.setAlpha(178);
            c.drawOval(oval, ribbonLine);
            c.restore();
        }

        // raios
        ray.setAlpha(166);
        for (float[] r : rays) {
            double a = r[0] + t * 0.5f;
            float fl = 0.75f + 0.35f * Math.abs((float) Math.sin(t * r[3] + r[2]));
            float len = R * r[1] * fl * (1 + burst * 0.5f);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            c.drawLine(cx + cos * R * 0.12f, cy + sin * R * 0.12f, cx + cos * len, cy + sin * len, ray);
        }

        // núcleo
        float core = R * (mode == IDLE ? 0.13f : 0.17f) * (1 + 0.07f * (float) Math.sin(t * 12));
        fill.setColor(0x40EF9F27);
        c.drawCircle(cx, cy, core * 2.4f, fill);
        fill.setColor(0x99FAC775);
        c.drawCircle(cx, cy, core * 1.5f, fill);
        fill.setColor(0xFFFFF8EB);
        c.drawCircle(cx, cy, core, fill);

        // ~30 quadros por segundo
        postInvalidateDelayed(33);
    }

    private static float[] rot(float x, float y, float z, float a, float b) {
        float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
        float X = x * ca - z * sa, Z = x * sa + z * ca;
        float cb = (float) Math.cos(b), sb = (float) Math.sin(b);
        float Y = y * cb - Z * sb;
        Z = y * sb + Z * cb;
        return new float[]{X, Y, Z};
    }
}
