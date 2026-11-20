package com.aborazan.jundi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Finds a building by its look, not by a fixed spot: the user taught a small picture of it once,
 * and on every run it is looked for on the whole screen, at a few zoom sizes.
 */
final class Shape {
    private Shape() {}

    /** Part of the screen width cut around the tap when teaching. */
    static final float CUT = 0.14f;
    /** How alike the spot must be (1 = identical). */
    static final double GOOD = 0.55;

    static final class Hit {
        final int x, y;
        final double score;
        Hit(int x, int y, double score) { this.x = x; this.y = y; this.score = score; }
    }

    static File file(Context c, String k) { return new File(c.getFilesDir(), "shape_" + k + ".png"); }

    static boolean taught(Context c, String k) { return file(c, k).exists(); }

    /** Saves the square around (x, y) of the screenshot. */
    static boolean save(Context c, String k, Bitmap shot, int x, int y) {
        int side = Math.round(shot.getWidth() * CUT);
        int l = Math.max(0, Math.min(shot.getWidth() - side, x - side / 2));
        int t = Math.max(0, Math.min(shot.getHeight() - side, y - side / 2));
        Bitmap cut = Bitmap.createBitmap(shot, l, t, side, side);
        try (FileOutputStream o = new FileOutputStream(file(c, k))) {
            cut.compress(Bitmap.CompressFormat.PNG, 100, o);
            // remember the screen width it came from, so the size can be matched later
            Prefs.p(c).edit().putInt("shape_w_" + k, shot.getWidth()).apply();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            cut.recycle();
        }
    }

    /** Best spot for the taught picture on this screenshot (screen pixels), or null. */
    static Hit find(Context c, String k, Bitmap shot) {
        Bitmap tpl = BitmapFactory.decodeFile(file(c, k).getAbsolutePath());
        if (tpl == null) return null;
        int fromW = Prefs.p(c).getInt("shape_w_" + k, shot.getWidth());
        double tplScale = (double) shot.getWidth() / fromW;
        try {
            // 1) rough search on a small copy, at a few zoom sizes
            final int SW = 180;
            double f = (double) SW / shot.getWidth();
            float[] screen = gray(shot, SW, (int) Math.round(shot.getHeight() * f));
            int sh = screen.length / SW;
            double bestS = -1, bestScale = 1;
            int bx = 0, by = 0, bsz = 0;
            for (double z : new double[]{0.75, 0.87, 1.0, 1.15, 1.32}) {
                int tsz = (int) Math.round(tpl.getWidth() * tplScale * f * z);
                if (tsz < 8 || tsz >= sh / 2) continue;
                float[] t = gray(tpl, tsz, tsz);
                int[] at = new int[2];
                double s = best(screen, SW, sh, t, tsz, (int) (sh * 0.10), (int) (sh * 0.90), 0, SW, at);
                if (s > bestS) { bestS = s; bestScale = z; bx = at[0]; by = at[1]; bsz = tsz; }
            }
            if (bestS < 0) return null;

            // 2) sharper look around that spot on a bigger copy
            final int BW = 480;
            double g = (double) BW / shot.getWidth();
            float[] big = gray(shot, BW, (int) Math.round(shot.getHeight() * g));
            int bh = big.length / BW;
            int tsz = (int) Math.round(tpl.getWidth() * tplScale * g * bestScale);
            float[] t = gray(tpl, tsz, tsz);
            double k2 = g / f;
            int cx = (int) (bx * k2), cy = (int) (by * k2), pad = (int) Math.ceil(k2 * 3);
            int[] at = new int[2];
            double s = best(big, BW, bh, t, tsz, Math.max(0, cy - pad), Math.min(bh - tsz, cy + pad) + 1,
                    Math.max(0, cx - pad), Math.min(BW - tsz, cx + pad) + 1, at);
            if (s < 0) { s = bestS; at[0] = cx; at[1] = cy; }
            int x = (int) Math.round((at[0] + tsz / 2.0) / g), y = (int) Math.round((at[1] + tsz / 2.0) / g);
            return new Hit(x, y, s);
        } finally {
            tpl.recycle();
        }
    }

    /** Grey levels of the picture squeezed to w × h. */
    private static float[] gray(Bitmap b, int w, int h) {
        Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
        int[] px = new int[w * h];
        s.getPixels(px, 0, w, 0, 0, w, h);
        if (s != b) s.recycle();
        float[] out = new float[w * h];
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            out[i] = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p);
        }
        return out;
    }

    /**
     * Normalized match of the template t (n × n) over the screen s (w × h), top-left corners
     * with y in [y0, y1) and x in [x0, x1). Returns the best score and its corner in at.
     */
    private static double best(float[] s, int w, int h, float[] t, int n, int y0, int y1, int x0, int x1, int[] at) {
        int cnt = n * n;
        double tm = 0;
        for (float v : t) tm += v;
        tm /= cnt;
        float[] tc = new float[cnt];
        double tv = 0;
        for (int i = 0; i < cnt; i++) { tc[i] = (float) (t[i] - tm); tv += tc[i] * tc[i]; }
        if (tv < 1e-6) return -1;

        // running sums of the screen, so each window's mean and spread cost nothing
        double[] I = new double[(w + 1) * (h + 1)], I2 = new double[(w + 1) * (h + 1)];
        for (int y = 0; y < h; y++) {
            double r = 0, r2 = 0;
            for (int x = 0; x < w; x++) {
                float v = s[y * w + x];
                r += v; r2 += v * v;
                I[(y + 1) * (w + 1) + x + 1] = I[y * (w + 1) + x + 1] + r;
                I2[(y + 1) * (w + 1) + x + 1] = I2[y * (w + 1) + x + 1] + r2;
            }
        }
        double best = -1;
        y1 = Math.min(y1, h - n + 1);
        x1 = Math.min(x1, w - n + 1);
        for (int y = Math.max(0, y0); y < y1; y++) {
            for (int x = Math.max(0, x0); x < x1; x++) {
                int a = y * (w + 1) + x, b = a + n, c = a + n * (w + 1), d = c + n;
                double sum = I[d] - I[b] - I[c] + I[a];
                double sum2 = I2[d] - I2[b] - I2[c] + I2[a];
                double var = sum2 - sum * sum / cnt;
                if (var < 1e-6) continue;
                double cross = 0;
                for (int j = 0, k = 0; j < n; j++) {
                    int row = (y + j) * w + x;
                    for (int i = 0; i < n; i++, k++) cross += tc[k] * s[row + i];
                }
                double score = cross / Math.sqrt(var * tv);
                if (score > best) { best = score; at[0] = x; at[1] = y; }
            }
        }
        return best;
    }
}
