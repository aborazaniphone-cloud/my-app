package com.aborazan.orudi;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One thing from his (or his wife's) list: "دجاج ساديا 2 كيلو ×2"
 * → words "دجاج ساديا", size 2 kilo, quantity 2.
 */
final class Want {
    String raw = "";
    /** The words to search for (product and brand), without size or quantity. */
    String words = "";
    /** {amount, kind} like Item.size(): kind 0 kilo, 1 litre, 2 pieces; null if none. */
    double[] size;
    String sizeText = "";
    int qty = 1;

    private static final String NUM = "(\\d+(?:\\.\\d+)?)";
    private static final Pattern SIZE = Pattern.compile(NUM + "\\s*(كيلوجرام|كيلو جرام|كيلوغرام|كيلو|كيلوات|كجم|كغ|كغم|kg|جراما|جرام|غراما|غرام|جم|غم|g|ملل|مل|ml|لترات|لتر|ل|l)(?![\\p{L}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUM_FIRST = Pattern.compile("^(\\d{1,2})\\s+(?=\\p{L})");
    private static final Pattern TIMES = Pattern.compile("[x×*]\\s*(\\d{1,2})|(\\d{1,2})\\s*[x×*]");
    private static final Pattern PIECES = Pattern.compile("(\\d{1,2})\\s*(حبة|حبات|حبه|علبة|علب|كرتون|كراتين|كيس|أكياس|اكياس|باكت|بكت|ربطة|ربطات|قطعة|قطع)");
    private static final Pattern GREETING = Pattern.compile("^(السلام|سلام|مرحبا|هلا|صباح|مساء|الله يعافيك|يعطيك العافية|شكرا|تكفى|لا تنسى|الأغراض|الاغراض|المقاضي)(\\s|$|[،,!:])");
    private static final Pattern LAST_NUM = Pattern.compile("\\s(\\d{1,2})$");

    static Want parse(String line) {
        Want w = new Want();
        w.raw = line.trim();
        String s = Item.digits(w.raw).replaceAll("[\\u064B-\\u0652]", "").replace('،', ' ').trim();
        Matcher m = TIMES.matcher(s);
        if (m.find()) { w.qty = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2)); s = (s.substring(0, m.start()) + " " + s.substring(m.end())).trim(); }
        m = SIZE.matcher(s);
        if (m.find()) {
            w.sizeText = m.group().trim();
            Item probe = new Item();
            probe.name = "x " + w.sizeText.replace("كيلوات", "كيلو");
            w.size = probe.size();
            s = (s.substring(0, m.start()) + " " + s.substring(m.end())).trim();
        }
        m = PIECES.matcher(s);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            // "بيض 30 حبة" is the pack size; "3 حبات" is how many
            if (n > 12 && w.size == null) { w.size = new double[]{n, 2}; w.sizeText = m.group().trim(); }
            else w.qty = Math.max(w.qty, n);
            s = (s.substring(0, m.start()) + " " + s.substring(m.end())).trim();
        }
        m = NUM_FIRST.matcher(s);
        if (m.find()) { w.qty = Math.max(w.qty, Integer.parseInt(m.group(1))); s = s.substring(m.end()).trim(); }
        m = LAST_NUM.matcher(s);
        if (m.find()) { w.qty = Math.max(w.qty, Integer.parseInt(m.group(1))); s = s.substring(0, m.start()).trim(); }
        w.words = s.replaceAll("\\s+", " ").trim();
        if (w.words.isEmpty()) w.words = w.raw;
        w.qty = Math.max(1, Math.min(20, w.qty));
        return w;
    }

    /** What to type, best first: everything, then without the size, then the first word alone. */
    List<String> queries() {
        List<String> q = new ArrayList<>();
        if (!sizeText.isEmpty()) q.add(words + " " + sizeText);
        q.add(words);
        String[] ws = words.split(" ");
        if (ws.length > 2) q.add(ws[0] + " " + ws[1]);
        if (ws.length > 1) q.add(ws[0]);
        List<String> out = new ArrayList<>();
        for (String x : q) if (!out.contains(x)) out.add(x);
        return out;
    }

    /**
     * Splits a pasted message into items: one per line, also at commas and a standalone «و»;
     * numbering ("1-", "٢)") and bullets are dropped.
     */
    static List<String> split(String message) {
        List<String> out = new ArrayList<>();
        for (String line : message.split("[\\n\\r]+")) {
            if (GREETING.matcher(line.trim()).find()) continue;
            // "خبز وبيض": a «و» glued to the next word also separates items (but not "ورق عنب", "ويفر"…)
            line = line.replaceAll("\\s+و(?!(?:رق|رد|جب|افل|يفر|ايت|سط|ادي|ايفر)\\S*)(?=\\p{L}{2,})", " و ");
            for (String part : line.split("[،,؛;]|\\s+و\\s+|\\s+\\+\\s+")) {
                String p = part.trim()
                        .replaceAll("^[\\-•*·▪◦⁃–—>✓✔☑]+\\s*", "")
                        .replaceAll("^[\\d٠-٩]{1,2}\\s*[-.)\\]:]\\s*", "")
                        .replaceAll("^(و|وكذلك|كذلك|ابي|أبي|ابغى|أبغى|نبي|نبغى|جيب|هات)\\s+", "")
                        .replaceAll("[.!؟?]+$", "")
                        .trim();
                if (p.length() >= 2 && !out.contains(p)) out.add(p);
            }
        }
        return out;
    }
}
