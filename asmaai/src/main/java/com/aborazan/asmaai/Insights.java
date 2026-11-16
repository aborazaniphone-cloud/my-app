package com.aborazan.asmaai;

import com.aborazan.asmaai.ContactStore.Person;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** "Out of the box" facts about the phone book. */
final class Insights {
    private Insights() {}

    static final class Row {
        final String label; final int count; final String value;
        Row(String label, int count, String value) { this.label = label; this.count = count; this.value = value; }
    }

    static final class Section {
        final String title, note; final boolean bars;
        final ArrayList<Row> rows = new ArrayList<>();
        Section(String title, String note, boolean bars) { this.title = title; this.note = note; this.bars = bars; }
    }

    /** Counts by normalised key, remembers the first display form seen. */
    private static final class Counter {
        final HashMap<String, Integer> n = new HashMap<>();
        final LinkedHashMap<String, String> shown = new LinkedHashMap<>();
        int total;
        void add(String key, String display) {
            n.merge(key, 1, Integer::sum);
            if (!shown.containsKey(key)) shown.put(key, display);
            total++;
        }
        void add(String key) { add(key, key); }
        List<Map.Entry<String, Integer>> top(int k) {
            ArrayList<Map.Entry<String, Integer>> l = new ArrayList<>(n.entrySet());
            Collections.sort(l, (a, b) -> b.getValue() - a.getValue());
            return l.subList(0, Math.min(k, l.size()));
        }
        void into(Section s, int k, int min) {
            for (Map.Entry<String, Integer> e : top(k))
                if (e.getValue() >= min) s.rows.add(new Row(shown.get(e.getKey()), e.getValue(), null));
        }
    }

    private static final HashSet<String> STOP_LAST = new HashSet<>(Arrays.asList(
            "ابو", "ام", "بن", "بنت", "ال", "جديد", "new", "2", "1", "عمل", "شغل", "البيت", "بيت", "مكتب", "جوال", "واتس"));
    private static final HashSet<String> TITLES = new HashSet<>(Arrays.asList(
            "د", "دكتور", "الدكتور", "دكتوره", "م", "مهندس", "المهندس", "شيخ", "الشيخ", "استاذ", "الاستاذ", "ا",
            "حجي", "حاج", "الحاج", "كابتن", "مدير", "خال", "عم", "عمي", "خالي",
            "pak", "bapak", "ibu", "bu", "mas", "mbak", "haji", "dr", "eng", "mr", "mrs"));
    private static final HashSet<String> BUSINESS = new HashSet<>(Arrays.asList(
            "محل", "مؤسسه", "موسسه", "شركه", "مكتب", "مطعم", "عود", "عطور", "عطر", "بخور", "دهن", "مصنع", "ورشه",
            "صيدليه", "مستشفي", "مستوصف", "عياده", "بنك", "فندق", "توصيل", "تكسي", "ليموزين", "مندوب", "سواق",
            "صيانه", "سباك", "كهربائي", "مغسله", "بقاله", "تموينات", "معرض", "وكاله", "شحن", "جمرك", "تخليص",
            "shop", "store", "oud", "company", "hotel", "bank", "taxi", "toko", "gaharu", "cargo", "shipping"));

    static ArrayList<Section> compute(List<Person> all) {
        ArrayList<Section> out = new ArrayList<>();
        Counter countries = new Counter(), ksa = new Counter(), land = new Counter(), indo = new Counter();
        Counter family = new Counter(), first = new Counter(), kunya = new Counter(), titles = new Counter();
        Counter bizWords = new Counter(), letters = new Counter();
        int service = 0, localFmt = 0, shortN = 0, badKsa = 0, biz = 0, totalNums = 0;
        int[] digits = new int[10];
        ArrayList<Object[]> special = new ArrayList<>();
        Person longest = null, shortest = null, mostNums = null;

        for (Person p : all) {
            for (String r : p.raw) if (Num.isLocalFormat(r)) localFmt++;
            for (String n : p.nums) {
                totalNums++;
                if (Num.isService(n)) { service++; continue; }
                if (n.length() < 8) { shortN++; continue; }
                Num.Country c = Num.country(n);
                countries.add(c == null ? "؟" : c.code, c == null ? "🌐 دول أخرى" : c.flag + "  " + c.name);
                if (n.startsWith("966")) {
                    if (n.length() != 12) badKsa++;
                    else if (n.charAt(3) == '5') ksa.add(Num.ksaOperator(n));
                    else if (n.charAt(3) == '1') land.add(Num.ksaRegion(n));
                }
                if (n.startsWith("62")) indo.add(Num.indoOperator(n));
                String tail = n.length() > 9 ? n.substring(n.length() - 9) : n;
                for (int i = 0; i < tail.length(); i++) digits[tail.charAt(i) - '0']++;
                int sc = Num.specialScore(n);
                if (sc >= 10) special.add(new Object[]{sc, p.shownName(), n});
            }
            if (mostNums == null || p.nums.size() > mostNums.nums.size()) mostNums = p;
            if (p.noName()) continue;

            ArrayList<String> w = Text.words(p.name);
            if (w.isEmpty()) continue;
            if (longest == null || p.name.length() > longest.name.length()) longest = p;
            if (shortest == null || p.name.length() < shortest.name.length()) shortest = p;
            letters.add(Text.norm(w.get(0).substring(0, 1)), w.get(0).substring(0, 1));

            int start = 0;
            String k0 = Text.norm(w.get(0));
            if (TITLES.contains(k0) && w.size() > 1) { titles.add(k0, w.get(0)); start = 1; }
            if ((k0.equals("ابو") || k0.equals("ام")) && w.size() > 1) {
                kunya.add(k0 + " " + Text.norm(w.get(1)), w.get(0) + " " + w.get(1));
                start = Math.max(start, 2);
            }
            if (start < w.size()) {
                String f = w.get(start);
                String fk = Text.norm(f);
                if (fk.length() >= 2 && !fk.matches("\\d+")) first.add(fk, f);
            }
            if (w.size() - start >= 2 || (start >= 2 && w.size() > start)) {
                String l = w.get(w.size() - 1);
                String lk = Text.norm(l);
                if (lk.length() >= 3 && !STOP_LAST.contains(lk) && !lk.matches("\\d+")) family.add(lk, l);
            }
            boolean isBiz = false;
            for (String x : w) {
                String xk = Text.norm(x);
                if (BUSINESS.contains(xk)) { bizWords.add(xk, x); isBiz = true; }
            }
            if (isBiz) biz++;
        }

        Section s = new Section("🌍 أرقامك من وين؟", "توزيع الأرقام حسب الدولة", true);
        countries.into(s, 15, 1);
        if (!s.rows.isEmpty()) out.add(s);

        if (ksa.total > 0) {
            s = new Section("📶 شبكات الجوال في السعودية", "تقريبي — بعض الأرقام منقولة لشركة ثانية", true);
            ksa.into(s, 10, 1);
            out.add(s);
        }
        if (land.total > 0) {
            s = new Section("☎️ الأرقام الثابتة حسب المنطقة", "من مفتاح المنطقة", true);
            land.into(s, 10, 1);
            out.add(s);
        }
        if (indo.total > 0) {
            s = new Section("🇮🇩 شبكات إندونيسيا", "حسب بداية الرقم (08xx)", true);
            indo.into(s, 10, 1);
            out.add(s);
        }

        s = new Section("👨‍👩‍👦 أكبر العوائل في جوالك", "حسب آخر كلمة في الاسم", true);
        family.into(s, 12, 2);
        if (!s.rows.isEmpty()) out.add(s);

        s = new Section("🔤 أكثر الأسماء الأولى", "كم شخص بنفس الاسم", true);
        first.into(s, 12, 2);
        if (!s.rows.isEmpty()) out.add(s);

        if (kunya.total + titles.total > 0) {
            s = new Section("🧔 الكنى والألقاب", "أبو فلان، د.، م.، شيخ، Pak/Ibu…", true);
            kunya.into(s, 8, 1);
            titles.into(s, 8, 1);
            out.add(s);
        }

        if (!special.isEmpty()) {
            Collections.sort(special, (a, b) -> (Integer) b[0] - (Integer) a[0]);
            s = new Section("💎 أرقام مميزة", "أسهل أرقام تنحفظ في جوالك (تكرار، تسلسل، تناظر)", false);
            for (int i = 0; i < special.size() && i < 10; i++) {
                Object[] o = special.get(i);
                s.rows.add(new Row((String) o[1], 0, "‎" + Num.pretty((String) o[2])));
            }
            out.add(s);
        }

        if (biz + service > 0) {
            s = new Section("🏪 أرقام تجارية وخدمات", "محلات، شركات، عود وعطور، 800 و 920…", true);
            if (biz > 0) s.rows.add(new Row("أسماء فيها كلمة تجارية", biz, null));
            if (service > 0) s.rows.add(new Row("أرقام 800 / 920", service, null));
            bizWords.into(s, 8, 1);
            out.add(s);
        }

        int noNum = 0, noName = 0;
        for (Person p : all) { if (p.nums.isEmpty()) noNum++; if (p.noName()) noName++; }
        s = new Section("⚠️ أرقام تحتاج انتباه", "تنظيفها يسهّل الواتساب والسفر", false);
        if (localFmt > 0) s.rows.add(new Row("محفوظة بدون مفتاح دولي (+)", 0, String.valueOf(localFmt)));
        if (badKsa > 0) s.rows.add(new Row("أرقام سعودية ناقصة أو زايدة", 0, String.valueOf(badKsa)));
        if (shortN > 0) s.rows.add(new Row("أرقام قصيرة غريبة", 0, String.valueOf(shortN)));
        if (noNum > 0) s.rows.add(new Row("أسماء بدون رقم", 0, String.valueOf(noNum)));
        if (noName > 0) s.rows.add(new Row("أرقام بدون اسم", 0, String.valueOf(noName)));
        if (!s.rows.isEmpty()) out.add(s);

        s = new Section("🎲 حقائق سريعة", "", false);
        int maxD = 0, minD = 0;
        for (int i = 1; i < 10; i++) { if (digits[i] > digits[maxD]) maxD = i; if (digits[i] < digits[minD]) minD = i; }
        if (totalNums > 0) {
            s.rows.add(new Row("أكثر رقم يتكرر في أرقامك", 0, String.valueOf(maxD)));
            s.rows.add(new Row("أقل رقم يتكرر", 0, String.valueOf(minD)));
            s.rows.add(new Row("متوسط الأرقام لكل اسم", 0,
                    String.format(java.util.Locale.US, "%.2f", all.isEmpty() ? 0 : (double) totalNums / all.size())));
        }
        if (mostNums != null && mostNums.nums.size() > 1)
            s.rows.add(new Row("صاحب أكثر أرقام", 0, mostNums.shownName() + " (" + mostNums.nums.size() + ")"));
        if (longest != null) s.rows.add(new Row("أطول اسم", 0, longest.name));
        if (shortest != null) s.rows.add(new Row("أقصر اسم", 0, shortest.name));
        List<Map.Entry<String, Integer>> lt = letters.top(1);
        if (!lt.isEmpty())
            s.rows.add(new Row("أكثر حرف تبدأ فيه الأسماء", 0, letters.shown.get(lt.get(0).getKey()) + " (" + lt.get(0).getValue() + ")"));
        if (!s.rows.isEmpty()) out.add(s);
        return out;
    }
}
