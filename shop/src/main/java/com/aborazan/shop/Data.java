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

/** The ads (one list since 5.0: the old catalog items joined the posts), with their photos, kept inside the app. */
final class Data {
    private Data() {}

    /** The one list of ads, in posts.json. items.json (the old catalog) is merged into it once, see migrate(). */
    static final String POSTS = "posts";
    private static final String OLD_ITEMS = "items";
    static final String WAB = "com.whatsapp.w4b", WA = "com.whatsapp";

    static final class Entry {
        String id = UUID.randomUUID().toString(), title = "", desc = "", price = "", section = "";
        boolean pinned, archived;
        long created = System.currentTimeMillis();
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
                    .put("images", im).put("videos", vd).put("done", dg).put("published", published).put("last", lastPublished)
                    .put("sec", section).put("pin", pinned).put("arc", archived).put("at", created);
        }

        static Entry of(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optString("id", e.id); e.title = o.optString("title"); e.desc = o.optString("desc");
            e.price = o.optString("price"); e.published = o.optInt("published"); e.lastPublished = o.optLong("last");
            e.section = o.optString("sec"); e.pinned = o.optBoolean("pin"); e.archived = o.optBoolean("arc");
            e.created = o.optLong("at", 0); // 0 = from before 5.0: Ads.stamp gives it a date that keeps the order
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

    private static boolean checked;

    /** After a restore: look again for an old list to merge. */
    static synchronized void recheck() { checked = false; }

    static synchronized ArrayList<Entry> load(Context c, String kind) {
        if (!checked) { migrate(c); checked = true; }
        return read(c, kind);
    }

    private static ArrayList<Entry> read(Context c, String kind) {
        ArrayList<Entry> out = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), kind + ".json");
            if (!f.exists()) return out;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Entry.of(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    /** true = the list is on disk. */
    static synchronized boolean save(Context c, String kind, List<Entry> list) {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : list) a.put(e.json());
            File tmp = new File(c.getFilesDir(), kind + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
            return tmp.renameTo(new File(c.getFilesDir(), kind + ".json"));
        } catch (Exception ex) { return false; }
    }

    /**
     * Once, on the first start of 5.0: the old catalog items (items.json) join the ads, each still sending the same
     * words, and every ad gets a date. The old file is kept as items.old.json, and only after the new list is written.
     */
    private static void migrate(Context c) {
        File old = new File(c.getFilesDir(), OLD_ITEMS + ".json");
        boolean had = old.exists();
        ArrayList<Entry> ads = read(c, POSTS);
        ArrayList<String> orphans = new ArrayList<>(), log = new ArrayList<>();
        boolean changed = false;
        if (had) changed = Ads.merge(ads, read(c, OLD_ITEMS), n -> img(c, n).length(), orphans, log);
        if (Ads.stamp(ads)) changed = true;
        if (changed && !save(c, POSTS, ads)) return; // not written: leave everything as it is, try again next start
        if (!had) return;
        File keep = new File(c.getFilesDir(), OLD_ITEMS + ".old.json");
        if (keep.exists()) keep.delete();
        if (!old.renameTo(keep)) old.delete();
        for (String im : orphans) img(c, im).delete();
        Journal.w(c, "🔀 الأصناف والعروض صارت قائمة وحدة «إعلاناتي» (" + ads.size() + " إعلان)");
        for (String l : log) Journal.w(c, l);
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

    static Bitmap thumb(Context c, String name, int px) { return thumb(c, name, px, null); }

    private static Bitmap thumb(Context c, String name, int px, Bitmap.Config cfg) {
        File f = img(c, name);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (Math.min(o.outWidth, o.outHeight) / (s * 2) >= px) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        if (cfg != null) o2.inPreferredConfig = cfg;
        return BitmapFactory.decodeFile(f.getPath(), o2);
    }

    // ------------------------------------------------------------------ covers for the grid

    /** Squares already cut, by "file@size": scrolling back shows them at once. About 24 MB at most. */
    private static final android.util.LruCache<String, Bitmap> COVERS = new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    /** null = the ad has no photo or video. */
    static String coverKey(Entry e, int px) {
        if (!e.images.isEmpty()) return e.images.get(0) + "@" + px;
        if (!e.videos.isEmpty()) return e.videos.get(0) + "@" + px;
        return null;
    }

    static Bitmap coverCached(String key) { return key == null ? null : COVERS.get(key); }

    /** The ad's first photo (or its video's frame) as a square of px. Slow the first time: call it off the main thread. */
    static Bitmap cover(Context c, Entry e, int px) {
        String key = coverKey(e, px);
        if (key == null) return null;
        Bitmap b = COVERS.get(key);
        if (b != null) return b;
        Bitmap raw = !e.images.isEmpty() ? thumb(c, e.images.get(0), px, Bitmap.Config.RGB_565) : videoThumb(c, e.videos.get(0), px);
        if (raw == null) return null;
        b = square(raw, px);
        COVERS.put(key, b);
        return b;
    }

    private static Bitmap square(Bitmap src, int px) {
        int s = Math.min(src.getWidth(), src.getHeight());
        if (s <= 0) return src;
        int x = (src.getWidth() - s) / 2, y = (src.getHeight() - s) / 2;
        Bitmap out;
        if (s > px) {
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(px / (float) s, px / (float) s);
            out = Bitmap.createBitmap(src, x, y, s, s, m, true);
        } else out = Bitmap.createBitmap(src, x, y, s, s);
        if (out != src) src.recycle();
        return out;
    }

    // ------------------------------------------------------------------ sending

    /** The words an ad sends: its text, then «السعر: …» when a price is written. */
    static String text(Entry e) { return Ads.text(e); }

    static String joinText(List<Entry> list) { return Ads.joinText(list); }

    static boolean installed(Context c, String p) {
        try { c.getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { return false; }
    }

    static String waPkg(Context c) {
        String p = prefs(c).getString("wa", installed(c, WAB) ? WAB : WA);
        return installed(c, p) ? p : (installed(c, WAB) ? WAB : WA);
    }

    /** WhatsApp share with photos + text. jid (number@s.whatsapp.net) sends straight into that chat. */
    static Intent share(Context c, List<Entry> list, String jid) { return share(c, list, jid, ""); }

    /** greeting goes before the offer text (e.g. "هلا أبو فهد 👋"). */
    static Intent share(Context c, List<Entry> list, String jid, String greeting) {
        ArrayList<Uri> uris = new ArrayList<>();
        boolean hasImg = false, hasVid = false;
        for (Entry e : list) {
            for (String im : e.images) if (img(c, im).exists()) { uris.add(uri(im)); hasImg = true; }
            for (String v : e.videos) if (videoOk(c, v)) { uris.add(Uri.parse(v)); hasVid = true; }
        }
        String type = hasImg && hasVid ? "*/*" : hasVid ? "video/*" : "image/jpeg";
        String text = joinText(list);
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

    /**
     * Puts these numbers under «# group» in the people list (the group is made at the end if it isn't there),
     * skipping any already under it. Returns how many were added.
     */
    static int addToPeopleGroup(Context c, String group, java.util.List<String> nums, java.util.Map<String, String> names) {
        String g = group.replaceAll("[\\r\\n#]", " ").replaceAll("\\s+", " ").trim();
        if (g.isEmpty() || nums.isEmpty()) return 0;
        ArrayList<String> lines = new ArrayList<>(java.util.Arrays.asList(prefs(c).getString("people", "").split("\n", -1)));
        if (lines.size() == 1 && lines.get(0).trim().isEmpty()) lines.clear();
        int head = -1;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("#") && t.replaceAll("^#+", "").trim().equals(g)) { head = i; break; }
        }
        java.util.HashSet<String> have = new java.util.HashSet<>();
        int end = lines.size();
        if (head >= 0) {
            for (int i = head + 1; i < lines.size(); i++) {
                String t = lines.get(i).trim();
                if (t.startsWith("#")) { end = i; break; }
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:\\+|00)?[0-9٠-٩][0-9٠-٩ \\-()]{6,}[0-9٠-٩]").matcher(t);
                if (m.find()) have.add(Num.canon(m.group()));
            }
            while (end > head + 1 && lines.get(end - 1).trim().isEmpty()) end--;
        } else {
            while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) lines.remove(lines.size() - 1);
            if (!lines.isEmpty()) lines.add("");
            lines.add("# " + g);
            end = lines.size();
        }
        ArrayList<String> add = new ArrayList<>();
        for (String n : nums) {
            String k = Num.canon(n);
            if (k.length() < 9 || !have.add(k)) continue;
            String nm = names == null || names.get(n) == null ? "" : names.get(n).replaceAll("[\\r\\n#،,]", " ").replaceAll("\\s+", " ").trim();
            add.add("+" + k.replace("+", "") + (nm.isEmpty() ? "" : "، " + nm));
        }
        if (add.isEmpty()) return 0;
        lines.addAll(end, add);
        prefs(c).edit().putString("people", String.join("\n", lines)).apply();
        fixRepeatedNames(c);
        return add.size();
    }

    /**
     * Shop 6.4 and before could give many members of a group the same «~ name» (a neighbour's): a name written for
     * 3 or more numbers under one group is taken off them. Returns how many lines it changed.
     */
    static int fixRepeatedNames(Context c) {
        String text = prefs(c).getString("people", "");
        if (text.isEmpty()) return 0;
        String[] lines = text.split("\n", -1);
        java.util.HashMap<String, Integer> count = new java.util.HashMap<>();
        String tag = "";
        for (String l : lines) {
            String t = l.trim();
            if (t.startsWith("#")) { tag = t; continue; }
            int k = t.indexOf("، ");
            if (t.startsWith("+") && k > 0) count.merge(tag + "\u0000" + t.substring(k + 2).trim(), 1, Integer::sum);
        }
        int changed = 0;
        tag = "";
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("#")) { tag = t; continue; }
            int k = t.indexOf("، ");
            if (t.startsWith("+") && k > 0 && count.getOrDefault(tag + "\u0000" + t.substring(k + 2).trim(), 0) >= 3) {
                lines[i] = t.substring(0, k);
                changed++;
            }
        }
        if (changed > 0) prefs(c).edit().putString("people", String.join("\n", lines)).apply();
        return changed;
    }

    /** Takes «# group» and the lines under it out of the people list. */
    static boolean removePeopleGroup(Context c, String group) {
        String[] lines = prefs(c).getString("people", "").split("\n", -1);
        ArrayList<String> out = new ArrayList<>();
        boolean in = false, ch = false;
        for (String l : lines) {
            String t = l.trim();
            if (t.startsWith("#")) in = t.replaceAll("^#+", "").trim().equals(group);
            if (in) { ch = true; continue; }
            out.add(l);
        }
        if (ch) prefs(c).edit().putString("people", String.join("\n", out).replaceAll("\n{3,}", "\n\n").trim()).apply();
        return ch;
    }

    /**
     * Your groups list without WhatsApp's cut copies: «سحر الشرق لل…» goes when «💫 سحر الشرق للعود الطبيعي💫» is there.
     * Returns how many went.
     */
    static int dropCutGroups(Context c) {
        ArrayList<String> gs = new ArrayList<>();
        for (String s : prefs(c).getString("groups", "").split("\n")) if (!s.trim().isEmpty()) gs.add(s.trim());
        ArrayList<String> keep = new ArrayList<>();
        int gone = 0;
        for (String g : gs) {
            String x = g.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "").trim();
            boolean cut = x.endsWith("…") || x.endsWith("...");
            String p = ShopBubble.norm(x.replaceAll("(…|\\.\\.\\.)$", ""));
            boolean covered = false;
            if (cut && p.length() >= 3) for (String o : gs) {
                String ox = o.trim();
                if (ox.equals(g) || ox.endsWith("…") || ox.endsWith("...")) continue;
                if (ShopBubble.norm(ox).startsWith(p)) { covered = true; break; }
            }
            if (covered) gone++; else keep.add(g);
        }
        if (gone > 0) prefs(c).edit().putString("groups", String.join("\n", keep)).apply();
        return gone;
    }

    /** The short name the owner chose for a WhatsApp group in contacts (its own name when none). */
    static String groupAlias(Context c, String waGroup) { return prefs(c).getString("cnAlias:" + waGroup, waGroup); }

    static void setGroupAlias(Context c, String waGroup, String alias) {
        if (alias.equals(waGroup)) prefs(c).edit().remove("cnAlias:" + waGroup).apply();
        else prefs(c).edit().putString("cnAlias:" + waGroup, alias).apply();
    }

    /**
     * «# old» becomes «# new» in the people list (merged into «# new» if that is there too). Returns true if it changed.
     */
    static boolean renamePeopleGroup(Context c, String old, String neu) {
        String t = prefs(c).getString("people", "");
        String[] lines = t.split("\n", -1);
        boolean ch = false;
        for (int i = 0; i < lines.length; i++) {
            String x = lines[i].trim();
            if (x.startsWith("#") && x.replaceAll("^#+", "").trim().equals(old)) { lines[i] = "# " + neu; ch = true; }
        }
        if (ch) prefs(c).edit().putString("people", String.join("\n", lines)).apply();
        return ch;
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

    /** Has this app gathered this WhatsApp group's members (saved them, or found them all saved already)? */
    static boolean membersTaken(Context c, String waGroup) {
        String clean = waGroup.replaceAll("[\\p{So}\\p{Cn}\\u200d\\ufe0f]", "").replaceAll("\\s+", " ").trim();
        SharedPreferences p = prefs(c);
        for (String n : new String[]{waGroup, clean, groupAlias(c, waGroup), groupAlias(c, clean)})
            if (p.contains("cn:" + n) || p.getBoolean("cnAll:" + n, false)) return true;
        return false;
    }

    static ArrayList<String> groups(Context c) {
        ArrayList<String> g = new ArrayList<>();
        for (String s : prefs(c).getString("groups", "").split("\n")) if (!s.trim().isEmpty()) g.add(s.trim());
        return g;
    }
}
