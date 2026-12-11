package com.aborazan.nasher;

import android.content.Context;
import android.content.SharedPreferences;

/** His settings: the usual city, the line at the end of every ad, the refresh rounds, the publish queue. */
final class Prefs {
    private Prefs() {}

    static final long HOUR = 3_600_000L, DAY = 24 * HOUR;

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("prefs", Context.MODE_PRIVATE); }

    static String city(Context c) { return sp(c).getString("city", ""); }
    static void city(Context c, String v) { sp(c).edit().putString("city", v.trim()).apply(); }

    static String signature(Context c) { return sp(c).getString("sig", "للتواصل على الخاص في حراج"); }
    static void signature(Context c, String v) { sp(c).edit().putString("sig", v.trim()).apply(); }

    /** Seconds between two ads while refreshing (a person's pace, not a machine's). */
    static int gap(Context c) { return sp(c).getInt("gap", 25); }
    static void gap(Context c, int s) { sp(c).edit().putInt("gap", Math.max(10, Math.min(120, s))).apply(); }

    /** Press Haraj's last «نشر» without asking first. */
    static boolean autoPublish(Context c) { return sp(c).getBoolean("autoPub", false); }
    static void autoPublish(Context c, boolean v) { sp(c).edit().putBoolean("autoPub", v).apply(); }

    static long lastRefreshAll(Context c) { return sp(c).getLong("lastAll", 0); }
    static void lastRefreshAll(Context c, long t) { sp(c).edit().putLong("lastAll", t).apply(); }

    // ------------------------------------------------------------------ 🔄 refresh rounds spread over the day

    /** The rounds are on (each ad has its own round, refreshed 24 h after its last refresh). */
    static boolean roundsOn(Context c) { return sp(c).getBoolean("roundsOn", sp(c).getBoolean("remind", false)); }
    static int rounds(Context c) { return Math.max(1, Math.min(6, sp(c).getInt("rounds", 3))); }
    static int fromHour(Context c) { return sp(c).getInt("from", sp(c).getInt("hour", 9)); }
    static int toHour(Context c) { return sp(c).getInt("to", 22); }
    /** Rounds run by themselves (the app opens Haraj on its own); off = a notice to tap. */
    static boolean selfRun(Context c) { return sp(c).getBoolean("selfRun", false); }
    static void rounds(Context c, boolean on, int n, int from, int to, boolean self) {
        if (to <= from) to = Math.min(23, from + 1);
        sp(c).edit().putBoolean("roundsOn", on).putInt("rounds", Math.max(1, Math.min(6, n)))
                .putInt("from", from).putInt("to", to).putBoolean("selfRun", self).apply();
    }

    /** Minutes after midnight of round i (evenly spread from «from» to «to»). */
    static int roundMinute(Context c, int i) {
        int n = rounds(c), a = fromHour(c) * 60, b = toHour(c) * 60;
        if (n == 1) return a;
        return a + Math.round((b - a) * (float) Math.min(i, n - 1) / (n - 1));
    }

    static String roundTime(Context c, int i) {
        int m = roundMinute(c, i);
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    // ------------------------------------------------------------------ 📅 the publish queue: one new ad a day

    static int pubHour(Context c) { return sp(c).getInt("pubHour", 10); }
    static void pubHour(Context c, int h) { sp(c).edit().putInt("pubHour", h).apply(); }
    /** Hours between two new ads (Haraj takes one new ad per account a day). */
    static int pubGapHours(Context c) { return Math.max(1, sp(c).getInt("pubGap", 24)); }
    static long lastPublish(Context c) { return sp(c).getLong("lastPub", 0); }
    static void lastPublish(Context c, long t) { sp(c).edit().putLong("lastPub", t).apply(); }
    /** The earliest time the next queued ad may go up. */
    static long nextPublishAllowed(Context c) {
        long last = lastPublish(c);
        return last == 0 ? 0 : last + pubGapHours(c) * HOUR;
    }

    // ------------------------------------------------------------------ 💸 suggest a lower price (never by itself)

    /** Off unless he turns it on: an unsold ad gets a suggested drop he approves or declines. */
    static boolean dropOn(Context c) { return sp(c).getBoolean("dropOn", false); }
    static int dropDays(Context c) { return Math.max(1, sp(c).getInt("dropDays", 7)); }
    static int dropPct(Context c) { return Math.max(1, Math.min(30, sp(c).getInt("dropPct", 5))); }
    static void drop(Context c, boolean on, int days, int pct) {
        sp(c).edit().putBoolean("dropOn", on).putInt("dropDays", Math.max(1, days)).putInt("dropPct", Math.max(1, Math.min(30, pct))).apply();
    }

    // ------------------------------------------------------------------ 🔔 Haraj's notifications count at the last visit

    static int notes(Context c) { return sp(c).getInt("notes", -1); }
    static void notes(Context c, int n) { sp(c).edit().putInt("notes", n).apply(); }

    // ------------------------------------------------------------------ 🌐 «🚀 انشر في كل المواقع»: which sites, and his sign-in on each

    /** The sites he publishes on (all by default): keys in order. */
    static java.util.List<String> chainSites(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String v = sp(c).getString("chainSites", null);
        for (Sites.Site s : Sites.ALL) if (v == null || ("," + v + ",").contains("," + s.key + ",")) out.add(s.key);
        return out;
    }

    static void chainSites(Context c, java.util.List<String> keys) { sp(c).edit().putString("chainSites", android.text.TextUtils.join(",", keys)).apply(); }

    /** 🔑 1 = signed in, 0 = not, -1 = can't tell / not checked. */
    static int login(Context c, String key) { return sp(c).getInt("login_" + key, -1); }
    static void login(Context c, String key, int v) { sp(c).edit().putInt("login_" + key, v).apply(); }
    /** 🛰️ his GitHub key for «وضع Claude» (on this phone only). */
    static String ghToken(Context c) { return sp(c).getString("ghToken", ""); }
    static void ghToken(Context c, String t) { sp(c).edit().putString("ghToken", t == null ? "" : t.trim()).apply(); }

    /** ✅ he agreed once that Nasher ticks Haraj's pledge (1% fee, true information) for him. Off until he turns it on. */
    static boolean pledgeOk(Context c) {
        // a phone that already published with Nasher (it ticked the pledge before 3.2) keeps doing it
        if (!sp(c).contains("pledgeOk")) return !Recipes.names(c).isEmpty();
        return sp(c).getBoolean("pledgeOk", false);
    }
    static void pledgeOk(Context c, boolean v) { sp(c).edit().putBoolean("pledgeOk", v).apply(); }

    /** 💬 the unread chats he was last told about (so the same ones don't ring again). */
    static String lastUnread(Context c) { return sp(c).getString("lastUnread", ""); }
    static void lastUnread(Context c, String v) { sp(c).edit().putString("lastUnread", v).apply(); }

    /** 🛰️ «لا تسألني»: Claude's clicks go ahead without «أسمح؟» (he turns it on while it learns). */
    static boolean rcTrust(Context c) { return sp(c).getBoolean("rcTrust", false); }
    static void rcTrust(Context c, boolean v) { sp(c).edit().putBoolean("rcTrust", v).apply(); }

    static long loginAt(Context c) { return sp(c).getLong("loginAt", 0); }
    static void loginAt(Context c, long t) { sp(c).edit().putLong("loginAt", t).apply(); }
}
