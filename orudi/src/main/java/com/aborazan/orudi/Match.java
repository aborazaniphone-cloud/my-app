package com.aborazan.orudi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Finds the same product in Ninja and Keeta, even when the two shops write its name a bit differently. */
final class Match {
    private Match() {}

    static final class Pair {
        final Item a, b; // a = ninja, b = keeta
        final double score;
        Pair(Item a, Item b, double score) { this.a = a; this.b = b; this.score = score; }
        Item cheaper() { return b.best() < a.best() ? b : a; }
        Item dearer() { return cheaper() == a ? b : a; }
        double saving() { return Math.abs(a.best() - b.best()); }
        double savingPct() { double hi = Math.max(a.best(), b.best()); return hi <= 0 ? 0 : saving() / hi * 100; }
    }

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "من", "مع", "في", "و", "بال", "عبوه", "عبوة", "حبه", "حبة", "حبات", "قطعه", "قطع", "كيس", "علبه", "علب",
            "جم", "جرام", "غرام", "غم", "كجم", "كيلو", "مل", "لتر", "ل", "g", "kg", "ml", "x", "طازج", "طازجه"));

    private static final String[][] KINDS = {
            {"كامل", "قليل", "خالي", "لايت", "منزوع"},
            {"ابيض", "بيضاء", "داكن", "داكنه", "دارك"},
            {"بقري", "غنم", "ماعز"},
            {"مجمد", "مجمده", "مبرد", "مبرده"}};

    private static Set<String> words(Item it) {
        if (it.words != null) return it.words;
        Set<String> s = new HashSet<>();
        for (String w : it.nameWords()) {
            if (w.isEmpty() || STOP.contains(w)) continue;
            if (w.matches("\\d+(\\.\\d+)?")) continue; // sizes are compared on their own
            if (w.startsWith("ال") && w.length() > 4) w = w.substring(2);
            s.add(w);
        }
        it.words = s;
        return s;
    }

    private static String first(Item it) {
        for (String w : it.nameWords()) {
            if (w.isEmpty() || w.matches("[\\d.]+")) continue;
            if (w.startsWith("ال") && w.length() > 4) w = w.substring(2);
            return w;
        }
        return null;
    }

    /** The word is in the set, allowing one letter of difference for longer words (كيندر = كندر, جالاكسي = جالكسي). */
    private static boolean has(Set<String> set, String w) {
        if (set.contains(w)) return true;
        if (w.length() < 4) return false;
        for (String o : set) if (o.length() >= 4 && close(w, o)) return true;
        return false;
    }

    private static boolean close(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) return false;
        int i = 0, j = 0, diff = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) { i++; j++; continue; }
            if (++diff > 1) return false;
            if (a.length() > b.length()) i++;
            else if (b.length() > a.length()) j++;
            else { i++; j++; }
        }
        return diff + (a.length() - i) + (b.length() - j) <= 1;
    }

    /** 0..1: how sure we are that it's the same product. */
    static double same(Item x, Item y) {
        // a pack of 5 is not a single bar
        if (x.pieces() != y.pieces()) return 0;
        double mx = x.mass(), my = y.mass();
        if (mx > 0 && my > 0 && Math.abs(mx - my) > Math.max(mx, my) * 0.04) return 0;
        // the same product is never more than twice the price in the other shop
        double px = x.best(), py = y.best();
        if (px > 0 && py > 0 && Math.max(px, py) > Math.min(px, py) * 2.2) return 0;
        double[] sx = x.size(), sy = y.size();
        if (sx != null && sy != null) {
            if (sx[1] != sy[1]) return 0;
            if (Math.abs(sx[0] - sy[0]) > Math.max(sx[0], sy[0]) * 0.04) return 0;
        }
        Set<String> a = words(x), b = words(y);
        if (a.isEmpty() || b.isEmpty()) return 0;
        // "full fat" vs "low fat", "white" vs "dark"…: different products even if the rest matches
        for (String[] grp : KINDS) {
            String ka = null, kb = null;
            for (String k : grp) { if (a.contains(k)) ka = k; if (b.contains(k)) kb = k; }
            if (ka != null && kb != null && !ka.equals(kb)) return 0;
            if ((ka == null) != (kb == null)) return 0;
        }
        // flavours: "بالحليب" vs "بالبندق" are different products
        Set<String> fa = new HashSet<>(), fb = new HashSet<>();
        for (String w : a) if (w.startsWith("بال") && w.length() > 4) fa.add(w);
        for (String w : b) if (w.startsWith("بال") && w.length() > 4) fb.add(w);
        if (!fa.isEmpty() && !fb.isEmpty()) {
            boolean shared = false;
            for (String w : fa) if (fb.contains(w)) shared = true;
            if (!shared) return 0;
        }
        // quick look first: no word in common and brands not even close → not the same, skip the slow part
        String fa0 = first(x), fb0 = first(y);
        boolean any = false;
        for (String wd : a) if (b.contains(wd)) { any = true; break; }
        if (!any && (fa0 == null || fb0 == null || !close(fa0, fb0))) return 0;
        // the brand (first word of either name) must be in the other name: ليماز ≠ ساديا
        if (fa0 != null && fb0 != null && !has(b, fa0) && !has(a, fb0)) return 0;
        int common = 0;
        for (String w : a) if (has(b, w)) common++;
        // most words of BOTH names must agree, not just of the shorter one
        double j = common / (double) Math.max(a.size(), b.size());
        if (sx == null || sy == null) j *= 0.85; // no size to confirm: be stricter
        return j;
    }

    /** Size bucket: same kind, amounts within ~4% land in the same or a neighbouring bucket. */
    private static String bucket(double[] z, int shift) {
        if (z == null || z[0] <= 0) return "none";
        long k = Math.round(Math.log(z[0] * 1000) / Math.log(1.04)) + shift;
        return (int) z[1] + ":" + k;
    }

    /**
     * Best one-to-one pairs between the two shops.
     * Only products of the same size are compared (and those without a size among themselves),
     * so a thousand products take a moment instead of a quarter of a million comparisons.
     */
    static List<Pair> pairs(List<Item> all) {
        java.util.Map<String, List<Item>> keeta = new java.util.HashMap<>();
        List<Item> n = new ArrayList<>();
        for (Item it : all) {
            if (it.out) continue;
            if ("keeta".equals(it.app)) keeta.computeIfAbsent(bucket(it.size(), 0), x -> new ArrayList<>()).add(it);
            else n.add(it);
        }
        List<Pair> cand = new ArrayList<>();
        for (Item a : n) {
            double[] z = a.size();
            for (int shift = -1; shift <= 1; shift++) {
                if (z == null && shift != 0) continue;
                List<Item> ks = keeta.get(z == null ? "none" : bucket(z, shift));
                if (ks == null) continue;
                for (Item b : ks) {
                    double s = same(a, b);
                    if (s >= 0.6) cand.add(new Pair(a, b, s));
                }
            }
        }
        cand.sort((p, q) -> Double.compare(q.score, p.score));
        Set<Item> used = new HashSet<>();
        List<Pair> out = new ArrayList<>();
        for (Pair p : cand) {
            if (used.contains(p.a) || used.contains(p.b)) continue;
            used.add(p.a);
            used.add(p.b);
            out.add(p);
        }
        return out;
    }
}
