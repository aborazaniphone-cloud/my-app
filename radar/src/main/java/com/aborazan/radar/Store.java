package com.aborazan.radar;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offers found by the radar, the keyword lists and the settings. Everything stays on the phone. */
final class Store {
    private Store() {}

    static final int NEW = 0, DONE = 1, IGNORED = 2;
    private static final int MAX = 1000;

    static final String DEFAULT_INCLUDE = String.join("\n",
            "gaharu", "gubal", "kemedangan", "teri", "super", "double super", "siap jual", "ready", "ready stok",
            "stok", "sortir", "kalimantan", "papua", "merauke", "sumatra", "bangka", "kg", "agarwood", "oud", "عود");
    static final String DEFAULT_EXCLUDE = String.join("\n",
            "pohon", "bibit", "tanam", "budidaya", "inokulasi", "inokulan", "suntik", "benih", "tunas",
            "dicari", "butuh", "cari gaharu", "siap beli", "mau beli");

    static final class Offer {
        long id, time;
        String app = "", group = "", sender = "", number = "", text = "", hits = "";
        int status = NEW;
        boolean saved;

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("time", time).put("app", app).put("group", group)
                    .put("sender", sender).put("number", number).put("text", text).put("hits", hits)
                    .put("status", status).put("saved", saved);
        }

        static Offer of(JSONObject o) {
            Offer f = new Offer();
            f.id = o.optLong("id"); f.time = o.optLong("time");
            f.app = o.optString("app"); f.group = o.optString("group"); f.sender = o.optString("sender");
            f.number = o.optString("number"); f.text = o.optString("text"); f.hits = o.optString("hits");
            f.status = o.optInt("status"); f.saved = o.optBoolean("saved");
            return f;
        }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("radar", Context.MODE_PRIVATE); }

    // ------------------------------------------------------------------ offers

    private static File file(Context c) { return new File(c.getFilesDir(), "offers.json"); }

    static synchronized ArrayList<Offer> load(Context c) {
        ArrayList<Offer> out = new ArrayList<>();
        try {
            File f = file(c);
            if (!f.exists()) return out;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Offer.of(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static synchronized void save(Context c, List<Offer> list) {
        try {
            JSONArray a = new JSONArray();
            for (int i = 0; i < list.size() && i < MAX; i++) a.put(list.get(i).json());
            File tmp = new File(c.getFilesDir(), "offers.tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
            tmp.renameTo(file(c));
        } catch (Exception ignored) {}
    }

    static synchronized void add(Context c, Offer o) {
        ArrayList<Offer> l = load(c);
        l.add(0, o);
        save(c, l);
    }

    static synchronized void update(Context c, Offer o) {
        ArrayList<Offer> l = load(c);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == o.id) { l.set(i, o); break; }
        save(c, l);
    }

    static long startOfToday() {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        return k.getTimeInMillis();
    }

    /** {offers today, groups today} */
    static int[] today(Context c) {
        long from = startOfToday();
        int n = 0;
        HashSet<String> g = new HashSet<>();
        for (Offer o : load(c)) if (o.time >= from) { n++; g.add(o.group); }
        return new int[]{n, g.size()};
    }

    // ------------------------------------------------------------------ keywords

    static String include(Context c) { return prefs(c).getString("include", DEFAULT_INCLUDE); }
    static String exclude(Context c) { return prefs(c).getString("exclude", DEFAULT_EXCLUDE); }

    private static String cacheKey = null;
    private static final ArrayList<String[]> inc = new ArrayList<>();   // {word, unused}
    private static final ArrayList<Pattern> incP = new ArrayList<>();
    private static final ArrayList<Pattern> excP = new ArrayList<>();

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[أإآ]", "ا").replace('ة', 'ه').replace('ى', 'ي')
                .replaceAll("[ً-ْـ]", "");
    }

    private static Pattern pat(String w) {
        String k = norm(w.trim());
        boolean arabic = k.matches(".*[؀-ۿ].*");
        // Arabic words often come with "ال" / "بال" in front, so only the end is a word edge for them.
        return Pattern.compile((arabic ? "" : "(?<![\\p{L}\\p{N}])") + Pattern.quote(k) + "(?![\\p{L}\\p{N}])");
    }

    private static synchronized void compile(Context c) {
        String in = include(c), ex = exclude(c);
        String key = in + "\u0000" + ex;
        if (key.equals(cacheKey)) return;
        inc.clear(); incP.clear(); excP.clear();
        for (String w : in.split("[\\n,،]")) if (!w.trim().isEmpty()) { inc.add(new String[]{w.trim()}); incP.add(pat(w)); }
        for (String w : ex.split("[\\n,،]")) if (!w.trim().isEmpty()) excP.add(pat(w));
        cacheKey = key;
    }

    /** The keywords that matched, or null when nothing matched or an excluded word is there. */
    static synchronized List<String> match(Context c, String text) {
        if (text == null || text.trim().isEmpty()) return null;
        compile(c);
        String t = norm(text);
        for (Pattern p : excP) if (p.matcher(t).find()) return null;
        ArrayList<String> hits = new ArrayList<>();
        for (int i = 0; i < incP.size(); i++) if (incP.get(i).matcher(t).find()) hits.add(inc.get(i)[0]);
        return hits.isEmpty() ? null : hits;
    }

    // ------------------------------------------------------------------ numbers

    private static final Pattern NUM = Pattern.compile("(?:\\+|00)?[0-9٠-٩][0-9٠-٩ \\-\\.() ]{7,18}[0-9٠-٩]");

    /** A phone number from the sender (WhatsApp shows unknown senders by number) or from the text. */
    static String findNumber(String sender, String text) {
        for (String s : new String[]{sender, text}) {
            if (s == null) continue;
            Matcher m = NUM.matcher(s);
            while (m.find()) {
                String cn = Num.canon(m.group());
                if (cn.length() >= 10 && cn.length() <= 15 && !Num.isService(cn)) return cn;
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ groups

    static HashSet<String> set(Context c, String k) { return new HashSet<>(prefs(c).getStringSet(k, new HashSet<>())); }

    static void putSet(Context c, String k, HashSet<String> v) { prefs(c).edit().putStringSet(k, v).apply(); }
}
