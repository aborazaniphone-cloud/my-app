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
    static final String[] JOBS = {"res", "secret", "trucks", "arena", "radar", "boss"};
    static final String[] JOB_NAMES = {"جمع الموارد", "المهام السرية", "الشاحنات", "الحلبة", "الرادار", "👹 الوحش المطلوب"};

    static boolean job(Context c, String k) { return p(c).getBoolean("job_" + k, true); }
    static void setJob(Context c, String k, boolean on) { p(c).edit().putBoolean("job_" + k, on).apply(); }

    // ---- places the user taught by tapping on the game screen (fractions of the screen)
    static final String[] PLACES = {"secret", "trucks", "radar", "events"};
    static final String[] PLACE_NAMES = {"مبنى المهام السرية", "زر الشاحنات", "زر الرادار", "زر Events"};

    /** Defaults for the two side buttons measured from the user's own video (tablet, portrait). */
    static float[] place(Context c, String k) {
        SharedPreferences s = p(c);
        if (s.contains("px_" + k)) return new float[]{s.getFloat("px_" + k, 0), s.getFloat("py_" + k, 0)};
        if (k.equals("trucks")) return new float[]{0.059f, 0.631f};
        if (k.equals("radar")) return new float[]{0.059f, 0.707f};
        if (k.equals("events")) return new float[]{0.925f, 0.108f}; // top right, from the user's screenshot
        return null;
    }

    static boolean taught(Context c, String k) { return p(c).contains("px_" + k); }

    static void setPlace(Context c, String k, float x, float y) {
        p(c).edit().putFloat("px_" + k, x).putFloat("py_" + k, y).apply();
    }

    // ---- the group message (sent only when the user presses its button)
    static final String DEF_GROUP = "Operation Squad";
    static final String DEF_MSG = "اعضاء القروب المحترم يسرني انضمامي لكم بديلا عن سكواد النايم (محدثكم SquadAi)";
    static String group(Context c) { return p(c).getString("group", DEF_GROUP); }
    static String message(Context c) { return p(c).getString("msg", DEF_MSG); }

    // ---- the alert watch (digger + broken plane), both sent to one English-named group
    static final String DEF_DIG_MSG = "حفار ياشباب الحقو SquadAi";
    static final String DEF_PLANE_MSG = "عطل طياره الحقواااااا SquadAi";
    static String digMessage(Context c) { return p(c).getString("dig_msg", DEF_DIG_MSG); }
    static String planeMessage(Context c) { return p(c).getString("plane_msg", DEF_PLANE_MSG); }
    static final String DEF_RDIG_MSG = "عندي كنز ياشباب الحقوا وانا قدامكم SquadAi";
    static final String DEF_RPLANE_MSG = "عندي طيارة ياشباب الحقوا قبل لايرووووح SquadAi";
    /** Sent when the radar has my own digger / plane task, before sending a squad to it. */
    static String radarDigMessage(Context c) { return p(c).getString("rdig_msg", DEF_RDIG_MSG); }
    static String radarPlaneMessage(Context c) { return p(c).getString("rplane_msg", DEF_RPLANE_MSG); }
    // ---- asking the group before my own digger / plane goes down; they answer in English
    static final String DEF_ASK_DIG = "هلا والله يا شباب 👋 فيه أحد موجود؟ عندي كنز وبنزله الحين. ردوا علي بالإنجليزي لو سمحتوا: yes إذا موجودين، أو wait إذا ننتظر 🙏 SquadAi";
    static final String DEF_ASK_PLANE = "هلا والله يا شباب 👋 فيه أحد موجود؟ عندي طيارة وبنزلها الحين. ردوا علي بالإنجليزي لو سمحتوا: yes إذا موجودين، أو wait إذا ننتظر 🙏 SquadAi";
    static final String DEF_GO_DIG = "يالله! بنزل الكنز الحين، الحقوا 🚜 SquadAi";
    static final String DEF_GO_PLANE = "يالله! بنزل الطيارة الحين، الحقوا ✈️ SquadAi";
    static final String DEF_CANCEL = "ولا يهمكم، بنتظر لوقت ثاني 👍 SquadAi";
    static final String DEF_ENGLISH = "معليش ما أقدر أقرأ العربي 😅 ردوا بالإنجليزي: yes أو wait SquadAi";
    static String str(Context c, String k, String def) { String v = p(c).getString(k, def); return v.isEmpty() ? def : v; }
    static String alertGroup(Context c) { return p(c).getString("alert_group", DEF_GROUP); }
    static boolean watch(Context c) { return p(c).getBoolean("dig_watch", false); }
    static void setWatch(Context c, boolean on) { p(c).edit().putBoolean("dig_watch", on).apply(); }
    /** At least this long between two messages of the same kind (an icon that blinks). */
    static final long ALERT_GAP_MS = 60_000L;

    static String placeName(String k) {
        for (int i = 0; i < PLACES.length; i++) if (PLACES[i].equals(k)) return PLACE_NAMES[i];
        return k;
    }
}
