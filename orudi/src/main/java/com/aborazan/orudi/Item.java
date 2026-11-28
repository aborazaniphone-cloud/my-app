package com.aborazan.orudi;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One product read from the Ninja screen. */
final class Item {
    String name = "", section = "", word = "";
    /** Which shop: "ninja" or "keeta". */
    String app = "ninja";
    /** Keeta writes "أقل سعر 7 أيام" on prices that are their lowest of the week. */
    boolean low7;
    /** Keeta's own words for it: "أقل سعر 30 يوم". */
    String lowText = "";
    /** "اشتر 2 بخصم 20%" → 20 (the deal price is worked out from the price). */
    double dealPct;
    /** Price now, and the crossed-out price before the discount (0 = no discount shown). */
    double price, old;
    /** "Buy 3 for 12.95" → 3 and 12.95. */
    int dealCount;
    double dealPrice;
    boolean premium, out;
    /** From the price history: what it says about today's price, and the lowest earlier price. */
    String tag = "";
    double prevMin;
    String prevDate = "";
    /** Where it is on the screen right now (only while reading; -1 = unknown). */
    int addX = -1, addY = -1, cardL = -1, cardT = -1, cardR = -1, cardB = -1, priceTop = -1, priceRight = -1;

    /** Puts a "buy N…" deal on the item: either a price for N, or a percent off N. */
    void deal(int n, double p, double pct) {
        if (n <= 1) return;
        dealCount = n;
        if (p > 0) dealPrice = p;
        else if (pct > 0 && pct < 90) { dealPct = pct; dealPrice = Math.round(price * n * (1 - pct / 100) * 100) / 100.0; }
    }

    private String keyCache, keyOf;
    private String[] wordsCache;

    /** Normalized name (worked out once). */
    String key() {
        if (keyCache == null || !name.equals(keyOf)) { keyCache = norm(name); keyOf = name; wordsCache = null; }
        return keyCache;
    }

    /** The normalized name's words (worked out once). */
    String[] nameWords() {
        String k = key();
        if (wordsCache == null) wordsCache = k.split(" ");
        return wordsCache;
    }

    /** Unique across shops. */
    String id() { return app + "|" + key(); }

    /** The best price for one piece: the shown price, or the "buy N for X" price if that is cheaper. */
    double best() {
        double b = price;
        if (dealCount > 1 && dealPrice > 0) b = Math.min(b, dealPrice / dealCount);
        return b;
    }

    boolean hasDeal() { return dealCount > 1 && dealPrice > 0 && dealPrice / dealCount < price - 0.001; }

    /** Percent off compared with the crossed-out price (or the normal price, for "buy N" deals). */
    double discount() {
        double base = old > price ? old : price;
        if (base <= 0) return 0;
        return Math.max(0, (base - best()) / base * 100);
    }

    boolean isOffer() { return discount() >= 1; }

    // ------------------------------------------------------------------ size and price per kilo / litre

    private static final String NUM = "(\\d+(?:\\.\\d+)?)";
    private static final String UNIT = "(كيلوجرام|كيلو جرام|كيلوغرام|كيلو|كجم|كغم|كغ|كج|kg|جراما|جرام|غراما|غرام|جم|غم|gm|g|ملل|مل|ml|لترات|لتر|ltr|l|ل)";
    private static final Pattern MULTI = Pattern.compile(NUM + "\\s*[x×*]\\s*" + NUM + "\\s*" + UNIT + "(?![\\p{L}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern MULTI2 = Pattern.compile(NUM + "\\s*" + UNIT + "\\s*[x×*]\\s*" + NUM + "(?![\\d.])", Pattern.CASE_INSENSITIVE);
    private static final Pattern ONE = Pattern.compile(NUM + "\\s*" + UNIT + "(?![\\p{L}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern PIECES = Pattern.compile("(\\d+)\\s*(حبة|حبات|حبه|قطعة|قطع|كيس|أكياس|اكياس|علبة|علب|رول|لفة|لفات)");

    private double[] sizeCache;
    private boolean sizeDone;
    /** Words of the name, worked out once (used by Match). */
    java.util.Set<String> words;

    /** {amount, kind}: kind 0 = kilo, 1 = litre, 2 = pieces. null if the name says nothing. Worked out once. */
    double[] size() {
        if (!sizeDone) { sizeCache = parseSize(); sizeDone = true; }
        return sizeCache;
    }

    private double[] parseSize() {
        String s = digits(name).replaceAll("[\\u064B-\\u0652]", "");
        Matcher m = MULTI.matcher(s);
        if (m.find()) {
            double[] u = unit(m.group(3));
            if (u != null) return new double[]{Double.parseDouble(m.group(1)) * Double.parseDouble(m.group(2)) * u[0], u[1]};
        }
        m = MULTI2.matcher(s);
        if (m.find()) {
            double[] u = unit(m.group(2));
            if (u != null) return new double[]{Double.parseDouble(m.group(1)) * Double.parseDouble(m.group(3)) * u[0], u[1]};
        }
        // "5 حبات 30 جم": is 30 g each piece or the whole pack? It varies, so count by the piece instead
        int n = pieces();
        if (n > 1) return new double[]{n, 2};
        double ms = mass();
        if (ms > 0) {
            m = ONE.matcher(s);
            if (m.find()) {
                double[] u = unit(m.group(2));
                if (u != null) return new double[]{ms, u[1]};
            }
        }
        return null;
    }

    private int piecesCache = -1;
    private double massCache = -1;

    /** "5 حبات" → 5; 1 if the name gives no count. (Worked out once.) */
    int pieces() {
        if (piecesCache < 0) piecesCache = parsePieces();
        return piecesCache;
    }

    private int parsePieces() {
        Matcher m = PIECES.matcher(digits(name));
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n > 1) return n;
        }
        return 1;
    }

    /** The weight/volume written in the name (kilo or litre), 0 if none. Not multiplied by any count. (Worked out once.) */
    double mass() {
        if (massCache < 0) massCache = parseMass();
        return massCache;
    }

    private double parseMass() {
        String s = digits(name).replaceAll("[\\u064B-\\u0652]", "");
        Matcher m = ONE.matcher(s);
        if (m.find()) {
            double[] u = unit(m.group(2));
            if (u != null) return Double.parseDouble(m.group(1)) * u[0];
        }
        return 0;
    }

    /** {factor to kilo/litre, kind} */
    private static double[] unit(String u) {
        u = u.toLowerCase(Locale.US);
        switch (u) {
            case "كيلوجرام": case "كيلو جرام": case "كيلوغرام": case "كيلو": case "كجم": case "كغم": case "كغ": case "كج": case "kg":
                return new double[]{1, 0};
            case "جرام": case "غرام": case "جراما": case "غراما": case "جم": case "غم": case "gm": case "g":
                return new double[]{0.001, 0};
            case "ملل": case "مل": case "ml":
                return new double[]{0.001, 1};
            case "لترات": case "لتر": case "ltr": case "l": case "ل":
                return new double[]{1, 1};
        }
        return null;
    }

    /** Price per kilo/litre/piece for sorting (MAX if unknown). */
    double unitPrice() {
        double[] z = size();
        if (z == null || z[0] <= 0 || (z[1] != 2 && z[0] < 0.02)) return Double.MAX_VALUE;
        return best() / z[0];
    }

    /** "8.40 ر.س/كجم" or "" */
    String perUnit() {
        double[] z = size();
        if (z == null || z[0] <= 0) return "";
        double v = best() / z[0];
        if (z[1] == 2) return money(v) + " للحبة";
        if (z[0] < 0.02) return ""; // too small to mean anything
        return money(v) + (z[1] == 0 ? " للكيلو" : " للتر");
    }

    // ------------------------------------------------------------------ text helpers

    static String money(double v) {
        if (Math.abs(v - Math.round(v)) < 0.005) return String.format(Locale.US, "%d", Math.round(v));
        return String.format(Locale.US, "%.2f", v);
    }

    /** Arabic-Indic digits → 0-9, Arabic comma/decimal → dot. */
    static String digits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= '٠' && ch <= '٩') b.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') b.append((char) ('0' + ch - '۰'));
            else if (ch == '٫') b.append('.');
            else b.append(ch);
        }
        return b.toString();
    }

    /** Same product, written slightly differently → same key. */
    static String norm(String s) {
        s = digits(s).toLowerCase(Locale.ROOT)
                .replaceAll("[\\u064B-\\u0652\\u0640]", "")       // harakat, tatweel
                .replaceAll("[أإآ]", "ا").replace('ة', 'ه').replace('ى', 'ي')
                .replaceAll("[^\\p{L}\\p{N}.]+", " ")
                .replaceAll("\\.{2,}", " ")
                .trim();
        return s;
    }
}
