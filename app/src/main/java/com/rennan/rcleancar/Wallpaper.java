package com.rennan.rcleancar;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

/**
 * Papéis de parede da tela inicial, desenhados em degradê (sem imagens pesadas,
 * sem desfoque em tempo real): Aurora (dourado), Pôr do Sol e Oceano.
 */
final class Wallpaper {
    private Wallpaper() {}

    static final String[] IDS = {"aurora", "por_do_sol", "oceano"};

    static String current(Context c) {
        return c.getSharedPreferences("tela", Context.MODE_PRIVATE).getString("papel", "aurora");
    }

    static void set(Context c, String id) {
        c.getSharedPreferences("tela", Context.MODE_PRIVATE).edit().putString("papel", id).apply();
    }

    static int index(Context c) {
        String cur = current(c);
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(cur)) return i;
        return 0;
    }

    static String[] names(Context c) {
        return new String[]{c.getString(R.string.wall_aurora), c.getString(R.string.wall_sunset), c.getString(R.string.wall_ocean)};
    }

    static Drawable make(Context c) {
        int[] base, glowA, glowB;
        switch (current(c)) {
            case "por_do_sol":
                base = new int[]{0xFF2A0E14, 0xFF4A1A1C, 0xFF140A10};
                glowA = new int[]{0xCCFF7A3D, 0x00FF7A3D};
                glowB = new int[]{0x99C2386B, 0x00C2386B};
                break;
            case "oceano":
                base = new int[]{0xFF04141F, 0xFF07263A, 0xFF030C14};
                glowA = new int[]{0xAA1E8FB5, 0x001E8FB5};
                glowB = new int[]{0x8822C1A8, 0x0022C1A8};
                break;
            default: // aurora (dourado, cor da Aura)
                base = new int[]{0xFF1C1207, 0xFF120B04, 0xFF0B0703};
                glowA = new int[]{0xAAB8741A, 0x00B8741A};
                glowB = new int[]{0x88E07A1F, 0x00E07A1F};
                break;
        }
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, base);
        float d = c.getResources().getDisplayMetrics().density;
        GradientDrawable a = radial(glowA, 360 * d);
        GradientDrawable b = radial(glowB, 260 * d);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{bg, a, b});
        // brilho grande no canto superior direito e outro menor embaixo à esquerda
        ld.setLayerGravity(1, android.view.Gravity.TOP | android.view.Gravity.END);
        ld.setLayerGravity(2, android.view.Gravity.BOTTOM | android.view.Gravity.START);
        ld.setLayerSize(1, (int) (720 * d), (int) (720 * d));
        ld.setLayerSize(2, (int) (520 * d), (int) (520 * d));
        ld.setLayerInset(1, 0, (int) (-320 * d), (int) (-220 * d), 0);
        ld.setLayerInset(2, (int) (60 * d), 0, 0, (int) (-260 * d));
        return ld;
    }

    private static GradientDrawable radial(int[] colors, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColors(colors);
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(radiusPx);
        return g;
    }
}
