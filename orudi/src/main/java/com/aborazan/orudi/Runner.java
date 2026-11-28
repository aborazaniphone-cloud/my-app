package com.aborazan.orudi;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Works Ninja like a finger: opens the search in the groceries (مقاضي) part, types each word,
 * scrolls the results and reads every product. Never adds anything to the cart.
 */
final class Runner {
    static final class Stop extends RuntimeException {}
    /** This shop can't be used now (e.g. "خارج منطقة التوصيل"): leave it, the next shop still runs. */
    static final class Skip extends RuntimeException { Skip(String m) { super(m); } }

    private final AccessibilityService svc;
    private final String app;
    private final boolean keeta;
    private final AtomicBoolean stop;
    private final Consumer<String> say;
    private final int w, h;
    private final Map<String, Item> found = new LinkedHashMap<>();
    private boolean tabChecked, dumped;
    private int misses, popups;
    /** Every product shown by the previous search: the next search waits until something else shows (no stale results). */
    private Set<String> prevSeen = new HashSet<>();
    /** What was typed last: Keeta shows it at the top of the results, tapping it reopens the search box. */
    private String lastQuery;

    Runner(AccessibilityService svc, String app, AtomicBoolean stop, Consumer<String> say) {
        this.svc = svc;
        this.app = app;
        this.keeta = "keeta".equals(app);
        this.stop = stop;
        this.say = say;
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) svc.getSystemService(AccessibilityService.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        w = dm.widthPixels;
        h = dm.heightPixels;
    }

    private void log(String s) { Journal.add(svc, s); }

    private void check() { if (stop.get() || Thread.currentThread().isInterrupted()) throw new Stop(); }

    private void sleep(long ms) {
        check();
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new Stop(); }
        check();
    }

    // ------------------------------------------------------------------ the run

    /** @return how many products were read */
    int runAll() {
        log("===== بداية التشغيل: " + Prefs.appName(app) + " =====");
        List<String[]> jobs = new ArrayList<>();
        for (String word : Prefs.mine(svc)) jobs.add(new String[]{Prefs.MINE, word});
        for (int i = 0; i < Prefs.SECTIONS.length; i++) {
            if (!Prefs.sectionOn(svc, Prefs.SECTIONS[i])) continue;
            for (String word : Prefs.words(svc, i)) jobs.add(new String[]{Prefs.SECTIONS[i], word});
        }
        if (jobs.isEmpty()) {
            log("ما فيه شي أدور عليه: اكتب كلماتك في «وش تبغى؟» أو شغّل قسم من الإعدادات");
            say.accept("ما فيه كلمات أدور عليها");
            log("===== انتهى =====");
            return 0;
        }
        int n = 0;
        try {
            try {
            for (String[] j : jobs) {
                n++;
                say.accept(Prefs.appName(app) + " 🔎 " + j[1] + "  (" + n + "/" + jobs.size() + ")");
                searchOne(j[0], j[1]);
                if (misses >= 3) {
                    log("وقفت: ما قدرت أوصل للبحث ثلاث مرات ورا بعض");
                    say.accept("ما لقيت البحث، شوف السجل");
                    break;
                }
            }
            } catch (Skip k) {
                log("⛔ " + k.getMessage());
                say.accept("⛔ " + k.getMessage());
            }
        } finally {
            if (!found.isEmpty()) {
                Store.save(svc, app, new ArrayList<>(found.values()));
                log("📦 حفظت " + found.size() + " منتج");
            }
            log("===== انتهى =====");
        }
        return found.size();
    }

    private void searchOne(String section, String word) {
        if (!Prefs.MINE.equals(section)) { curWant = null; searchQuery(section, word, word, word); return; }
        // his list: "دجاج ساديا 2 كيلو" → try the whole thing, then without the size, then fewer words
        Want want = Want.parse(word);
        curWant = want;
        for (String q : want.queries()) {
            int rel = searchQuery(section, word, q, want.words);
            if (rel > 0) return;
            log("↪ «" + q + "» ما جاب شي له علاقة، أجرب أقصر");
        }
    }

    /** The wish being searched (his list), so relevance follows its important words; null for section words. */
    private Want curWant;

    private boolean rel(String name, String relWords, boolean mine) {
        if (mine && curWant != null) {
            Item probe = new Item();
            probe.name = name;
            return Planner.level(probe, curWant) >= 0.5;
        }
        return relevant(name, relWords);
    }

    /** @return how many products on the pages read matched the words */
    private int searchQuery(String section, String tag, String word, String relWords) {
        popups = 0;
        AccessibilityNodeInfo field = openSearch();
        popupLimit = 4; // the burst of adverts at the start is over
        if (field == null) { misses++; log("ما لقيت خانة البحث لـ " + word); return 1; }
        if (!type(field, word)) { misses++; log("ما قدرت أكتب " + word + " في البحث"); return 1; }
        misses = 0;
        // wait only as long as the results take to show (checks every third of a second)
        Page pg = waitPage(prevSeen, 3500);
        hideKeyboard();
        if (!tabChecked && !keeta) { pickGroceriesTab(); tabChecked = true; pg = waitPage(null, 2500); }
        if (pg.items.isEmpty() || (!prevSeen.isEmpty() && prevSeen.containsAll(pg.keys()))) {
            if (submit(word)) pg = waitPage(prevSeen, 3000);
            else pg = waitPage(prevSeen, 2500);
        }
        Set<String> seen = new HashSet<>();
        int relTotal = 0;

        int pages = Prefs.pages(svc);
        int got = 0, offers = 0;
        boolean mine = Prefs.MINE.equals(section);
        // a brand or product ("كندر", "كيت كات") shows in the names; a kind of food ("حلويات") usually doesn't.
        // Name-checks are used only when the first page shows the word in most names.
        boolean byName = false;
        for (int page = 0; page <= pages; page++) {
            if (page == 0 && (pg.items.isEmpty() || !dumped)) {
                log("👁 نتائج " + word + ":" + Reader.dump(pg.toks, w, h));
                dumped = true;
            }
            int relevant = 0, fresh = 0;
            seen.addAll(pg.keys());
            for (Item it : pg.items) if (rel(it.name, relWords, mine)) relevant++;
            relTotal += relevant;
            if (page == 0) byName = pg.items.size() > 0 && relevant * 2 >= pg.items.size();
            relevant = 0;
            for (Item it : pg.items) {
                if (pg.discoverY > 0 && it.cardT > pg.discoverY) continue; // under «اكتشف المزيد»: other products
                boolean rel = rel(it.name, relWords, mine);
                if (rel) relevant++;
                if (mine && byName && !rel) continue; // his own words: only what really matches
                String k = it.key();
                if (found.containsKey(k)) continue;
                it.section = section;
                it.word = tag;
                it.app = app;
                found.put(k, it);
                got++;
                fresh++;
                if (it.isOffer()) offers++;
            }
            if (pg.discoverY > 0) break;                       // Keeta: its own results ended
            if (page > 0 && fresh == 0) break;                 // reached the end
            if (byName && pg.items.size() >= 4 && relevant * 10 < pg.items.size() * 3) break; // most of the page is something else
            if (page < pages) {
                Set<String> before = pg.keys();
                swipeUp();
                pg = waitPage(before, 1600);
            }
        }
        prevSeen = seen;
        log("🔎 " + word + ": " + got + " منتج جديد، " + offers + " عليها عرض");
        return relTotal;
    }

    /** One look at the screen: its text, the products on it, and where «اكتشف المزيد» starts (-1 if not there). */
    private static final class Page {
        List<Reader.Tok> toks = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        int discoverY = -1;
        Set<String> keys() { Set<String> k = new HashSet<>(); for (Item it : items) k.add(it.key()); return k; }
    }

    private Page readPage() {
        Page p = new Page();
        AccessibilityNodeInfo r = root();
        if (r == null) return p;
        if (dismissPopups(r)) r = root();
        if (r == null) return p;
        p.toks = Reader.tokens(r, w, h);
        p.items = Reader.items(p.toks, w, h);
        for (Reader.Tok t : p.toks) {
            String x = t.text.trim();
            if (x.startsWith("اكتشف المزيد") || x.startsWith("منتجات مشابهة") || x.startsWith("قد يعجبك")) {
                if (p.discoverY < 0 || t.r.top < p.discoverY) p.discoverY = t.r.top;
            }
        }
        return p;
    }

    /**
     * Reads the screen every third of a second until products show (and, after a scroll, until they differ from before),
     * at most ms. Much quicker than a fixed wait when the app is fast.
     */
    private Page waitPage(Set<String> before, long ms) {
        long until = System.currentTimeMillis() + ms;
        Page p = readPage();
        while (System.currentTimeMillis() < until) {
            boolean ready = !p.items.isEmpty() && (before == null || !before.containsAll(p.keys()));
            if (ready) {
                // let it settle one beat: same products twice in a row
                sleep(300);
                Page again = readPage();
                if (again.keys().equals(p.keys())) return again;
                p = again;
                continue;
            }
            sleep(330);
            p = readPage();
        }
        return p;
    }

    /** Does the product's name hold (most of) what was searched? Allows ة/ه, ال and one-letter typos. */
    private static boolean relevant(String name, String word) {
        String n = " " + Item.norm(name) + " ";
        String[] ws = Item.norm(word).split(" ");
        int need = 0, hit = 0;
        for (String q : ws) {
            if (q.length() < 2) continue;
            need++;
            String bare = q.startsWith("ال") && q.length() > 4 ? q.substring(2) : q;
            if (n.contains(bare)) { hit++; continue; }
            for (String x : n.trim().split(" ")) {
                String xb = x.startsWith("ال") && x.length() > 4 ? x.substring(2) : x;
                if (bare.length() >= 4 && near(xb, bare)) { hit++; break; }
            }
        }
        return need == 0 || hit * 2 >= need;
    }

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

    // ------------------------------------------------------------------ "اعتمد": fill the shop's own cart

    /** Adds each basket line to the shop's cart. Never pays or confirms an order. @return a short summary */
    String approve(List<Cart.Line> lines) {
        log("===== اعتماد سلة " + Prefs.appName(app) + " (" + lines.size() + " منتج) =====");
        int ok = 0, n = 0;
        List<String> miss = new ArrayList<>(), pricey = new ArrayList<>(), part = new ArrayList<>();
        String sum;
        try {
            for (Cart.Line l : lines) {
                n++;
                say.accept("🛒 " + Prefs.appName(app) + " " + n + "/" + lines.size() + ": " + shortName(l.name));
                String r = addOne(l);
                if (r.equals("ok")) ok++;
                else if (r.startsWith("part ")) { ok++; part.add(l.name + " (" + r.substring(5) + " من " + l.qty + ")"); }
                else if (r.startsWith("price ")) pricey.add(l.name + " (صار " + r.substring(6) + ")");
                else miss.add(l.name);
                if (misses >= 3) { log("وقفت: ما قدرت أوصل للبحث ثلاث مرات ورا بعض"); break; }
            }
            if (ok > 0) openShopCart();
        } finally {
            sum = "انضاف " + ok + " من " + lines.size()
                    + (miss.isEmpty() ? "" : "\n❌ ما لقيته: " + String.join("، ", miss))
                    + (part.isEmpty() ? "" : "\n➖ الكمية ما اكتملت: " + String.join("، ", part))
                    + (pricey.isEmpty() ? "" : "\n⚠ صار أغلى وما أضفته: " + String.join("، ", pricey));
            String time = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date());
            Cart.setLastResult(svc, app, time + "  " + sum);
            log("🛒 " + sum);
            log("===== انتهى =====");
        }
        return sum;
    }

    private static String shortName(String s) { return s.length() > 28 ? s.substring(0, 28) + "…" : s; }

    private static final java.util.regex.Pattern SIZE = java.util.regex.Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:كجم|كيلو|جم|جرام|غرام|غم|مل|لتر|حبة|حبات|g|kg|ml)");

    /** What to type to find it: the first words of its name, plus its size. */
    private static String query(String name) {
        String[] ws = name.replaceAll("[()،,]", " ").trim().split("\\s+");
        StringBuilder q = new StringBuilder();
        for (int i = 0; i < Math.min(5, ws.length); i++) q.append(i == 0 ? "" : " ").append(ws[i]);
        java.util.regex.Matcher m = SIZE.matcher(name);
        if (m.find()) {
            // add the size only if it isn't already (even partly) among the first words
            int covered = 0, seen = 0;
            for (int i = 0; i < ws.length && seen < Math.min(5, ws.length); i++) {
                int at = name.indexOf(ws[i], covered);
                if (at >= 0) covered = at + ws[i].length();
                seen++;
            }
            if (m.start() >= covered) q.append(' ').append(m.group());
        }
        return q.toString();
    }

    private String addOne(Cart.Line l) {
        popups = 0;
        String q = query(l.name);
        AccessibilityNodeInfo field = openSearch();
        popupLimit = 4;
        if (field == null) { misses++; log("ما لقيت خانة البحث لـ " + l.name); return "miss"; }
        if (!type(field, q)) { misses++; log("ما قدرت أكتب " + q); return "miss"; }
        misses = 0;
        Page first = waitPage(prevSeen, 3500);
        hideKeyboard();
        if (!tabChecked && !keeta) { pickGroceriesTab(); tabChecked = true; first = waitPage(null, 2500); }
        if (first.items.isEmpty() || (!prevSeen.isEmpty() && prevSeen.containsAll(first.keys()))) {
            if (submit(q)) first = waitPage(prevSeen, 3000);
            else first = waitPage(prevSeen, 2500);
        }
        prevSeen = new HashSet<>(first.keys());
        Item want = new Item();
        want.name = l.name;
        want.app = app;
        String wantKey = Item.norm(l.name);
        Page pg = first;
        for (int page = 0; page <= 2; page++) {
            List<Item> its = pg.items;
            prevSeen.addAll(pg.keys());
            Item best = null;
            double bs = 0;
            for (Item it : its) {
                if (it.out) continue;
                double sc = Item.norm(it.name).equals(wantKey) ? 2 : Match.same(want, it);
                if (sc > bs) { bs = sc; best = it; }
            }
            if (best != null && bs >= 0.75) {
                if (best.best() > l.price * 1.15 + 0.5) {
                    log("⚠ " + l.name + ": السعر صار " + Item.money(best.best()) + " بدل " + Item.money(l.price) + "، ما أضفته");
                    return "price " + Item.money(best.best());
                }
                int got = press(best, l.qty);
                return got <= 0 ? "miss" : got < l.qty ? "part " + got : "ok";
            }
            if (page == 0) log("👁 دورت «" + q + "»:" + Reader.dump(pg.toks, w, h));
            if (pg.discoverY > 0) break;
            if (page < 2) {
                Set<String> before = pg.keys();
                swipeUp();
                pg = waitPage(before, 1600);
            }
        }
        log("❌ ما لقيت " + l.name);
        return "miss";
    }

    private static final String[] ADD_WORDS = {"إضافة منتج", "اضافة منتج", "إضافة", "اضافة", "أضف", "اضف", "+", "＋"};
    private static final String[] PLUS_WORDS = {"زيادة", "زياده", "increase", "plus", "+", "＋", "إضافة", "اضافة"};

    /** Taps the card's add button, then its + until the quantity is reached. @return how many were added (0 = none) */
    private int press(Item it, int qty) {
        int x = it.addX, y = it.addY;
        String how = "زر الإضافة";
        if (x < 0) {
            Rect b = findInCard(it, ADD_WORDS);
            if (b != null) { x = b.centerX(); y = b.centerY(); }
        }
        if (x < 0) {
            // Keeta's ＋ is a green icon on the picture with no text: look for a small button above the price
            Rect b = findIcon(it);
            if (b != null) { x = b.centerX(); y = b.centerY(); how = "أيقونة ＋"; }
        }
        if (x < 0 && it.priceTop > 0 && it.priceRight > 0) {
            // last resort: where Keeta draws it, bottom-left corner of the picture
            x = Math.max(4, it.priceRight - (int) (w * 0.235f));
            y = it.priceTop - (int) (h * 0.035f);
            how = "مكان ＋";
        }
        if (x < 0) {
            log("ما لقيت زر الإضافة لـ " + it.name + ":" + cardDump(it));
            return 0;
        }
        String before = keeta ? cartBar() : "";
        tap(x, y);
        sleep(1300);
        // an offer sheet ("أضف العرض / لا، شكرًا") may pop up over the card: close it, the deal still counts in the cart
        popups = 0;
        AccessibilityNodeInfo r = root();
        if (r != null && dismissPopups(r)) sleep(600);
        if (keeta) {
            String after = cartBar();
            log("🧮 " + how + " — السلة قبل: " + before + " / بعد: " + after);
        }
        int done = 1;
        if (keeta && qty > 1 && findInCard(it, PLUS_WORDS) == null) {
            done = keetaMore(it, qty, x, y);
            qty = Math.max(qty, done); // the loop below has nothing left to do
        }
        for (int i = done; i < qty; i++) {
            Rect b = findInCard(it, PLUS_WORDS);
            if (b == null) {
                log("ما لقيت زر زيادة الكمية:" + cardDump(it));
                break;
            }
            tap(b.centerX(), b.centerY());
            done++;
            sleep(800);
            r = root();
            if (r != null && dismissPopups(r)) sleep(600);
        }
        log("➕ " + it.name + " × " + done + (done < qty ? " (من " + qty + ")" : ""));
        if (done < qty || keeta) log("👁 الكرت بعد الإضافة:" + cardDump(it));
        return done;
    }

    /**
     * Keeta's "− 1 ＋" has no words on it. Try one side and read the number:
     * if it grew that's ＋ (remembered); if it shrank or the product went, put it back and use the other side.
     * @return how many are in the cart now
     */
    private int keetaMore(Item it, int qty, int addX, int addY) {
        android.content.SharedPreferences sp = Prefs.p(svc);
        int side = sp.getInt("keeta_plus", 0); // 1 = right button, -1 = left, 0 = not known yet
        int have = 1;
        int tries = 0;
        while (have < qty && tries < qty + 3) {
            tries++;
            Rect num = qtyNumber(it);
            List<Rect> icons = num == null ? new ArrayList<>() : iconsInRow(it, num.centerY());
            if (icons.size() < 2) {
                log("ما لقيت زرّي − ＋ في كيتا:" + cardDump(it));
                break;
            }
            icons.sort((p, q) -> Integer.compare(p.centerX(), q.centerX()));
            int use = side == 0 ? 1 : side;
            Rect b = use > 0 ? icons.get(icons.size() - 1) : icons.get(0);
            tap(b.centerX(), b.centerY());
            sleep(900);
            int now = readQty(it);
            if (now == have + 1) {
                have = now;
                if (side == 0) { side = use; sp.edit().putInt("keeta_plus", side).apply(); log("🧠 عرفت زر ＋ في كيتا: " + (side > 0 ? "اليمين" : "اليسار")); }
            } else if (now < have) {
                log("↩ هذا كان زر النقص، أرجّعه وأستخدم الثاني");
                side = -use;
                sp.edit().putInt("keeta_plus", side).apply();
                if (now <= 0) { tap(addX, addY); sleep(1100); have = Math.max(1, readQty(it)); }
                else have = now;
            } else {
                log("الرقم ما تغيّر (" + now + "):" + cardDump(it));
                break;
            }
        }
        return have;
    }

    /** The quantity number shown on the card's picture after adding (the "1" of "− 1 ＋"). */
    private Rect qtyNumber(Item it) {
        AccessibilityNodeInfo r = root();
        if (r == null) return null;
        for (Reader.Tok t : Reader.tokens(r, w, h)) {
            String x = Item.digits(t.text.trim());
            int cx = t.r.centerX(), cy = t.r.centerY();
            if (!x.matches("\\d{1,2}")) continue;
            int left = it.priceRight > 0 ? it.priceRight - w / 3 : it.cardL;
            int right = it.priceRight > 0 ? it.priceRight + w / 30 : it.cardR;
            int top = (it.priceTop > 0 ? it.priceTop : it.cardB) - h / 6;
            int bottom = it.priceTop > 0 ? it.priceTop : it.cardB;
            if (cx > left && cx < right && cy > top && cy < bottom) return t.r;
        }
        return null;
    }

    private int readQty(Item it) {
        Rect n = qtyNumber(it);
        if (n == null) return 0;
        AccessibilityNodeInfo r = root();
        if (r == null) return 0;
        for (Reader.Tok t : Reader.tokens(r, w, h)) {
            if (t.r.equals(n)) {
                try { return Integer.parseInt(Item.digits(t.text.trim())); } catch (Exception e) { return 0; }
            }
        }
        return 0;
    }

    /** Small clickable things without text on the same line as the quantity number. */
    private List<Rect> iconsInRow(Item it, int y) {
        List<Rect> out = new ArrayList<>();
        AccessibilityNodeInfo r = root();
        if (r == null) return out;
        int left = it.priceRight > 0 ? it.priceRight - w / 3 : it.cardL;
        int right = it.priceRight > 0 ? it.priceRight + w / 30 : it.cardR;
        collectRow(r, left, right, y, out, 0);
        return out;
    }

    private void collectRow(AccessibilityNodeInfo n, int left, int right, int y, List<Rect> out, int depth) {
        if (n == null || depth > 70 || !n.isVisibleToUser()) return;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        boolean small = b.width() > 0 && b.width() < w / 6 && b.height() > 0 && b.height() < w / 6;
        if (small && n.isClickable() && text(n).isEmpty() && Math.abs(b.centerY() - y) < h / 30
                && b.centerX() > left && b.centerX() < right) {
            boolean dup = false;
            for (Rect o : out) if (o.equals(b)) dup = true;
            if (!dup) out.add(b);
        }
        for (int i = 0; i < n.getChildCount(); i++) collectRow(n.getChild(i), left, right, y, out, depth + 1);
    }

    /** The text of the cart strip at the bottom (to see whether adding changed it). */
    private String cartBar() {
        AccessibilityNodeInfo r = root();
        if (r == null) return "?";
        StringBuilder b = new StringBuilder();
        for (Reader.Tok t : Reader.tokens(r, w, h)) {
            if (t.r.centerY() < h * 0.86f) continue;
            String x = t.text.replace('\n', ' ').trim();
            if (x.matches(".*\\d.*")) b.append(x).append(' ');
        }
        return b.length() == 0 ? "—" : b.toString().trim();
    }

    /** A small clickable thing with no text in the picture area just above the price. */
    private Rect findIcon(Item it) {
        if (it.priceTop < 0 || it.cardL < 0) return null;
        AccessibilityNodeInfo r = root();
        if (r == null) return null;
        List<Rect> hits = new ArrayList<>();
        collectIcons(r, it, hits, 0);
        Rect best = null;
        for (Rect b : hits) if (best == null || b.width() * b.height() < best.width() * best.height()) best = b;
        return best;
    }

    private void collectIcons(AccessibilityNodeInfo n, Item it, List<Rect> out, int depth) {
        if (n == null || depth > 70 || !n.isVisibleToUser()) return;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        boolean small = b.width() > 0 && b.width() < w / 7 && b.height() > 0 && b.height() < w / 7;
        int left = it.priceRight > 0 ? it.priceRight - w / 3 : it.cardL - w / 20;
        int right = it.priceRight > 0 ? it.priceRight + w / 30 : it.cardR;
        boolean place = b.centerX() > left && b.centerX() < right && b.centerY() > it.priceTop - h / 6 && b.centerY() < it.priceTop + h / 100;
        if (small && place && n.isClickable() && text(n).isEmpty()) out.add(b);
        for (int i = 0; i < n.getChildCount(); i++) collectIcons(n.getChild(i), it, out, depth + 1);
    }

    /** The bounds of a button inside the product's card whose text/description is one of words. */
    private Rect findInCard(Item it, String[] words) {
        AccessibilityNodeInfo r = root();
        if (r == null || it.cardL < 0) return null;
        List<Rect> hits = new ArrayList<>();
        collectIn(r, it, words, hits, 0);
        Rect best = null;
        for (Rect b : hits) if (best == null || b.width() * b.height() < best.width() * best.height()) best = b;
        return best;
    }

    private void collectIn(AccessibilityNodeInfo n, Item it, String[] words, List<Rect> out, int depth) {
        if (n == null || depth > 70 || !n.isVisibleToUser()) return;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        boolean inside = b.centerX() > it.cardL && b.centerX() < it.cardR && b.centerY() > it.cardT && b.centerY() < it.cardB;
        if (inside) {
            for (String line : text(n).split("\\n")) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                for (String wd : words) {
                    boolean hit = wd.length() <= 1 ? t.equals(wd) : t.contains(wd);
                    if (hit) { out.add(b); break; }
                }
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) collectIn(n.getChild(i), it, words, out, depth + 1);
    }

    private String cardDump(Item it) {
        AccessibilityNodeInfo r = root();
        if (r == null) return "";
        List<Reader.Tok> in = new ArrayList<>();
        for (Reader.Tok t : Reader.tokens(r, w, h)) {
            int cx = t.r.centerX(), cy = t.r.centerY();
            if (cx > it.cardL && cx < it.cardR && cy > it.cardT && cy < it.cardB) in.add(t);
        }
        return Reader.dump(in, w, h);
    }

    /** At the end: open the shop's cart page so he can check it. Never goes further. */
    private void openShopCart() {
        AccessibilityNodeInfo r = root();
        if (r == null) return;
        AccessibilityNodeInfo c = findContains(r, new String[]{"عرض السلة"}, 0, h);
        if (c == null) c = findExact(r, "السلة", 0, h);
        if (c != null) {
            log("👆 فتحت السلة للمراجعة");
            click(c);
            sleep(1500);
        } else log("ما لقيت زر السلة، افتحها بنفسك");
    }

    private List<Item> readScreen() {
        AccessibilityNodeInfo r = root();
        if (r == null) return new ArrayList<>();
        if (dismissPopups(r)) r = root();
        if (r == null) return new ArrayList<>();
        return Reader.items(Reader.tokens(r, w, h), w, h);
    }

    // ------------------------------------------------------------------ getting to the search box

    private AccessibilityNodeInfo openSearch() {
        deepPopups = true;
        iconCloses = 0;
        try { return openSearchInner(); } finally { deepPopups = false; }
    }

    private AccessibilityNodeInfo openSearchInner() {
        int backs = 0, empty = 0, taps = 0;
        boolean reopened = false;
        long until = System.currentTimeMillis() + 25000;
        while (System.currentTimeMillis() < until) {
            AccessibilityNodeInfo r = root();
            if (r == null) {
                sleep(1200);
                r = root();
                if (r == null && !reopened) {
                    reopened = true;
                    log("↪ ما أشوف " + Prefs.appName(app) + "، أفتحه من جديد");
                    Launch.open(svc, app);
                    sleep(4000);
                    continue;
                }
                if (r == null) { log("ما أشوف " + Prefs.appName(app) + " قدامي:" + windows()); throw new Stop(); }
            }
            if (dismissPopups(r)) continue;
            List<Reader.Tok> toks = Reader.tokens(r, w, h);
            for (Reader.Tok t : toks) if (t.text.contains("خارج منطقة التوصيل")) throw new Skip(Prefs.appName(app) + " يقول «خارج منطقة التوصيل»: شيك العنوان فيه");
            if (toks.size() < 3) {
                // still loading, or this app hides its text: wait, never press back on an empty screen
                empty++;
                if (empty == 3) log("👁 الشاشة فاضية (" + toks.size() + " نص):" + windows());
                if (keeta && empty == 4) keetaBlind();
                sleep(1200);
                continue;
            }
            AccessibilityNodeInfo ed = findEditable(r, true);
            if (ed != null) return ed;
            if (keeta) {
                // groceries live in كيمارت; the search at the top of Keeta's home is for restaurants
                AccessibilityNodeInfo go = findExact(r, "GO", 0, h / 2);
                if (go != null && taps < 4) {
                    Rect gr = new Rect();
                    go.getBoundsInScreen(gr);
                    log("👆 بحث كيمارت");
                    tap((int) (w * 0.62f), gr.centerY());
                    taps++;
                    waitEditable(4000);
                    continue;
                }
                // results page: the last word sits in the bar at the top; tapping it opens the box again (no back needed)
                if (lastQuery != null && taps < 4) {
                    AccessibilityNodeInfo bar = findExact(r, lastQuery, 0, h * 12 / 100);
                    if (bar == null) bar = findContains(r, new String[]{lastQuery}, 0, h * 12 / 100);
                    if (bar != null) {
                        log("👆 شريط البحث فوق");
                        Rect br = new Rect();
                        bar.getBoundsInScreen(br);
                        tap(br.centerX(), br.centerY());
                        taps++;
                        waitEditable(4000);
                        continue;
                    }
                }
                AccessibilityNodeInfo km = findExact(r, "كيمارت", 0, h * 3 / 4);
                if (km == null) km = findContains(r, new String[]{"keemart", "Keemart"}, 0, h * 3 / 4);
                if (km != null && taps < 4) {
                    log("👆 كيمارت");
                    click(km);
                    taps++;
                    sleep(2800);
                    continue;
                }
            }
            AccessibilityNodeInfo fake = findEditable(r, false);
            AccessibilityNodeInfo bar = fake != null ? fake : findContains(r, new String[]{"ناقصك", "ابحث", "بحث عن"}, 0, h / 2);
            if (bar != null && taps < 4) {
                log("👆 شريط البحث (يفتح صفحة البحث)");
                Rect br = new Rect();
                bar.getBoundsInScreen(br);
                tap(br.centerX(), br.centerY());
                taps++;
                waitEditable(5000);
                continue;
            }
            AccessibilityNodeInfo tab = findExact(r, "مقاضي", h * 3 / 4, h);
            if (tab != null && !keeta && taps < 4) {
                log("👆 تبويب مقاضي تحت");
                click(tab);
                taps++;
                sleep(1500);
                continue;
            }
            if (backs >= 4) { log("ما لقيت البحث بعد ٤ رجوع:" + Reader.dump(toks, w, h)); return null; }
            log("↩ رجوع (ما لقيت البحث):" + Reader.dump(toks, w, h));
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            backs++;
            sleep(1500);
            if (root() == null && !reopened) {
                // went back out of the app: open it again
                reopened = true;
                log("↪ طلعت من " + Prefs.appName(app) + "، أفتحه من جديد");
                Launch.open(svc, app);
                sleep(4000);
            }
        }
        log("ما لقيت البحث خلال 25 ثانية");
        return null;
    }

    /** After tapping a search bar: wait for the real search box, up to ms. */
    private void waitEditable(long ms) {
        long until = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < until) {
            sleep(500);
            AccessibilityNodeInfo r = root();
            if (r != null && findEditable(r, true) != null) return;
        }
    }

    // ------------------------------------------------------------------ Keeta when its screen can't be read

    /**
     * Keeta's home may show nothing readable. Then work by position like a finger:
     * if an advert darkens the screen tap its ✕ (top left), then tap كيمارت (2nd icon from the right, first row).
     */
    private void keetaBlind() {
        int lum = topBrightness();
        log("🎯 كيتا ما ينقرأ: أشتغل بالمكان (سطوع أعلى الشاشة " + lum + ")");
        if (lum >= 0 && lum < 150) {
            log("✖ إعلان مغطي الشاشة: أضغط ✕ فوق يسار");
            tap((int) (w * 0.045f), (int) (h * 0.10f));
            sleep(1500);
            int again = topBrightness();
            if (again >= 0 && again < 150) {
                log("↩ الإعلان باقي: رجوع مرة وحدة");
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                sleep(1500);
            }
        }
        log("👆 مكان أيقونة كيمارت");
        tap((int) (w * 0.705f), (int) (h * 0.21f));
        sleep(3000);
    }

    /** Average brightness (0-255) of a strip near the top of the screen; Keeta's home is bright yellow there. -1 = unknown. */
    private int topBrightness() {
        final int[] out = {-1};
        CountDownLatch done = new CountDownLatch(1);
        try {
            svc.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, svc.getMainExecutor(), new AccessibilityService.TakeScreenshotCallback() {
                @Override
                public void onSuccess(AccessibilityService.ScreenshotResult res) {
                    try {
                        android.graphics.Bitmap hw = android.graphics.Bitmap.wrapHardwareBuffer(res.getHardwareBuffer(), res.getColorSpace());
                        android.graphics.Bitmap bm = hw == null ? null : hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                        res.getHardwareBuffer().close();
                        if (bm != null) {
                            long sum = 0;
                            int n = 0;
                            int y = (int) (bm.getHeight() * 0.06f);
                            for (int x = bm.getWidth() / 4; x < bm.getWidth() * 3 / 4; x += 8) {
                                int c = bm.getPixel(x, y);
                                sum += (((c >> 16) & 255) * 30 + ((c >> 8) & 255) * 59 + (c & 255) * 11) / 100;
                                n++;
                            }
                            out[0] = n == 0 ? -1 : (int) (sum / n);
                        }
                    } catch (Exception ignored) {}
                    done.countDown();
                }

                @Override
                public void onFailure(int code) { done.countDown(); }
            });
            done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new Stop();
        } catch (Exception ignored) {}
        return out[0];
    }

    private boolean type(AccessibilityNodeInfo field, String word) {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, word);
        for (int a = 0; a < 3; a++) {
            AccessibilityNodeInfo r = root();
            AccessibilityNodeInfo f = r == null ? null : findEditable(r, true);
            if (f == null) f = field;
            f.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            f.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            sleep(400);
            boolean ok = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            if (ok) lastQuery = word;
            if (!ok) {
                // paste it instead
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) svc.getSystemService(AccessibilityService.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("orudi", word));
                    Bundle sel = new Bundle();
                    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
                    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, f.getText() == null ? 0 : f.getText().length());
                    f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
                    ok = f.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                    if (ok) { log("📋 لصقت " + word); lastQuery = word; }
                } catch (Exception ignored) {}
            }
            if (ok) {
                sleep(350);
                // sometimes the box stays empty (after an address window…): check, tap it and type again
                AccessibilityNodeInfo rr = root();
                AccessibilityNodeInfo now = rr == null ? null : findEditable(rr, true);
                CharSequence got = now == null ? null : now.getText();
                if (now != null && (got == null || !got.toString().contains(word)) && a < 2) {
                    log("✍️ الكلمة ما انكتبت في الخانة، أعيد");
                    Rect fr0 = new Rect();
                    now.getBoundsInScreen(fr0);
                    tap(fr0.centerX(), fr0.centerY());
                    sleep(700);
                    continue;
                }
                // the app searches while typing; "enter" too in case it waits for it
                try { f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId()); } catch (Exception ignored) {}
                return true;
            }
            log("ما انكتب في الخانة (" + f.getClassName() + " editable=" + f.isEditable() + ") أضغطها وأجرب مرة ثانية");
            Rect fr = new Rect();
            f.getBoundsInScreen(fr);
            tap(fr.centerX(), fr.centerY());
            sleep(1800);
        }
        return false;
    }

    /** Keeta waits for "search": tap the «بحث "word"» line under the suggestions. */
    private boolean submit(String word) {
        AccessibilityNodeInfo r = root();
        if (r == null) return false;
        AccessibilityNodeInfo s = findSubmit(r, word);
        if (s == null) return false;
        log("👆 بحث \"" + word + "\"");
        click(s);
        sleep(600);
        hideKeyboard();
        return true;
    }

    private AccessibilityNodeInfo findSubmit(AccessibilityNodeInfo n, String word) {
        if (n == null || !n.isVisibleToUser()) return null;
        String t = text(n);
        if (!n.isEditable() && t.contains("بحث") && t.contains(word) && t.length() < word.length() + 14) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findSubmit(n.getChild(i), word);
            if (f != null) return f;
        }
        return null;
    }

    /** The search page has tabs مقاضي / المطاعم / جمال / صيدلية at the top: stay in مقاضي. */
    private void pickGroceriesTab() {
        AccessibilityNodeInfo r = root();
        if (r == null) return;
        AccessibilityNodeInfo t = findExact(r, "مقاضي", 0, h / 3);
        if (t != null) {
            log("👆 تبويب مقاضي في البحث");
            click(t);
            sleep(1500);
        }
    }

    private void hideKeyboard() {
        try {
            for (AccessibilityWindowInfo win : svc.getWindows()) {
                if (win.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    sleep(700);
                    return;
                }
            }
        } catch (Stop s) { throw s; } catch (Exception ignored) {}
    }

    private static final String[] CLOSE_WORDS = {"لاحقا", "ليس الان", "تخطي", "تخطى", "اغلاق", "اغلق", "close", "Close", "✕", "×",
            "لا، شكرا", "لا شكرا", "لا ، شكرا", "لا،شكرا", "تاكيد العنوان"};
    private static final String[] AD_WORDS = {"قيم تجربتك", "قيم طلبك", "هديه رجعتك", "لف الان", "فعل الاشعارات", "لف العجله"};

    /** Words a close button's description may contain ("Close dialog", "إغلاق الإعلان"…). */
    private static final String[] CLOSE_DESC = {"close", "dismiss", "اغلاق", "اغلق", "إغلاق", "أغلق", "cancel_button", "close_button", "ic_close"};
    private static final String[] AD_HINTS = {"إعلان", "اعلان", "عرض خاص", "لفترة محدودة", "كوبون", "هدية", "هديه", "اربح", "خصم إضافي", "اطلب الآن"};

    /** At the start of a run several adverts can come one after another; later only a few per word. */
    private int popupLimit = 10;
    /** Picture adverts (scrim + bare corner button) are looked for only while getting to the search box, never while reading results. */
    private boolean deepPopups;

    /** Adverts and "rate your order" windows: tap their close button, or press back once. @return true if one was closed */
    private boolean dismissPopups(AccessibilityNodeInfo r) {
        // a close button that never goes away (a field's ✕…) must not trap us
        if (popups >= popupLimit) return false;
        AccessibilityNodeInfo close = findNorm(r, CLOSE_WORDS, true);
        if (close != null) {
            log("✖ سكّرت نافذة («" + text(close).replace('\n', ' ') + "»)");
            click(close);
            popups++;
            sleep(900);
            return true;
        }
        AccessibilityNodeInfo ad = findNorm(r, AD_WORDS, false);
        if (ad != null) {
            log("✖ سكّرت نافذة بالرجوع («" + text(ad).replace('\n', ' ') + "»)");
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            popups++;
            sleep(1100);
            backOutCheck();
            return true;
        }
        // a picture advert: its ✕ is an icon described as "close"…, or a bare little button in a top corner over a dimmed screen
        Rect x = closeIcon(r);
        if (x != null) {
            log("✖ سكّرت إعلان (زر ✕ صورة)");
            tap(x.centerX(), x.centerY());
            popups++;
            sleep(900);
            return true;
        }
        if (deepPopups && findEditable(r, false) == null && Reader.tokens(r, w, h).size() < 25 && hasScrim(r)) {
            log("👁 إعلان ما عرفته، أضغط رجوع:" + Reader.dump(Reader.tokens(r, w, h), w, h));
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            popups++;
            sleep(1100);
            backOutCheck();
            return true;
        }
        return false;
    }

    /** If that back press left the app, open it again. */
    private void backOutCheck() {
        if (root() != null) return;
        sleep(700);
        if (root() != null) return;
        log("↪ الرجوع طلّعني من " + Prefs.appName(app) + "، أفتحه من جديد");
        Launch.open(svc, app);
        sleep(4000);
    }

    /** A described close button anywhere, or a bare small button near a top corner while a scrim covers the screen. */
    private Rect closeIcon(AccessibilityNodeInfo r) {
        if (iconCloses >= 2) return null; // closed "adverts" twice and nothing changed: it wasn't an advert
        List<Rect> described = new ArrayList<>(), bare = new ArrayList<>();
        collectClose(r, described, bare, 0);
        AccessibilityNodeInfo box = findEditable(r, false);
        Rect boxR = null;
        if (box != null) { boxR = new Rect(); box.getBoundsInScreen(boxR); }
        for (Rect d : described) {
            // the ✕ that clears a search box is not an advert
            if (boxR != null && Math.abs(d.centerY() - boxR.centerY()) < h / 20) continue;
            iconCloses++;
            return d;
        }
        if (deepPopups && box == null && !bare.isEmpty() && Reader.tokens(r, w, h).size() < 25 && hasScrim(r)) { iconCloses++; return bare.get(0); }
        return null;
    }

    private int iconCloses;

    private void collectClose(AccessibilityNodeInfo n, List<Rect> described, List<Rect> bare, int depth) {
        if (n == null || depth > 70 || !n.isVisibleToUser()) return;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        boolean small = b.width() > 0 && b.width() < w / 7 && b.height() > 0 && b.height() < w / 7;
        if (small && (n.isClickable() || n.getParent() != null && n.getParent().isClickable())) {
            String d = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
            String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
            String all = (d + " " + id).toLowerCase();
            boolean isClose = false;
            for (String c : CLOSE_DESC) if (all.contains(c.toLowerCase())) isClose = true;
            if (isClose) described.add(b);
            else if (text(n).isEmpty() && b.centerY() < h * 0.45f && (b.centerX() < w * 0.2f || b.centerX() > w * 0.8f)) bare.add(b);
        }
        for (int i = 0; i < n.getChildCount(); i++) collectClose(n.getChild(i), described, bare, depth + 1);
    }

    /** An advert usually lies on a big see-through layer that covers (almost) the whole screen and has no text. */
    private boolean hasScrim(AccessibilityNodeInfo r) {
        return findScrim(r, 0);
    }

    private boolean findScrim(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 12 || !n.isVisibleToUser()) return false;
        if (depth > 0) {
            Rect b = new Rect();
            n.getBoundsInScreen(b);
            String cls = n.getClassName() == null ? "" : n.getClassName().toString();
            boolean covers = b.width() >= w * 0.95f && b.height() >= h * 0.85f;
            if (covers && n.isClickable() && text(n).isEmpty() && !n.isScrollable() && !cls.contains("Recycler") && !cls.contains("ScrollView")
                    && n.getChildCount() <= 2) return true;
        }
        for (int i = 0; i < n.getChildCount(); i++) if (findScrim(n.getChild(i), depth + 1)) return true;
        return false;
    }

    /** Arabic without harakat/tanween and with plain alef, so "لاحقًا" = "لاحقاً" = "لاحقا". */
    private static String plain(String s) {
        return s.replaceAll("[\\u064B-\\u0652\\u0640]", "").replaceAll("[أإآ]", "ا").replace('ة', 'ه').replace('ى', 'ي').trim();
    }

    /** exact: a whole line equals the word (buttons); otherwise the text contains it. */
    private AccessibilityNodeInfo findNorm(AccessibilityNodeInfo n, String[] words, boolean exact) {
        if (n == null || !n.isVisibleToUser()) return null;
        for (String line : text(n).split("\\n")) {
            String t = plain(line);
            if (t.isEmpty()) continue;
            for (String wd : words) {
                String x = plain(wd);
                if (exact ? t.equals(x) : t.contains(x)) return n;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findNorm(n.getChild(i), words, exact);
            if (f != null) return f;
        }
        return null;
    }

    // ------------------------------------------------------------------ the Ninja window

    /** The shop's window with the most text on it (an app can have several windows open). */
    private AccessibilityNodeInfo root() {
        List<AccessibilityNodeInfo> mine = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo win : svc.getWindows()) {
                AccessibilityNodeInfo r = win.getRoot();
                if (r != null && r.getPackageName() != null && app.equals(Prefs.appOf(svc, r.getPackageName().toString()))) mine.add(r);
            }
        } catch (Exception ignored) {}
        AccessibilityNodeInfo act = svc.getRootInActiveWindow();
        if (act != null && act.getPackageName() != null && app.equals(Prefs.appOf(svc, act.getPackageName().toString()))) {
            boolean dup = false;
            for (AccessibilityNodeInfo r : mine) if (r.equals(act)) dup = true;
            if (!dup) mine.add(act);
        }
        if (mine.isEmpty()) return null;
        if (mine.size() == 1) return mine.get(0); // the usual case: nothing to weigh
        AccessibilityNodeInfo best = null;
        int bestN = -1;
        for (AccessibilityNodeInfo r : mine) {
            int n = Reader.tokens(r, w, h).size();
            if (n > bestN) { bestN = n; best = r; }
        }
        return best;
    }

    /** For the log: every window on the screen and how much text each one shows. */
    private String windows() {
        StringBuilder b = new StringBuilder();
        try {
            for (AccessibilityWindowInfo win : svc.getWindows()) {
                AccessibilityNodeInfo r = win.getRoot();
                b.append(" [type=").append(win.getType())
                        .append(" pkg=").append(r == null || r.getPackageName() == null ? "?" : r.getPackageName())
                        .append(" title=").append(win.getTitle())
                        .append(" nodes=").append(count(r, 0))
                        .append(" texts=").append(r == null ? 0 : Reader.tokens(r, w, h).size()).append(']');
            }
        } catch (Exception e) { b.append(" (").append(e).append(')'); }
        AccessibilityNodeInfo a = svc.getRootInActiveWindow();
        b.append(" active=").append(a == null || a.getPackageName() == null ? "?" : a.getPackageName());
        return b.toString();
    }

    private static int count(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 80) return 0;
        int c = 1;
        for (int i = 0; i < n.getChildCount(); i++) c += count(n.getChild(i), depth + 1);
        return c;
    }

    /** strict: a box that really takes typing; otherwise anything that looks like a text box. */
    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, boolean strict) {
        if (n == null) return null;
        boolean looks = n.getClassName() != null && n.getClassName().toString().contains("EditText");
        if (n.isVisibleToUser() && (strict ? n.isEditable() && n.isEnabled() : (n.isEditable() || looks))) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findEditable(n.getChild(i), strict);
            if (f != null) return f;
        }
        return null;
    }

    private static String text(AccessibilityNodeInfo n) {
        CharSequence t = n.getText(), d = n.getContentDescription();
        String s = (t == null ? "" : t.toString()) + (d == null ? "" : "\n" + d);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            CharSequence hint = n.getHintText();
            if (hint != null) s += "\n" + hint;
        }
        return s.trim();
    }

    private AccessibilityNodeInfo findContains(AccessibilityNodeInfo n, String[] parts, int top, int bottom) {
        if (n == null || !n.isVisibleToUser()) return null;
        String s = text(n);
        if (!s.isEmpty()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerY() >= top && r.centerY() <= bottom) for (String p : parts) if (s.contains(p)) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findContains(n.getChild(i), parts, top, bottom);
            if (f != null) return f;
        }
        return null;
    }

    private AccessibilityNodeInfo findExact(AccessibilityNodeInfo n, String word, int top, int bottom) {
        if (n == null || !n.isVisibleToUser()) return null;
        for (String line : text(n).split("\\n")) {
            if (line.trim().equals(word)) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.centerY() >= top && r.centerY() <= bottom) return n;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findExact(n.getChild(i), word, top, bottom);
            if (f != null) return f;
        }
        return null;
    }

    private AccessibilityNodeInfo findExactAny(AccessibilityNodeInfo r, String[] words) {
        for (String wd : words) {
            AccessibilityNodeInfo f = findExact(r, wd, 0, h);
            if (f != null) return f;
        }
        return null;
    }

    // ------------------------------------------------------------------ the finger

    /** Taps the thing itself, or the button around it; if the app doesn't answer, taps its place on the screen. */
    private void click(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        AccessibilityNodeInfo c = n;
        for (int i = 0; i < 5 && c != null; i++) {
            if (c.isClickable()) {
                if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
                break;
            }
            c = c.getParent();
        }
        tap(r.centerX(), r.centerY());
    }

    private void tap(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        gesture(new GestureDescription.StrokeDescription(p, 0, 60));
    }

    private void swipeUp() {
        Path p = new Path();
        p.moveTo(w / 2f, h * 0.78f);
        p.lineTo(w / 2f, h * 0.33f);
        gesture(new GestureDescription.StrokeDescription(p, 0, 450));
    }

    private void gesture(GestureDescription.StrokeDescription s) {
        CountDownLatch done = new CountDownLatch(1);
        boolean sent = svc.dispatchGesture(new GestureDescription.Builder().addStroke(s).build(),
                new AccessibilityService.GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription g) { done.countDown(); }
                    @Override public void onCancelled(GestureDescription g) { done.countDown(); }
                }, null);
        if (!sent) return;
        try { done.await(3, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new Stop(); }
    }
}
