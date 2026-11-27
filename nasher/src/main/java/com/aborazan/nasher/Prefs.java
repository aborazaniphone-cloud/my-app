package com.aborazan.nasher;

import android.content.Context;
import android.content.SharedPreferences;

/** His settings: the usual city, the line at the end of every ad, the daily refresh time. */
final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("prefs", Context.MODE_PRIVATE); }

    static String city(Context c) { return sp(c).getString("city", ""); }
    static void city(Context c, String v) { sp(c).edit().putString("city", v.trim()).apply(); }

    static String signature(Context c) { return sp(c).getString("sig", "للتواصل على الخاص في حراج"); }
    static void signature(Context c, String v) { sp(c).edit().putString("sig", v.trim()).apply(); }

    static boolean remindOn(Context c) { return sp(c).getBoolean("remind", false); }
    static int hour(Context c) { return sp(c).getInt("hour", 9); }
    static int minute(Context c) { return sp(c).getInt("minute", 0); }
    static void remind(Context c, boolean on, int h, int m) {
        sp(c).edit().putBoolean("remind", on).putInt("hour", h).putInt("minute", m).apply();
    }

    /** Seconds between two ads while refreshing (a person's pace, not a machine's). */
    static int gap(Context c) { return sp(c).getInt("gap", 25); }
    static void gap(Context c, int s) { sp(c).edit().putInt("gap", Math.max(10, Math.min(120, s))).apply(); }

    /** Press Haraj's last «نشر» without asking first. */
    static boolean autoPublish(Context c) { return sp(c).getBoolean("autoPub", false); }
    static void autoPublish(Context c, boolean v) { sp(c).edit().putBoolean("autoPub", v).apply(); }

    static long lastRefreshAll(Context c) { return sp(c).getLong("lastAll", 0); }
    static void lastRefreshAll(Context c, long t) { sp(c).edit().putLong("lastAll", t).apply(); }
}
