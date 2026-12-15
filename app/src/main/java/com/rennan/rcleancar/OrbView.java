package com.rennan.rcleancar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * Esfera dourada da Aura (mesmas cores da Aura do PC): camadas âmbar e douradas que
 * giram devagar esperando, se abrem enquanto você fala, giram rápido com um anel
 * tracejado enquanto ela pensa e soltam raios de luz enquanto ela responde.
 * Usada grande na tela da Aura e pequena no botão da tela inicial.
 */
public class OrbView extends View {
    static final int IDLE = 0, LISTENING = 1, SPEAKING = 2, THINKING = 3;

    private static final int[] COLORS = {0xFFF5B841, 0xFFE07A1F, 0xFFFFD98A, 0xFFB8561A};
    /** opacidade, raio, deslocamento x, deslocamento y, velocidade (um por cor acima) */
    private static final float[][] BLOBS = {
            {0.50f, 0.62f, 0.18f, -0.22f, 0.6f},
            {0.42f, 0.55f, -0.25f, 0.25f, -0.8f},
            {0.36f, 0.45f, 0.22f, 0.18f, 1.0f},
            {0.30f, 0.38f, -0.10f, -0.30f, -1.3f}};
    private static final int RAYS = 14;

    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ray = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF oval = new RectF();
    private final float dp;

    private int mode = IDLE;
    private boolean animating = true;
    private float t, level, smooth;
    private int haloW = -1;

    public OrbView(Context c) {
        this(c, null);
    }

    public OrbView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        inner.setColor(0xFF1A0F04);
        blob.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        core.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0x66FFD98A);
        ring.setStrokeWidth(1.5f * dp);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(0xCCF5B841);
        arc.setStrokeWidth(2.5f * dp);
        ray.setStrokeCap(Paint.Cap.ROUND);
        ray.setColor(0xFFFFD98A);
    }

    void setMode(int m) {
        mode = m;
        if (animating) invalidate();
    }

    /** Pausa a animação quando a tela não está à vista (economiza processador). */
    void setAnimating(boolean on) {
        if (animating == on) return;
        animating = on;
        if (on) invalidate();
    }

    /** Volume (0..1): da sua voz ouvindo, da voz dela falando. */
    void setLevel(float l) {
        level = Math.max(0, Math.min(1, l));
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean small = getWidth() < 200;
        t += mode == IDLE ? 0.006f : mode == THINKING ? 0.03f : 0.016f;
        smooth += (level - smooth) * 0.35f;
        float lvl;
        if (mode == LISTENING) lvl = 0.35f + 0.65f * smooth;
        else if (mode == SPEAKING) lvl = 0.30f + 0.70f * smooth;
        else if (mode == THINKING) lvl = 0.25f + 0.1f * (float) Math.sin(t * 4);
        else lvl = 0.08f * (1 + (float) Math.sin(t * 2));

        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float R = Math.min(getWidth(), getHeight()) * (small ? 0.46f : 0.30f) * (1 + 0.06f * lvl);

        if (!small) {
            // brilho dourado em volta (degradê radial, refeito só quando o tamanho muda)
            if (haloW != getWidth()) {
                haloW = getWidth();
                float hr = Math.min(getWidth(), getHeight()) * 0.5f;
                halo.setShader(new RadialGradient(cx, cy, hr,
                        new int[]{0x66F5B841, 0x22E07A1F, 0x00000000}, new float[]{0.45f, 0.7f, 1f},
                        Shader.TileMode.CLAMP));
                core.setShader(new RadialGradient(cx, cy, R,
                        new int[]{0x99FFF1C9, 0x33FFD98A, 0x00000000}, new float[]{0f, 0.45f, 1f},
                        Shader.TileMode.CLAMP));
            }
            halo.setAlpha((int) (140 + 115 * Math.min(1, lvl)));
            c.drawCircle(cx, cy, Math.min(getWidth(), getHeight()) * 0.5f, halo);

            if (mode == SPEAKING) {
                // raios de luz saindo da esfera no ritmo da voz
                for (int i = 0; i < RAYS; i++) {
                    double ang = i * (2 * Math.PI / RAYS) + t * 0.6;
                    float wob = 0.5f + 0.5f * (float) Math.sin(t * 7 + i * 1.7);
                    float len = R * (0.15f + 0.55f * smooth * wob);
                    float r0 = R * 1.08f;
                    ray.setStrokeWidth((1.5f + 2f * wob) * dp);
                    ray.setAlpha((int) (60 + 160 * smooth * wob));
                    float cs = (float) Math.cos(ang), sn = (float) Math.sin(ang);
                    c.drawLine(cx + cs * r0, cy + sn * r0, cx + cs * (r0 + len), cy + sn * (r0 + len), ray);
                }
            }
        }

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
        if (!small) {
            core.setAlpha((int) (120 + 135 * Math.min(1, lvl)));
            c.drawCircle(cx, cy, R, core);
        }
        c.restore();
        c.drawCircle(cx, cy, R, ring);

        if (mode == THINKING) {
            // dois arcos girando em volta enquanto ela pensa
            float r1 = R * 1.12f;
            oval.set(cx - r1, cy - r1, cx + r1, cy + r1);
            float a = (float) Math.toDegrees(t * 3) % 360;
            c.drawArc(oval, a, 70, false, arc);
            c.drawArc(oval, a + 180, 70, false, arc);
        }

        // pequena no botão: 12 quadros/s; grande na tela da Aura: 30 quadros/s.
        // Parada quando outra tela está por cima ou a esfera está escondida.
        if (animating && isShown()) postInvalidateDelayed(small ? 83 : 33);
    }
}
