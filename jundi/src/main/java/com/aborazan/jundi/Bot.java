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
        builtInHelp();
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

    /** The Alliance help fist comes inside the app (cut from the user's own screenshot, 1560 px wide). */
    private void builtInHelp() {
        if (Shape.taught(this, "help")) return;
        try (java.io.InputStream in = getAssets().open("help.png");
             java.io.FileOutputStream out = new java.io.FileOutputStream(Shape.file(this, "help"))) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            Prefs.p(this).edit().putInt("shape_w_help", 1560)
                    .putFloat("shape_x_help", 0.8026f).putFloat("shape_y_help", 0.7068f).apply();
        } catch (Exception ignored) {}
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
                else if (job.equals("digmsg")) r.alertMessage("dig");
                else if (job.equals("asktest")) r.askTest();
                else if (job.equals("planemsg")) r.alertMessage("plane");
                else if (job.startsWith("help:")) {
                    String[] xy = job.substring(5).split(",");
                    r.help(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
                }
                else if (job.startsWith("clear:")) {
                    String[] xy = job.substring(6).split(",");
                    r.clearBubble(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
                }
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
        Prefs.setWatch(this, on);
        Journal.add(this, on ? "👁 شغّلت المراقبة (الحفار والطيارة)" : "👁 طفيت المراقبة");
        say(on ? "👁 أراقب الحفار والطيارة" : "👁 طفيت المراقبة");
        h.postDelayed(() -> { if (!running()) removeNote(); }, 2500);
        if (on) startWatch(); else stopWatch();
    }

    private final java.util.Random rnd = new java.util.Random();
    private long helpSeenAt, helpWait, lastHelp, helpGap, lastHelpNote;

    /** Words that mark a notice in the bubble spot to open: NEW, Lucky Gift, and the two groups that write. */
    private static final String[] BUBBLE_WORDS = {"new", "lucky", "gift", "operation", "squad", "season"};
    private volatile String bubbleWord;
    private volatile int bubbleX, bubbleY;
    private long lastClear;
    private final java.util.Map<String, java.util.ArrayDeque<Long>> clears = new java.util.HashMap<>();
    private final java.util.Map<String, Long> pausedTill = new java.util.HashMap<>();

    /** The same notice opened 3 times in 10 minutes → leave it alone for 10 minutes. */
    private boolean clearAllowed(String k, long now) {
        Long till = pausedTill.get(k);
        if (till != null && now < till) return false;
        java.util.ArrayDeque<Long> q = clears.computeIfAbsent(k, x -> new java.util.ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() > 10 * 60_000L) q.pollFirst();
        if (q.size() >= 3) {
            pausedTill.put(k, now + 10 * 60_000L);
            q.clear();
            Journal.add(this, "🔔 تنبيه «" + k + "» يرجع كل مرة، أتركه 10 دقايق");
            return false;
        }
        q.addLast(now);
        return true;
    }

    /** Was each alert showing at the last check? A message goes out only when one newly appears. */
    private boolean digShown, planeShown;

    /**
     * Every 5 s, while in the game and no job is running: the icon spot above the chat bar,
     * and the two lines of the chat bar itself ("Dig Up Treasure", "Test Flight Failure").
     */
    private void startWatch() {
        if (watcher != null || !Prefs.watch(this)) return;
        watcher = new Thread(() -> {
            while (watcher == Thread.currentThread() && Prefs.watch(this)) {
                try { Thread.sleep(4000 + rnd.nextInt(3001)); } catch (InterruptedException e) { break; }
                if (!inGame || running() || menu != null || teachLayer != null) continue;
                Bitmap b = grab();
                if (b == null) continue;
                boolean dig = false, plane = false, base = false;
                Shape.Hit help = null, lucky = null;
                String why = "";
                try {
                    if (Shape.taught(this, "digger")) {
                        Shape.Hit hit = Shape.findNear(this, "digger", b, 0.12f, 0.08f);
                        if (hit != null && hit.score >= 0.85 && hit.score <= 1.0) { dig = true; why = "أيقونة " + Math.round(hit.score * 100) + "%"; }
                    }
                    if (Shape.taught(this, "plane")) {
                        Shape.Hit hit = Shape.findNear(this, "plane", b, 0.12f, 0.08f);
                        if (hit != null && hit.score >= 0.85 && hit.score <= 1.0) { plane = true; why = "أيقونة " + Math.round(hit.score * 100) + "%"; }
                    }
                    // the Alliance help fist next to the Alliance button
                    if (Shape.taught(this, "help")) {
                        Shape.Hit hh = Shape.findNear(this, "help", b, 0.08f, 0.06f);
                        if (hh != null && hh.score > 1.0) hh = null; // a flat screen (loading): not a real match
                        double need = Prefs.p(this).getBoolean("help_live", false) ? 0.75 : 0.65;
                        if (hh != null && hh.score >= 0.60 && System.currentTimeMillis() - lastHelpNote > 60_000L) {
                            lastHelpNote = System.currentTimeMillis();
                            Journal.add(this, "🤝 قبضة المساعدة: تطابق " + Math.round(hh.score * 100) + "% عند (" + hh.x + "," + hh.y + ")"
                                    + (hh.score >= need ? "" : " أقل من الحد " + Math.round(need * 100) + "%"));
                        }
                        if (hh != null && hh.score >= need) help = hh;
                    }
                    if (Shape.taught(this, "lucky")) {
                        Shape.Hit lh = Shape.findNear(this, "lucky", b, 0.12f, 0.08f);
                        if (lh != null && lh.score >= 0.80 && lh.score <= 1.0) lucky = lh;
                    }
                    // read only the bottom part: the bubble spot and the chat bar, it's quick
                    int W = b.getWidth(), H = b.getHeight();
                    int top = (int) (H * 0.78f);
                    Bitmap strip = Bitmap.createBitmap(b, 0, top, W, H - top);
                    try {
                        Screen s = Screen.readAsIs(strip);
                        for (Screen.Word l : s.lines) {
                            String t = l.low.replaceAll("[^a-z]", "");
                            if (t.startsWith("squad") && (t.contains("digup") || t.contains("testflight"))) continue; // my own (Squad07)
                            if (t.contains("digup") || t.contains("uptreasure")) { dig = true; why = "كلام: " + l.text; }
                            if (t.contains("testflight") || t.contains("flightfail")) { plane = true; why = "كلام: " + l.text; }
                            if (t.equals("world") || t.equals("base")) base = true;
                        }
                        // the bubble spot: where the digger icon was taught, else its usual place
                        float bx = Prefs.p(this).getFloat("shape_x_digger", 0.72f), by = Prefs.p(this).getFloat("shape_y_digger", 0.86f);
                        bubbleWord = null;
                        if (base) for (Screen.Word w : s.words) {
                            float fx = (float) w.cx() / W, fy = (float) (w.cy() + top) / H;
                            if (Math.abs(fx - bx) > 0.13f || Math.abs(fy - by) > 0.045f) continue;
                            String t = w.low.replaceAll("[^a-z0-9]", "");
                            for (String k : BUBBLE_WORDS)
                                if (t.contains(k)) { bubbleWord = k; bubbleX = w.cx(); bubbleY = w.cy() + top; break; }
                            if (bubbleWord != null) break;
                        }
                    } catch (Exception ignored) {
                    } finally { strip.recycle(); }
                } finally { b.recycle(); }

                long now = System.currentTimeMillis();
                android.content.SharedPreferences p = Prefs.p(this);
                String job = null;
                // my own digger / plane from the radar: no alert for it
                if (now < p.getLong("own_until", 0)) { if (dig || plane) { digShown = dig; planeShown = plane; } dig = false; plane = false; }
                if (dig && !digShown && now - p.getLong("dig_last", 0) >= Prefs.ALERT_GAP_MS) {
                    job = "digmsg";
                    p.edit().putLong("dig_last", now).apply();
                    Journal.add(this, "🚜 حفار جديد (" + why + ")");
                    digShown = true;
                } else if (plane && !planeShown && now - p.getLong("plane_last", 0) >= Prefs.ALERT_GAP_MS) {
                    job = "planemsg";
                    p.edit().putLong("plane_last", now).apply();
                    Journal.add(this, "✈️ طيارة معطلة جديدة (" + why + ")");
                    planeShown = true;
                }
                // another notice sits in the bubble spot (and blocks the digger): open it to clear it
                if (bubbleWord == null && lucky != null && base) { bubbleWord = "lucky"; bubbleX = lucky.x; bubbleY = lucky.y; }
                if (job == null && !dig && !plane && bubbleWord != null && now - lastClear >= 60_000L && clearAllowed(bubbleWord, now)) {
                    lastClear = now;
                    Journal.add(this, "🔔 تنبيه في مكان الفقاعة (" + bubbleWord + ")، أفتحه");
                    job = "clear:" + bubbleX + "," + bubbleY;
                }
                // the help fist: not at once, after a random wait, and never at a steady beat
                if (help == null) helpSeenAt = 0;
                else if (job == null && base) {
                    if (helpSeenAt == 0) { helpSeenAt = now; helpWait = 5_000 + rnd.nextInt(40_001); }
                    if (now - helpSeenAt >= helpWait && now - lastHelp >= helpGap) {
                        lastHelp = now;
                        helpGap = 30_000 + rnd.nextInt(90_001);
                        helpSeenAt = 0;
                        job = "help:" + help.x + "," + help.y;
                    }
                }
                // gone from the screen → the next one counts as new
                if (!dig) digShown = false;
                if (!plane) planeShown = false;
                if (job != null) { String j = job; h.post(() -> startRun(j)); }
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
        LinearLayout box = menuBox();
        box.addView(tv(this, "شغّل مهمة وحدة", 13, INK, true));
        for (int i = 0; i < Prefs.JOBS.length; i++) {
            String k = Prefs.JOBS[i];
            box.addView(button(this, "▶ " + Prefs.JOB_NAMES[i], GREEN2, WHITE, v -> { closeMenu(); startRun(k); }), full(this, 40, 6));
        }
        box.addView(tv(this, "\nرسالة نصية", 13, INK, true));
        box.addView(button(this, "💬 رسالة القروب", GOLD, INK, v -> { closeMenu(); startRun("groupmsg"); }), full(this, 40, 6));
        box.addView(button(this, "🧪 تجربة سؤال الشباب (بدون كنز)", GOLD, INK, v -> { closeMenu(); startRun("asktest"); }), full(this, 40, 6));
        box.addView(tv(this, "\nالمراقبة والتعليم", 13, INK, true));
        boolean w = Prefs.watch(this);
        box.addView(button(this, w ? "👁 المراقبة: شغالة (اضغط للإيقاف)" : "👁 المراقبة: طافية (اضغط للتشغيل)",
                w ? GREEN : PALE, w ? WHITE : INK, v -> { closeMenu(); toggleWatch(); }), full(this, 40, 6));
        box.addView(button(this, "🎯 التعليم", WHITE, INK, v -> showTeachMenu()), full(this, 40, 6));
        box.addView(button(this, "إغلاق", PALE, INK, v -> closeMenu()), full(this, 40, 10));
        putMenu(box);
    }

    /** The teaching page: every "teach me" button, by group, with a way back. */
    private void showTeachMenu() {
        LinearLayout box = menuBox();
        box.addView(button(this, "⬅ رجوع", PALE, INK, v -> showMenu()), full(this, 40, 6));

        box.addView(tv(this, "\n📍 الأماكن (اضغط عليها في اللعبة بعدها)", 13, INK, true));
        for (int i = 0; i < Prefs.PLACES.length; i++) {
            String k = Prefs.PLACES[i];
            String label = (Prefs.taught(this, k) ? "✅ " : "📍 ") + Prefs.PLACE_NAMES[i];
            box.addView(button(this, label, WHITE, INK, v -> { closeMenu(); teach(k); }), full(this, 40, 6));
        }

        box.addView(tv(this, "\n⚔ الحلبة والوحش", 13, INK, true));
        box.addView(button(this, (Shape.taught(this, "arena") ? "✅ " : "🎯 ") + "علّمني شكل الحلبة", WHITE, INK,
                v -> { closeMenu(); teach("shape:arena"); }), full(this, 40, 6));
        teachBtn(box, "swords", "علّمني زر السيفين (الوحش)");

        box.addView(tv(this, "\n🚜 الحفار ✈️ الطيارة", 13, INK, true));
        teachBtn(box, "digger", "علّمني أيقونة الحفار");
        teachBtn(box, "plane", "علّمني أيقونة الطيارة");
        teachBtn(box, "digbtn", "علّمني زر الحفر (الفاس)");
        teachBtn(box, "planebtn", "علّمني زر الطيارة (الترس)");
        teachBtn(box, "sharebtn", "علّمني زر المشاركة (نافذة الفاس)");

        box.addView(tv(this, "\n📡 الرادار", 13, INK, true));
        teachBtn(box, "rdig", "علّمني مهمة الحفار (الرادار)");
        teachBtn(box, "rplane", "علّمني مهمة الطيارة (الرادار)");
        teachBtn(box, "raxe", "علّمني دبوس الفاس (الرادار)");
        teachBtn(box, "axebtn", "علّمني زر الفاس (مهام الرادار)");
        teachBtn(box, "rpin", "علّمني أي دبوس (الرادار)");
        teachBtn(box, "rpin2", "علّمني دبوس ثاني (الرادار)");
        teachBtn(box, "rpin3", "علّمني دبوس ثالث (الرادار)");
        teachBtn(box, "zombtn", "علّمني زر العلم (الزومبي)");

        box.addView(tv(this, "\n🔔 التنبيهات", 13, INK, true));
        boolean helpLive = Prefs.p(this).getBoolean("help_live", false);
        box.addView(button(this, (helpLive ? "✅ " : "🎯 ") + "علّمني قبضة المساعدة", WHITE, INK,
                v -> { closeMenu(); teach("one:help"); }), full(this, 40, 6));
        teachBtn(box, "lucky", "علّمني Lucky Gift");

        box.addView(button(this, "⬅ رجوع", PALE, INK, v -> showMenu()), full(this, 40, 10));
        putMenu(box);
    }

    private void teachBtn(LinearLayout box, String key, String label) {
        box.addView(button(this, (Shape.taught(this, key) ? "✅ " : "🎯 ") + label, WHITE, INK,
                v -> { closeMenu(); teach("one:" + key); }), full(this, 40, 6));
    }

    private LinearLayout menuBox() {
        closeMenu();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(px(12), px(10), px(12), px(12));
        return box;
    }

    /** Shows the menu inside a scroller no taller than most of the screen. */
    private void putMenu(LinearLayout box) {
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setBackground(round(this, CREAM, 16));
        sc.setElevation(px(10));
        sc.setVerticalScrollBarEnabled(true);
        sc.addView(box);
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        box.measure(View.MeasureSpec.makeMeasureSpec(px(260), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int h = Math.min(box.getMeasuredHeight(), (int) (dm.heightPixels * 0.8f));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(px(260), h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        menu = sc;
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
                : k.equals("one:plane") ? "أيقونة الطيارة المعطلة (فوق شريط الشات)"
                : k.equals("one:help") ? "قبضة المساعدة (جنب Alliance)"
                : k.equals("one:lucky") ? "أيقونة Lucky Gift"
                : k.equals("one:swords") ? "الزر الأيسر أبو السيفين (جنب الوحش)"
                : k.equals("one:digbtn") ? "زر الفاس جنب الحفار"
                : k.equals("one:planebtn") ? "زر الترس جنب الطيارة"
                : k.equals("one:rdig") ? "أيقونة مهمة الحفار في الرادار"
                : k.equals("one:rplane") ? "أيقونة مهمة الطيارة في الرادار"
                : k.equals("one:sharebtn") ? "علامة المشاركة أعلى يمين نافذة الفاس"
                : k.equals("one:raxe") ? "دبوس الفاس الأزرق في الرادار"
                : k.equals("one:axebtn") ? "زر الفاس جنب مهمة الرادار على الخريطة"
                : k.equals("one:rpin") ? "أي دبوس في الرادار (وسط الدائرة)"
                : k.equals("one:zombtn") ? "زر العلم جنب الزومبي على الخريطة" : Prefs.placeName(k);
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
                String what = key.equals("digger") ? "أيقونة الحفار" : key.equals("plane") ? "أيقونة الطيارة"
                        : key.equals("help") ? "قبضة المساعدة" : key.equals("swords") ? "زر السيفين"
                        : key.equals("digbtn") ? "زر الحفر (الفاس)" : key.equals("planebtn") ? "زر الطيارة (الترس)"
                        : key.equals("rdig") ? "مهمة الحفار في الرادار" : key.equals("rplane") ? "مهمة الطيارة في الرادار"
                        : key.equals("sharebtn") ? "زر المشاركة"
                        : key.equals("raxe") ? "دبوس الفاس (الرادار)" : key.equals("axebtn") ? "زر الفاس (مهام الرادار)"
                        : key.equals("rpin") ? "أي دبوس (الرادار)" : key.equals("rpin2") ? "دبوس ثاني (الرادار)" : key.equals("rpin3") ? "دبوس ثالث (الرادار)" : key.equals("zombtn") ? "زر العلم (الزومبي)" : "أيقونة Lucky Gift";
                if (key.equals("help")) Prefs.p(this).edit().putBoolean("help_live", true).apply();
                learnShape(key, x, y, key.equals("help") ? 0.087f : 0.09f, what, null);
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
