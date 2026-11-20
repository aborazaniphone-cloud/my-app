package com.aborazan.orudi;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what is written on the Ninja screen into products.
 * On a product card the prices sit above the name (crossed-out one and the new one),
 * sometimes with "أعضاء بريميوم" or "اشتري 3 بسعر …" between them.
 */
final class Reader {
    private Reader() {}

    /** A piece of text on the screen and where it is. */
    static final class Tok {
        final String text;
        final Rect r;
        int kind;              // NAME, PRICE, PREMIUM, DEAL, OUT, OTHER
        double[] prices;       // for PRICE
        int dealN; double dealP;
        Tok(String text, Rect r) { this.text = text; this.r = r; }
    }

    static final int OTHER = 0, NAME = 1, PRICE = 2, PREMIUM = 3, DEAL = 4, OUT = 5;

    // ------------------------------------------------------------------ collecting the text

    static List<Tok> tokens(AccessibilityNodeInfo root, int w, int h) {
        List<Tok> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        collect(root, out, seen, w, h, 0);
        return out;
    }

    private static void collect(AccessibilityNodeInfo n, List<Tok> out, Set<String> seen, int w, int h, int depth) {
        if (n == null || depth > 70 || out.size() > 600) return;
        if (!n.isVisibleToUser()) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        CharSequence t = n.getText(), d = n.getContentDescription();
        String a = t == null ? "" : t.toString().trim();
        String b = d == null ? "" : d.toString().trim();
        if (!n.isEditable()) {
            String text = a;
            if (!b.isEmpty() && !b.equals(a)) text = a.isEmpty() ? b : a + "\n" + b;
            if (!text.isEmpty() && r.width() > 0 && r.height() > 0 && r.bottom > 0 && r.top < h && r.right > 0 && r.left < w) {
                String sig = text + "@" + r.left + "," + r.top;
                if (seen.add(sig)) out.add(new Tok(text, r));
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) collect(c, out, seen, w, h, depth + 1);
        }
    }

    /** "text @x%,y%" lines for the log, so a screen that was misread can be fixed. */
    static String dump(List<Tok> toks, int w, int h) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Tok t : toks) {
            if (n++ >= 80) { b.append(" …"); break; }
            b.append(" [").append(t.text.replace('\n', '|')).append(" @")
                    .append(t.r.centerX() * 100 / Math.max(1, w)).append(',')
                    .append(t.r.centerY() * 100 / Math.max(1, h)).append(']');
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ what each line is

    private static final Pattern NUMS = Pattern.compile("\\d{1,5}(?:\\.\\d{1,2})?");
    private static final Pattern DEAL_P = Pattern.compile("اشتر[يى]\\s*(\\d+)\\s*(?:حب[ةه]|قطع[ةه]?)?\\s*بسعر\\s*(\\d+(?:\\.\\d{1,2})?)");
    private static final Pattern CURRENCY = Pattern.compile("(\\u20C1|ر\\.?\\s?س\\.?|ريال|sar|sr|﷼)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKS = Pattern.compile("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069\\u00a0]");

    /** Words that are never a product name (tabs, buttons, headers). */
    private static final String[] NOT_NAMES = {"مقاضي", "المطاعم", "جمال", "صيدلية", "حسابي", "الطلبات", "كل",
            "أضف", "اضف", "إضافة", "اضافة", "أضف للسلة", "السلة", "عرض الكل", "المزيد", "عمليات البحث", "حذف الكل",
            "أبرز المنتجات", "التصنيفات", "تسوق براحتك", "أطلب مرة ثانية", "اطلب مرة ثانية"};

    private static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
        return n;
    }

    /** Classifies a single line; fills prices/deal on the token as it goes. */
    private static int lineKind(String line, Tok into) {
        String s = Item.digits(MARKS.matcher(line).replaceAll(" ")).trim();
        if (s.isEmpty()) return OTHER;
        if (s.contains("بريم") || s.toLowerCase().contains("premium")) return PREMIUM;
        Matcher dm = DEAL_P.matcher(s.replace(",", "."));
        if (s.contains("اشتر") && s.contains("بسعر")) {
            boolean cut = s.contains("..") || s.contains("…");
            if (dm.find()) {
                into.dealN = Integer.parseInt(dm.group(1));
                // "اشتري 2 بسعر 12,..." is cut off on the card: the number can't be trusted
                if (!cut) into.dealP = Double.parseDouble(dm.group(2));
            } else {
                Matcher n = Pattern.compile("اشتر[يى]\\s*(\\d+)").matcher(s);
                if (n.find()) into.dealN = Integer.parseInt(n.group(1));
            }
            return DEAL;
        }
        if (s.contains("نفذ") || s.contains("غير متوفر") || s.contains("غير متاح")) return OUT;
        boolean money = CURRENCY.matcher(s).find();
        String bare = CURRENCY.matcher(s).replaceAll(" ").replace("-", " ").trim();
        if (letters(bare) == 0 && !bare.contains("%") && !bare.contains(":")) {
            List<Double> ps = new ArrayList<>();
            Matcher m = NUMS.matcher(bare.replace(",", "."));
            while (m.find()) {
                String g = m.group();
                if (g.contains(".") || money) {
                    double v = Double.parseDouble(g);
                    if (v > 0 && v < 20000) ps.add(v);
                }
            }
            if (!ps.isEmpty()) {
                double[] old = into.prices == null ? new double[0] : into.prices;
                double[] all = new double[old.length + ps.size()];
                System.arraycopy(old, 0, all, 0, old.length);
                for (int i = 0; i < ps.size(); i++) all[old.length + i] = ps.get(i);
                into.prices = all;
                return PRICE;
            }
            return OTHER;
        }
        if (letters(s) >= 3 && s.length() >= 4) {
            for (String x : NOT_NAMES) if (s.equals(x)) return OTHER;
            if (s.endsWith("%") || s.startsWith("خصم")) return OTHER;
            return NAME;
        }
        return OTHER;
    }

    // ------------------------------------------------------------------ text → products

    /** All products on this screen, keyed by name, with the section/word they were searched under. */
    static List<Item> items(List<Tok> toks, int w, int h) {
        Map<String, Item> out = new LinkedHashMap<>();
        List<Tok> names = new ArrayList<>(), marks = new ArrayList<>();

        for (Tok t : toks) {
            String[] lines = t.text.split("\\n");
            List<String> nameLines = new ArrayList<>();
            boolean pr = false, prem = false, outOf = false, deal = false;
            for (String line : lines) {
                int k = lineKind(line, t);
                if (k == NAME) nameLines.add(line.trim());
                else if (k == PRICE) pr = true;
                else if (k == PREMIUM) prem = true;
                else if (k == DEAL) deal = true;
                else if (k == OUT) outOf = true;
            }
            if (pr && !nameLines.isEmpty()) {
                // the whole card is one piece of text: name and prices together
                Item it = make(String.join(" ", nameLines), t.prices);
                if (it != null) {
                    it.premium = prem;
                    it.out = outOf;
                    if (deal) { it.dealCount = t.dealN; it.dealPrice = t.dealP; }
                    add(out, it);
                }
                continue;
            }
            if (!nameLines.isEmpty()) { t.kind = NAME; names.add(t); }
            else if (pr) { t.kind = PRICE; marks.add(t); }
            else if (deal) { t.kind = DEAL; marks.add(t); }
            else if (prem) { t.kind = PREMIUM; marks.add(t); }
            else if (outOf) { t.kind = OUT; marks.add(t); }
        }

        // every price/mark belongs to the nearest name just under it, in the same column
        Map<Tok, List<Tok>> owner = new LinkedHashMap<>();
        for (Tok n : names) owner.put(n, new ArrayList<>());
        for (Tok m : marks) {
            Tok best = null;
            int bestDy = Integer.MAX_VALUE;
            for (Tok n : names) {
                if (!sameColumn(m.r, n.r, w)) continue;
                int dy = n.r.top - m.r.bottom;
                if (dy < -h / 60 || dy > h / 5) continue;
                if (dy < bestDy) { bestDy = dy; best = n; }
            }
            if (best != null) owner.get(best).add(m);
        }

        // two name pieces right under each other in one card → one name
        Set<Tok> used = new HashSet<>();
        for (Tok n : names) {
            if (used.contains(n)) continue;
            List<Tok> mine = owner.get(n);
            int priceCount = 0;
            for (Tok m : mine) if (m.kind == PRICE) priceCount++;
            if (priceCount == 0 || priceCount > 3) continue; // a header or a strip without names
            StringBuilder name = new StringBuilder(n.text.replace('\n', ' ').trim());
            for (Tok o : names) {
                if (o == n || used.contains(o) || !owner.get(o).isEmpty()) continue;
                int gap = o.r.top - n.r.bottom;
                if (gap >= -4 && gap < h / 40 && sameColumn(o.r, n.r, w)) {
                    name.append(' ').append(o.text.replace('\n', ' ').trim());
                    used.add(o);
                }
            }
            List<Double> ps = new ArrayList<>();
            for (Tok m : mine) if (m.kind == PRICE) for (double v : m.prices) ps.add(v);
            double[] arr = new double[ps.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = ps.get(i);
            Item it = make(name.toString(), arr);
            if (it == null) continue;
            for (Tok m : mine) {
                if (m.kind == PREMIUM) it.premium = true;
                if (m.kind == OUT) it.out = true;
                if (m.kind == DEAL) { it.dealCount = m.dealN; it.dealPrice = m.dealP; }
            }
            add(out, it);
        }
        return new ArrayList<>(out.values());
    }

    private static boolean sameColumn(Rect a, Rect b, int w) {
        int tol = w / 16;
        if (Math.abs(a.right - b.right) < tol) return true;           // right-aligned (Arabic)
        if (Math.abs(a.left - b.left) < tol) return true;             // left-aligned
        if (Math.abs(a.centerX() - b.centerX()) < w / 7) return true; // centred
        return a.centerX() >= b.left && a.centerX() <= b.right && b.width() < w * 0.45;
    }

    private static Item make(String name, double[] prices) {
        if (prices == null || prices.length == 0) return null;
        name = name.replaceAll("\\s+", " ").replaceAll("^[.…\\s]+|[.…\\s]+$", "").trim();
        if (name.length() < 3) return null;
        double lo = Double.MAX_VALUE, hi = 0;
        for (double v : prices) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
        Item it = new Item();
        it.name = name;
        it.price = lo;
        // a crossed-out price is the bigger one; ignore silly gaps (a "save 70%" number etc.)
        if (prices.length >= 2 && hi > lo * 1.005 && hi < lo * 8) it.old = hi;
        return it;
    }

    private static void add(Map<String, Item> out, Item it) {
        String k = it.key() + "|" + Item.money(it.price);
        if (!out.containsKey(k)) out.put(k, it);
    }
}
