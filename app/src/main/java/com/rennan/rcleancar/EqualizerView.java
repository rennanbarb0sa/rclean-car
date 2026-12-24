package com.rennan.rcleancar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Barrinhas de "música tocando". Só anima enquanto toca e a tela está à vista
 * (15 quadros/s); parada, desenha as barras baixinhas e não gasta nada.
 */
public class EqualizerView extends View {
    private static final int BARS = 7;
    private static final float[] SPEED = {1.9f, 2.6f, 1.6f, 3.1f, 2.2f, 1.75f, 2.8f};
    private static final float[] PHASE = {0f, 1.3f, 2.4f, 0.7f, 3.6f, 2.0f, 4.4f};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean playing, animating = true;

    public EqualizerView(Context c, AttributeSet a) {
        super(c, a);
        paint.setColor(c.getColor(R.color.accent));
    }

    void setPlaying(boolean on) {
        if (playing == on) return;
        playing = on;
        invalidate();
    }

    void setAnimating(boolean on) {
        if (animating == on) return;
        animating = on;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        float barW = Math.min(10 * density, w / (BARS * 1.8f));
        float gap = barW * 0.7f;
        float total = BARS * barW + (BARS - 1) * gap;
        float x = (w - total) / 2f;
        float maxH = Math.min(h, 64 * density);
        float bottom = (h + maxH) / 2f;
        float t = SystemClock.uptimeMillis() / 1000f;
        boolean live = playing && animating;
        for (int i = 0; i < BARS; i++) {
            float level = live ? 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(t * SPEED[i] * 2.2f + PHASE[i])) : 0.14f;
            float bh = Math.max(barW, maxH * level);
            r.set(x, bottom - bh, x + barW, bottom);
            c.drawRoundRect(r, barW / 2f, barW / 2f, paint);
            x += barW + gap;
        }
        if (live && isShown()) postInvalidateDelayed(66);
    }
}
