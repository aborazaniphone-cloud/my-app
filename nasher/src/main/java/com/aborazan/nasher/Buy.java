package com.aborazan.nasher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** «🛒 دوّر بايعين»: the search form, and the last search's results in memory only (nothing about sellers is saved). */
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

    /** The last search's results: in memory only, never written to the phone. Gone when the app closes. */
    private static JSONArray results = new JSONArray();
    private static boolean wiped;

    static JSONArray results(Context c) { wipeOld(c); return results; }
    static void results(Context c, JSONArray a) { wipeOld(c); results = a; }

    /** Versions up to 2.2 kept the results and the starred sellers (with their numbers) on the phone: delete them. */
    static void wipeOld(Context c) {
        if (wiped) return;
        wiped = true;
        sp(c).edit().remove("results").remove("stars").apply();
    }

    /** «3,500» / «٣٥٠٠» → 3500; nothing → -1. */
    static long price(JSONObject o) {
        String p = o.optString("price").replaceAll("[^0-9]", "");
        try { return p.isEmpty() ? -1 : Long.parseLong(p); } catch (Exception e) { return -1; }
    }
}
