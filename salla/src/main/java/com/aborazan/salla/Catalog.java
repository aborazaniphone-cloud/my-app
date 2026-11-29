package com.aborazan.salla;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** «منتجاتي»: the store's products read from Salla (name, price, picture) + a short name the merchant may give each. */
final class Catalog {
    private Catalog() {}

    static final class Product {
        String name = "", price = "", alias = "", img = "";
        JSONObject json() throws Exception { return new JSONObject().put("n", name).put("p", price).put("a", alias).put("i", img); }
        static Product of(JSONObject j) {
            Product p = new Product();
            p.name = j.optString("n"); p.price = j.optString("p"); p.alias = j.optString("a"); p.img = j.optString("i");
            return p;
        }
        float priceValue() { try { return Float.parseFloat(Order.latinDigits(price).replaceAll("[^0-9.]", "")); } catch (Exception e) { return -1; } }
    }

    /** One line under «الطلب:» in the message. */
    static final class Item {
        String query = "", price = ""; // price: the line's total, if the message gives one
        int qty = 1;
        JSONObject json() throws Exception { return new JSONObject().put("q", query).put("n", qty).put("p", price); }
        static Item of(JSONObject j) { Item i = new Item(); i.query = j.optString("q"); i.qty = Math.max(1, j.optInt("n", 1)); i.price = j.optString("p"); return i; }
    }

    /** What an item line turned into: one product, several possible ones, or none. */
    static final class Match {
        Item item;
        Product product;              // null = not found / not sure
        List<Product> options = new ArrayList<>();
        /** The line's total: the message's price, else the product's price × quantity (-1 = unknown). */
        float total() {
            float p = parse(item.price);
            if (p >= 0) return p;
            if (product == null) return -1;
            float u = product.priceValue();
            return u < 0 ? -1 : u * item.qty;
        }
        /** The unit price to type in Salla (null = leave Salla's own price). */
        String unitPrice() {
            float p = parse(item.price);
            if (p < 0) return null;
            float u = p / Math.max(1, item.qty);
            return u == Math.rint(u) ? String.valueOf((int) u) : String.format(java.util.Locale.US, "%.2f", u);
        }
    }

    static float parse(String s) {
        if (s == null || s.trim().isEmpty()) return -1;
        try { return Float.parseFloat(Order.latinDigits(s).replaceAll("[^0-9.]", "")); } catch (Exception e) { return -1; }
    }

    // ------------------------------------------------------------------ storage

    private static File file(Context c) { return new File(c.getFilesDir(), "catalog.json"); }
    static File imgDir(Context c) { File d = new File(c.getFilesDir(), "products"); if (!d.exists()) d.mkdirs(); return d; }

    static List<Product> all(Context c) {
        List<Product> out = new ArrayList<>();
        try {
            // «منتجاتي» was removed: products are found in Salla by the name in the message
            File f = file(c);
            if (f.exists()) clear(c);
            if (true) return out;
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            JSONArray a = new JSONArray(new String(b, StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Product.of(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static void save(Context c, List<Product> list) {
        try {
            JSONArray a = new JSONArray();
            for (Product p : list) a.put(p.json());
            try (FileOutputStream o = new FileOutputStream(file(c))) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {}
    }

    /** «صفّر منتجاتي»: the list, short names and pictures all gone. */
    static void clear(Context c) {
        file(c).delete();
        File[] fs = imgDir(c).listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    /** After a sync: the products read from Salla, keeping the short names (and pictures) given before. */
    static void replace(Context c, List<Product> read) {
        List<Product> old = all(c);
        for (Product p : read)
            for (Product o : old)
                if (key(o.name).equals(key(p.name))) {
                    if (p.alias.isEmpty()) p.alias = o.alias;
                    if (p.img.isEmpty()) p.img = o.img;
                }
        save(c, read);
    }

    // ------------------------------------------------------------------ the «الطلب:» lines

    private static final Pattern HEAD = Pattern.compile("^(?:الطلب|الطلبات|المنتجات|المنتج|الاصناف|الأصناف|الطلبية)\\s*[:：]?\\s*(.*)$");
    private static final Pattern STOP = Pattern.compile("^(?:المبلغ|الاجمالي|الإجمالي|المجموع|السعر الكلي|مدفوع|غير مدفوع|تم الدفع|تم التحويل|الدفع|الاسم|الجوال|الجوّال|رقم الجوال|الرقم|العنوان|المدينة|الحي|ملاحظات|ملاحظة|الشحن)(?![\\p{L}]).*");
    private static final Pattern PRICE = Pattern.compile("(\\d+(?:[.,٫]\\d+)?)\\s*(?:ريال|ر\\.?\\s?س|﷼|sar)(?![\\p{L}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern QTY = Pattern.compile("(\\d+)\\s*(?:حبة|حبه|حبات|قطعة|قطعه|قطع|علبة|علبه|علب|عبوة|عبوه|عبوات|كرتون|كراتين|pcs?)(?=\\s|$)", Pattern.CASE_INSENSITIVE);
    // ×2 · 2× · x2 · 2x · *2 (a token of its own) and «عدد 2» / «العدد: 2»
    private static final Pattern QTY_X = Pattern.compile("(?<=\\s)(?:[×xX*]\\s*(\\d{1,3})|(\\d{1,3})\\s*[×xX*])(?=\\s)");
    private static final Pattern QTY_N = Pattern.compile("(?:العدد|عدد)\\s*[:：]?\\s*(\\d{1,3})(?=\\s)");
    private static final String[][] QTY_WORDS = {{"حبتين", "2"}, {"علبتين", "2"}, {"قطعتين", "2"}, {"عبوتين", "2"}, {"ثلاث حبات", "3"}, {"ثلاثة حبات", "3"},
            {"اربع حبات", "4"}, {"أربع حبات", "4"}, {"خمس حبات", "5"}, {"حبة", "1"}, {"حبه", "1"}};

    /** The order's product lines, and the message without them (so the rest is read as before). */
    static final class Split { List<Item> items = new ArrayList<>(); String rest = ""; }

    static Split split(String text) {
        Split s = new Split();
        if (text == null) return s;
        StringBuilder rest = new StringBuilder();
        boolean in = false;
        for (String line0 : text.split("\\r?\\n")) {
            String line = Order.latinDigits(line0).replace('‏', ' ').replace('‎', ' ').trim();
            String bare = line.replaceAll("^[\\s*•\\-–▪️🔹🔸📌✅🛍️📦]+", "").trim();
            if (!in) {
                Matcher h = HEAD.matcher(bare);
                if (h.find() && (bare.contains(":") || bare.contains("：") || bare.length() <= 12)) {
                    in = true;
                    String inline = h.group(1).trim();
                    if (!inline.isEmpty()) { Item it = item(inline); if (it != null) s.items.add(it); }
                    continue;
                }
                rest.append(line0).append('\n');
                continue;
            }
            if (bare.isEmpty()) { if (!s.items.isEmpty()) in = false; continue; }
            if (STOP.matcher(bare).matches()) { in = false; rest.append(line0).append('\n'); continue; }
            Item it = item(bare);
            if (it != null) s.items.add(it);
        }
        s.rest = rest.toString();
        return s;
    }

    private static final Pattern OPT = Pattern.compile("[(（\\[][^()（）\\[\\]]*\\p{L}[^()（）\\[\\]]*[)）\\]]");
    private static final Pattern PLACE = Pattern.compile("^(?:حي|شارع|ش\\.|طريق|مدينة|محافظة|منطقة|عمارة|مبنى|شقة|بجوار|جنب|قرب|مقابل|خلف|بعد|ص\\.?ب|الرمز|رمز|العنوان|موقع|اللوكيشن)(?![\\p{L}])");
    /** A line with no «الطلب:» above it that is still a product: an option in brackets or a quantity marker,
     *  or (when the address comes from the short code / no shipping) any line that isn't a place. */
    static boolean looksLikeItem(String line, boolean addrKnown) {
        String b = line.replaceAll("^[\\s*•\\-–▪️🔹🔸📌✅🛍️📦]+", "").trim();
        if (b.replaceAll("[^\\p{L}]", "").length() < 2) return false;
        if (STOP.matcher(b).matches() || PLACE.matcher(b).find()) return false;
        String t = " " + b + " ";
        if (OPT.matcher(b).find() || QTY_X.matcher(t).find() || QTY_N.matcher(t).find() || QTY.matcher(t).find()) return true;
        for (String[] w : QTY_WORDS) if (t.contains(" " + w[0] + " ")) return true;
        return addrKnown;
    }

    static Item item(String line) {
        Item it = new Item();
        String t = " " + line + " ";
        Matcher p = PRICE.matcher(t);
        if (p.find()) { it.price = p.group(1).replace(',', '.').replace('٫', '.'); t = t.replace(p.group(), " "); }
        Matcher qx = QTY_X.matcher(t), qn = QTY_N.matcher(t);
        Matcher q = QTY.matcher(t);
        if (qx.find()) { it.qty = Math.max(1, Integer.parseInt(qx.group(1) != null ? qx.group(1) : qx.group(2))); t = t.substring(0, qx.start()) + " " + t.substring(qx.end()); }
        else if (qn.find()) { it.qty = Math.max(1, Integer.parseInt(qn.group(1))); t = t.substring(0, qn.start()) + " " + t.substring(qn.end()); }
        else if (q.find()) { it.qty = Math.max(1, Integer.parseInt(q.group(1))); t = t.replace(q.group(), " "); }
        else for (String[] w : QTY_WORDS)
            if (t.contains(" " + w[0] + " ")) { it.qty = Integer.parseInt(w[1]); t = t.replace(" " + w[0] + " ", " "); break; }
        it.query = t.replaceAll("[×xX*]\\s*$", "").replaceAll("\\s+", " ").trim();
        return it.query.replaceAll("[^\\p{L}\\d]", "").length() < 2 ? null : it;
    }

    // ------------------------------------------------------------------ matching a line to a product

    /** Spelling-tolerant form: no diacritics, أ/إ/آ→ا, ة→ه, ى→ي, no brackets or marks. */
    static String key(String s) {
        String t = Order.latinDigits(s == null ? "" : s).toLowerCase();
        t = t.replaceAll("[ً-ْٰـ]", "").replaceAll("[أإآٱ]", "ا").replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي');
        t = t.replaceAll("[^\\p{L}\\d]+", " ").replaceAll("\\s+", " ").trim();
        return t;
    }

    private static Set<String> words(String s) {
        Set<String> w = new HashSet<>();
        for (String x : key(s).split(" ")) {
            if (x.isEmpty()) continue;
            w.add(x.startsWith("ال") && x.length() > 4 ? x.substring(2) : x);
        }
        return w;
    }

    private static boolean has(Set<String> pw, String q) {
        if (pw.contains(q)) return true;
        if (q.length() >= 3) for (String p : pw) if (p.startsWith(q) || (p.length() >= 3 && q.startsWith(p))) return true;
        return false;
    }

    static Match match(List<Product> list, Item it) {
        Match m = new Match();
        m.item = it;
        String qk = key(it.query);
        for (Product p : list) if (!p.alias.isEmpty() && key(p.alias).equals(qk)) { m.product = p; return m; }
        for (Product p : list) if (key(p.name).equals(qk)) { m.product = p; return m; }
        Set<String> qw = words(it.query);
        if (qw.isEmpty()) return m;
        List<Product> all = new ArrayList<>();
        for (Product p : list) {
            Set<String> pw = words(p.name);
            if (!p.alias.isEmpty()) pw.addAll(words(p.alias));
            boolean every = true;
            for (String q : qw) if (!has(pw, q)) { every = false; break; }
            if (every) all.add(p);
        }
        if (all.size() == 1) { m.product = all.get(0); return m; }
        if (all.size() > 1) {
            // the one whose name has nothing more than the line, if there's exactly one such
            List<Product> tight = new ArrayList<>();
            for (Product p : all) if (words(p.name).size() == qw.size()) tight.add(p);
            if (tight.size() == 1) { m.product = tight.get(0); return m; }
            m.options = all;
            return m;
        }
        // nothing has every word: the clearly best partial match, if any
        Product best = null; float bestScore = 0, second = 0;
        for (Product p : list) {
            Set<String> pw = words(p.name);
            int hit = 0;
            for (String q : qw) if (has(pw, q)) hit++;
            float sc = hit / (float) qw.size();
            if (sc > bestScore) { second = bestScore; bestScore = sc; best = p; } else if (sc > second) second = sc;
        }
        if (best != null && bestScore >= 0.75f && bestScore - second >= 0.25f) m.product = best;
        return m;
    }

    static List<Match> matchAll(Context c, List<Item> items) {
        List<Product> list = all(c);
        List<Match> out = new ArrayList<>();
        for (Item it : items) out.add(match(list, it));
        return out;
    }
}
