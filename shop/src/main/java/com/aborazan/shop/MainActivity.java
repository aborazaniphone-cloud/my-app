package com.aborazan.shop;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;

import static com.aborazan.shop.Ui.*;

/** متجري: the catalog, ready posts to publish, and the setup. */
public class MainActivity extends Activity {
    private static final String[] TABS = {"الأصناف", "العروض", "الإعداد"};
    private FrameLayout body;
    private final Button[] tabs = new Button[TABS.length];
    private int tab = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        tab = getIntent().getIntExtra("tab", 0);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(GREEN);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 8));
        header.addView(tv(this, "🛍️ متجري", 26, 0xFFF3E9D2, true));
        header.addView(tv(this, "أصنافك وعروضك جاهزة للواتساب بضغطة", 13, 0xFFCFC5AE, false));
        root.addView(header);
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(GREEN);
        bar.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 10));
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            Button t = button(this, TABS[i], GREEN2, 0xFFF3E9D2, v -> { tab = k; render(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
            p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
            bar.addView(t, p);
            tabs[i] = t;
        }
        root.addView(bar);
        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        ReminderReceiver.schedule(this);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("tab")) tab = i.getIntExtra("tab", 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        if (Publish.active(this) && Publish.auto(this) && !Publish.selecting && !Publish.sending)
            body.postDelayed(() -> { if (Publish.active(this) && Publish.auto(this)) nextRound(); }, 3500);
    }

    private void render() {
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setBackground(round(this, i == tab ? GOLD : GREEN2, 12));
            tabs[i].setTextColor(i == tab ? INK : 0xFFF3E9D2);
        }
        body.removeAllViews();
        if (tab == 0) renderList(Data.ITEMS); else if (tab == 1) renderList(Data.POSTS); else renderSetup();
    }

    // =================================================================== items & posts

    private void renderList(String kind) {
        boolean item = Data.ITEMS.equals(kind);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        if (!item && Publish.active(this)) {
            Data.Entry cur = Publish.post(this);
            ArrayList<String> rest = Publish.remaining(this, cur);
            LinearLayout b = card(this);
            b.setBackground(round(this, 0xFFDDF1E4, 16));
            b.addView(tv(this, "📣 تنشر الحين: " + cur.title, 16, INK, true));
            b.addView(tv(this, "باقي " + rest.size() + " جروب  •  الجاي: " + String.join("، ",
                    rest.subList(0, Math.min(Publish.mode(this), rest.size()))), 14, MUTED, false));
            LinearLayout br = new LinearLayout(this);
            br.setPadding(0, dp(this, 8), 0, 0);
            br.addView(button(this, "▶️ التالي", OK, WHITE, v -> nextRound()), new LinearLayout.LayoutParams(0, dp(this, 46), 1.5f));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
            sp.setMarginStart(dp(this, 6));
            br.addView(button(this, "⏹ وقّف", PALE, INK, v -> { Publish.stop(this); render(); }), sp);
            b.addView(br);
            col.addView(b);
        }
        col.addView(button(this, item ? "➕ صنف جديد" : "➕ عرض جديد", GOLD, INK,
                v -> startActivity(new Intent(this, EditActivity.class).putExtra("kind", kind))), full(this, 50, 0));
        ArrayList<Data.Entry> list = Data.load(this, kind);
        if (list.isEmpty()) {
            TextView t = tv(this, item
                    ? "أضف أصنافك مرة وحدة، كل صنف بصوره ووصفه وسعره.\n\nبعدين داخل أي محادثة واتساب تضغط فقاعة متجري 🛍️ وتختار الصنف، فينرسل بصوره وكلامه."
                    : "اكتب عرضك مرة وحدة بالصور والكلام.\n\nبعدين تضغط \"انشر\"، فينفتح الواتساب بالعرض جاهز، وتختار الجروبات (5 في كل مرة) وترسل.",
                    15, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(this, 16), dp(this, 40), dp(this, 16), dp(this, 40));
            col.addView(t);
        }
        for (Data.Entry e : list) col.addView(entryCard(kind, e));
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private View entryCard(String kind, Data.Entry e) {
        boolean item = Data.ITEMS.equals(kind);
        LinearLayout c = card(this);
        if (!e.images.isEmpty() || !e.videos.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            int s = dp(this, 76);
            int shown = 0;
            for (int i = 0; i < e.videos.size() && shown < 6; i++, shown++) {
                FrameLayout f = new FrameLayout(this);
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = Data.videoThumb(this, e.videos.get(i), s);
                if (bm != null) iv.setImageBitmap(bm);
                iv.setClipToOutline(true);
                iv.setBackground(round(this, GREEN2, 10));
                f.addView(iv, new FrameLayout.LayoutParams(s, s));
                TextView pl = tv(this, "🎬", 22, WHITE, false);
                pl.setGravity(Gravity.CENTER);
                f.addView(pl, new FrameLayout.LayoutParams(s, s));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(s, s);
                p.setMarginEnd(dp(this, 6));
                row.addView(f, p);
            }
            for (int i = 0; i < e.images.size() && shown < 6; i++, shown++) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = Data.thumb(this, e.images.get(i), s);
                if (bm != null) iv.setImageBitmap(bm);
                iv.setClipToOutline(true);
                iv.setBackground(round(this, PALE, 10));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(s, s);
                p.setMarginEnd(dp(this, 6));
                row.addView(iv, p);
            }
            hs.addView(row);
            c.addView(hs);
        }
        TextView t = tv(this, e.title, 17, INK, true);
        t.setPadding(0, dp(this, 6), 0, 0);
        c.addView(t);
        if (!e.desc.isEmpty()) {
            TextView d = tv(this, e.desc, 14, MUTED, false);
            d.setMaxLines(3);
            d.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            c.addView(d);
        }
        if (item && !e.price.isEmpty()) c.addView(tv(this, "💰 " + e.price, 15, GREEN, true));
        if (!item && !e.doneGroups.isEmpty()) {
            c.addView(button(this, "🔄 ابدأ من جديد (رجّع كل الجروبات)", PALE, INK, v -> {
                e.doneGroups.clear(); Data.put(this, Data.POSTS, e); render();
            }), full(this, 38, 6));
        }
        if (!item && e.published > 0) {
            int all = Data.groups(this).size();
            c.addView(tv(this, "📣 نشرته " + e.published + " مرة" + (all > 0 ? "  •  وصل " + e.doneGroups.size() + " من " + all + " جروب" : ""),
                    13, 0xFF8A7A50, false));
        }
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(this, 8), 0, 0);
        Button send = item
                ? button(this, "📤 أرسل", OK, WHITE, v -> send(java.util.Collections.singletonList(e), true))
                : button(this, "📣 انشر", OK, WHITE, v -> publish(e));
        row.addView(send, new LinearLayout.LayoutParams(0, dp(this, 44), 1.4f));
        Button edit = button(this, "✏️ تعديل", PALE, INK,
                v -> startActivity(new Intent(this, EditActivity.class).putExtra("kind", kind).putExtra("id", e.id)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        p.setMarginStart(dp(this, 6));
        row.addView(edit, p);
        c.addView(row);
        String other = item ? Data.POSTS : Data.ITEMS;
        c.addView(button(this, item ? "📣 أضفه كعرض" : "🛍️ أضفه كصنف", PALE, INK, v -> {
            Data.Entry copy = Data.copyTo(this, e, other);
            Toast.makeText(this, item ? "انضاف للعروض — عدّل نصه" : "انضاف للأصناف — عدّله", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, EditActivity.class).putExtra("kind", other).putExtra("id", copy.id));
        }), full(this, 40, 6));
        return c;
    }

    private void send(java.util.List<Data.Entry> list, boolean items) {
        try { startActivity(Data.share(this, list, items, null)); }
        catch (Exception ex) { Toast.makeText(this, "ما لقيت الواتساب", Toast.LENGTH_LONG).show(); }
    }

    /** Publish to groups: one group at a time, or 5 at a time (WhatsApp's limit). The bubble ticks the groups. */
    private void publish(Data.Entry e) {
        ArrayList<String> groups = Data.groups(this);
        if (groups.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("📣 انشر")
                    .setMessage("اكتب أسماء جروباتك في الإعداد (بالضبط مثل ما هي في الواتساب)، "
                            + "وفقاعة متجري تختارها لك وأنت تضغط إرسال بس.\n\nأو افتح الواتساب الحين واختارها بنفسك.")
                    .setPositiveButton("افتح الواتساب", (x, y) -> send(java.util.Collections.singletonList(e), false))
                    .setNeutralButton("روح للإعداد", (x, y) -> { tab = 2; render(); })
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        String[] names = groups.toArray(new String[0]);
        boolean[] done = new boolean[names.length];
        int left = 0;
        for (int i = 0; i < names.length; i++) { done[i] = e.doneGroups.contains(names[i]); if (!done[i]) left++; }
        final int leftF = left;
        new AlertDialog.Builder(this)
                .setTitle(left == 0 ? "✅ وصل كل الجروبات — ابدأ من جديد عشان تنشره مرة ثانية"
                        : "📣 باقي " + left + " من " + names.length + " جروب (المعلّم = انرسل له)")
                .setMultiChoiceItems(names, done, (dlg, i, on) -> {
                    if (on) e.doneGroups.add(names[i]); else e.doneGroups.remove(names[i]);
                    Data.put(this, Data.POSTS, e);
                })
                .setPositiveButton("🤖 تلقائي", (x, y) -> { if (leftF > 0) confirmAuto(e, leftF); })
                .setNegativeButton("5 في كل مرة", (x, y) -> { if (leftF > 0) begin(e, 5, false); })
                .setNeutralButton("واحد واحد", (x, y) -> { if (leftF > 0) begin(e, 1, false); })
                .show();
    }

    private void confirmAuto(Data.Entry e, int left) {
        if (!ShopBubble.on()) {
            Toast.makeText(this, "فعّل فقاعة متجري من الإعداد أول", Toast.LENGTH_LONG).show();
            return;
        }
        int today = Publish.sentToday(this), cap = Publish.cap(this);
        new AlertDialog.Builder(this).setTitle("🤖 إرسال تلقائي")
                .setMessage("بيرسل \"" + e.title + "\" لـ" + Math.min(left, Math.max(0, cap - today)) + " جروب لحاله، "
                        + "5 في كل دفعة، وبين الدفعات 3 إلى 5 ثواني.\n\n"
                        + "أرسلت اليوم تلقائياً: " + today + " من " + cap + ".\n\n"
                        + "توقفه في أي لحظة بضغطة على الفقاعة 🤖.")
                .setPositiveButton("ابدأ", (x, y) -> begin(e, 5, true))
                .setNegativeButton("إلغاء", null).show();
    }

    private void begin(Data.Entry e, int mode, boolean auto) {
        Publish.start(this, e.id, mode, auto);
        if (!ShopBubble.on())
            Toast.makeText(this, "💡 فعّل فقاعة متجري من الإعداد عشان تختار الجروبات لك", Toast.LENGTH_LONG).show();
        nextRound();
    }

    private void nextRound() {
        try {
            ArrayList<String> now = Publish.next(this);
            if (now == null) { Toast.makeText(this, "✅ خلصت كل الجروبات", Toast.LENGTH_LONG).show(); render(); return; }
            if (now.isEmpty()) return; // a round is already running
            Toast.makeText(this, (ShopBubble.on() ? "الفقاعة بتختار: " : "اختر: ") + String.join("، ", now)
                    + " — وبعدها اضغط إرسال", Toast.LENGTH_LONG).show();
        } catch (IllegalStateException ex) {
            Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show();
            render();
        } catch (Exception ex) {
            Toast.makeText(this, "ما لقيت الواتساب", Toast.LENGTH_LONG).show();
        }
    }

    // =================================================================== setup

    private boolean bubbleOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        super.onRequestPermissionsResult(c, p, r);
        render();
    }

    private void renderSetup() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);

        LinearLayout b1 = card(this);
        b1.addView(tv(this, (bubbleOn() ? "✅ " : "") + "🛍️ فقاعة متجري", 17, INK, true));
        b1.addView(tv(this, "تطلع بس وأنت داخل الواتساب. تضغطها، تختار أصنافك، وتنكتب في المحادثة أو تنرسل مع الصور.",
                14, MUTED, false));
        if (!bubbleOn()) {
            b1.addView(button(this, "فعّل الفقاعة", GOLD, INK, v -> new AlertDialog.Builder(this).setTitle("تفعيل الفقاعة")
                    .setMessage("بتنفتح إعدادات إمكانية الوصول ← التطبيقات المثبتة ← متجري ← شغّله.\n\n"
                            + "إذا طلع \"إعداد مقيّد\": معلومات تطبيق متجري ← ⋮ فوق ← \"السماح بالإعدادات المقيدة\".")
                    .setPositiveButton("افتح", (x, y) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .setNeutralButton("معلومات التطبيق", (x, y) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null))))
                    .setNegativeButton("إلغاء", null).show()), full(this, 48, 10));
        }
        if (bubbleOn()) {
            CheckBox show = new CheckBox(this);
            show.setText("أظهر الفقاعة داخل الواتساب");
            show.setTextSize(15);
            show.setTextColor(INK);
            show.setChecked(Data.prefs(this).getBoolean("bubbleShow", true));
            show.setOnCheckedChangeListener((v, c) -> Data.prefs(this).edit().putBoolean("bubbleShow", c).apply());
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
            sp.topMargin = dp(this, 8);
            b1.addView(show, sp);
            b1.addView(tv(this, "وقت النشر في الجروبات تظهر لحالها حتى لو مخفية.", 12, MUTED, false));
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            b1.addView(tv(this, "\nلو سمحت بجهات الاتصال، الفقاعة ترسل الصور على طول لنفس المحادثة بدون ما تختارها.", 13, MUTED, false));
            b1.addView(button(this, "اسمح بجهات الاتصال", PALE, INK,
                    v -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, 4)), full(this, 44, 6));
        }
        col.addView(b1);

        LinearLayout b2 = card(this);
        b2.addView(tv(this, "💬 أرسل من:", 17, INK, true));
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(this, 8), 0, 0);
        String cur = Data.waPkg(this);
        for (String[] a : new String[][]{{Data.WAB, "واتساب أعمال"}, {Data.WA, "واتساب"}}) {
            if (!Data.installed(this, a[0])) continue;
            Button bt = button(this, a[1], a[0].equals(cur) ? GOLD : PALE, INK, v -> { Data.prefs(this).edit().putString("wa", a[0]).apply(); render(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
            p.setMarginEnd(dp(this, 6));
            r.addView(bt, p);
        }
        b2.addView(r);
        col.addView(b2);

        LinearLayout b3 = card(this);
        b3.addView(tv(this, "👥 جروباتك (للنشر)", 17, INK, true));
        b3.addView(tv(this, "اكتب أسماء الجروبات اللي تنشر فيها، كل جروب في سطر، بالضبط مثل ما هي مكتوبة في الواتساب. "
                + "الفقاعة تدوّر عليها بالاسم وتختارها لك.", 13, MUTED, false));
        EditText groups = input(this, Data.prefs(this).getString("groups", ""), "تجار العود\nسوق البخور\n…", true);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = dp(this, 8);
        b3.addView(groups, gp);
        b3.addView(button(this, "💾 احفظ", GOLD, INK, v -> {
            Data.prefs(this).edit().putString("groups", groups.getText().toString()).apply();
            Toast.makeText(this, "انحفظت ✅", Toast.LENGTH_SHORT).show();
        }), full(this, 44, 8));
        LinearLayout capRow = new LinearLayout(this);
        capRow.setPadding(0, dp(this, 10), 0, 0);
        capRow.addView(tv(this, "🤖 حد الإرسال التلقائي في اليوم:  ", 14, INK, true));
        for (int v0 : new int[]{50, 100, 150, 1000}) {
            boolean on0 = Publish.cap(this) == v0;
            Button cb = button(this, v0 == 1000 ? "بدون" : String.valueOf(v0), on0 ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("autoCap", v0).apply(); render();
            });
            cb.setTextSize(13);
            LinearLayout.LayoutParams cpl = new LinearLayout.LayoutParams(-2, dp(this, 36));
            cpl.setMarginEnd(dp(this, 4));
            capRow.addView(cb, cpl);
        }
        HorizontalScrollView capScroll = new HorizontalScrollView(this);
        capScroll.addView(capRow);
        b3.addView(capScroll);
        col.addView(b3);

        LinearLayout b4 = card(this);
        b4.addView(tv(this, "⏰ تذكير النشر كل أسبوع", 17, INK, true));
        CheckBox on = new CheckBox(this);
        on.setText("ذكّرني");
        on.setTextSize(15);
        on.setTextColor(INK);
        on.setChecked(Data.prefs(this).getBoolean("remind", false));
        on.setOnCheckedChangeListener((v, c) -> {
            Data.prefs(this).edit().putBoolean("remind", c).apply();
            ReminderReceiver.schedule(this);
            if (c && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
        });
        b4.addView(on);
        HorizontalScrollView dh = new HorizontalScrollView(this);
        LinearLayout days = new LinearLayout(this);
        int day = Data.prefs(this).getInt("remindDay", 5);
        for (int i = 0; i < ReminderReceiver.DAYS.length; i++) {
            final int k = i;
            Button d = button(this, ReminderReceiver.DAYS[i], i == day ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("remindDay", k).apply();
                ReminderReceiver.schedule(this);
                render();
            });
            d.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
            p.setMarginEnd(dp(this, 6));
            days.addView(d, p);
        }
        dh.addView(days);
        b4.addView(dh);
        HorizontalScrollView hh = new HorizontalScrollView(this);
        LinearLayout hours = new LinearLayout(this);
        hours.setPadding(0, dp(this, 6), 0, 0);
        int hour = Data.prefs(this).getInt("remindHour", 20);
        int[] hs = {9, 12, 16, 18, 20, 21, 22};
        for (int h : hs) {
            String label = (h > 12 ? h - 12 : h) + (h < 12 ? " الصبح" : h < 17 ? " الظهر" : " بالليل");
            Button bt = button(this, label, h == hour ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("remindHour", h).apply();
                ReminderReceiver.schedule(this);
                render();
            });
            bt.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
            p.setMarginEnd(dp(this, 6));
            hours.addView(bt, p);
        }
        hh.addView(hours);
        b4.addView(hh);
        col.addView(b4);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }
}
