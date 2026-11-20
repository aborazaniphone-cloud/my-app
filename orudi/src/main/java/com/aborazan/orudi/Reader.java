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
        int kind;              // NAME, PRICE, PREMIUM, DEAL, OUT, CARD, OTHER
        double[] prices;       // for PRICE
        int dealN; double dealP;
        String name = "", lowText = "";
        boolean prem, outOf, deal, low7;
        double dealPct;
        Tok(String text, Rect r) { this.text = text; this.r = r; }
    }

    static final int OTHER = 0, NAME = 1, PRICE = 2, PREMIUM = 3, DEAL = 4, OUT = 5, CARD = 6, LOW = 7;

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
        if (s.contains("أقل سعر") || s.contains("اقل سعر")) { into.low7 = true; into.lowText = s; return LOW; }
        // Keeta: "2 مقابل ﷼ 12.95" and "اشتر 2 بخصم 20%"
        if (s.contains("مقابل")) {
            Matcher m = Pattern.compile("(\\d+)\\s*مقابل\\D*?(\\d+(?:[.,]\\d{1,2})?)").matcher(s);
            if (m.find()) {
                into.dealN = Integer.parseInt(m.group(1));
                into.dealP = Double.parseDouble(m.group(2).replace(',', '.'));
                return DEAL;
            }
        }
        if (s.contains("اشتر") && s.contains("بخصم")) {
            Matcher m = Pattern.compile("اشتر[يى]?\\s*(\\d+)\\D*?بخصم\\s*(\\d+)\\s*%").matcher(s);
            if (m.find()) {
                into.dealN = Integer.parseInt(m.group(1));
                into.dealPct = Double.parseDouble(m.group(2));
            }
            return DEAL;
        }
        if (s.contains("متبقي") || s.contains("خيارات")) return OTHER;
        if (s.startsWith("عروض") && s.length() < 16) return OTHER; // a promo pill on the card, not the name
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

    /** Ninja's own labels that are not product names (class names, buttons, headers). */
    private static boolean junk(String s) {
        String t = s.trim();
        if (t.matches("(?i)ninja\\w*") || t.matches("(?i)image\\s*\\d*")) return true;
        if (t.matches("[A-Za-z ]+")) return true; // "Add to favourites", "Sponsored Icon", "Toggle description"…
        for (String x : JUNK) if (t.equals(x)) return true;
        return false;
    }

    private static final String[] JUNK = {"عناصر التحكم بكمية السلة", "إضافة منتج", "اضافة منتج", "أضف إلى السلة",
            "اضف الى السلة", "مشاركة", "رجوع", "تصفح", "وصف المنتج", "عرض التفاصيل", "منتجات مشابهة", "عرض المزيد"};

    private static final String PHOTO = "صورة المنتج";

    /** Sorts out what each piece of text is (done once per screen). */
    private static void classify(Tok t) {
        t.kind = OTHER;
        if (junk(t.text)) return;
        List<String> nameLines = new ArrayList<>();
        boolean pr = false, prem = false, outOf = false, deal = false;
        for (String line : t.text.split("\\n")) {
            if (junk(line)) continue;
            int k = lineKind(line, t);
            if (k == NAME) nameLines.add(line.trim());
            else if (k == PRICE) pr = true;
            else if (k == PREMIUM) prem = true;
            else if (k == DEAL) deal = true;
            else if (k == OUT) outOf = true;
        }
        t.name = String.join(" ", nameLines);
        t.prem = prem;
        t.outOf = outOf;
        t.deal = deal;
        if (pr && !nameLines.isEmpty()) t.kind = CARD;
        else if (!nameLines.isEmpty()) t.kind = NAME;
        else if (pr) t.kind = PRICE;
        else if (deal) t.kind = DEAL;
        else if (prem) t.kind = PREMIUM;
        else if (outOf) t.kind = OUT;
        else if (t.low7) t.kind = LOW;
    }

    /** All products on this screen. */
    static List<Item> items(List<Tok> toks, int w, int h) {
        Map<String, Item> out = new LinkedHashMap<>();
        List<Tok> photos = new ArrayList<>();
        for (Tok t : toks) {
            if (t.text.startsWith(PHOTO)) { photos.add(t); continue; }
            classify(t);
        }
        // a card that is one piece of text: name and prices together
        for (Tok t : toks) {
            if (t.kind != CARD) continue;
            Item it = make(t.name, t.prices);
            if (it == null) continue;
            it.premium = t.prem;
            it.out = t.outOf;
            it.low7 = t.low7;
            it.lowText = t.lowText;
            if (t.deal) it.deal(t.dealN, t.dealP, t.dealPct);
            add(out, it);
        }
        if (!photos.isEmpty()) byPhoto(photos, toks, w, h, out);
        else byColumns(toks, w, h, out);
        return new ArrayList<>(out.values());
    }

    /**
     * Every Ninja card starts with its picture, described as "صورة المنتج: <name>".
     * Everything under the picture, in its column, down to the next picture, belongs to that card.
     */
    private static void byPhoto(List<Tok> photos, List<Tok> toks, int w, int h, Map<String, Item> out) {
        int pad = w / 25;
        for (Tok p : photos) {
            int left = p.r.left - pad, right = p.r.right + pad;
            int bottom = p.r.bottom + h * 30 / 100;
            for (Tok q : photos) {
                if (q == p || q.r.top <= p.r.top + 4) continue;
                boolean col = q.r.centerX() > left && q.r.centerX() < right;
                if (col && q.r.top < bottom) bottom = q.r.top;
            }
            // the card ends at its name: anything under it belongs to the next card (whose picture may not be loaded yet)
            for (Tok q : toks) {
                if (q.kind != NAME || q.r.top < p.r.bottom - 4) continue;
                boolean col = q.r.centerX() > left && q.r.centerX() < right;
                if (col && q.r.bottom + h / 100 < bottom) bottom = q.r.bottom + h / 100;
            }
            String name = p.text.split("\\n")[0].substring(PHOTO.length()).replaceFirst("^\\s*[:：]\\s*", "").trim();
            List<Double> ps = new ArrayList<>();
            boolean prem = false, outOf = false, low = false;
            int dn = 0; double dp = 0, dpct = 0;
            String lowText = "";
            String textName = "";
            int ax = -1, ay = -1, cardBottom = p.r.bottom;
            for (Tok t : toks) {
                if (t == p || t.text.startsWith(PHOTO)) continue;
                int cx = t.r.centerX(), cy = t.r.centerY();
                if (cx <= left || cx >= right || cy < p.r.top || cy >= bottom) continue;
                cardBottom = Math.max(cardBottom, t.r.bottom);
                if (ax < 0 && (t.text.trim().equals("إضافة منتج") || t.text.trim().equals("اضافة منتج"))) { ax = cx; ay = cy; }
                if (t.kind == PRICE && t.prices != null) for (double v : t.prices) ps.add(v);
                if (t.kind == NAME && textName.isEmpty()) textName = t.name;
                if (t.prem) prem = true;
                if (t.outOf) outOf = true;
                if (t.low7) { low = true; lowText = t.lowText; }
                if (t.deal) { dn = t.dealN; dp = t.dealP; dpct = t.dealPct; }
            }
            if (name.length() < 3) name = textName;
            double[] arr = new double[ps.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = ps.get(i);
            Item it = make(name, arr);
            if (it == null) continue;
            it.premium = prem;
            it.out = outOf;
            it.low7 = low;
            it.addX = ax;
            it.addY = ay;
            it.cardL = left; it.cardR = right; it.cardT = p.r.top; it.cardB = cardBottom;
            it.lowText = lowText;
            it.deal(dn, dp, dpct);
            add(out, it);
        }
    }

    /** Without pictures: every price/mark belongs to the nearest name just under it, in the same column. */
    private static void byColumns(List<Tok> toks, int w, int h, Map<String, Item> out) {
        List<Tok> names = new ArrayList<>(), marks = new ArrayList<>();
        for (Tok t : toks) {
            if (t.kind == NAME) names.add(t);
            else if (t.kind == PRICE || t.kind == DEAL || t.kind == PREMIUM || t.kind == OUT || t.kind == LOW) marks.add(t);
        }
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
        for (Tok n : names) {
            List<Tok> mine = owner.get(n);
            List<Double> ps = new ArrayList<>();
            for (Tok m : mine) if (m.kind == PRICE && m.prices != null) for (double v : m.prices) ps.add(v);
            if (ps.isEmpty() || ps.size() > 4) continue;
            double[] arr = new double[ps.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = ps.get(i);
            // the size line just under the name ("250 جرام", "32×12 جرام") belongs to it
            String name = n.name;
            for (Tok o : names) {
                if (o == n || !owner.get(o).isEmpty()) continue;
                int gap = o.r.top - n.r.bottom;
                if (gap >= -4 && gap < h / 30 && sameColumn(o.r, n.r, w) && o.name.length() <= 22 && o.name.matches(".*\\d.*")) {
                    name = name + " " + o.name;
                    break;
                }
            }
            Item it = make(name, arr);
            if (it == null) continue;
            int top = n.r.top, pTop = Integer.MAX_VALUE, pRight = -1;
            for (Tok m : mine) {
                top = Math.min(top, m.r.top);
                if (m.kind == PRICE) { pTop = Math.min(pTop, m.r.top); pRight = Math.max(pRight, m.r.right); }
            }
            it.cardL = n.r.left - w / 25; it.cardR = n.r.right + w / 25;
            it.cardT = top - h / 6; it.cardB = n.r.bottom + h / 40;
            if (pTop != Integer.MAX_VALUE) { it.priceTop = pTop; it.priceRight = pRight; }
            for (Tok m : mine) {
                if (m.low7) { it.low7 = true; it.lowText = m.lowText; }
                if (m.prem) it.premium = true;
                if (m.outOf) it.out = true;
                if (m.deal) it.deal(m.dealN, m.dealP, m.dealPct);
            }
            add(out, it);
        }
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
