package com.aborazan.jundi;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.aborazan.jundi.Ui.*;

/**
 * The ⚔ bubble. Shows only while Last War is open.
 * Tap → runs the daily jobs one after another; tap again → stops at once.
 * Long-press → menu: teach a place (next tap on the screen is remembered), or run a single job.
 */
public class Bot extends AccessibilityService {
    private static Bot instance;
    private WindowManager wm;
    private TextView bubble, note;
    private WindowManager.LayoutParams blp;
    private View menu, teachLayer;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stop = new AtomicBoolean(false);
    private volatile Thread worker;

    static boolean on() { return instance != null; }

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent i) {
        stopWatch();
        stopRun();
        hideAll();
        instance = null;
        Screen.close();
        return super.onUnbind(i);
    }

    @Override public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        if (Prefs.isGame(p)) { inGame = true; showBubble(); startWatch(); return; }
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || isKeyboard(p)) return;
        // left the game: stop and hide
        inGame = false;
        stopRun();
        hideAll();
    }

    /** The keyboard opening over the game is not leaving the game. */
    private boolean isKeyboard(String p) {
        String l = p.toLowerCase();
        if (l.contains("inputmethod") || l.contains("keyboard") || l.contains("honeyboard") || l.contains("swiftkey")
                || l.contains("touchtype") || l.contains("gboard") || l.contains(".ime") || l.contains("kika")) return true;
        try {
            String ime = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime != null && ime.startsWith(p + "/");
        } catch (Exception e) { return false; }
    }

    private int px(float v) { return dp(this, v); }

    private boolean running() { return worker != null; }

    // ------------------------------------------------------------------ bubble

    private void paint() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(running() ? RED : GREEN);
        g.setStroke(px(3), GOLD);
        bubble.setBackground(g);
        bubble.setText(running() ? "■" : "⚔");
    }

    private void showBubble() {
        if (bubble != null || wm == null) return;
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
        blp.x = Prefs.p(this).getInt("bx", dm.widthPixels - px(64));
        blp.y = Prefs.p(this).getInt("by", dm.heightPixels / 3);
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
                    if (moved[0]) Prefs.p(this).edit().putInt("bx", blp.x).putInt("by", blp.y).apply();
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> { if (running()) stopRun(); else startRun(null); });
        bubble.setOnLongClickListener(v -> { if (!running()) showMenu(); return true; });
        paint();
        try { wm.addView(bubble, blp); } catch (Exception e) { bubble = null; }
    }

    /** A small line next to the bubble saying what it is doing. */
    private void say(String s) {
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
        lp.x = Math.max(0, Math.min(blp.x - px(40), dm.widthPixels - px(160)));
        try { wm.updateViewLayout(note, lp); } catch (Exception ignored) {}
    }

    private void removeNote() {
        if (note != null) try { wm.removeView(note); } catch (Exception ignored) {}
        note = null;
    }

    private void hideAll() {
        h.post(() -> {
            closeMenu();
            closeTeach();
            removeNote();
            if (bubble != null) try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        });
    }

    // ------------------------------------------------------------------ run

    /** job == null → all jobs that are on; else just that one. */
    private void startRun(String job) {
        if (running()) return;
        stop.set(false);
        Runner r = new Runner(this, stop, this::say);
        worker = new Thread(() -> {
            try {
                if (job == null) r.runAll();
                else if (job.equals("groupmsg")) r.groupMessage();
                else if (job.equals("digmsg")) r.diggerMessage();
                else {
                    Journal.add(this, "===== تشغيل مهمة وحدة: " + job + " =====");
                    runOne(r, job);
                }
                say("✅ خلصت");
            } catch (Runner.Stop s) {
                Journal.add(this, "⏹ وقفته من الفقاعة");
                say("⏹ وقف");
            } catch (Exception e) {
                Journal.add(this, "خطأ: " + e);
                say("صار خطأ، شوف السجل");
            } finally {
                worker = null;
                h.post(this::paint);
                h.postDelayed(() -> { if (!running()) removeNote(); }, 4000);
            }
        }, "jundi");
        worker.start();
        paint();
        say("بدأت…");
    }

    /** Runs one job by switching the others off just for this run. */
    private void runOne(Runner r, String job) {
        boolean[] was = new boolean[Prefs.JOBS.length];
        for (int i = 0; i < Prefs.JOBS.length; i++) {
            was[i] = Prefs.job(this, Prefs.JOBS[i]);
            Prefs.setJob(this, Prefs.JOBS[i], Prefs.JOBS[i].equals(job));
        }
        try { r.runAll(); }
        finally { for (int i = 0; i < Prefs.JOBS.length; i++) Prefs.setJob(this, Prefs.JOBS[i], was[i]); }
    }

    // ------------------------------------------------------------------ digger watch

    private volatile Thread watcher;
    private volatile boolean inGame;

    private void toggleWatch() {
        boolean on = !Prefs.watch(this);
        if (on && !Shape.taught(this, "digger")) {
            Toast.makeText(this, "علّمني أيقونة الحفار أول", Toast.LENGTH_SHORT).show();
            return;
        }
        Prefs.setWatch(this, on);
        Journal.add(this, on ? "👁 شغّلت مراقبة الحفار" : "👁 طفيت مراقبة الحفار");
        say(on ? "👁 أراقب الحفار" : "👁 طفيت المراقبة");
        h.postDelayed(() -> { if (!running()) removeNote(); }, 2500);
        if (on) startWatch(); else stopWatch();
    }

    /** Every 5 s, while in the game and no job is running: is the digger icon in its spot? */
    private void startWatch() {
        if (watcher != null || !Prefs.watch(this) || !Shape.taught(this, "digger")) return;
        watcher = new Thread(() -> {
            while (watcher == Thread.currentThread() && Prefs.watch(this)) {
                try { Thread.sleep(5000); } catch (InterruptedException e) { break; }
                if (!inGame || running() || menu != null || teachLayer != null) continue;
                long last = Prefs.p(this).getLong("dig_last", 0);
                if (System.currentTimeMillis() - last < Prefs.DIG_GAP_MS) continue;
                Bitmap b = grab();
                if (b == null) continue;
                Shape.Hit hit;
                try { hit = Shape.findNear(this, "digger", b, 0.12f, 0.08f); } finally { b.recycle(); }
                if (hit == null || hit.score < 0.85) continue; // the NEW! bubble looks alike around the edge
                Journal.add(this, "🚜 شفت أيقونة الحفار (تطابق " + Math.round(hit.score * 100) + "%)");
                Prefs.p(this).edit().putLong("dig_last", System.currentTimeMillis()).apply();
                h.post(() -> startRun("digmsg"));
            }
        }, "jundi-watch");
        watcher.start();
    }

    private void stopWatch() {
        Thread t = watcher;
        watcher = null;
        if (t != null) t.interrupt();
    }

    private void stopRun() {
        stop.set(true);
        Thread t = worker;
        if (t != null) t.interrupt();
    }

    // ------------------------------------------------------------------ long-press menu

    private void showMenu() {
        closeMenu();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 16));
        box.setPadding(px(12), px(10), px(12), px(12));
        box.setElevation(px(10));
        box.addView(tv(this, "علّمني المكان (اضغط عليه في اللعبة بعدها)", 13, INK, true));
        for (int i = 0; i < Prefs.PLACES.length; i++) {
            String k = Prefs.PLACES[i];
            String label = (Prefs.taught(this, k) ? "✅ " : "📍 ") + Prefs.PLACE_NAMES[i];
            box.addView(button(this, label, WHITE, INK, v -> { closeMenu(); teach(k); }), full(this, 40, 6));
        }
        String shapeLabel = (Shape.taught(this, "arena") ? "✅ " : "🎯 ") + "علّمني شكل الحلبة";
        box.addView(button(this, shapeLabel, WHITE, INK, v -> { closeMenu(); teach("shape:arena"); }), full(this, 40, 6));
        box.addView(tv(this, "\nشغّل مهمة وحدة", 13, INK, true));
        for (int i = 0; i < Prefs.JOBS.length; i++) {
            String k = Prefs.JOBS[i];
            box.addView(button(this, "▶ " + Prefs.JOB_NAMES[i], GREEN2, WHITE, v -> { closeMenu(); startRun(k); }), full(this, 40, 6));
        }
        box.addView(tv(this, "\nرسالة نصية", 13, INK, true));
        box.addView(button(this, "💬 رسالة القروب", GOLD, INK, v -> { closeMenu(); startRun("groupmsg"); }), full(this, 40, 6));
        box.addView(tv(this, "\n🚜 الحفار", 13, INK, true));
        box.addView(button(this, (Shape.taught(this, "digger") ? "✅ " : "🎯 ") + "علّمني أيقونة الحفار", WHITE, INK,
                v -> { closeMenu(); teach("one:digger"); }), full(this, 40, 6));
        box.addView(button(this, (Shape.taught(this, "diggroup") ? "✅ " : "🎯 ") + "علّمني صورة قروب الحفار", WHITE, INK,
                v -> { closeMenu(); teach("one:diggroup"); }), full(this, 40, 6));
        boolean w = Prefs.watch(this);
        box.addView(button(this, w ? "👁 مراقبة الحفار: شغالة (اضغط للإيقاف)" : "👁 مراقبة الحفار: طافية (اضغط للتشغيل)",
                w ? GREEN : PALE, w ? WHITE : INK, v -> { closeMenu(); toggleWatch(); }), full(this, 40, 6));
        box.addView(button(this, "إغلاق", PALE, INK, v -> closeMenu()), full(this, 40, 10));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(px(260), -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        menu = box;
        try { wm.addView(menu, lp); } catch (Exception e) { menu = null; }
    }

    private void closeMenu() {
        if (menu != null) try { wm.removeView(menu); } catch (Exception ignored) {}
        menu = null;
    }

    /** A see-through layer over the whole screen: the next tap on it is saved as the place. */
    private void teach(String k) {
        closeTeach();
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(0x33000000);
        boolean shape = k.startsWith("shape:");
        boolean vsPic = k.startsWith("vspic:");
        boolean one = k.startsWith("one:");
        String name = shape ? "نص مبنى الحلبة (1 من 2)" : vsPic ? "صورة VS اللي فوق المبنى (2 من 2)"
                : k.equals("one:digger") ? "أيقونة الحفار (فوق شريط الشات)"
                : k.equals("one:diggroup") ? "صورة قروب «حفار و عطل» في قائمة Private" : Prefs.placeName(k);
        TextView t = tv(this, "اضغط على " + name + " في اللعبة\n(اضغط هنا بالنص للإلغاء ✕)", 16, WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(this, 0xCC1B1B1B, 14));
        t.setPadding(px(14), px(10), px(14), px(10));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        layer.addView(t, tp);
        t.setOnClickListener(v -> closeTeach());
        layer.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() != MotionEvent.ACTION_UP) return true;
            if (shape) {
                int x = (int) ev.getRawX(), y = (int) ev.getRawY();
                closeTeach();
                learnShape(k.substring(6), x, y);
                // then the second tap: the VS picture
                h.postDelayed(() -> teach("vspic:" + x + "," + y), 1400);
                return true;
            }
            if (one) {
                int x = (int) ev.getRawX(), y = (int) ev.getRawY();
                closeTeach();
                String key = k.substring(4);
                learnShape(key, x, y, key.equals("digger") ? 0.09f : 0.13f,
                        key.equals("digger") ? "أيقونة الحفار" : "صورة قروب الحفار", null);
                return true;
            }
            if (vsPic) {
                String[] b = k.substring(6).split(",");
                int dx = (int) ev.getRawX() - Integer.parseInt(b[0]), dy = (int) ev.getRawY() - Integer.parseInt(b[1]);
                Prefs.p(this).edit().putInt("vs_dx", dx).putInt("vs_dy", dy).apply();
                Journal.add(this, "🎯 تعلمت مكان صورة VS: بُعدها عن المبنى (" + dx + "," + dy + ")");
                closeTeach();
                Toast.makeText(this, "✅ حفظت مكان صورة VS", Toast.LENGTH_SHORT).show();
                return true;
            }
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            Prefs.setPlace(this, k, ev.getRawX() / dm.widthPixels, ev.getRawY() / dm.heightPixels);
            Journal.add(this, "📍 تعلمت مكان " + Prefs.placeName(k) + " (" + (int) ev.getRawX() + "," + (int) ev.getRawY() + ")");
            closeTeach();
            Toast.makeText(this, "✅ حفظت مكان " + Prefs.placeName(k), Toast.LENGTH_SHORT).show();
            return true;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        teachLayer = layer;
        try { wm.addView(teachLayer, lp); } catch (Exception e) { teachLayer = null; }
    }

    /** After the dark layer is gone, takes a clean screenshot and keeps the square around the tap. */
    private void learnShape(String k, int x, int y) {
        learnShape(k, x, y, Shape.CUT, "شكل الحلبة", "الحين اضغط صورة VS");
    }

    private void learnShape(String k, int x, int y, float cut, String what, String next) {
        if (bubble != null) bubble.setVisibility(View.INVISIBLE);
        new Thread(() -> {
            try { Thread.sleep(600); } catch (InterruptedException ignored) {}
            Bitmap b = grab();
            h.post(() -> { if (bubble != null) bubble.setVisibility(View.VISIBLE); });
            boolean ok = b != null && Shape.save(this, k, b, x, y, cut);
            if (b != null) b.recycle();
            Journal.add(this, ok ? "🎯 تعلمت " + what + " عند (" + x + "," + y + ")" : "ما قدرت أحفظ " + what);
            h.post(() -> Toast.makeText(this, ok ? "✅ حفظت " + what + (next != null ? "، " + next : "") : "ما قدرت أصوّر، جرّب مرة ثانية", Toast.LENGTH_SHORT).show());
        }, "jundi-shape").start();
    }

    /** A screenshot of the whole screen. Call it off the main thread. */
    Bitmap grab() {
        final Bitmap[] out = {null};
        CountDownLatch done = new CountDownLatch(1);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    try (HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) { out[0] = hw.copy(Bitmap.Config.ARGB_8888, false); hw.recycle(); }
                    } catch (Exception ignored) {}
                    done.countDown();
                }
                @Override public void onFailure(int code) { done.countDown(); }
            });
            done.await(4, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
        return out[0];
    }

    private void closeTeach() {
        if (teachLayer != null) try { wm.removeView(teachLayer); } catch (Exception ignored) {}
        teachLayer = null;
    }
}
