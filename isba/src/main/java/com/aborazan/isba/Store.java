package com.aborazan.isba;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The taught tasks, kept as one JSON file.
 * A task: {name, repeat, steps:[…]}. A step is one of:
 *   {t:"g", gap, strokes:[{start, dur, pts:[x,y,x,y…]}], text?, tx?, ty?}  a touch (tap / long-press / swipe / pinch);
 *        points are fractions of the screen; text = the words on the button that was tapped
 *   {t:"type", gap, text, enter}   write text in the box that has the cursor
 *   {t:"wait", ms}                 wait a fixed time
 *   {t:"waitText", text, max}      wait until these words show on the screen
 *   {t:"back", gap}                the back button
 * gap = the pause before the step, as it was when teaching.
 */
final class Store {
    private Store() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("isba", Context.MODE_PRIVATE); }

    private static File file(Context c) { return new File(c.getFilesDir(), "tasks.json"); }

    static synchronized JSONArray all(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return new JSONArray();
            return new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) { return new JSONArray(); }
    }

    static synchronized void save(Context c, JSONArray a) {
        try { Files.write(file(c).toPath(), a.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
    }

    static synchronized void add(Context c, JSONObject task) {
        JSONArray a = all(c);
        a.put(task);
        save(c, a);
    }

    static synchronized JSONObject get(Context c, int i) {
        JSONArray a = all(c);
        return i >= 0 && i < a.length() ? a.optJSONObject(i) : null;
    }

    static synchronized void put(Context c, int i, JSONObject task) {
        JSONArray a = all(c);
        try { a.put(i, task); } catch (Exception ignored) {}
        save(c, a);
    }

    static synchronized void remove(Context c, int i) {
        JSONArray a = all(c);
        a.remove(i);
        save(c, a);
    }

    // ---- settings
    /** Show the bubble in every app, not only browsers and TradingView. */
    static boolean everywhere(Context c) { return p(c).getBoolean("everywhere", false); }
    static void setEverywhere(Context c, boolean on) { p(c).edit().putBoolean("everywhere", on).apply(); }

    /** Play speed: 1 = as taught, 2 = twice as fast. */
    static int speed(Context c) { return p(c).getInt("speed", 1); }
    static void setSpeed(Context c, int s) { p(c).edit().putInt("speed", s).apply(); }

    static boolean isTarget(Context c, String pkg) {
        if (pkg == null) return false;
        if (everywhere(c)) return true;
        String l = pkg.toLowerCase();
        return l.contains("tradingview") || l.contains("chrome") || l.contains("browser") || l.contains("sbrowser")
                || l.contains("firefox") || l.contains("opera") || l.contains("edge") || l.contains("brave")
                || l.contains("duckduckgo") || l.contains("kiwi") || l.contains("vivaldi") || l.contains("webview");
    }

    /** Words on a button that place or confirm a trade: before tapping one, the bubble asks. */
    private static final String[] RISKY = {
            "buy", "sell", "place order", "confirm", "submit order", "close position", "reverse", "flatten",
            "شراء", "بيع", "اشتر", "تأكيد", "أكد", "تنفيذ", "إرسال الأمر", "إغلاق المركز", "اغلاق المركز"};

    static boolean risky(String text) {
        if (text == null) return false;
        String l = text.toLowerCase().trim();
        if (l.isEmpty()) return false;
        for (String r : RISKY) if (l.contains(r)) return true;
        return false;
    }

    static String describe(JSONObject s) {
        if (s == null) return "?";
        switch (s.optString("t")) {
            case "g": {
                JSONArray st = s.optJSONArray("strokes");
                int n = st == null ? 0 : st.length();
                String txt = s.optString("text", "");
                String kind;
                if (n >= 2) kind = "🤏 تكبير/تصغير بإصبعين";
                else {
                    JSONObject one = st == null ? null : st.optJSONObject(0);
                    JSONArray pts = one == null ? null : one.optJSONArray("pts");
                    boolean moved = pts != null && pts.length() >= 4 && Math.hypot(
                            pts.optDouble(pts.length() - 2) - pts.optDouble(0),
                            pts.optDouble(pts.length() - 1) - pts.optDouble(1)) > 0.02;
                    long dur = one == null ? 0 : one.optLong("dur");
                    kind = moved ? "👆 سحب" : dur >= 450 ? "✋ ضغطة مطوّلة" : "👆 ضغطة";
                }
                return kind + (txt.isEmpty() ? "" : " على «" + txt + "»");
            }
            case "type": return "⌨ اكتب «" + s.optString("text") + "»" + (s.optBoolean("enter") ? " + Enter" : "");
            case "wait": return "⏱ انتظر " + (s.optLong("ms") / 1000.0) + " ث";
            case "waitText": return "👀 انتظر لين تطلع «" + s.optString("text") + "»";
            case "back": return "↩ رجوع";
            default: return "?";
        }
    }
}
