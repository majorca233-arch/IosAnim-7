package com.example.iosanim;
import android.view.animation.Interpolator;

/** Затухающая пружина. Кривая считается один раз в таблицу (256 точек), на кадре только чтение. */
public class SpringInterpolator implements Interpolator {
    private static final int N = 256;
    private final float[] lut = new float[N + 1];

    public SpringInterpolator(double zeta, double w) {
        double z = Math.min(Math.max(zeta, 0.05), 0.999);
        double wd = w * Math.sqrt(1 - z * z);
        for (int i = 0; i <= N; i++) {
            double t = i / (double) N;
            double e = Math.exp(-z * w * t);
            lut[i] = (float) (1 - e * (Math.cos(wd * t) + (z * w / wd) * Math.sin(wd * t)));
        }
        lut[0] = 0f;
        lut[N] = 1f;
    }

    @Override public float getInterpolation(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        float x = t * N;
        int i = (int) x;
        float f = x - i;
        return lut[i] + (lut[i + 1] - lut[i]) * f;
    }
}
