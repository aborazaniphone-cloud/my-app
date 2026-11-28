package com.aborazan.orudi;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Settings: the sections and the words searched in each, how far to scroll, and the Ninja app id. */
final class Prefs {
    private Prefs() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("orudi", Context.MODE_PRIVATE); }

    // ---- sections of the report, each searched with its own words
    static final String[] SECTIONS = {"meat", "dairy", "basics", "clean", "sweets", "drinks"};
    static final String[] SECTION_NAMES = {"🥩 لحوم ودواجن", "🥛 ألبان وبيض", "🍚 أساسيات الطبخ",
            "🧼 منظفات ومناديل", "🍫 حلويات وشوكولاتة وبسكويت", "🥤 مشروبات وسناكات"};
    static final String[] SECTION_WORDS = {
            "دجاج، لحم، برجر، تونة",
            "حليب، لبن، زبادي، جبن، بيض، زبدة",
            "رز، زيت، سكر، طحين، معكرونة، شاي، قهوة، صلصة",
            "مسحوق غسيل، سائل جلي، كلوركس، معطر، مناديل",
            "شوكولاتة، بسكويت، حلويات، كيك، آيس كريم",
            "عصير، مياه، شيبس، مكسرات"
    };

    /** His own words ("كيت كات", "كندر"…): searched first, shown under 🔎 بحثي. */
    static final String MINE = "mine";

    static List<String> mine(Context c) { return split(p(c).getString("mine", "")); }
    static void setMine(Context c, List<String> ws) { p(c).edit().putString("mine", String.join("\n", ws)).apply(); }

    static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String w : s.split("[،,\\n]")) {
            w = w.trim().replaceAll("\\s+", " ");
            if (!w.isEmpty() && !out.contains(w)) out.add(w);
        }
        return out;
    }

    static String sectionName(String k) {
        if (MINE.equals(k)) return "🔎 بحثي";
        for (int i = 0; i < SECTIONS.length; i++) if (SECTIONS[i].equals(k)) return SECTION_NAMES[i];
        return k;
    }

    /** Sections are off unless he turns one on (his own words are what gets searched). */
    static boolean sectionOn(Context c, String k) { return p(c).getBoolean("on2_" + k, false); }
    static void setSectionOn(Context c, String k, boolean on) { p(c).edit().putBoolean("on2_" + k, on).apply(); }

    static String wordsText(Context c, int i) { return p(c).getString("w_" + SECTIONS[i], SECTION_WORDS[i]); }
    static void setWords(Context c, int i, String s) { p(c).edit().putString("w_" + SECTIONS[i], s).apply(); }
    static void setWordList(Context c, int i, List<String> ws) { setWords(c, i, String.join("\n", ws)); }

    static List<String> words(Context c, int i) {
        List<String> out = new ArrayList<>();
        for (String w : wordsText(c, i).split("[،,\\n]")) {
            w = w.trim();
            if (!w.isEmpty() && !out.contains(w)) out.add(w);
        }
        return out;
    }

    /** How many times to scroll down the results of each word (more = slower but sees more). */
    static int pages(Context c) { return p(c).getInt("pages", 3); }
    static void setPages(Context c, int n) { p(c).edit().putInt("pages", Math.max(0, Math.min(10, n))).apply(); }

    /** The user is a Premium member, so Premium prices count as his prices. */
    static boolean premium(Context c) { return p(c).getBoolean("premium", true); }
    static void setPremium(Context c, boolean on) { p(c).edit().putBoolean("premium", on).apply(); }

    /** Least discount (%) that makes it into the top offers. */
    static int minDiscount(Context c) { return p(c).getInt("mind", 15); }
    static void setMinDiscount(Context c, int n) { p(c).edit().putInt("mind", Math.max(1, Math.min(80, n))).apply(); }

    // ---- the shops
    static final String[] APPS = {"ninja", "keeta"};
    static final String[] APP_NAMES = {"نينجا", "كيتا"};
    static final int[] APP_COLORS = {0xFF5B2BB5, 0xFFE0A100};
    private static final String[][] APP_LABELS = {{"نينجا", "ninja"}, {"كيتا", "keeta"}};

    static int appIndex(String app) {
        for (int i = 0; i < APPS.length; i++) if (APPS[i].equals(app)) return i;
        return 0;
    }

    static String appName(String app) { return APP_NAMES[appIndex(app)]; }
    static int appColor(String app) { return APP_COLORS[appIndex(app)]; }
    static String[] appLabels(String app) { return APP_LABELS[appIndex(app)]; }

    static boolean appOn(Context c, String app) { return p(c).getBoolean("app_" + app, true); }
    static void setAppOn(Context c, String app, boolean on) { p(c).edit().putBoolean("app_" + app, on).apply(); }

    static String pkg(Context c, String app) {
        String v = p(c).getString("pkg_" + app, null);
        if (v == null && "ninja".equals(app)) v = p(c).getString("pkg", null); // from 1.0/1.1
        return v;
    }
    static void setPkg(Context c, String app, String s) { p(c).edit().putString("pkg_" + app, s).apply(); }

    /** Which shop an app id belongs to, or null. */
    static String appOf(Context c, String pkg) {
        if (pkg == null) return null;
        for (String a : APPS) if (pkg.equals(pkg(c, a))) return a;
        String l = pkg.toLowerCase();
        if (l.contains("ninja") && !l.contains("fruit") && !l.contains("game")) return "ninja";
        if (l.contains("keeta") || l.startsWith("com.sankuai.sailor")) return "keeta";
        return null;
    }

    /** Shops still to be searched one after another (set by "compare now"); the bubble works through them. */
    static List<String> queue(Context c) {
        List<String> q = new ArrayList<>();
        for (String s : p(c).getString("queue", "").split(",")) if (!s.trim().isEmpty()) q.add(s.trim());
        return q;
    }
    static void setQueue(Context c, List<String> q) { p(c).edit().putString("queue", String.join(",", q)).apply(); }

    // ---- products ticked for the basket
    static java.util.Set<String> picks(Context c) { return new java.util.HashSet<>(p(c).getStringSet("picks", new java.util.HashSet<>())); }
    static void setPick(Context c, String key, boolean on) {
        java.util.Set<String> s = picks(c);
        if (on) s.add(key); else s.remove(key);
        p(c).edit().putStringSet("picks", s).apply();
    }
    static void clearPicks(Context c) { p(c).edit().remove("picks").apply(); }

    /** The least order each shop accepts (SAR): Ninja 40, Keeta 35. */
    static int minOrder(Context c, String app) { return p(c).getInt("min_" + app, "keeta".equals(app) ? 35 : 40); }
    static void setMinOrder(Context c, String app, int n) { p(c).edit().putInt("min_" + app, Math.max(0, Math.min(500, n))).apply(); }

    /** Free delivery from this amount (SAR). */
    static int freeFrom(Context c) { return p(c).getInt("free", 35); }
    static void setFreeFrom(Context c, int n) { p(c).edit().putInt("free", Math.max(0, Math.min(500, n))).apply(); }
}
