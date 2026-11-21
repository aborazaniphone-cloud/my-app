package com.aborazan.jundi;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** One look at the game: every English word and line on the screen, with where it is (screen pixels). */
final class Screen {
    static final class Word {
        final String text, low;
        final Rect r;
        Word(String text, Rect r) {
            this.text = text;
            this.low = text.toLowerCase(Locale.US);
            this.r = r;
        }
        int cx() { return r.centerX(); }
        int cy() { return r.centerY(); }
    }

    final int w, h;
    final List<Word> words = new ArrayList<>();
    final List<Word> lines = new ArrayList<>();

    private Screen(int w, int h) { this.w = w; this.h = h; }

    // ------------------------------------------------------------------ reading

    private static TextRecognizer rec;
    /** The game may come out on its side in the screenshot; once we know the turn that reads best, keep it. */
    private static int turn = -1;

    static synchronized Screen read(Bitmap shot) throws Exception {
        if (rec == null) rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        if (turn >= 0) return readTurned(shot, turn);
        Screen best = null;
        int bestTurn = 0, bestScore = -1;
        for (int t : new int[]{0, 90, 270}) {
            Screen s = readTurned(shot, t);
            int score = 0;
            for (Word x : s.words) score += x.text.length();
            if (score > bestScore) { bestScore = score; best = s; bestTurn = t; }
            if (t == 0 && s.has("world") && s.has("heroes")) break; // upright, no need to try more
        }
        if (bestScore > 30) turn = bestTurn;
        return best;
    }

    /** Reads a piece of the screen as it is (no turning, nothing remembered): for the chat bar strip. */
    static synchronized Screen readAsIs(Bitmap piece) throws Exception {
        if (rec == null) rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        return readTurned(piece, turn > 0 ? turn : 0);
    }

    static synchronized void close() {
        if (rec != null) try { rec.close(); } catch (Exception ignored) {}
        rec = null;
    }

    /** Reads the picture turned by t degrees and puts every box back in real screen pixels. */
    private static Screen readTurned(Bitmap shot, int t) throws Exception {
        Bitmap img = shot;
        Matrix back = new Matrix();
        if (t != 0) {
            Matrix m = new Matrix();
            m.postRotate(t);
            img = Bitmap.createBitmap(shot, 0, 0, shot.getWidth(), shot.getHeight(), m, true);
            // turned picture → screen: undo the turn around the picture's own corner
            back.postRotate(-t);
            RectF b = new RectF(0, 0, img.getWidth(), img.getHeight());
            back.mapRect(b);
            back.postTranslate(-b.left, -b.top);
        }
        Text res = Tasks.await(rec.process(InputImage.fromBitmap(img, 0)), 10, TimeUnit.SECONDS);
        Screen s = new Screen(shot.getWidth(), shot.getHeight());
        for (Text.TextBlock b : res.getTextBlocks())
            for (Text.Line l : b.getLines()) {
                if (l.getBoundingBox() == null) continue;
                s.lines.add(new Word(l.getText(), map(back, l.getBoundingBox())));
                for (Text.Element e : l.getElements())
                    if (e.getBoundingBox() != null) s.words.add(new Word(e.getText(), map(back, e.getBoundingBox())));
            }
        if (img != shot) img.recycle();
        return s;
    }

    private static Rect map(Matrix m, Rect r) {
        RectF f = new RectF(r);
        m.mapRect(f);
        return new Rect(Math.round(f.left), Math.round(f.top), Math.round(f.right), Math.round(f.bottom));
    }

    // ------------------------------------------------------------------ finding

    private static String clean(String s) { return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9/:.]", ""); }

    /** Any line containing this (spaces and marks ignored). */
    boolean has(String text) { return line(text) != null; }

    Word line(String text) {
        String want = clean(text);
        for (Word l : lines) if (clean(l.text).contains(want)) return l;
        return null;
    }

    /** First of these lines found, in this order. */
    Word anyLine(String... texts) {
        for (String t : texts) { Word w = line(t); if (w != null) return w; }
        return null;
    }

    /** A line that is exactly this word (for buttons like "OK"). */
    Word exact(String... texts) {
        for (String t : texts) {
            String want = clean(t);
            for (Word l : lines) if (clean(l.text).equals(want)) return l;
        }
        return null;
    }

    /**
     * A button written on two lines, e.g. "Mega" over "Refresh". Returns the box around both,
     * or the line with both words when it was read as one line.
     */
    Rect pair(String top, String bottom) {
        Word one = line(top + bottom);
        if (one != null) return one.r;
        for (Word a : lines) {
            if (!clean(a.text).contains(clean(top))) continue;
            for (Word b : lines) {
                if (b == a || !clean(b.text).contains(clean(bottom))) continue;
                int dy = b.cy() - a.cy(), dx = Math.abs(b.cx() - a.cx());
                if (dy > 0 && dy < a.r.height() * 3 && dx < Math.max(a.r.width(), b.r.width())) {
                    Rect u = new Rect(a.r);
                    u.union(b.r);
                    return u;
                }
            }
        }
        return null;
    }

    private static final Pattern NUM = Pattern.compile("^[0-9]{1,3}([.,][0-9]{1,2})?[kmgKMG]?$");

    /** Small amounts like "540", "1.7M" (the numbers under the resource bubbles). */
    List<Word> amounts(float top, float bottom, float left) {
        List<Word> out = new ArrayList<>();
        for (Word x : words)
            if (NUM.matcher(x.text.trim()).matches() && x.cy() > h * top && x.cy() < h * bottom && x.cx() > w * left)
                out.add(x);
        return out;
    }

    /** "Attempts: 30" → 30, or -1 when not on the screen. */
    int numberAfter(String label) {
        Word l = line(label);
        if (l == null) return -1;
        java.util.regex.Matcher m = Pattern.compile("([0-9]+)").matcher(l.text.substring(Math.min(l.text.length(), label.length())));
        if (m.find()) return Integer.parseInt(m.group(1));
        // the number may be a separate line just right of / under the label
        for (Word x : lines)
            if (x != l && x.text.trim().matches("[0-9]+") && Math.abs(x.cy() - l.cy()) < l.r.height() * 2
                    && Math.abs(x.cx() - l.cx()) < l.r.width() * 2) return Integer.parseInt(x.text.trim());
        return -1;
    }

    /** "Power" numbers like 157.1M. */
    static double power(String s) {
        java.util.regex.Matcher m = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*([MmKkGg])").matcher(s);
        if (!m.find()) return -1;
        double v = Double.parseDouble(m.group(1));
        char u = Character.toUpperCase(m.group(2).charAt(0));
        return v * (u == 'G' ? 1e9 : u == 'M' ? 1e6 : 1e3);
    }

    /** Short summary for the log: each line with where it is, as % of the screen. */
    String dump() {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Word l : lines) {
            if (n++ > 60) { b.append(" …"); break; }
            b.append(" [").append(l.text.replace('\n', ' ')).append(" @")
                    .append(l.cx() * 100 / Math.max(1, w)).append(',').append(l.cy() * 100 / Math.max(1, h)).append(']');
        }
        return b.toString();
    }
}
