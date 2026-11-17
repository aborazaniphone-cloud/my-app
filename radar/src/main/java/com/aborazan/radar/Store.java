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

    // Arabic only. A message counts when it talks about oud (TOPIC) AND either asks to buy (BUY) or offers to sell (SELL).
    static final String DEFAULT_TOPIC = String.join("\n",
            "عود", "دهن", "دهن عود", "بخور", "كمبودي", "هندي", "ماليزي", "سيوفي", "بورنيو", "كلمنتان", "كلمنتاني",
            "اندونيسي", "ميروكي", "بابوا", "سومطره", "لاوسي", "تايلندي", "فيتنامي", "سريلانكي", "ترات", "تولة", "كيلو");
    static final String DEFAULT_BUY = String.join("\n",
            "مطلوب", "ابحث عن", "ادور", "ادور على", "ابي", "ابغى", "ابغي", "ودي", "احتاج", "من عنده", "مين عنده",
            "مين يبيع", "احد عنده", "شراء", "اشتري", "نشتري", "بكم", "كم سعر", "كم السعر", "السعر كم");
    static final String DEFAULT_SELL = String.join("\n",
            "للبيع", "متوفر", "متوفره", "جاهز", "عرض", "عروض", "تخفيض", "خصم", "السعر", "بسعر", "كميه", "ريال",
            "للطلب", "للتواصل");
    static final String DEFAULT_EXCLUDE = String.join("\n", "اشجار", "شتلات", "مزرعه", "تلقيح", "وظيفه");

    static final String BUY = "buy", SELL = "sell";

    /** What matched in a message. */
    static final class Hit {
        final String type; final List<String> words;
        Hit(String type, List<String> words) { this.type = type; this.words = words; }
    }

    static final class Offer {
        long id, time;
        String app = "", group = "", sender = "", number = "", text = "", hits = "", type = BUY;
        int status = NEW;
        boolean saved, replied;

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("time", time).put("app", app).put("group", group)
                    .put("sender", sender).put("number", number).put("text", text).put("hits", hits)
                    .put("status", status).put("saved", saved).put("type", type).put("replied", replied);
        }

        static Offer of(JSONObject o) {
            Offer f = new Offer();
            f.id = o.optLong("id"); f.time = o.optLong("time");
            f.app = o.optString("app"); f.group = o.optString("group"); f.sender = o.optString("sender");
            f.number = o.optString("number"); f.text = o.optString("text"); f.hits = o.optString("hits");
            f.status = o.optInt("status"); f.saved = o.optBoolean("saved"); f.type = o.optString("type", BUY); f.replied = o.optBoolean("replied");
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

    // ------------------------------------------------------------------ today's counters

    private static String day() {
        return new java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(new java.util.Date());
    }

    static synchronized void count(Context c, String what) {
        SharedPreferences p = prefs(c);
        String d = day();
        if (!d.equals(p.getString("cDay", ""))) p.edit().putString("cDay", d).putInt("c_seen", 0).putInt("c_cleared", 0).putInt("c_caught", 0).apply();
        p.edit().putInt("c_" + what, p.getInt("c_" + what, 0) + 1).apply();
    }

    /** {seen, cleared, caught} today. */
    static int[] counts(Context c) {
        SharedPreferences p = prefs(c);
        if (!day().equals(p.getString("cDay", ""))) return new int[]{0, 0, 0};
        return new int[]{p.getInt("c_seen", 0), p.getInt("c_cleared", 0), p.getInt("c_caught", 0)};
    }

    // ------------------------------------------------------------------ keywords

    static String topic(Context c) { return prefs(c).getString("w_topic", DEFAULT_TOPIC); }
    static String buy(Context c) { return prefs(c).getString("w_buy", DEFAULT_BUY); }
    static String sell(Context c) { return prefs(c).getString("w_sell", DEFAULT_SELL); }
    static String exclude(Context c) { return prefs(c).getString("w_exclude", DEFAULT_EXCLUDE); }
    static boolean watchBuy(Context c) { return prefs(c).getBoolean("watchBuy", true); }
    static boolean watchSell(Context c) { return prefs(c).getBoolean("watchSell", true); }

    private static String cacheKey = null;
    private static final ArrayList<String> topW = new ArrayList<>(), buyW = new ArrayList<>(), sellW = new ArrayList<>();
    private static final ArrayList<Pattern> topP = new ArrayList<>(), buyP = new ArrayList<>(), sellP = new ArrayList<>(),
            excP = new ArrayList<>();

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[أإآ]", "ا").replace('ة', 'ه').replace('ى', 'ي')
                .replaceAll("[\u064B-\u0652\u0640]", "");
    }

    /** Whole word; Arabic words may carry و ف ب ك ل ال بال وال لل in front ("بالعود", "والدهن"). */
    private static Pattern pat(String w) {
        String k = norm(w.trim());
        boolean arabic = k.matches(".*[\u0600-\u06FF].*");
        String pre = arabic ? "(?<![\\p{L}\\p{N}])(?:وبال|وال|بال|فال|كال|لل|ال|و|ف|ب|ك|ل)?" : "(?<![\\p{L}\\p{N}])";
        return Pattern.compile(pre + Pattern.quote(k) + "(?![\\p{L}\\p{N}])");
    }

    private static void fill(String list, ArrayList<String> words, ArrayList<Pattern> pats) {
        for (String w : list.split("[\\n,،]")) if (!w.trim().isEmpty()) { if (words != null) words.add(w.trim()); pats.add(pat(w)); }
    }

    private static synchronized void compile(Context c) {
        String key = topic(c) + "\u0000" + buy(c) + "\u0000" + sell(c) + "\u0000" + exclude(c);
        if (key.equals(cacheKey)) return;
        topW.clear(); buyW.clear(); sellW.clear(); topP.clear(); buyP.clear(); sellP.clear(); excP.clear();
        fill(topic(c), topW, topP);
        fill(buy(c), buyW, buyP);
        fill(sell(c), sellW, sellP);
        fill(exclude(c), null, excP);
        cacheKey = key;
    }

    private static ArrayList<String> find(String t, ArrayList<String> words, ArrayList<Pattern> pats) {
        ArrayList<String> out = new ArrayList<>();
        for (int i = 0; i < pats.size(); i++) if (pats.get(i).matcher(t).find()) out.add(words.get(i));
        return out;
    }

    /**
     * Buy request when it mentions oud and a "want to buy" word; sale offer when it mentions oud and a "for sale" word.
     * Buying wins if both appear. Null when nothing matched, an excluded word is there, or that kind is switched off.
     */
    static synchronized Hit match(Context c, String text) {
        if (text == null || text.trim().isEmpty()) return null;
        compile(c);
        String t = norm(text);
        for (Pattern p : excP) if (p.matcher(t).find()) return null;
        ArrayList<String> top = find(t, topW, topP);
        if (!topP.isEmpty() && top.isEmpty()) return null;
        ArrayList<String> b = find(t, buyW, buyP), s = find(t, sellW, sellP);
        if (!b.isEmpty() && watchBuy(c)) { top.addAll(b); return new Hit(BUY, top); }
        if (!s.isEmpty() && watchSell(c)) { top.addAll(s); return new Hit(SELL, top); }
        return null;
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
