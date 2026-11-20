package com.aborazan.isba;

import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.util.DisplayMetrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicBoolean;

/** Plays a taught task step by step, on its own thread. */
final class Player {
    static final class Stop extends RuntimeException {
        Stop(String why) { super(why); }
    }

    private final Bot bot;
    private final AtomicBoolean stop;
    private float lastX = -1, lastY = -1;

    Player(Bot bot, AtomicBoolean stop) { this.bot = bot; this.stop = stop; }

    void play(JSONObject task) {
        String name = task.optString("name");
        int repeat = task.optInt("repeat", 1); // 0 = until stopped
        long pause = task.optLong("pause", 1000);
        JSONArray steps = task.optJSONArray("steps");
        if (steps == null || steps.length() == 0) throw new Stop("المهمة فاضية");
        Journal.add(bot, "===== تشغيل «" + name + "» =====");
        for (int r = 1; repeat == 0 || r <= repeat; r++) {
            if (repeat != 1) Journal.add(bot, "— المرة " + r);
            for (int i = 0; i < steps.length(); i++) {
                check();
                JSONObject s = steps.optJSONObject(i);
                if (s == null) continue;
                String round = repeat == 1 ? "" : (repeat == 0 ? " (مرة " + r + ")" : " (" + r + "/" + repeat + ")");
                bot.say((i + 1) + "/" + steps.length() + round + ": " + Store.describe(s));
                step(s, i + 1);
            }
            if (repeat == 0 || r < repeat) sleep(pause);
        }
    }

    private void step(JSONObject s, int n) {
        int speed = Math.max(1, Store.speed(bot));
        switch (s.optString("t")) {
            case "g": {
                sleep(Math.max(250, s.optLong("gap", 600) / speed));
                touch(s, n);
                break;
            }
            case "type": {
                sleep(Math.max(250, s.optLong("gap", 600) / speed));
                boolean ok = false;
                for (int k = 0; k < 10 && !ok; k++) {
                    ok = bot.type(s.optString("text"), s.optBoolean("enter"), lastX, lastY);
                    if (!ok) sleep(300);
                }
                if (!ok) throw new Stop("ما لقيت خانة الكتابة (خطوة " + n + ")");
                Journal.add(bot, n + ") كتبت «" + s.optString("text") + "»");
                break;
            }
            case "wait":
                sleep(s.optLong("ms", 1000));
                break;
            case "waitText": {
                String t = s.optString("text");
                long until = System.currentTimeMillis() + s.optLong("max", 30_000);
                while (!bot.has(t)) {
                    if (System.currentTimeMillis() > until) throw new Stop("ما طلعت «" + t + "» (خطوة " + n + ")");
                    sleep(400);
                }
                Journal.add(bot, n + ") طلعت «" + t + "»");
                break;
            }
            case "back":
                sleep(Math.max(250, s.optLong("gap", 600) / speed));
                bot.back();
                Journal.add(bot, n + ") رجوع");
                break;
        }
    }

    private void touch(JSONObject s, int n) {
        JSONArray strokes = s.optJSONArray("strokes");
        if (strokes == null || strokes.length() == 0) return;
        DisplayMetrics dm = bot.real();
        String text = s.optString("text", "");
        GestureDescription g;
        String where;
        if (!text.isEmpty() && strokes.length() == 1) {
            // a tap on a button with words: find the button by its words first (up to ~5 s), so a moved page still works
            int nx = (int) (s.optDouble("tx") * dm.widthPixels), ny = (int) (s.optDouble("ty") * dm.heightPixels);
            int[] c = null;
            for (int k = 0; k < 16 && c == null; k++) {
                c = bot.find(text, nx, ny);
                if (c == null) sleep(300);
            }
            if (Store.risky(text) && !bot.ask(text)) throw new Stop("وقّفت قبل «" + text + "»");
            if (c != null) {
                JSONObject one = strokes.optJSONObject(0);
                long dur = one == null ? 60 : Math.max(40, one.optLong("dur", 60));
                Path p = new Path();
                p.moveTo(c[0], c[1]);
                p.lineTo(c[0], c[1]);
                g = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, dur)).build();
                where = "«" + text + "» (" + c[0] + "," + c[1] + ")";
                lastX = c[0]; lastY = c[1];
            } else {
                g = bot.build(strokes, 0, 0);
                where = "مكانها المحفوظ، ما لقيت «" + text + "» بالكلام";
                lastX = nx; lastY = ny;
            }
        } else {
            // no words: a swipe, a pinch, or a tap on a picture. Check what's under a tap before pressing.
            JSONObject one = strokes.optJSONObject(0);
            JSONArray pts = one == null ? null : one.optJSONArray("pts");
            if (strokes.length() == 1 && pts != null && pts.length() >= 2) {
                int x = (int) (pts.optDouble(0) * dm.widthPixels), y = (int) (pts.optDouble(1) * dm.heightPixels);
                double moved = Math.hypot(pts.optDouble(pts.length() - 2) - pts.optDouble(0), pts.optDouble(pts.length() - 1) - pts.optDouble(1));
                if (moved < 0.02) {
                    String under = bot.textAt(x, y);
                    if (Store.risky(under) && !bot.ask(under)) throw new Stop("وقّفت قبل «" + under + "»");
                }
                lastX = x; lastY = y;
            }
            g = bot.build(strokes, 0, 0);
            where = "المكان المحفوظ";
        }
        check();
        boolean ok = bot.touch(g);
        Journal.add(bot, n + ") " + Store.describe(s) + " ← " + where + (ok ? "" : " (ما انضغطت)"));
    }

    private void check() {
        if (stop.get() || Thread.currentThread().isInterrupted()) throw new Stop("وقّفته من الفقاعة");
    }

    private void sleep(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            check();
            try { Thread.sleep(Math.min(100, end - System.currentTimeMillis() + 1)); }
            catch (InterruptedException e) { throw new Stop("وقّفته من الفقاعة"); }
        }
    }
}
