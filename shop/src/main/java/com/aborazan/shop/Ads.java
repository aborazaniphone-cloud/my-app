package com.aborazan.shop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;

/**
 * «إعلاناتي»: the one list of ads (the old catalog items and ready posts together) — what an ad sends,
 * finding one among many (search, sections, order, pinned, archive), and the one-time merge of the old items.
 * Plain Java on purpose: no Android here, so it runs in a test as it is.
 */
final class Ads {
    private Ads() {}

    /** The section value that means «the archive». */
    static final String ARCHIVE = "\u0001archive";
    static final int SORT_NEW = 0, SORT_MOST = 1, SORT_STALE = 2;
    static final String[] SORTS = {"الأحدث", "الأكثر نشراً", "ما نشرته من زمان"};

    // ------------------------------------------------------------------ what an ad sends

    /** The words that go out: the ad's text, then «السعر: …» when a price is written. */
    static String text(Data.Entry e) {
        String d = e.desc == null ? "" : e.desc.trim(), p = e.price == null ? "" : e.price.trim();
        if (p.isEmpty()) return d;
        return (d.isEmpty() ? "" : d + "\n") + "السعر: " + p;
    }

    static String joinText(List<Data.Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Data.Entry e : list) {
            String t = text(e);
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(t);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ finding an ad

    /** For comparing words the way people type them: no tashkeel, one alef, ة as ه, ى as ي, Western digits, lower case. */
    static String fold(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 'ً' && ch <= 'ٟ') || ch == 'ٰ' || ch == 'ـ') continue;
            if (ch == 'أ' || ch == 'إ' || ch == 'آ' || ch == 'ٱ') ch = 'ا';
            else if (ch == 'ى') ch = 'ي';
            else if (ch == 'ة') ch = 'ه';
            else if (ch == 'ؤ') ch = 'و';
            else if (ch == 'ئ') ch = 'ي';
            else if (ch >= '٠' && ch <= '٩') ch = (char) ('0' + ch - '٠');
            else if (ch >= '۰' && ch <= '۹') ch = (char) ('0' + ch - '۰');
            else ch = Character.toLowerCase(ch);
            b.append(ch);
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    /** Every word of the (folded) query is somewhere in the ad: its name, text, price or section. */
    static boolean matches(Data.Entry e, String foldedQuery) {
        if (foldedQuery.isEmpty()) return true;
        String hay = fold(e.title + " " + e.desc + " " + e.price + " " + e.section);
        for (String w : foldedQuery.split(" ")) if (!w.isEmpty() && !hay.contains(w)) return false;
        return true;
    }

    /** The sections in use (archived ads don't count), the fullest first. */
    static ArrayList<String> sections(List<Data.Entry> all) {
        LinkedHashMap<String, Integer> n = new LinkedHashMap<>();
        for (Data.Entry e : all) {
            String s = e.section == null ? "" : e.section.trim();
            if (s.isEmpty() || e.archived) continue;
            n.put(s, n.getOrDefault(s, 0) + 1);
        }
        ArrayList<Map.Entry<String, Integer>> l = new ArrayList<>(n.entrySet());
        Collections.sort(l, (a, b) -> !b.getValue().equals(a.getValue()) ? b.getValue() - a.getValue() : a.getKey().compareTo(b.getKey()));
        ArrayList<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> x : l) out.add(x.getKey());
        return out;
    }

    static int count(List<Data.Entry> all, String section) {
        int n = 0;
        boolean arc = ARCHIVE.equals(section);
        for (Data.Entry e : all) {
            if (e.archived != arc) continue;
            if (arc || section == null || section.isEmpty() || section.equals(e.section.trim())) n++;
        }
        return n;
    }

    /** Pinned ads first, then the chosen order. */
    static void sort(List<Data.Entry> l, int how) {
        final Comparator<Data.Entry> c;
        if (how == SORT_MOST) c = (a, b) -> a.published != b.published ? Integer.compare(b.published, a.published) : Long.compare(b.created, a.created);
        else if (how == SORT_STALE) c = (a, b) -> a.lastPublished != b.lastPublished ? Long.compare(a.lastPublished, b.lastPublished) : Long.compare(a.created, b.created);
        else c = (a, b) -> Long.compare(b.created, a.created);
        Collections.sort(l, (a, b) -> a.pinned != b.pinned ? (a.pinned ? -1 : 1) : c.compare(a, b));
    }

    /** What the screen shows: one section (or all, or the archive), narrowed by the search words, in order. */
    static ArrayList<Data.Entry> view(List<Data.Entry> all, String query, String section, int how) {
        String q = fold(query);
        boolean arc = ARCHIVE.equals(section);
        ArrayList<Data.Entry> out = new ArrayList<>();
        for (Data.Entry e : all) {
            if (e.archived != arc) continue;
            if (!arc && section != null && !section.isEmpty() && !section.equals(e.section.trim())) continue;
            if (!matches(e, q)) continue;
            out.add(e);
        }
        sort(out, how);
        return out;
    }

    // ------------------------------------------------------------------ an ad as a WhatsApp Business catalog item

    /**
     * The catalog's price box takes a number only: the first number written in the ad's price
     * («1,100 ريال» → 1100, «١١٠٠» → 1100, «99.50» → 99.50, «1.100» → 1100). "" when there is none.
     */
    static String priceNumber(String price) {
        if (price == null) return "";
        StringBuilder b = new StringBuilder();
        boolean arabicDecimal = false; // «٫» is only ever a decimal mark
        for (int i = 0; i < price.length(); i++) {
            char ch = price.charAt(i);
            if (ch >= '٠' && ch <= '٩') ch = (char) ('0' + ch - '٠');
            else if (ch >= '۰' && ch <= '۹') ch = (char) ('0' + ch - '۰');
            else if (ch == '٫') { ch = '.'; arabicDecimal = true; }
            else if (ch == '٬') ch = ',';
            b.append(ch);
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d[\\d,.]*").matcher(b);
        if (!m.find()) return "";
        String n = m.group().replaceAll("[,.]+$", "");
        if (n.matches("\\d{1,3}(,\\d{3})+") || !arabicDecimal && n.matches("\\d{1,3}(\\.\\d{3})+"))
            return n.replaceAll("[,.]", "");                                                  // 1,100 or 1.100: thousands
        n = n.replace(",", "");
        int dot = n.indexOf('.');
        if (dot < 0) return n;
        String whole = n.substring(0, dot), frac = n.substring(dot + 1).replace(".", "");
        if (frac.length() > 2) frac = frac.substring(0, 2);
        return frac.isEmpty() || frac.matches("0+") ? whole : whole + "." + frac;
    }

    /** The item's description: the ad's text, without a first line that only repeats its name (old items start with «▪️ name»). */
    static String catalogDescription(Data.Entry e) {
        String d = e.desc == null ? "" : e.desc.trim(), t = fold(e.title);
        int nl = d.indexOf('\n');
        String first = nl < 0 ? d : d.substring(0, nl);
        if (!t.isEmpty() && fold(first.replace("▪️", "").replace("▪", "")).equals(t)) d = nl < 0 ? "" : d.substring(nl + 1).trim();
        return d.length() > 5000 ? d.substring(0, 5000) : d;
    }

    // ------------------------------------------------------------------ the one-time merge of the old catalog items

    /**
     * An old item and a post that are the same thing (one was made from the other with «أضفه كعرض»):
     * the same name, the same photos and videos, and the post's words already hold the item's description and price.
     */
    static boolean twin(Data.Entry post, Data.Entry item, ToLongFunction<String> imageSize) {
        String t = fold(item.title);
        if (t.isEmpty() || !t.equals(fold(post.title))) return false;
        if (post.images.size() != item.images.size() || !post.videos.equals(item.videos)) return false;
        for (int i = 0; i < item.images.size(); i++) {
            long a = imageSize.applyAsLong(post.images.get(i)), b = imageSize.applyAsLong(item.images.get(i));
            if (a <= 0 || a != b) return false;
        }
        String d = fold(item.desc), p = fold(item.price), have = fold(post.desc);
        return (d.isEmpty() || have.contains(d)) && (p.isEmpty() || have.contains(p));
    }

    /**
     * Old items join the list. What each one sends stays exactly as it was («▪️ name», its description, «السعر: …»):
     * the name line moves into the text, the price stays in its box. An item that is the twin of a post is not added;
     * its photo files come back in orphans. Returns true when the list changed.
     */
    static boolean merge(List<Data.Entry> ads, List<Data.Entry> items, ToLongFunction<String> imageSize,
                         List<String> orphans, List<String> log) {
        boolean changed = false;
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Data.Entry a : ads) ids.add(a.id);
        int posts = ads.size();
        for (Data.Entry it : items) {
            String t = it.title.trim(), d = it.desc.trim();
            Data.Entry same = null;
            for (int i = 0; i < posts && same == null; i++) if (twin(ads.get(i), it, imageSize)) same = ads.get(i);
            if (same != null) {
                orphans.addAll(it.images);
                log.add("🔀 «" + t + "» كان صنف وعرض بنفس المحتوى — بقي واحد");
                changed = true;
                continue;
            }
            it.desc = (t.isEmpty() ? "" : "▪️ " + t) + (t.isEmpty() || d.isEmpty() ? "" : "\n") + d;
            while (!ids.add(it.id)) it.id = java.util.UUID.randomUUID().toString();
            ads.add(it);
            changed = true;
        }
        return changed;
    }

    /** Ads from before 5.0 have no date: they get one that keeps their order (later in the list = newer). */
    static boolean stamp(List<Data.Entry> ads) {
        boolean changed = false;
        for (int i = 0; i < ads.size(); i++) {
            Data.Entry e = ads.get(i);
            if (e.created <= 0) { e.created = 1_000_000_000_000L + i * 1000L; changed = true; }
        }
        return changed;
    }
}
