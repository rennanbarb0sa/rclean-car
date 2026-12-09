package com.rennan.rcleancar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * Esfera do Jarvis em azul, roxo e rosa (v0.4): camadas translúcidas que giram devagar
 * esperando, se abrem enquanto você fala e pulsam enquanto ele responde.
 * Usada grande na tela do Jarvis e pequena no botão da tela inicial.
 */
public class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, SPEAKING = 2;

    private static final int[] COLORS = {0xFF378ADD, 0xFFD4537E, 0xFF7F77DD, 0xFFED93B1};
    /** opacidade, raio, deslocamento x, deslocamento y, velocidade (um por cor acima) */
    private static final float[][] BLOBS = {
            {0.42f, 0.62f, 0.18f, -0.22f, 0.6f},
            {0.45f, 0.55f, -0.25f, 0.25f, -0.8f},
            {0.38f, 0.50f, 0.22f, 0.18f, 1.0f},
            {0.22f, 0.35f, -0.10f, -0.30f, -1.3f}};

    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF oval = new RectF();

    private int mode = IDLE;
    private boolean animating = true;
    private float t, level;

    public OrbView(Context c) {
        this(c, null);
    }

    public OrbView(Context c, AttributeSet a) {
        super(c, a);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        halo.setColor(0x8C26215C);
        inner.setColor(0xFF120E3A);
        blob.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0x59AFA9EC);
        ring.setStrokeWidth(1.5f * getResources().getDisplayMetrics().density);
    }

    void setMode(int m) {
        mode = m;
    }

    /** Pausa a animação quando a tela não está à vista (economiza processador). */
    void setAnimating(boolean on) {
        if (animating == on) return;
        animating = on;
        if (on) invalidate();
    }

    /** Volume da voz (0..1) para a esfera reagir enquanto você fala. */
    void setLevel(float l) {
        level = Math.max(0, Math.min(1, l));
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean small = getWidth() < 200;
        t += mode == IDLE ? 0.006f : 0.016f;
        float lvl;
        if (mode == LISTENING) lvl = 0.4f + 0.6f * level;
        else if (mode == SPEAKING) lvl = 0.35f + 0.2f * (float) Math.sin(t * 6);
        else lvl = 0;

        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float R = Math.min(getWidth(), getHeight()) * (small ? 0.46f : 0.36f) * (1 + 0.06f * lvl);

        if (!small) c.drawCircle(cx, cy, R * 1.18f, halo);
        c.save();
        clip.reset();
        clip.addCircle(cx, cy, R, Path.Direction.CW);
        c.clipPath(clip);
        c.drawCircle(cx, cy, R, inner);
        for (int i = 0; i < BLOBS.length; i++) {
            float[] b = BLOBS[i];
            double ang = t * b[4];
            float ox = (float) ((b[2] * Math.cos(ang) - b[3] * Math.sin(ang)) * R * (1 + 0.4f * lvl));
            float oy = (float) ((b[2] * Math.sin(ang) + b[3] * Math.cos(ang)) * R * (1 + 0.4f * lvl));
            float rx = R * b[1], ry = rx * (0.75f + 0.25f * (float) Math.sin(t + b[4]));
            blob.setColor(COLORS[i]);
            blob.setAlpha((int) (255 * b[0]));
            oval.set(cx + ox - rx, cy + oy - ry, cx + ox + rx, cy + oy + ry);
            c.save();
            c.rotate((float) Math.toDegrees(ang), cx + ox, cy + oy);
            c.drawOval(oval, blob);
            c.restore();
        }
        c.restore();
        c.drawCircle(cx, cy, R, ring);

        // pequena no botão: 12 quadros/s; grande na tela do Jarvis: 30 quadros/s.
        // Parada quando outra tela está por cima ou a esfera está escondida.
        if (animating && isShown()) postInvalidateDelayed(small ? 83 : 33);
    }
}
