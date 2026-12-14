package com.aborazan.salla;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 🏪 Several Salla stores, each with its own login: one in-app-browser profile per store, and its own
 * settings files («salla», «report», «follow» + «_s2»…). The first store keeps the original names,
 * so nothing that was there before moves. Everything follows the active store.
 */
final class Stores {
    private Stores() {}

    /** Kept per phone, whatever the store: where the bubble sits, which WhatsApp, the app's own switches. */
    private static final String[] COPIED = {"waPkg", "floatOn", "noDup", "bx", "by", "cx", "cy", "sendInvoice", "sendConfirm", "sendLabel"};

    static SharedPreferences g(Context c) { return c.getApplicationContext().getSharedPreferences("stores", Context.MODE_PRIVATE); }

    static JSONArray all(Context c) {
        try {
            String s = g(c).getString("list", "");
            if (!s.isEmpty()) return new JSONArray(s);
        } catch (Exception ignored) {}
        JSONArray a = new JSONArray();
        try { a.put(new JSONObject().put("id", "").put("name", "متجري")); } catch (Exception ignored) {}
        return a;
    }

    private static void save(Context c, JSONArray a) { g(c).edit().putString("list", a.toString()).apply(); }

    static String active(Context c) { return g(c).getString("active", ""); }

    /** «» for the first store, «_s2» … for the others: added to the settings files' names. */
    static String suffix(Context c) { String a = active(c); return a.isEmpty() ? "" : "_" + a; }

    static int count(Context c) { return all(c).length(); }

    static String name(Context c, String id) {
        JSONArray a = all(c);
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null && id.equals(o.optString("id"))) return o.optString("name"); }
        return "متجري";
    }

    static String activeName(Context c) { return name(c, active(c)); }

    /** A new store (its settings start with this phone's own switches); its id. */
    static String add(Context c, String name) {
        JSONArray a = all(c);
        int max = 1;
        for (int i = 0; i < a.length(); i++) {
            String id = a.optJSONObject(i).optString("id");
            if (id.startsWith("s")) try { max = Math.max(max, Integer.parseInt(id.substring(1))); } catch (Exception ignored) {}
        }
        String id = "s" + (max + 1);
        try { a.put(new JSONObject().put("id", id).put("name", name)); } catch (Exception ignored) {}
        save(c, a);
        SharedPreferences from = Order.prefs(c), to = c.getApplicationContext().getSharedPreferences("salla_" + id, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = to.edit();
        for (String k : COPIED) {
            Object v = from.getAll().get(k);
            if (v instanceof String) e.putString(k, (String) v);
            else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) e.putInt(k, (Integer) v);
        }
        e.apply();
        return id;
    }

    static void rename(Context c, String id, String name) {
        JSONArray a = all(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) try { o.put("name", name); } catch (Exception ignored) {}
        }
        save(c, a);
    }

    /** Gone: its login and its settings. Not the active one, not the last one. */
    static boolean remove(Context c, String id) {
        if (id.equals(active(c)) || count(c) < 2) return false;
        JSONArray a = all(c), out = new JSONArray();
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null && !id.equals(o.optString("id"))) out.put(o); }
        save(c, out);
        String s = id.isEmpty() ? "" : "_" + id;
        for (String f : new String[]{"salla", "report", "follow"}) {
            if (s.isEmpty()) c.getApplicationContext().getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().apply();
            else c.getApplicationContext().deleteSharedPreferences(f + s);
        }
        if (!id.isEmpty() && multi()) {
            try { androidx.webkit.ProfileStore.getInstance().deleteProfile(profile(id)); } catch (Throwable ignored) {}
        } else if (id.isEmpty()) {
            try { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); } catch (Throwable ignored) {}
        }
        return true;
    }

    /** Another store: its alarms set, Salla's screen closed (it opens again on the new store's login). */
    static void switchTo(Context c, String id) {
        g(c).edit().putString("active", id).apply();
        SallaWebActivity.closeForSwitch();
        try { Report.schedule(c); } catch (Exception ignored) {}
        try { Follow.schedule(c); } catch (Exception ignored) {}
    }

    // ---- the in-app browser: one profile (cookies, storage) per store

    static boolean multi() {
        try { return androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE); }
        catch (Throwable e) { return false; }
    }

    private static String profile(String id) { return "store_" + id; }

    /** null = the original (first store's) profile. */
    static String profileName(Context c) { String id = active(c); return id.isEmpty() || !multi() ? null : profile(id); }

    /** Right after «new WebView(…)», before anything else: the active store's login. */
    static void attach(Context c, WebView w) {
        String p = profileName(c);
        if (p == null) return;
        try {
            androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(p);
            androidx.webkit.WebViewCompat.setProfile(w, p);
        } catch (Throwable e) { Pilot.note("🏪 profile " + p + " failed: " + e); }
    }

    /** The active store's cookies. */
    static CookieManager cookies(Context c) {
        String p = profileName(c);
        if (p == null) return CookieManager.getInstance();
        try { return androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(p).getCookieManager(); }
        catch (Throwable e) { return CookieManager.getInstance(); }
    }
}
