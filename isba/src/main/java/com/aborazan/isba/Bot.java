package com.aborazan.isba;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.aborazan.isba.Ui.*;

/**
 * The ☝ bubble. Shows in browsers and TradingView (or everywhere, if chosen).
 * Tap → menu: teach a new task, or play a taught one. While playing, tap → stop.
 * Teaching: a see-through layer catches each touch, saves it, then plays it on the page so the page answers as usual.
 */
public class Bot extends AccessibilityService {
    private static Bot instance;
    private WindowManager wm;
    private final Handler h = new Handler(Looper.getMainLooper());

    private TextView bubble, note;
    private WindowManager.LayoutParams blp;
    private View menu, dialog;

    // playing
    private final AtomicBoolean stop = new AtomicBoolean(false);
    private volatile Thread worker;

    // teaching
    private boolean teaching;
    private FrameLayout layer;
    private WindowManager.LayoutParams llp;
    private LinearLayout bar;
    private WindowManager.LayoutParams barLp;
    private TextView barCount;
    private JSONArray steps;
    private long lastEnd;
    private float lastX = -1, lastY = -1;
    private boolean replaying;

    static boolean on() { return instance != null; }

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        instance = this;
        if (Store.everywhere(this)) showBubble();
    }

    @Override
    public boolean onUnbind(Intent i) {
        stopRun();
        endTeach();
        hideAll();
        instance = null;
        return super.onUnbind(i);
    }

    @Override public void onInterrupt() {}

    /** The main screen changed a setting: show or hide the bubble now. */
    static void refresh() {
        Bot b = instance;
        if (b == null) return;
        b.h.post(() -> { if (Store.everywhere(b)) b.showBubble(); });
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        if (teaching || running()) return; // never vanish in the middle of work
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || isKeyboard(p)) return;
        if (Store.isTarget(this, p)) showBubble();
        else hideAll();
    }

    private boolean isKeyboard(String p) {
        String l = p.toLowerCase();
        if (l.contains("inputmethod") || l.contains("keyboard") || l.contains("honeyboard") || l.contains("swiftkey")
                || l.contains("touchtype") || l.contains("gboard") || l.contains(".ime") || l.contains("kika")) return true;
        try {
            String ime = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime != null && ime.startsWith(p + "/");
        } catch (Exception ex) { return false; }
    }

    private int px(float v) { return dp(this, v); }

    private boolean running() { return worker != null; }

    DisplayMetrics real() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    // ------------------------------------------------------------------ bubble

    private void paint() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(running() ? RED : TEAL);
        g.setStroke(px(3), GOLD);
        bubble.setBackground(g);
        bubble.setText(running() ? "■" : "☝");
    }

    private void showBubble() {
        if (bubble != null || wm == null || teaching) return;
        bubble = new TextView(this);
        bubble.setTextSize(22);
        bubble.setTextColor(WHITE);
        bubble.setTypeface(Typeface.DEFAULT_BOLD);
        bubble.setGravity(Gravity.CENTER);
        bubble.setElevation(px(6));
        blp = new WindowManager.LayoutParams(px(52), px(52), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        blp.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        blp.x = Store.p(this).getInt("bx", dm.widthPixels - px(64));
        blp.y = Store.p(this).getInt("by", dm.heightPixels / 3);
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
                        placeNote();
                    }
                    return moved[0];
                case MotionEvent.ACTION_UP:
                    if (moved[0]) Store.p(this).edit().putInt("bx", blp.x).putInt("by", blp.y).apply();
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> { if (running()) stopRun(); else if (menu != null) closeMenu(); else showMenu(); });
        paint();
        try { wm.addView(bubble, blp); } catch (Exception e) { bubble = null; }
    }

    /** A small line under the bubble saying what it is doing. */
    void say(String s) {
        h.post(() -> {
            if (bubble == null) return;
            if (s == null) { removeNote(); return; }
            if (note == null) {
                note = tv(this, "", 12, WHITE, true);
                note.setBackground(round(this, 0xCC1B1B1B, 10));
                note.setPadding(px(8), px(4), px(8), px(4));
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                try { wm.addView(note, lp); } catch (Exception e) { note = null; return; }
            }
            note.setText(s);
            placeNote();
        });
    }

    private void placeNote() {
        if (note == null || blp == null) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) note.getLayoutParams();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        lp.y = blp.y + px(56);
        lp.x = Math.max(0, Math.min(blp.x - px(60), dm.widthPixels - px(200)));
        try { wm.updateViewLayout(note, lp); } catch (Exception ignored) {}
    }

    private void removeNote() {
        if (note != null) try { wm.removeView(note); } catch (Exception ignored) {}
        note = null;
    }

    private void hideAll() {
        h.post(() -> {
            closeMenu();
            closeDialog();
            removeNote();
            if (bubble != null) try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        });
    }

    // ------------------------------------------------------------------ menu

    private void showMenu() {
        closeMenu();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(px(12), px(10), px(12), px(12));
        box.addView(button(this, "🔴 علّمني مهمة جديدة", RED, WHITE, v -> { closeMenu(); startTeach(); }), full(this, 44, 0));
        JSONArray all = Store.all(this);
        box.addView(tv(this, all.length() == 0 ? "\nما عندك مهمات للحين" : "\nشغّل مهمة", 13, INK, true));
        for (int i = 0; i < all.length(); i++) {
            JSONObject t = all.optJSONObject(i);
            if (t == null) continue;
            int rep = t.optInt("repeat", 1);
            String label = "▶ " + t.optString("name") + (rep == 0 ? "  (بلا توقف)" : rep > 1 ? "  (×" + rep + ")" : "");
            final int idx = i;
            box.addView(button(this, label, TEAL2, WHITE, v -> { closeMenu(); startRun(idx); }), full(this, 42, 6));
        }
        box.addView(button(this, "إغلاق", PALE, INK, v -> closeMenu()), full(this, 40, 10));

        ScrollView sv = new ScrollView(this);
        sv.setBackground(round(this, CREAM, 16));
        sv.setElevation(px(10));
        sv.addView(box);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int maxH = (int) (dm.heightPixels * 0.7f);
        int rows = 3 + all.length();
        int hgt = Math.min(maxH, px(60 + rows * 50));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(px(280), hgt, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        menu = sv;
        try { wm.addView(menu, lp); } catch (Exception e) { menu = null; }
    }

    private void closeMenu() {
        if (menu != null) try { wm.removeView(menu); } catch (Exception ignored) {}
        menu = null;
    }

    // ------------------------------------------------------------------ playing

    private void startRun(int idx) {
        if (running()) return;
        JSONObject task = Store.get(this, idx);
        if (task == null) return;
        stop.set(false);
        Player pl = new Player(this, stop);
        worker = new Thread(() -> {
            try {
                pl.play(task);
                say("✅ خلصت");
            } catch (Player.Stop s) {
                Journal.add(this, "⏹ " + (s.getMessage() == null ? "وقف" : s.getMessage()));
                say("⏹ " + (s.getMessage() == null ? "وقف" : s.getMessage()));
            } catch (Exception e) {
                Journal.add(this, "خطأ: " + e);
                say("صار خطأ، شوف السجل");
            } finally {
                worker = null;
                h.post(this::paint);
                h.postDelayed(() -> { if (!running()) removeNote(); }, 5000);
            }
        }, "isba");
        worker.start();
        paint();
        say("بدأت «" + task.optString("name") + "»");
    }

    private void stopRun() {
        stop.set(true);
        Thread t = worker;
        if (t != null) t.interrupt();
    }

    /** Asked from the play thread before a buy/sell/confirm button: waits for the user's answer. */
    boolean ask(String what) {
        final boolean[] ok = {false};
        CountDownLatch done = new CountDownLatch(1);
        h.post(() -> {
            closeDialog();
            LinearLayout box = dialogBox();
            box.addView(tv(this, "⚠️ الخطوة الجاية تضغط على:\n«" + what + "»\n\nهذا زر فيه شراء أو بيع أو تأكيد. أكمل؟", 15, INK, true));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(44), 1);
            bp.setMargins(px(4), px(12), px(4), 0);
            row.addView(button(this, "أكمل", GREEN, WHITE, v -> { ok[0] = true; closeDialog(); done.countDown(); }), bp);
            row.addView(button(this, "وقّف", RED, WHITE, v -> { closeDialog(); done.countDown(); }), bp);
            box.addView(row);
            showDialog(box, false);
        });
        try {
            while (!done.await(300, TimeUnit.MILLISECONDS)) if (stop.get()) { h.post(this::closeDialog); return false; }
        } catch (InterruptedException e) { h.post(this::closeDialog); return false; }
        return ok[0];
    }

    // ------------------------------------------------------------------ screen helpers (used by Player too)

    private static String label(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        if (t == null || t.toString().trim().isEmpty()) t = n.getContentDescription();
        return t == null ? "" : t.toString().trim().replaceAll("\\s+", " ");
    }

    private List<AccessibilityNodeInfo> roots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && (r.getPackageName() == null || !getPackageName().contentEquals(r.getPackageName()))) out.add(r);
            }
        } catch (Exception ignored) {}
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) out.add(r);
        }
        return out;
    }

    /** Walks every node of the app windows (capped, so a huge page can't freeze us). */
    private void walk(Visitor v) {
        int seen = 0;
        for (AccessibilityNodeInfo r : roots()) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(r);
            while (!q.isEmpty() && seen < 6000) {
                AccessibilityNodeInfo n = q.poll();
                seen++;
                v.visit(n);
                for (int i = 0; i < n.getChildCount(); i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) q.add(c);
                }
            }
        }
    }

    private interface Visitor { void visit(AccessibilityNodeInfo n); }

    /** The words on the smallest thing under (x, y), or "" if there is none. */
    String textAt(int x, int y) {
        final String[] best = {""};
        final long[] area = {Long.MAX_VALUE};
        Rect b = new Rect();
        walk(n -> {
            if (!n.isVisibleToUser()) return;
            n.getBoundsInScreen(b);
            if (!b.contains(x, y)) return;
            String l = label(n);
            if (l.isEmpty() || l.length() > 40) return;
            long a = (long) b.width() * b.height();
            if (a > 0 && a < area[0]) { area[0] = a; best[0] = l; }
        });
        return best[0];
    }

    /** Center of the thing with exactly these words, nearest to (nx, ny); null if not on screen. */
    int[] find(String text, int nx, int ny) {
        final int[] best = {0, 0};
        final double[] dist = {Double.MAX_VALUE};
        final boolean[] hit = {false};
        String want = text.trim().toLowerCase();
        DisplayMetrics dm = real();
        Rect b = new Rect();
        walk(n -> {
            if (!n.isVisibleToUser()) return;
            if (!label(n).toLowerCase().equals(want)) return;
            n.getBoundsInScreen(b);
            int cx = b.centerX(), cy = b.centerY();
            if (cx < 0 || cy < 0 || cx >= dm.widthPixels || cy >= dm.heightPixels) return;
            double d = Math.hypot(cx - nx, cy - ny);
            if (d < dist[0]) { dist[0] = d; best[0] = cx; best[1] = cy; hit[0] = true; }
        });
        return hit[0] ? best : null;
    }

    /** True if these words show anywhere on the screen. */
    boolean has(String text) {
        String want = text.trim().toLowerCase();
        final boolean[] hit = {false};
        walk(n -> { if (!hit[0] && n.isVisibleToUser() && label(n).toLowerCase().contains(want)) hit[0] = true; });
        return hit[0];
    }

    /** Writes into the box with the cursor (or the box nearest the last tap). */
    boolean type(String text, boolean enter, float nearX, float nearY) {
        AccessibilityNodeInfo box = null;
        for (AccessibilityNodeInfo r : roots()) {
            AccessibilityNodeInfo f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (f != null && f.isEditable()) { box = f; break; }
        }
        if (box == null && nearX >= 0) {
            final AccessibilityNodeInfo[] best = {null};
            final double[] dist = {Double.MAX_VALUE};
            Rect b = new Rect();
            walk(n -> {
                if (!n.isEditable() || !n.isVisibleToUser()) return;
                n.getBoundsInScreen(b);
                double d = b.contains((int) nearX, (int) nearY) ? 0 : Math.hypot(b.centerX() - nearX, b.centerY() - nearY);
                if (d < dist[0]) { dist[0] = d; best[0] = n; }
            });
            box = best[0];
        }
        if (box == null) return false;
        Bundle a = new Bundle();
        a.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, a);
        if (ok && enter) {
            SystemClock.sleep(150);
            box.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        }
        return ok;
    }

    /** Plays a touch and waits until it is done. Call it off the main thread. */
    boolean touch(GestureDescription g) {
        final boolean[] ok = {false};
        CountDownLatch done = new CountDownLatch(1);
        h.post(() -> {
            boolean sent = dispatchGesture(g, new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription d) { ok[0] = true; done.countDown(); }
                @Override public void onCancelled(GestureDescription d) { done.countDown(); }
            }, null);
            if (!sent) done.countDown();
        });
        try { done.await(65, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return ok[0];
    }

    /** Builds a touch from saved strokes; points are fractions of the screen. dx/dy shift it (pixels). */
    GestureDescription build(JSONArray strokes, int dx, int dy) {
        DisplayMetrics dm = real();
        GestureDescription.Builder gb = new GestureDescription.Builder();
        int max = Math.min(strokes.length(), GestureDescription.getMaxStrokeCount());
        for (int i = 0; i < max; i++) {
            JSONObject s = strokes.optJSONObject(i);
            JSONArray pts = s.optJSONArray("pts");
            if (pts == null || pts.length() < 2) continue;
            Path p = new Path();
            for (int k = 0; k + 1 < pts.length(); k += 2) {
                float x = clamp((float) pts.optDouble(k) * dm.widthPixels + dx, dm.widthPixels);
                float y = clamp((float) pts.optDouble(k + 1) * dm.heightPixels + dy, dm.heightPixels);
                if (k == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            long start = Math.max(0, Math.min(s.optLong("start"), 50_000));
            long dur = Math.max(1, Math.min(s.optLong("dur", 50), 59_000 - start));
            gb.addStroke(new GestureDescription.StrokeDescription(p, start, dur));
        }
        return gb.build();
    }

    private static float clamp(float v, int size) { return Math.max(0, Math.min(v, size - 1)); }

    void back() { performGlobalAction(GLOBAL_ACTION_BACK); }

    // ------------------------------------------------------------------ teaching

    private void startTeach() {
        if (teaching || running()) return;
        teaching = true;
        steps = new JSONArray();
        lastEnd = SystemClock.uptimeMillis();
        lastX = lastY = -1;
        removeNote();
        if (bubble != null) try { wm.removeView(bubble); } catch (Exception ignored) {}
        bubble = null;

        layer = new FrameLayout(this);
        layer.setBackgroundColor(0x14FF0000);
        layer.setOnTouchListener(new Recorder());
        llp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        try { wm.addView(layer, llp); } catch (Exception e) { layer = null; teaching = false; showBubble(); return; }

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(round(this, 0xEE1B1B1B, 14));
        bar.setPadding(px(6), px(4), px(6), px(4));
        bar.setElevation(px(8));
        barCount = tv(this, "● 0", 13, 0xFFFF6B6B, true);
        barCount.setPadding(px(6), 0, px(6), 0);
        bar.addView(barCount);
        barBtn("⌨", v -> askType());
        barBtn("⏱", v -> askWait());
        barBtn("👀", v -> askWaitText());
        barBtn("↩", v -> addBack());
        barBtn("⇅", v -> flipBar());
        barBtn("✓", v -> askSave());
        barBtn("✕", v -> askCancel());
        barLp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        barLp.gravity = (Store.p(this).getBoolean("bar_bottom", false) ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL;
        barLp.y = px(28);
        try { wm.addView(bar, barLp); } catch (Exception ignored) {}
        Toast.makeText(this, "🔴 أسجّل: سوّ الخطوات عادي. ⌨ للكتابة، ✓ للحفظ", Toast.LENGTH_LONG).show();
    }

    private void barBtn(String t, View.OnClickListener l) {
        TextView b = tv(this, t, 18, WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(this, 0x33FFFFFF, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(42), px(40));
        p.setMargins(px(3), 0, px(3), 0);
        b.setOnClickListener(l);
        bar.addView(b, p);
    }

    private void flipBar() {
        boolean bottom = !Store.p(this).getBoolean("bar_bottom", false);
        Store.p(this).edit().putBoolean("bar_bottom", bottom).apply();
        barLp.gravity = (bottom ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL;
        try { wm.updateViewLayout(bar, barLp); } catch (Exception ignored) {}
    }

    private void count() {
        if (barCount != null) barCount.setText("● " + steps.length());
    }

    /** Lets touches go through the layer (for playing a touch, or while a box with a keyboard is open). */
    private void passThrough(boolean through) {
        if (layer == null) return;
        if (through) llp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else llp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { wm.updateViewLayout(layer, llp); } catch (Exception ignored) {}
    }

    private long gap() {
        long g = SystemClock.uptimeMillis() - lastEnd;
        return Math.max(300, Math.min(g, 10_000));
    }

    private void addStep(JSONObject s) {
        steps.put(s);
        count();
        Journal.add(this, "تعليم: " + Store.describe(s));
    }

    /** Catches one touch (one or more fingers), saves it, then plays it on the page underneath. */
    private class Recorder implements View.OnTouchListener {
        private long t0, downAt;
        private final Map<Integer, List<float[]>> paths = new HashMap<>();
        private final Map<Integer, long[]> times = new HashMap<>(); // {start, end}
        private final List<Integer> order = new ArrayList<>();

        @Override
        public boolean onTouch(View v, MotionEvent ev) {
            if (replaying) return true;
            int a = ev.getActionMasked();
            long now = SystemClock.uptimeMillis();
            switch (a) {
                case MotionEvent.ACTION_DOWN:
                    paths.clear(); times.clear(); order.clear();
                    t0 = now;
                    downAt = now;
                    begin(ev, ev.getActionIndex(), now);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    begin(ev, ev.getActionIndex(), now);
                    break;
                case MotionEvent.ACTION_MOVE:
                    for (int i = 0; i < ev.getPointerCount(); i++) {
                        List<float[]> l = paths.get(ev.getPointerId(i));
                        if (l == null) continue;
                        float x = rawX(ev, i), y = rawY(ev, i);
                        float[] last = l.get(l.size() - 1);
                        if (Math.hypot(x - last[0], y - last[1]) >= px(3) && l.size() < 400) l.add(new float[]{x, y});
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP: {
                    long[] t = times.get(ev.getPointerId(ev.getActionIndex()));
                    if (t != null) t[1] = now;
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    long[] t = times.get(ev.getPointerId(ev.getActionIndex()));
                    if (t != null) t[1] = now;
                    finish(now);
                    break;
                }
                case MotionEvent.ACTION_CANCEL:
                    paths.clear(); times.clear(); order.clear();
                    break;
            }
            return true;
        }

        private void begin(MotionEvent ev, int i, long now) {
            int id = ev.getPointerId(i);
            if (paths.containsKey(id) || paths.size() >= 2) return; // one or two fingers
            List<float[]> l = new ArrayList<>();
            l.add(new float[]{rawX(ev, i), rawY(ev, i)});
            paths.put(id, l);
            times.put(id, new long[]{now, 0});
            order.add(id);
        }

        private float rawX(MotionEvent ev, int i) { return ev.getRawX(i); }
        private float rawY(MotionEvent ev, int i) { return ev.getRawY(i); }

        private void finish(long now) {
            if (order.isEmpty()) return;
            DisplayMetrics dm = real();
            try {
                JSONArray strokes = new JSONArray();
                boolean tap = false;
                float fx = 0, fy = 0;
                for (int id : order) {
                    List<float[]> l = paths.get(id);
                    long[] t = times.get(id);
                    if (l == null || t == null) continue;
                    long end = t[1] == 0 ? now : t[1];
                    JSONArray pts = new JSONArray();
                    for (float[] p : l) { pts.put(p[0] / dm.widthPixels); pts.put(p[1] / dm.heightPixels); }
                    if (l.size() == 1) { pts.put(l.get(0)[0] / dm.widthPixels); pts.put(l.get(0)[1] / dm.heightPixels); }
                    JSONObject s = new JSONObject();
                    s.put("start", t[0] - t0);
                    s.put("dur", Math.max(40, end - t[0]));
                    s.put("pts", pts);
                    strokes.put(s);
                    if (order.size() == 1) {
                        float[] first = l.get(0), last = l.get(l.size() - 1);
                        tap = Math.hypot(last[0] - first[0], last[1] - first[1]) < px(12);
                        fx = first[0]; fy = first[1];
                    }
                }
                if (strokes.length() == 0) return;
                JSONObject step = new JSONObject();
                step.put("t", "g");
                step.put("gap", Math.max(300, Math.min(downAt - lastEnd, 10_000)));
                step.put("strokes", strokes);
                if (tap) {
                    String txt = textAt((int) fx, (int) fy);
                    if (!txt.isEmpty()) {
                        step.put("text", txt);
                        step.put("tx", fx / dm.widthPixels);
                        step.put("ty", fy / dm.heightPixels);
                    }
                    lastX = fx; lastY = fy;
                }
                addStep(step);
                // now do it for real on the page
                replaying = true;
                passThrough(true);
                GestureDescription g = build(strokes, 0, 0);
                h.postDelayed(() -> {
                    boolean sent = dispatchGesture(g, new GestureResultCallback() {
                        @Override public void onCompleted(GestureDescription d) { after(); }
                        @Override public void onCancelled(GestureDescription d) { after(); }
                    }, null);
                    if (!sent) after();
                }, 30);
            } catch (Exception e) {
                Journal.add(Bot.this, "خطأ في التسجيل: " + e);
            } finally {
                paths.clear(); times.clear(); order.clear();
            }
        }

        private void after() {
            h.postDelayed(() -> {
                replaying = false;
                lastEnd = SystemClock.uptimeMillis();
                if (layer != null && dialog == null) passThrough(false);
            }, 60);
        }
    }

    private void askType() {
        passThrough(true);
        LinearLayout box = dialogBox();
        box.addView(tv(this, "⌨ وش أكتب في الخانة اللي فيها المؤشر؟\n(اضغط على الخانة قبلها عشان تتحدد)", 14, INK, true));
        EditText e = input(this, "", "مثلاً XAUUSD", false);
        box.addView(e, full(this, 48, 8));
        CheckBox enter = new CheckBox(this);
        enter.setText("واضغط Enter بعدها");
        enter.setChecked(true);
        box.addView(enter);
        box.addView(okCancel("اكتب", () -> {
            String t = e.getText().toString();
            if (t.isEmpty()) return;
            long g = gap();
            boolean en = enter.isChecked();
            closeDialog();
            new Thread(() -> {
                SystemClock.sleep(250);
                boolean ok = type(t, en, lastX, lastY);
                h.post(() -> {
                    if (!ok) { Toast.makeText(this, "ما لقيت خانة كتابة، اضغط على الخانة أول", Toast.LENGTH_LONG).show(); return; }
                    try {
                        JSONObject s = new JSONObject().put("t", "type").put("gap", g).put("text", t).put("enter", en);
                        addStep(s);
                    } catch (Exception ignored) {}
                    lastEnd = SystemClock.uptimeMillis();
                });
            }).start();
        }));
        showDialog(box, true);
        e.requestFocus();
        h.postDelayed(() -> {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(e, 0);
        }, 200);
    }

    private void askWait() {
        passThrough(true);
        LinearLayout box = dialogBox();
        box.addView(tv(this, "⏱ كم ينتظر هنا؟", 15, INK, true));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int[] secs = {1, 2, 3, 5, 10, 30};
        for (int s : secs) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(42), 1);
            bp.setMargins(px(2), px(10), px(2), 0);
            row.addView(button(this, s + "ث", TEAL2, WHITE, v -> {
                try { addStep(new JSONObject().put("t", "wait").put("ms", s * 1000L)); } catch (Exception ignored) {}
                closeDialog();
                lastEnd = SystemClock.uptimeMillis();
            }), bp);
        }
        box.addView(row);
        box.addView(button(this, "إلغاء", PALE, INK, v -> closeDialog()), full(this, 40, 10));
        showDialog(box, false);
    }

    private void askWaitText() {
        passThrough(true);
        LinearLayout box = dialogBox();
        box.addView(tv(this, "👀 ينتظر لين تطلع هالكلمة على الشاشة (لين 30 ثانية). إذا ما طلعت يوقف.", 14, INK, true));
        EditText e = input(this, "", "مثلاً Indicators", false);
        box.addView(e, full(this, 48, 8));
        box.addView(okCancel("أضف", () -> {
            String t = e.getText().toString().trim();
            if (t.isEmpty()) return;
            try { addStep(new JSONObject().put("t", "waitText").put("text", t).put("max", 30_000)); } catch (Exception ignored) {}
            closeDialog();
            lastEnd = SystemClock.uptimeMillis();
        }));
        showDialog(box, true);
        e.requestFocus();
    }

    private void addBack() {
        try { addStep(new JSONObject().put("t", "back").put("gap", gap())); } catch (Exception ignored) {}
        back();
        lastEnd = SystemClock.uptimeMillis();
    }

    private void askSave() {
        if (steps.length() == 0) { Toast.makeText(this, "ما سجّلت أي خطوة", Toast.LENGTH_SHORT).show(); return; }
        passThrough(true);
        LinearLayout box = dialogBox();
        box.addView(tv(this, "✓ سمّ المهمة (" + steps.length() + " خطوات)", 15, INK, true));
        EditText e = input(this, "", "مثلاً شارت الذهب ٤ ساعات", false);
        box.addView(e, full(this, 48, 8));
        box.addView(okCancel("حفظ", () -> {
            String n = e.getText().toString().trim();
            if (n.isEmpty()) n = "مهمة " + (Store.all(this).length() + 1);
            try {
                Store.add(this, new JSONObject().put("name", n).put("repeat", 1).put("steps", steps));
                Journal.add(this, "💾 حفظت مهمة «" + n + "» (" + steps.length() + " خطوات)");
                Toast.makeText(this, "✅ حفظت «" + n + "»", Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
            closeDialog();
            endTeach();
        }));
        showDialog(box, true);
        e.requestFocus();
    }

    private void askCancel() {
        if (steps.length() == 0) { endTeach(); return; }
        passThrough(true);
        LinearLayout box = dialogBox();
        box.addView(tv(this, "تلغي التسجيل؟ بتضيع " + steps.length() + " خطوات.", 15, INK, true));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(44), 1);
        bp.setMargins(px(4), px(12), px(4), 0);
        row.addView(button(this, "ألغِ", RED, WHITE, v -> { closeDialog(); endTeach(); }), bp);
        row.addView(button(this, "كمّل التسجيل", PALE, INK, v -> closeDialog()), bp);
        box.addView(row);
        showDialog(box, false);
    }

    private void endTeach() {
        teaching = false;
        replaying = false;
        if (layer != null) try { wm.removeView(layer); } catch (Exception ignored) {}
        if (bar != null) try { wm.removeView(bar); } catch (Exception ignored) {}
        layer = null; bar = null; barCount = null;
        h.post(this::showBubble);
    }

    // ------------------------------------------------------------------ small boxes

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 16));
        box.setPadding(px(14), px(12), px(14), px(14));
        box.setElevation(px(10));
        return box;
    }

    private LinearLayout okCancel(String ok, Runnable onOk) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(44), 1);
        bp.setMargins(px(4), px(12), px(4), 0);
        row.addView(button(this, ok, GREEN, WHITE, v -> onOk.run()), bp);
        row.addView(button(this, "إلغاء", PALE, INK, v -> closeDialog()), bp);
        return row;
    }

    /** keyboard = the box has a text field, so it must take focus. */
    private void showDialog(View box, boolean keyboard) {
        closeDialog();
        int flags = keyboard ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(px(300), -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        if (keyboard) lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        dialog = box;
        try { wm.addView(dialog, lp); } catch (Exception e) { dialog = null; }
    }

    private void closeDialog() {
        if (dialog != null) try { wm.removeView(dialog); } catch (Exception ignored) {}
        dialog = null;
        if (layer != null && !replaying) passThrough(false);
    }
}
