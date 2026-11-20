package com.aborazan.orudi;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.aborazan.orudi.Ui.*;

/** عروضي: today's offers from Ninja and Keeta, the comparison between them, the basket, settings and log. */
public class MainActivity extends Activity {
    private static final int BG = 0xFFF3F5F7, LINE = 0xFFE3E8EC, GREEN_BG = 0xFFE3F5EA, RED_BG = 0xFFFDE8E4;

    private LinearLayout list, results;
    private TextView times;
    private int tab = 0; // 0 offers, 1 compare, 2 basket, 3 settings, 4 log
    private final List<TextView> tabs = new ArrayList<>();

    // offers filters
    private String fApp = "all", fSec = "top", fQuery = "";
    private int fSort = 0; // 0 biggest discount, 1 cheapest per kilo

    // data of the last report
    private List<Item> all = new ArrayList<>();
    private List<Match.Pair> pairs = new ArrayList<>();
    private final Map<Item, Match.Pair> pairOf = new HashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // ---- header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 16), dp(this, 12), dp(this, 16), dp(this, 12));
        header.addView(tv(this, "🛒 عروضي", 24, WHITE, true));
        times = tv(this, "", 12, MINT, false);
        header.addView(times);

        LinearLayout run = new LinearLayout(this);
        run.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 10), 0, 0);
        run.addView(button(this, "⚡ قارن الحين", ORANGE, WHITE, v -> start(null)), new LinearLayout.LayoutParams(0, dp(this, 44), 2));
        for (String a : Prefs.APPS) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
            lp.setMargins(dp(this, 6), 0, 0, 0);
            run.addView(button(this, Prefs.appName(a), TEAL2, WHITE, v -> start(a)), lp);
        }
        header.addView(run, rp);
        root.addView(header);

        // ---- tabs
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(WHITE);
        bar.setPadding(dp(this, 6), dp(this, 6), dp(this, 6), dp(this, 6));
        String[] names = {"🏷 العروض", "⚖️ مقارنة", "🛒 سلتي", "⚙️", "🧾"};
        float[] weights = {1.2f, 1.2f, 1.1f, 0.55f, 0.55f};
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView t = tv(this, names[i], 13, INK, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(this, 9), 0, dp(this, 9));
            t.setOnClickListener(v -> { tab = k; render(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, weights[i]);
            lp.setMargins(dp(this, 2), 0, dp(this, 2), 0);
            bar.addView(t, lp);
            tabs.add(t);
        }
        root.addView(bar);
        View shadow = new View(this);
        shadow.setBackgroundColor(LINE);
        root.addView(shadow, new LinearLayout.LayoutParams(-1, dp(this, 1)));

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() { super.onResume(); render(); }

    @Override
    protected void onNewIntent(Intent i) { super.onNewIntent(i); tab = 0; render(); }

    private void load() {
        all = Store.load(this);
        pairs = Match.pairs(all);
        pairOf.clear();
        for (Match.Pair p : pairs) { pairOf.put(p.a, p); pairOf.put(p.b, p); }
        StringBuilder t = new StringBuilder("آخر بحث:  ");
        for (int i = 0; i < Prefs.APPS.length; i++) {
            String tm = Store.time(this, Prefs.APPS[i]);
            if (i > 0) t.append("   ·   ");
            t.append(Prefs.APP_NAMES[i]).append(" ").append(tm.isEmpty() ? "—" : pretty(tm));
        }
        times.setText(t);
    }

    /** "2026-11-20 12:30" → "20/11 12:30" */
    private static String pretty(String tm) {
        String[] p = tm.split(" ");
        return p.length == 2 ? Store.shortDay(p[0]) + " " + p[1] : tm;
    }

    private void basketTabText() {
        int n = Prefs.picks(this).size();
        tabs.get(2).setText("🛒 سلتي" + (n == 0 ? "" : " (" + n + ")"));
    }

    private void render() {
        load();
        for (int i = 0; i < tabs.size(); i++) {
            TextView t = tabs.get(i);
            t.setBackground(round(this, i == tab ? TEAL : WHITE, 10));
            t.setTextColor(i == tab ? WHITE : INK);
        }
        basketTabText();
        list.removeAllViews();
        results = null;
        if (!Bot.on() && tab < 3) list.addView(bubbleOff());
        if (tab == 0) renderOffers();
        else if (tab == 1) renderCompare();
        else if (tab == 2) renderBasket();
        else if (tab == 3) renderSettings();
        else renderLog();
    }

    private View bubbleOff() {
        LinearLayout c = card(this);
        c.setBackground(round(this, PEACH, 16));
        c.addView(tv(this, "الفقاعة مطفية", 16, INK, true));
        c.addView(tv(this, "شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة عروضي.", 13, MUTED, false));
        c.addView(button(this, "شغّل الفقاعة", ORANGE, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), full(this, 44, 8));
        return c;
    }

    // ------------------------------------------------------------------ run

    /** app == null → every shop that is on, one after another. */
    private void start(String app) {
        if (!Bot.on()) { toast("شغّل الفقاعة أول"); return; }
        List<String> q = new ArrayList<>();
        if (app != null) q.add(app);
        else for (String a : Prefs.APPS) if (Prefs.appOn(this, a)) q.add(a);
        if (q.isEmpty()) { toast("ما فيه تطبيق مختار، شوف الإعدادات"); return; }
        Prefs.setQueue(this, q);
        if (!Launch.open(this, q.get(0))) {
            Prefs.setQueue(this, new ArrayList<>());
            toast("ما لقيت تطبيق " + Prefs.appName(q.get(0)) + " في الجوال");
        } else {
            toast(q.size() > 1 ? "يدور في " + Prefs.appName(q.get(0)) + " وبعدها " + Prefs.appName(q.get(1)) : "يدور في " + Prefs.appName(q.get(0)));
        }
    }

    // ------------------------------------------------------------------ offers

    private boolean usable(Item it) { return !it.out && (Prefs.premium(this) || !it.premium); }

    /** Bigger discount first; a price that really is the lowest gets a push, a fake discount a penalty. */
    private static double score(Item it) {
        double s = it.discount();
        if (it.tag.startsWith("🔥") || it.low7) s += 10;
        else if (it.tag.startsWith("⚠")) s -= 15;
        return s;
    }

    private void renderOffers() {
        if (all.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, "ما فيه تقرير للحين", 16, INK, true));
            c.addView(tv(this, "اضغط «⚡ قارن الحين» فوق: يدور في نينجا وبعدها كيتا، ويطلع لك العروض هنا.", 13, MUTED, false));
            list.addView(c);
            return;
        }
        EditText q = input(this, fQuery, "🔍 دوّر في التقرير… (حليب، رز…)", false);
        q.setBackground(round(this, WHITE, 12));
        q.addTextChangedListener(new Saver(s -> { fQuery = s.trim(); refreshOffers(); }));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(-1, -2);
        qp.setMargins(dp(this, 4), 0, dp(this, 4), dp(this, 6));
        list.addView(q, qp);

        List<String[]> apps = new ArrayList<>();
        apps.add(new String[]{"all", "الكل"});
        for (int i = 0; i < Prefs.APPS.length; i++) apps.add(new String[]{Prefs.APPS[i], Prefs.APP_NAMES[i]});
        list.addView(chips(apps, () -> fApp, v -> fApp = v));

        List<String[]> secs = new ArrayList<>();
        secs.add(new String[]{"top", "⭐ الأقوى"});
        for (int i = 0; i < Prefs.SECTIONS.length; i++) {
            String[] w = Prefs.SECTION_NAMES[i].split(" ");
            secs.add(new String[]{Prefs.SECTIONS[i], w.length > 1 ? w[0] + " " + w[1] : Prefs.SECTION_NAMES[i]});
        }
        list.addView(chips(secs, () -> fSec, v -> fSec = v));

        List<String[]> sorts = new ArrayList<>();
        sorts.add(new String[]{"0", "↓ أعلى خصم"});
        sorts.add(new String[]{"1", "⚖ أرخص للكيلو"});
        list.addView(chips(sorts, () -> String.valueOf(fSort), v -> fSort = Integer.parseInt(v)));

        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        list.addView(results);
        refreshOffers();
    }

    private interface Get { String get(); }
    private interface Put { void set(String v); }

    /** A row of round choice buttons that scrolls sideways. */
    private View chips(List<String[]> opts, Get cur, Put set) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(this, 2), dp(this, 3), dp(this, 2), dp(this, 3));
        List<TextView> views = new ArrayList<>();
        Runnable paint = () -> {
            for (int i = 0; i < views.size(); i++) {
                boolean on = opts.get(i)[0].equals(cur.get());
                TextView t = views.get(i);
                GradientDrawable g = round(this, on ? TEAL : WHITE, 18);
                if (!on) g.setStroke(dp(this, 1), LINE);
                t.setBackground(g);
                t.setTextColor(on ? WHITE : INK);
            }
        };
        for (String[] o : opts) {
            TextView t = tv(this, o[1], 13, INK, true);
            t.setPadding(dp(this, 14), dp(this, 7), dp(this, 14), dp(this, 7));
            t.setOnClickListener(v -> { set.set(o[0]); paint.run(); refreshOffers(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(dp(this, 3), 0, dp(this, 3), 0);
            row.addView(t, lp);
            views.add(t);
        }
        paint.run();
        hs.addView(row);
        return hs;
    }

    private void refreshOffers() {
        if (results == null) return;
        results.removeAllViews();
        List<Item> shown = new ArrayList<>();
        String qn = Item.norm(fQuery);
        int min = Prefs.minDiscount(this);
        for (Item it : all) {
            if (!usable(it)) continue;
            if (!"all".equals(fApp) && !fApp.equals(it.app)) continue;
            if (!qn.isEmpty()) {
                // searching: everything that matches, offer or not, in the chosen section
                if (!it.key().contains(qn)) continue;
                if (!"top".equals(fSec) && !fSec.equals(it.section)) continue;
            } else {
                if (!it.isOffer()) continue;
                if ("top".equals(fSec)) { if (it.discount() < min) continue; }
                else if (!fSec.equals(it.section)) continue;
            }
            shown.add(it);
        }
        if (fSort == 1) shown.sort(Comparator.comparingDouble(Item::unitPrice));
        else shown.sort(Comparator.<Item>comparingDouble(MainActivity::score).reversed());
        int cap = qn.isEmpty() && "top".equals(fSec) ? 30 : 200;

        TextView count = tv(this, shown.isEmpty() ? "ما فيه شي هنا" :
                shown.size() + (qn.isEmpty() ? " عرض" : " منتج") + (shown.size() > cap ? " (أول " + cap + ")" : ""), 12, MUTED, false);
        count.setPadding(dp(this, 8), dp(this, 6), dp(this, 8), dp(this, 2));
        results.addView(count);
        for (int i = 0; i < Math.min(cap, shown.size()); i++) results.addView(productCard(shown.get(i)));
    }

    private View pill(String text, int bg, int fg) {
        TextView t = tv(this, text, 11, fg, true);
        t.setBackground(round(this, bg, 10));
        t.setPadding(dp(this, 8), dp(this, 2), dp(this, 8), dp(this, 2));
        return t;
    }

    private LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(this, 5), 0);
        return lp;
    }

    private CharSequence priceText(Item it, float size) {
        SpannableStringBuilder t = new SpannableStringBuilder();
        t.append(Item.money(it.price));
        t.setSpan(new StyleSpan(Typeface.BOLD), 0, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setSpan(new RelativeSizeSpan(size), 0, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setSpan(new ForegroundColorSpan(it.isOffer() ? RED : INK), 0, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.append(" ر.س");
        if (it.old > it.price) {
            t.append("   ");
            int o = t.length();
            t.append(Item.money(it.old));
            t.setSpan(new StrikethroughSpan(), o, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setSpan(new ForegroundColorSpan(MUTED), o, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return t;
    }

    private View productCard(Item it) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setBackground(round(this, WHITE, 14));
        c.setPadding(dp(this, 12), dp(this, 10), dp(this, 10), dp(this, 10));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.setMargins(dp(this, 4), dp(this, 4), dp(this, 4), dp(this, 4));
        c.setLayoutParams(cp);

        // colour strip of the shop
        View strip = new View(this);
        strip.setBackground(round(this, Prefs.appColor(it.app), 3));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(this, 4), -1);
        sp.setMargins(0, 0, dp(this, 10), 0);
        c.addView(strip, sp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(pill(Prefs.appName(it.app), Prefs.appColor(it.app), WHITE), gap());
        int d = (int) Math.round(it.discount());
        if (d > 0) top.addView(pill("−" + d + "%", OK, WHITE), gap());
        if (it.premium) top.addView(pill("👑 بريميوم", 0xFFF3E9FF, 0xFF5B2BB5), gap());
        if (it.tag.startsWith("🔥") || it.low7) top.addView(pill("🔥 أرخص سعر", PEACH, ORANGE), gap());
        else if (it.tag.startsWith("⚠")) top.addView(pill("⚠ خصم وهمي؟", RED_BG, RED), gap());
        body.addView(top);

        TextView name = tv(this, it.name, 15, INK, true);
        name.setPadding(0, dp(this, 6), 0, dp(this, 2));
        body.addView(name);
        TextView price = tv(this, "", 14, INK, false);
        price.setText(priceText(it, 1.3f));
        body.addView(price);

        StringBuilder sub = new StringBuilder();
        String pu = it.perUnit();
        if (!pu.isEmpty()) sub.append("⚖ ").append(pu).append("   ");
        if (it.hasDeal()) sub.append("🏷 اشتري ").append(it.dealCount).append(" بـ ").append(Item.money(it.dealPrice))
                .append(" (الحبة ").append(Item.money(it.best())).append(")");
        if (sub.length() > 0) body.addView(tv(this, sub.toString().trim(), 12, MUTED, false));
        if (!it.tag.isEmpty() && !it.tag.startsWith("🔥 أقل سعر من أسبوع"))
            body.addView(tv(this, it.tag, 12, it.tag.startsWith("⚠") ? RED : MUTED, false));

        Match.Pair p = pairOf.get(it);
        if (p != null) {
            Item other = p.a == it ? p.b : p.a;
            String txt;
            int col, bg;
            if (other.best() < it.best() - 0.005) {
                txt = "↔ في " + Prefs.appName(other.app) + " أرخص: " + Item.money(other.best()) + " ر.س (توفر " + Item.money(it.best() - other.best()) + ")";
                col = RED; bg = RED_BG;
            } else if (other.best() > it.best() + 0.005) {
                txt = "✓ أرخص من " + Prefs.appName(other.app) + " (هناك " + Item.money(other.best()) + ")";
                col = OK; bg = GREEN_BG;
            } else {
                txt = "＝ نفس السعر في " + Prefs.appName(other.app);
                col = MUTED; bg = BG;
            }
            TextView ct = tv(this, txt, 12, col, true);
            ct.setBackground(round(this, bg, 8));
            ct.setPadding(dp(this, 8), dp(this, 4), dp(this, 8), dp(this, 4));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, dp(this, 6), 0, 0);
            body.addView(ct, lp);
        }
        c.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(pickButton(it));
        return c;
    }

    /** ＋ / ✓ : put it in (or take it out of) the basket. */
    private View pickButton(Item it) {
        TextView b = tv(this, "", 20, WHITE, true);
        b.setGravity(Gravity.CENTER);
        Runnable paint = () -> {
            boolean on = Prefs.picks(this).contains(it.id());
            b.setText(on ? "✓" : "＋");
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(on ? OK : WHITE);
            g.setStroke(dp(this, 2), on ? OK : TEAL);
            b.setBackground(g);
            b.setTextColor(on ? WHITE : TEAL);
        };
        paint.run();
        b.setOnClickListener(v -> {
            boolean on = !Prefs.picks(this).contains(it.id());
            Prefs.setPick(this, it.id(), on);
            paint.run();
            basketTabText();
        });
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER);
        box.addView(b, new LinearLayout.LayoutParams(dp(this, 38), dp(this, 38)));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 46), -1));
        return box;
    }

    // ------------------------------------------------------------------ compare

    private void renderCompare() {
        boolean[] has = new boolean[Prefs.APPS.length];
        for (Item it : all) has[Prefs.appIndex(it.app)] = true;
        if (!has[0] || !has[1]) {
            LinearLayout c = card(this);
            c.addView(tv(this, "أحتاج أسعار التطبيقين", 16, INK, true));
            c.addView(tv(this, "اضغط «⚡ قارن الحين» فوق: يدور في نينجا وبعدها كيتا، وبعدها أطابق المنتجات بينهم.", 13, MUTED, false));
            list.addView(c);
            return;
        }
        int nCheap = 0, kCheap = 0;
        List<Match.Pair> ps = new ArrayList<>();
        for (Match.Pair p : pairs) {
            if (!usable(p.a) || !usable(p.b)) continue;
            ps.add(p);
            if (p.a.best() < p.b.best() - 0.005) nCheap++;
            else if (p.b.best() < p.a.best() - 0.005) kCheap++;
        }
        ps.sort((x, y) -> Double.compare(y.saving(), x.saving()));

        LinearLayout s = card(this);
        s.addView(tv(this, "⚖️ لقيت " + ps.size() + " منتج موجود في التطبيقين", 16, INK, true));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(this, 8), 0, dp(this, 6));
        row.addView(scoreBox("نينجا أرخص في", nCheap, Prefs.appColor("ninja")), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(this, 8), 0, 0, 0);
        row.addView(scoreBox("كيتا أرخص في", kCheap, Prefs.appColor("keeta")), lp);
        s.addView(row);
        s.addView(tv(this, "مرتبة من الأكثر توفير. أطابق بالاسم والحجم، فتأكد من الاسم قبل ما تشتري. اضغط على السعر يدخل سلتك.", 12, MUTED, false));
        list.addView(s);

        for (Match.Pair p : ps) list.addView(pairCard(p));
    }

    private View scoreBox(String label, int n, int color) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(this, color, 12));
        b.setPadding(0, dp(this, 8), 0, dp(this, 8));
        TextView t = tv(this, label, 12, WHITE, false);
        t.setGravity(Gravity.CENTER);
        b.addView(t);
        TextView v = tv(this, n + " منتج", 20, WHITE, true);
        v.setGravity(Gravity.CENTER);
        b.addView(v);
        return b;
    }

    private View pairCard(Match.Pair p) {
        LinearLayout c = card(this);
        c.setPadding(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 12));
        c.addView(tv(this, p.a.name, 14, INK, true));
        if (!Item.norm(p.a.name).equals(Item.norm(p.b.name))) c.addView(tv(this, "في كيتا: " + p.b.name, 11, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(this, 8), 0, 0);
        Item cheap = p.cheaper();
        boolean same = p.saving() < 0.005;
        for (Item it : new Item[]{p.a, p.b}) {
            boolean win = !same && it == cheap;
            boolean picked = Prefs.picks(this).contains(it.id());
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(this, 10), dp(this, 8), dp(this, 10), dp(this, 8));
            GradientDrawable g = round(this, win ? GREEN_BG : BG, 12);
            g.setStroke(dp(this, win ? 2 : 1), win ? OK : LINE);
            box.setBackground(g);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.addView(pill(Prefs.appName(it.app), Prefs.appColor(it.app), WHITE), gap());
            if (win) head.addView(pill("الأرخص", OK, WHITE), gap());
            if (picked) head.addView(pill("✓ بسلتك", TEAL, WHITE), gap());
            box.addView(head);
            TextView pr = tv(this, "", 13, INK, false);
            pr.setText(priceText(it, 1.25f));
            pr.setPadding(0, dp(this, 4), 0, 0);
            box.addView(pr);
            if (it.hasDeal()) box.addView(tv(this, "🏷 " + it.dealCount + " بـ " + Item.money(it.dealPrice), 11, MUTED, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (it == p.b) lp.setMargins(dp(this, 8), 0, 0, 0);
            box.setOnClickListener(v -> {
                boolean on = !Prefs.picks(this).contains(it.id());
                Prefs.setPick(this, it.id(), on);
                toast(on ? "انضاف لسلتك" : "انشال من سلتك");
                render();
            });
            row.addView(box, lp);
        }
        c.addView(row);
        TextView t = tv(this, same ? "＝ نفس السعر" : "توفر " + Item.money(p.saving()) + " ر.س (" + Math.round(p.savingPct()) + "%) لو أخذته من " + Prefs.appName(cheap.app),
                12, same ? MUTED : OK, !same);
        t.setPadding(0, dp(this, 6), 0, 0);
        c.addView(t);
        return c;
    }

    // ------------------------------------------------------------------ basket

    private void renderBasket() {
        Set<String> picks = Prefs.picks(this);
        Map<String, Item> byId = new HashMap<>();
        for (Item it : all) byId.put(it.id(), it);
        // each pick goes to the shop where it's cheaper
        Map<String, List<Item>> carts = new LinkedHashMap<>();
        for (String a : Prefs.APPS) carts.put(a, new ArrayList<>());
        List<String> gone = new ArrayList<>();
        Set<Item> taken = new java.util.HashSet<>();
        for (String id : picks) {
            Item it = byId.get(id);
            if (it == null) { gone.add(id); continue; }
            Match.Pair p = pairOf.get(it);
            Item best = p != null && usable(p.cheaper()) ? p.cheaper() : it;
            if (!taken.add(best)) continue;
            carts.get(best.app).add(best);
        }

        LinearLayout head = card(this);
        head.addView(tv(this, "🛒 سلتي المقترحة", 17, INK, true));
        if (picks.isEmpty()) {
            head.addView(tv(this, "اضغط ＋ جنب أي منتج في «العروض»، أو اضغط السعر في «مقارنة»، وأنا أوزعها على التطبيقين: كل منتج من المكان الأرخص.", 13, MUTED, false));
            list.addView(head);
            return;
        }
        head.addView(tv(this, "كل منتج حطيته في التطبيق اللي هو فيه أرخص. التوصيل مجاني من " + Prefs.freeFrom(this) + " ر.س.", 13, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(this, "📤 شارك السلة", TEAL, WHITE, v -> shareBasket(carts)), new LinearLayout.LayoutParams(0, dp(this, 40), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
        lp.setMargins(dp(this, 8), 0, 0, 0);
        row.addView(button(this, "🗑 فضّي السلة", PALE, INK, v -> { Prefs.clearPicks(this); render(); }), lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 10), 0, 0);
        head.addView(row, rp);
        list.addView(head);

        int free = Prefs.freeFrom(this);
        double saved = 0;
        for (Map.Entry<String, List<Item>> e : carts.entrySet()) {
            List<Item> items = e.getValue();
            if (items.isEmpty()) continue;
            double total = 0;
            for (Item it : items) {
                total += it.price;
                Match.Pair p = pairOf.get(it);
                if (p != null) saved += p.saving();
            }
            LinearLayout c = card(this);
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(pill(Prefs.appName(e.getKey()), Prefs.appColor(e.getKey()), WHITE), gap());
            top.addView(tv(this, items.size() + " منتج  ·  " + Item.money(total) + " ر.س", 16, INK, true));
            c.addView(top);

            // progress to free delivery
            float f = free <= 0 ? 1f : (float) Math.min(1.0, total / free);
            LinearLayout track = new LinearLayout(this);
            track.setBackground(round(this, LINE, 6));
            View fill = new View(this);
            fill.setBackground(round(this, f >= 1f ? OK : ORANGE, 6));
            track.addView(fill, new LinearLayout.LayoutParams(0, dp(this, 8), Math.max(0.001f, f)));
            track.addView(new View(this), new LinearLayout.LayoutParams(0, dp(this, 8), Math.max(0.001f, 1f - f)));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(this, 8));
            tp.setMargins(0, dp(this, 8), 0, dp(this, 4));
            c.addView(track, tp);
            c.addView(tv(this, total >= free ? "✅ التوصيل مجاني" : "باقي " + Item.money(free - total) + " ر.س عشان يصير التوصيل مجاني",
                    12, total >= free ? OK : ORANGE, true));

            for (Item it : items) {
                LinearLayout line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setPadding(0, dp(this, 8), 0, 0);
                line.addView(tv(this, it.name, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
                line.addView(tv(this, Item.money(it.price), 13, it.isOffer() ? RED : INK, true));
                TextView x = tv(this, "   ✕", 14, MUTED, true);
                x.setOnClickListener(v -> {
                    Prefs.setPick(this, it.id(), false);
                    Match.Pair p = pairOf.get(it);
                    if (p != null) { Prefs.setPick(this, p.a.id(), false); Prefs.setPick(this, p.b.id(), false); }
                    render();
                });
                line.addView(x);
                c.addView(line);
            }
            list.addView(c);
        }
        if (saved > 0.005) {
            LinearLayout c = card(this);
            c.setBackground(round(this, GREEN_BG, 16));
            c.addView(tv(this, "💰 وفّرت " + Item.money(saved) + " ر.س لأنك أخذت كل منتج من المكان الأرخص", 14, OK, true));
            list.addView(c);
        }
        if (!gone.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, gone.size() + " منتج اخترته قبل ما لقيته في آخر بحث (يمكن خلص العرض).", 12, MUTED, false));
            c.addView(button(this, "شيلها", PALE, INK, v -> { for (String id : gone) Prefs.setPick(this, id, false); render(); }), full(this, 36, 6));
            list.addView(c);
        }
    }

    private void shareBasket(Map<String, List<Item>> carts) {
        StringBuilder b = new StringBuilder("🛒 سلتي\n");
        for (Map.Entry<String, List<Item>> e : carts.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            double total = 0;
            b.append("\n").append(Prefs.appName(e.getKey())).append(":\n");
            for (Item it : e.getValue()) {
                b.append("• ").append(it.name).append(" — ").append(Item.money(it.price)).append(" ر.س\n");
                total += it.price;
            }
            b.append("المجموع: ").append(Item.money(total)).append(" ر.س\n");
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, b.toString().trim());
        startActivity(Intent.createChooser(i, "شارك السلة"));
    }

    // ------------------------------------------------------------------ settings

    private void renderSettings() {
        LinearLayout a = card(this);
        a.addView(tv(this, "🏪 التطبيقات", 17, INK, true));
        a.addView(tv(this, "«قارن الحين» يدور فيها وحدة ورا الثانية.", 13, MUTED, false));
        for (String app : Prefs.APPS) {
            CheckBox cb = new CheckBox(this);
            cb.setText(Prefs.appName(app) + ("keeta".equals(app) ? " (كيمارت)" : " (مقاضي)"));
            cb.setTextSize(15);
            cb.setChecked(Prefs.appOn(this, app));
            cb.setOnCheckedChangeListener((v, ch) -> Prefs.setAppOn(this, app, ch));
            a.addView(cb);
        }
        list.addView(a);

        LinearLayout c = card(this);
        c.addView(tv(this, "🔎 وش يدور", 17, INK, true));
        c.addView(tv(this, "كل قسم له كلمات يبحث عنها (افصل بينها بفاصلة). اللي تطفيه ما يبحث فيه.", 13, MUTED, false));
        for (int i = 0; i < Prefs.SECTIONS.length; i++) {
            final int k = i;
            CheckBox cb = new CheckBox(this);
            cb.setText(Prefs.SECTION_NAMES[i]);
            cb.setTextSize(15);
            cb.setTypeface(Typeface.DEFAULT_BOLD);
            cb.setChecked(Prefs.sectionOn(this, Prefs.SECTIONS[i]));
            cb.setOnCheckedChangeListener((v, ch) -> Prefs.setSectionOn(this, Prefs.SECTIONS[k], ch));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.setMargins(0, dp(this, 10), 0, 0);
            c.addView(cb, cp);
            EditText e = input(this, Prefs.wordsText(this, i), "كلمات البحث", false);
            e.setSingleLine(false);
            e.addTextChangedListener(new Saver(s -> Prefs.setWords(this, k, s)));
            c.addView(e);
        }
        c.addView(button(this, "رجّع الكلمات الأصلية", PALE, INK, v -> {
            for (int i = 0; i < Prefs.SECTIONS.length; i++) Prefs.setWords(this, i, Prefs.SECTION_WORDS[i]);
            render();
        }), full(this, 40, 12));
        list.addView(c);

        LinearLayout o = card(this);
        o.addView(tv(this, "⚙️ خيارات", 17, INK, true));
        o.addView(number("كم مرة ينزل في نتائج كل كلمة (أكثر = أبطأ ويشوف أكثر)", Prefs.pages(this), n -> Prefs.setPages(this, n)));
        o.addView(number("أقل خصم يدخل «الأقوى» (%)", Prefs.minDiscount(this), n -> Prefs.setMinDiscount(this, n)));
        o.addView(number("التوصيل مجاني من (ر.س)", Prefs.freeFrom(this), n -> Prefs.setFreeFrom(this, n)));
        CheckBox pr = new CheckBox(this);
        pr.setText("أنا مشترك بريميوم في نينجا (أحسب أسعار بريميوم)");
        pr.setChecked(Prefs.premium(this));
        pr.setOnCheckedChangeListener((v, ch) -> Prefs.setPremium(this, ch));
        o.addView(pr);
        list.addView(o);
    }

    private View number(String label, int value, java.util.function.IntConsumer save) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(this, 8), 0, dp(this, 4));
        r.addView(tv(this, label, 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText e = input(this, String.valueOf(value), "", false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setGravity(Gravity.CENTER);
        e.addTextChangedListener(new Saver(s -> { try { save.accept(Integer.parseInt(s.trim())); } catch (Exception ignored) {} }));
        r.addView(e, new LinearLayout.LayoutParams(dp(this, 70), -2));
        return r;
    }

    private static final class Saver implements TextWatcher {
        private final java.util.function.Consumer<String> f;
        Saver(java.util.function.Consumer<String> f) { this.f = f; }
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void afterTextChanged(Editable s) { f.accept(s.toString()); }
    }

    // ------------------------------------------------------------------ log

    private void renderLog() {
        LinearLayout c = card(this);
        c.addView(tv(this, "🧾 السجل", 17, INK, true));
        c.addView(tv(this, "إذا ما ضبط شي، انسخ السجل وأرسله لي عشان أصلحه.", 13, MUTED, false));
        String log = Journal.read(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(this, "📋 انسخ السجل", TEAL, WHITE, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("log", log));
            toast("نسخته");
        }), new LinearLayout.LayoutParams(0, dp(this, 42), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
        lp.setMargins(dp(this, 8), 0, 0, 0);
        row.addView(button(this, "🗑 امسحه", PALE, INK, v -> { Journal.clear(this); render(); }), lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 8), 0, dp(this, 8));
        c.addView(row, rp);
        String tail = log.length() > 20000 ? "…" + log.substring(log.length() - 20000) : log;
        TextView t = tv(this, tail.isEmpty() ? "فاضي" : tail, 11, INK, false);
        t.setTextIsSelectable(true);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        c.addView(t);
        list.addView(c);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
