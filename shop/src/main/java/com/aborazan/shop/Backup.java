package com.aborazan.shop;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * One .zip with everything: the settings and lists (settings.json), the ads (data/posts.json) and their photos (img/…).
 * Videos stay links to the gallery. Backups made before 5.0 have no data/posts.json: restoring one leaves the ads as they are.
 */
final class Backup {
    private Backup() {}
    /** Never written to a backup file: the AI key is the owner's secret. */
    private static final java.util.Set<String> SKIP = new java.util.HashSet<>(java.util.Arrays.asList("aiKey"));
    private static final String ADS = "data/posts.json";

    /** How many ads the last restore brought back; -1 = the file had none (a backup from before 5.0). */
    static int restoredAds = -1;

    static int write(Context c, Uri to) throws Exception {
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : Data.prefs(c).getAll().entrySet()) {
            if (SKIP.contains(e.getKey())) continue;
            Object v = e.getValue();
            JSONObject o = new JSONObject();
            if (v instanceof String) o.put("s", v);
            else if (v instanceof Integer) o.put("i", v);
            else if (v instanceof Long) o.put("l", v);
            else if (v instanceof Boolean) o.put("b", v);
            else if (v instanceof Float) o.put("f", ((Float) v).doubleValue());
            else if (v instanceof java.util.Set) o.put("set", new JSONArray((java.util.Set<?>) v));
            else continue;
            prefs.put(e.getKey(), o);
        }
        JSONObject root = new JSONObject().put("app", "shop").put("v", 2).put("at", System.currentTimeMillis()).put("prefs", prefs);
        int n = 0;
        Data.load(c, Data.POSTS); // an old list waiting to be merged is merged before it is copied
        File ads = new File(c.getFilesDir(), Data.POSTS + ".json");
        try (OutputStream os = c.getContentResolver().openOutputStream(to, "wt"); ZipOutputStream z = new ZipOutputStream(os)) {
            z.putNextEntry(new ZipEntry("settings.json"));
            z.write(root.toString(1).getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            if (ads.exists()) {
                z.putNextEntry(new ZipEntry(ADS));
                java.nio.file.Files.copy(ads.toPath(), z);
                z.closeEntry();
            }
            File[] imgs = Data.imgDir(c).listFiles();
            if (imgs != null) for (File f : imgs) {
                if (!f.isFile()) continue;
                z.putNextEntry(new ZipEntry("img/" + f.getName()));
                java.nio.file.Files.copy(f.toPath(), z);
                z.closeEntry();
                n++;
            }
        }
        return n;
    }

    /** Replaces everything with the backup's contents (the AI key on this phone is kept). Returns how many photos came back. */
    static int read(Context c, Uri from) throws Exception {
        JSONObject root = null;
        int n = 0;
        File tmp = new File(c.getCacheDir(), "restore");
        deleteAll(tmp);
        tmp.mkdirs();
        File adsTmp = new File(c.getCacheDir(), "restore-ads.json");
        adsTmp.delete();
        restoredAds = -1;
        try (InputStream is = c.getContentResolver().openInputStream(from); ZipInputStream z = new ZipInputStream(is)) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName();
                if (name.equals("settings.json")) {
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    int r;
                    while ((r = z.read(buf)) > 0) b.write(buf, 0, r);
                    root = new JSONObject(b.toString("UTF-8"));
                } else if (name.equals(ADS)) {
                    try (OutputStream o = new java.io.FileOutputStream(adsTmp)) {
                        int r;
                        while ((r = z.read(buf)) > 0) o.write(buf, 0, r);
                    }
                } else if (name.startsWith("img/") && !name.contains("..") && name.length() > 4) {
                    File out = new File(tmp, name.substring(4));
                    try (OutputStream o = new java.io.FileOutputStream(out)) {
                        int r;
                        while ((r = z.read(buf)) > 0) o.write(buf, 0, r);
                    }
                    n++;
                }
            }
        }
        if (root == null || !"shop".equals(root.optString("app"))) { adsTmp.delete(); throw new IllegalArgumentException("هذا مو ملف نسخة من متجري"); }
        if (adsTmp.exists()) {
            int count = new JSONArray(new String(java.nio.file.Files.readAllBytes(adsTmp.toPath()), StandardCharsets.UTF_8)).length(); // throws if it isn't a list
            File dst = new File(c.getFilesDir(), Data.POSTS + ".json");
            java.nio.file.Files.copy(adsTmp.toPath(), dst.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            adsTmp.delete();
            restoredAds = count;
        }
        Data.recheck();
        JSONObject prefs = root.getJSONObject("prefs");
        SharedPreferences sp = Data.prefs(c);
        String key = sp.getString("aiKey", "");
        SharedPreferences.Editor ed = sp.edit().clear();
        java.util.Iterator<String> it = prefs.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject o = prefs.getJSONObject(k);
            if (o.has("s")) ed.putString(k, o.getString("s"));
            else if (o.has("i")) ed.putInt(k, o.getInt("i"));
            else if (o.has("l")) ed.putLong(k, o.getLong("l"));
            else if (o.has("b")) ed.putBoolean(k, o.getBoolean("b"));
            else if (o.has("f")) ed.putFloat(k, (float) o.getDouble("f"));
            else if (o.has("set")) {
                java.util.HashSet<String> set = new java.util.HashSet<>();
                JSONArray a = o.getJSONArray("set");
                for (int i = 0; i < a.length(); i++) set.add(a.getString(i));
                ed.putStringSet(k, set);
            }
        }
        if (!key.isEmpty()) ed.putString("aiKey", key);
        ed.putString("pubPost", "").putBoolean("pubAuto", false);
        ed.commit();
        File dir = Data.imgDir(c);
        File[] got = tmp.listFiles();
        if (got != null) for (File f : got) {
            File dst = new File(dir, f.getName());
            if (dst.exists()) dst.delete();
            if (!f.renameTo(dst)) java.nio.file.Files.copy(f.toPath(), dst.toPath());
        }
        deleteAll(tmp);
        return n;
    }

    private static void deleteAll(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteAll(x);
        f.delete();
    }
}
