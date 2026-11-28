package com.aborazan.orudi;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Two jobs:
 * 1) for each thing on his list, pick the product that fits best (brand, size) and is cheapest;
 * 2) split the basket between Ninja and Keeta so each order reaches that app's minimum
 *    (Ninja 40, Keeta 35) and the total is as low as possible.
 */
final class Planner {
    private Planner() {}

    // ------------------------------------------------------------------ 1) the best product for a wish

    /** Share of the wish's words found in the name (with one-letter typos allowed). */
    static double wordShare(String name, String words) {
        String[] n = Item.norm(name).split(" ");
        int need = 0, hit = 0;
        for (String q : Item.norm(words).split(" ")) {
            if (q.length() < 2) continue;
            need++;
            String qb = bare(q);
            for (String x : n) {
                String xb = bare(x);
                if (xb.equals(qb) || xb.contains(qb) && qb.length() >= 3 || qb.length() >= 4 && near(xb, qb)) { hit++; break; }
            }
        }
        return need == 0 ? 0 : hit / (double) need;
    }

    private static String bare(String w) { return w.startsWith("ال") && w.length() > 4 ? w.substring(2) : w; }

    private static boolean near(String a, String b) {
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

    /** 0 = same size, bigger = further away, MAX = no size to compare. */
    private static double sizeGap(Want w, Item it) {
        if (w.size == null) return 0;
        double[] z = it.size();
        if (z == null || z[1] != w.size[1]) return Double.MAX_VALUE;
        return Math.abs(z[0] - w.size[0]) / w.size[0];
    }

    /** Does the name hold this (important) word? Allows ال, ة/ه, one-letter typos and being part of a word ("حار" in "الحارة"). */
    static boolean hasWord(String[] nameWords, String q) {
        String qb = bare(q);
        for (String x : nameWords) {
            String xb = bare(x);
            if (xb.equals(qb)) return true;
            if (qb.length() >= 3 && xb.contains(qb)) return true;
            if (qb.length() >= 4 && near(xb, qb)) return true;
        }
        return false;
    }

    /**
     * How well a product fits a wish: 2 every important word and the asked size, 1 every important word,
     * 0.5 only the brand (first important word), 0 not at all.
     */
    private static final String[] NOT_FRESH = {"رقائق", "شيبس", "شبس", "مقرمش", "مقرمشات", "صلصه", "صوص", "كاتشب", "معجون", "مجفف", "بودره", "نكهه", "بنكهه"};

    static double level(Item it, Want w) {
        String[] n = it.nameWords();
        if (w.fresh()) for (String x : n) for (String bad : NOT_FRESH) if (x.equals(bad) || x.equals("ال" + bad)) return 0;
        java.util.List<String> imp = w.important();
        if (imp.isEmpty()) return 0;
        int hit = 0;
        for (String q : imp) if (hasWord(n, q)) hit++;
        if (hit == imp.size()) return w.size == null || sizeGap(w, it) <= 0.1 ? 2 : 1;
        return hasWord(n, imp.get(0)) ? 0.5 : 0;
    }

    /** The product to buy for this wish, from both shops, or null. Only products with every important word count. */
    static Item bestFor(Want w, List<Item> all, boolean premiumOk) {
        Item best = null;
        double[] bestKey = null;
        for (Item it : all) {
            if (it.out || (!premiumOk && it.premium)) continue;
            double lv = level(it, w);
            if (lv < 1) continue;
            double unit = it.unitPrice() < Double.MAX_VALUE ? it.unitPrice() : it.best();
            double[] z = it.size();
            double amount = z == null ? 0 : z[0];
            double[] key;
            if (w.size != null) key = new double[]{sizeGap(w, it) <= 0.1 ? 0 : 1, Math.min(sizeGap(w, it), 9), it.best()};
            else if (w.sizePref > 0) key = new double[]{z == null ? 1 : 0, -amount, unit};          // "كبير": the biggest
            else if (w.sizePref < 0) key = new double[]{z == null ? 1 : 0, amount, unit};           // "صغير": the smallest
            else key = new double[]{0, 0, unit};                                                   // the cheapest per kilo
            if (bestKey == null || less(key, bestKey)) { bestKey = key; best = it; }
        }
        return best;
    }

    private static boolean less(double[] a, double[] b) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] < b[i] - 1e-9) return true;
            if (a[i] > b[i] + 1e-9) return false;
        }
        return false;
    }

    // ------------------------------------------------------------------ 2) splitting the basket

    static final class Choice {
        final Cart.Line line;
        final String app;
        final Item item;   // null = stays as it is in the basket
        final double price;
        Choice(Cart.Line l, String app, Item item, double price) { line = l; this.app = app; this.item = item; this.price = price; }
    }

    static final class Option {
        String title;
        final List<Choice> picks = new ArrayList<>();
        final Map<String, Double> sums = new LinkedHashMap<>();
        double total;
        boolean ok;
        String note = "";
    }

    /** The ways this basket can be bought: all Ninja, all Keeta, and the cheapest split that every shop accepts. */
    static List<Option> plan(Context c, List<Cart.Line> lines, Map<String, Item> byId, Map<Item, Match.Pair> pairOf) {
        int n = lines.size();
        List<Choice[]> opts = new ArrayList<>();
        for (Cart.Line l : lines) {
            Item own = byId.get(l.id);
            Choice mine = new Choice(l, l.app, own, l.price);
            Choice other = null;
            Match.Pair p = own == null ? null : pairOf.get(own);
            if (p != null) {
                Item o = p.a == own ? p.b : p.a;
                if (!o.out) other = new Choice(l, o.app, o, o.best());
            }
            opts.add(other == null ? new Choice[]{mine} : new Choice[]{mine, other});
        }
        List<Option> out = new ArrayList<>();
        for (String a : Prefs.APPS) {
            Option o = new Option();
            o.title = "كلها من " + Prefs.appName(a);
            boolean all = true;
            for (Choice[] cs : opts) {
                Choice pick = null;
                for (Choice ch : cs) if (ch.app.equals(a)) pick = ch;
                if (pick == null) { all = false; break; }
                o.picks.add(pick);
            }
            if (!all) continue;
            score(c, o);
            out.add(o);
        }
        int flexible = 0;
        for (Choice[] cs : opts) if (cs.length > 1) flexible++;
        Option best = flexible <= 18 ? search(c, opts) : greedy(c, opts);
        if (best != null) {
            boolean dup = false;
            for (Option o : out) if (o.ok && Math.abs(o.total - best.total) < 0.005 && o.sums.size() == best.sums.size()) dup = true;
            if (!dup) { best.title = "⭐ الأوفر: موزّعة"; out.add(best); }
        }
        // the cheapest accepted option first
        out.sort((x, y) -> x.ok != y.ok ? (x.ok ? -1 : 1) : Double.compare(x.total, y.total));
        return out;
    }

    private static void score(Context c, Option o) {
        o.sums.clear();
        o.total = 0;
        for (Choice ch : o.picks) {
            double v = ch.price * ch.line.qty;
            o.sums.merge(ch.app, v, Double::sum);
            o.total += v;
        }
        o.ok = true;
        StringBuilder note = new StringBuilder();
        for (Map.Entry<String, Double> e : o.sums.entrySet()) {
            int min = Prefs.minOrder(c, e.getKey());
            if (e.getValue() + 0.005 < min) {
                o.ok = false;
                note.append("سلة ").append(Prefs.appName(e.getKey())).append(" ").append(Item.money(e.getValue()))
                        .append(" — باقي ").append(Item.money(min - e.getValue())).append(" عشان توصل ").append(min).append(". ");
            }
        }
        o.note = note.toString().trim();
    }

    /**
     * Lines found in one shop only stay there; only the others are tried both ways,
     * and a branch is dropped as soon as it already costs more than the best accepted split found.
     */
    private static Option search(Context c, List<Choice[]> opts) {
        List<Choice> fixed = new ArrayList<>();
        List<Choice[]> flex = new ArrayList<>();
        for (Choice[] cs : opts) { if (cs.length > 1) flex.add(cs); else fixed.add(cs[0]); }
        // cheapest option first in each line, biggest savings first: good splits are met early
        for (Choice[] cs : flex) if (cs[1].price * cs[1].line.qty < cs[0].price * cs[0].line.qty) { Choice t = cs[0]; cs[0] = cs[1]; cs[1] = t; }
        flex.sort((p, q) -> Double.compare(Math.abs(q[1].price - q[0].price) * q[0].line.qty, Math.abs(p[1].price - p[0].price) * p[0].line.qty));
        double base = 0;
        for (Choice ch : fixed) base += ch.price * ch.line.qty;
        double[] restMin = new double[flex.size() + 1];
        for (int i = flex.size() - 1; i >= 0; i--) restMin[i] = restMin[i + 1] + Math.min(flex.get(i)[0].price, flex.get(i)[1].price) * flex.get(i)[0].line.qty;
        Choice[] pick = new Choice[flex.size()];
        Option[] best = {null};
        Option[] closest = {null};
        int[] budget = {200000};
        walk(c, flex, 0, base, restMin, pick, fixed, best, closest, budget);
        return best[0] != null ? best[0] : closest[0];
    }

    private static void walk(Context c, List<Choice[]> flex, int i, double sofar, double[] restMin, Choice[] pick,
                             List<Choice> fixed, Option[] best, Option[] closest, int[] budget) {
        if (--budget[0] < 0) return;
        if (best[0] != null && sofar + restMin[i] >= best[0].total - 0.005) return;
        if (i == flex.size()) {
            Option o = new Option();
            o.picks.addAll(fixed);
            for (Choice ch : pick) o.picks.add(ch);
            score(c, o);
            if (o.ok) { if (best[0] == null || o.total < best[0].total - 0.005) best[0] = o; }
            else if (closest[0] == null || o.total < closest[0].total - 0.005) closest[0] = o;
            return;
        }
        for (Choice ch : flex.get(i)) {
            pick[i] = ch;
            walk(c, flex, i + 1, sofar + ch.price * ch.line.qty, restMin, pick, fixed, best, closest, budget);
        }
    }

    private static Option brute(Context c, List<Choice[]> opts) {
        int n = opts.size();
        Option best = null, closest = null;
        long combos = 1L << n;
        for (long mask = 0; mask < combos; mask++) {
            boolean skip = false;
            Option o = new Option();
            for (int i = 0; i < n; i++) {
                Choice[] cs = opts.get(i);
                int pick = (int) ((mask >> i) & 1);
                if (pick >= cs.length) { skip = true; break; }
                o.picks.add(cs[pick]);
            }
            if (skip) continue;
            score(c, o);
            if (o.ok && (best == null || o.total < best.total - 0.005)) best = o;
            if (!o.ok && (closest == null || o.total < closest.total - 0.005)) closest = o;
        }
        return best != null ? best : closest;
    }

    /** Many lines: cheapest shop for each, then if a shop is under its minimum, move its lines to the other shop. */
    private static Option greedy(Context c, List<Choice[]> opts) {
        Option o = new Option();
        for (Choice[] cs : opts) {
            Choice pick = cs[0];
            for (Choice ch : cs) if (ch.price < pick.price) pick = ch;
            o.picks.add(pick);
        }
        score(c, o);
        if (o.ok) return o;
        for (String a : Prefs.APPS) {
            Option m = new Option();
            boolean moved = true;
            for (int i = 0; i < opts.size(); i++) {
                Choice cur = o.picks.get(i);
                if (!cur.app.equals(a)) { m.picks.add(cur); continue; }
                Choice alt = null;
                for (Choice ch : opts.get(i)) if (!ch.app.equals(a)) alt = ch;
                if (alt == null) { moved = false; break; }
                m.picks.add(alt);
            }
            if (!moved) continue;
            score(c, m);
            if (m.ok) return m;
        }
        return o;
    }

    /** Puts the basket in the shape of this option (moves lines to the other shop where it says so). */
    static void apply(Context c, Option o) {
        for (Choice ch : o.picks) {
            if (ch.app.equals(ch.line.app) || ch.item == null) continue;
            Cart.remove(c, ch.line.id);
            Cart.add(c, ch.item, ch.line.qty);
        }
    }
}
