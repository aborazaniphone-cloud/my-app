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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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
 * gets its translation on a clear card right on top of it. Tap again → they go away.
 * Long-press → a list at the bottom with every Chinese line and its translation in big letters.
 * Automatic mode (in the settings) translates by itself after every scroll and every new page.
 */
public class Bubble extends AccessibilityService {
    private static Bubble instance;
    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams blp;
    private FrameLayout layer;
    private View panel;
    /** Why pictures couldn't be read (e.g. Google is still downloading the reader). */
    private volatile String pictureNote;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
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
        Ocr.close();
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

    private final Runnable autoRun = () -> translateNow(false);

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
        g.setColor(busy ? PEACH : (shown || panel != null) ? ORANGE : WHITE);
        g.setStroke(px(Prefs.auto(this) ? 4 : 2), Prefs.auto(this) ? OK : ORANGE);
        bubble.setBackground(g);
        boolean open = shown || panel != null;
        bubble.setText(busy ? "⏳" : open ? "✕" : "译");
        bubble.setTextColor(open ? WHITE : ORANGE);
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
            if (panel != null) closePanel();
            else if (shown || busy) clearLayer();
            else translateNow(false);
        });
        bubble.setOnLongClickListener(v -> {
            h.removeCallbacks(autoRun);
            closePanel();
            translateNow(true);
            return true;
        });
        try { wm.addView(bubble, blp); } catch (Exception e) { bubble = null; }
        paint();
    }

    private void hideAll() {
        h.removeCallbacks(autoRun);
        clearLayer();
        closePanel();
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
        Item(String text, Rect r, boolean fromPicture) { this.text = text; this.r = r; this.fromPicture = fromPicture; }
    }

    /** asList: show the list at the bottom instead of cards on the screen. */
    private void translateNow(boolean asList) {
        if (bubble == null || app.isEmpty()) return;
        pictureNote = null;
        clearLayer();
        final int my = gen;
        busy = true;
        paint();
        final String lang = Prefs.lang(this);
        final boolean pictures = Ocr.AVAILABLE && Prefs.images(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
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
            h.post(() -> { if (my == gen) { if (asList) showPanel(done); else draw(done); } });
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
            int top = statusBar();
            List<Item> found = new ArrayList<>();
            for (Ocr.Line l : Ocr.read(shot)) {
                String s = l.text;
                Rect r = l.r;
                if (r == null || !Tr.hasChinese(s)) continue;
                if (r.top < top || Rect.intersects(r, skip)) continue;
                if (coveredBy(r, items)) continue; // already have it as real text
                found.add(new Item(s.trim(), new Rect(r), true));
            }
            items.addAll(found);
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage()).toLowerCase();
            pictureNote = m.contains("download") || m.contains("waiting")
                    ? "قارئ الصور يتنزل من خدمات قوقل، الكلام اللي داخل الصور بيترجم بعد شوي"
                    : "ما قدرت أقرأ الكلام اللي داخل الصور";
        }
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

    // ------------------------------------------------------------------ drawing: on the screen

    private static final java.util.Comparator<Item> READING_ORDER = (a, b) ->
            Math.abs(a.r.top - b.r.top) > 12 ? Integer.compare(a.r.top, b.r.top) : Integer.compare(a.r.left, b.r.left);

    private List<Item> translated(List<Item> items) {
        List<Item> ok = new ArrayList<>();
        for (Item it : items) if (it.tr != null && !it.tr.isEmpty()) ok.add(it);
        java.util.Collections.sort(ok, READING_ORDER);
        return ok;
    }

    /** Says why nothing came out. Returns true if there is something to show. */
    private boolean explain(List<Item> items, List<Item> ok, boolean quietIfEmpty) {
        if (!ok.isEmpty()) return true;
        if (items.isEmpty()) { if (!quietIfEmpty) toast(pictureNote != null ? pictureNote : "ما لقيت كلام صيني في الشاشة"); }
        else toast(Tr.lastProblem != null ? Tr.lastProblem : "ما قدرت أترجم، تأكد من النت");
        return false;
    }

    private void draw(List<Item> items) {
        busy = false;
        List<Item> ok = translated(items);
        if (!explain(items, ok, Prefs.auto(this))) { paint(); return; }
        layer = new FrameLayout(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        try { wm.addView(layer, lp); } catch (Exception e) { layer = null; paint(); return; }
        raiseBubble();
        final FrameLayout l = layer;
        l.post(() -> {
            if (l != layer) return;
            int[] o = new int[2];
            l.getLocationOnScreen(o);
            int sw = getResources().getDisplayMetrics().widthPixels;
            List<Rect> placed = new ArrayList<>();
            for (Item it : ok) {
                TextView t = label(it);
                int maxW = Math.min(sw - px(8), Math.max(it.r.width(), (int) (sw * 0.48f)));
                t.setMaxWidth(maxW);
                t.setMinWidth(Math.min(it.r.width(), maxW));
                t.setMinHeight(Math.min(it.r.height(), px(44)));
                t.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int w = t.getMeasuredWidth(), hh = t.getMeasuredHeight();
                int x = Math.max(px(4), Math.min(sw - w - px(4), it.r.centerX() - w / 2));
                int y = hh <= it.r.height() ? it.r.top + (it.r.height() - hh) / 2 : it.r.top;
                Rect c = new Rect(x, y, x + w, y + hh);
                // don't sit on another translation: move down below it
                for (int tries = 0; tries < 8; tries++) {
                    Rect hit = null;
                    for (Rect p : placed) if (Rect.intersects(c, p)) { hit = p; break; }
                    if (hit == null) break;
                    c.offsetTo(c.left, hit.bottom + px(2));
                }
                placed.add(c);
                FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(w, hh);
                fl.leftMargin = c.left - o[0];
                fl.topMargin = c.top - o[1];
                l.addView(t, fl);
            }
        });
        shown = true;
        paint();
        if (Tr.lastProblem != null) toast(Tr.lastProblem);
        else if (pictureNote != null) toast(pictureNote);
    }

    /** A clear, readable card: never smaller than normal text. */
    private TextView label(Item it) {
        TextView t = new TextView(this);
        t.setText(it.tr);
        t.setTextColor(INK);
        float hSp = it.r.height() / getResources().getDisplayMetrics().scaledDensity;
        t.setTextSize(Math.max(13, Math.min(17, hSp * 0.8f)));
        t.setGravity(Gravity.CENTER);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        t.setMaxLines(3);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setLineSpacing(0, 1.05f);
        t.setPadding(px(6), px(3), px(6), px(3));
        GradientDrawable g = new GradientDrawable();
        g.setColor(WHITE);
        g.setCornerRadius(px(6));
        g.setStroke(px(1), 0x55FF6A00);
        t.setBackground(g);
        t.setElevation(px(3));
        return t;
    }

    private void raiseBubble() {
        if (bubble != null) { try { wm.removeView(bubble); wm.addView(bubble, blp); } catch (Exception ignored) {} }
    }

    // ------------------------------------------------------------------ drawing: the list

    private void showPanel(List<Item> items) {
        busy = false;
        List<Item> ok = translated(items);
        if (!explain(items, ok, false)) { paint(); return; }
        closePanel();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CREAM);
        float r = px(18);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(bg);
        box.setElevation(px(12));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(16), px(10), px(8), px(6));
        TextView title = tv(this, "译 الترجمة (" + ok.size() + ")", 17, ORANGE, true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView x = tv(this, "✕", 20, MUTED, true);
        x.setGravity(Gravity.CENTER);
        x.setOnClickListener(v -> closePanel());
        head.addView(x, new LinearLayout.LayoutParams(px(44), px(40)));
        box.addView(head);
        box.addView(tv(this, "اضغط أي ترجمة عشان تنسخها", 12, MUTED, false), padded());

        ScrollView sv = new ScrollView(this);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(px(10), px(6), px(10), px(16));
        for (Item it : ok) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setBackground(round(this, WHITE, 12));
            c.setPadding(px(12), px(8), px(12), px(10));
            TextView tr = tv(this, it.tr, 17, INK, true);
            tr.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            c.addView(tr);
            TextView zh = tv(this, it.text, 13, MUTED, false);
            zh.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            c.addView(zh);
            c.setOnClickListener(v -> {
                ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(android.content.ClipData.newPlainText("ترجمة", it.tr));
                toast("انسخت");
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = px(6);
            rows.addView(c, p);
        }
        sv.addView(rows);
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1,
                (int) (getResources().getDisplayMetrics().heightPixels * 0.55f),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM;
        try { wm.addView(box, lp); panel = box; } catch (Exception e) { panel = null; }
        raiseBubble();
        paint();
        if (Tr.lastProblem != null) toast(Tr.lastProblem);
        else if (pictureNote != null) toast(pictureNote);
    }

    private LinearLayout.LayoutParams padded() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMarginStart(px(16));
        return p;
    }

    private void closePanel() {
        if (panel != null) { try { wm.removeView(panel); } catch (Exception ignored) {} panel = null; }
        paint();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
