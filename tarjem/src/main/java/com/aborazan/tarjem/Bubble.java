package com.aborazan.tarjem;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.aborazan.tarjem.Ui.*;

/**
 * The 🌐 bubble. It shows up only while 1688 (or a chosen app) is open.
 * Tap → every Chinese text on the screen — including words written inside pictures —
 * gets its translation drawn right on top of it, in the same place and colours.
 * Tap again → the translations go away. Long-press → automatic mode on/off
 * (translates by itself after every scroll and every new page).
 */
public class Bubble extends AccessibilityService {
    private static Bubble instance;
    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams blp;
    private FrameLayout layer;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private TextRecognizer ocr;
    private Set<String> apps;
    private String app = "";
    /** Bumped every time the screen moves, so an old result is never drawn over a new screen. */
    private volatile int gen;
    private boolean busy, shown;
    private long lastShot;

    static boolean on() { return instance != null; }

    /** Settings changed in the app. */
    static void reload() {
        if (instance == null) return;
        instance.apps = Prefs.apps(instance);
        instance.paint();
    }

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        apps = Prefs.apps(this);
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent i) {
        hideAll();
        instance = null;
        if (ocr != null) try { ocr.close(); } catch (Exception ignored) {}
        return super.onUnbind(i);
    }

    @Override public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        int type = e.getEventType();

        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (!p.equals(app) || isCarousel(e)) return;
            if (busy || shown) clearLayer();
            if (Prefs.auto(this)) later(700);
            return;
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;

        if (Prefs.isTarget(this, apps, p)) {
            app = p;
            showBubble();
            clearLayer();
            if (Prefs.auto(this)) later(1100);
            return;
        }
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || isKeyboard(p)) return;
        app = "";
        hideAll();
    }

    /** Banners that slide sideways by themselves: don't wipe the translations for those. */
    private boolean isCarousel(AccessibilityEvent e) {
        if (e.getScrollDeltaY() != 0 || e.getScrollDeltaX() == 0) return false;
        AccessibilityNodeInfo s = e.getSource();
        if (s == null) return true;
        Rect r = new Rect();
        s.getBoundsInScreen(r);
        return r.height() < getResources().getDisplayMetrics().heightPixels * 0.4f;
    }

    private final Runnable autoRun = this::translateNow;

    /** Translate after the screen settles. */
    private void later(long ms) {
        h.removeCallbacks(autoRun);
        h.postDelayed(autoRun, ms);
    }

    private boolean isKeyboard(String p) {
        String l = p.toLowerCase();
        if (l.contains("inputmethod") || l.contains("keyboard") || l.contains("honeyboard") || l.contains("swiftkey")
                || l.contains("touchtype") || l.contains("gboard") || l.contains(".ime")) return true;
        try {
            String ime = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime != null && ime.startsWith(p + "/");
        } catch (Exception e) { return false; }
    }

    // ------------------------------------------------------------------ bubble

    private int px(float v) { return dp(this, v); }

    private void paint() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(busy ? PEACH : shown ? ORANGE : WHITE);
        g.setStroke(px(Prefs.auto(this) ? 4 : 2), Prefs.auto(this) ? OK : ORANGE);
        bubble.setBackground(g);
        bubble.setText(busy ? "⏳" : shown ? "✕" : "译");
        bubble.setTextColor(shown ? WHITE : ORANGE);
    }

    private void showBubble() {
        if (bubble != null || wm == null) return;
        bubble = new TextView(this);
        bubble.setTextSize(22);
        bubble.setTypeface(Typeface.DEFAULT_BOLD);
        bubble.setGravity(Gravity.CENTER);
        bubble.setElevation(px(6));
        blp = new WindowManager.LayoutParams(px(50), px(50), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        blp.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        blp.x = Prefs.p(this).getInt("bx", dm.widthPixels - px(62));
        blp.y = Prefs.p(this).getInt("by", dm.heightPixels / 2);
        final float[] d = new float[4];
        final boolean[] moved = {false};
        bubble.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    d[0] = ev.getRawX(); d[1] = ev.getRawY(); d[2] = blp.x; d[3] = blp.y; moved[0] = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - d[0], dy = ev.getRawY() - d[1];
                    if (Math.abs(dx) + Math.abs(dy) > px(8)) moved[0] = true;
                    if (moved[0]) {
                        blp.x = (int) (d[2] + dx); blp.y = (int) (d[3] + dy);
                        try { wm.updateViewLayout(bubble, blp); } catch (Exception ignored) {}
                    }
                    return moved[0];
                case MotionEvent.ACTION_UP:
                    if (moved[0]) Prefs.p(this).edit().putInt("bx", blp.x).putInt("by", blp.y).apply();
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> {
            h.removeCallbacks(autoRun);
            if (shown || busy) clearLayer(); else translateNow();
        });
        bubble.setOnLongClickListener(v -> {
            boolean a = !Prefs.auto(this);
            Prefs.p(this).edit().putBoolean("auto", a).apply();
            paint();
            toast(a ? "🟢 الترجمة التلقائية شغالة: تترجم لحالها بعد كل تمرير وكل صفحة"
                    : "الترجمة التلقائية طفت: اضغط الفقاعة كل ما تبي ترجمة");
            if (a && !shown) translateNow();
            return true;
        });
        try { wm.addView(bubble, blp); } catch (Exception e) { bubble = null; }
        paint();
    }

    private void hideAll() {
        h.removeCallbacks(autoRun);
        clearLayer();
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; }
    }

    private void clearLayer() {
        gen++;
        busy = false;
        shown = false;
        if (layer != null) { try { wm.removeView(layer); } catch (Exception ignored) {} layer = null; }
        paint();
    }

    // ------------------------------------------------------------------ the work

    /** One piece of Chinese on the screen. */
    static final class Item {
        final String text;
        final Rect r;
        final boolean fromPicture;
        String tr;
        int bg = 0xF7FFFFFF, fg = 0xFF222222;
        Item(String text, Rect r, boolean fromPicture) { this.text = text; this.r = r; this.fromPicture = fromPicture; }
    }

    private void translateNow() {
        if (bubble == null || app.isEmpty()) return;
        clearLayer();
        final int my = gen;
        busy = true;
        paint();
        final String lang = Prefs.lang(this);
        final boolean pictures = Prefs.images(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        final Rect skip = bubbleRect();
        // a short wait so the screenshot doesn't catch our own labels being removed
        h.postDelayed(() -> work.execute(() -> {
            List<Item> items = new ArrayList<>();
            try {
                items = fromScreenText();
                if (my != gen) return;
                Bitmap shot = pictures ? screenshot() : null;
                if (my != gen) return;
                if (shot != null) {
                    addFromPicture(shot, items, skip);
                    for (Item it : items) colours(shot, it);
                    shot.recycle();
                }
                if (my != gen) return;
                if (!items.isEmpty()) {
                    List<String> src = new ArrayList<>();
                    for (Item it : items) src.add(it.text);
                    Map<String, String> m = Tr.run(src, lang);
                    for (Item it : items) it.tr = m.get(it.text);
                }
            } catch (Throwable ignored) {}
            final List<Item> done = items;
            h.post(() -> { if (my == gen) draw(done); });
        }), 120);
    }

    private Rect bubbleRect() {
        if (bubble == null) return new Rect();
        int[] at = new int[2];
        bubble.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + bubble.getWidth(), at[1] + bubble.getHeight());
    }

    /** Chinese that the app gives as real text (titles, prices, buttons…): exact, no guessing. */
    private List<Item> fromScreenText() {
        List<Item> out = new ArrayList<>();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect screen = new Rect(0, 0, dm.widthPixels, dm.heightPixels);
        long screenArea = (long) dm.widthPixels * dm.heightPixels;
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && r.getPackageName().toString().equals(app)) roots.add(r);
            }
        } catch (Exception ignored) {}
        if (roots.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) roots.add(r);
        }
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>(roots);
        int seen = 0;
        while (!q.isEmpty() && seen < 4000) {
            AccessibilityNodeInfo n = q.poll();
            seen++;
            if (n == null) continue;
            if (!n.isVisibleToUser()) continue;
            int kids = n.getChildCount();
            for (int i = 0; i < kids; i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
            CharSequence t = n.getText();
            if (!Tr.hasChinese(t) && kids == 0) t = n.getContentDescription();
            if (!Tr.hasChinese(t)) continue;
            if (n.isEditable()) continue;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.width() < 4 || r.height() < 4 || !r.intersect(screen)) continue;
            if ((long) r.width() * r.height() > screenArea / 5) continue; // a whole card described in one go: leave it to the picture reader
            String s = t.toString().trim();
            boolean dup = false;
            for (Item o : out) if (o.text.equals(s) && Rect.intersects(o.r, r)) { dup = true; break; }
            if (!dup) out.add(new Item(s, r, false));
        }
        return out;
    }

    /** Screenshot of the screen (Android 11+). */
    private Bitmap screenshot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
        long wait = 1100 - (System.currentTimeMillis() - lastShot); // Android allows about one per second
        if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
        final Bitmap[] out = {null};
        final CountDownLatch done = new CountDownLatch(1);
        try {
            lastShot = System.currentTimeMillis();
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult s) {
                    try (HardwareBuffer hb = s.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, s.getColorSpace());
                        if (hw != null) { out[0] = hw.copy(Bitmap.Config.ARGB_8888, false); hw.recycle(); }
                    } catch (Exception ignored) {}
                    done.countDown();
                }
                @Override public void onFailure(int code) { done.countDown(); }
            });
            done.await(3, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
        return out[0];
    }

    /** Chinese written inside pictures (banners, product photos), read on the phone itself. */
    private void addFromPicture(Bitmap shot, List<Item> items, Rect skip) {
        try {
            if (ocr == null) ocr = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            Text res = Tasks.await(ocr.process(InputImage.fromBitmap(shot, 0)), 8, TimeUnit.SECONDS);
            int top = statusBar();
            List<Item> found = new ArrayList<>();
            for (Text.TextBlock b : res.getTextBlocks()) {
                for (Text.Line l : b.getLines()) {
                    String s = l.getText();
                    Rect r = l.getBoundingBox();
                    if (r == null || !Tr.hasChinese(s)) continue;
                    if (r.top < top || Rect.intersects(r, skip)) continue;
                    if (coveredBy(r, items)) continue; // already have it as real text
                    found.add(new Item(s.trim(), new Rect(r), true));
                }
            }
            items.addAll(found);
        } catch (Exception ignored) {}
    }

    private static boolean coveredBy(Rect r, List<Item> items) {
        long area = Math.max(1L, (long) r.width() * r.height());
        for (Item it : items) {
            Rect x = new Rect();
            if (x.setIntersect(r, it.r) && (long) x.width() * x.height() > area * 0.35) return true;
        }
        return false;
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : px(24);
    }

    /** Takes the background and the text colour from the screen itself, so the label blends in. */
    private static void colours(Bitmap b, Item it) {
        Rect r = new Rect(it.r);
        if (!r.intersect(0, 0, b.getWidth(), b.getHeight()) || r.width() < 2 || r.height() < 2) return;
        // background: the most common colour around the edge of the box
        int[] edge = new int[40];
        int n = 0;
        for (int i = 0; i < 10; i++) {
            int x = r.left + (r.width() - 1) * i / 9;
            int y = r.top + (r.height() - 1) * i / 9;
            edge[n++] = b.getPixel(x, Math.min(r.top + 1, r.bottom - 1));
            edge[n++] = b.getPixel(x, Math.max(r.bottom - 2, r.top));
            edge[n++] = b.getPixel(Math.min(r.left + 1, r.right - 1), y);
            edge[n++] = b.getPixel(Math.max(r.right - 2, r.left), y);
        }
        int bg = edge[0], best = -1;
        for (int i = 0; i < n; i++) {
            int votes = 0;
            for (int j = 0; j < n; j++) if (dist(edge[i], edge[j]) < 40) votes++;
            if (votes > best) { best = votes; bg = edge[i]; }
        }
        // text colour: the pixel inside the box that differs most from the background
        int fg = bg, far = 0;
        for (int gy = 1; gy < 8; gy++) {
            int y = r.top + r.height() * gy / 8;
            for (int gx = 1; gx < 24; gx++) {
                int x = r.left + r.width() * gx / 24;
                int c = b.getPixel(x, y);
                int d = dist(c, bg);
                if (d > far) { far = d; fg = c; }
            }
        }
        if (far < 90) fg = lum(bg) > 140 ? 0xFF1B1B1B : 0xFFFFFFFF;
        it.bg = 0xFF000000 | (bg & 0xFFFFFF);
        it.fg = 0xFF000000 | (fg & 0xFFFFFF);
    }

    private static int dist(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b)) + Math.abs(Color.blue(a) - Color.blue(b));
    }

    private static int lum(int c) { return (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000; }

    // ------------------------------------------------------------------ drawing

    private void draw(List<Item> items) {
        busy = false;
        int count = 0;
        for (Item it : items) if (it.tr != null && !it.tr.isEmpty()) count++;
        if (count == 0) {
            paint();
            if (items.isEmpty()) { if (!Prefs.auto(this)) toast("ما لقيت كلام صيني في الشاشة"); }
            else toast(Tr.lastProblem != null ? Tr.lastProblem : "ما قدرت أترجم، تأكد من النت");
            return;
        }
        layer = new FrameLayout(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        try { wm.addView(layer, lp); } catch (Exception e) { layer = null; paint(); return; }
        // keep the bubble above the labels
        if (bubble != null) { try { wm.removeView(bubble); wm.addView(bubble, blp); } catch (Exception ignored) {} }
        final FrameLayout l = layer;
        l.post(() -> {
            if (l != layer) return;
            int[] o = new int[2];
            l.getLocationOnScreen(o);
            for (Item it : items) if (it.tr != null && !it.tr.isEmpty()) l.addView(label(it), place(it, o));
        });
        shown = true;
        paint();
        if (Tr.lastProblem != null) toast(Tr.lastProblem);
    }

    private TextView label(Item it) {
        TextView t = new TextView(this);
        t.setText(it.tr);
        t.setTextColor(it.fg);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        t.setPadding(px(1), 0, px(1), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(it.bg);
        g.setCornerRadius(px(3));
        t.setBackground(g);
        float hSp = it.r.height() / getResources().getDisplayMetrics().scaledDensity;
        int max = (int) Math.max(9, Math.min(20, hSp * 0.72f));
        t.setAutoSizeTextTypeUniformWithConfiguration(7, max, 1, TypedValue.COMPLEX_UNIT_SP);
        if (lum(it.fg) < 100 && it.fromPicture) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Same place as the Chinese; a bit wider/taller only when the translation can't fit at all. */
    private FrameLayout.LayoutParams place(Item it, int[] origin) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = Math.max(it.r.width(), px(30));
        int hgt = Math.max(it.r.height(), px(13));
        TextPaint p = new TextPaint();
        p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 8, dm));
        float need = p.measureText(it.tr) + px(4);
        float line = p.getFontSpacing();
        int lines = Math.max(1, (int) (hgt / line));
        if (need > (float) w * lines) {
            int grow = Math.min(dm.widthPixels, (int) Math.min(w * 1.6f, need));
            int x0 = it.r.centerX() - grow / 2;
            x0 = Math.max(0, Math.min(dm.widthPixels - grow, x0));
            w = grow;
            int need2 = (int) Math.ceil(need / w);
            if (need2 > lines) hgt = (int) Math.min(hgt * 3f, need2 * line + px(2));
            FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(w, hgt);
            fl.leftMargin = x0 - origin[0];
            fl.topMargin = it.r.top - origin[1];
            return fl;
        }
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(w, hgt);
        fl.leftMargin = it.r.left - (w - it.r.width()) / 2 - origin[0];
        fl.topMargin = it.r.top - origin[1];
        return fl;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
