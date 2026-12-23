package com.rennan.rcleancar;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

/** 0.9: fundo liso cinza-escuro (sem papéis de parede, mais leve). */
final class Wallpaper {
    private Wallpaper() {}

    static Drawable make(Context c) {
        return new ColorDrawable(c.getColor(R.color.bg));
    }
}
