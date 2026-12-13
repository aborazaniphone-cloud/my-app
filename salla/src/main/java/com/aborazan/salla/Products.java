package com.aborazan.salla;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** 📦 «منتجاتي»: the store's products read from Salla (name, price, stock, state), one list per store, on this phone. */
final class Products {
    private Products() {}

    private static File file(Context c) {
        String s = Stores.activeName(c);
        return new File(c.getFilesDir(), "products-" + Integer.toHexString((s == null ? "" : s).hashCode()) + ".json");
    }

    /** The list as read just now; complete = down to the end of Salla's list (and its own total, when it gave one: -1 = it didn't). */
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

    static JSONArray all(Context c) { JSONArray a = read(c).optJSONArray("rows"); return a == null ? new JSONArray() : a; }
    static long at(Context c) { return read(c).optLong("at"); }
    /** Was the last read whole, and of the store open now? */
    static boolean complete(Context c) { JSONObject o = read(c); return o.optBoolean("complete") && Stores.active(c).equals(o.optString("store")); }
    static int total(Context c) { return read(c).optInt("total", -1); }

    /** One line a product: «name — price ر.س — stock — state». */
    static String line(JSONObject p) {
        StringBuilder b = new StringBuilder(p.optString("n"));
        if (!p.optString("p").isEmpty()) b.append(" — ").append(p.optString("p")).append(" ر.س");
        if (!p.optString("q").isEmpty()) b.append(" — الكمية ").append(p.optString("q"));
        if (!p.optString("s").isEmpty()) b.append(" — ").append(p.optString("s"));
        return b.toString();
    }

    /** The list as text, for Claude (names and prices only, capped). */
    static String forAi(Context c) {
        JSONArray a = all(c);
        StringBuilder b = new StringBuilder();
        for (int i = 0; a != null && i < a.length() && i < 300; i++) {
            JSONObject p = a.optJSONObject(i);
            if (p == null) continue;
            b.append("- ").append(p.optString("n"));
            if (!p.optString("p").isEmpty()) b.append(" | ").append(p.optString("p"));
            if (!p.optString("s").isEmpty()) b.append(" | ").append(p.optString("s"));
            b.append('\n');
        }
        return b.toString();
    }
}
