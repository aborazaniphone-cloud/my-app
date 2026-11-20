package com.aborazan.orudi;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Keeps the last report, and every product's price day by day,
 * so a "discount" can be checked against what the price really was before.
 */
final class Store {
    private Store() {}

    private static File reportFile(Context c) { return new File(c.getFilesDir(), "report.json"); }
    private static File historyFile(Context c) { return new File(c.getFilesDir(), "history.json"); }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    private static JSONObject readJson(File f) {
        try { return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)); }
        catch (Exception e) { return new JSONObject(); }
    }

    private static void writeJson(File f, JSONObject o) {
        try { Files.write(f.toPath(), o.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
    }

    /** Compares each product with its earlier days, writes today's prices, and saves the report. */
    static synchronized void save(Context c, String app, List<Item> items) {
        String day = today();
        JSONObject hist = readJson(historyFile(c));
        for (Item it : items) {
            // Ninja's history from 1.0/1.1 was kept under the bare name
            String k = it.id();
            JSONArray days = hist.optJSONArray(k);
            if (days == null && "ninja".equals(app)) days = hist.optJSONArray(it.key());
            if (days == null) days = new JSONArray();
            double min = 0;
            String minDay = "";
            JSONArray keep = new JSONArray();
            for (int i = 0; i < days.length(); i++) {
                JSONArray d = days.optJSONArray(i);
                if (d == null) continue;
                String dd = d.optString(0);
                if (dd.equals(day)) continue; // today's entry gets replaced
                double p = d.optDouble(1, 0);
                if (p > 0 && (min == 0 || p < min)) { min = p; minDay = dd; }
                keep.put(d);
            }
            it.prevMin = min;
            it.prevDate = minDay;
            it.tag = tag(it);
            JSONArray now = new JSONArray();
            now.put(day);
            put(now, it.best());
            put(now, it.old);
            keep.put(now);
            // only the last 90 days
            while (keep.length() > 90) keep.remove(0);
            try { hist.put(k, keep); } catch (Exception ignored) {}
        }
        // forget products not seen for a long time so the file stays small
        if (hist.length() > 6000) trim(hist);
        writeJson(historyFile(c), hist);

        // the report keeps the other shop's products from its last run
        JSONObject old = readJson(reportFile(c));
        JSONObject rep = new JSONObject();
        try {
            JSONObject times = old.optJSONObject("times");
            if (times == null) {
                times = new JSONObject();
                if (old.has("time")) times.put("ninja", old.optString("time"));
            }
            times.put(app, new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()));
            rep.put("times", times);
            JSONArray arr = new JSONArray();
            JSONArray was = old.optJSONArray("items");
            if (was != null) for (int i = 0; i < was.length(); i++) {
                JSONObject o = was.optJSONObject(i);
                if (o != null && !app.equals(o.optString("a", "ninja"))) arr.put(o);
            }
            for (Item it : items) arr.put(toJson(it));
            rep.put("items", arr);
        } catch (Exception ignored) {}
        writeJson(reportFile(c), rep);
        // compare the two shops now, while the bubble is finishing, so the report opens at once
        try { savePairs(c, load(c)); } catch (Exception ignored) {}
    }

    /** A new comparison starts clean: the old report and comparison go (the hidden price history stays). */
    static synchronized void clearReport(Context c) {
        reportFile(c).delete();
        pairsFile(c).delete();
    }

    /** Also forget every price seen before (fake-discount checks start from zero). */
    static synchronized void clearHistory(Context c) { historyFile(c).delete(); }

    private static File pairsFile(Context c) { return new File(c.getFilesDir(), "pairs.json"); }

    static long reportStamp(Context c) { return reportFile(c).lastModified(); }

    private static synchronized List<Match.Pair> savePairs(Context c, List<Item> all) {
        List<Match.Pair> ps = Match.pairs(all);
        JSONObject o = new JSONObject();
        try {
            o.put("stamp", reportStamp(c));
            JSONArray arr = new JSONArray();
            for (Match.Pair p : ps) {
                JSONArray x = new JSONArray();
                x.put(p.a.id());
                x.put(p.b.id());
                x.put(p.score);
                arr.put(x);
            }
            o.put("p", arr);
        } catch (Exception ignored) {}
        writeJson(pairsFile(c), o);
        return ps;
    }

    /** The saved comparison for this report (worked out again only if the report is newer). */
    static List<Match.Pair> pairs(Context c, List<Item> all) {
        JSONObject o = readJson(pairsFile(c));
        if (o.optLong("stamp", -1) != reportStamp(c)) return savePairs(c, all);
        java.util.Map<String, Item> byId = new java.util.HashMap<>();
        for (Item it : all) byId.put(it.id(), it);
        List<Match.Pair> out = new ArrayList<>();
        JSONArray arr = o.optJSONArray("p");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONArray x = arr.optJSONArray(i);
            if (x == null) continue;
            Item a = byId.get(x.optString(0)), b = byId.get(x.optString(1));
            if (a != null && b != null) out.add(new Match.Pair(a, b, x.optDouble(2, 1)));
        }
        return out;
    }

    private static void put(JSONArray a, double v) {
        try { a.put(Math.round(v * 100) / 100.0); } catch (Exception ignored) {}
    }

    private static String tag(Item it) {
        if (it.prevMin <= 0) return it.low7 ? "🔥 " + (it.lowText.isEmpty() ? "أقل سعر" : it.lowText) + " (حسب كيتا)" : "";
        double now = it.best();
        if (now < it.prevMin - 0.01) return "🔥 أرخص من أي يوم قبل";
        if (now <= it.prevMin + 0.01) return "＝ نفس أقل سعر شفته";
        return "⚠ كان بـ " + Item.money(it.prevMin) + " يوم " + shortDay(it.prevDate);
    }

    static String shortDay(String d) {
        // 2026-11-20 → 20/11
        String[] p = d.split("-");
        return p.length == 3 ? Integer.parseInt(p[2]) + "/" + Integer.parseInt(p[1]) : d;
    }

    private static void trim(JSONObject hist) {
        List<String> drop = new ArrayList<>();
        String cut = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(System.currentTimeMillis() - 45L * 86400000L));
        Iterator<String> ks = hist.keys();
        while (ks.hasNext()) {
            String k = ks.next();
            JSONArray days = hist.optJSONArray(k);
            if (days == null || days.length() == 0) { drop.add(k); continue; }
            JSONArray last = days.optJSONArray(days.length() - 1);
            if (last == null || last.optString(0).compareTo(cut) < 0) drop.add(k);
        }
        for (String k : drop) hist.remove(k);
    }

    private static JSONObject toJson(Item it) {
        JSONObject o = new JSONObject();
        try {
            o.put("n", it.name);
            o.put("a", it.app);
            o.put("l7", it.low7);
            o.put("lt", it.lowText);
            o.put("dpc", it.dealPct);
            o.put("s", it.section);
            o.put("w", it.word);
            o.put("p", it.price);
            o.put("o", it.old);
            o.put("dn", it.dealCount);
            o.put("dp", it.dealPrice);
            o.put("pr", it.premium);
            o.put("out", it.out);
            o.put("t", it.tag);
            o.put("pm", it.prevMin);
            o.put("pd", it.prevDate);
        } catch (Exception ignored) {}
        return o;
    }

    /** When each shop was last searched ("" if never). */
    static synchronized String time(Context c, String app) {
        JSONObject rep = readJson(reportFile(c));
        JSONObject times = rep.optJSONObject("times");
        if (times != null) return times.optString(app, "");
        return "ninja".equals(app) ? rep.optString("time", "") : "";
    }

    /** The last report's products (all shops). */
    static synchronized List<Item> load(Context c) {
        JSONObject rep = readJson(reportFile(c));
        List<Item> out = new ArrayList<>();
        JSONArray arr = rep.optJSONArray("items");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.name = o.optString("n");
            it.app = o.optString("a", "ninja");
            it.low7 = o.optBoolean("l7", false);
            it.lowText = o.optString("lt", "");
            it.dealPct = o.optDouble("dpc", 0);
            it.section = o.optString("s");
            it.word = o.optString("w");
            it.price = o.optDouble("p", 0);
            it.old = o.optDouble("o", 0);
            it.dealCount = o.optInt("dn", 0);
            it.dealPrice = o.optDouble("dp", 0);
            it.premium = o.optBoolean("pr", false);
            it.out = o.optBoolean("out", false);
            it.tag = o.optString("t");
            it.prevMin = o.optDouble("pm", 0);
            it.prevDate = o.optString("pd");
            out.add(it);
        }
        return out;
    }

    /** How many days of prices are kept (for the screen). */
    static int daysKnown(Context c) {
        JSONObject hist = readJson(historyFile(c));
        java.util.Set<String> days = new java.util.HashSet<>();
        Iterator<String> ks = hist.keys();
        int n = 0;
        while (ks.hasNext() && n++ < 300) {
            JSONArray a = hist.optJSONArray(ks.next());
            if (a == null) continue;
            for (int i = 0; i < a.length(); i++) {
                JSONArray d = a.optJSONArray(i);
                if (d != null) days.add(d.optString(0));
            }
        }
        return days.size();
    }
}
