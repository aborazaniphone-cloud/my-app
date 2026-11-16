package com.aborazan.myapp;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Saved quick replies and clipboard history (kept as JSON in SharedPreferences). */
final class Store {
    private static final int MAX_CLIPS = 150;
    private static final Pattern SLOT = Pattern.compile("\\{([^{}\\n]{1,30})\\}");

    static final class Reply {
        long id; String cat; String title; String text;
    }

    static final class Clip {
        long id; String text; long time; boolean pinned;
    }

    private Store() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("laqta", Context.MODE_PRIVATE);
    }

    // ---------- replies ----------

    static List<Reply> replies(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.contains("replies")) saveReplies(c, defaults());
        List<Reply> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("replies", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Reply r = new Reply();
                r.id = o.optLong("id");
                r.cat = o.optString("cat");
                r.title = o.optString("title");
                r.text = o.optString("text");
                out.add(r);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void saveReplies(Context c, List<Reply> list) {
        JSONArray a = new JSONArray();
        try {
            for (Reply r : list) {
                JSONObject o = new JSONObject();
                o.put("id", r.id); o.put("cat", r.cat); o.put("title", r.title); o.put("text", r.text);
                a.put(o);
            }
        } catch (Exception ignored) {}
        prefs(c).edit().putString("replies", a.toString()).apply();
    }

    static void putReply(Context c, Reply r) {
        List<Reply> list = replies(c);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == r.id) { list.set(i, r); found = true; break; }
        }
        if (!found) { r.id = System.currentTimeMillis(); list.add(r); }
        saveReplies(c, list);
    }

    static void deleteReply(Context c, long id) {
        List<Reply> list = replies(c);
        list.removeIf(r -> r.id == id);
        saveReplies(c, list);
    }

    static List<String> categories(Context c) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        for (Reply r : replies(c)) if (r.cat != null && !r.cat.trim().isEmpty()) s.add(r.cat.trim());
        return new ArrayList<>(s);
    }

    static List<String> slots(String text) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        Matcher m = SLOT.matcher(text);
        while (m.find()) s.add(m.group(1));
        return new ArrayList<>(s);
    }

    private static List<Reply> defaults() {
        String[][] d = {
                {"ترحيب", "ترحيب", "حياك الله يا {الاسم} 🌿 نوّرتنا، تفضّل وش تبي من أنواع العود؟"},
                {"أسعار", "سعر نوع", "عود {النوع}: سعر التولة {السعر} ريال، والكمية متوفرة ولله الحمد."},
                {"شحن", "مدة الشحن", "الشحن داخل المملكة خلال ٢–٣ أيام عمل، ويوصلك رقم التتبع بعد الإرسال مباشرة."},
                {"دفع", "طريقة الدفع", "التحويل على الحساب:\n{رقم الآيبان}\nباسم: {اسم صاحب الحساب}\nوأرسل لنا صورة الإيصال بعد التحويل 🙏"},
                {"شكر", "شكر بعد الطلب", "شاكرين لك ثقتك 🤍 وإن شاء الله يعجبك العود، وننتظر رأيك بعد التجربة."},
        };
        List<Reply> out = new ArrayList<>();
        long id = 1;
        for (String[] x : d) {
            Reply r = new Reply();
            r.id = id++; r.cat = x[0]; r.title = x[1]; r.text = x[2];
            out.add(r);
        }
        return out;
    }

    // ---------- clipboard history ----------

    static List<Clip> clips(Context c) {
        List<Clip> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("clips", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Clip k = new Clip();
                k.id = o.optLong("id");
                k.text = o.optString("text");
                k.time = o.optLong("time");
                k.pinned = o.optBoolean("pinned");
                out.add(k);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void saveClips(Context c, List<Clip> list) {
        JSONArray a = new JSONArray();
        try {
            for (Clip k : list) {
                JSONObject o = new JSONObject();
                o.put("id", k.id); o.put("text", k.text); o.put("time", k.time); o.put("pinned", k.pinned);
                a.put(o);
            }
        } catch (Exception ignored) {}
        prefs(c).edit().putString("clips", a.toString()).apply();
    }

    /** Adds text to the top of the history. Returns false if it was already the newest item. */
    static boolean addClip(Context c, String text) {
        if (text == null) return false;
        text = text.trim();
        if (text.isEmpty()) return false;
        List<Clip> list = clips(c);
        if (!list.isEmpty() && list.get(0).text.equals(text)) return false;
        boolean pinned = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).text.equals(text)) { pinned = list.get(i).pinned; list.remove(i); }
        }
        Clip k = new Clip();
        k.id = System.currentTimeMillis();
        k.text = text;
        k.time = k.id;
        k.pinned = pinned;
        list.add(0, k);
        int unpinned = 0;
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).pinned && ++unpinned > MAX_CLIPS) { list.remove(i); i--; }
        }
        saveClips(c, list);
        return true;
    }

    static void updateClip(Context c, Clip k) {
        List<Clip> list = clips(c);
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == k.id) list.set(i, k);
        saveClips(c, list);
    }

    static void deleteClip(Context c, long id) {
        List<Clip> list = clips(c);
        list.removeIf(k -> k.id == id);
        saveClips(c, list);
    }

    static void clearUnpinned(Context c) {
        List<Clip> list = clips(c);
        list.removeIf(k -> !k.pinned);
        saveClips(c, list);
    }

    /** Saves whatever is on the clipboard. Only works while one of our windows has focus. */
    static boolean captureClipboard(Context c) {
        try {
            ClipboardManager cm = c.getSystemService(ClipboardManager.class);
            ClipData cd = cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0) return false;
            CharSequence t = cd.getItemAt(0).coerceToText(c);
            if (t == null) return false;
            String s = t.toString().trim();
            if (s.isEmpty() || s.equals(Inserter.lastSet)) return false;
            return addClip(c, s);
        } catch (Exception e) {
            return false;
        }
    }
}
