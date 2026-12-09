package com.rennan.rcleancar;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

/** Quadro quadrado (capa do álbum): lado = altura disponível, limitado a 132dp. */
public class SquareFrame extends FrameLayout {
    private final int max;

    public SquareFrame(Context c) {
        this(c, null);
    }

    public SquareFrame(Context c, AttributeSet a) {
        super(c, a);
        max = Math.round(132 * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int h = MeasureSpec.getSize(heightSpec);
        int w = MeasureSpec.getSize(widthSpec);
        int side = Math.min(max, h);
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && w > 0) side = Math.min(side, w);
        int spec = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
        super.onMeasure(spec, spec);
    }
}
