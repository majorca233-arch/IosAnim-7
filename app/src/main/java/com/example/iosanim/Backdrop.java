package com.example.iosanim;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Цвет иконки «перетекает» в окно: фон под окном красится в цвет краёв иконки,
 * поэтому при росте иконка выглядит единым куском с окном (упрощённая версия эффекта «капли»).
 */
final class Backdrop {
    private static final Map<Object, Integer> COLOR = new WeakHashMap<>();
    private static final Map<Object, Boolean> OWN_BG = new WeakHashMap<>();

    private Backdrop() { }

    static void onForeground(Object player, Drawable icon) {
        if (!Settings.b("backdrop_enabled") || icon == null) return;
        try {
            Drawable copy = icon.getConstantState() == null ? null : icon.getConstantState().newDrawable().mutate();
            if (copy == null) return;
            int c = edgeColor(copy);
            if (c == 0) return;
            synchronized (COLOR) { COLOR.put(player, c); }
            apply(player);
        } catch (Throwable t) { MainModule.L("backdrop: " + t); }
    }

    /** Повторно красим фон (Samsung может перезаписать его после setupBackgroundView). */
    static void apply(Object player) {
        if (!Settings.b("backdrop_enabled")) return;
        Integer color;
        synchronized (COLOR) { color = COLOR.get(player); }
        if (color == null) return;
        try {
            Object cv = Refl.call(player, "getContainerView");
            Object bg = Refl.call(cv, "getBackgroundView");
            if (!(bg instanceof View)) return;
            View v = (View) bg;
            Drawable d = v.getBackground();
            if (d != null) {
                d = d.mutate();
                d.setTint(color);
                v.setBackground(d);
            } else {
                v.setBackground(new ColorDrawable(color));
                synchronized (OWN_BG) { OWN_BG.put(player, Boolean.TRUE); }
            }
        } catch (Throwable t) { MainModule.L("backdrop apply: " + t); }
    }

    static void reset(Object player) {
        Integer had;
        synchronized (COLOR) { had = COLOR.remove(player); }
        if (had == null) return;
        try {
            Object cv = Refl.call(player, "getContainerView");
            Object bg = Refl.call(cv, "getBackgroundView");
            if (!(bg instanceof View)) return;
            View v = (View) bg;
            boolean own;
            synchronized (OWN_BG) { own = OWN_BG.remove(player) != null; }
            if (own) v.setBackground(null);
            else if (v.getBackground() != null) v.getBackground().setTintList(null);
        } catch (Throwable t) { MainModule.L("backdrop reset: " + t); }
    }

    /** Усреднённый цвет непрозрачных пикселей по периметру иконки. */
    private static int edgeColor(Drawable d) {
        final int S = 32;
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, S, S);
        d.draw(new Canvas(b));
        long r = 0, g = 0, bl = 0, n = 0, ar = 0, ag = 0, ab = 0, an = 0;
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int p = b.getPixel(x, y);
                if (Color.alpha(p) < 200) continue;
                an++; ar += Color.red(p); ag += Color.green(p); ab += Color.blue(p);
                int edge = Math.min(Math.min(x, y), Math.min(S - 1 - x, S - 1 - y));
                if (edge >= 2 && edge <= 5) { n++; r += Color.red(p); g += Color.green(p); bl += Color.blue(p); }
            }
        }
        b.recycle();
        if (n > 0) return Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
        if (an > 0) return Color.rgb((int) (ar / an), (int) (ag / an), (int) (ab / an));
        return 0;
    }
}
