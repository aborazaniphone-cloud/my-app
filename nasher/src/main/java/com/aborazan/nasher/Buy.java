package com.aborazan.nasher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** «🛒 دوّر بايعين»: the last search's sellers, and the ones he starred (kept across searches). */
final class Buy {
    private Buy() {}

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("buy", Context.MODE_PRIVATE); }

    static String lastQuery(Context c) { return sp(c).getString("q", ""); }
    static String lastCity(Context c) { return sp(c).getString("city", ""); }
    static String lastMax(Context c) { return sp(c).getString("max", ""); }
    static int lastCount(Context c) { return sp(c).getInt("count", 30); }
    static void form(Context c, String q, String city, String max, int count) {
        sp(c).edit().putString("q", q).putString("city", city).putString("max", max).putInt("count", count).apply();
    }

    static JSONArray results(Context c) {
        try { return new JSONArray(sp(c).getString("results", "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    static void results(Context c, JSONArray a) { sp(c).edit().putString("results", a.toString()).apply(); }

    static JSONArray starred(Context c) {
        try { return new JSONArray(sp(c).getString("stars", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static boolean isStarred(Context c, String id) {
        JSONArray s = starred(c);
        for (int i = 0; i < s.length(); i++) if (id.equals(s.optJSONObject(i).optString("id"))) return true;
        return false;
    }

    static void star(Context c, JSONObject o, boolean on) {
        JSONArray s = starred(c), out = new JSONArray();
        String id = o.optString("id");
        for (int i = 0; i < s.length(); i++) if (!id.equals(s.optJSONObject(i).optString("id"))) out.put(s.optJSONObject(i));
        if (on) out.put(o);
        sp(c).edit().putString("stars", out.toString()).apply();
    }

    /** «3,500» / «٣٥٠٠» → 3500; nothing → -1. */
    static long price(JSONObject o) {
        String p = o.optString("price").replaceAll("[^0-9]", "");
        try { return p.isEmpty() ? -1 : Long.parseLong(p); } catch (Exception e) { return -1; }
    }
}
