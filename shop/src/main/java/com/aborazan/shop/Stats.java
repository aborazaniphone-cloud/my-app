package com.aborazan.shop;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Daily counts of what went out: {"20261213":[groups, people, deleted]}, kept for a year. */
final class Stats {
    private Stats() {}
    static final int GROUPS = 0, PEOPLE = 1, DELETED = 2;

    private static String day(long t) { return new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date(t)); }

    private static JSONObject all(Context c) {
        try { return new JSONObject(Data.prefs(c).getString("stats", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static synchronized void add(Context c, int what, int n) {
        if (n <= 0) return;
        try {
            JSONObject o = all(c);
            String d = day(System.currentTimeMillis());
            JSONArray a = o.optJSONArray(d);
            if (a == null) a = new JSONArray("[0,0,0]");
            a.put(what, a.optInt(what) + n);
            o.put(d, a);
            String cut = day(System.currentTimeMillis() - 366L * 86_400_000L);
            java.util.Iterator<String> it = o.keys();
            java.util.ArrayList<String> old = new java.util.ArrayList<>();
            while (it.hasNext()) { String k = it.next(); if (k.compareTo(cut) < 0) old.add(k); }
            for (String k : old) o.remove(k);
            Data.prefs(c).edit().putString("stats", o.toString()).apply();
        } catch (Exception ignored) {}
    }

    /** Totals over the last `days` days (0 = everything kept): [groups, people, deleted]. */
    static int[] sum(Context c, int days) {
        int[] s = new int[3];
        JSONObject o = all(c);
        String from = days <= 0 ? "" : day(System.currentTimeMillis() - (days - 1) * 86_400_000L);
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k.compareTo(from) < 0) continue;
            JSONArray a = o.optJSONArray(k);
            if (a != null) for (int i = 0; i < 3; i++) s[i] += a.optInt(i);
        }
        return s;
    }

    /** Groups+people reached on each of the last 7 days, oldest first. */
    static int[] week(Context c) {
        int[] w = new int[7];
        JSONObject o = all(c);
        for (int i = 0; i < 7; i++) {
            JSONArray a = o.optJSONArray(day(System.currentTimeMillis() - (6 - i) * 86_400_000L));
            if (a != null) w[i] = a.optInt(0) + a.optInt(1);
        }
        return w;
    }
}
