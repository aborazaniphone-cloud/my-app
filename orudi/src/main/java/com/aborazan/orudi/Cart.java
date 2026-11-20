package com.aborazan.orudi;

import android.content.Context;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * The baskets inside عروضي: one for Ninja, one for Keeta.
 * Each line keeps the product's name, price and how many, so "اعتمد" still works after a new search.
 */
final class Cart {
    private Cart() {}

    static final class Line {
        String id, app, name;
        double price;
        int qty;
    }

    private static String cachedText;
    private static JSONObject cached;

    /** Parsed once and kept until the basket changes (a card asks for its quantity many times). */
    private static synchronized JSONObject read(Context c) {
        String t = Prefs.p(c).getString("cart", "{}");
        if (!t.equals(cachedText)) {
            try { cached = new JSONObject(t); } catch (Exception e) { cached = new JSONObject(); }
            cachedText = t;
        }
        try { return new JSONObject(cachedText); } catch (Exception e) { return new JSONObject(); }
    }

    /** Read-only look at the basket, without copying it. */
    private static synchronized JSONObject peek(Context c) {
        read(c);
        return cached;
    }

    private static void write(Context c, JSONObject o) { Prefs.p(c).edit().putString("cart", o.toString()).apply(); }

    /** The 1.2 basket was only a list of ticked products: bring them over with 1 each. */
    static void migrate(Context c, List<Item> all) {
        Set<String> old = Prefs.picks(c);
        if (old.isEmpty()) return;
        for (Item it : all) if (old.contains(it.id())) add(c, it, 1);
        Prefs.clearPicks(c);
    }

    static int qty(Context c, String id) {
        JSONObject o = peek(c).optJSONObject(id);
        return o == null ? 0 : o.optInt("q", 0);
    }

    /** "Buy 3 for…" offers start at 3, others at 1. */
    static int startQty(Item it) { return it.hasDeal() && it.dealCount > 1 && it.dealCount <= 12 ? it.dealCount : 1; }

    static void add(Context c, Item it, int q) {
        JSONObject all = read(c);
        try {
            JSONObject o = new JSONObject();
            o.put("a", it.app);
            o.put("n", it.name);
            o.put("p", it.best());
            o.put("q", Math.max(1, q));
            all.put(it.id(), o);
        } catch (Exception ignored) {}
        write(c, all);
    }

    static void setQty(Context c, String id, int q) {
        JSONObject all = read(c);
        JSONObject o = all.optJSONObject(id);
        if (o == null) return;
        if (q <= 0) all.remove(id);
        else try { o.put("q", Math.min(50, q)); } catch (Exception ignored) {}
        write(c, all);
    }

    static void remove(Context c, String id) { setQty(c, id, 0); }

    static void clear(Context c, String app) {
        JSONObject all = read(c);
        List<String> drop = new ArrayList<>();
        Iterator<String> ks = all.keys();
        while (ks.hasNext()) {
            String k = ks.next();
            JSONObject o = all.optJSONObject(k);
            if (app == null || (o != null && app.equals(o.optString("a")))) drop.add(k);
        }
        for (String k : drop) all.remove(k);
        write(c, all);
    }

    static List<Line> lines(Context c, String app) {
        List<Line> out = new ArrayList<>();
        JSONObject all = read(c);
        Iterator<String> ks = all.keys();
        while (ks.hasNext()) {
            String k = ks.next();
            JSONObject o = all.optJSONObject(k);
            if (o == null) continue;
            if (app != null && !app.equals(o.optString("a"))) continue;
            Line l = new Line();
            l.id = k;
            l.app = o.optString("a");
            l.name = o.optString("n");
            l.price = o.optDouble("p", 0);
            l.qty = o.optInt("q", 1);
            out.add(l);
        }
        return out;
    }

    static int count(Context c) { return peek(c).length(); }

    /** The last "اعتمد" result, shown in the basket. */
    static String lastResult(Context c, String app) { return Prefs.p(c).getString("cart_res_" + app, ""); }
    static void setLastResult(Context c, String app, String s) { Prefs.p(c).edit().putString("cart_res_" + app, s).apply(); }
}
