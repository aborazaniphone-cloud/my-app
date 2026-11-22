package com.aborazan.tasheel;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings only (on/off switches). No codes are ever stored. */
final class Store {
    private Store() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("tasheel", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return p(c).getBoolean("otp_on", true); }
    static void setOn(Context c, boolean v) { p(c).edit().putBoolean("otp_on", v).apply(); }

    static boolean autoPaste(Context c) { return p(c).getBoolean("otp_auto", true); }
    static void setAutoPaste(Context c, boolean v) { p(c).edit().putBoolean("otp_auto", v).apply(); }
}
