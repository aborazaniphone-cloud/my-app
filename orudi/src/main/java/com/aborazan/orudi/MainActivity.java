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
import android.view.ViewGroup;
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
    private static final String UPDATE_URL = "https://github.com/aborazaniphone-cloud/my-app/releases/latest/download/Orudi.apk";
    private static final int BG = 0xFFF3F5F7, LINE = 0xFFE3E8EC, GREEN_BG = 0xFFE3F5EA, RED_BG = 0xFFFDE8E4;

    private LinearLayout host, list, results;
    /** Each tab's page, kept while nothing it shows has changed: going back to a tab is instant. */
    private final View[] pages = new View[5];
    private final String[] pageKeys = new String[5];
    /** Heavy work (sorting, best fits, splitting the basket) happens here, never on the screen's thread. */
    private final java.util.concurrent.ExecutorService bg = java.util.concurrent.Executors.newSingleThreadExecutor();
    private TextView times;
    private int tab = 0; // 0 offers, 1 compare, 2 basket, 3 settings, 4 log
    private final List<TextView> tabs = new ArrayList<>();

    // offers filters
    private String fApp = "all", fSec = "mine", fQuery = "";
    private int fSort = 0; // 0 biggest discount, 1 cheapest per kilo

    // data of the last report, kept in memory until the report changes (opening a tab is then instant)
    private static long cStamp = -2;
    private static List<Item> cAll = new ArrayList<>();
    private static List<Match.Pair> cPairs = new ArrayList<>();
    private static final Map<Item, Match.Pair> cPairOf = new HashMap<>();
    private static String cTimes = "";
    private List<Item> all = cAll;
    private List<Match.Pair> pairs = cPairs;
    private Map<Item, Match.Pair> pairOf = cPairOf;
    private boolean loading;
    /** Adds whatever is still typed in «وش تبغى؟» (so pressing 🔍 without ↵ doesn't lose it). */
    private Runnable flushMine;

    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingSearch;
    private static final int PAGE = 15;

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

        // version + update (the repository is private: the browser, signed in to GitHub, downloads it)
        LinearLayout ver = new LinearLayout(this);
        ver.setOrientation(LinearLayout.HORIZONTAL);
        ver.setGravity(Gravity.CENTER_VERTICAL);
        String vn = "?";
        try { vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
        ver.addView(tv(this, "نسخة " + vn, 12, MINT, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView upd = tv(this, "⬇️ حدّث", 13, TEAL, true);
        upd.setBackground(round(this, MINT, 14));
        upd.setPadding(dp(this, 12), dp(this, 4), dp(this, 12), dp(this, 4));
        upd.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(UPDATE_URL)));
                toast("ينزل التحديث… اضغط الملف لما يخلص وثبّته");
            } catch (Exception e) { toast("ما قدرت أفتح المتصفح"); }
        });
        ver.addView(upd);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1, -2);
        vp.setMargins(0, dp(this, 4), 0, 0);
        header.addView(ver, vp);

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
        host = new LinearLayout(this);
        host.setOrientation(LinearLayout.VERTICAL);
        list = column(this);
        host.addView(list);
        sv.addView(host);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!shared(getIntent())) render();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        tab = 0;
        if (!shared(i)) render();
    }

    /** A message shared from WhatsApp (or anywhere): its lines become the list. */
    private boolean shared(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return false;
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        i.setAction(null);
        if (t == null || t.toString().trim().isEmpty()) return false;
        addFromMessage(t.toString());
        return true;
    }

    /** Reads the report (and the saved comparison) in the background; the screen shows ⏳ meanwhile. */
    private boolean ensureLoaded() {
        long st = Store.reportStamp(this);
        if (st == cStamp) {
            all = cAll; pairs = cPairs; pairOf = cPairOf;
            times.setText(cTimes);
            return true;
        }
        if (loading) return false;
        loading = true;
        new Thread(() -> {
            List<Item> a = Store.load(this);
            List<Match.Pair> p = Store.pairs(this, a);
            StringBuilder t = new StringBuilder("آخر بحث:  ");
            for (int i = 0; i < Prefs.APPS.length; i++) {
                String tm = Store.time(this, Prefs.APPS[i]);
                if (i > 0) t.append("   ·   ");
                t.append(Prefs.APP_NAMES[i]).append(" ").append(tm.isEmpty() ? "—" : pretty(tm));
            }
            Cart.migrate(this, a);
            ui.post(() -> {
                cAll = a;
                cPairs = p;
                cPairOf.clear();
                for (Match.Pair x : p) { cPairOf.put(x.a, x); cPairOf.put(x.b, x); }
                cTimes = t.toString();
                cStamp = st;
                loading = false;
                render();
            });
        }, "orudi-load").start();
        return false;
    }

    /** "2026-11-20 12:30" → "20/11 12:30" */
    private static String pretty(String tm) {
        String[] p = tm.split(" ");
        return p.length == 2 ? Store.shortDay(p[0]) + " " + p[1] : tm;
    }

    private void basketTabText() {
        int n = Cart.count(this);
        tabs.get(2).setText("🛒 سلتي" + (n == 0 ? "" : " (" + n + ")"));
    }

    private void render() {
        for (int i = 0; i < tabs.size(); i++) {
            TextView t = tabs.get(i);
            t.setBackground(round(this, i == tab ? TEAL : WHITE, 10));
            t.setTextColor(i == tab ? WHITE : INK);
        }
        basketTabText();
        if (tab < 3 && !ensureLoaded()) {
            LinearLayout page = column(this);
            page.addView(waiting("⏳ يجهّز التقرير…"));
            show(page);
            return;
        }
        String key = pageKey();
        if (tab < 3 && pages[tab] != null && key.equals(pageKeys[tab])) { show(pages[tab]); return; }
        LinearLayout page = column(this);
        list = page;
        if (!Bot.on() && tab < 3) list.addView(bubbleOff());
        if (tab == 0) renderOffers();
        else if (tab == 1) renderCompare();
        else if (tab == 2) renderBasket();
        else if (tab == 3) renderSettings();
        else renderLog();
        if (tab < 3) { pages[tab] = page; pageKeys[tab] = key; }
        show(page);
    }

    private void show(View page) {
        if (page.getParent() instanceof android.view.ViewGroup && page.getParent() != host) ((android.view.ViewGroup) page.getParent()).removeView(page);
        host.removeAllViews();
        host.addView(page);
    }

    /** Everything a tab's page depends on: if this is unchanged, the kept page is still right. */
    private String pageKey() {
        return cStamp + "|" + Prefs.p(this).getString("cart", "") + "|" + fApp + fSec + fSort + "|" + fQuery + "|"
                + String.join("\n", Prefs.mine(this)) + "|" + Prefs.premium(this) + Prefs.minDiscount(this)
                + "|" + Prefs.minOrder(this, "ninja") + "/" + Prefs.minOrder(this, "keeta") + "|" + Bot.on();
    }

    private View waiting(String text) {
        LinearLayout c = card(this);
        TextView t = tv(this, text, 15, MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(this, 18), 0, dp(this, 18));
        c.addView(t);
        return c;
    }

    private int asyncSeq;

    /** Shows ⏳ in slot, works in the background, then fills slot (unless something newer took its place). */
    private <T> void later(LinearLayout slot, java.util.concurrent.Callable<T> work, java.util.function.Consumer<T> fill) {
        slot.removeAllViews();
        slot.addView(waiting("⏳ لحظة…"));
        final int seq = ++asyncSeq;
        slot.setTag(seq);
        bg.submit(() -> {
            T result;
            try { result = work.call(); } catch (Exception e) { result = null; }
            final T r = result;
            ui.post(() -> {
                if (!Integer.valueOf(seq).equals(slot.getTag())) return; // a newer request replaced this one
                slot.removeAllViews();
                if (r != null) fill.accept(r);
                else slot.addView(tv(this, "صار خطأ وأنا أجهّز هذا", 13, RED, false));
            });
        });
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
        if (flushMine != null) flushMine.run();
        if (!Bot.on()) { toast("شغّل الفقاعة أول"); return; }
        List<String> q = new ArrayList<>();
        if (app != null) q.add(app);
        else for (String a : Prefs.APPS) if (Prefs.appOn(this, a)) q.add(a);
        if (q.isEmpty()) { toast("ما فيه تطبيق مختار، شوف الإعدادات"); return; }
        if (Prefs.mine(this).isEmpty() && !anySection()) { toast("اكتب وش تبغى في «وش تبغى؟» أول"); tab = 0; render(); return; }
        if (app == null) {
            // a new comparison wipes the old one completely
            Store.clearReport(this);
            cStamp = -2;
        }
        Prefs.setQueue(this, q);
        if (!Launch.open(this, q.get(0))) {
            Prefs.setQueue(this, new ArrayList<>());
            toast("ما لقيت تطبيق " + Prefs.appName(q.get(0)) + " في الجوال");
        } else {
            toast(q.size() > 1 ? "يدور في " + Prefs.appName(q.get(0)) + " وبعدها " + Prefs.appName(q.get(1)) : "يدور في " + Prefs.appName(q.get(0)));
        }
    }

    /** "Are you sure?" with an option to forget the price history too. */
    private void askWipe() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        box.addView(tv(this, "ينمسح التقرير والمقارنة من التطبيقين. سلاتك وكلماتك تبقى.", 14, INK, false));
        CheckBox hist = new CheckBox(this);
        hist.setText("وامسح سجل الأسعار بعد (يبدأ كشف الخصم الوهمي من الصفر)");
        hist.setChecked(false);
        box.addView(hist);
        new android.app.AlertDialog.Builder(this)
                .setTitle("متأكد؟")
                .setView(box)
                .setPositiveButton("امسح", (d, x) -> {
                    Store.clearReport(this);
                    if (hist.isChecked()) Store.clearHistory(this);
                    cStamp = -2;
                    toast(hist.isChecked() ? "انمسح كل شي" : "انمسحت التقارير");
                    render();
                })
                .setNegativeButton("لا", null)
                .show();
    }

    /** His wife's message from the clipboard → one bubble per thing. */
    private void pasteMessage() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        CharSequence t = null;
        try {
            if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        } catch (Exception ignored) {}
        if (t == null || t.toString().trim().isEmpty()) { toast("انسخ الرسالة أول (ضغطة مطوّلة عليها ← نسخ)"); return; }
        addFromMessage(t.toString());
    }

    private void addFromMessage(String msg) {
        List<String> now = Prefs.mine(this);
        int added = 0;
        for (String w : Want.split(msg)) if (!now.contains(w)) { now.add(w); added++; }
        Prefs.setMine(this, now);
        tab = 0;
        fSec = Prefs.MINE;
        toast(added == 0 ? "ما لقيت أغراض جديدة في الرسالة" : "أضفت " + added + " غرض، راجعها واضغط «🔍 دوّر»");
        render();
    }

    /** For every thing on his list: the best-fitting cheapest product, into its shop's basket. */
    private void addCheapest() {
        int ok = 0;
        List<String> none = new ArrayList<>();
        for (String raw : Prefs.mine(this)) {
            Want w = Want.parse(raw);
            Item it = Planner.bestFor(w, all, Prefs.premium(this));
            if (it == null) { none.add(raw); continue; }
            Cart.add(this, it, Math.max(w.qty, Cart.qty(this, it.id())));
            ok++;
        }
        toast("أضفت " + ok + (none.isEmpty() ? "" : "، ما لقيت: " + String.join("، ", none)));
        tab = 2;
        render();
    }

    private boolean anySection() {
        for (String k : Prefs.SECTIONS) if (Prefs.sectionOn(this, k)) return true;
        return false;
    }

    // ------------------------------------------------------------------ word bubbles

    /**
     * Words as bubbles: type one (it can be several words, "كيت كات") and press ↵ or ＋;
     * ✕ on a bubble removes it. No commas needed.
     */
    private View chipEditor(List<String> start, String hint, java.util.function.Consumer<List<String>> save) {
        List<String> words = new ArrayList<>(start);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Flow flow = new Flow(this, dp(this, 6));
        flow.setPadding(0, dp(this, 6), 0, dp(this, 6));
        EditText in = input(this, "", hint, false);
        in.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        in.setInputType(InputType.TYPE_CLASS_TEXT);
        Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            flow.removeAllViews();
            for (String w : words) {
                TextView chip = tv(this, w + "  ✕", 14, TEAL, true);
                GradientDrawable g = round(this, 0xFFE6F4F1, 16);
                g.setStroke(dp(this, 1), TEAL2);
                chip.setBackground(g);
                chip.setPadding(dp(this, 12), dp(this, 6), dp(this, 12), dp(this, 6));
                chip.setOnClickListener(v -> { words.remove(w); save.accept(new ArrayList<>(words)); paint[0].run(); });
                flow.addView(chip, new ViewGroup.LayoutParams(-2, -2));
            }
            flow.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        };
        Runnable add = () -> {
            boolean changed = false;
            for (String w : Prefs.split(in.getText().toString())) {
                if (!words.contains(w)) { words.add(w); changed = true; }
            }
            in.setText("");
            if (changed) { save.accept(new ArrayList<>(words)); paint[0].run(); }
        };
        in.setOnEditorActionListener((v, id, ev) -> { add.run(); return true; });
        if (hint.startsWith("اكتب منتج")) flushMine = add;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(in, new LinearLayout.LayoutParams(0, -2, 1));
        Button plus = button(this, "＋", TEAL, WHITE, v -> add.run());
        plus.setTextSize(20);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(this, 48), dp(this, 46));
        pp.setMargins(dp(this, 8), 0, 0, 0);
        row.addView(plus, pp);
        box.addView(row);
        box.addView(flow, new LinearLayout.LayoutParams(-1, -2));
        paint[0].run();
        return box;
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
        LinearLayout want = card(this);
        want.addView(tv(this, "🔎 وش تبغى؟", 17, INK, true));
        want.addView(tv(this, "اكتب الشي واضغط ↵ أو ＋، مثل: شوكولاتة، كيت كات، كندر.", 12, MUTED, false));
        want.addView(chipEditor(Prefs.mine(this), "اكتب منتج…", ws -> Prefs.setMine(this, ws)));
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.addView(button(this, "📋 الصق رسالة", PALE, INK, v -> pasteMessage()), new LinearLayout.LayoutParams(0, dp(this, 40), 1));
        LinearLayout.LayoutParams tp2 = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
        tp2.setMargins(dp(this, 8), 0, 0, 0);
        tools.addView(button(this, "🗑 امسح القائمة", PALE, INK, v -> { Prefs.setMine(this, new ArrayList<>()); render(); }), tp2);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.setMargins(0, dp(this, 6), 0, 0);
        want.addView(tools, tlp);
        want.addView(button(this, "🔍 دوّر عليها في نينجا وكيتا", ORANGE, WHITE, v -> start(null)), full(this, 46, 6));
        boolean hasMineItems = false;
        for (Item it : all) if (Prefs.MINE.equals(it.section)) { hasMineItems = true; break; }
        if (hasMineItems && !Prefs.mine(this).isEmpty())
            want.addView(button(this, "🛒 أضف الأرخص لكل غرض للسلة", OK, WHITE, v -> addCheapest()), full(this, 46, 6));
        list.addView(want);

        if (!all.isEmpty()) {
            Button wipe = button(this, "🗑 امسح كل التقارير السابقة", WHITE, RED, v -> askWipe());
            GradientDrawable g = round(this, WHITE, 12);
            g.setStroke(dp(this, 1), RED);
            wipe.setBackground(g);
            LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, dp(this, 42));
            wp.setMargins(dp(this, 4), dp(this, 2), dp(this, 4), dp(this, 6));
            list.addView(wipe, wp);
        }

        if (all.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, "ما فيه تقرير للحين", 16, INK, true));
            c.addView(tv(this, "اكتب وش تبغى فوق واضغط «🔍 دوّر عليها»: يدور في نينجا وبعدها كيتا، ويطلع لك النتايج هنا.", 13, MUTED, false));
            list.addView(c);
            return;
        }
        EditText q = input(this, fQuery, "فلتر التقرير… (اكتب جزء من الاسم)", false);
        q.setBackground(round(this, WHITE, 12));
        q.addTextChangedListener(new Saver(s -> {
            fQuery = s.trim();
            if (pendingSearch != null) ui.removeCallbacks(pendingSearch);
            pendingSearch = this::refreshOffers;
            ui.postDelayed(pendingSearch, 350);
        }));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(-1, -2);
        qp.setMargins(dp(this, 4), 0, dp(this, 4), dp(this, 6));
        list.addView(q, qp);

        List<String[]> apps = new ArrayList<>();
        apps.add(new String[]{"all", "الكل"});
        for (int i = 0; i < Prefs.APPS.length; i++) apps.add(new String[]{Prefs.APPS[i], Prefs.APP_NAMES[i]});
        list.addView(chips(apps, () -> fApp, v -> fApp = v));

        List<String[]> secs = new ArrayList<>();
        boolean hasMine = false;
        for (Item it : all) if (Prefs.MINE.equals(it.section)) { hasMine = true; break; }
        if (hasMine) secs.add(new String[]{Prefs.MINE, "🔎 بحثي"});
        else if (Prefs.MINE.equals(fSec)) fSec = "top";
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
        if (Prefs.MINE.equals(fSec) && fQuery.isEmpty()) { renderMine(); return; }
        final String qn = Item.norm(fQuery), app = fApp, sec = fSec;
        final int sort = fSort, min = Prefs.minDiscount(this);
        final boolean prem = Prefs.premium(this);
        final List<Item> source = all;
        final LinearLayout target = results;
        later(target, () -> {
            List<Item> shown = new ArrayList<>();
            for (Item it : source) {
                if (it.out || (!prem && it.premium)) continue;
                if (!"all".equals(app) && !app.equals(it.app)) continue;
                if (!qn.isEmpty()) {
                    // searching: everything that matches, offer or not, in the chosen section
                    if (!it.key().contains(qn)) continue;
                    if (!"top".equals(sec) && !sec.equals(it.section)) continue;
                } else if (Prefs.MINE.equals(sec)) {
                    if (!Prefs.MINE.equals(it.section)) continue;
                } else {
                    if (!it.isOffer()) continue;
                    if ("top".equals(sec)) { if (it.discount() < min) continue; }
                    else if (!sec.equals(it.section)) continue;
                }
                shown.add(it);
            }
            if (sort == 1) shown.sort(Comparator.comparingDouble(Item::unitPrice));
            else shown.sort(Comparator.<Item>comparingDouble(MainActivity::score).reversed());
            if (qn.isEmpty() && "top".equals(sec) && shown.size() > 40) shown = new ArrayList<>(shown.subList(0, 40));
            return shown;
        }, rows -> {
            TextView count = tv(this, rows.isEmpty() ? "ما فيه شي هنا" : rows.size() + (qn.isEmpty() ? " عرض" : " منتج"), 12, MUTED, false);
            count.setPadding(dp(this, 8), dp(this, 6), dp(this, 8), dp(this, 2));
            target.addView(count);
            pageInto(target, rows.size(), i -> productCard(rows.get(i)));
        });
    }

    /**
     * «🔎 بحثي» grouped by the things on his list: ⭐ the best fit first, then every full match,
     * then "similar" ones (only the brand) faded, in case the exact thing isn't there.
     */
    private static final class Group {
        String raw;
        Want w;
        Item best;
        List<Item> full = new ArrayList<>(), similar = new ArrayList<>();
    }

    private void renderMine() {
        final List<String> wishes = Prefs.mine(this);
        if (wishes.isEmpty()) { results.removeAllViews(); results.addView(tv(this, "قائمتك فاضية", 13, MUTED, false)); return; }
        final String app = fApp;
        final boolean prem = Prefs.premium(this);
        final List<Item> source = all;
        final LinearLayout target = results;
        later(target, () -> {
            List<Group> gs = new ArrayList<>();
            for (String raw : wishes) {
                Group g = new Group();
                g.raw = raw;
                g.w = Want.parse(raw);
                for (Item it : source) {
                    if (it.out || (!prem && it.premium)) continue;
                    if (!"all".equals(app) && !app.equals(it.app)) continue;
                    double lv = Planner.level(it, g.w);
                    if (lv >= 1) g.full.add(it);
                    else if (lv >= 0.5 && raw.equals(it.word)) g.similar.add(it);
                }
                g.best = Planner.bestFor(g.w, g.full, prem);
                g.full.remove(g.best);
                g.full.sort(Comparator.comparingDouble(Item::best));
                g.similar.sort(Comparator.comparingDouble(Item::best));
                gs.add(g);
            }
            return gs;
        }, gs -> { for (Group g : gs) showGroup(target, g); });
    }

    private void showGroup(LinearLayout results, Group g) {
        Want w = g.w;
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(this, 10), dp(this, 14), dp(this, 10), dp(this, 2));
        head.addView(tv(this, "🧺 " + g.raw, 16, INK, true));
        StringBuilder how = new StringBuilder();
        if (w.size != null) how.append("الحجم ").append(w.sizeText).append("  ");
        else if (w.sizePref > 0) how.append("أكبر حجم  ");
        else if (w.sizePref < 0) how.append("أصغر حجم  ");
        if (w.qty > 1) how.append("الكمية ").append(w.qty).append("  ");
        how.append("لازم: ").append(String.join(" + ", w.important()));
        head.addView(tv(this, how.toString(), 11, MUTED, false));
        results.addView(head);
        if (g.best == null && g.similar.isEmpty()) {
            results.addView(tv(this, "   ما لقيته في التطبيقين", 13, RED, false));
            return;
        }
        if (g.best != null) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            View tag = pill("⭐ الأنسب" + (w.qty > 1 ? "  ×" + w.qty : ""), OK, WHITE);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.setMargins(dp(this, 10), dp(this, 4), dp(this, 10), 0);
            wrap.addView(tag, tp);
            wrap.addView(productCard(g.best));
            results.addView(wrap);
        } else results.addView(tv(this, "   ما فيه تطابق كامل، هذي المشابهة:", 12, ORANGE, true));
        int cap = Math.min(g.full.size(), 5);
        for (int i = 0; i < cap; i++) results.addView(productCard(g.full.get(i)));
        int sim = Math.min(g.similar.size(), 3);
        if (sim > 0) {
            results.addView(tv(this, "   مشابهة (الماركة بس):", 11, MUTED, true));
            for (int i = 0; i < sim; i++) {
                View c = productCard(g.similar.get(i));
                c.setAlpha(0.55f);
                results.addView(c);
            }
        }
    }

    private interface Make { View make(int i); }

    /** Adds the first PAGE views, then a «عرض المزيد» button that adds the next PAGE. */
    private void pageInto(LinearLayout into, int total, Make make) {
        int[] at = {0};
        Runnable[] more = new Runnable[1];
        more[0] = () -> {
            int end = Math.min(total, at[0] + PAGE);
            for (int i = at[0]; i < end; i++) into.addView(make.make(i));
            at[0] = end;
            if (end < total) {
                Button b = button(this, "عرض المزيد (" + (total - end) + ")", WHITE, TEAL, null);
                b.setOnClickListener(v -> { into.removeView(v); more[0].run(); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(this, 44));
                lp.setMargins(dp(this, 4), dp(this, 6), dp(this, 4), dp(this, 6));
                into.addView(b, lp);
            }
        };
        more[0].run();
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
        if (it.tag.startsWith("🔥") || it.low7) top.addView(pill(it.low7 && !it.lowText.isEmpty() ? "🔥 " + it.lowText : "🔥 أرخص سعر", PEACH, ORANGE), gap());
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
        if (it.hasDeal()) sub.append("🏷 اشتري ").append(it.dealCount).append(it.dealPct > 0 ? " بخصم " + Math.round(it.dealPct) + "% = " : " بـ ").append(Item.money(it.dealPrice))
                .append(" (الحبة ").append(Item.money(it.best())).append(")");
        if (sub.length() > 0) body.addView(tv(this, sub.toString().trim(), 12, MUTED, false));
        if (!it.tag.isEmpty() && !it.tag.contains("حسب كيتا"))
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

    /** ＋ سلة / ✓ n : put it in (or take it out of) its shop's basket. */
    private View pickButton(Item it) {
        TextView b = tv(this, "", 13, WHITE, true);
        b.setGravity(Gravity.CENTER);
        Runnable paint = () -> {
            int q = Cart.qty(this, it.id());
            b.setText(q > 0 ? "✓\n" + q : "＋\nسلة");
            b.setBackground(round(this, q > 0 ? OK : WHITE, 12));
            GradientDrawable g = round(this, q > 0 ? OK : WHITE, 12);
            g.setStroke(dp(this, 2), q > 0 ? OK : TEAL);
            b.setBackground(g);
            b.setTextColor(q > 0 ? WHITE : TEAL);
        };
        paint.run();
        b.setOnClickListener(v -> {
            if (Cart.qty(this, it.id()) > 0) {
                Cart.remove(this, it.id());
                toast("انشال من سلة " + Prefs.appName(it.app));
            } else {
                Cart.add(this, it, Cart.startQty(it));
                toast("انضاف لسلة " + Prefs.appName(it.app) + (Cart.startQty(it) > 1 ? " × " + Cart.startQty(it) : ""));
            }
            paint.run();
            basketTabText();
        });
        b.setLineSpacing(0, 0.9f);
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER);
        box.addView(b, new LinearLayout.LayoutParams(dp(this, 50), dp(this, 50)));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 56), -1));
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
        s.addView(tv(this, "مرتبة من الأكثر توفير. أطابق بالاسم والحجم، فتأكد من الاسم قبل ما تشتري. اضغط على السعر يدخل سلة ذاك التطبيق.", 12, MUTED, false));
        list.addView(s);

        pageInto(list, ps.size(), i -> pairCard(ps.get(i)));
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
            boolean picked = Cart.qty(this, it.id()) > 0;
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
            if (picked) head.addView(pill("✓ بالسلة", TEAL, WHITE), gap());
            box.addView(head);
            TextView pr = tv(this, "", 13, INK, false);
            pr.setText(priceText(it, 1.25f));
            pr.setPadding(0, dp(this, 4), 0, 0);
            box.addView(pr);
            if (it.hasDeal()) box.addView(tv(this, "🏷 " + it.dealCount + " بـ " + Item.money(it.dealPrice), 11, MUTED, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (it == p.b) lp.setMargins(dp(this, 8), 0, 0, 0);
            box.setOnClickListener(v -> {
                boolean on = Cart.qty(this, it.id()) == 0;
                if (on) Cart.add(this, it, Cart.startQty(it)); else Cart.remove(this, it.id());
                toast(on ? "انضاف لسلة " + Prefs.appName(it.app) : "انشال من سلة " + Prefs.appName(it.app));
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
        int total = Cart.count(this);
        LinearLayout head = card(this);
        head.addView(tv(this, "🛒 سلاتي", 18, INK, true));
        if (total == 0) {
            head.addView(tv(this, "اضغط «＋ سلة» جنب أي عرض، أو اضغط السعر في «مقارنة». كل منتج يروح سلة التطبيق اللي جاء منه، وبعدها «اعتمد» يضيفها في التطبيق نفسه.", 13, MUTED, false));
            list.addView(head);
            return;
        }
        head.addView(tv(this, "«اعتمد» يفتح التطبيق ويضيف المنتجات لسلته بالكمية اللي تحددها. ما يدفع ولا يأكد الطلب: هذا عليك. الحد الأدنى: نينجا " + Prefs.minOrder(this, "ninja") + "، كيتا " + Prefs.minOrder(this, "keeta") + ".", 13, MUTED, false));
        head.addView(button(this, "✅ اعتمد كل السلات", ORANGE, WHITE, v -> approve(null)), full(this, 46, 10));
        list.addView(head);

        Map<String, Item> byId = new HashMap<>();
        for (Item it : all) byId.put(it.id(), it);
        list.addView(planCard(byId));
        for (String app : Prefs.APPS) {
            int free = Prefs.minOrder(this, app);
            List<Cart.Line> lines = Cart.lines(this, app);
            LinearLayout c = card(this);
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(pill("سلة " + Prefs.appName(app), Prefs.appColor(app), WHITE), gap());
            double sum = 0;
            for (Cart.Line l : lines) sum += l.price * l.qty;
            top.addView(tv(this, lines.isEmpty() ? "فاضية" : lines.size() + " منتج  ·  " + Item.money(sum) + " ر.س", 16, INK, true));
            c.addView(top);
            if (lines.isEmpty()) { list.addView(c); continue; }

            // progress to the least order the shop accepts
            float f = free <= 0 ? 1f : (float) Math.min(1.0, sum / free);
            LinearLayout track = new LinearLayout(this);
            track.setBackground(round(this, LINE, 6));
            View fill = new View(this);
            fill.setBackground(round(this, f >= 1f ? OK : ORANGE, 6));
            track.addView(fill, new LinearLayout.LayoutParams(0, dp(this, 8), Math.max(0.001f, f)));
            track.addView(new View(this), new LinearLayout.LayoutParams(0, dp(this, 8), Math.max(0.001f, 1f - f)));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(this, 8));
            tp.setMargins(0, dp(this, 8), 0, dp(this, 4));
            c.addView(track, tp);
            c.addView(tv(this, sum >= free ? "✅ وصلت الحد الأدنى (" + free + ")" : "باقي " + Item.money(free - sum) + " ر.س عشان " + Prefs.appName(app) + " يقبل الطلب (الحد " + free + ")",
                    12, sum >= free ? OK : ORANGE, true));

            for (Cart.Line l : lines) c.addView(cartLine(l, byId.get(l.id)));

            String res = Cart.lastResult(this, app);
            if (!res.isEmpty()) {
                TextView r = tv(this, "آخر اعتماد " + res, 12, MUTED, false);
                r.setBackground(round(this, BG, 8));
                r.setPadding(dp(this, 8), dp(this, 6), dp(this, 8), dp(this, 6));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.setMargins(0, dp(this, 10), 0, 0);
                c.addView(r, rp);
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(button(this, "✅ اعتمد سلة " + Prefs.appName(app), Prefs.appColor(app), WHITE, v -> approve(app)),
                    new LinearLayout.LayoutParams(0, dp(this, 44), 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
            lp.setMargins(dp(this, 8), 0, 0, 0);
            row.addView(button(this, "🗑 فضّها", PALE, INK, v -> { Cart.clear(this, app); render(); }), lp);
            row.addView(button(this, "📤", PALE, INK, v -> shareBasket(app, lines)), new LinearLayout.LayoutParams(dp(this, 52), dp(this, 44)));
            ((LinearLayout.LayoutParams) row.getChildAt(2).getLayoutParams()).setMargins(dp(this, 8), 0, 0, 0);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.setMargins(0, dp(this, 12), 0, 0);
            c.addView(row, rp);
            list.addView(c);
        }
    }

    /** «🧠 أوفر توزيعة»: all from Ninja, all from Keeta, and the cheapest split that both shops accept. */
    private View planCard(Map<String, Item> byId) {
        LinearLayout c = card(this);
        c.addView(tv(this, "🧠 أوفر توزيعة", 17, INK, true));
        LinearLayout slot = new LinearLayout(this);
        slot.setOrientation(LinearLayout.VERTICAL);
        c.addView(slot);
        final List<Cart.Line> lines = Cart.lines(this, null);
        final Map<Item, Match.Pair> po = pairOf;
        later(slot, () -> Planner.plan(this, lines, byId, po), opts -> fillPlan(slot, opts));
        return c;
    }

    private void fillPlan(LinearLayout c, List<Planner.Option> opts) {
        if (opts.isEmpty()) {
            c.addView(tv(this, "أحتاج المقارنة بين التطبيقين عشان أوزّع. سوّ «⚡ قارن الحين».", 13, MUTED, false));
            return;
        }
        c.addView(tv(this, "كل سلة لازم توصل حدها الأدنى (نينجا " + Prefs.minOrder(this, "ninja") + "، كيتا " + Prefs.minOrder(this, "keeta") + ") أو تكون فاضية.", 12, MUTED, false));
        boolean first = true;
        for (Planner.Option o : opts) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));
            boolean star = first && o.ok;
            GradientDrawable g = round(this, star ? GREEN_BG : BG, 12);
            g.setStroke(dp(this, star ? 2 : 1), star ? OK : LINE);
            box.setBackground(g);
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(tv(this, o.title, 14, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(tv(this, Item.money(o.total) + " ر.س", 16, o.ok ? (star ? OK : INK) : MUTED, true));
            box.addView(top);
            StringBuilder parts = new StringBuilder();
            for (Map.Entry<String, Double> e : o.sums.entrySet()) {
                int cnt = 0;
                for (Planner.Choice ch : o.picks) if (ch.app.equals(e.getKey())) cnt++;
                if (parts.length() > 0) parts.append("   ·   ");
                parts.append(Prefs.appName(e.getKey())).append(": ").append(cnt).append(" منتج بـ ").append(Item.money(e.getValue()));
            }
            box.addView(tv(this, parts.toString(), 12, MUTED, false));
            if (!o.ok) box.addView(tv(this, "❌ ما ينقبل: " + o.note, 12, RED, false));
            else {
                int moves = 0;
                for (Planner.Choice ch : o.picks) if (!ch.app.equals(ch.line.app)) moves++;
                if (moves == 0) box.addView(tv(this, "✓ سلاتك الحين على هذا الترتيب", 12, OK, true));
                else {
                    Button ap = button(this, "طبّق (" + moves + " ينتقل)", star ? OK : TEAL, WHITE, v -> {
                        Planner.apply(this, o);
                        toast("رتّبت السلتين");
                        render();
                    });
                    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(this, 40));
                    bp.setMargins(0, dp(this, 8), 0, 0);
                    box.addView(ap, bp);
                }
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(this, 8), 0, 0);
            c.addView(box, lp);
            first = false;
        }
    }

    /** One basket line: name, price, − qty ＋, and a hint when the other shop has it cheaper. */
    private View cartLine(Cart.Line l, Item it) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(this, 10), 0, 0);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(tv(this, l.name, 13, INK, true));
        txt.addView(tv(this, Item.money(l.price) + " ر.س" + (l.qty > 1 ? "  ×" + l.qty + " = " + Item.money(l.price * l.qty) : ""), 12, RED, false));
        line.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        line.addView(qtyButton("−", v -> { Cart.setQty(this, l.id, l.qty - 1); render(); }));
        TextView q = tv(this, String.valueOf(l.qty), 15, INK, true);
        q.setGravity(Gravity.CENTER);
        line.addView(q, new LinearLayout.LayoutParams(dp(this, 30), -2));
        line.addView(qtyButton("＋", v -> { Cart.setQty(this, l.id, l.qty + 1); render(); }));
        box.addView(line);

        Match.Pair p = it == null ? null : pairOf.get(it);
        if (p != null) {
            Item other = p.a == it ? p.b : p.a;
            if (other.best() < it.best() - 0.005 && usable(other)) {
                LinearLayout hint = new LinearLayout(this);
                hint.setOrientation(LinearLayout.HORIZONTAL);
                hint.setGravity(Gravity.CENTER_VERTICAL);
                hint.setBackground(round(this, RED_BG, 8));
                hint.setPadding(dp(this, 8), dp(this, 4), dp(this, 4), dp(this, 4));
                hint.addView(tv(this, "في " + Prefs.appName(other.app) + " أرخص: " + Item.money(other.best()), 12, RED, true), new LinearLayout.LayoutParams(0, -2, 1));
                Button mv = button(this, "انقله لـ" + Prefs.appName(other.app), Prefs.appColor(other.app), WHITE, v -> {
                    Cart.remove(this, l.id);
                    Cart.add(this, other, l.qty);
                    toast("نقلته لسلة " + Prefs.appName(other.app));
                    render();
                });
                mv.setTextSize(12);
                hint.addView(mv, new LinearLayout.LayoutParams(-2, dp(this, 32)));
                LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
                hp.setMargins(0, dp(this, 4), 0, 0);
                box.addView(hint, hp);
            }
        } else if (it == null) {
            box.addView(tv(this, "ما طلع في آخر بحث (يمكن خلص العرض)", 11, MUTED, false));
        }
        return box;
    }

    private View qtyButton(String t, View.OnClickListener l) {
        TextView b = tv(this, t, 18, TEAL, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(WHITE);
        g.setStroke(dp(this, 2), TEAL);
        b.setBackground(g);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 34), dp(this, 34)));
        return b;
    }

    /** app == null → every basket that has something, one shop after another. */
    private void approve(String app) {
        if (!Bot.on()) { toast("شغّل الفقاعة أول"); return; }
        List<String> q = new ArrayList<>();
        for (String a : Prefs.APPS) if ((app == null || a.equals(app)) && !Cart.lines(this, a).isEmpty()) q.add("cart:" + a);
        if (q.isEmpty()) { toast("السلة فاضية"); return; }
        Prefs.setQueue(this, q);
        String first = q.get(0).substring(5);
        if (!Launch.open(this, first)) {
            Prefs.setQueue(this, new ArrayList<>());
            toast("ما لقيت تطبيق " + Prefs.appName(first));
        } else toast("يضيف سلة " + Prefs.appName(first) + (q.size() > 1 ? " وبعدها " + Prefs.appName(q.get(1).substring(5)) : ""));
    }

    private void shareBasket(String app, List<Cart.Line> lines) {
        StringBuilder b = new StringBuilder("🛒 سلة " + Prefs.appName(app) + "\n\n");
        double total = 0;
        for (Cart.Line l : lines) {
            b.append("• ").append(l.name).append(l.qty > 1 ? " ×" + l.qty : "").append(" — ").append(Item.money(l.price * l.qty)).append(" ر.س\n");
            total += l.price * l.qty;
        }
        b.append("\nالمجموع: ").append(Item.money(total)).append(" ر.س");
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, b.toString());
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
        c.addView(tv(this, "الأقسام مطفية: «قارن الحين» يدور على كلماتك في «وش تبغى؟» بس. شغّل القسم اللي تبي يدور عليه معها، وعدّل كلماته: اكتب الكلمة واضغط ↵ أو ＋.", 13, MUTED, false));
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
            c.addView(chipEditor(Prefs.words(this, i), "أضف كلمة…", ws -> Prefs.setWordList(this, k, ws)));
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
        o.addView(number("أقل طلب يقبله نينجا (ر.س)", Prefs.minOrder(this, "ninja"), n -> Prefs.setMinOrder(this, "ninja", n)));
        o.addView(number("أقل طلب يقبله كيتا (ر.س)", Prefs.minOrder(this, "keeta"), n -> Prefs.setMinOrder(this, "keeta", n)));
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
