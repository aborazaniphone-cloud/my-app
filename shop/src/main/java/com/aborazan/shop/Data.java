package com.aborazan.shop;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Catalog items and ready posts, with their photos, kept inside the app. */
final class Data {
    private Data() {}

    static final String ITEMS = "items", POSTS = "posts";
    static final String WAB = "com.whatsapp.w4b", WA = "com.whatsapp";

    static final class Entry {
        String id = UUID.randomUUID().toString(), title = "", desc = "", price = "";
        final ArrayList<String> images = new ArrayList<>();
        final ArrayList<String> videos = new ArrayList<>(); // content:// links to the gallery (not copied)
        final HashSet<String> doneGroups = new HashSet<>();
        int published;
        long lastPublished;

        JSONObject json() throws Exception {
            JSONArray im = new JSONArray();
            for (String s : images) im.put(s);
            JSONArray dg = new JSONArray();
            for (String s : doneGroups) dg.put(s);
            JSONArray vd = new JSONArray();
            for (String s : videos) vd.put(s);
            return new JSONObject().put("id", id).put("title", title).put("desc", desc).put("price", price)
                    .put("images", im).put("videos", vd).put("done", dg).put("published", published).put("last", lastPublished);
        }

        static Entry of(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optString("id", e.id); e.title = o.optString("title"); e.desc = o.optString("desc");
            e.price = o.optString("price"); e.published = o.optInt("published"); e.lastPublished = o.optLong("last");
            JSONArray im = o.optJSONArray("images");
            if (im != null) for (int i = 0; i < im.length(); i++) e.images.add(im.optString(i));
            JSONArray vd = o.optJSONArray("videos");
            if (vd != null) for (int i = 0; i < vd.length(); i++) e.videos.add(vd.optString(i));
            JSONArray dg = o.optJSONArray("done");
            if (dg != null) for (int i = 0; i < dg.length(); i++) e.doneGroups.add(dg.optString(i));
            return e;
        }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("shop", Context.MODE_PRIVATE); }

    static synchronized ArrayList<Entry> load(Context c, String kind) {
        ArrayList<Entry> out = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), kind + ".json");
            if (!f.exists()) return out;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Entry.of(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static synchronized void save(Context c, String kind, List<Entry> list) {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : list) a.put(e.json());
            File tmp = new File(c.getFilesDir(), kind + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
            tmp.renameTo(new File(c.getFilesDir(), kind + ".json"));
        } catch (Exception ignored) {}
    }

    static synchronized void put(Context c, String kind, Entry e) {
        ArrayList<Entry> l = load(c, kind);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(e.id)) { l.set(i, e); found = true; }
        if (!found) l.add(e);
        save(c, kind, l);
    }

    static synchronized void remove(Context c, String kind, String id) {
        ArrayList<Entry> l = load(c, kind);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id.equals(id)) {
            for (String im : l.get(i).images) img(c, im).delete();
            l.remove(i);
        }
        save(c, kind, l);
    }

    /** An independent copy for the other list (its own photo files; videos point to the same gallery files). */
    static Entry copyTo(Context c, Entry src, String kind) {
        Entry e = new Entry();
        e.title = src.title;
        e.desc = src.desc;
        e.price = ITEMS.equals(kind) ? src.price : "";
        if (POSTS.equals(kind) && !src.price.trim().isEmpty() && !src.desc.contains(src.price.trim()))
            e.desc = (src.desc.trim().isEmpty() ? "" : src.desc.trim() + "\n") + "السعر: " + src.price.trim();
        for (String im : src.images) {
            try {
                String name = UUID.randomUUID().toString() + ".jpg";
                Files.copy(img(c, im).toPath(), img(c, name).toPath());
                e.images.add(name);
            } catch (Exception ignored) {}
        }
        e.videos.addAll(src.videos);
        put(c, kind, e);
        return e;
    }

    static Entry find(Context c, String kind, String id) {
        for (Entry e : load(c, kind)) if (e.id.equals(id)) return e;
        return null;
    }

    // ------------------------------------------------------------------ photos

    static File imgDir(Context c) {
        File d = new File(c.getFilesDir(), "img");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File img(Context c, String name) { return new File(imgDir(c), name); }

    static Uri uri(String name) { return Uri.parse("content://com.aborazan.shop.img/" + name); }

    /** Copies a photo picked from the gallery into the app (shrunk to 1600px so WhatsApp sends it fast). */
    static String copyImage(Context c, Uri u) throws Exception {
        String name = UUID.randomUUID().toString() + ".jpg";
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 1600) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o2); }
        if (b == null) throw new Exception("صورة غير مدعومة");
        try (OutputStream out = new FileOutputStream(img(c, name))) { b.compress(Bitmap.CompressFormat.JPEG, 88, out); }
        b.recycle();
        return name;
    }

    /** Is the video still in the gallery? */
    static boolean videoOk(Context c, String uri) {
        try (android.os.ParcelFileDescriptor f = c.getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) {
            return f != null;
        } catch (Exception e) { return false; }
    }

    static Bitmap videoThumb(Context c, String uri, int px) {
        try { return c.getContentResolver().loadThumbnail(Uri.parse(uri), new android.util.Size(px, px), null); }
        catch (Exception e) { return null; }
    }

    static String mediaLabel(Entry e) {
        StringBuilder sb = new StringBuilder();
        if (!e.images.isEmpty()) sb.append("📷 ").append(e.images.size());
        if (!e.videos.isEmpty()) sb.append(sb.length() > 0 ? "  " : "").append("🎬 ").append(e.videos.size());
        return sb.toString();
    }

    static Bitmap thumb(Context c, String name, int px) {
        File f = img(c, name);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (Math.min(o.outWidth, o.outHeight) / (s * 2) >= px) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        return BitmapFactory.decodeFile(f.getPath(), o2);
    }

    // ------------------------------------------------------------------ sending

    /** The words that go with an item: name, description, price. Posts are just their text. */
    static String text(Entry e, boolean item) {
        if (!item) return e.desc.trim();
        StringBuilder sb = new StringBuilder();
        if (!e.title.trim().isEmpty()) sb.append("▪️ ").append(e.title.trim());
        if (!e.desc.trim().isEmpty()) sb.append(sb.length() > 0 ? "\n" : "").append(e.desc.trim());
        if (!e.price.trim().isEmpty()) sb.append(sb.length() > 0 ? "\n" : "").append("السعر: ").append(e.price.trim());
        return sb.toString();
    }

    static String joinText(List<Entry> list, boolean items) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) {
            String t = text(e, items);
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(t);
        }
        return sb.toString();
    }

    static boolean installed(Context c, String p) {
        try { c.getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { return false; }
    }

    static String waPkg(Context c) {
        String p = prefs(c).getString("wa", installed(c, WAB) ? WAB : WA);
        return installed(c, p) ? p : (installed(c, WAB) ? WAB : WA);
    }

    /** WhatsApp share with photos + text. jid (number@s.whatsapp.net) sends straight into that chat. */
    static Intent share(Context c, List<Entry> list, boolean items, String jid) { return share(c, list, items, jid, ""); }

    /** greeting goes before the offer text (e.g. "هلا أبو فهد 👋"). */
    static Intent share(Context c, List<Entry> list, boolean items, String jid, String greeting) {
        ArrayList<Uri> uris = new ArrayList<>();
        boolean hasImg = false, hasVid = false;
        for (Entry e : list) {
            for (String im : e.images) if (img(c, im).exists()) { uris.add(uri(im)); hasImg = true; }
            for (String v : e.videos) if (videoOk(c, v)) { uris.add(Uri.parse(v)); hasVid = true; }
        }
        String type = hasImg && hasVid ? "*/*" : hasVid ? "video/*" : "image/jpeg";
        String text = joinText(list, items);
        Intent i;
        if (uris.isEmpty()) {
            i = new Intent(Intent.ACTION_SEND).setType("text/plain");
        } else if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        if (!uris.isEmpty()) {
            ClipData cd = ClipData.newRawUri("", uris.get(0));
            for (int k = 1; k < uris.size(); k++) cd.addItem(new ClipData.Item(uris.get(k)));
            i.setClipData(cd);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        if (greeting != null && !greeting.isEmpty()) text = greeting + (text.isEmpty() ? "" : "\n\n" + text);
        i.putExtra(Intent.EXTRA_TEXT, text);
        if (jid != null && !jid.isEmpty()) i.putExtra("jid", jid);
        i.setPackage(waPkg(c));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** People to send offers to: one per line, "number" or "number، name" (either order). {canonical number, name} */
    static ArrayList<String[]> people(Context c) {
        ArrayList<String[]> out = new ArrayList<>();
        for (Person p : persons(c)) out.add(new String[]{p.num, p.name});
        return out;
    }

    /** One person to send offers to, with the groups (# headers) they sit under. */
    static final class Person {
        String num, name;
        final java.util.LinkedHashSet<String> tags = new java.util.LinkedHashSet<>();
    }

    /**
     * Reads the people list. A line starting with # starts a group ("# كلمنتان"); everyone under it belongs to it
     * until the next #. A lone "#" ends the group. The same number under two groups is one person in both.
     */
    static ArrayList<Person> persons(Context c) {
        ArrayList<Person> out = new ArrayList<>();
        java.util.HashMap<String, Person> byNum = new java.util.HashMap<>();
        String tag = "";
        java.util.regex.Pattern numP = java.util.regex.Pattern.compile("(?:\\+|00)?[0-9٠-٩][0-9٠-٩ \\-()]{6,}[0-9٠-٩]");
        for (String line : prefs(c).getString("people", "").split("\n")) {
            String t = line.trim();
            if (t.startsWith("#")) { tag = t.replaceAll("^#+", "").trim(); continue; }
            java.util.regex.Matcher m = numP.matcher(line);
            if (!m.find()) continue;
            String num = Num.canon(m.group());
            if (num.length() < 9) continue;
            String name = (line.substring(0, m.start()) + " " + line.substring(m.end()))
                    .replaceAll("[،,:\\-|]", " ").replaceAll("\\s+", " ").trim();
            Person p = byNum.get(num);
            if (p == null) {
                p = new Person();
                p.num = num;
                p.name = name;
                byNum.put(num, p);
                out.add(p);
            } else if (p.name.isEmpty()) p.name = name;
            if (!tag.isEmpty()) p.tags.add(tag);
        }
        return out;
    }

    /** The people groups in the order they're written, each with how many people are in it. */
    static java.util.LinkedHashMap<String, Integer> peopleGroups(Context c) {
        java.util.LinkedHashMap<String, Integer> out = new java.util.LinkedHashMap<>();
        for (String line : prefs(c).getString("people", "").split("\n")) {
            String t = line.trim();
            if (t.startsWith("#")) { String g = t.replaceAll("^#+", "").trim(); if (!g.isEmpty()) out.put(g, 0); }
        }
        for (Person p : persons(c)) for (String g : p.tags) out.put(g, out.getOrDefault(g, 0) + 1);
        return out;
    }

    static ArrayList<String> groups(Context c) {
        ArrayList<String> g = new ArrayList<>();
        for (String s : prefs(c).getString("groups", "").split("\n")) if (!s.trim().isEmpty()) g.add(s.trim());
        return g;
    }
}
