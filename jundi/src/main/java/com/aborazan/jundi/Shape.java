package com.aborazan.jundi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds a building by its look, not by a fixed spot: the user taught a small picture of it once,
 * and on every run it is looked for on the whole screen, at a few zoom sizes.
 */
final class Shape {
    private Shape() {}

    /** Part of the screen width cut around the tap when teaching. */
    static final float CUT = 0.14f;
    /** How alike the spot must be (1 = identical). */
    static final double GOOD = 0.75;

    static final class Hit {
        final int x, y;
        final double score;
        /** How much bigger the building looks now than when it was taught (1 = same). */
        final double zoom;
        Hit(int x, int y, double score, double zoom) { this.x = x; this.y = y; this.score = score; this.zoom = zoom; }
    }

    static File file(Context c, String k) { return new File(c.getFilesDir(), "shape_" + k + ".png"); }

    static boolean taught(Context c, String k) { return file(c, k).exists(); }

    /** Saves the square around (x, y) of the screenshot. */
    static boolean save(Context c, String k, Bitmap shot, int x, int y) { return save(c, k, shot, x, y, CUT); }

    /** Same, with its own size (part of the screen width), and remembers where on the screen it was. */
    static boolean save(Context c, String k, Bitmap shot, int x, int y, float part) {
        Prefs.p(c).edit().putFloat("shape_x_" + k, (float) x / shot.getWidth())
                .putFloat("shape_y_" + k, (float) y / shot.getHeight()).apply();
        int side = Math.round(shot.getWidth() * part);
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
    static Hit find(Context c, String k, Bitmap shot) { return find(c, k, shot, 0.10f, 0.90f, 0f, 1f); }

    /** Looks only around where it was taught (± dx, ± dy of the screen): for icons that don't move. */
    static Hit findNear(Context c, String k, Bitmap shot, float dx, float dy) {
        float x = Prefs.p(c).getFloat("shape_x_" + k, 0.5f), y = Prefs.p(c).getFloat("shape_y_" + k, 0.5f);
        return find(c, k, shot, y - dy, y + dy, x - dx, x + dx);
    }

    /** Best spot inside the part of the screen y0..y1, x0..x1 (fractions, for the centre of the shape). */
    static Hit find(Context c, String k, Bitmap shot, float fy0, float fy1, float fx0, float fx1) {
        return find(c, k, shot, fy0, fy1, fx0, fx1, false);
    }

    /**
     * Same; with hollow the middle of the picture is left out, so only its frame counts
     * (radar pins: same drop and ring, different colour and icon inside).
     */
    static Hit find(Context c, String k, Bitmap shot, float fy0, float fy1, float fx0, float fx1, boolean hollow) {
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
                if (hollow) hollow(t, tsz);
                int[] at = new int[2];
                int ry0 = Math.max(0, (int) (sh * fy0) - tsz / 2), ry1 = Math.min(sh, (int) (sh * fy1) - tsz / 2 + 1);
                int rx0 = Math.max(0, (int) (SW * fx0) - tsz / 2), rx1 = Math.min(SW, (int) (SW * fx1) - tsz / 2 + 1);
                if (ry1 <= ry0 || rx1 <= rx0) continue;
                double s = best(screen, SW, sh, t, tsz, ry0, ry1, rx0, rx1, at);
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
            if (hollow) hollow(t, tsz);
            double k2 = g / f;
            int cx = (int) (bx * k2), cy = (int) (by * k2), pad = (int) Math.ceil(k2 * 3);
            int[] at = new int[2];
            double s = best(big, BW, bh, t, tsz, Math.max(0, cy - pad), Math.min(bh - tsz, cy + pad) + 1,
                    Math.max(0, cx - pad), Math.min(BW - tsz, cx + pad) + 1, at);
            if (s < 0) { s = bestS; at[0] = cx; at[1] = cy; }
            int x = (int) Math.round((at[0] + tsz / 2.0) / g), y = (int) Math.round((at[1] + tsz / 2.0) / g);
            return new Hit(x, y, s, bestScale * tplScale);
        } finally {
            tpl.recycle();
        }
    }

    /** Sets the round middle of the n × n picture to its outside average, so it adds nothing to the match. */
    private static void hollow(float[] t, int n) {
        double c = (n - 1) / 2.0, r = n * 0.27, sum = 0;
        int cnt = 0;
        boolean[] in = new boolean[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                int i = y * n + x;
                in[i] = (x - c) * (x - c) + (y - c) * (y - c) < r * r;
                if (!in[i]) { sum += t[i]; cnt++; }
            }
        if (cnt == 0) return;
        float m = (float) (sum / cnt);
        for (int i = 0; i < t.length; i++) if (in[i]) t[i] = m;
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

    // ------------------------------------------------------------------ the VS button

    /** A round orange button found on the screen (screen pixels). */
    static final class Blob {
        final int x, y, size;
        Blob(int x, int y, int size) { this.x = x; this.y = y; this.size = size; }
        @Override public String toString() { return "(" + x + "," + y + " حجم " + size + ")"; }
    }

    /** Last search, for the log. */
    static String lastNote = "";

    /**
     * After the arena building is tapped, two orange round buttons come up under it side by side:
     * VS on the left, i on the right. Finds the pair near (bx, by) and returns the left one, or null.
     */
    static Blob vsButton(Bitmap shot, int bx, int by) {
        final int W = 360;
        double f = (double) W / shot.getWidth();
        int H = (int) Math.round(shot.getHeight() * f);
        Bitmap small = Bitmap.createScaledBitmap(shot, W, H, true);
        int[] px = new int[W * H];
        small.getPixels(px, 0, W, 0, 0, W, H);
        if (small != shot) small.recycle();

        // search box: a bit above the building to well under it
        int cx = (int) (bx * f), cy = (int) (by * f);
        int x0 = Math.max(0, cx - (int) (W * 0.35)), x1 = Math.min(W, cx + (int) (W * 0.35));
        int y0 = Math.max(0, cy - (int) (W * 0.10)), y1 = Math.min(H, cy + (int) (W * 0.45));

        boolean[] orange = new boolean[W * H];
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) {
                int p = px[y * W + x];
                int r = Color.red(p), g = Color.green(p), b = Color.blue(p);
                orange[y * W + x] = r > 200 && g > 85 && g < 195 && b < 110 && r - g > 50 && g - b > 40;
            }

        // connected orange patches
        List<Blob> blobs = new ArrayList<>();
        boolean[] seen = new boolean[W * H];
        int[] stack = new int[W * H];
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) {
                int i = y * W + x;
                if (!orange[i] || seen[i]) continue;
                int sp = 0, n = 0, minX = x, maxX = x, minY = y, maxY = y;
                stack[sp++] = i;
                seen[i] = true;
                while (sp > 0) {
                    int k = stack[--sp];
                    int kx = k % W, ky = k / W;
                    n++;
                    if (kx < minX) minX = kx; if (kx > maxX) maxX = kx;
                    if (ky < minY) minY = ky; if (ky > maxY) maxY = ky;
                    int[] nb = {k - 1, k + 1, k - W, k + W};
                    for (int q : nb) {
                        if (q < 0 || q >= W * H) continue;
                        int qx = q % W;
                        if (Math.abs(qx - kx) > 1) continue;
                        if (orange[q] && !seen[q]) { seen[q] = true; stack[sp++] = q; }
                    }
                }
                int bw = maxX - minX + 1, bh = maxY - minY + 1;
                // a round button: about square, a sensible size, mostly filled
                if (bw < W * 0.05 || bw > W * 0.22) continue;
                double ratio = (double) bw / bh;
                if (ratio < 0.7 || ratio > 1.4) continue;
                if (n < bw * bh * 0.35) continue;
                blobs.add(new Blob((int) Math.round((minX + bw / 2.0) / f), (int) Math.round((minY + bh / 2.0) / f),
                        (int) Math.round(Math.max(bw, bh) / f)));
            }

        // two of them side by side, same size, same height → the left one is VS
        Blob best = null;
        double bestD = Double.MAX_VALUE;
        for (Blob a : blobs)
            for (Blob b : blobs) {
                if (a == b || b.x <= a.x) continue;
                double size = (a.size + b.size) / 2.0;
                if (Math.abs(a.size - b.size) > size * 0.3) continue;
                if (Math.abs(a.y - b.y) > size * 0.35) continue;
                double gap = b.x - a.x;
                if (gap < size * 0.9 || gap > size * 1.9) continue;
                double d = Math.hypot((a.x + b.x) / 2.0 - bx, (a.y + b.y) / 2.0 - by);
                if (d < bestD) { bestD = d; best = a; }
            }
        lastNote = "دوائر برتقالية: " + blobs + (best != null ? " ← VS " + best : " ← ما لقيت زوج");
        return best;
    }
}
