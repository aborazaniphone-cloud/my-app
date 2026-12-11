package com.aborazan.nasher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** One ad, written once in the app and kept on the phone (photos are copies in the app's own folder). */
final class Ad {
    static final String DRAFT = "draft", POSTED = "posted", SOLD = "sold", QUEUED = "queued";

    long id;
    String title = "", body = "", price = "", city = "", category = "";
    String harajUrl = "";
    String recipe = "";
    String video = "";       // one video: its place in the phone's gallery (content://), not a copy
    boolean hasVideo() { return video != null && video.startsWith("content://"); }      // the learnt publishing steps it uses (Recipes)
    String status = DRAFT;
    long postedAt, refreshedAt;
    long nextAt;             // Haraj said «not before»: the earliest next refresh
    long queuedAt;           // in the publish queue since
    int slot = -1;           // its refresh round of the day (Prefs.rounds)
    int comments = -1;       // «التعليقات (N)» at the last visit; -1 = not read yet
    String section = "";     // the section Haraj shows it in: «مستلزمات شخصية ← عطورات ← عود وبخور»
    String floor = "";       // 💸 the lowest price he takes (a suggested drop never goes under it)
    long priceAt;            // 💸 when the price was last set (0 = since publishing)
    long dropAskedAt;        // 💸 when a drop was last suggested
    String soldPrice = "";   // 🧮 what it sold for
    long soldAt;
    boolean feePaid;         // 🧮 Haraj's 1% paid
    JSONObject sites = new JSONObject(); // 🌐 its link on the other sites (Sites.others): key → url; none = not up there
    JSONObject stats = new JSONObject();  // 📊 Haraj's numbers at the last refresh: views, shows, taps, calls, chats, comments, likes
    long statsAt;
    String hsec = "";        // 📂 the section path he picked by hand («كل الحراج ← اثاث ← مجالس ومفروشات»); "" = Nasher guesses
    String hcity = "";       // 📍 the city Haraj shows it in
    String feeUrl = "";      // 🧮 its own «دفع الرسوم» link
    JSONObject siteSteps = new JSONObject(); // 🌐 the learnt steps it publishes with on the other sites: key → name
    final List<String> photos = new ArrayList<>();

    boolean posted() { return POSTED.equals(status); }
    boolean sold() { return SOLD.equals(status); }
    boolean queued() { return QUEUED.equals(status); }

    /** When Haraj will take its next refresh: 24 h after the last refresh (or after publishing). 0 = now. */
    long due() {
        long base = Math.max(refreshedAt, postedAt);
        long d = base == 0 ? 0 : base + Prefs.DAY;
        return Math.max(d, nextAt);
    }

    boolean dueNow() { return due() <= System.currentTimeMillis(); }

    String dueText() {
        long left = due() - System.currentTimeMillis();
        if (left <= 0) return "🔄 مستحق التحديث الحين";
        long m = (left + 59_999) / 60_000;
        return m < 60 ? "⏳ التحديث الجاي بعد " + m + " دقيقة" : "⏳ التحديث الجاي بعد " + (m / 60) + " س " + (m % 60) + " د";
    }

    /** Its round, kept inside the current number of rounds. */
    int slotIn(Context c) { return slot < 0 ? -1 : slot % Prefs.rounds(c); }
    /** 🌐 its link on a site ("" = not up there). Haraj is harajUrl. */
    String siteUrl(String key) { return "haraj".equals(key) ? (harajUrl == null ? "" : harajUrl) : sites.optString(key); }

    void siteUrl(String key, String url) {
        url = url == null ? "" : url.trim();
        if ("haraj".equals(key)) { harajUrl = url; return; }
        try { if (url.isEmpty()) sites.remove(key); else sites.put(key, url); } catch (Exception ignored) {}
    }

    /** «👁 28 · 📣 38 · 👆 0 · 📞 0 · 💬 0 · ❤️ 1» — empty before the first read. */
    String statsLine() {
        if (stats.length() == 0) return "";
        StringBuilder b = new StringBuilder();
        String[][] k = {{"views", "👁"}, {"shows", "📣"}, {"taps", "👆"}, {"calls", "📞"}, {"chats", "💬"}, {"comments", "🗨️"}, {"likes", "❤️"}};
        for (String[] x : k) if (stats.has(x[0])) b.append(b.length() == 0 ? "" : " · ").append(x[1]).append(' ').append(stats.optInt(x[0]));
        return b.toString();
    }

    /** The learnt steps it publishes with on a site (Haraj: recipe). */
    String stepsFor(String key) { return "haraj".equals(key) ? (recipe == null ? "" : recipe) : siteSteps.optString(key); }

    void stepsFor(String key, String name) {
        if ("haraj".equals(key)) { recipe = name; return; }
        try { siteSteps.put(key, name); } catch (Exception ignored) {}
    }

    /** Some ad already has this link on that site. */
    static boolean knownOn(Context c, Sites.Site s, String url) {
        if (s == Sites.HARAJ) return known(c, url);
        String u = url == null ? "" : url.split("\\?")[0];
        for (Ad a : all(c)) if (!u.isEmpty() && u.equals(a.siteUrl(s.key).split("\\?")[0])) return true;
        return false;
    }

    /** The other sites it is up on (not Haraj). */
    java.util.List<Sites.Site> upElsewhere() {
        java.util.List<Sites.Site> l = new java.util.ArrayList<>();
        for (Sites.Site s : Sites.others()) if (sites.optString(s.key).startsWith("http")) l.add(s);
        return l;
    }

    boolean hasUrl() { return harajUrl != null && harajUrl.startsWith("http"); }

    String statusText() {
        if (sold()) return "✅ مباع";
        if (queued()) return "📅 في طابور النشر";
        if (posted()) return hasUrl() ? "🟢 منشور في حراج" : "🟡 منشور — رابطه ما انحفظ";
        return "📝 مسودة";
    }

    File dir(Context c) {
        File d = new File(c.getFilesDir(), "ads/" + id);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    JSONObject json() {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id).put("title", title).put("body", body).put("price", price).put("city", city)
                    .put("category", category).put("recipe", recipe).put("video", video).put("harajUrl", harajUrl).put("status", status)
                    .put("postedAt", postedAt).put("refreshedAt", refreshedAt).put("nextAt", nextAt)
                    .put("queuedAt", queuedAt).put("slot", slot)
                    .put("comments", comments).put("section", section).put("floor", floor).put("priceAt", priceAt)
                    .put("dropAskedAt", dropAskedAt).put("soldPrice", soldPrice).put("soldAt", soldAt).put("feePaid", feePaid)
                    .put("sites", sites).put("siteSteps", siteSteps)
                    .put("stats", stats).put("statsAt", statsAt).put("hcity", hcity).put("feeUrl", feeUrl).put("hsec", hsec);
            JSONArray p = new JSONArray();
            for (String s : photos) p.put(s);
            j.put("photos", p);
        } catch (Exception ignored) {}
        return j;
    }

    static Ad from(JSONObject j) {
        Ad a = new Ad();
        a.id = j.optLong("id");
        a.title = j.optString("title");
        a.body = j.optString("body");
        a.price = j.optString("price");
        a.city = j.optString("city");
        a.category = j.optString("category");
        a.harajUrl = j.optString("harajUrl");
        a.recipe = j.optString("recipe");
        a.video = j.optString("video");
        a.status = j.optString("status", DRAFT);
        a.postedAt = j.optLong("postedAt");
        a.refreshedAt = j.optLong("refreshedAt");
        a.nextAt = j.optLong("nextAt");
        a.queuedAt = j.optLong("queuedAt");
        a.slot = j.optInt("slot", -1);
        a.comments = j.optInt("comments", -1);
        a.section = j.optString("section");
        a.floor = j.optString("floor");
        a.priceAt = j.optLong("priceAt");
        a.dropAskedAt = j.optLong("dropAskedAt");
        a.soldPrice = j.optString("soldPrice");
        a.soldAt = j.optLong("soldAt");
        a.feePaid = j.optBoolean("feePaid");
        JSONObject st = j.optJSONObject("sites");
        a.sites = st == null ? new JSONObject() : st;
        JSONObject sx = j.optJSONObject("stats");
        a.stats = sx == null ? new JSONObject() : sx;
        a.statsAt = j.optLong("statsAt");
        a.hcity = j.optString("hcity");
        a.hsec = j.optString("hsec");
        a.feeUrl = j.optString("feeUrl");
        JSONObject ss = j.optJSONObject("siteSteps");
        a.siteSteps = ss == null ? new JSONObject() : ss;
        JSONArray p = j.optJSONArray("photos");
        if (p != null) for (int i = 0; i < p.length(); i++) {
            String s = p.optString(i);
            if (new File(s).exists()) a.photos.add(s);
        }
        return a;
    }

    // ------------------------------------------------------------------ storage

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("ads", Context.MODE_PRIVATE); }

    static List<Ad> all(Context c) {
        List<Ad> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(from(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static Ad get(Context c, long id) {
        for (Ad a : all(c)) if (a.id == id) return a;
        return null;
    }

    void save(Context c) {
        List<Ad> list = all(c);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == id) { list.set(i, this); found = true; }
        if (!found) list.add(0, this);
        write(c, list);
    }

    void delete(Context c) {
        List<Ad> list = all(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id == id) list.remove(i);
        write(c, list);
        File d = new File(c.getFilesDir(), "ads/" + id);
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        d.delete();
    }

    private static void write(Context c, List<Ad> list) {
        JSONArray a = new JSONArray();
        for (Ad x : list) a.put(x.json());
        sp(c).edit().putString("list", a.toString()).apply();
    }

    /** The posted ads with a saved Haraj link: what «حدّث الكل» goes through. */
    static List<Ad> live(Context c) {
        List<Ad> out = new ArrayList<>();
        for (Ad a : all(c)) if (a.posted() && a.hasUrl()) out.add(a);
        return out;
    }

    /** The publish queue, first in first out. */
    static List<Ad> queue(Context c) {
        List<Ad> out = new ArrayList<>();
        for (Ad a : all(c)) if (a.queued()) out.add(a);
        out.sort((x, y) -> Long.compare(x.queuedAt, y.queuedAt));
        return out;
    }

    /** Just published (or its link just saved): give it the least busy refresh round of the day. */
    void becamePosted(Context c) {
        status = POSTED;
        if (postedAt == 0) postedAt = System.currentTimeMillis();
        assignSlot(c);
    }

    /** The least busy refresh round of the day (kept once given). */
    void assignSlot(Context c) {
        if (slot >= 0) return;
        int n = Prefs.rounds(c);
        int[] load = new int[n];
        for (Ad a : live(c)) if (a.id != id && a.slot >= 0) load[a.slot % n]++;
        int best = 0;
        for (int i = 1; i < n; i++) if (load[i] < load[best]) best = i;
        slot = best;
    }

    /** A link already saved on another ad (so the same Haraj ad isn't added twice). */
    static boolean known(Context c, String url) {
        String k = key(url);
        for (Ad a : all(c)) if (k.length() > 0 && k.equals(key(a.harajUrl))) return true;
        return false;
    }

    /** The ad number in a Haraj link, e.g. haraj.com.sa/11123456789/… → 11123456789 (else the link itself). */
    static String key(String url) {
        if (url == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("haraj\\.com(?:\\.sa)?/(?:[a-z]{2}/)?(\\d{6,})").matcher(url);
        return m.find() ? m.group(1) : url.trim();
    }

    static boolean isAdUrl(String url) {
        return url != null && java.util.regex.Pattern.compile("haraj\\.com(?:\\.sa)?/(?:[a-z]{2}/)?\\d{6,}").matcher(url).find();
    }
}
