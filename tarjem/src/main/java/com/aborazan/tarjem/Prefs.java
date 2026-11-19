package com.aborazan.tarjem;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** The few settings of the app. */
final class Prefs {
    private Prefs() {}

    /** 1688's own app. Any app with "1688" in its id is also included. */
    static final String P1688 = "com.alibaba.wireless";

    static SharedPreferences p(Context c) { return c.getSharedPreferences("tarjem", Context.MODE_PRIVATE); }

    /** "ar" or "en". */
    static String lang(Context c) { return p(c).getString("lang", "ar"); }
    static boolean auto(Context c) { return p(c).getBoolean("auto", true); }
    static boolean images(Context c) { return p(c).getBoolean("images", true); }

    static Set<String> apps(Context c) {
        Set<String> s = p(c).getStringSet("apps", null);
        HashSet<String> out = new HashSet<>();
        if (s == null) out.add(P1688); else out.addAll(s);
        return out;
    }

    static boolean isTarget(Context c, Set<String> apps, String pkg) {
        if (pkg == null || pkg.equals(c.getPackageName())) return false;
        return apps.contains(pkg) || pkg.contains("1688");
    }
}
