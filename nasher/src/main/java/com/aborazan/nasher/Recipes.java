package com.aborazan.nasher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * «🎓 خطوات النشر»: the buttons he pressed once while publishing by hand (e.g. «قسم العود»),
 * replayed for every ad that uses them. Each step: click «text» / field (title, body, price, city or a fixed text) /
 * select «text» / photos / publish «text».
 */
final class Recipes {
    private Recipes() {}

    private static final Pattern PUBLISH = Pattern.compile("^(نشر|انشر|أنشر|نشر الإعلان|نشر الاعلان|انشر الإعلان|انشر الاعلان|إضافة الإعلان|اضافة الاعلان|أضف الإعلان|اضف الاعلان|إرسال|ارسال|إرسال الإعلان|ارسال الاعلان|تأكيد النشر|تاكيد النشر)$");

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("recipes", Context.MODE_PRIVATE); }

    static List<String> names(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONObject all = new JSONObject(sp(c).getString("all", "{}"));
            java.util.Iterator<String> it = all.keys();
            while (it.hasNext()) out.add(it.next());
        } catch (Exception ignored) {}
        java.util.Collections.sort(out);
        return out;
    }

    /** The steps learnt on one site: Haraj's have no prefix, the others start with «مستعمل: » and so on. */
    static List<String> namesFor(Context c, Sites.Site site) {
        List<String> out = new ArrayList<>();
        for (String n : names(c)) {
            boolean other = false;
            for (Sites.Site s : Sites.others()) if (n.startsWith(Sites.prefix(s))) { other = true; if (s == site) out.add(n); }
            if (!other && site == Sites.HARAJ) out.add(n);
        }
        return out;
    }

    static JSONArray get(Context c, String name) {
        if (name == null || name.isEmpty()) return null;
        try { return new JSONObject(sp(c).getString("all", "{}")).optJSONArray(name); } catch (Exception e) { return null; }
    }

    static void put(Context c, String name, JSONArray steps) {
        try {
            JSONObject all = new JSONObject(sp(c).getString("all", "{}"));
            all.put(name, steps);
            sp(c).edit().putString("all", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    static void delete(Context c, String name) {
        try {
            JSONObject all = new JSONObject(sp(c).getString("all", "{}"));
            all.remove(name);
            sp(c).edit().putString("all", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    /**
     * What he did, cleaned up: repeated taps once, a field typed twice kept at its last place,
     * the ad's own text marked (so the next ad puts its own title there), the last «نشر» tap marked as publish.
     */
    static JSONArray tidy(List<JSONObject> raw, Ad ad) {
        List<JSONObject> out = new ArrayList<>();
        try {
            for (JSONObject s : raw) {
                String k = s.optString("kind");
                if ("field".equals(k)) {
                    for (int i = out.size() - 1; i >= 0; i--)
                        if ("field".equals(out.get(i).optString("kind")) && out.get(i).optString("name").equals(s.optString("name"))) out.remove(i);
                    String v = s.optString("value");
                    String what = "text";
                    if (same(v, ad.title)) what = "title";
                    else if (same(v, ad.body)) what = "body";
                    else if (!ad.price.isEmpty() && digits(v).equals(digits(ad.price))) what = "price";
                    else if (!ad.city.isEmpty() && same(v, ad.city)) what = "city";
                    s.put("what", what);
                    if (!"text".equals(what)) s.remove("value");
                    if (v.trim().isEmpty()) continue;
                } else if ("photos".equals(k) || "video".equals(k)) {
                    boolean had = false;
                    for (JSONObject o : out) if (k.equals(o.optString("kind"))) had = true;
                    if (had) continue;
                    // the tap just before opened the picker: replay it as a real finger tap
                    if (!out.isEmpty() && "click".equals(out.get(out.size() - 1).optString("kind"))) out.get(out.size() - 1).put("before", k);
                } else if ("check".equals(k)) {
                    boolean had = false;
                    for (JSONObject o : out) if ("check".equals(o.optString("kind")) && o.optString("name").equals(s.optString("name"))) had = true;
                    if (had) continue;
                } else if ("click".equals(k) && !out.isEmpty()) {
                    JSONObject last = out.get(out.size() - 1);
                    if ("click".equals(last.optString("kind")) && last.optString("text").equals(s.optString("text"))) continue;
                }
                out.add(s);
            }
            for (int i = out.size() - 1; i >= 0; i--) {
                JSONObject s = out.get(i);
                if (!"click".equals(s.optString("kind"))) continue;
                if (PUBLISH.matcher(s.optString("text").trim()).matches()) { s.put("kind", "publish"); for (int j = out.size() - 1; j > i; j--) out.remove(j); }
                break;
            }
        } catch (Exception ignored) {}
        JSONArray a = new JSONArray();
        for (JSONObject s : out) a.put(s);
        return a;
    }

    static boolean hasPublish(JSONArray steps) {
        if (steps == null) return false;
        for (int i = 0; i < steps.length(); i++) if ("publish".equals(steps.optJSONObject(i).optString("kind"))) return true;
        return false;
    }

    /** One line per step, for him to check. */
    static String describe(JSONArray steps) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject s = steps.optJSONObject(i);
            String k = s.optString("kind"), line;
            switch (k) {
                case "click": line = "👆 «" + s.optString("text") + "»"; break;
                case "publish": line = "🚀 «" + s.optString("text") + "» (النشر)"; break;
                case "select": line = "📋 يختار «" + s.optString("text") + "»"; break;
                case "photos": line = "🖼 الصور"; break;
                case "video": line = "🎬 الفيديو (إذا الإعلان فيه فيديو)"; break;
                case "check": line = "✅ يعلّم على «" + s.optString("name").split("\\|")[0].trim() + "»"; break;
                case "field": {
                    String w = s.optString("what");
                    String n = s.optString("name").split("\\|")[0].trim();
                    line = "✍️ " + (w.equals("title") ? "العنوان" : w.equals("body") ? "الوصف" : w.equals("price") ? "السعر" : w.equals("city") ? "المدينة"
                            : "«" + s.optString("value") + "»") + (n.isEmpty() ? "" : " في «" + n + "»");
                    break;
                }
                default: line = k;
            }
            b.append(i + 1).append(") ").append(line).append('\n');
        }
        return b.toString().trim();
    }

    private static boolean same(String a, String b) {
        if (b == null || b.trim().isEmpty()) return false;
        return a.replaceAll("\\s+", " ").trim().equals(b.replaceAll("\\s+", " ").trim());
    }

    private static String digits(String s) {
        StringBuilder o = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch >= '0' && ch <= '9') o.append(ch);
            else if (ch >= '٠' && ch <= '٩') o.append((char) ('0' + ch - '٠'));
        }
        return o.toString();
    }
}
