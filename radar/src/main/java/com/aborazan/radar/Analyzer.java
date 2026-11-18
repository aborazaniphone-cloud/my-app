package com.aborazan.radar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the group messages with word lists (no AI): offers vs requests, which forests are offered and asked
 * for, product types, prices per tola / kilo / gram, "sold" messages, the busiest sellers, groups and hours.
 */
final class Analyzer {
    private Analyzer() {}

    static final String OFFER = "عرض", REQUEST = "طلب", OTHER = "كلام";

    // display name → spellings people use
    static final String[][] ORIGINS = {
            {"كمبودي", "كمبودي", "كمبوديا", "كمبوديه", "كمبودية"},
            {"هندي", "هندي", "هنديه", "اسامي", "آسامي", "اسام"},
            {"ماليزي", "ماليزي", "ماليزيا", "ماليزيه"},
            {"اندونيسي", "اندونيسي", "اندونيسيا", "اندونيسيه", "اندو"},
            {"ميروكي", "ميروكي", "مروكي", "ميروك", "مروك", "ميروكيه", "مروكيه"},
            {"كلمنتان", "كلمنتان", "كلمنتاني", "كليمنتان", "كالمنتان"},
            {"بورنيو", "بورنيو", "برنيو"},
            {"بابوا", "بابوا", "بابوي", "بابوه"},
            {"سومطرة", "سومطره", "سومطري", "سوماطرا"},
            {"سيوفي", "سيوفي", "سيوفيه"},
            {"سيلاني", "سيلاني", "سيلان"},
            {"لاوسي", "لاوسي", "لاوس"},
            {"تايلندي", "تايلندي", "تايلاندي", "تايلند", "تايلاند"},
            {"فيتنامي", "فيتنامي", "فيتنام"},
            {"سريلانكي", "سريلانكي", "سريلانكا"},
            {"بورمي", "بورمي", "بورما", "ميانمار"},
            {"بنغالي", "بنغالي", "بنقالي", "بنغلاديش"},
            {"ترات", "ترات", "تراتي"},
    };
    static final String[][] TYPES = {
            {"دهن", "دهن", "دهون", "زيت"},
            {"بخور / قطع", "بخور", "خشب", "قطع", "قطعه", "حبات"},
            {"دقة", "دقه", "دق"},
            {"تراب", "تراب"},
            {"معمول", "معمول", "معمولات", "مبخر"},
            {"كسر / نشارة", "كسر", "نشاره", "برادة", "براده"},
    };
    static final String[] BUY = {"مطلوب", "ابحث عن", "ادور", "ابي", "ابغى", "ابغي", "ودي", "احتاج", "من عنده", "مين عنده",
            "مين يبيع", "احد عنده", "شراء", "اشتري", "نشتري", "مطلوبه", "نبي", "نبغى"};
    static final String[] SELL = {"للبيع", "متوفر", "متوفره", "جاهز", "عرض", "عروض", "تخفيض", "خصم", "بسعر", "السعر",
            "كميه", "للطلب", "للتواصل", "فقط ب", "الحبه ب", "التوله ب", "الكيلو ب", "حراج", "بيع"};
    static final String[] SOLD = {"تم البيع", "انباع", "مباع", "تم بيعه", "تم بيعها", "بيع تم", "sold", "تم الحجز", "محجوز"};

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[أإآٱ]", "ا").replace('ة', 'ه').replace('ى', 'ي')
                .replaceAll("[\\u064B-\\u0652\\u0640\\u0670]", "");
    }

    private static final HashMap<String, Pattern> CACHE = new HashMap<>();

    /** Whole word; Arabic words may carry و ف ب ك ل ال بال وال لل in front. */
    private static boolean has(String t, String word) {
        Pattern p = CACHE.get(word);
        if (p == null) {
            String k = norm(word);
            boolean ar = k.matches(".*[\\u0600-\\u06FF].*");
            p = Pattern.compile((ar ? "(?<![\\p{L}\\p{N}])(?:وبال|وال|بال|فال|كال|لل|ال|و|ف|ب|ك|ل)?" : "(?<![\\p{L}\\p{N}])")
                    + Pattern.quote(k) + "(?![\\p{L}\\p{N}])");
            CACHE.put(word, p);
        }
        return p.matcher(t).find();
    }

    private static boolean any(String t, String[] words) {
        for (String w : words) if (has(t, w)) return true;
        return false;
    }

    private static ArrayList<String> found(String t, String[][] lists) {
        ArrayList<String> out = new ArrayList<>();
        for (String[] l : lists) for (int i = 1; i < l.length; i++) if (has(t, l[i])) { out.add(l[0]); break; }
        return out;
    }

    // ------------------------------------------------------------------ prices

    static final class Price { String origin, unit; double value; }

    private static final Pattern PRICE = Pattern.compile(
            "(?:(السعر|بسعر|سعر|فقط ب|ب)\\s*:?\\s*)?(\\d{1,3}(?:[,٬]\\d{3})+|\\d+(?:\\.\\d+)?)\\s*(الف|الاف|k)?\\s*(ريال|ر\\.?\\s?س|رس|sar)?");
    private static final Pattern QTY = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:كيلو|كغ|كجم|جرام|غرام|جم|توله|تولات)");

    /** Unit the price is for: a unit word that is NOT a quantity ("الكيلو ب 870" yes, "متوفر 8 كيلو" no). */
    private static String unitOf(String t) {
        String noQty = QTY.matcher(t).replaceAll(" ");
        if (has(noQty, "توله") || has(noQty, "تولات")) return "التولة";
        if (has(noQty, "كيلو") || has(noQty, "كغ") || has(noQty, "كجم")) return "الكيلو";
        if (has(noQty, "جرام") || has(noQty, "غرام") || has(noQty, "جم")) return "الجرام";
        return "";
    }

    static Price price(String t, List<String> origins) {
        Matcher m = PRICE.matcher(t);
        while (m.find()) {
            boolean cue = m.group(1) != null || m.group(4) != null;
            if (!cue) continue;
            String digits = m.group(2).replaceAll("[,٬]", "");
            if (digits.replace(".", "").length() >= 7) continue; // a phone number
            double v;
            try { v = Double.parseDouble(digits); } catch (Exception e) { continue; }
            if (m.group(3) != null) v *= 1000;
            String unit = unitOf(t);
            if (unit.isEmpty()) continue;
            boolean ok = unit.equals("التولة") ? v >= 20 && v <= 30000
                    : unit.equals("الكيلو") ? v >= 100 && v <= 1_000_000 : v >= 1 && v <= 5000;
            if (!ok) continue;
            Price p = new Price();
            p.value = v;
            p.unit = unit;
            p.origin = origins.size() == 1 ? origins.get(0) : "";
            return p;
        }
        return null;
    }

    // ------------------------------------------------------------------ one message

    static final class Row {
        Chats.Msg msg;
        String kind;
        ArrayList<String> origins, types;
        boolean sold;
        Price price;
    }

    static Row read(Chats.Msg m) {
        String t = norm(m.text);
        Row r = new Row();
        r.msg = m;
        r.origins = found(t, ORIGINS);
        r.types = found(t, TYPES);
        r.sold = any(t, SOLD);
        boolean buy = any(t, BUY), sell = any(t, SELL);
        r.price = price(t, r.origins);
        boolean oud = !r.origins.isEmpty() || !r.types.isEmpty() || has(t, "عود");
        if (buy && oud) r.kind = REQUEST;
        else if ((sell || r.price != null) && oud) r.kind = OFFER;
        else r.kind = OTHER;
        return r;
    }

    // ------------------------------------------------------------------ the whole period

    static final class Report {
        long from, to;
        int messages, offers, requests, sold, groups;
        final LinkedHashMap<String, Integer> originsOffered = new LinkedHashMap<>(), originsWanted = new LinkedHashMap<>(),
                types = new LinkedHashMap<>(), sellers = new LinkedHashMap<>(), byGroup = new LinkedHashMap<>(),
                hours = new LinkedHashMap<>(), reposted = new LinkedHashMap<>();
        final ArrayList<String[]> prices = new ArrayList<>(); // {origin, unit, avg, min, max, count}
        final ArrayList<String> soldTexts = new ArrayList<>();
        final ArrayList<Row> rows = new ArrayList<>();
    }

    private static void inc(Map<String, Integer> m, String k) { m.merge(k, 1, Integer::sum); }

    private static LinkedHashMap<String, Integer> sorted(Map<String, Integer> m, int limit) {
        ArrayList<Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        LinkedHashMap<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < l.size() && i < limit; i++) out.put(l.get(i).getKey(), l.get(i).getValue());
        return out;
    }

    /** days = 0 means everything. The period ends at the newest message, so old exports still work. */
    static Report analyze(List<Chats.Msg> msgs, int days) {
        Report r = new Report();
        long newest = 0;
        for (Chats.Msg m : msgs) newest = Math.max(newest, m.time);
        long from = days <= 0 ? 0 : newest - days * 24L * 3600 * 1000;
        r.to = newest;
        r.from = from;
        HashMap<String, Integer> oo = new HashMap<>(), ow = new HashMap<>(), ty = new HashMap<>(), se = new HashMap<>(),
                gr = new HashMap<>(), rep = new HashMap<>();
        HashMap<String, ArrayList<Double>> pr = new HashMap<>();
        int[] slot = new int[8];
        java.util.HashSet<String> groups = new java.util.HashSet<>();
        java.util.Calendar k = java.util.Calendar.getInstance();
        long first = Long.MAX_VALUE;
        for (Chats.Msg m : msgs) {
            if (m.time < from) continue;
            first = Math.min(first, m.time);
            Row row = read(m);
            r.rows.add(row);
            r.messages++;
            groups.add(m.group);
            inc(gr, m.group);
            if (row.sold) {
                r.sold++;
                if (r.soldTexts.size() < 12) r.soldTexts.add(m.sender + ": " + (m.text.length() > 90 ? m.text.substring(0, 90) + "…" : m.text));
            }
            if (row.kind.equals(OFFER)) {
                r.offers++;
                for (String o : row.origins) inc(oo, o);
                for (String t : row.types) inc(ty, t);
                inc(se, m.sender);
                k.setTimeInMillis(m.time);
                slot[k.get(java.util.Calendar.HOUR_OF_DAY) / 3]++;
                String key = m.sender + "|" + norm(m.text).replaceAll("\\s+", " ");
                inc(rep, key);
                if (row.price != null && !row.price.origin.isEmpty())
                    pr.computeIfAbsent(row.price.origin + "|" + row.price.unit, x -> new ArrayList<>()).add(row.price.value);
            } else if (row.kind.equals(REQUEST)) {
                r.requests++;
                for (String o : row.origins) inc(ow, o);
            }
        }
        if (first != Long.MAX_VALUE) r.from = first;
        r.groups = groups.size();
        r.originsOffered.putAll(sorted(oo, 20));
        r.originsWanted.putAll(sorted(ow, 20));
        r.types.putAll(sorted(ty, 10));
        r.sellers.putAll(sorted(se, 10));
        r.byGroup.putAll(sorted(gr, 30));
        String[] names = {"12–3 الفجر", "3–6 الصبح", "6–9 الصبح", "9–12 الظهر", "12–3 العصر", "3–6 المغرب", "6–9 الليل", "9–12 الليل"};
        for (int i = 0; i < 8; i++) r.hours.put(names[i], slot[i]);
        for (Map.Entry<String, Integer> e : sorted(rep, 8).entrySet()) {
            if (e.getValue() < 2) break;
            String txt = e.getKey().substring(e.getKey().indexOf('|') + 1);
            String who = e.getKey().substring(0, e.getKey().indexOf('|'));
            r.reposted.put(who + ": " + (txt.length() > 70 ? txt.substring(0, 70) + "…" : txt), e.getValue());
        }
        for (Map.Entry<String, ArrayList<Double>> e : pr.entrySet()) {
            ArrayList<Double> v = e.getValue();
            Collections.sort(v);
            double sum = 0;
            for (double d : v) sum += d;
            String[] ou = e.getKey().split("\\|");
            r.prices.add(new String[]{ou[0], ou[1], fmt(sum / v.size()), fmt(v.get(0)), fmt(v.get(v.size() - 1)), String.valueOf(v.size())});
        }
        r.prices.sort((a, b) -> Integer.parseInt(b[5]) - Integer.parseInt(a[5]));
        return r;
    }

    static String fmt(double d) {
        return d >= 1000 ? String.format(Locale.US, "%,.0f", d) : String.format(Locale.US, "%.0f", d);
    }

    // ------------------------------------------------------------------ text report (to copy / send)

    static String text(Report r, String period) {
        StringBuilder b = new StringBuilder();
        b.append("📡 تقرير سوق العود — ").append(period).append('\n');
        b.append(r.groups).append(" جروب • ").append(r.messages).append(" رسالة • ").append(r.offers).append(" عرض • ")
                .append(r.requests).append(" طلب • ").append(r.sold).append(" تم البيع\n\n");
        section(b, "🌳 أكثر الغابات المعروضة", r.originsOffered, r.offers);
        section(b, "🛒 أكثر الغابات المطلوبة", r.originsWanted, r.requests);
        section(b, "📦 نوع البضاعة", r.types, r.offers);
        if (!r.prices.isEmpty()) {
            b.append("💰 الأسعار (ريال)\n");
            for (String[] p : r.prices)
                b.append("• ").append(p[0]).append(" — ").append(p[1]).append(": متوسط ").append(p[2]).append(" (من ").append(p[3])
                        .append(" إلى ").append(p[4]).append(") • ").append(p[5]).append(" عرض\n");
            b.append('\n');
        }
        section(b, "👤 أنشط التجار", r.sellers, 0);
        section(b, "👥 أنشط الجروبات", r.byGroup, 0);
        return b.toString().trim();
    }

    private static void section(StringBuilder b, String title, Map<String, Integer> m, int total) {
        if (m.isEmpty()) return;
        b.append(title).append('\n');
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            b.append("• ").append(e.getKey()).append(": ").append(e.getValue());
            if (total > 0) b.append(" (").append(Math.round(100.0 * e.getValue() / total)).append("٪)");
            b.append('\n');
        }
        b.append('\n');
    }
}
