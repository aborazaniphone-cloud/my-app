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
        if (!e.images.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            int s = dp(this, 76);
            for (int i = 0; i < e.images.size() && i < 6; i++) {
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
        return c;
    }

    private void send(java.util.List<Data.Entry> list, boolean items) {
        try { startActivity(Data.share(this, list, items, null)); }
        catch (Exception ex) { Toast.makeText(this, "ما لقيت الواتساب", Toast.LENGTH_LONG).show(); }
    }

    /** Publish to groups: WhatsApp lets you pick up to 5 chats at a time; we tick off the groups done. */
    private void publish(Data.Entry e) {
        ArrayList<String> groups = Data.groups(this);
        if (groups.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("📣 انشر")
                    .setMessage("بينفتح الواتساب والعرض جاهز. اختر الجروبات (5 في كل مرة) واضغط إرسال.\n\n"
                            + "💡 لو كتبت أسماء جروباتك في الإعداد، أتابع معك وين وصلت.")
                    .setPositiveButton("افتح الواتساب", (x, y) -> openPublish(e))
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        String[] names = groups.toArray(new String[0]);
        boolean[] done = new boolean[names.length];
        int left = 0;
        for (int i = 0; i < names.length; i++) { done[i] = e.doneGroups.contains(names[i]); if (!done[i]) left++; }
        StringBuilder next = new StringBuilder();
        int k = 0;
        for (int i = 0; i < names.length && k < 5; i++) if (!done[i]) { next.append(k == 0 ? "" : "، ").append(names[i]); k++; }
        new AlertDialog.Builder(this)
                .setTitle(left == 0 ? "✅ نشرته في كل الجروبات" : "📣 باقي " + left + " جروب — الدفعة الجاية: " + next)
                .setMultiChoiceItems(names, done, (dlg, i, on) -> {
                    if (on) e.doneGroups.add(names[i]); else e.doneGroups.remove(names[i]);
                    Data.put(this, Data.POSTS, e);
                })
                .setPositiveButton("افتح الواتساب", (x, y) -> openPublish(e))
                .setNeutralButton("ابدأ من جديد", (x, y) -> { e.doneGroups.clear(); Data.put(this, Data.POSTS, e); render(); })
                .setNegativeButton("إغلاق", (x, y) -> render())
                .show();
    }

    private void openPublish(Data.Entry e) {
        e.published++;
        e.lastPublished = System.currentTimeMillis();
        Data.put(this, Data.POSTS, e);
        Toast.makeText(this, "اختر حتى 5 جروبات واضغط إرسال، وارجع علّم عليها", Toast.LENGTH_LONG).show();
        send(java.util.Collections.singletonList(e), false);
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
        b3.addView(tv(this, "اكتب أسماء الجروبات اللي تنشر فيها، كل جروب في سطر. عشان أطلع لك الدفعة الجاية وأعلّم اللي خلصت.",
                13, MUTED, false));
        EditText groups = input(this, Data.prefs(this).getString("groups", ""), "تجار العود\nسوق البخور\n…", true);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = dp(this, 8);
        b3.addView(groups, gp);
        b3.addView(button(this, "💾 احفظ", GOLD, INK, v -> {
            Data.prefs(this).edit().putString("groups", groups.getText().toString()).apply();
            Toast.makeText(this, "انحفظت ✅", Toast.LENGTH_SHORT).show();
        }), full(this, 44, 8));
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
