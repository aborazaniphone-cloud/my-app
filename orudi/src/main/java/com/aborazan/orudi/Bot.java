package com.aborazan.orudi;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.atomic.AtomicBoolean;

import static com.aborazan.orudi.Ui.*;

/**
 * The 🛒 bubble. Shows only while Ninja is open.
 * Tap → goes through the search words and reads the offers; tap again → stops at once.
 * Long-press → opens the report.
 */
public class Bot extends AccessibilityService {
    private static Bot instance;
    private WindowManager wm;
    private TextView bubble, note;
    private WindowManager.LayoutParams blp;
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
        stopRun();
        hideAll();
        instance = null;
        return super.onUnbind(i);
    }

    @Override public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        if (Prefs.isNinja(this, p)) {
            if (!p.equals(Prefs.pkg(this))) Prefs.setPkg(this, p);
            showBubble();
            if (Prefs.autoStart(this) && !running()) {
                Prefs.setAutoStart(this, false);
                h.postDelayed(() -> { if (bubble != null && !running()) startRun(); }, 3500);
            }
            return;
        }
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || isKeyboard(p)) return;
        // left Ninja: stop and hide
        stopRun();
        hideAll();
    }

    /** The keyboard opening over Ninja is not leaving Ninja. */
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
        g.setColor(running() ? RED : TEAL);
        g.setStroke(px(3), MINT);
        bubble.setBackground(g);
        bubble.setText(running() ? "■" : "🛒");
    }

    private void showBubble() {
        if (bubble != null || wm == null) return;
        bubble = new TextView(this);
        bubble.setTextSize(21);
        bubble.setTextColor(WHITE);
        bubble.setTypeface(Typeface.DEFAULT_BOLD);
        bubble.setGravity(Gravity.CENTER);
        bubble.setElevation(px(6));
        blp = new WindowManager.LayoutParams(px(52), px(52), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        blp.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        blp.x = Prefs.p(this).getInt("bx", px(8));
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
        bubble.setOnClickListener(v -> { if (running()) stopRun(); else startRun(); });
        bubble.setOnLongClickListener(v -> { if (!running()) openReport(); return true; });
        paint();
        try { wm.addView(bubble, blp); } catch (Exception e) { bubble = null; }
    }

    /** A small line under the bubble saying what it is doing. */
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
        lp.x = Math.max(0, Math.min(blp.x - px(20), dm.widthPixels - px(180)));
        try { wm.updateViewLayout(note, lp); } catch (Exception ignored) {}
    }

    private void removeNote() {
        if (note != null) try { wm.removeView(note); } catch (Exception ignored) {}
        note = null;
    }

    private void hideAll() {
        h.post(() -> {
            removeNote();
            if (bubble != null) try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        });
    }

    // ------------------------------------------------------------------ run

    private void startRun() {
        if (running()) return;
        stop.set(false);
        Runner r = new Runner(this, stop, this::say);
        worker = new Thread(() -> {
            boolean report = false;
            try {
                int n = r.runAll();
                say(n > 0 ? "✅ خلصت: " + n + " منتج" : "ما قريت ولا منتج، شوف السجل");
                report = n > 0;
            } catch (Runner.Stop s) {
                Journal.add(this, "⏹ وقف");
                say("⏹ وقف");
            } catch (Exception e) {
                Journal.add(this, "خطأ: " + e);
                say("صار خطأ، شوف السجل");
            } finally {
                worker = null;
                h.post(this::paint);
                h.postDelayed(() -> { if (!running()) removeNote(); }, 4000);
            }
            if (report) h.postDelayed(this::openReport, 1200);
        }, "orudi");
        worker.start();
        paint();
        say("بدأت…");
    }

    private void stopRun() {
        stop.set(true);
        Thread t = worker;
        if (t != null) t.interrupt();
    }

    private void openReport() {
        try {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Exception e) {
            Toast.makeText(this, "افتح تطبيق عروضي تلقى التقرير", Toast.LENGTH_LONG).show();
        }
    }
}
