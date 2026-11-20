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

    static String sectionName(String k) {
        for (int i = 0; i < SECTIONS.length; i++) if (SECTIONS[i].equals(k)) return SECTION_NAMES[i];
        return k;
    }

    static boolean sectionOn(Context c, String k) { return p(c).getBoolean("on_" + k, true); }
    static void setSectionOn(Context c, String k, boolean on) { p(c).edit().putBoolean("on_" + k, on).apply(); }

    static String wordsText(Context c, int i) { return p(c).getString("w_" + SECTIONS[i], SECTION_WORDS[i]); }
    static void setWords(Context c, int i, String s) { p(c).edit().putString("w_" + SECTIONS[i], s).apply(); }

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

    // ---- the Ninja app
    static String pkg(Context c) { return p(c).getString("pkg", null); }
    static void setPkg(Context c, String s) { p(c).edit().putString("pkg", s).apply(); }

    static boolean isNinja(Context c, String pkg) {
        if (pkg == null) return false;
        String saved = pkg(c);
        if (saved != null && saved.equals(pkg)) return true;
        String l = pkg.toLowerCase();
        return l.contains("ninja") && !l.contains("fruit") && !l.contains("game");
    }

    /** Set by "open Ninja and start": the bubble starts by itself once Ninja opens. */
    static boolean autoStart(Context c) { return p(c).getBoolean("auto", false); }
    static void setAutoStart(Context c, boolean on) { p(c).edit().putBoolean("auto", on).apply(); }
}
