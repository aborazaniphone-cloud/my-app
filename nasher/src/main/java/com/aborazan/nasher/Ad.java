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
    static final String DRAFT = "draft", POSTED = "posted", SOLD = "sold";

    long id;
    String title = "", body = "", price = "", city = "", category = "";
    String harajUrl = "";
    String recipe = "";      // the learnt publishing steps it uses (Recipes)
    String status = DRAFT;
    long postedAt, refreshedAt;
    final List<String> photos = new ArrayList<>();

    boolean posted() { return POSTED.equals(status); }
    boolean sold() { return SOLD.equals(status); }
    boolean hasUrl() { return harajUrl != null && harajUrl.startsWith("http"); }

    String statusText() {
        if (sold()) return "✅ مباع";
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
                    .put("category", category).put("recipe", recipe).put("harajUrl", harajUrl).put("status", status)
                    .put("postedAt", postedAt).put("refreshedAt", refreshedAt);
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
        a.status = j.optString("status", DRAFT);
        a.postedAt = j.optLong("postedAt");
        a.refreshedAt = j.optLong("refreshedAt");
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
