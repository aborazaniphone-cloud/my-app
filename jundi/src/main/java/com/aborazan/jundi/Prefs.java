package com.aborazan.jundi;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings: which jobs run, and the places on the screen the user taught. */
final class Prefs {
    private Prefs() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("jundi", Context.MODE_PRIVATE); }

    /** Last War's id is com.fun.lastwar.gp; any id with "lastwar" counts. */
    static boolean isGame(String pkg) { return pkg != null && pkg.toLowerCase().contains("lastwar"); }

    // ---- jobs, in the order they run
    static final String[] JOBS = {"res", "secret", "trucks", "arena", "radar"};
    static final String[] JOB_NAMES = {"جمع الموارد", "المهام السرية", "الشاحنات", "الحلبة", "الرادار"};

    static boolean job(Context c, String k) { return p(c).getBoolean("job_" + k, true); }
    static void setJob(Context c, String k, boolean on) { p(c).edit().putBoolean("job_" + k, on).apply(); }

    // ---- places the user taught by tapping on the game screen (fractions of the screen)
    static final String[] PLACES = {"secret", "arena", "trucks", "radar"};
    static final String[] PLACE_NAMES = {"مبنى المهام السرية", "مبنى الحلبة", "زر الشاحنات", "زر الرادار"};

    /** Defaults for the two side buttons measured from the user's own video (tablet, portrait). */
    static float[] place(Context c, String k) {
        SharedPreferences s = p(c);
        if (s.contains("px_" + k)) return new float[]{s.getFloat("px_" + k, 0), s.getFloat("py_" + k, 0)};
        if (k.equals("trucks")) return new float[]{0.059f, 0.631f};
        if (k.equals("radar")) return new float[]{0.059f, 0.707f};
        return null;
    }

    static boolean taught(Context c, String k) { return p(c).contains("px_" + k); }

    static void setPlace(Context c, String k, float x, float y) {
        p(c).edit().putFloat("px_" + k, x).putFloat("py_" + k, y).apply();
    }

    static String placeName(String k) {
        for (int i = 0; i < PLACES.length; i++) if (PLACES[i].equals(k)) return PLACE_NAMES[i];
        return k;
    }
}
