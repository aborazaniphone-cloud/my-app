package com.aborazan.nasher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

import static com.aborazan.nasher.Ui.*;

/** One ad: written once here, then «🚀 انشر» / «💰 سعر السوق» / «✅ انباع». */
public class AdActivity extends Activity {
    private static final int MAX_PHOTOS = 10;
    private Ad ad;
    private EditText words, extra, price, city, category, title, body, link, floor;
    private LinearLayout photos;
    private TextView state;
    private android.widget.Button steps, queueBtn, videoBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        long id = getIntent().getLongExtra("id", 0);
        ad = id == 0 ? null : Ad.get(this, id);
        if (ad == null) { ad = new Ad(); ad.id = System.currentTimeMillis(); ad.city = Prefs.city(this); }

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);

        col.addView(tv(this, id == 0 ? "➕ إعلان جديد" : "📝 الإعلان", 22, GREEN, true));
        state = tv(this, ad.statusText(), 13, MUTED, false);
        col.addView(state);

        // 1) a few words → the writer
        LinearLayout c1 = card(this);
        c1.addView(tv(this, "✍️ وش تبيع؟ (كلمتين تكفي)", 14, INK, true));
        words = input(this, "", "مثل: دهن عود كمبودي ١٢ مل", false);
        words.setLayoutParams(wrap(6));
        c1.addView(words);
        extra = input(this, "", "تفاصيل إضافية، كل سطر نقطة (اختياري)\nمثل: معتق ٣ سنوات\nالشحن متاح لكل المدن", true);
        extra.setMinLines(3);
        extra.setLayoutParams(wrap(6));
        c1.addView(extra);
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        price = input(this, ad.price, "السعر (ريال)", false);
        price.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        city = input(this, ad.city, "المدينة", false);
        LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(0, -2, 1); h1.setMarginEnd(dp(this, 6));
        r1.addView(price, h1);
        r1.addView(city, new LinearLayout.LayoutParams(0, -2, 1));
        r1.setLayoutParams(wrap(6));
        c1.addView(r1);
        floor = input(this, ad.floor, "💸 أقل سعر تقبله (اختياري، للتخفيض)", false);
        floor.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        floor.setLayoutParams(wrap(6));
        c1.addView(floor);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setLayoutParams(wrap(8));
        LinearLayout.LayoutParams h2 = new LinearLayout.LayoutParams(0, dp(this, 44), 1); h2.setMarginEnd(dp(this, 6));
        r2.addView(button(this, "✍️ رتّب الإعلان", GOLD, INK, v -> write()), h2);
        r2.addView(button(this, "💰 سعر السوق", PALE, INK, v -> market()), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        c1.addView(r2);
        col.addView(c1);

        // 2) the ad as it goes to Haraj
        LinearLayout c2 = card(this);
        c2.addView(tv(this, "📣 الإعلان في حراج", 14, INK, true));
        title = input(this, ad.title, "العنوان", false);
        title.setLayoutParams(wrap(6));
        c2.addView(title);
        body = input(this, ad.body, "الوصف", true);
        body.setMinLines(6);
        body.setLayoutParams(wrap(6));
        c2.addView(body);
        category = input(this, ad.category, "القسم في حراج (لك أنت، تختاره هناك) مثل: عطور ← عود", false);
        category.setLayoutParams(wrap(6));
        c2.addView(category);
        col.addView(c2);

        // 3) photos
        LinearLayout c3 = card(this);
        c3.addView(tv(this, "🖼 الصور (حتى " + MAX_PHOTOS + ")", 14, INK, true));
        photos = new LinearLayout(this);
        photos.setOrientation(LinearLayout.HORIZONTAL);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.addView(photos);
        hs.setLayoutParams(wrap(6));
        c3.addView(hs);
        c3.addView(button(this, "➕ أضف صور", PALE, INK, v -> pickPhotos()), full(this, 42, 8));
        videoBtn = button(this, "", PALE, INK, v -> videoMenu());
        c3.addView(videoBtn, full(this, 42, 8));
        col.addView(c3);

        // 4) actions
        LinearLayout c4 = card(this);
        steps = button(this, "", PALE, INK, v -> chooseSteps(false));
        c4.addView(steps, full(this, 42, 0));
        section = button(this, "", PALE, INK, v -> { save(false); pickSection(new java.util.ArrayList<>()); });
        c4.addView(section, full(this, 46, 8));
        c4.addView(button(this, "🔍 افحص الإعلان", PALE, INK, v -> inspect()), full(this, 42, 8));
        c4.addView(button(this, Sites.many() ? "🚀 انشر في كل المواقع" : "🚀 انشر في حراج", GREEN, WHITE, v -> { if (Sites.many()) publishAll(); else publish(); }), full(this, 50, 8));
        queueBtn = button(this, "", GOLD, INK, v -> toggleQueue());
        c4.addView(queueBtn, full(this, 44, 8));
        c4.addView(tv(this, "بخطوات محفوظة: يفتح «أضف إعلان» ويختار القسم والمدينة ويكتب ويحط الصور، ويسألك «أنشر؟» قبل الزر الأخير.\nأول مرة: تنشره أنت وهو يتعلم الخطوات.", 12, MUTED, false));
        c4.addView(tv(this, "\n🔗 رابط الإعلان في حراج", 13, INK, true));
        link = input(this, ad.harajUrl, "ينحفظ لحاله بعد النشر، أو الصقه هنا", false);
        link.setLayoutParams(wrap(6));
        c4.addView(link);
        LinearLayout r4 = new LinearLayout(this);
        r4.setOrientation(LinearLayout.HORIZONTAL);
        r4.setLayoutParams(wrap(8));
        LinearLayout.LayoutParams h4 = new LinearLayout.LayoutParams(0, dp(this, 44), 1); h4.setMarginEnd(dp(this, 6));
        r4.addView(button(this, "✅ انباع", OK, WHITE, v -> sold()), h4);
        LinearLayout.LayoutParams h5 = new LinearLayout.LayoutParams(0, dp(this, 44), 1); h5.setMarginEnd(dp(this, 6));
        r4.addView(button(this, "📋 انسخ النص", PALE, INK, v -> copyAll()), h5);
        r4.addView(button(this, "🗑 احذف", PALE, RED, v -> remove()), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        c4.addView(r4);
        col.addView(c4);

        // 🌐 where it is up: Haraj and the other sites
        LinearLayout c5 = card(this);
        c5.addView(tv(this, "🌐 المواقع", 15, INK, true));
        c5.addView(tv(this, "وين الإعلان منشور. «🚀 انشر في كل المواقع» فوق ينشره فيها ورا بعض. أول مرة في كل موقع تختار أنت القسم والمدينة وتضغط نشر، وأنا أتعلم، ومن بعدها أنشر لحالي.", 12, MUTED, false));
        sitesBox = new LinearLayout(this);
        sitesBox.setOrientation(LinearLayout.VERTICAL);
        c5.addView(sitesBox);
        if (Sites.many()) col.addView(c5); // Haraj only: its state and link are above

        setContentView(sv);
        showSites();
        showPhotos();
        showSteps();
        showVideo();
    }

    private TextView section;

    /** 📂 his own section, a list at a time (Haraj's names); «🧠 خله على ناشر» goes back to the guess. */
    private void pickSection(java.util.List<String> so) {
        java.util.List<String> opts = Sections.under(this, so);
        if (opts.isEmpty() && !so.isEmpty()) { ad.hsec = Sections.text(so); ad.save(this); showSteps(); return; }
        java.util.List<String> shown = new java.util.ArrayList<>(opts);
        if (so.size() >= 2) shown.add(0, "✅ " + so.get(so.size() - 1) + " (بدون تفصيل أكثر)");
        AlertDialog.Builder d = new AlertDialog.Builder(this)
                .setTitle(so.isEmpty() ? "📂 القسم" : "📂 " + Sections.text(so))
                .setItems(shown.toArray(new String[0]), (x, w) -> {
                    if (so.size() >= 2 && w == 0) { ad.hsec = Sections.text(so); ad.save(this); showSteps(); return; }
                    java.util.List<String> next = new java.util.ArrayList<>(so);
                    next.add(opts.get(so.size() >= 2 ? w - 1 : w));
                    pickSection(next);
                });
        if (so.isEmpty()) d.setNegativeButton("🧠 خله على ناشر", (x, w) -> { ad.hsec = ""; ad.save(this); showSteps(); });
        d.show();
    }

    private LinearLayout sitesBox;
    private boolean remindedElsewhere;

    /** One row a site: 🟢/⚪ its state, 🌐 open it (the ad, or the site), 🔗 its link. */
    private void showSites() {
        if (sitesBox == null) return;
        sitesBox.removeAllViews();
        for (Sites.Site st : Sites.ALL) {
            boolean haraj = st == Sites.HARAJ;
            String url = ad.siteUrl(st.key);
            boolean up = haraj ? ad.posted() : url.startsWith("http");
            if (haraj) up = ad.posted() && ad.hasUrl();
            boolean left = !haraj && ad.sold() && up; // sold, still up there
            String txt = haraj && ad.sold() ? "✅ حراج: مباع"
                    : haraj && ad.queued() ? "📅 حراج: في طابور النشر"
                    : haraj && ad.posted() && !ad.hasUrl() ? "🟡 حراج: منشور — رابطه ما انحفظ"
                    : (left ? "🔴 " : up ? "🟢 " : "⚪ ") + st.name + ": " + (left ? "انباع — احذفه منه" : up ? "منشور فيه" : "الإعلان مو منشور فيه");
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(android.view.Gravity.CENTER_VERTICAL);
            r.setLayoutParams(wrap(8));
            r.addView(tv(this, txt, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(dp(this, 72), dp(this, 38)); b1.setMarginStart(dp(this, 6));
            r.addView(button(this, "🌐 افتح", PALE, INK, v -> startActivity(new Intent(this, HarajActivity.class)
                    .putExtra(HarajActivity.EXTRA_OPEN, url.startsWith("http") ? url : st.home))), b1);
            if (!haraj) {
                LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(dp(this, 72), dp(this, 38)); b2.setMarginStart(dp(this, 6));
                r.addView(button(this, "🔗 رابطه", PALE, INK, v -> siteLink(st)), b2);
            }
            sitesBox.addView(r);
        }
    }

    /** 🚀 «انشر في كل المواقع»: the same check as before, pick the sites once, then one after the other. */
    private void publishAll() {
        save(false);
        if (ad.title.isEmpty() || ad.body.isEmpty()) { Toast.makeText(this, "اكتب العنوان والوصف أول (أو «✍️ رتّب الإعلان»)", Toast.LENGTH_LONG).show(); return; }
        java.util.List<Checker.Issue> found = issues(this, ad);
        if (found.isEmpty()) { pickSites(); return; }
        boolean stop = Checker.stops(found);
        new AlertDialog.Builder(this)
                .setTitle(stop ? "⛔ حراج يحظر على هذا" : "🔍 قبل ما تنشر")
                .setMessage(Checker.text(found) + (stop ? "\n\nحراج يحظر بدون تنبيه، والحظر نهائي. عدّل الإعلان أول." : ""))
                .setPositiveButton("✏️ أعدّل", null)
                .setNegativeButton(stop ? "انشر على مسؤوليتي" : "انشر", (d, x) -> pickSites())
                .show();
    }

    private void pickSites() {
        java.util.List<String> want = Prefs.chainSites(this);
        String[] n = new String[Sites.ALL.length];
        boolean[] on = new boolean[n.length];
        for (int i = 0; i < n.length; i++) {
            Sites.Site st = Sites.ALL[i];
            boolean up = st == Sites.HARAJ ? ad.posted() && ad.hasUrl() : ad.siteUrl(st.key).startsWith("http");
            int login = Prefs.login(this, st.key);
            n[i] = st.name + (up ? " (منشور فيه)" : login == 0 ? " 🔴 مو داخل" : login == 1 ? " 🟢" : "");
            on[i] = want.contains(st.key) && !up;
        }
        new AlertDialog.Builder(this).setTitle("🚀 أنشره في:")
                .setMultiChoiceItems(n, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("انشر", (d, w) -> {
                    java.util.List<String> keys = new java.util.ArrayList<>(), out = new java.util.ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) {
                        keys.add(Sites.ALL[i].key);
                        if (Prefs.login(this, Sites.ALL[i].key) == 0) out.add(Sites.ALL[i].name);
                    }
                    if (keys.isEmpty()) { Toast.makeText(this, "ما اخترت ولا موقع", Toast.LENGTH_SHORT).show(); return; }
                    Prefs.chainSites(this, keys);
                    Runnable go = () -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_CHAIN, ad.id)
                            .putExtra(HarajActivity.EXTRA_CHAIN_SITES, android.text.TextUtils.join(",", keys)));
                    if (out.isEmpty()) { go.run(); return; }
                    new AlertDialog.Builder(this).setTitle("🔴 مو داخل في: " + android.text.TextUtils.join("، ", out))
                            .setMessage("أتخطاها وأنشر في الباقي؟ أو سجّل دخولك فيها أول من «🔑 الدخول» في الشاشة الرئيسية.\n\n(لو أنت داخل فعلاً وأنا غلطان، اضغط «انشر» وأجرّب.)")
                            .setPositiveButton("انشر وأجرّب", (x, y) -> {
                                for (Sites.Site st : Sites.ALL) if (out.contains(st.name)) Prefs.login(this, st.key, -1);
                                go.run();
                            })
                            .setNegativeButton("إلغاء", null).show();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void siteLink(Sites.Site st) {
        EditText in = input(this, ad.siteUrl(st.key), "رابط الإعلان في " + st.name, false);
        new AlertDialog.Builder(this).setTitle("🔗 رابطه في " + st.name)
                .setMessage("الصق رابط الإعلان بعد ما تنشره هناك. فاضي = ما هو منشور فيه.")
                .setView(in)
                .setPositiveButton("احفظ", (d, w) -> {
                    String u = in.getText().toString().trim();
                    if (!u.isEmpty() && Sites.of(u) != st) { Toast.makeText(this, "هذا مو رابط من " + st.name, Toast.LENGTH_LONG).show(); return; }
                    save(false);
                    ad.siteUrl(st.key, u);
                    ad.save(this);
                    showSites();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private LinearLayout.LayoutParams wrap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(this, top), 0, 0);
        return p;
    }

    @Override protected void onPause() { super.onPause(); save(false); }

    @Override protected void onResume() {
        super.onResume();
        // the browser may have changed it (link saved, price from the market, sold)
        Ad fresh = Ad.get(this, ad.id);
        if (fresh != null) {
            ad = fresh;
            if (!price.getText().toString().equals(ad.price)) price.setText(ad.price);
            if (!link.getText().toString().equals(ad.harajUrl)) link.setText(ad.harajUrl);
            state.setText(ad.statusText());
            showSites();
            if (ad.sold() && !remindedElsewhere && !ad.upElsewhere().isEmpty()) { remindedElsewhere = true; elsewhere(); }
            showSteps();
        }
    }

    /** Fields → the ad. An empty new ad is not kept. */
    private boolean save(boolean say) {
        ad.title = title.getText().toString().trim();
        ad.body = body.getText().toString().trim();
        String newPrice = price.getText().toString().trim();
        if (!newPrice.equals(ad.price) && ad.posted()) { ad.priceAt = System.currentTimeMillis(); ad.dropAskedAt = 0; }
        ad.price = newPrice;
        ad.floor = floor.getText().toString().trim();
        ad.city = city.getText().toString().trim();
        ad.category = category.getText().toString().trim();
        String l = link.getText().toString().trim();
        if (!l.equals(ad.harajUrl)) {
            ad.harajUrl = l;
            if (Ad.isAdUrl(l) && !ad.sold()) ad.becamePosted(this);
        }
        boolean empty = ad.title.isEmpty() && ad.body.isEmpty() && ad.photos.isEmpty() && ad.harajUrl.isEmpty();
        if (empty && Ad.get(this, ad.id) == null) return false;
        ad.save(this);
        state.setText(ad.statusText());
        if (say) Toast.makeText(this, "✅ انحفظ", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void write() {
        String w = words.getText().toString().trim();
        if (w.isEmpty()) w = title.getText().toString().trim();
        if (w.isEmpty()) { Toast.makeText(this, "اكتب وش تبيع بكلمتين", Toast.LENGTH_LONG).show(); words.requestFocus(); return; }
        Writer.Result r = Writer.write(this, w, extra.getText().toString(), price.getText().toString(), city.getText().toString());
        Runnable apply = () -> { title.setText(r.title); body.setText(r.body); save(false); };
        if (title.getText().length() > 0 || body.getText().length() > 0) {
            new AlertDialog.Builder(this).setTitle("✍️ أبدّل العنوان والوصف؟")
                    .setMessage(r.title + "\n\n" + r.body)
                    .setPositiveButton("بدّل", (d, x) -> apply.run())
                    .setNegativeButton("لا", null).show();
        } else apply.run();
    }

    private void market() {
        String q = words.getText().toString().trim();
        if (q.isEmpty()) q = title.getText().toString().replaceFirst("^للبيع\\s*", "").trim();
        EditText e = input(this, q, "وش أبحث عنه في حراج؟", false);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("💰 سعر السوق في حراج")
                .setMessage("يفتح بحث حراج ويقرأ الأسعار المكتوبة في الإعلانات.")
                .setView(box)
                .setPositiveButton("ابحث", (d, x) -> {
                    String s = e.getText().toString().trim();
                    if (s.isEmpty()) return;
                    if (!save(false)) ad.save(this);
                    startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_MARKET, s).putExtra(HarajActivity.EXTRA_AD, ad.id));
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void publish() {
        save(false);
        if (ad.title.isEmpty() || ad.body.isEmpty()) { Toast.makeText(this, "اكتب العنوان والوصف أول (أو «✍️ رتّب الإعلان»)", Toast.LENGTH_LONG).show(); return; }
        java.util.List<Checker.Issue> found = issues(this, ad);
        if (found.isEmpty()) { publishChecked(); return; }
        boolean stop = Checker.stops(found);
        new AlertDialog.Builder(this)
                .setTitle(stop ? "⛔ حراج يحظر على هذا" : "🔍 قبل ما تنشر")
                .setMessage(Checker.text(found) + (stop ? "\n\nحراج يحظر بدون تنبيه، والحظر نهائي. عدّل الإعلان أول." : ""))
                .setPositiveButton("✏️ أعدّل", null)
                .setNegativeButton(stop ? "انشر على مسؤوليتي" : "انشر", (d, x) -> publishChecked())
                .show();
    }

    /** «🔍 افحص الإعلان»: what Haraj bans for, before it goes up. */
    private void inspect() {
        save(false);
        java.util.List<Checker.Issue> found = issues(this, ad);
        new AlertDialog.Builder(this)
                .setTitle(found.isEmpty() ? "✅ الإعلان سليم" : Checker.stops(found) ? "⛔ فيه أشياء حراج يحظر عليها" : "🔍 ملاحظات")
                .setMessage(found.isEmpty() ? "العنوان يطابق الوصف، والسعر والمدينة نفسها في كل مكان، والقسم يناسب الإعلان، وما هو مكرر." : Checker.text(found))
                .setPositiveButton("تمام", null).show();
    }

    /** The checks on one ad, against his other ads (for the same ad twice). */
    static java.util.List<Checker.Issue> issues(Context c, Ad a) {
        java.util.List<Checker.Other> others = new java.util.ArrayList<>();
        for (Ad o : Ad.all(c)) others.add(new Checker.Other(o.id, o.title, o.posted()));
        return Checker.check(a.id, a.title, a.body, a.price, a.city, a.category, others);
    }

    private void publishChecked() {
        if (ad.posted() && ad.hasUrl()) {
            new AlertDialog.Builder(this).setTitle("🚀 الإعلان منشور من قبل")
                    .setMessage("هذا الإعلان له رابط في حراج. تبي تنشره مرة ثانية كإعلان جديد؟\n\nحراج ما يحب الإعلانات المكررة — الأفضل «🔄 حدّث».")
                    .setPositiveButton("انشر نسخة جديدة", (d, x) -> openPublish())
                    .setNegativeButton("لا", null).show();
            return;
        }
        if (ad.photos.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("🖼 بدون صور؟")
                    .setMessage("الإعلانات اللي فيها صور تنشاف أكثر بكثير.")
                    .setPositiveButton("انشر بدون صور", (d, x) -> openPublish())
                    .setNegativeButton("أضيف صور", (d, x) -> pickPhotos()).show();
            return;
        }
        openPublish();
    }

    /** 📅 one new ad a day goes up from the queue, with its learnt steps. */
    private void toggleQueue() {
        save(false);
        if (ad.queued()) {
            ad.status = Ad.DRAFT;
            ad.queuedAt = 0;
            ad.save(this);
            Reminder.schedule(this);
            state.setText(ad.statusText());
            showSteps();
            Toast.makeText(this, "↩️ شلته من الطابور", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ad.title.isEmpty() || ad.body.isEmpty()) { Toast.makeText(this, "اكتب العنوان والوصف أول (أو «✍️ رتّب الإعلان»)", Toast.LENGTH_LONG).show(); return; }
        java.util.List<Checker.Issue> found = issues(this, ad);
        if (Checker.stops(found)) {
            new AlertDialog.Builder(this).setTitle("⛔ ما أقدر أحطه في الطابور")
                    .setMessage("الطابور ينشر بدون ما يسألك، وهذا الإعلان فيه أشياء حراج يحظر عليها:\n\n" + Checker.text(found))
                    .setPositiveButton("✏️ أعدّل", null).show();
            return;
        }
        if (false && Recipes.get(this, ad.recipe) == null) { // 3.4: 🧠 publishes without learnt steps
            new AlertDialog.Builder(this).setTitle("📅 الطابور يحتاج خطوات نشر")
                    .setMessage("الطابور ينشر لحاله، فلازم يكون للإعلان خطوات نشر محفوظة.\n\nاختر خطوات محفوظة، أو علّمني بإعلان تنشره أنت مرة وحدة.")
                    .setPositiveButton("🧭 اختر الخطوات", (d, w) -> chooseSteps(false))
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        ad.status = Ad.QUEUED;
        ad.queuedAt = System.currentTimeMillis();
        ad.save(this);
        Reminder.schedule(this);
        java.util.List<Ad> q = Ad.queue(this);
        state.setText(ad.statusText());
        showSteps();
        String first = MainActivity.when(Reminder.nextPublishTime(this));
        new AlertDialog.Builder(this).setTitle("📅 انضاف للطابور")
                .setMessage("رقمه " + q.size() + " في الطابور.\n\nأول إعلان في الطابور ينشر " + first + "، وبعده واحد كل 24 ساعة.\n\nيتنشر " + (Recipes.get(this, ad.recipe) != null ? "بخطوات «" + ad.recipe + "»" : "في «" + Sections.text(Sections.of(this, ad)) + "»") + " وبدون ما يسألك."
                        + (Reminder.selfRunOk(this) ? "" : "\n\n🤖 «يشتغل لحاله» مطفي: بيجيك تنبيه وقت النشر وتضغطه."))
                .setPositiveButton("تمام", null).show();
    }

    private void openPublish() {
        // 3.4: no learnt steps needed — 🧠 Nasher fills Haraj's form itself, in the section shown above
        if (Recipes.get(this, ad.recipe) == null && Sections.type(Sections.of(this, ad)) == 0) {
            new AlertDialog.Builder(this).setTitle("🏠 العقار تنشره بنفسك")
                    .setMessage("إعلانات العقار تطلب ترخيص الهيئة العامة للعقار وتحديد الموقع على الخريطة، فتنشرها أنت. أفتح لك «أضف عرض» في حراج.")
                    .setPositiveButton("افتح", (d, w) -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_OPEN, HarajActivity.HOME + "post")))
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_PUBLISH, ad.id));
    }

    private void showSteps() {
        boolean has = Recipes.get(this, ad.recipe) != null;
        steps.setText(has ? "🧭 خطوات النشر: «" + ad.recipe + "»" : "🧭 بدون خطوات: ناشر يعبّي النموذج بنفسه");
        if (section != null) section.setText("📂 القسم: " + Sections.text(Sections.of(this, ad)) + (ad.hsec.isEmpty() ? " (اختيار ناشر)" : "") + "  ✏️");
        queueBtn.setVisibility(ad.posted() || ad.sold() ? View.GONE : View.VISIBLE);
        queueBtn.setText(ad.queued() ? "↩️ شيله من طابور النشر" : "📅 حطه في طابور النشر");
    }

    /** Which learnt steps this ad uses; or learn new ones; or fill only. go = publish right after. */
    private void chooseSteps(boolean go) {
        java.util.List<String> names = Recipes.namesFor(this, Sites.HARAJ);
        java.util.List<String> opts = new java.util.ArrayList<>();
        for (String n : names) opts.add("🧭 " + n);
        opts.add("🎓 علّمني خطوات جديدة (تختار القسم والمدينة مرة، والباقي علي)");
        new AlertDialog.Builder(this)
                .setTitle(names.isEmpty() ? "🧭 أول مرة: علّمني الخطوات" : "🧭 أي خطوات للنشر؟")
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    if (w < names.size()) {
                        ad.recipe = names.get(w);
                        ad.save(this);
                        showSteps();
                        if (go) startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_PUBLISH, ad.id));
                    } else {
                        save(false); ad.save(this);
                        startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_TEACH, ad.id));
                    }
                })
                .show();
    }

    /** «✅ انباع»: first what it sold for (for Haraj's 1%), then delete it from Haraj or just mark it. */
    private void sold() {
        save(false);
        if (ad.sold()) { Toast.makeText(this, "مُعلّم مباع من قبل", Toast.LENGTH_SHORT).show(); return; }
        EditText at = input(this, ad.soldPrice.isEmpty() ? ad.price : ad.soldPrice, "بكم بعته؟ (ريال)", false);
        at.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        new AlertDialog.Builder(this).setTitle("💰 بكم بعته؟")
                .setMessage("عشان أحسب لك عمولة حراج (١٪).")
                .setView(at)
                .setPositiveButton("التالي", (x, w) -> {
                    ad.soldPrice = at.getText().toString().trim();
                    ad.soldAt = System.currentTimeMillis();
                    ad.feePaid = false;
                    ad.save(this);
                    soldNext();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void soldNext() {
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("✅ انباع؟");
        if (ad.hasUrl()) {
            d.setMessage("أفتح الإعلان في حراج وأحذفه، وأعلّمه «مباع» هنا؟")
                    .setPositiveButton("احذفه من حراج", (x, w) -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_SOLD, ad.id)))
                    .setNeutralButton("علّمه مباع بس", (x, w) -> markSold());
        } else {
            d.setMessage("ما عندي رابطه في حراج، فأعلّمه «مباع» هنا بس.").setPositiveButton("علّمه مباع", (x, w) -> markSold());
        }
        d.setNegativeButton("إلغاء", null).show();
    }

    private void markSold() {
        ad.status = Ad.SOLD;
        ad.save(this);
        state.setText(ad.statusText());
        showSites();
        remindedElsewhere = true;
        elsewhere();
    }

    /** 🌐 sold: it is still up on these sites — open each one to delete it there. */
    private void elsewhere() {
        java.util.List<Sites.Site> l = ad.upElsewhere();
        if (l.isEmpty()) return;
        String[] n = new String[l.size()];
        for (int i = 0; i < n.length; i++) n[i] = "🌐 افتحه في " + l.get(i).name;
        new AlertDialog.Builder(this).setTitle("🔴 لا تنسى: منشور بعد في " + l.size() + (l.size() == 1 ? " موقع" : " مواقع"))
                .setItems(n, (d, w) -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_OPEN, ad.siteUrl(l.get(w).key))))
                .setPositiveButton("✅ حذفته منها", (d, w) -> {
                    for (Sites.Site st : l) ad.siteUrl(st.key, "");
                    ad.save(this);
                    showSites();
                })
                .setNegativeButton("بعدين", null).show();
    }

    private void copyAll() {
        save(false);
        String t = ad.title + "\n\n" + ad.body;
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("الإعلان", t));
        Toast.makeText(this, "✅ نسخت العنوان والوصف", Toast.LENGTH_SHORT).show();
    }

    private void remove() {
        new AlertDialog.Builder(this).setTitle("🗑 أحذف الإعلان من ناشر؟")
                .setMessage("ينحذف من التطبيق بس، وما يتأثر إعلانك في حراج.")
                .setPositiveButton("احذف", (d, w) -> { ad.delete(this); finish(); })
                .setNegativeButton("إلغاء", null).show();
    }

    // ------------------------------------------------------------------ photos

    private void pickPhotos() {
        if (ad.photos.size() >= MAX_PHOTOS) { Toast.makeText(this, "وصلت " + MAX_PHOTOS + " صور", Toast.LENGTH_SHORT).show(); return; }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(Intent.createChooser(i, "اختر الصور"), 5); }
        catch (Exception e) { Toast.makeText(this, "ما لقيت تطبيق صور", Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 6 && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            ad.video = u.toString();
            ad.save(this);
            showVideo();
            return;
        }
        if (req != 5 || res != RESULT_OK || data == null) return;
        int added = 0;
        if (data.getClipData() != null) {
            ClipData cd = data.getClipData();
            for (int i = 0; i < cd.getItemCount() && ad.photos.size() < MAX_PHOTOS; i++) if (copyPhoto(cd.getItemAt(i).getUri())) added++;
        } else if (data.getData() != null && copyPhoto(data.getData())) added++;
        if (added > 0) { ad.save(this); showPhotos(); }
    }

    /** A copy in the app's folder: max 1600 px, upright, JPEG — light enough for Haraj. */
    private boolean copyPhoto(Uri u) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
            int big = Math.max(o.outWidth, o.outHeight), s = 1;
            while (big / (s * 2) >= 1600) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            Bitmap bm;
            try (InputStream in = getContentResolver().openInputStream(u)) { bm = BitmapFactory.decodeStream(in, null, o2); }
            if (bm == null) return false;
            int rot = 0;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                int or = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                rot = or == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : or == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : or == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            } catch (Exception ignored) {}
            float k = Math.min(1f, 1600f / Math.max(bm.getWidth(), bm.getHeight()));
            Matrix m = new Matrix();
            m.postScale(k, k);
            m.postRotate(rot);
            Bitmap out = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            File f = new File(ad.dir(this), "p" + System.currentTimeMillis() + "_" + ad.photos.size() + ".jpg");
            try (FileOutputStream fo = new FileOutputStream(f)) { out.compress(Bitmap.CompressFormat.JPEG, 85, fo); }
            ad.photos.add(f.getAbsolutePath());
            return true;
        } catch (Exception e) {
            Toast.makeText(this, "⛔ صورة ما انفتحت", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    // ------------------------------------------------------------------ 🎬 one video

    private void showVideo() {
        if (!ad.hasVideo()) { videoBtn.setText("🎬 أضف فيديو (اختياري)"); return; }
        String name = "فيديو";
        try (android.database.Cursor c = getContentResolver().query(Uri.parse(ad.video), new String[]{android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0) + " · " + (c.getLong(1) / (1024 * 1024)) + " MB";
            else name = "⚠️ الفيديو ما عاد موجود في الاستوديو";
        } catch (Exception e) { name = "⚠️ ما أقدر أفتح الفيديو"; }
        videoBtn.setText("🎬 " + name);
    }

    private void videoMenu() {
        if (!ad.hasVideo()) { pickVideo(); return; }
        java.util.List<String> o = new java.util.ArrayList<>();
        o.add("🔁 بدّل الفيديو");
        o.add("🗑 شيل الفيديو");
        if (ad.posted() && ad.hasUrl()) o.add("⬆️ ارفعه لإعلانه في حراج الحين");
        new AlertDialog.Builder(this).setItems(o.toArray(new String[0]), (d, w) -> {
            if (w == 0) pickVideo();
            else if (w == 1) { ad.video = ""; ad.save(this); showVideo(); }
            else startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_VIDEO, ad.id));
        }).show();
    }

    private void pickVideo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, 6); } catch (Exception e) { Toast.makeText(this, "ما لقيت الاستوديو", Toast.LENGTH_SHORT).show(); }
    }

    private void showPhotos() {
        photos.removeAllViews();
        if (ad.photos.isEmpty()) { photos.addView(tv(this, "ما فيه صور للحين", 13, MUTED, false)); return; }
        for (int i = 0; i < ad.photos.size(); i++) {
            final int at = i;
            FrameLayout fr = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;
            iv.setImageBitmap(BitmapFactory.decodeFile(ad.photos.get(i), o));
            iv.setBackground(round(this, PALE, 12));
            iv.setClipToOutline(true);
            fr.addView(iv, new FrameLayout.LayoutParams(dp(this, 86), dp(this, 86)));
            TextView x = tv(this, i == 0 ? "⭐" : "✕", 13, WHITE, true);
            x.setGravity(Gravity.CENTER);
            x.setBackground(round(this, i == 0 ? GOLD : 0xAA000000, 12));
            FrameLayout.LayoutParams xp = new FrameLayout.LayoutParams(dp(this, 24), dp(this, 24), Gravity.TOP | Gravity.END);
            xp.setMargins(dp(this, 4), dp(this, 4), dp(this, 4), dp(this, 4));
            fr.addView(x, xp);
            fr.setOnClickListener(v -> photoMenu(at));
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, -2);
            fp.setMarginEnd(dp(this, 8));
            photos.addView(fr, fp);
        }
    }

    private void photoMenu(int i) {
        String[] opts = i == 0 ? new String[]{"🗑 احذف الصورة"} : new String[]{"⭐ خلها الصورة الأولى", "🗑 احذف الصورة"};
        new AlertDialog.Builder(this).setItems(opts, (d, w) -> {
            boolean first = i != 0 && w == 0;
            if (first) {
                String p = ad.photos.remove(i);
                ad.photos.add(0, p);
            } else {
                String p = ad.photos.remove(i);
                new File(p).delete();
            }
            ad.save(this);
            showPhotos();
        }).show();
    }
}
