package com.aborazan.nasher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 📂 Haraj's sections, as its «أضف عرض» form lists them (read from his phone, 11 Dec 2026: assets/sections.json):
 * «حراج السيارات» ▸ brand, «حراج الأجهزة» ▸ group ▸ kind, «كل الحراج» ▸ section ▸ kind, «عقار ديل» ▸ kind.
 * Picks the path whose names the ad's own words say most — the wrong section is a ban reason, and
 * «not found in search» is mostly a car without its make. Real estate stays his (license + map).
 */
final class Sections {
    private Sections() {}

    static final String CARS = "حراج السيارات", DEVICES = "حراج الأجهزة", ALL = "كل الحراج", REAL = "عقار ديل", OTHER = "قسم غير مصنف";

    private static JSONObject tree;

    static JSONObject tree(Context c) {
        if (tree != null) return tree;
        try (InputStream in = c.getAssets().open("sections.json")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            tree = new JSONObject(b.toString("UTF-8"));
        } catch (Exception e) { tree = new JSONObject(); }
        return tree;
    }

    /** «أضف عرض»'s type for the first list: 1 car, 10 device, 8 everything else; 0 = real estate (his own). */
    static int type(List<String> path) {
        if (path.isEmpty()) return 8;
        switch (path.get(0)) {
            case CARS: return 1;
            case DEVICES: return 10;
            case REAL: return 0;
            default: return 8;
        }
    }

    /** Words that point at one name though they aren't in it (models → make, everyday words → kind). */
    private static final String[][] HINTS = {
            {"تويوتا", "كامري", "كورولا", "لاندكروزر", "لاند كروزر", "هايلكس", "يارس", "افالون", "فورتشنر", "برادو", "راف فور", "سيكويا", "اف جي", "شاص", "ربع"},
            {"هيونداي", "النترا", "اكسنت", "سوناتا", "توسان", "سنتافي", "ازيرا", "كريتا", "فيلوستر"},
            {"نيسان", "صني", "التيما", "باترول", "ماكسيما", "نافارا", "اكس تريل", "باثفايندر", "ارمادا"},
            {"شيفروليه", "تاهو", "سلفرادو", "كابرس", "ماليبو", "كمارو", "سوبربان", "ترافرس", "كابتيفا"},
            {"جي ام سي", "يوكن", "سييرا", "اكاديا"},
            {"فورد", "اكسبلورر", "تورس", "فيوجن", "موستنج", "اكسبديشن", "اف 150"},
            {"كيا", "سيراتو", "اوبتيما", "سبورتاج", "سورينتو", "كادينزا", "ريو", "بيكانتو", "كارنفال", "تيلورايد"},
            {"لكزس", "es350", "lx570", "ls460", "gx", "rx"},
            {"مرسيدس", "بنز", "s500", "e200", "g63"},
            {"ايفون iPhone", "ايفون", "آيفون", "iphone"},
            {"جالكسي اس", "جالكسي", "galaxy", "سامسونج"},
            {"اجهزة بلاي ستيشن PS", "بلايستيشن", "بلاي ستيشن", "ps5", "ps4"},
            {"لابتوب", "لاب توب", "laptop"},
            {"مكيفات", "مكيف", "سبليت", "شباك"},
            {"غسالات", "غساله", "غسالة"},
            {"ثلاجات وبرادات", "ثلاجه", "ثلاجة", "براد", "فريزر"},
            {"عطور و بخور", "عطر", "عطور", "عود", "دهن عود", "بخور", "مسك"},
            {"مجالس ومفروشات", "كنب", "كنبه", "مجلس", "جلسه", "زل"},
            {"أسرة ومراتب", "سرير", "مرتبه", "مرتبة", "غرفة نوم", "غرفه نوم"},
            {"طاولات وكراسي", "طاوله", "طاولة", "كراسي", "كرسي"},
            {"خزائن ودواليب", "دولاب", "خزانه", "خزانة"},
            {"ساعات", "ساعه", "ساعة", "رولكس", "rolex"},
            {"غنم", "خروف", "نعيمي", "نجدي", "حري", "سواكني"},
            {"أبل", "ناقه", "ناقة", "حاشي", "قعود"},
            {"قطع غيار وملحقات", "قطع غيار", "كفرات", "جنوط", "شمعات", "صدام"},
    };

    static List<String> guess(Context c, Ad a) {
        String t = Checker.norm(a.title + " " + a.title + " " + a.category + " " + (a.body.length() > 400 ? a.body.substring(0, 400) : a.body));
        JSONObject tr = tree(c);
        List<String> best = new ArrayList<>();
        double bestScore = 0;
        for (Iterator<String> i1 = tr.keys(); i1.hasNext(); ) {
            String l1 = i1.next();
            if (REAL.equals(l1)) continue; // real estate: his own (license + map)
            Object v = tr.opt(l1);
            double base = l1.equals(CARS) && "قسم السيارات".equals(Checker.section(t)) ? 1.5 : 0;
            if (v instanceof JSONArray) {
                JSONArray l2s = (JSONArray) v;
                for (int k = 0; k < l2s.length(); k++) {
                    String l2 = l2s.optString(k);
                    double s = score(l2, t) * 2 + base;
                    if (s > bestScore) { bestScore = s; best = path(l1, l2, null); }
                }
            } else if (v instanceof JSONObject) {
                JSONObject l2s = (JSONObject) v;
                for (Iterator<String> i2 = l2s.keys(); i2.hasNext(); ) {
                    String l2 = i2.next();
                    double s2 = score(l2, t);
                    JSONArray l3s = l2s.optJSONArray(l2);
                    if (s2 > bestScore) { bestScore = s2; best = path(l1, l2, null); }
                    if (l3s == null) continue;
                    for (int k = 0; k < l3s.length(); k++) {
                        String l3 = l3s.optString(k);
                        double s3 = s2 + score(l3, t) * 2;
                        if (score(l3, t) > 0 && s3 > bestScore) { bestScore = s3; best = path(l1, l2, l3); }
                    }
                }
            }
        }
        if (best.isEmpty()) best = path(ALL, OTHER, null);
        return best;
    }

    private static List<String> path(String a, String b, String c) {
        List<String> l = new ArrayList<>();
        l.add(a); l.add(b); if (c != null) l.add(c);
        return l;
    }

    /** How much the ad says this name: its own words, then its hint words. */
    private static double score(String name, String text) {
        double s = 0;
        for (String w : Checker.words(name)) {
            if (w.length() < 3 || w.equals("الكل") || w.equals("اجهزه") || w.equals("غير") || w.equals("مصنفه") || w.equals("وملحقات")) continue;
            if (has(text, w)) s += 1;
        }
        for (String[] h : HINTS) {
            if (!Checker.norm(h[0]).equals(Checker.norm(name))) continue;
            for (int i = 1; i < h.length; i++) if (has(text, Checker.norm(h[i]))) { s += 1.2; break; }
        }
        return s;
    }

    private static boolean has(String text, String w) {
        if (w.isEmpty()) return false;
        if (w.contains(" ")) return text.contains(w);
        return java.util.regex.Pattern.compile("(^|[^\\p{L}\\p{N}])(ال|و|بال)?" + java.util.regex.Pattern.quote(w) + "($|[^\\p{L}\\p{N}])").matcher(text).find();
    }

    /** The path he picked (kept on the ad), else the guess. */
    static List<String> of(Context c, Ad a) {
        if (a.hsec != null && !a.hsec.isEmpty()) {
            List<String> l = new ArrayList<>();
            for (String p : a.hsec.split(" ← ")) if (!p.trim().isEmpty()) l.add(p.trim());
            if (!l.isEmpty()) return l;
        }
        return guess(c, a);
    }

    static String text(List<String> p) { return android.text.TextUtils.join(" ← ", p); }

    /** The names under a path (for picking by hand): level 1, 2 or 3. */
    static List<String> under(Context c, List<String> p) {
        List<String> out = new ArrayList<>();
        JSONObject tr = tree(c);
        if (p.isEmpty()) { for (Iterator<String> i = tr.keys(); i.hasNext(); ) out.add(i.next()); return out; }
        Object v = tr.opt(p.get(0));
        if (p.size() == 1) {
            if (v instanceof JSONArray) for (int k = 0; k < ((JSONArray) v).length(); k++) out.add(((JSONArray) v).optString(k));
            else if (v instanceof JSONObject) for (Iterator<String> i = ((JSONObject) v).keys(); i.hasNext(); ) out.add(i.next());
        } else if (p.size() == 2 && v instanceof JSONObject) {
            JSONArray l3 = ((JSONObject) v).optJSONArray(p.get(1));
            if (l3 != null) for (int k = 0; k < l3.length(); k++) out.add(l3.optString(k));
        }
        return out;
    }
}
