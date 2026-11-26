package com.aborazan.farraz;

import android.content.SharedPreferences;

/** The colours the user taught (shared by the photo screen and the live screen). */
final class Calib {
    private Calib() {}

    static float[][] cents(SharedPreferences sp) {
        float[][] c = new float[4][];
        for (int k = 1; k <= 3; k++) {
            int n = sp.getInt("n" + k, 0);
            c[k] = n > 0 ? new float[]{sp.getFloat("L" + k, 0), sp.getFloat("a" + k, 0), sp.getFloat("b" + k, 0)}
                    : Analyzer.DEFAULT_LAB[k].clone();
        }
        return c;
    }

    static void add(SharedPreferences sp, int k, float[] s) {
        int n = sp.getInt("n" + k, 0);
        float L = sp.getFloat("L" + k, 0), a = sp.getFloat("a" + k, 0), b = sp.getFloat("b" + k, 0);
        // newer taps count more (lighting changes between photos)
        float w = n == 0 ? 1f : Math.max(0.35f, 1f / (n + 1));
        sp.edit().putInt("n" + k, n + 1)
                .putFloat("L" + k, L + (s[0] - L) * w)
                .putFloat("a" + k, a + (s[1] - a) * w)
                .putFloat("b" + k, b + (s[2] - b) * w).apply();
    }

    static void reset(SharedPreferences sp) {
        SharedPreferences.Editor e = sp.edit();
        for (int k = 1; k <= 3; k++) e.remove("n" + k).remove("L" + k).remove("a" + k).remove("b" + k);
        e.apply();
    }

    static float strict(SharedPreferences sp) { return (sp.getInt("strict", 50) - 50) / 50f; }
}
