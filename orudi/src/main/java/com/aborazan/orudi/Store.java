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
    static synchronized void save(Context c, List<Item> items) {
        String day = today();
        JSONObject hist = readJson(historyFile(c));
        for (Item it : items) {
            String k = it.key();
            JSONArray days = hist.optJSONArray(k);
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

        JSONObject rep = new JSONObject();
        try {
            rep.put("time", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()));
            JSONArray arr = new JSONArray();
            for (Item it : items) arr.put(toJson(it));
            rep.put("items", arr);
        } catch (Exception ignored) {}
        writeJson(reportFile(c), rep);
    }

    private static void put(JSONArray a, double v) {
        try { a.put(Math.round(v * 100) / 100.0); } catch (Exception ignored) {}
    }

    private static String tag(Item it) {
        if (it.prevMin <= 0) return "";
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

    /** The last report: its time and its products. */
    static synchronized List<Item> load(Context c, String[] timeOut) {
        JSONObject rep = readJson(reportFile(c));
        if (timeOut != null && timeOut.length > 0) timeOut[0] = rep.optString("time", "");
        List<Item> out = new ArrayList<>();
        JSONArray arr = rep.optJSONArray("items");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.name = o.optString("n");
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
