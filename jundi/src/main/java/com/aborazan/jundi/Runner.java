package com.aborazan.jundi;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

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
                    case "boss": boss(); break;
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

    /** How many wins the arena job aims for. */
    static final int WINS = 5;

    /**
     * Arena: plays whichever arena is open, always against the weakest, until 5 wins
     * (losses don't count) or the attempts run out. After Fight, the left arrow skips to the result.
     */
    private void arena() {
        if (!goHome()) return;
        Screen s = openArena();
        if (s == null) return;
        // the arena that is running has a Challenge button; otherwise try the other tab
        if (s.exact("Challenge") == null) {
            for (String t : new String[]{"3v3 Brawl", "Storm Arena"}) {
                Screen.Word tab = s.line(t);
                if (tab == null) continue;
                tapMid(tab.r, t);
                s = look("تبويب " + t);
                if (s != null && s.exact("Challenge") != null) break;
            }
        }
        int wins = 0, losses = 0, misses = 0;
        for (int round = 0; round < 40 && wins < WINS && misses < 4; round++) {
            check();
            status.say("الحلبة: " + wins + " فوز من " + WINS);
            s = look("الحلبة");
            if (s == null) { misses++; continue; }
            if (closeChat(s)) { misses++; continue; }
            if (isPlan(s)) {
                // already on the Battle Plan: just fight
                tapMid(s.exact("Fight").r, "Fight");
                misses = 0;
                int r0 = battle();
                if (r0 > 0) { wins++; log("🏆 فوز (" + wins + " من " + WINS + ")"); }
                else if (r0 == 0) { losses++; log("❌ خسارة (" + losses + ")"); }
                continue;
            }
            int left = s.numberAfter("Attempts");
            Screen.Word ch = s.exact("Challenge");
            if (ch == null) { log("ما فيه Challenge"); misses++; continue; }
            if (left == 0) { log("خلصت المحاولات"); break; }
            tapMid(ch.r, "Challenge (باقي " + left + ")");

            Screen list = look("قائمة الخصوم");
            if (list == null) { misses++; continue; }
            if (closeChat(list)) { misses++; continue; }
            if (!pickWeakest(list)) { log("ما لقيت قائمة خصوم"); misses++; continue; }

            // the Battle Plan takes a moment to come up
            Screen plan = null;
            for (int i = 0; i < 6; i++) {
                sleep(700, 1000);
                plan = look("خطة المعركة");
                if (plan != null && plan.exact("Fight") != null) break;
            }
            Screen.Word fight = plan == null ? null : plan.exact("Fight");
            if (fight == null) { log("ما لقيت Fight"); misses++; continue; }
            tapMid(fight.r, "Fight");
            misses = 0;

            int r = battle();
            if (r > 0) { wins++; log("🏆 فوز (" + wins + " من " + WINS + ")"); }
            else if (r == 0) { losses++; log("❌ خسارة (" + losses + ")"); }
            else log("ما عرفت النتيجة");
        }
        log("الحلبة: " + wins + " فوز، " + losses + " خسارة");
        status.say("الحلبة: " + wins + " فوز، " + losses + " خسارة");
    }

    /** The Battle Plan before the fight starts (its Fight button is showing). */
    private boolean isPlan(Screen s) {
        return s != null && s.exact("Fight") != null && !s.has("leave the battle");
    }

    /**
     * "Leave the battle?": before the fight (Fight still showing behind it) leaving loses nothing → Confirm;
     * during a fight → Cancel, always.
     */
    private boolean handleLeave(Screen s) {
        if (s == null || !s.has("leave the battle")) return false;
        if (s.exact("Fight") != null) {
            Screen.Word c = s.exact("Confirm");
            if (c != null) tapMid(c.r, "Confirm (قبل المعركة، ما يضيع شي)");
            else tapAt((int) (s.w * 0.64f), (int) (s.h * 0.55f), "Confirm (مكانه)");
        } else {
            Screen.Word c = s.anyLine("Cancel", "Canccl", "Canc");
            if (c != null) tapMid(c.r, "Cancel (ما ننسحب)");
            else tapAt((int) (s.w * 0.35f), (int) (s.h * 0.55f), "Cancel (مكانه)");
        }
        return true;
    }

    /** The chat sometimes opens by mistake: close it. */
    private boolean closeChat(Screen s) {
        if (!s.has("send a message") && !(s.has("chat") && s.has("private"))) return false;
        log("انفتحت الدردشة بالغلط، أسكرها");
        back();
        sleep(700, 1000);
        return true;
    }

    /** In a list of opponents, taps the row with the lowest power. */
    private boolean pickWeakest(Screen s) {
        Screen.Word best = null;
        double low = Double.MAX_VALUE;
        for (Screen.Word l : s.lines) {
            if (l.cy() < s.h * 0.15f || l.cy() > s.h * 0.88f) continue;
            double p = Screen.power(l.text);
            if (p < 1e7 || p > 5e9) continue; // power is tens or hundreds of millions
            if (p < low) { low = p; best = l; }
        }
        if (best == null) return false;
        log("أضعف خصم: " + best.text);
        tapMid(best.r, "أضعف خصم");
        return true;
    }

    /**
     * The fight is on: taps the left arrow to jump to the result, reads Victory / Defeat,
     * and gets back to the arena list. Never presses the phone's back key here.
     * Returns 1 win, 0 loss, -1 unknown.
     */
    private int battle() {
        sleep(900, 1300);
        skipArrow();
        int result = -1;
        long end = System.currentTimeMillis() + 45_000;
        int arrows = 1;
        while (System.currentTimeMillis() < end) {
            check();
            Screen s = look("المعركة");
            if (s == null) { sleep(800, 1200); continue; }
            if (s.has("leave the battle")) {
                arrows = 99; // the arrow means "leave" here: stop pressing it, let the fight finish
                Screen.Word c = s.anyLine("Cancel", "Canccl", "Canc");
                if (c != null) tapMid(c.r, "Cancel (ما ننسحب)");
                else tapAt((int) (s.w * 0.35f), (int) (s.h * 0.55f), "Cancel (مكانه)");
                continue;
            }
            if (isPlan(s)) {
                // Fight didn't take: press it again
                tapMid(s.exact("Fight").r, "Fight (مرة ثانية)");
                sleep(900, 1300);
                continue;
            }
            if (s.has("victory")) result = 1;
            else if (s.has("defeat")) result = 0;
            if (isArena(s)) return result;
            if (result >= 0) {
                // result shown: the arrow / a continue button takes us back to the list
                Screen.Word w = s.anyLine("Tap to continue", "Tap anywhere", "Continue", "Confirm", "Return");
                if (w != null) tapMid(w.r, w.text); else skipArrow();
                continue;
            }
            Screen.Word skip = s.exact("Skip");
            if (skip != null) { tapMid(skip.r, "Skip"); continue; }
            if (arrows++ < 4) skipArrow(); else sleep(1200, 1800);
        }
        log("المعركة طولت");
        return result;
    }

    /** The blue arrow button at the bottom left: found by its colour, else its usual spot. */
    private void skipArrow() {
        Bitmap b = shot();
        int x = -1, y = -1, w = 0, h = 0;
        if (b != null) {
            try {
                w = b.getWidth(); h = b.getHeight();
                int x0 = 0, x1 = (int) (w * 0.28f), y0 = (int) (h * 0.84f), y1 = h;
                long sx = 0, sy = 0, n = 0;
                for (int yy = y0; yy < y1; yy += 3)
                    for (int xx = x0; xx < x1; xx += 3) {
                        int p = b.getPixel(xx, yy);
                        int r = android.graphics.Color.red(p), g = android.graphics.Color.green(p), bl = android.graphics.Color.blue(p);
                        if (bl > 180 && r < 110 && bl - r > 90 && g > 90) { sx += xx; sy += yy; n++; }
                    }
                if (n > 60) { x = (int) (sx / n); y = (int) (sy / n); }
            } finally { b.recycle(); }
        }
        if (x < 0 && w > 0) { x = (int) (w * 0.09f); y = (int) (h * 0.935f); tapAt(x, y, "السهم اليسار (مكانه المعتاد)"); }
        else if (x >= 0) tapAt(x, y, "السهم اليسار");
    }

    /** Taps near the middle of a button (small jitter), so it never slips onto something next to it. */
    private void tapMid(Rect r, String what) {
        int x = r.centerX() + (int) ((rnd.nextFloat() - 0.5f) * r.width() * 0.15f);
        int y = r.centerY() + (int) ((rnd.nextFloat() - 0.5f) * r.height() * 0.15f);
        tapAt(x, y, what);
    }

    /** Goes out to the WORLD map and back, so the base camera comes back to its usual middle. */
    private void recenter() {
        Screen s = look("قبل التوسيط");
        Screen.Word world = s == null ? null : s.line("WORLD");
        if (world == null) return;
        tapMid(world.r, "WORLD");
        sleep(1800, 2500);
        Screen m = look("خريطة العالم");
        Screen.Word base = m == null ? null : m.anyLine("BASE", "HOME", "CITY", "TOWN");
        if (base != null) tapMid(base.r, base.text);
        else tapMid(world.r, "زر الرجوع للقاعدة (نفس المكان)");
        sleep(1800, 2500);
        goHome();
    }

    /** How many hits on the Wanted Boss. */
    static final int BOSS_HITS = 3;

    /**
     * Wanted Boss: Events → Wanted Boss → Go (the game flies to the boss), then three times:
     * tap the boss in the middle, the left button with the two swords, pick a squad (1, 2, 3), March.
     * Stays on the boss between hits; at the end goes back to BASE.
     */
    private void boss() {
        if (!goHome()) return;
        Screen s0 = look("القاعدة");
        if (s0 == null) return;
        // Events: by its word under the icon, else the taught or default place
        Screen.Word ev = s0.exact("Events");
        if (ev != null) tapAt(ev.r.centerX(), ev.r.top - (int) (s0.h * 0.025f), "Events");
        else { float[] p = Prefs.place(svc, "events"); tapAt((int) (p[0] * s0.w), (int) (p[1] * s0.h), "Events (المكان)"); }
        sleep(1200, 1800);

        // the game opens Events on the last tab used; if it isn't Wanted Boss, drag the tab bar along the top
        Screen s = null;
        boolean page = false;
        for (int i = 0; i < 14 && !page; i++) {
            s = look("قائمة الأحداث");
            if (s == null) return;
            if (bossPage(s)) { page = true; break; }
            Screen.Word tab = bossTab(s);
            if (tab != null) {
                tap(tab.r, "تبويب Wanted Boss");
                sleep(800, 1200);
                continue;
            }
            int y = (int) (s.h * 0.10f);
            // first towards the right end of the bar, then back the other way
            if (i < 7) swipe((int) (s.w * 0.80f), y, (int) (s.w * 0.25f), y);
            else swipe((int) (s.w * 0.25f), y, (int) (s.w * 0.80f), y);
            sleep(700, 1000);
        }
        if (!page) { log("ما لقيت Wanted Boss في الأحداث"); status.say("ما لقيت الوحش في الأحداث"); return; }
        Screen.Word go = s.exact("Go", "GO", "Go!");
        if (go == null) { log("ما لقيت زر Go"); return; }
        tapMid(go.r, "Go");
        sleep(2500, 3500); // the map flies to the boss

        int hits = 0, misses = 0;
        while (hits < BOSS_HITS && misses < 4) {
            check();
            status.say("👹 الوحش: " + hits + " من " + BOSS_HITS);
            Screen m = look("عند الوحش");
            if (m == null) { misses++; continue; }
            if (closeChat(m)) { misses++; continue; }
            if (popup(m)) continue;
            // the boss sits in the middle of the screen after Go
            tapAt(m.w / 2 + rnd.nextInt(21) - 10, m.h / 2 + rnd.nextInt(21) - 10, "الوحش");
            sleep(500, 800);
            Screen after0 = look("بعد ضغط الوحش");
            if (after0 != null && popup(after0)) continue; // e.g. "New Record!" with Confirm: closed, try again
            if (!swords()) { misses++; back(); sleep(700, 1000); continue; }

            // the squads: a free one (1, 2, 3 in turn; the next one if it is still out), then March
            Screen q = squadScreen();
            if (q == null) { misses++; back(); sleep(700, 1000); continue; }
            if (tired(q)) return;
            q = freeSquad(q, hits + 1);
            if (q == null) { log("ما فيه فيلق فاضي"); back(); sleep(700, 1000); misses++; continue; }
            Screen.Word send = q.exact("March");
            if (send == null) send = q.anyLine("March", "Confirm", "Deploy");
            if (send == null) { log("ما لقيت زر الإرسال"); misses++; back(); sleep(700, 1000); continue; }
            tapMid(send.r, "إرسال (" + send.text + ")");
            Screen after = look("بعد الإرسال");
            if (after != null && tired(after)) return;
            if (after != null && busy(after)) { log("الفيلق لسا برا"); back(); sleep(700, 1000); misses++; continue; }
            hits++;
            misses = 0;
            log("👹 ضربة على الوحش (" + hits + " من " + BOSS_HITS + ")");
            sleep(1500, 2500);
        }
        log("الوحش: " + hits + " ضربات");
        status.say("👹 الوحش: " + hits + " ضربات");
    }

    /** The Wanted Boss page: its text about the boss and the Go button. */
    private boolean bossPage(Screen s) {
        if (s.exact("Go", "GO", "Go!") == null) return false;
        for (Screen.Word l : s.lines)
            if (l.r.centerY() > s.h * 0.20f && l.low.replace(" ", "").contains("wantedboss")) return true;
        return false;
    }

    /** The Wanted Boss tab in the bar along the top. */
    private Screen.Word bossTab(Screen s) {
        for (Screen.Word l : s.lines)
            if (l.r.centerY() < s.h * 0.15f && l.low.replace(" ", "").contains("wanted")) return l;
        return null;
    }

    /** A window over the map with Confirm (e.g. "New Record!"): tap it away. */
    private boolean popup(Screen s) {
        Screen.Word c = s.exact("Confirm", "OK", "Tap to close", "Tap anywhere to close");
        if (c == null || s.has("March")) return false;
        tapMid(c.r, "نافذة (" + c.text + ")");
        sleep(700, 1000);
        return true;
    }

    private Screen squadScreen() {
        for (int i = 0; i < 4; i++) {
            Screen q = look("اختيار الفيلق");
            if (q != null && (sendBtn(q) != null || busy(q))) return q;
            sleep(500, 800);
        }
        return null;
    }

    /** "Send your Squads back to base before marching out again": the chosen squad is still out. */
    private boolean busy(Screen s) {
        return s.anyLine("back to base before", "marching out again", "No idle", "no available") != null;
    }

    /** Taps squad n (or the next ones) in the squad bar at the bottom until one shows March without the busy note. */
    private Screen freeSquad(Screen q, int n) {
        for (int k = 0; k < 4; k++) {
            int want = (n - 1 + k) % 4 + 1;
            Screen.Word tab = null;
            for (Screen.Word l : q.lines)
                if (l.text.trim().equals(String.valueOf(want)) && l.r.centerY() > q.h * 0.86f && l.r.centerY() < q.h * 0.95f) { tab = l; break; }
            if (tab == null) {
                if (k == 0 && !busy(q) && sendBtn(q) != null) { log("ما لقيت رقم الفيلق " + want + " تحت، أرسل اللي مختار"); return q; }
                continue;
            }
            tapMid(tab.r, "الفيلق " + want);
            Screen r = look("بعد اختيار الفيلق " + want);
            if (r != null && sendBtn(r) != null && !busy(r)) return r;
            q = r == null ? q : r;
        }
        return null;
    }

    /** The left button with two swords next to the boss: by word, then by its taught look. */
    private boolean swords() {
        Screen s = look("بعد ضغط الوحش");
        Screen.Word w = s == null ? null : s.exact("Attack", "Challenge", "Fight");
        if (w != null) { tapMid(w.r, "زر السيفين (" + w.text + ")"); return true; }
        if (!Shape.taught(svc, "swords")) {
            log("ما علمتني زر السيفين (ضغطة مطوّلة على الفقاعة ← علّمني زر السيفين وهو طالع)");
            status.say("علّمني زر السيفين");
            return false;
        }
        Bitmap b = shot();
        if (b == null) return false;
        Shape.Hit h;
        try { h = Shape.findNear(svc, "swords", b, 0.25f, 0.15f); } finally { b.recycle(); }
        if (h != null) log("⚔ زر السيفين: تطابق " + Math.round(h.score * 100) + "% عند (" + h.x + "," + h.y + ")");
        if (h == null || h.score < 0.70 || h.score > 1.0) { log("ما لقيت زر السيفين"); return false; }
        tapAt(h.x, h.y, "زر السيفين");
        return true;
    }

    /** Out of stamina: stop the boss job. */
    private boolean tired(Screen s) {
        if (s.anyLine("Insufficient Stamina", "Not enough Stamina", "Stamina is insufficient", "Restore Stamina", "Get Stamina") == null) return false;
        log("خلصت الستامينا، وقفت");
        status.say("خلصت الستامينا");
        back();
        sleep(700, 1000);
        return true;
    }

    /** Radar: Claim All. Doing each radar task needs its windows in the log first. */
    /** Claim days: Monday, Wednesday, Friday, Saturday — a game day runs 5 am to 5 am (the phone's clock). */
    private static boolean claimDay() {
        java.util.Calendar k = java.util.Calendar.getInstance();
        k.add(java.util.Calendar.HOUR_OF_DAY, -5);
        int d = k.get(java.util.Calendar.DAY_OF_WEEK);
        return d == java.util.Calendar.MONDAY || d == java.util.Calendar.WEDNESDAY || d == java.util.Calendar.FRIDAY || d == java.util.Calendar.SATURDAY;
    }

    private boolean claimToday = true;

    /** The small number on the radar button at the base (tasks waiting), or -1 if none was read. */
    private int radarBadge() {
        float[] p = Prefs.place(svc, "radar");
        if (p == null) return -1;
        Screen s = look("القاعدة (رقم الرادار)");
        if (s == null) return -1;
        int best = -1;
        float bestD = 1e9f;
        for (Screen.Word l : s.lines) {
            String t = l.text.trim();
            if (!t.matches("\\d{1,2}")) continue;
            float dx = Math.abs(l.r.centerX() - p[0] * s.w), dy = Math.abs(l.r.centerY() - p[1] * s.h);
            if (dx > s.w * 0.06f || dy > s.h * 0.045f) continue;
            if (dx + dy < bestD) { bestD = dx + dy; best = Integer.parseInt(t); }
        }
        return best;
    }

    private void radar() {
        claimToday = claimDay();
        if (!claimToday) { log("📅 اليوم مو يوم استلام: أسوي المهام كلها بدون Claim"); status.say("📅 بدون استلام اليوم"); }
        if (!goHome()) return;
        int badge = radarBadge();
        if (badge >= 0) log("🔢 رقم الرادار: " + badge);
        if (!claimToday && badge >= 12) {
            log("📅 الرادار فيه " + badge + " وكلها تنتظر يوم الاستلام، ما دخلت");
            status.say("📅 الرادار ينتظر يوم الاستلام");
            return;
        }
        Screen s = open("radar", "Radar", "Claim All", "task rewards", "Quick Execute");
        if (s == null) return;
        staminaUses = 0;
        radarLoop(s);
        // the pins left (axe, digger, plane, zombie…): each one gets a squad on the map, then they're claimed
        int sent = pinTasks();
        if (sent > 0) {
            status.say("⏳ أنتظر المهام");
            sleep(15000, 17000);
            if (!goHome()) return;
            s = open("radar", "Radar", "Claim All", "task rewards", "Quick Execute");
            if (s != null) radarLoop(s);
        }
    }

    private int toClaimLeft(Screen s) { return s == null ? 0 : countIn(s, "task rewards"); }

    /** Quick Execute / Claim All until nothing is left. */
    private void radarLoop(Screen s) {
        int quick = 0, claims = 0;
        staminaUses = 0;
        int left = 0, blind = 0;
        boolean justClaimed = false;
        for (int round = 0; round < 15 && s != null; round++) {
            check();
            if (regain(s)) {
                if (!refill(s)) break;
                s = look("الرادار بعد الستامينا");
                continue;
            }
            // the rewards window ("CONGRATULATIONS") covers the button: close it first
            if (s.line("CONGRATULATIONS") != null || s.line("Here are all the rewards") != null) {
                back();
                sleep(800, 1200);
                s = look("الرادار بعد المكافآت");
                continue;
            }
            Screen.Word info = s.line("You can complete");
            if (info != null && round == 0) log("📡 " + info.text);
            int canDo = countIn(s, "You can complete"), toClaim = countIn(s, "task rewards");
            left = claimToday ? Math.max(canDo, toClaim) : canDo;
            // the real buttons sit at the very bottom (not the bubble's note, not anything else on the map)
            Screen.Word q = null, c = null;
            for (Screen.Word l : s.lines) {
                if (l.r.centerY() < s.h * 0.85f) continue;
                String t = l.low.replaceAll("[^a-z]", "");
                if (q == null && t.startsWith("quickexe")) q = l;
                if (c == null && t.startsWith("claim")) c = l;
            }
            if (!claimToday) c = null; // not a claim day: leave the rewards (red dots) for later
            if (q == null && c == null && left > 0) {
                // not a claim day: the usual place may be Claim All, so don't tap blind
                if (!claimToday) { log("باقي " + left + " وما قرأت زر Quick Execute، تركته (اليوم بدون استلام)"); break; }
                // work is left but the button wasn't read: tap its usual place
                if (++blind > 3) { log("باقي " + left + " وما قدرت أقرأ الزر"); break; }
                tapAt(s.w / 2 + rnd.nextInt(41) - 20, (int) (s.h * 0.94f), "زر الرادار (مكانه)");
                sleep(1500, 2200);
                Screen a2 = look("بعد زر الرادار");
                if (a2 != null && a2.line("Completing Radar Tasks") != null) confirm("تأكيد الاستلام");
                s = look("الرادار");
                continue;
            }
            blind = 0;
            if (q != null) {
                quick++;
                status.say("⚡ تنفيذ سريع (" + quick + ")");
                tapMid(q.r, "⚡ Quick Execute");
                sleep(1500, 2200);
                Screen a = look("بعد Quick Execute");
                if (a != null && !regain(a)) {
                    Screen.Word ok = a.exact("Confirm", "OK", "Execute", "Tap to close", "Tap anywhere to close");
                    if (ok != null) { tapMid(ok.r, ok.text); sleep(1200, 1800); a = look("بعد التأكيد"); }
                }
                s = a;
                continue;
            }
            if (c != null) {
                claims++;
                status.say("🎁 استلام الكل (" + claims + ")");
                tapMid(c.r, "🎁 " + c.text);
                justClaimed = true;
                confirm("بعد Claim All");
                s = look("الرادار بعد الاستلام");
                continue;
            }
            // right after Claim All a notice may cover the button: look once more
            if (justClaimed) {
                justClaimed = false;
                sleep(1200, 1600);
                Screen again = look("الرادار (مرة ثانية بعد الاستلام)");
                if (again != null) {
                    if (again.anyLine("CONGRATULATIONS", "Here are all the rewards") != null) { back(); sleep(800, 1200); again = look("الرادار بعد المكافآت"); }
                    s = again;
                    continue;
                }
            }
            left = 0;
            break; // nothing left to do
        }
        if (left > 0) log("📡 وقفت وباقي " + left + " مهام");
        log("📡 الرادار: Quick Execute " + quick + " مرات، Claim All " + claims + " مرات، Use ستامينا " + staminaUses);
        if (!claimToday && toClaimLeft(s) > 0) log("📅 خليت " + toClaimLeft(s) + " مكافأة بنقطة حمراء ليوم الاستلام");
        status.say("📡 الرادار خلص: ⚡" + quick + " 🎁" + claims);
    }

    /**
     * The pins left on the radar after Quick Execute / Claim All (axe, digger, plane, zombie…): tap one, its window
     * must have Go, Go, on the map tap the task, its button (axe / dig / gear / flag), a squad, March.
     * A zombie (flag) takes squad 1 only; if that one is out it waits a minute and tries again (3 times at most).
     * Returns how many squads were sent.
     */
    private int pinTasks() {
        String[] pins = {"rpin", "rpin2", "rpin3", "raxe", "rdig", "rplane"};
        boolean any = false;
        for (String k : pins) any |= Shape.taught(svc, k);
        if (!any) { log("ما علمتني أي دبوس في الرادار، تخطيت مهام الدبابيس"); return 0; }
        java.util.List<int[]> done = new java.util.ArrayList<>();
        java.util.List<int[]> later = new java.util.ArrayList<>(); // zombies waiting for squad 1
        int sent = 0;
        for (int pass = 0; pass < 4; pass++) {
            if (pass > 0) {
                if (later.isEmpty()) break;
                status.say("⏳ أنتظر الفيلق الأول للزومبي");
                log("🧟 أنتظر دقيقة وأرجع للزومبي (" + pass + " من 3)");
                sleep(60000, 63000);
                done.removeAll(later);
                later.clear();
                if (!goHome()) break;
                if (open("radar", "Radar", "Claim All", "task rewards", "Quick Execute") == null) break;
            }
            for (int round = 0; round < (claimToday ? 8 : 16) && sent < 6; round++) {
                check();
                if (look("الرادار (الدبابيس)") == null) break;
                Bitmap b = shot();
                if (b == null) break;
                Shape.Hit h = null;
                String hk = null;
                StringBuilder near = new StringBuilder();
                try {
                    Bitmap m = b.copy(Bitmap.Config.ARGB_8888, true);
                    // cover the pins already handled so the next best match is a new one
                    android.graphics.Canvas cv = new android.graphics.Canvas(m);
                    android.graphics.Paint pt = new android.graphics.Paint();
                    pt.setColor(0xFF808080);
                    int r = Math.round(m.getWidth() * 0.06f);
                    for (int[] d : done) cv.drawRect(d[0] - r, d[1] - r, d[0] + r, d[1] + r, pt);
                    try {
                        for (String k : pins) {
                            if (!Shape.taught(svc, k)) continue;
                            boolean anyPin = k.startsWith("rpin");
                            Shape.Hit x = Shape.find(svc, k, m, 0.08f, 0.86f, 0f, 1f, anyPin);
                            if (x == null || x.score > 1.0) continue;
                            double need = anyPin ? 0.55 : 0.65;
                            if (x.score < need) { near.append(" ").append(k).append(" ").append(Math.round(x.score * 100)).append("%"); continue; }
                            // my digger / plane first
                            double sc = x.score + (k.equals("rdig") || k.equals("rplane") ? 0.1 : 0);
                            double hs = h == null ? -1 : h.score + (hk.equals("rdig") || hk.equals("rplane") ? 0.1 : 0);
                            if (h == null || sc > hs) { h = x; hk = k; }
                        }
                    } finally { m.recycle(); }
                } finally { b.recycle(); }
                if (h == null) { if (sent == 0 && pass == 0) log("ما فيه دبابيس باقية" + (near.length() > 0 ? " (أقرب تطابق:" + near + ")" : "")); break; }
                log("📍 دبوس (" + hk + "): تطابق " + Math.round(h.score * 100) + "% عند (" + h.x + "," + h.y + ")");
                int[] spot = {h.x, h.y};
                done.add(spot);
                PinWin w = pinRead(h.x, h.y);
                if (w.finished()) {
                    log("✅ " + (w.name.isEmpty() ? "المهمة" : w.name) + " خلصت وتنتظر " + (claimToday ? "الاستلام" : "يوم الاستلام") + "، تركتها");
                    back(); sleep(700, 1000);
                    continue;
                }
                String all = (w.name + " " + w.title).toLowerCase().replaceAll("[^a-z]", "");
                boolean dig = all.contains("digup") || all.contains("treasure");
                boolean plane = !dig && (all.contains("testflight") || all.contains("flight"));
                if (dig || plane) {
                    // my digger / plane: the group message first, then back to the same pin
                    if (w.go == null && !w.task()) { log("ما فيها Go"); back(); sleep(700, 1000); continue; }
                    String what = dig ? "🚜 حفاري" : "✈️ طيارتي";
                    log(what + " في الرادار");
                    back(); sleep(700, 1000);
                    status.say(dig ? "🚜 عندي كنز، أرسل للقروب" : "✈️ عندي طيارة، أرسل للقروب");
                    Prefs.p(svc).edit().putLong("own_until", System.currentTimeMillis() + 15 * 60_000L).apply();
                    boolean ok = askGroup(dig);
                    if (!goHome()) break;
                    if (!ok) {
                        log(what + ": ما نزلته، أكمل باقي الدبابيس");
                        if (open("radar", "Radar", "Claim All", "task rewards", "Quick Execute") == null) break;
                        continue;
                    }
                    if (open("radar", "Radar", "Claim All", "task rewards", "Quick Execute") == null) break;
                    w = pinRead(h.x, h.y);
                    if (!pinGo(w)) continue;
                    sleep(2500, 3500); // the map flies to it
                    int[] at = radarSend(dig, true);
                    if (at != null) {
                        sent++;
                        log(what + ": أرسلت فيلق (" + sent + ")");
                        grab(dig, at[0], at[1]);
                    }
                    if (!goHome()) break;
                    if (open("radar", "Radar", "Claim All", "task rewards", "Quick Execute") == null) break;
                    continue;
                }
                String name = w.name;
                if (!pinGo(w)) continue;
                sleep(2500, 3500); // the map flies to it
                status.say("📍 مهمة " + (sent + 1));
                int res = pinSend(name);
                if (res == 1) {
                    sent++;
                    log("📍 أرسلت فيلق (" + sent + ")");
                } else if (res == 2) {
                    later.add(spot);
                } else if (res == 3) {
                    goHome();
                    break; // no squad / no stamina
                }
                if (!goHome()) break;
                if (open("radar", "Radar", "Claim All", "task rewards", "Quick Execute") == null) break;
            }
        }
        if (!later.isEmpty()) log("🧟 الفيلق الأول ما فضى للزومبي، تركته");
        return sent;
    }

    /** A radar pin's window as read: Go (if read), the task's short name and its longest line. */
    private static class PinWin {
        Screen p; Screen.Word go; String name = "", title = "";
        boolean task() { return p != null && title.replaceAll("[^A-Za-z]", "").length() >= 6; }
        /** Done, its reward waiting (red dot): Claim / Completed in the window and no Go. */
        boolean finished() {
            if (p == null || go != null) return false;
            for (Screen.Word l : p.lines) {
                if (l.r.centerY() < p.h * 0.55f) continue;
                String t = l.low.replaceAll("[^a-z]", "");
                if (t.startsWith("claim") || t.startsWith("completed") || t.equals("collect")) return true;
            }
            return false;
        }
    }

    /** Taps the pin and reads its window; it slides in, so it reads again until Go shows (3 tries). */
    private PinWin pinRead(int x, int y) {
        tapAt(x, y, "📍 الدبوس");
        PinWin w = new PinWin();
        for (int t = 0; t < 3 && w.go == null; t++) {
            if (t > 0) sleep(900, 1200);
            w.p = look("نافذة الدبوس");
            if (w.p == null) continue;
            for (Screen.Word l : w.p.lines) {
                if (l.r.centerY() > w.p.h * 0.55f && l.low.replaceAll("[^a-z]", "").equals("go")) w.go = l;
                if (l.r.centerY() > w.p.h * 0.6f && l.r.centerY() < w.p.h * 0.8f
                        && l.low.replaceAll("[^a-z]", "").length() > w.title.replaceAll("[^A-Za-z]", "").length()) w.title = l.text;
            }
        }
        // the short name (e.g. "Rare Gold Mine"): the line nearest the window's title row
        if (w.p != null) {
            float bestD = 1e9f;
            for (Screen.Word l : w.p.lines) {
                float cy = l.r.centerY();
                if (cy < w.p.h * 0.68f || cy > w.p.h * 0.76f || l.low.replaceAll("[^a-z]", "").length() < 4) continue;
                float d = Math.abs(cy - w.p.h * 0.73f);
                if (d < bestD) { bestD = d; w.name = l.text; }
            }
        }
        if (!w.name.isEmpty()) log("📍 المهمة: " + w.name);
        else if (!w.title.isEmpty()) log("📍 المهمة: " + w.title);
        return w;
    }

    /** Go in the pin's window (or its usual place when only the task was read). False: closed it, nothing done. */
    private boolean pinGo(PinWin w) {
        if (w.go != null) { tapMid(w.go.r, "Go"); return true; }
        if (w.finished()) { log("المهمة خلصت (فيها Claim)، ما ضغطت"); back(); sleep(700, 1000); return false; }
        if (w.task()) {
            tapAt(w.p.w / 2 + rnd.nextInt(41) - 20, (int) (w.p.h * 0.94f), "Go (مكانه)");
            sleep(1200, 1600);
            Screen after = look("بعد Go");
            if (after != null && after.anyLine("Radar Task", "Fully restore", w.title) == null) return true;
            log("ما نزل على الخريطة"); back(); sleep(700, 1000);
            return false;
        }
        log("ما فيها Go (مو مهمة أو شغالة)"); back(); sleep(700, 1000);
        return false;
    }

    /**
     * On the map after Go: tap the task in the middle, its button, a squad, March.
     * 1 = sent, 2 = zombie waiting for squad 1, 3 = stop (no squad / stamina), 4 = zombie rallied lately, 0 = couldn't.
     */
    private int pinSend(String name) {
        String[] keys = {"axebtn", "digbtn", "planebtn", "zombtn", "swords"};
        boolean any = false;
        for (String k : keys) any |= Shape.taught(svc, k);
        if (!any) { log("ما علمتني أزرار المهام"); status.say("علّمني زر المهمة"); return 0; }
        for (int i = 0; i < 3; i++) {
            check();
            Screen m = look("المهمة على الخريطة");
            if (m == null) continue;
            if (popup(m)) continue;
            tapAt(m.w / 2 + rnd.nextInt(21) - 10, m.h / 2 + rnd.nextInt(21) - 10, "المهمة");
            sleep(500, 800);
            chooseTarget(name);
            Bitmap b = shot();
            if (b == null) continue;
            Shape.Hit h = null;
            String hk = null;
            try {
                for (String k : keys) {
                    if (!Shape.taught(svc, k)) continue;
                    Shape.Hit x = Shape.findNear(svc, k, b, 0.25f, 0.15f);
                    if (x == null || x.score > 1.0) continue;
                    if (h == null || x.score > h.score) { h = x; hk = k; }
                }
            } finally { b.recycle(); }
            if (h != null) log("🔘 زر المهمة (" + hk + "): تطابق " + Math.round(h.score * 100) + "% عند (" + h.x + "," + h.y + ")");
            if (h == null || h.score < 0.70) { log("ما لقيت زر المهمة"); back(); sleep(700, 1000); continue; }
            boolean zombie = hk.equals("zombtn");
            if (zombie && System.currentTimeMillis() < Prefs.p(svc).getLong("zombie_until", 0)) {
                log("🧟 فيه تجمّع على زومبي من قريب، أتركه");
                back(); sleep(700, 1000);
                return 4;
            }
            tapAt(h.x, h.y, zombie ? "🚩 زر العلم" : "🔘 زر المهمة");
            Screen q = squadScreen();
            if (q == null) { back(); sleep(700, 1000); continue; }
            if (tired(q)) return 3;
            if (zombie) {
                q = squadOne(q);
                if (q == null) { log("🧟 الفيلق الأول مو فاضي، أأجل الزومبي دقيقة"); back(); sleep(700, 1000); return 2; }
            } else {
                q = freeSquad(q, 1);
                if (q == null) { log("ما فيه فيلق فاضي"); back(); sleep(700, 1000); return 3; }
            }
            Screen.Word send = sendBtn(q);
            if (send == null) { log("ما لقيت زر الإرسال"); back(); sleep(700, 1000); return 0; }
            tapMid(send.r, "إرسال (" + send.text + ")");
            Screen after = look("بعد الإرسال");
            if (after != null && tired(after)) return 3;
            if (after != null && busy(after)) { back(); sleep(700, 1000); return zombie ? 2 : 3; }
            if (after != null && after.anyLine("Unit Count", "Rally Time") != null) {
                log("شاشة الفيالق للحين مفتوحة، ما انرسل");
                back(); sleep(700, 1000);
                return 0;
            }
            if (zombie) {
                Prefs.p(svc).edit().putLong("zombie_until", System.currentTimeMillis() + 10 * 60_000L).apply();
                inviteAlliance(after);
            }
            return 1;
        }
        return 0;
    }

    /** After a rally: "Invite" next to the red rally icon → the alliance (GUN1) in the list → send. */
    private void inviteAlliance(Screen first) {
        Screen.Word inv = null;
        // it shows for about two seconds only: the screen right after sending first, then quick looks
        for (int i = 0; i < 3 && inv == null; i++) {
            Screen s = i == 0 && first != null ? first : look(i <= 1 ? "بعد الرالي (Invite)" : null);
            if (s == null) continue;
            for (Screen.Word l : s.lines)
                if (l.low.replaceAll("[^a-z]", "").startsWith("invite") && l.r.centerX() > s.w * 0.5f) { inv = l; break; }
        }
        if (inv == null) { log("ما لقيت Invite جنب الرالي"); return; }
        tapMid(inv.r, "📣 Invite");
        sleep(1000, 1400);
        Screen m = look("قائمة الدعوة");
        if (m == null) return;
        Screen.Word gun = null;
        for (Screen.Word l : m.lines) {
            String t = l.low.replaceAll("[^a-z0-9]", "");
            if (t.contains("gun1") || t.contains("guni")) { gun = l; break; }
        }
        if (gun == null) { log("ما لقيت اسم التحالف (GUN1) في القائمة"); back(); sleep(700, 1000); return; }
        tapMid(gun.r, "GUN1");
        sleep(900, 1300);
        Screen a = look("بعد اختيار التحالف");
        if (a != null) {
            Screen.Word ok = a.exact("Send", "Share", "Confirm", "Invite", "OK");
            if (ok != null && ok.r.centerY() > a.h * 0.3f) { tapMid(ok.r, ok.text); sleep(900, 1300); a = look("بعد التأكيد"); }
        }
        log("📣 دعيت التحالف للرالي");
        // the list still up: close it
        if (a != null && (a.line("GUN1") != null || a.line("Guild") != null) && a.line("Rallying") == null) { back(); sleep(700, 1000); }
    }

    /**
     * "Choose a target": two things on the same spot (a player's base on the mine…). Tap the task's own line,
     * or else the first one that isn't a player ("#1133 [TAG] name").
     */
    private void chooseTarget(String name) {
        Screen c = look("بعد ضغط المهمة");
        if (c == null) return;
        Screen.Word head = c.line("Choose a target");
        if (head == null) head = c.line("Choose atarget");
        if (head == null) return;
        String want = name.toLowerCase().replaceAll("[^a-z]", "");
        if (want.length() > 8) want = want.substring(0, 8);
        Screen.Word pick = null, other = null;
        for (Screen.Word l : c.lines) {
            float cy = l.r.centerY();
            if (cy <= head.r.centerY() || cy > head.r.centerY() + c.h * 0.18f) continue;
            String t = l.low.replaceAll("[^a-z]", "");
            if (t.length() < 3) continue;
            if (!want.isEmpty() && t.contains(want)) { pick = l; break; }
            String raw = l.text.trim();
            if (other == null && !raw.startsWith("#") && !raw.startsWith("[") && !raw.startsWith("(") && !t.startsWith("h1133"))
                other = l;
        }
        if (pick == null) pick = other;
        if (pick == null) { log("نافذة Choose a target وما عرفت أختار"); return; }
        if (pick.low.contains("onfirm")) // the row and its Confirm button were read as one line: tap the button end
            tapAt(pick.r.right - pick.r.width() / 10, pick.r.centerY(), "🎯 الهدف (" + pick.text + ")");
        else tapMid(pick.r, "🎯 الهدف (" + pick.text + ")");
        sleep(700, 1000);
    }

    /** The send button of the squad screen: March or Rally, never the "Quickstride - Quick March" tactics card. */
    private Screen.Word sendBtn(Screen q) {
        Screen.Word loose = null;
        for (Screen.Word l : q.lines) {
            String t = l.low.replaceAll("[^a-z]", "");
            if (t.contains("quickstride") || t.contains("tactic") || t.contains("quickmarch")) continue;
            if (t.equals("march") || t.equals("rally")) return l;
            if (loose == null && (t.equals("confirm") || t.equals("deploy"))) loose = l;
        }
        return loose;
    }

    /** Squad 1 only: its tab in the bottom bar, and March without the busy note. Null if it's out. */
    private Screen squadOne(Screen q) {
        Screen.Word tab = null;
        for (Screen.Word l : q.lines) {
            String t = l.text.trim();
            if (t.startsWith("1") && (t.length() == 1 || !Character.isDigit(t.charAt(1)))
                    && l.r.centerY() > q.h * 0.86f && l.r.centerY() < q.h * 0.95f) { tab = l; break; }
        }
        if (tab == null) {
            // the chosen tab is highlighted and often isn't read: a plain "2" in the row means 1 is the chosen one
            boolean two = false;
            for (Screen.Word l : q.lines) {
                if (l.r.centerY() <= q.h * 0.86f || l.r.centerY() >= q.h * 0.95f) continue;
                if (l.text.trim().equals("2")) two = true;
            }
            if (two && sendBtn(q) != null && !busy(q)) { log("رقم 1 ما انقرى (مختار)، و2 فاضي جنبه: الفيلق 1 هو المختار"); return q; }
            log("ما قريت رقم الفيلق 1، ما أرسلت");
            return null;
        }
        if (!tab.text.trim().equals("1")) { log("الفيلق 1 طالع (" + tab.text.trim() + ")"); return null; }
        tapMid(tab.r, "الفيلق 1");
        Screen r = look("بعد اختيار الفيلق 1");
        return r != null && sendBtn(r) != null && !busy(r) ? r : null;
    }

    private int staminaUses;

    /** The number in a line like "You can complete 3 tasks" / "8 task rewards can be claimed", or 0. */
    private int countIn(Screen s, String words) {
        Screen.Word l = s.line(words);
        if (l == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(l.text);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** The "REGAIN STAMINA" window. */
    private boolean regain(Screen s) {
        return s != null && (s.line("REGAIN STAMINA") != null || s.line("Stamina point recovers") != null);
    }

    /** Uses stamina items: a "Use" button (first the upper one, then the lower), never "Buy". Then closes the window. */
    private boolean refill(Screen s) {
        if (staminaUses >= 6) { log("خلصت محاولات الستامينا (6)، وقفت"); status.say("خلصت أغراض الستامينا"); back(); sleep(700, 1000); return false; }
        java.util.List<Screen.Word> uses = new java.util.ArrayList<>();
        for (Screen.Word l : s.lines) if (l.low.replaceAll("[^a-z]", "").equals("use")) uses.add(l);
        if (uses.isEmpty()) { log("شاشة الستامينا بدون زر Use، وقفت"); back(); sleep(700, 1000); return false; }
        uses.sort((a, b) -> Integer.compare(a.r.centerY(), b.r.centerY()));
        Screen.Word u = uses.get(Math.min(staminaUses, uses.size() - 1));
        staminaUses++;
        tapMid(u.r, "⚡ Use ستامينا (" + staminaUses + ")");
        sleep(1000, 1500);
        Screen a = look("بعد Use");
        // a quantity / confirm window on top
        if (a != null && !regain(a)) {
            Screen.Word ok = a.exact("Use", "Confirm", "OK");
            if (ok != null) { tapMid(ok.r, ok.text); sleep(1000, 1500); a = look("بعد تأكيد Use"); }
        }
        if (a != null && regain(a)) { back(); sleep(800, 1200); } // close it, back to the radar
        return true;
    }

    /**
     * Radar task of my own digger ("Dig Up Treasure") or broken plane ("Test Flight"), the first one found:
     * 1) its message to the alert group, 2) back to the radar, the task, Go at the bottom,
     * 3) tap it on the map, its button (shovel / gear), a free squad, March,
     * 4) watch the countdown on that button; from 3 s, tap it fast until it's gone, 5) home.
     */
    private void radarTasks(Screen s) {
        if (s == null) return;
        Screen.Word t = radarTask(s);
        if (t == null) { log("ما فيه مهمة حفار ولا طيارة في الرادار"); return; }
        boolean dig = t.low.replace(" ", "").contains("dig");
        String what = dig ? "🚜 مهمة الحفار" : "✈️ مهمة الطيارة";
        log("لقيت " + what + " في الرادار");

        // 1) the message first
        status.say(dig ? "🚜 عندي كنز، أرسل للقروب" : "✈️ عندي طيارة، أرسل للقروب");
        sendToGroup(Prefs.alertGroup(svc), dig ? Prefs.radarDigMessage(svc) : Prefs.radarPlaneMessage(svc));

        // 2) back to the radar, the same task, Go
        if (!goHome()) return;
        s = open("radar", "Radar", "Claim All", "task rewards");
        t = s == null ? null : radarTask(s);
        if (t == null) { log("رجعت للرادار وما لقيت المهمة"); return; }
        tapMid(t.r, what);
        Screen p = look("نافذة " + what);
        Screen.Word go = null;
        if (p != null) for (Screen.Word l : p.lines)
            if (l.r.centerY() > p.h * 0.55f && l.low.replaceAll("[^a-z]", "").equals("go")) go = l;
        if (go == null) { log("ما لقيت زر Go تحت"); back(); sleep(700, 1000); return; }
        tapMid(go.r, "Go");
        Prefs.p(svc).edit().putLong("own_until", System.currentTimeMillis() + 15 * 60_000L).apply();
        sleep(2500, 3500); // the map flies to it

        // 3) share it, then the squad
        int[] at = radarSend(dig, true);
        if (at == null) return;
        log(what + ": أرسلت فيلق");

        // 4) the countdown on the button, then fast taps
        grab(dig, at[0], at[1]);
        goHome();
    }

    private Screen.Word radarTask(Screen s) {
        Screen.Word w = s.anyLine("Dig Up Treasure", "DigUpTreasure", "Dig Up", "Treasure", "Test Flight", "TestFlight");
        if (w != null) return w;
        // by the task icons the user taught on the radar screen
        Bitmap b = shot();
        if (b == null) return null;
        try {
            for (String k : new String[]{"rdig", "rplane"}) {
                if (!Shape.taught(svc, k)) continue;
                Shape.Hit h = Shape.find(svc, k, b, 0.05f, 0.95f, 0f, 1f);
                if (h == null) continue;
                log("🎯 " + (k.equals("rdig") ? "مهمة الحفار" : "مهمة الطيارة") + " في الرادار: تطابق " + Math.round(h.score * 100) + "% عند (" + h.x + "," + h.y + ")");
                if (h.score < 0.80 || h.score > 1.0) continue;
                int r = Math.max(10, Math.round(b.getWidth() * 0.02f));
                return new Screen.Word(k.equals("rdig") ? "Dig Up Treasure" : "Test Flight", new Rect(h.x - r, h.y - r, h.x + r, h.y + r));
            }
        } finally { b.recycle(); }
        return null;
    }

    /** The share mark at the top right of the shovel / gear window: posts the dig in chat; picks "field gun" if asked. */
    private boolean share() {
        if (!Shape.taught(svc, "sharebtn")) { log("ما علمتني زر المشاركة، أكمل بدونها"); return false; }
        Bitmap b = shot();
        if (b == null) return false;
        Shape.Hit h;
        try { h = Shape.findNear(svc, "sharebtn", b, 0.15f, 0.12f); } finally { b.recycle(); }
        if (h != null) log("🎯 زر المشاركة: تطابق " + Math.round(h.score * 100) + "% عند (" + h.x + "," + h.y + ")");
        if (h == null || h.score < 0.70 || h.score > 1.0) { log("ما لقيت زر المشاركة"); return false; }
        tapAt(h.x, h.y, "📣 مشاركة");
        for (int i = 0; i < 3; i++) {
            Screen s = look("نافذة المشاركة");
            if (s == null) break;
            Screen.Word g = s.line("field gun");
            if (g == null) g = s.line("fieldgun");
            if (g != null) { tapMid(g.r, "قروب field gun"); continue; }
            Screen.Word ok = s.exact("Send", "Share", "Confirm", "OK");
            if (ok != null && !s.has("March")) { tapMid(ok.r, ok.text); continue; }
            break;
        }
        log("📣 شاركت الحفار");
        return true;
    }

    /**
     * Stays at the digger / plane until the share is taken: reads the dig (or repair) time in its window,
     * it drops fast as allies join; from 3 s down, taps the button fast until it goes. 2.5 hours at most.
     */
    private void grab(boolean dig, int bx, int by) {
        String key = dig ? "digbtn" : "planebtn";
        long end = System.currentTimeMillis() + 150 * 60_000L;
        long lastShot = 0, lostSince = 0;
        int lost = 0, lastLeft = -1;
        digLast = -1;
        while (System.currentTimeMillis() < end) {
            check();
            // one screenshot a second at most: faster ones fail
            long gap = System.currentTimeMillis() - lastShot;
            if (gap < 1000) try { Thread.sleep(1000 - gap); } catch (InterruptedException e) { throw new Stop(); }
            lastShot = System.currentTimeMillis();
            Bitmap b = svc.grab();
            if (b == null) continue;
            int left;
            Screen s;
            try { s = Screen.readAsIs(b); } catch (Exception e) { b.recycle(); continue; }
            try {
                left = digTime(s);
                // the button itself: follow it if it moved
                if (Shape.taught(svc, key)) {
                    Shape.Hit h = Shape.findNear(svc, key, b, 0.25f, 0.15f);
                    if (h != null && h.score >= 0.75 && h.score <= 1.0) { bx = h.x; by = h.y; }
                }
            } finally { b.recycle(); }
            if (s.anyLine("CONGRATULATIONS", "X2 REWARDS", "REWARDS!") != null || (s.has("Despawns") && (s.has("Dig Site") || s.has("Drone")))) {
                log("🎁 أخذت نصيبي من " + (dig ? "الحفار" : "الطيارة"));
                status.say("🎁 أخذت نصيبي");
                back(); sleep(700, 1000);
                return;
            }
            if (left < 0) {
                // it was in its last minute and the site is gone: the dig is over
                if (lastLeft >= 0 && lastLeft <= 60 && siteX < 0) {
                    log("🎁 " + (dig ? "الحفار" : "الطيارة") + " خلص واختفى");
                    return;
                }
                if (lost == 0) lostSince = System.currentTimeMillis();
                if (System.currentTimeMillis() - lostSince > 120_000L) {
                    log("ما لقيت " + (dig ? "الحفار" : "الطيارة") + " دقيقتين، رجعت");
                    return;
                }
                lost++;
                if (lost == 1 || lost % 10 == 0) log("👁 عند " + (dig ? "الحفار" : "الطيارة") + " (ما لقيت الوقت):" + s.dump());
                if (lost % 3 == 0) reshowDig(s, dig);
                continue;
            }
            lost = 0;
            digLast = left;
            // tap the digger itself when its window isn't up
            int tx = bx, ty = by;
            boolean win = s.has("Digging") || s.has("Repair") || s.has("Rate");
            if (!win && siteX >= 0) { tx = siteX; ty = siteY - (int) (s.h * 0.03f); }
            if (left != lastLeft && (left <= 60 || left % 60 == 0 || lastLeft < 0)) {
                status.say("⏳ " + fmt(left));
                if (lastLeft < 0 || left / 300 != lastLeft / 300) log("⏳ وقت " + (dig ? "الحفر" : "الطيارة") + ": " + fmt(left));
            }
            lastLeft = left;
            if (left > 4) {
                if (left > 120) sleep(4000, 6000);
                else if (left > 15) sleep(1500, 2500);
                continue;
            }
            log("⏱ باقي " + left + " ثانية، أضغط بسرعة");
            status.say("🔥 أضغط!");
            bx = tx; by = ty;
            long stopAt = System.currentTimeMillis() + 25_000L, nextCheck = System.currentTimeMillis() + 5000L;
            int taps = 0;
            while (System.currentTimeMillis() < stopAt) {
                check();
                Path p = new Path();
                p.moveTo(bx + rnd.nextInt(11) - 5, by + rnd.nextInt(11) - 5);
                gesture(p, 40 + rnd.nextInt(30));
                taps++;
                try { Thread.sleep(90 + rnd.nextInt(60)); } catch (InterruptedException e) { throw new Stop(); }
                if (System.currentTimeMillis() > nextCheck) {
                    nextCheck = System.currentTimeMillis() + 3000L;
                    Bitmap c = svc.grab();
                    if (c == null) continue;
                    Shape.Hit h;
                    Screen cs = null;
                    try {
                        h = Shape.findNear(svc, key, c, 0.06f, 0.04f);
                        try { cs = Screen.readAsIs(c); } catch (Exception e) { cs = null; }
                    } finally { c.recycle(); }
                    boolean siteGone = cs != null && digTime(cs) < 0 && siteX < 0;
                    boolean btnGone = h == null || h.score < 0.5;
                    if (siteGone && btnGone) { log("الحفار اختفى"); break; }
                }
            }
            log("🎁 ضغطت " + taps + " مرة على " + (dig ? "الكنز" : "الطيارة"));
            return;
        }
        log("مرّت ساعتين ونص وما خلص، رجعت");
    }

    private static String fmt(int secs) {
        return secs >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
                : String.format(java.util.Locale.US, "%02d:%02d", secs / 60, secs % 60);
    }

    /** The dig / repair time in the window around the middle of the map (hh:mm:ss or mm:ss only), or -1. */
    /** Where the "…'s Dig Site" / drone name was last seen (screen px), -1 if not on this screen. */
    private int siteX = -1, siteY = -1;
    /** The last dig time read (seconds), so a bare "55" over the site is only trusted near the end. */
    private int digLast = -1;

    private int digTime(Screen s) {
        siteX = -1; siteY = -1;
        Screen.Word site = null;
        float sd = 1e9f;
        for (Screen.Word x : s.lines) {
            String l = x.low.replaceAll("[^a-z]", "");
            if (!(l.contains("digsite") || l.contains("drone"))) continue;
            float d = Math.abs(x.r.centerX() - s.w / 2f) + Math.abs(x.r.centerY() - s.h / 2f);
            if (d < sd) { sd = d; site = x; }
        }
        java.util.regex.Pattern t = java.util.regex.Pattern.compile("(?<![0-9])(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?![0-9])");
        // the dig window: the time left sits next to its title ("Dig Up Treasure  00:00:19")
        Screen.Word title = s.anyLine("Dig Up Treasure", "Test Flight", "Repair");
        if (title != null && (s.has("Digging") || s.has("Rate"))) {
            for (Screen.Word x : s.lines) {
                if (Math.abs(x.r.centerY() - title.r.centerY()) > s.h * 0.05f || x.r.centerX() > s.w * 0.6f) continue;
                java.util.regex.Matcher m = t.matcher(x.text.replace('O', '0').replace('o', '0').replace('B', '8').replace(" ", ""));
                if (!m.find() || m.group(3) == null) continue;
                int a = Integer.parseInt(m.group(1)), b2 = Integer.parseInt(m.group(2)), c3 = Integer.parseInt(m.group(3));
                if (b2 > 59 || c3 > 59) continue;
                int secs = a * 3600 + b2 * 60 + c3;
                if (secs <= 3 * 3600) {
                    for (Screen.Word y : s.lines) {
                        String l = y.low.replaceAll("[^a-z]", "");
                        if (l.contains("digsite") || l.contains("drone")) { siteX = y.cx(); siteY = y.r.centerY(); break; }
                    }
                    return secs;
                }
            }
        }
        if (site != null) {
            siteX = site.cx(); siteY = site.r.centerY();
            // the time floats just over the name: "02:06", then only the seconds ("55") under a minute
            int over = -1;
            float od = 1e9f;
            for (Screen.Word x : s.lines) {
                float cx = x.r.centerX(), cy = x.r.centerY();
                if (Math.abs(cx - siteX) > s.w * 0.08f || cy >= siteY || cy < siteY - s.h * 0.16f) continue;
                String c = x.text.replace('O', '0').replace('o', '0').replace('B', '8').replace(" ", "");
                int secs = -1;
                java.util.regex.Matcher m = t.matcher(c);
                if (m.find()) {
                    int a = Integer.parseInt(m.group(1)), b2 = Integer.parseInt(m.group(2));
                    if (b2 > 59) continue;
                    if (m.group(3) != null) { int c3 = Integer.parseInt(m.group(3)); if (c3 > 59) continue; secs = a * 3600 + b2 * 60 + c3; }
                    else secs = a * 60 + b2;
                } else if (c.matches("\\d{1,2}") && Integer.parseInt(c) <= 59 && (digLast < 0 || digLast <= 90)) {
                    secs = Integer.parseInt(c);
                }
                if (secs < 0 || secs > 3 * 3600) continue;
                float d = siteY - cy;
                if (d < od) { od = d; over = secs; }
            }
            if (over >= 0) return over;
        }
        int best = -1;
        boolean near = s.has("Digging") || s.has("Repair") || s.has("Rate") || s.has("Dig Up") || s.has("Test Flight");
        // otherwise only inside the dig / repair window
        if (!near) return -1;
        for (Screen.Word x : s.lines) {
            float cx = x.r.centerX(), cy = x.r.centerY();
            if (cx < s.w * 0.25f || cx > s.w * 0.75f || cy < s.h * 0.30f || cy > s.h * 0.60f) continue;
            String c = x.text.replace('O', '0').replace('o', '0').replace('B', '8').replace(" ", "");
            java.util.regex.Matcher m = t.matcher(c);
            if (!m.find()) continue;
            int a = Integer.parseInt(m.group(1)), b2 = Integer.parseInt(m.group(2));
            if (b2 > 59) continue;
            int secs;
            if (m.group(3) != null) { int c3 = Integer.parseInt(m.group(3)); if (c3 > 59) continue; secs = a * 3600 + b2 * 60 + c3; }
            else secs = a * 60 + b2;
            if (secs > 3 * 3600) continue; // not the dig (an event's countdown)
            if (best < 0 || secs < best) best = secs;
        }
        return best;
    }

    /** The dig window went away: close a wrong window (a player's card), then tap the "…'s Dig Site" name. */
    private void reshowDig(Screen s, boolean dig) {
        if (s.has("Kills") && s.has("Power")) { back(); sleep(700, 1000); return; }
        if (popup(s)) return;
        Screen.Word site = null;
        float best = 1e9f;
        for (Screen.Word l : s.lines) {
            String t = l.low.replaceAll("[^a-z]", "");
            boolean hit = dig ? (t.contains("digsite") || t.contains("digs")) : (t.contains("testdrone") || t.contains("drone"));
            if (!hit) continue;
            float d = Math.abs(l.r.centerX() - s.w / 2f) + Math.abs(l.r.centerY() - s.h / 2f);
            if (d < best) { best = d; site = l; }
        }
        // no name on the screen: don't tap blind (it opens buildings, skills…)
        if (site == null) return;
        tapAt(site.cx(), site.r.top - (int) (s.h * 0.03f), dig ? "الحفار (من اسمه)" : "الطيارة (من اسمها)");
        sleep(800, 1200);
    }

    /** On the map after Go: taps the digger / plane in the middle, its picture button, a free squad, March. */
    private int[] radarSend(boolean dig, boolean doShare) {
        String key = dig ? "digbtn" : "planebtn";
        String name = dig ? "زر الحفر (الفاس)" : "زر الطيارة (الترس)";
        if (!Shape.taught(svc, key)) {
            log("ما علمتني " + name + " (ضغطة مطوّلة على الفقاعة ← علّمني " + name + " وهو طالع)");
            status.say("علّمني " + name);
            return null;
        }
        for (int i = 0; i < 3; i++) {
            check();
            Screen m = look("على الخريطة");
            if (m == null) continue;
            if (popup(m)) continue;
            tapAt(m.w / 2 + rnd.nextInt(21) - 10, m.h / 2 + rnd.nextInt(21) - 10, dig ? "الحفار" : "الطيارة");
            sleep(500, 800);
            Bitmap b = shot();
            if (b == null) continue;
            Shape.Hit h;
            try { h = Shape.findNear(svc, key, b, 0.25f, 0.15f); } finally { b.recycle(); }
            if (h != null) log("🎯 " + name + ": تطابق " + Math.round(h.score * 100) + "% عند (" + h.x + "," + h.y + ")");
            if (h == null || h.score < 0.70 || h.score > 1.0) { log("ما لقيت " + name); back(); sleep(700, 1000); continue; }
            tapAt(h.x, h.y, name);
            int[] at = {h.x, h.y};
            if (doShare && share()) {
                // back to the same window for the squad
                Screen w = look("بعد المشاركة");
                if (w == null || !w.has("March")) {
                    tapAt(m.w / 2 + rnd.nextInt(21) - 10, m.h / 2 + rnd.nextInt(21) - 10, dig ? "الحفار" : "الطيارة");
                    sleep(500, 800);
                    tapAt(at[0], at[1], name);
                }
            }
            Screen q = squadScreen();
            if (q == null) { back(); sleep(700, 1000); continue; }
            if (tired(q)) return null;
            q = freeSquad(q, 1);
            if (q == null) { log("ما فيه فيلق فاضي"); back(); sleep(700, 1000); return null; }
            Screen.Word send = sendBtn(q);
            if (send == null) { log("ما لقيت زر الإرسال"); back(); sleep(700, 1000); return null; }
            tapMid(send.r, "إرسال (" + send.text + ")");
            Screen after = look("بعد الإرسال");
            if (after != null && (tired(after) || busy(after))) { back(); sleep(700, 1000); return null; }
            if (after != null && after.anyLine("Unit Count", "Rally Time") != null) { log("شاشة الفيالق للحين مفتوحة، ما انرسل"); back(); sleep(700, 1000); return null; }
            return at;
        }
        return null;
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
        recenter();
        // a 3 × 3 walk around the middle: here, right, down, left, left, up, up, right, right
        float S = 0.8f;
        float[][] drags = {{0, 0}, {-S, 0}, {0, -S}, {S, 0}, {S, 0}, {0, S}, {0, S}, {-S, 0}, {-S, 0}};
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

    // ================================================================== group message

    /** Chat → Private → the group (by its English name) → writes the message and sends it. Its own button. */
    void groupMessage() {
        String group = Prefs.group(svc), msg = Prefs.message(svc);
        log("===== رسالة القروب: " + group + " =====");
        status.say("رسالة القروب");
        sendToGroup(group, msg);
    }

    /** Taps the Alliance help fist, somewhere inside it, not always the middle. */
    void help(int x, int y) {
        int r = 25;
        tapAt(x + rnd.nextInt(2 * r + 1) - r, y + rnd.nextInt(2 * r + 1) - r, "🤝 مساعدة التحالف");
        log("🤝 ساعدت التحالف");
        status.say(null);
    }

    /** A notice sits in the bubble spot above the chat bar: open it, come back, and centre the base again. */
    void clearBubble(int x, int y) {
        log("===== 🔔 فتح تنبيه الفقاعة =====");
        status.say("🔔 أفتح التنبيه");
        tapAt(x, y, "التنبيه");
        sleep(1200, 1700);
        luckyGift();
        goHome();
        recenter();
        status.say(null);
    }

    /** In the chat the notice opened: taps the newest yellow "Lucky Gift" box; the gift opens by itself. */
    private void luckyGift() {
        Screen s = look("الشات بعد التنبيه");
        if (s == null) return;
        Screen.Word best = null;
        for (Screen.Word l : s.lines) {
            String c = l.low.replaceAll("[^a-z]", "");
            if (!c.contains("luckygift") || c.contains("sent")) continue;
            if (l.r.centerY() > s.h * 0.90f) continue; // not the chat bar at the bottom
            if (best == null || l.r.centerY() > best.r.centerY()) best = l;
        }
        if (best == null) { log("ما فيه مستطيل Lucky Gift"); return; }
        tapMid(best.r, "🎁 Lucky Gift");
        sleep(2000, 2800);
        look("بعد فتح الهدية");
        log("🎁 فتحت Lucky Gift");
    }

    /** An alert came up (dig / plane): its message to the alert group. */
    void alertMessage(String kind) {
        boolean dig = kind.equals("dig");
        String group = Prefs.alertGroup(svc), msg = dig ? Prefs.digMessage(svc) : Prefs.planeMessage(svc);
        if (Prefs.p(svc).getBoolean("alert_msg_on", true)) {
            log("===== " + (dig ? "🚜 رسالة الحفار" : "✈️ رسالة الطيارة") + " ← " + group + " =====");
            status.say(dig ? "🚜 جا حفار، أرسل للقروب" : "✈️ طيارة معطلة، أرسل للقروب");
            sendToGroup(group, msg);
        } else log((dig ? "🚜 حفار" : "✈️ طيارة") + " تحالف: الرسالة طافية، أروح أشارك على طول");
        joinOthers(dig);
    }

    /**
     * An ally's digger / plane in the alliance chat: tap its line (the map flies to it), the shovel / gear button,
     * a free squad, March, then the countdown and fast taps to take a share. Never the same one twice.
     */
    private void joinOthers(boolean dig) {
        String what = dig ? "🚜 حفار التحالف" : "✈️ طيارة التحالف";
        log("===== " + what + ": أروح أشارك =====");
        if (!goHome()) return;
        Screen s = look("القاعدة");
        if (s == null) return;
        Screen.Word bar = s.anyLine("Breaking News", "System", "Notice");
        int x = bar != null ? bar.cx() : (int) (s.w * 0.45f);
        int y = bar != null ? bar.r.top - (int) (s.h * 0.012f) : (int) (s.h * 0.915f);
        tapAt(x + rnd.nextInt(21) - 10, y, "مقبض الشات");
        sleep(1200, 1600);
        Screen.Word line = null;
        boolean tabbed = false;
        for (int i = 0; i < 5 && line == null; i++) {
            Screen c = look("شات التحالف");
            if (c == null) continue;
            // the Alliance tab at the top
            if (i == 0 || (i == 2 && !tabbed)) {
                Screen.Word tab = null;
                for (Screen.Word l : c.lines) {
                    if (l.r.centerY() > c.h * 0.15f || !l.low.contains("alliance")) continue;
                    if (l.low.contains("announcement")) continue;
                    if (tab == null || l.low.replaceAll("[^a-z]", "").equals("alliance")) tab = l;
                }
                if (tab != null) {
                    tabbed = true;
                    String low = tab.low;
                    if (low.replaceAll("[^a-z]", "").equals("alliance")) tapMid(tab.r, "تبويب Alliance");
                    else {
                        // read stuck to its neighbour ("World Alliance"): tap where the word sits in the line
                        float at = (low.indexOf("alliance") + 4f) / Math.max(1, low.length());
                        tapAt(tab.r.left + Math.round(tab.r.width() * at), tab.r.centerY(), "تبويب Alliance (ملصوق)");
                    }
                    sleep(900, 1300);
                    continue;
                }
            }
            // the newest (lowest) dig / plane line, not mine
            for (Screen.Word l : c.lines) {
                String t = l.low.replaceAll("[^a-z]", "");
                if (l.r.centerY() < c.h * 0.15f || l.r.centerY() > c.h * 0.9f) continue;
                boolean hit = dig ? (t.contains("digup") || t.contains("uptreasure")) : (t.contains("testflight") || t.contains("flightfail"));
                if (hit && (line == null || l.r.centerY() > line.r.centerY())) line = l;
            }
            if (line == null) sleep(600, 900);
        }
        if (line == null) { log("ما لقيت رسالة " + what + " في الشات"); goHome(); return; }
        // the coordinates (X:… Y:…) on the line or the one under it: the same dig twice is skipped
        String key = line.text.replaceAll("[^0-9A-Za-z]", "");
        if (key.equals(Prefs.p(svc).getString("joined_last", ""))) { log("هذا " + what + " شاركت فيه قبل"); goHome(); return; }
        tapAt(line.r.left + line.r.width() / 3, line.r.centerY(), what);
        sleep(3000, 4000); // the map flies to it
        Screen m = look("بعد ضغط الرسالة");
        if (m != null && m.line("Send a message") != null) { log("ما انتقلت الخريطة"); goHome(); return; }
        Prefs.p(svc).edit().putString("joined_last", key).apply();
        int[] at = radarSend(dig, false);
        if (at == null) { goHome(); return; }
        log(what + ": أرسلت فيلق");
        grab(dig, at[0], at[1]);
        goHome();
    }

    private void sendToGroup(String group, String msg) { sendToGroup(group, msg, false); }

    /** Opens the group in Private and writes the message; with stay it remains there. False if the group wasn't reached. */
    private boolean sendToGroup(String group, String msg, boolean stay) {
        if (group.isEmpty() || msg.isEmpty()) { status.say("اكتب اسم القروب والرسالة في التطبيق"); return false; }
        if (!openPrivate()) return false;
        String want = group.toLowerCase().replaceAll("[^a-z0-9]", "");
        Rect g = null;
        for (int i = 0; i < 6 && g == null; i++) {
            Screen l = look("قائمة الخاص");
            if (l == null) continue;
            for (Screen.Word w : l.lines)
                if (w.low.replaceAll("[^a-z0-9]", "").contains(want)) { g = w.r; break; }
            if (g == null) { swipe(l.w / 2, (int) (l.h * 0.70f), l.w / 2, (int) (l.h * 0.35f)); sleep(700, 1000); }
        }
        if (g == null) { log("ما لقيت القروب " + group); status.say("ما لقيت القروب"); goHome(); return false; }
        tapMid(g, group);
        writeAndSend(msg, stay);
        return true;
    }

    /**
     * Before my own digger / plane: ask the group (in Arabic, answers in English) and wait up to 3 minutes.
     * Anyone's yes → "let's go" and true; a no, or nobody → "another time", no asking again for 30 minutes, false.
     */
    /** The menu's test: the whole ask-and-wait with the group, no treasure, no 30-minute hold. */
    void askTest() {
        log("===== 🧪 تجربة سؤال الشباب =====");
        boolean ok = askGroup(true, true);
        log("🧪 نتيجة التجربة: " + (ok ? "وافقوا، كان بنزل الكنز" : "ما وافقوا، كان بيلغي"));
        status.say(ok ? "🧪 وافقوا ✅" : "🧪 ما وافقوا ❌");
        goHome();
    }

    private boolean askGroup(boolean dig) { return askGroup(dig, false); }

    private boolean askGroup(boolean dig, boolean test) {
        long now = System.currentTimeMillis();
        long block = Prefs.p(svc).getLong("ask_block_until", 0);
        if (!test && now < block) { log("سألت القروب قبل شوي وما وافقوا، أأجل " + (dig ? "الكنز" : "الطيارة") + " (" + (block - now) / 60000 + " دقيقة)"); return false; }
        String group = Prefs.alertGroup(svc);
        status.say(dig ? "🚜 أسأل الشباب عن الكنز" : "✈️ أسأل الشباب عن الطيارة");
        log("===== 💬 أسأل " + group + " قبل " + (dig ? "الكنز" : "الطيارة") + " =====");
        if (!sendToGroup(group, Prefs.str(svc, dig ? "ask_dig" : "ask_plane", dig ? Prefs.DEF_ASK_DIG : Prefs.DEF_ASK_PLANE), true)) return false;
        String[] yes = {"yes", "yess", "yep", "yeah", "ok", "okay", "okey", "yalla", "yala", "ready", "here", "go", "tm", "tamam", "done", "sure"};
        String[] no = {"no", "nope", "wait", "later", "notnow", "stop", "dont", "nah"};
        long end = now + 3 * 60_000L;
        boolean askedEnglish = false;
        int answer = 0; // 1 yes, -1 no
        String who = "";
        java.util.Set<String> seen = new java.util.HashSet<>();
        while (System.currentTimeMillis() < end && answer == 0) {
            check();
            status.say("⏳ أنتظر رد الشباب");
            sleep(4000, 5000);
            Screen c = look("القروب (أنتظر الرد)");
            if (c == null) continue;
            // my last line (the newest of mine), then what others wrote under it
            // nothing under the message box counts: the keyboard and its suggestions (no, not, nice…) sit there
            Screen.Word box = c.line("Send a message");
            float bottom = box != null ? box.r.top : c.h * 0.9f;
            float mine = -1;
            for (Screen.Word l : c.lines) {
                String t = l.low.replaceAll("[^a-z0-9]", "");
                if ((t.contains("quad07") || t.contains("squadai")) && l.r.centerY() < bottom) mine = Math.max(mine, l.r.centerY());
            }
            if (mine < 0) continue;
            String header = "";
            boolean other = false, unread = false;
            // OCR lines are not in screen order: sort them top → bottom so a name comes before its reply
            java.util.List<Screen.Word> rows = new java.util.ArrayList<>(c.lines);
            java.util.Collections.sort(rows, (a, b) -> Float.compare(a.r.centerY(), b.r.centerY()));
            for (Screen.Word l : rows) {
                float cy = l.r.centerY();
                if (cy <= mine + c.h * 0.01f || cy >= bottom) continue;
                String raw = l.text.trim(), t = l.low.replaceAll("[^a-z0-9 ]", " ").trim();
                String letters = t.replaceAll("[^a-z]", "");
                if (letters.contains("lv") && (raw.contains("[") || raw.contains("(") || letters.contains("vip"))) { header = raw; other = true; continue; }
                if (raw.matches("[0-9: ]+")) continue; // the time stamp
                // the others write on the left; my own lines are on the right
                boolean left = l.r.centerX() < c.w * 0.55f;
                if (!other && !left) continue;
                if (raw.length() < 2) continue;
                boolean hit = false;
                for (String w : t.split(" +")) {
                    for (String y : yes) if (w.equals(y)) { answer = 1; hit = true; break; }
                    if (hit) break;
                    for (String n : no) if (w.equals(n)) { answer = -1; hit = true; break; }
                    if (hit) break;
                }
                if (seen.add(raw)) log("💬 رد: «" + raw + "»" + (header.isEmpty() ? "" : " من " + header) + " ← " + (answer == 1 ? "موافق" : answer == -1 ? "ينتظر" : "ما فهمته"));
                if (hit) { who = header + ": " + raw; break; }
                unread = true;
            }
            if (answer == 0 && unread && !askedEnglish) {
                askedEnglish = true;
                log("💬 أحد رد بكلام ما أفهمه، أطلب منهم الإنجليزي");
                writeAndSend(Prefs.str(svc, "ask_english", Prefs.DEF_ENGLISH), true);
            }
        }
        if (answer == 1) {
            log("💬 وافقوا (" + who + ")");
            writeAndSend(Prefs.str(svc, dig ? "go_dig" : "go_plane", dig ? Prefs.DEF_GO_DIG : Prefs.DEF_GO_PLANE), false);
            return true;
        }
        log(answer == -1 ? "💬 قالوا ننتظر (" + who + ")" : "💬 ما رد أحد خلال 3 دقايق");
        writeAndSend(Prefs.str(svc, "ask_cancel", Prefs.DEF_CANCEL), false);
        if (!test) Prefs.p(svc).edit().putLong("ask_block_until", System.currentTimeMillis() + 30 * 60_000L).apply();
        return false;
    }

    /** From the base: the chat bar at the bottom → the Private tab. Tries twice. */
    private boolean openPrivate() {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (!goHome()) return false;
            Screen s = look("القاعدة");
            if (s == null) return false;
            // the small handle just above the chat lines: the lines themselves can be links (Dig Up Treasure…)
            Screen.Word bar = s.anyLine("Breaking News", "System", "Notice");
            int x = bar != null ? bar.cx() : (int) (s.w * 0.45f);
            int y = bar != null ? bar.r.top - (int) (s.h * 0.012f) : (int) (s.h * 0.915f);
            tapAt(x + rnd.nextInt(21) - 10, y, "مقبض الشات");
            sleep(900, 1300);
            Screen c = null;
            for (int i = 0; i < 4 && (c == null || c.line("Private") == null); i++) { sleep(500, 800); c = look("الشات"); }
            Screen.Word priv = c == null ? null : c.line("Private");
            if (priv != null) {
                for (int k = 0; k < 2; k++) {
                    tapMid(priv.r, "Private");
                    sleep(900, 1300);
                    Screen p = look("بعد Private");
                    if (p == null || p.anyLine("Groups", "Search by Username", "Multi-Select", "Season7") != null) return true;
                    log("قائمة الخاص ما انفتحت، أضغط Private مرة ثانية");
                    Screen.Word again = p.line("Private");
                    if (again != null) priv = again;
                }
                log("ما انفتحت قائمة الخاص، أرجع وأعيد");
                continue;
            }
            log("ما انفتح الشات، أرجع وأعيد");
        }
        log("ما لقيت Private");
        status.say("ما لقيت الخاص");
        return false;
    }

    /** Inside a conversation: types the message in the box and sends it, then back to the base. */
    private void writeAndSend(String msg) { writeAndSend(msg, false); }

    /** Same; with stay it remains in the conversation afterwards (waiting for answers). */
    private void writeAndSend(String msg, boolean stay) {
        java.util.regex.Matcher lm = java.util.regex.Pattern.compile("[A-Za-z]{4,}").matcher(msg);
        mark = lm.find() ? lm.group().toLowerCase() : null;
        sleep(900, 1300);
        Screen ch = look("المحادثة");
        Screen.Word box = ch == null ? null : ch.anyLine("Send a message", "Send a", "message");
        if (box != null) tapMid(box.r, "خانة الرسالة");
        else if (ch != null) tapAt((int) (ch.w * 0.35f), (int) (ch.h * 0.92f), "خانة الرسالة (مكانها)");
        sleep(1200, 1600);

        AccessibilityNodeInfo in = inputBox();
        if (in == null) { log("ما لقيت خانة كتابة مفتوحة (الكيبورد ما طلع؟)"); status.say("ما قدرت أكتب"); return; }
        boolean ok = setText(in, msg);
        log(ok ? "✍ كتبت الرسالة مباشرة" : "الكتابة المباشرة ما مشت، أجرب اللصق");
        if (!ok) {
            ok = paste(in, msg);
            log(ok ? "✍ لصقت الرسالة" : "اللصق ما مشى");
        }
        if (!ok) { status.say("ما قدرت أكتب الرسالة"); return; }
        sleep(500, 800);

        boolean entered = in.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        log("⏎ إدخال الكيبورد: " + (entered ? "انضغط" : "ما مشى"));
        sleep(1200, 1600);
        Screen after = look("بعد الإرسال");
        if (after != null && !sentShows(after)) {
            Screen.Word send = after.exact("Send", "SEND");
            if (send != null) { tapMid(send.r, "Send"); sleep(1000, 1400); after = look("بعد Send"); }
        }
        if (after != null && sentShows(after)) { log("✅ انرسلت الرسالة"); status.say("✅ انرسلت الرسالة"); }
        else { log("ما تأكدت إن الرسالة انرسلت، شوف الشات"); status.say("شيّك على الشات"); }
        if (stay) return;
        back();
        sleep(700, 1000);
        goHome();
    }

    private String mark;

    private boolean sentShows(Screen s) {
        if (mark == null) return false;
        for (Screen.Word w : s.lines)
            if (w.low.contains(mark) && w.cy() < s.h * 0.85f) return true;
        return false;
    }

    /** The text box the keyboard is typing into, in any window. */
    private AccessibilityNodeInfo inputBox() {
        AccessibilityNodeInfo f = svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && f.isEditable()) return f;
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                AccessibilityNodeInfo e = findEditable(r, 0);
                if (e != null) return e;
            }
        } catch (Exception ignored) {}
        AccessibilityNodeInfo r = svc.getRootInActiveWindow();
        return findEditable(r, 0);
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 30) return null;
        if (n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo e = findEditable(n.getChild(i), depth + 1);
            if (e != null) return e;
        }
        return null;
    }

    private boolean setText(AccessibilityNodeInfo n, String text) {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean done = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        n.refresh();
        CharSequence now = n.getText();
        return done && now != null && now.toString().contains(text.substring(0, Math.min(8, text.length())));
    }

    private boolean paste(AccessibilityNodeInfo n, String text) {
        CountDownLatch put = new CountDownLatch(1);
        svc.getMainExecutor().execute(() -> {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) svc.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("jundi", text));
            } catch (Exception ignored) {}
            put.countDown();
        });
        try { put.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        boolean done = n.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        n.refresh();
        CharSequence now = n.getText();
        return done && now != null && now.length() > 0;
    }

    private void swipe(int x1, int y1, int x2, int y2) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        log("↕ تمرير القائمة");
        gesture(p, 400 + rnd.nextInt(150));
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
            if (s.has("HERO LIST") || s.has("Recruit Heroes")) { log("انفتحت قائمة الأبطال بالغلط، أسكرها"); back(); sleep(1200, 1600);
                Screen h = look("القاعدة");
                if (i > 0 || h == null || !isHomeScreen(h)) return null;
                tapAt((int) (p[0] * h.w), (int) (p[1] * h.h), Prefs.placeName(place));
                continue; }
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
            if (handleLeave(s)) { sleep(800, 1200); continue; }
            if (isQuit(s)) {
                // back closes the window without quitting
                log("⚠ نافذة الخروج من اللعبة، أسكرها");
                back();
                sleep(800, 1200);
                continue;
            }
            if (isHomeScreen(s)) return true;
            // on the WORLD map: its BASE button brings us home
            Screen.Word base = s.exact("BASE");
            if (base != null && s.has("heroes") && !isQuit(s)) {
                tapMid(base.r, "BASE");
                sleep(1500, 2200);
                continue;
            }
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
