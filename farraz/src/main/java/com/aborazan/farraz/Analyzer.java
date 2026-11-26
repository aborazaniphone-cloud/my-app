package com.aborazan.farraz;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.util.Arrays;

/**
 * Sorts oud chips lying on white paper, by colour, on the phone itself.
 *
 * 1. Finds the paper (the brightest, greyest part of the photo) and evens the light by it.
 * 2. Every pixel that isn't paper (or a paper shadow / blue print) is part of a piece.
 * 3. Only what lies inside the paper's outline counts (or inside the area the user drew),
 *    so the rug and the table are left out.
 * 4. Deep shadow between pieces is dropped and the pieces' edges are trimmed, which pulls
 *    touching pieces apart. Each remaining blob is one piece.
 * 5. Each piece gets the class whose sample colour is nearest: good (brown), dark (black), pale (white).
 *    The samples come from the user's own taps (defaults until he taps).
 *    A blob still much bigger than a normal piece is a clump: shown grey and left out of the sums.
 */
final class Analyzer {
    private Analyzer() {}

    static final int GOOD = 1, DARK = 2, PALE = 3, CLUMP = 4;

    /** Default sample colours (Lab) measured on the user's photos; his taps replace them. */
    static final float[][] DEFAULT_LAB = {
            null,
            {34f, 6f, 19.5f},  // good: brown with grain
            {23f, 2.5f, 9f},   // dark: grey-black lumps
            {62f, 3.5f, 17f},  // pale: whitish wood
    };
    private static final float WL = 0.8f, WA = 1.3f, WB = 1.0f;

    static final class Result {
        int w, h, trim;
        int[] norm;      // light-evened pixels
        int[] label;     // piece id per pixel of the trimmed pieces (0 = none)
        int n;
        int[] area, minX, minY, maxX, maxY, cls;
        boolean[] valid;
        float[] mL, ma, mb;
        int cGood, cDark, cPale, clumps;
        long aGood, aDark, aPale, aClump;
        boolean paperFound;
        int[] hullL, hullR; // per row: inside range of the paper outline (or drawn area)
    }

    // ---------- colour ----------
    private static final float[] LIN = new float[256];
    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            LIN[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
    }

    private static float f(float t) { return t > 0.008856f ? (float) Math.cbrt(t) : 7.787f * t + 16f / 116f; }

    static void lab(int c, float[] out) {
        float R = LIN[(c >> 16) & 255], G = LIN[(c >> 8) & 255], B = LIN[c & 255];
        float X = (0.4124f * R + 0.3576f * G + 0.1805f * B) / 0.95047f;
        float Y = 0.2126f * R + 0.7152f * G + 0.0722f * B;
        float Z = (0.0193f * R + 0.1192f * G + 0.9505f * B) / 1.08883f;
        float fx = f(X), fy = f(Y), fz = f(Z);
        out[0] = 116f * fy - 16f;
        out[1] = 500f * (fx - fy);
        out[2] = 200f * (fy - fz);
    }

    /** strict: -1 (lighter sorting) .. +1 (stricter: more pieces flagged as bad). */
    static int nearest(float L, float a, float b, float[][] c, float strict) {
        float k = 1f - 0.35f * strict;
        float dG = d(L, a, b, c[GOOD]);
        float dD = d(L, a, b, c[DARK]) * k;
        float dP = d(L, a, b, c[PALE]) * k;
        if (dG <= dD && dG <= dP) return GOOD;
        return dD <= dP ? DARK : PALE;
    }

    private static float d(float L, float a, float b, float[] c) {
        float x = (L - c[0]) * WL, y = (a - c[1]) * WA, z = (b - c[2]) * WB;
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    // ---------- analysis ----------
    static Result run(Bitmap bmp, Rect roi, float[][] cents, float strict) {
        final int w = bmp.getWidth(), h = bmp.getHeight(), N = w * h;
        int[] px = new int[N];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        Result R = new Result();
        R.w = w; R.h = h;

        // 1. paper brightness and colour → even the light
        int[] hist = new int[256];
        int cnt = 0;
        for (int i = 0; i < N; i += 3) {
            int c = px[i];
            hist[Math.max((c >> 16) & 255, Math.max((c >> 8) & 255, c & 255))]++;
            cnt++;
        }
        int paperV = 255, acc = 0;
        for (int v = 255; v >= 0; v--) { acc += hist[v]; if (acc >= cnt * 0.10) { paperV = v; break; } }
        paperV = Math.max(paperV, 60);
        long sr = 0, sg = 0, sb = 0, sn = 0;
        for (int i = 0; i < N; i += 3) {
            int c = px[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            if (Math.max(r, Math.max(g, b)) >= paperV * 0.93f) { sr += r; sg += g; sb += b; sn++; }
        }
        float gr = 1, gg = 1, gb = 1;
        if (sn > 0) {
            gr = clampGain(235f * sn / Math.max(1, sr));
            gg = clampGain(235f * sn / Math.max(1, sg));
            gb = clampGain(235f * sn / Math.max(1, sb));
        }
        int[] norm = new int[N];
        for (int i = 0; i < N; i++) {
            int c = px[i];
            int r = Math.min(255, (int) (((c >> 16) & 255) * gr));
            int g = Math.min(255, (int) (((c >> 8) & 255) * gg));
            int b = Math.min(255, (int) ((c & 255) * gb));
            norm[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        px = null;
        R.norm = norm;

        float pS = 0; int pn = 0;
        for (int i = 0; i < N; i += 3) {
            int c = norm[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            if (mx >= 215) { pS += (mx - mn) / (float) mx; pn++; }
        }
        pS = pn > 0 ? pS / pn : 0.04f;

        // 2. piece mask
        byte[] mask = new byte[N];
        for (int i = 0; i < N; i++) {
            int c = norm[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            boolean piece;
            if (mx < 106) piece = true;
            else if (b > r + 10 && b >= g) piece = false;          // blue print / bluish shadow
            else piece = mx < 228 && (mx - mn) / (float) mx > (mx > 170 ? pS + 0.15f : pS + 0.10f);
            if (piece) mask[i] = 1;
        }

        // 3. area that counts: the drawn rectangle, or the paper's outline
        int[] hl = new int[h], hr = new int[h];
        if (roi != null && roi.width() >= 10 && roi.height() >= 10) {
            for (int y = 0; y < h; y++) {
                if (y < roi.top || y >= roi.bottom) { hl[y] = 1; hr[y] = 0; }
                else { hl[y] = Math.max(0, roi.left); hr[y] = Math.min(w - 1, roi.right - 1); }
            }
            R.paperFound = true;
        } else {
            R.paperFound = paperOutline(paperMask(norm, pS), w, h, hl, hr);
        }
        R.hullL = hl; R.hullR = hr;

        // 4. drop deep shadow, trim edges
        float[] lb = new float[3];
        byte[] sp = new byte[N];
        for (int y = 0; y < h; y++)
            for (int x = hl[y]; x <= hr[y]; x++) {
                int i = y * w + x;
                if (mask[i] == 0) continue;
                lab(norm[i], lb);
                if (lb[0] >= 15f) sp[i] = 1;
            }
        mask = null;
        int trim = Math.max(1, Math.round(Math.max(w, h) / 320f));
        R.trim = trim;
        byte[] core = erode(sp, w, h, trim);
        sp = null;

        // join the trimmed pixels into pieces
        int[] label = new int[N];
        int[] q = new int[N];
        int cap = 1024;
        int[] area = new int[cap], minX = new int[cap], minY = new int[cap], maxX = new int[cap], maxY = new int[cap];
        float[] sL = new float[cap], sa = new float[cap], sb2 = new float[cap];
        int n = 0;
        for (int s = 0; s < N; s++) {
            if (core[s] == 0 || label[s] != 0) continue;
            n++;
            if (n >= cap) {
                cap *= 2;
                area = Arrays.copyOf(area, cap); minX = Arrays.copyOf(minX, cap); minY = Arrays.copyOf(minY, cap);
                maxX = Arrays.copyOf(maxX, cap); maxY = Arrays.copyOf(maxY, cap);
                sL = Arrays.copyOf(sL, cap); sa = Arrays.copyOf(sa, cap); sb2 = Arrays.copyOf(sb2, cap);
            }
            int sy = s / w;
            minX[n] = maxX[n] = s - sy * w; minY[n] = maxY[n] = sy;
            int head = 0, tail = 0;
            q[tail++] = s; label[s] = n;
            while (head < tail) {
                int p = q[head++];
                int py = p / w, ppx = p - py * w;
                lab(norm[p], lb);
                sL[n] += lb[0]; sa[n] += lb[1]; sb2[n] += lb[2];
                area[n]++;
                if (ppx < minX[n]) minX[n] = ppx;
                if (ppx > maxX[n]) maxX[n] = ppx;
                if (py < minY[n]) minY[n] = py;
                if (py > maxY[n]) maxY[n] = py;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = py + dy;
                    if (ny < 0 || ny >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = ppx + dx;
                        if (nx < 0 || nx >= w) continue;
                        int np = ny * w + nx;
                        if (core[np] == 1 && label[np] == 0) { label[np] = n; q[tail++] = np; }
                    }
                }
            }
        }
        R.label = label; R.n = n;
        R.area = area; R.minX = minX; R.minY = minY; R.maxX = maxX; R.maxY = maxY;
        R.valid = new boolean[n + 1]; R.cls = new int[n + 1];
        R.mL = new float[n + 1]; R.ma = new float[n + 1]; R.mb = new float[n + 1];

        int minArea = Math.max(8, (int) (N * 0.000008));
        int[] sizes = new int[n];
        int vs = 0;
        for (int i = 1; i <= n; i++) {
            if (area[i] < minArea) continue;   // crumbs
            R.valid[i] = true;
            R.mL[i] = sL[i] / area[i]; R.ma[i] = sa[i] / area[i]; R.mb[i] = sb2[i] / area[i];
            sizes[vs++] = area[i];
        }
        if (vs == 0) return R;
        Arrays.sort(sizes, 0, vs);
        int clumpT = sizes[vs / 2] * 6;

        // 5. sort
        for (int i = 1; i <= n; i++) {
            if (!R.valid[i]) continue;
            if (area[i] > clumpT && vs >= 5) {
                R.cls[i] = CLUMP; R.clumps++; R.aClump += area[i];
                continue;
            }
            int cl = nearest(R.mL[i], R.ma[i], R.mb[i], cents, strict);
            R.cls[i] = cl;
            if (cl == GOOD) { R.cGood++; R.aGood += area[i]; }
            else if (cl == DARK) { R.cDark++; R.aDark += area[i]; }
            else { R.cPale++; R.aPale += area[i]; }
        }
        return R;
    }

    /** 1 = NOT clean paper (so paperOutline's 'mask == 0' means clean white paper). */
    private static byte[] paperMask(int[] norm, float pS) {
        byte[] o = new byte[norm.length];
        for (int i = 0; i < norm.length; i++) {
            int c = norm[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            boolean paper = mx >= 200 && (mx - mn) / (float) mx < pS + 0.07f;
            if (!paper) o[i] = 1;
        }
        return o;
    }

    private static float clampGain(float g) { return Math.max(0.6f, Math.min(1.7f, g)); }

    /** Square erosion of radius r (separable, O(n)). */
    private static byte[] erode(byte[] m, int w, int h, int r) {
        byte[] t = new byte[m.length], o = new byte[m.length];
        int need = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int run = 0, base = y * w;
            for (int x = 0; x < w; x++) {
                run = m[base + x] == 1 ? run + 1 : 0;
                if (run >= need) t[base + x - r] = 1;
            }
        }
        for (int x = 0; x < w; x++) {
            int run = 0;
            for (int y = 0; y < h; y++) {
                run = t[y * w + x] == 1 ? run + 1 : 0;
                if (run >= need) o[(y - r) * w + x] = 1;
            }
        }
        return o;
    }

    /**
     * The paper = the big patches of clean white pixels. Their convex outline, pulled in 3%,
     * gives per row the x range that counts. Returns false (whole photo counts) if no paper.
     */
    private static boolean paperOutline(byte[] mask, int w, int h, int[] hl, int[] hr) {
        int N = w * h;
        int[] lab = new int[N];
        int[] q = new int[N];
        int id = 0;
        long total = 0;
        int[] sizes = new int[1024];
        for (int s = 0; s < N; s++) {
            if (mask[s] == 1 || lab[s] != 0) continue;
            id++;
            if (id >= sizes.length) sizes = Arrays.copyOf(sizes, sizes.length * 2);
            int head = 0, tail = 0, size = 0;
            q[tail++] = s; lab[s] = id;
            while (head < tail) {
                int p = q[head++];
                size++;
                int py = p / w, ppx = p - py * w;
                if (ppx > 0 && mask[p - 1] == 0 && lab[p - 1] == 0) { lab[p - 1] = id; q[tail++] = p - 1; }
                if (ppx < w - 1 && mask[p + 1] == 0 && lab[p + 1] == 0) { lab[p + 1] = id; q[tail++] = p + 1; }
                if (py > 0 && mask[p - w] == 0 && lab[p - w] == 0) { lab[p - w] = id; q[tail++] = p - w; }
                if (py < h - 1 && mask[p + w] == 0 && lab[p + w] == 0) { lab[p + w] = id; q[tail++] = p + w; }
            }
            sizes[id] = size;
        }
        // the paper may be cut in parts by the pile: take every big patch of it
        boolean[] big = new boolean[id + 1];
        for (int i = 1; i <= id; i++) if (sizes[i] >= N * 0.02) { big[i] = true; total += sizes[i]; }
        if (total < N * 0.15) {
            for (int y = 0; y < h; y++) { hl[y] = 0; hr[y] = w - 1; }
            return false;
        }
        // points of the paper (sampled), convex hull (monotone chain)
        int step = 4, m = 0;
        long[] pts = new long[(w / step + 1) * (h / step + 1)];
        for (int x = 0; x < w; x += step)
            for (int y = 0; y < h; y += step)
                if (big[lab[y * w + x]]) pts[m++] = ((long) x << 32) | y;
        Arrays.sort(pts, 0, m); // by x, then y
        long[] hull = new long[2 * m + 2];
        int k = 0;
        for (int i = 0; i < m; i++) {
            while (k >= 2 && cross(hull[k - 2], hull[k - 1], pts[i]) <= 0) k--;
            hull[k++] = pts[i];
        }
        for (int i = m - 2, t = k + 1; i >= 0; i--) {
            while (k >= t && cross(hull[k - 2], hull[k - 1], pts[i]) <= 0) k--;
            hull[k++] = pts[i];
        }
        int hn = k - 1;
        double cx = 0, cy = 0;
        double[] hx = new double[hn], hy = new double[hn];
        for (int i = 0; i < hn; i++) { hx[i] = hull[i] >> 32; hy[i] = (int) hull[i]; cx += hx[i]; cy += hy[i]; }
        cx /= hn; cy /= hn;
        for (int i = 0; i < hn; i++) { hx[i] = cx + (hx[i] - cx) * 0.97; hy[i] = cy + (hy[i] - cy) * 0.97; }
        for (int y = 0; y < h; y++) {
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < hn; i++) {
                int j = (i + 1) % hn;
                double y1 = hy[i], y2 = hy[j];
                if ((y >= Math.min(y1, y2)) && (y <= Math.max(y1, y2)) && y1 != y2) {
                    double x = hx[i] + (y - y1) * (hx[j] - hx[i]) / (y2 - y1);
                    lo = Math.min(lo, x); hi = Math.max(hi, x);
                }
            }
            if (lo > hi) { hl[y] = 1; hr[y] = 0; }
            else { hl[y] = Math.max(0, (int) Math.ceil(lo)); hr[y] = Math.min(w - 1, (int) Math.floor(hi)); }
        }
        return true;
    }

    private static long cross(long o, long a, long b) {
        long ox = o >> 32, oy = (int) o, ax = a >> 32, ay = (int) a, bx = b >> 32, by = (int) b;
        return (ax - ox) * (by - oy) - (ay - oy) * (bx - ox);
    }

    /** Colour sample (Lab) under a tap: the whole piece if one is there, else a small patch. */
    static float[] sample(Result r, int x, int y) {
        if (r == null || x < 0 || y < 0 || x >= r.w || y >= r.h) return null;
        int id = pieceNear(r, x, y);
        if (id > 0) return new float[]{r.mL[id], r.ma[id], r.mb[id]};
        float[] lb = new float[3];
        float L = 0, a = 0, b = 0; int n = 0;
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int xx = x + dx, yy = y + dy;
                if (xx < 0 || yy < 0 || xx >= r.w || yy >= r.h) continue;
                lab(r.norm[yy * r.w + xx], lb);
                if (lb[0] > 80) continue;   // paper
                L += lb[0]; a += lb[1]; b += lb[2]; n++;
            }
        if (n == 0) return null;
        return new float[]{L / n, a / n, b / n};
    }

    /** The piece under (or right next to) a point, 0 if none. */
    static int pieceNear(Result r, int x, int y) {
        if (r == null) return 0;
        int rad = r.trim + 3;
        for (int d = 0; d <= rad; d++)
            for (int dy = -d; dy <= d; dy++)
                for (int dx = -d; dx <= d; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || yy < 0 || xx >= r.w || yy >= r.h) continue;
                    int id = r.label[yy * r.w + xx];
                    if (id > 0 && r.valid[id]) return id;
                }
        return 0;
    }

    // ---------- drawing ----------
    static final int C_DARK = 0xFFE5301F, C_PALE = 0xFFFFC21A, C_GOOD = 0xFF2FBF62, C_CLUMP = 0xFF9A9A9A;

    static Bitmap render(Bitmap src, Result r, boolean showGood) {
        Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        float sw = Math.max(2.5f, Math.max(r.w, r.h) / 450f);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0x55FFFFFF);
        for (int i = 1; i <= r.n; i++) {
            if (!r.valid[i]) continue;
            int cl = r.cls[i];
            if (cl == GOOD && !showGood) continue;
            float cx = (r.minX[i] + r.maxX[i]) / 2f, cy = (r.minY[i] + r.maxY[i]) / 2f;
            float rad = Math.max(r.maxX[i] - r.minX[i], r.maxY[i] - r.minY[i]) / 2f + r.trim + sw * 2f;
            if (cl == CLUMP) {
                p.setColor(C_CLUMP);
                p.setStrokeWidth(sw * 0.8f);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{sw * 3, sw * 2}, 0));
                c.drawCircle(cx, cy, rad, fill);
                c.drawCircle(cx, cy, rad, p);
                p.setPathEffect(null);
                continue;
            }
            p.setColor(cl == DARK ? C_DARK : cl == PALE ? C_PALE : C_GOOD);
            p.setStrokeWidth(cl == GOOD ? sw * 0.6f : sw);
            c.drawCircle(cx, cy, rad, p);
        }
        // the area that was counted
        if (r.hullL != null) {
            Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
            e.setColor(0x6600A0FF);
            e.setStrokeWidth(sw * 0.6f);
            int lastL = -1, lastR = -1, lastY = -1;
            for (int y = 0; y < r.h; y += 2) {
                if (r.hullL[y] > r.hullR[y]) { lastY = -1; continue; }
                if (lastY >= 0) {
                    c.drawLine(lastL, lastY, r.hullL[y], y, e);
                    c.drawLine(lastR, lastY, r.hullR[y], y, e);
                } else {
                    c.drawLine(r.hullL[y], y, r.hullR[y], y, e);
                }
                lastL = r.hullL[y]; lastR = r.hullR[y]; lastY = y;
            }
        }
        return out;
    }
}
