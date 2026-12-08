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

    static void save(Context c, JSONArray rows) {
        try {
            JSONObject o = new JSONObject().put("at", System.currentTimeMillis()).put("rows", rows);
            try (FileOutputStream f = new FileOutputStream(file(c))) { f.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {}
    }

    static JSONArray all(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return new JSONArray();
            return new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).optJSONArray("rows");
        } catch (Exception e) { return new JSONArray(); }
    }

    static long at(Context c) {
        try {
            File f = file(c);
            return f.exists() ? new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).optLong("at") : 0;
        } catch (Exception e) { return 0; }
    }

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
