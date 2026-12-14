package com.aborazan.salla;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 🎁 «الكوبونات»: the store's coupons as read from Salla's coupons page — c the code, id Salla's number, a the discount
 * («100» or «11%»), s / e the dates as Salla writes them, st the state (مفعل، معطل، منتهي…), d the description.
 * One list per store, on this phone only; a code is never written whole into the log (the log leaves the phone).
 */
final class Coupons {
    private Coupons() {}

    static final String ACTIVE = "مفعل";

    private static File file(Context c) { return new File(c.getFilesDir(), "coupons" + Stores.suffix(c) + ".json"); }

    /** The list as read just now; complete = down to the end of Salla's list (its own total when it gave one: -1 = it didn't). */
    static void save(Context c, JSONArray rows, boolean complete, int total) {
        try {
            JSONObject o = new JSONObject().put("at", System.currentTimeMillis()).put("rows", rows)
                    .put("complete", complete).put("total", total).put("store", Stores.active(c));
            try (FileOutputStream f = new FileOutputStream(file(c))) { f.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {}
    }

    private static JSONObject read(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return new JSONObject();
            return new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) { return new JSONObject(); }
    }

    /** A delete has begun: until the list is read again, the one kept here is not Salla's any more (a job cut in the middle leaves no fresh read). */
    static void old(Context c) {
        try {
            JSONObject o = read(c);
            if (o.length() == 0) return;
            o.put("old", true);
            try (FileOutputStream f = new FileOutputStream(file(c))) { f.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {}
    }
    static boolean isOld(Context c) { return read(c).optBoolean("old"); }

    static JSONArray all(Context c) { JSONArray a = read(c).optJSONArray("rows"); return a == null ? new JSONArray() : a; }
    static long at(Context c) { return read(c).optLong("at"); }
    /** Was the last read whole, and of the store open now? */
    static boolean complete(Context c) { JSONObject o = read(c); return o.optBoolean("complete") && Stores.active(c).equals(o.optString("store")); }
    static int total(Context c) { return read(c).optInt("total", -1); }

    static boolean active(JSONObject p) { return p != null && ACTIVE.equals(p.optString("st").trim()); }
    static String state(JSONObject p) { String s = p == null ? "" : p.optString("st").trim(); return s.isEmpty() ? "بدون حالة" : s; }

    /** «100 ر.س» or «11%». */
    static String amount(JSONObject p) {
        String a = p.optString("a").trim();
        return a.matches("[\\d.,٠-٩]+") ? a + " ر.س" : a;
    }

    /** At the head of a line that starts with a code: the line still runs right to left (the mark is before the bullet, never beside the code). */
    static final String RTL = "\u200F";

    /** One line a coupon: «CODE — خصم 100 ر.س — مفعل — ينتهي …» (an Arabic word right after the code keeps the numbers in their place). */
    static String line(JSONObject p) {
        StringBuilder b = new StringBuilder(p.optString("c").isEmpty() ? "(بدون رمز)" : p.optString("c"));
        if (!p.optString("a").isEmpty()) b.append(" — خصم ").append(amount(p));
        b.append(" — ").append(state(p));
        String e = p.optString("e").trim();
        if (!e.isEmpty() && !e.equals("-") && !e.contains("بدون")) b.append(" — ينتهي ").append(e);
        if (!p.optString("d").isEmpty()) b.append(" — ").append(p.optString("d"));
        return b.toString();
    }

    /** How many in each state, in the order they come: «مفعل 6 · منتهي الصلاحية 3». */
    static Map<String, Integer> states(JSONArray rows) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int k = 0; rows != null && k < rows.length(); k++) {
            JSONObject p = rows.optJSONObject(k);
            if (p == null) continue;
            String s = state(p);
            m.put(s, (m.containsKey(s) ? m.get(s) : 0) + 1);
        }
        return m;
    }

    static String statesLine(JSONArray rows) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : states(rows).entrySet()) b.append(b.length() > 0 ? " · " : "").append(e.getKey()).append(' ').append(e.getValue());
        return b.toString();
    }

    /** A code for the log: its first and last letter and its length. */
    static String mask(String code) {
        if (code == null || code.isEmpty()) return "(بدون رمز)";
        return code.charAt(0) + "***" + code.charAt(code.length() - 1) + " (" + code.length() + ")";
    }

    /** Is this coupon (code, and Salla's number when both have one) among rows? */
    static boolean has(JSONArray rows, String code, String id) {
        for (int k = 0; rows != null && k < rows.length(); k++) {
            JSONObject p = rows.optJSONObject(k);
            if (p == null || !p.optString("c").equals(code)) continue;
            String pid = p.optString("id");
            if (id == null || id.isEmpty() || pid.isEmpty() || pid.equals(id)) return true;
        }
        return false;
    }
}
