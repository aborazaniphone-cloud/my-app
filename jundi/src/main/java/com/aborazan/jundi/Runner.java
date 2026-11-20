package com.aborazan.jundi;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;

import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Does the daily jobs like a finger: looks at the screen (screenshot + reading the English words),
 * finds the button by its word, taps it at a slightly random spot, waits a human-like moment.
 * Every screen and tap goes to the log.
 */
final class Runner {
    /** Thrown when the user stops the run from the bubble. */
    static final class Stop extends RuntimeException {}

    interface Status { void say(String s); }

    private final Bot svc;
    private final Status status;
    private final AtomicBoolean stop;
    private final Random rnd = new Random();

    Runner(Bot svc, AtomicBoolean stop, Status status) {
        this.svc = svc;
        this.stop = stop;
        this.status = status;
    }

    // ================================================================== the run

    void runAll() {
        log("===== بداية التشغيل =====");
        for (int i = 0; i < Prefs.JOBS.length; i++) {
            String k = Prefs.JOBS[i];
            if (!Prefs.job(svc, k)) continue;
            status.say(Prefs.JOB_NAMES[i]);
            log("---- " + Prefs.JOB_NAMES[i]);
            try {
                switch (k) {
                    case "res": resources(); break;
                    case "secret": secret(); break;
                    case "trucks": trucks(); break;
                    case "arena": arena(); break;
                    case "radar": radar(); break;
                }
            } catch (Stop s) {
                throw s;
            } catch (Exception e) {
                log("خطأ في " + Prefs.JOB_NAMES[i] + ": " + e);
            }
            goHome();
        }
        log("===== انتهى =====");
    }

    // ================================================================== jobs

    /** Taps the bubbles over the buildings (one tap collects all of that kind), from a few camera spots. */
    private void resources() {
        if (!goHome()) { log("ما وصلت للقاعدة"); return; }
        // camera moves: stay, then drag the map around the middle of the base
        float[][] drags = {{0, 0}, {0.30f, 0.20f}, {-0.60f, 0f}, {0f, -0.40f}, {0.60f, 0f}};
        int total = 0;
        for (float[] d : drags) {
            check();
            if (d[0] != 0 || d[1] != 0) { drag(d[0], d[1]); sleep(900, 1300); }
            Screen s = look("موارد");
            if (s == null) continue;
            // the map part only: under the resource bar, above the news bar, right of the side buttons
            List<Screen.Word> nums = s.amounts(0.17f, 0.84f, 0.13f);
            int tapped = 0;
            for (Screen.Word n : nums) {
                check();
                // the icon sits just above its number
                int x = n.cx(), y = n.r.top - Math.max(n.r.height(), s.h / 60);
                tapAt(x, y, "مورد " + n.text);
                sleep(350, 700);
                if (++tapped % 4 == 0 && !stillHome()) { back(); sleep(700, 1000); }
            }
            total += tapped;
            if (!stillHome()) goHome();
        }
        log("ضغطت " + total + " فقاعة موارد");
    }

    /** Secret Mobile Squad: Mega Refresh (gems are fine), then Mega Deploy. */
    private void secret() {
        if (!goHome()) return;
        Screen s = open("secret", "Secret", "Mobile Squad", "Command Post");
        if (s == null) return;
        Screen.Word tab = s.line("Your Tasks");
        if (tab != null) { tap(tab.r, "Your Tasks"); s = look("المهام السرية"); }

        Rect r = s == null ? null : s.pair("Mega", "Refresh");
        if (r == null) { log("ما لقيت Mega Refresh"); }
        else {
            tap(r, "Mega Refresh");
            confirm("بعد Mega Refresh");
        }
        s = look("بعد التحديث");
        r = s == null ? null : s.pair("Mega", "Deploy");
        if (r == null) { log("ما لقيت Mega Deploy"); return; }
        tap(r, "Mega Deploy");
        confirm("بعد Mega Deploy");
        // the deploy screen may need one more go button
        Screen d = look("بعد الإرسال");
        Screen.Word go = d == null ? null : d.anyLine("Deploy All", "Dispatch", "One-Click", "Deploy", "Go");
        if (go != null) { tap(go.r, go.text); confirm("بعد الإرسال"); }
    }

    /**
     * Trucks. The rule: 6 tickets or more → Mega Refresh for the gazelle, 3–5 → Mega Refresh for the gold one,
     * under 3 → leave it. The Mega Refresh window hasn't been seen yet, so this first version only opens
     * the truck screens and writes everything it sees to the log; sending is turned on after the log comes back.
     */
    private void trucks() {
        if (!goHome()) return;
        Screen s = open("trucks", "Intercity", "Trade", "Truck");
        if (s == null) return;
        Rect r = s.pair("Mega", "Refresh");
        if (r == null) { log("الشاحنات: ما لقيت Mega Refresh في هذي الشاشة (للسجل بس)"); return; }
        tap(r, "Mega Refresh (استكشاف)");
        look("نافذة Mega Refresh حق الشاحنات");
        log("الشاحنات: وقفت هنا عمداً — أحتاج هذي الشاشة في السجل عشان أحط قاعدة التذاكر");
        back();
        sleep(700, 1000);
    }

    /** Arena: plays whichever arena is open, always against the weakest, until the attempts run out. */
    private void arena() {
        if (!goHome()) return;
        Screen s = openArena();
        if (s == null) return;
        // the arena that is running has a Challenge button; otherwise try the other tab
        if (s.exact("Challenge") == null) {
            for (String t : new String[]{"3v3 Brawl", "Storm Arena"}) {
                Screen.Word tab = s.line(t);
                if (tab == null) continue;
                tap(tab.r, t);
                s = look("تبويب " + t);
                if (s != null && s.exact("Challenge") != null) break;
            }
        }
        for (int round = 0; round < 40; round++) {
            check();
            s = look("الحلبة");
            if (s == null) return;
            int left = s.numberAfter("Attempts");
            Screen.Word ch = s.exact("Challenge");
            if (ch == null) { log("ما فيه Challenge، الحلبة مو شغالة أو خلصت"); return; }
            if (left == 0) { log("خلصت المحاولات"); return; }
            tap(ch.r, "Challenge (باقي " + left + ")");
            Screen list = look("قائمة الخصوم");
            if (list == null) return;
            if (!pickWeakest(list)) {
                // went straight to the battle plan
                log("ما لقيت قائمة خصوم، أكمل للمعركة");
            }
            Screen plan = look("خطة المعركة");
            Screen.Word fight = plan == null ? null : plan.exact("Fight", "Battle", "Attack");
            if (fight == null) { log("ما لقيت Fight"); back(); continue; }
            tap(fight.r, "Fight");
            finishBattle();
        }
    }

    /** In a list of opponents, taps the row (or its button) with the lowest power. */
    private boolean pickWeakest(Screen s) {
        Screen.Word best = null;
        double low = Double.MAX_VALUE;
        for (Screen.Word l : s.lines) {
            if (l.cy() < s.h * 0.15f || l.cy() > s.h * 0.92f) continue;
            double p = Screen.power(l.text);
            if (p < 1e6) continue; // power is in millions
            if (p < low) { low = p; best = l; }
        }
        if (best == null) return false;
        // a button on the same row, else the row itself
        Screen.Word btn = null;
        for (Screen.Word l : s.lines) {
            String t = l.low.trim();
            if ((t.equals("challenge") || t.equals("fight") || t.equals("battle") || t.equals("attack"))
                    && Math.abs(l.cy() - best.cy()) < s.h * 0.05f) { btn = l; break; }
        }
        log("أضعف خصم: " + best.text);
        tap(btn != null ? btn.r : best.r, "أضعف خصم");
        // tapping a row may open a card that has its own button
        Screen c = look("بعد اختيار الخصم");
        if (c != null && btn == null) {
            Screen.Word b2 = c.exact("Challenge", "Fight", "Battle");
            if (b2 != null && c.line("Attempts") == null) tap(b2.r, b2.text);
        }
        return true;
    }

    /** Skips the fight and closes the result, until we are back at the arena. */
    private void finishBattle() {
        long end = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < end) {
            check();
            sleep(1500, 2200);
            Screen s = look("المعركة");
            if (s == null) continue;
            if (s.line("Attempts") != null && s.exact("Challenge") != null) return;
            Screen.Word w = s.anyLine("Skip", "Tap to continue", "Tap anywhere", "Continue", "Confirm", "Return", "Back", "OK");
            if (w != null) { tap(w.r, w.text); continue; }
            if (s.has("victory") || s.has("defeat")) { tapAt(s.w / 2, (int) (s.h * 0.85f), "إغلاق النتيجة"); }
        }
        log("المعركة طولت، أرجع");
        back();
    }

    /** Radar: Claim All. Doing each radar task needs its windows in the log first. */
    private void radar() {
        if (!goHome()) return;
        Screen s = open("radar", "Radar", "Claim All", "task rewards");
        if (s == null) return;
        Screen.Word all = s.line("Claim All");
        if (all != null) {
            tap(all.r, "Claim All");
            confirm("بعد Claim All");
        } else log("ما فيه Claim All (ما فيه مكافآت جاهزة)");
        look("الرادار بعد الاستلام");
        log("مهام الرادار نفسها: أحتاج صورة نافذة المهمة لما تضغطها عشان أكملها");
    }

    /**
     * Finds the arena building by its taught look (dragging the map if it isn't in view),
     * taps it, then taps the VS button that comes up next to it.
     */
    private Screen openArena() {
        if (!Shape.taught(svc, "arena")) {
            log("ما علمتني شكل الحلبة (ضغطة مطوّلة على الفقاعة ← علّمني شكل الحلبة)");
            status.say("علّمني شكل الحلبة");
            return null;
        }
        float[][] drags = {{0, 0}, {0.35f, 0f}, {-0.70f, 0f}, {0.35f, 0.35f}, {0f, -0.70f}};
        for (float[] d : drags) {
            check();
            if (d[0] != 0 || d[1] != 0) {
                if (!goHome()) return null;
                drag(d[0], d[1]);
                sleep(900, 1300);
            }
            Bitmap b = shot();
            if (b == null) continue;
            Shape.Hit hit;
            try { hit = Shape.find(svc, "arena", b); } finally { b.recycle(); }
            if (hit == null) continue;
            log("🎯 شكل الحلبة: تطابق " + Math.round(hit.score * 100) + "% عند (" + hit.x + "," + hit.y + ")");
            if (hit.score < Shape.GOOD) continue;
            android.content.SharedPreferences pr = Prefs.p(svc);
            if (pr.contains("vs_dx")) {
                // the VS picture floats above the building: tap it at the distance the user taught
                int vx = hit.x + (int) Math.round(pr.getInt("vs_dx", 0) * hit.zoom);
                int vy = hit.y + (int) Math.round(pr.getInt("vs_dy", 0) * hit.zoom);
                tapAt(vx, vy, "صورة VS فوق الحلبة");
                Screen first = look("بعد ضغط صورة VS");
                if (isArena(first)) return first;
                sleep(900, 1300); // it may still be loading
                first = look("بعد ضغط صورة VS (مرة ثانية)");
                if (isArena(first)) return first;
                log("صورة VS ما فتحت الحلبة، أجرب الزرين");
                if (!goHome()) return null;
            }
            tapAt(hit.x, hit.y, "مبنى الحلبة");
            sleep(300, 500);
            Shape.Blob btn = null;
            Bitmap after = shot();
            if (after != null) {
                try { btn = Shape.vsButton(after, hit.x, hit.y); } finally { after.recycle(); }
                log("🟠 " + Shape.lastNote);
            }
            if (btn != null) {
                int r = Math.max(4, btn.size / 5);
                tapAt(btn.x + rnd.nextInt(2 * r + 1) - r, btn.y + rnd.nextInt(2 * r + 1) - r, "VS");
            } else {
                Screen s = look("بعد ضغط الحلبة");
                Screen.Word vs = s == null ? null : vsNear(s, hit.x, hit.y);
                if (vs == null) { log("ما لقيت زر VS"); goHome(); continue; }
                tap(vs.r, "VS (كلام)");
            }
            for (int i = 0; i < 4; i++) {
                sleep(700, 1100);
                Screen a = look("الحلبة");
                if (isArena(a)) return a;
            }
            log("ضغطت VS بس ما انفتحت الحلبة");
            return null;
        }
        log("ما لقيت مبنى الحلبة في الخريطة");
        status.say("ما لقيت الحلبة");
        return null;
    }

    private boolean isArena(Screen a) {
        return a != null && (a.exact("Challenge") != null || a.line("Attempts") != null || a.has("Brawl") || a.has("Storm Arena"));
    }

    /** The VS button that popped up near the building (not the VS event icon on the right edge). */
    private Screen.Word vsNear(Screen s, int x, int y) {
        Screen.Word best = null;
        double bd = Double.MAX_VALUE;
        for (Screen.Word l : s.lines) {
            String t = l.low.replaceAll("[^a-z]", "");
            if (!t.equals("vs")) continue;
            double d = Math.hypot(l.cx() - x, l.cy() - y);
            if (d < s.w * 0.45 && d < bd) { bd = d; best = l; }
        }
        return best;
    }

    // ================================================================== moving around

    /**
     * Taps the taught place (or the side button) and waits for a screen with one of these words.
     * If a building menu pops up instead, taps the menu word.
     */
    private Screen open(String place, String... words) {
        float[] p = Prefs.place(svc, place);
        if (p == null) {
            log("ما علمتني مكان " + Prefs.placeName(place) + " (ضغطة مطوّلة على الفقاعة ← علّمني)");
            status.say("علّمني مكان " + Prefs.placeName(place));
            return null;
        }
        Screen s0 = look("القاعدة");
        if (s0 == null) return null;
        tapAt((int) (p[0] * s0.w), (int) (p[1] * s0.h), Prefs.placeName(place));
        for (int i = 0; i < 3; i++) {
            Screen s = look("فتح " + Prefs.placeName(place));
            if (s == null) return null;
            for (String w : words) if (s.has(w) && !isHomeScreen(s)) return s;
            // a building pops a small menu of round buttons with words under them
            for (String w : words) {
                Screen.Word m = s.line(w);
                if (m != null) { tap(m.r, w); break; }
            }
            Screen.Word enter = s.exact("Enter", "Go", "Open");
            if (enter != null) tap(enter.r, enter.text);
        }
        log("ما انفتحت " + Prefs.placeName(place));
        return null;
    }

    /** Accepts whatever confirm window comes up (gems included), then closes reward popups. */
    private void confirm(String where) {
        for (int i = 0; i < 3; i++) {
            Screen s = look(where);
            if (s == null) return;
            Screen.Word w = s.exact("Confirm", "OK", "Yes", "Use", "Buy", "Refresh", "Claim", "Tap to continue", "Tap anywhere to close");
            if (w == null) w = s.anyLine("Tap to continue", "Tap anywhere", "Tap to close");
            if (w == null) return;
            tap(w.r, w.text);
        }
    }

    private boolean isHomeScreen(Screen s) { return s.has("world") && s.has("heroes") && !isQuit(s); }

    /** The "Quit the game?" window: never press Confirm on it. */
    private boolean isQuit(Screen s) { return s.has("quit the game") || s.has("quitthegame") || (s.has("quit") && s.has("confirm")); }

    private boolean stillHome() {
        Screen s = look(null);
        return s != null && isHomeScreen(s);
    }

    /** Presses back until the base (WORLD + HEROES at the bottom). Never accepts "exit game". */
    boolean goHome() {
        for (int i = 0; i < 7; i++) {
            check();
            Screen s = look(i == 0 ? null : "رجوع للقاعدة");
            if (s == null) { sleep(800, 1200); continue; }
            if (isQuit(s)) {
                // back closes the window without quitting
                log("⚠ نافذة الخروج من اللعبة، أسكرها");
                back();
                sleep(800, 1200);
                continue;
            }
            if (isHomeScreen(s)) return true;
            back();
            sleep(800, 1200);
        }
        log("ما قدرت أرجع للقاعدة");
        return false;
    }

    // ================================================================== eyes and finger

    private Screen look(String note) {
        check();
        Bitmap b = shot();
        if (b == null) { log("ما قدرت أصوّر الشاشة"); return null; }
        try {
            Screen s;
            try { s = Screen.read(b); }
            catch (Exception first) {
                // the reader sometimes isn't ready on the very first look: one more try
                sleep(900, 1200);
                s = Screen.read(b);
            }
            if (note != null) log("👁 " + note + ":" + s.dump());
            return s;
        } catch (Stop st) {
            throw st;
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage()).toLowerCase();
            String why = m.contains("download") || m.contains("waiting")
                    ? "قارئ الكلام يتنزل من خدمات قوقل، جرّب بعد شوي" : "ما قدرت أقرأ الشاشة: " + e.getMessage();
            log(why);
            status.say(why);
            return null;
        } finally {
            b.recycle();
        }
    }

    private Bitmap shot() {
        Bitmap b = svc.grab();
        // Android allows about one screenshot a second
        sleep(350, 500);
        return b;
    }

    /** Taps somewhere inside the box, not always the exact middle. */
    private void tap(Rect r, String what) {
        int x = r.centerX() + (int) ((rnd.nextFloat() - 0.5f) * r.width() * 0.4f);
        int y = r.centerY() + (int) ((rnd.nextFloat() - 0.5f) * r.height() * 0.4f);
        tapAt(x, y, what);
    }

    private void tapAt(int x, int y, String what) {
        check();
        x += rnd.nextInt(7) - 3;
        y += rnd.nextInt(7) - 3;
        log("👆 " + what + " (" + x + "," + y + ")");
        Path p = new Path();
        p.moveTo(Math.max(1, x), Math.max(1, y));
        gesture(p, 50 + rnd.nextInt(70));
        sleep(900, 1700);
    }

    /** Drags the map by a part of the screen. */
    private void drag(float fx, float fy) {
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        ((android.view.WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        float cx = dm.widthPixels / 2f, cy = dm.heightPixels / 2f;
        Path p = new Path();
        p.moveTo(cx, cy);
        p.lineTo(cx + fx * dm.widthPixels / 2f, cy + fy * dm.heightPixels / 2f);
        log("↔ سحب الخريطة");
        gesture(p, 450 + rnd.nextInt(200));
    }

    private void gesture(Path p, long ms) {
        CountDownLatch done = new CountDownLatch(1);
        svc.getMainExecutor().execute(() -> {
            boolean ok = svc.dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(),
                    new AccessibilityService.GestureResultCallback() {
                        @Override public void onCompleted(GestureDescription g) { done.countDown(); }
                        @Override public void onCancelled(GestureDescription g) { done.countDown(); }
                    }, null);
            if (!ok) done.countDown();
        });
        try { done.await(ms + 2000, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
    }

    private void back() {
        log("↩ رجوع");
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
    }

    private void sleep(int min, int max) {
        long until = System.currentTimeMillis() + min + rnd.nextInt(Math.max(1, max - min));
        while (System.currentTimeMillis() < until) {
            check();
            try { Thread.sleep(100); } catch (InterruptedException e) { throw new Stop(); }
        }
    }

    private void check() { if (stop.get()) throw new Stop(); }

    private void log(String s) { Journal.add(svc, s); }
}
