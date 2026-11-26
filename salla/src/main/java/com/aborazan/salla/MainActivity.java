package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

import static com.aborazan.salla.Ui.*;

/** طلبات سلة: the orders that came from WhatsApp, and the setup. */
public class MainActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "🧾 مساعد الطلبات", 26, WHITE, true));
        header.addView(tv(this, "من رسالة الواتساب إلى طلب في سلة", 13, 0xFFBAF3E6, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() { super.onResume(); Store.migrate(this); render(); checkUpdate(); }

    private int latest; // the newest build on GitHub (0 = not known)
    private String latestName = "";

    private static String fetch(String url) throws Exception {
        java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        k.setConnectTimeout(8000);
        k.setReadTimeout(8000);
        try (java.io.InputStream in = k.getInputStream()) {
            byte[] buf = new byte[128];
            int n = in.read(buf);
            return new String(buf, 0, Math.max(0, n), "UTF-8").trim();
        } finally { k.disconnect(); }
    }

    /** Is there a newer build? (small text files next to the APK in the public update repo) */
    private void checkUpdate() {
        new Thread(() -> {
            try {
                int v = Integer.parseInt(fetch(Store.UPDATE_BASE + "salla-version.txt"));
                String n = "";
                try { n = fetch(Store.UPDATE_BASE + "salla-name.txt"); } catch (Exception ignored) {}
                final String name = n;
                if (v > myVersion()) runOnUiThread(() -> { latest = v; latestName = name; render(); });
            } catch (Exception ignored) {}
        }).start();
    }

    private String myName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    private boolean updating;

    /** Downloads the new APK inside the app and opens Android's «update this app?». */
    private void update() {
        if (updating) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("اسمح للتطبيق يثبّت التحديثات، وبعدها ارجع واضغط التحديث مرة ثانية");
            try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
            return;
        }
        updating = true;
        toast("⬇️ ينزّل التحديث…");
        new Thread(() -> {
            java.io.File f = new java.io.File(Waybill.dir(this), "update.apk");
            try {
                java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(Store.UPDATE_BASE + "Salla.apk").openConnection();
                k.setConnectTimeout(15000);
                k.setReadTimeout(30000);
                k.setInstanceFollowRedirects(true);
                try (java.io.InputStream in = k.getInputStream(); java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                } finally { k.disconnect(); }
                runOnUiThread(() -> {
                    updating = false;
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Waybill.uri(f), "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Exception e) { toast("ما قدرت أفتح التثبيت"); }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { updating = false; toast("ما قدرت أنزّل التحديث — جرب بعد شوي"); });
            }
        }).start();
    }

    private int myVersion() {
        try { return (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    /** First run: what's needed before the first order, with a ✓ for each. */
    private void onboarding() {
        boolean acc = Bubble.on();
        boolean salla = QuickActivity.sallaApp(this) != null;
        boolean wa = installed(Bubble.WA) || installed(Bubble.WAB);
        boolean store = Store.ready(this);
        if (acc && salla && wa && store) return;
        LinearLayout c = card(this);
        c.addView(tv(this, "👋 أهلًا في مساعد الطلبات", 18, TEAL, true));
        c.addView(tv(this, "يشتغل على جوالات أندرويد، ويحتاج تطبيق سلة والواتساب على نفس الجوال. كمّل الخطوات:", 13, MUTED, false));
        step(c, salla, "١. تطبيق سلة منزّل", null, null);
        step(c, wa, "٢. الواتساب (العادي أو الأعمال) منزّل", null, null);
        step(c, acc, "٣. تشغيل الفقاعة (إمكانية الوصول)", "شغّل", v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        });
        step(c, store, "٤. إعدادات متجري (المنتج، الشحن، الدفع)", "افتح", v -> startActivity(new Intent(this, StoreActivity.class)));
        list.addView(c);
    }

    private void step(LinearLayout c, boolean done, String text, String btn, View.OnClickListener go) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(this, 6), 0, 0);
        TextView t = tv(this, (done ? "✅ " : "⬜ ") + text, 15, done ? OK : INK, !done);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (!done && btn != null) row.addView(button(this, btn, TEAL, WHITE, go), new LinearLayout.LayoutParams(dp(this, 80), dp(this, 40)));
        c.addView(row);
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    private void render() {
        list.removeAllViews();
        if (latest > 0) list.addView(button(this, "⬆️ تحديث متوفر: " + (latestName.isEmpty() ? "#" + latest : latestName) + " (عندك " + myName() + ")", 0xFF2E7D5B, WHITE, v -> update()), full(this, 50, 8));
        TextView ver = tv(this, "النسخة " + myName(), 12, MUTED, false);
        ver.setGravity(android.view.Gravity.CENTER);
        list.addView(ver);
        onboarding();

        // ---- setup
        LinearLayout setup = card(this);
        setup.addView(tv(this, "⚙️ التشغيل", 17, INK, true));
        boolean on = Bubble.on();
        setup.addView(tv(this, on ? "✅ الفقاعة شغالة: تطلع في الواتساب وفي تطبيق سلة."
                : "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة مساعد الطلبات.", 14, on ? OK : MUTED, false));
        if (!on) setup.addView(button(this, "شغّل الفقاعة", TEAL, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), full(this, 46, 8));
        setup.addView(tv(this, "طريقتين لإدخال الطلب:\n"
                + "١. في الواتساب: اضغط مطوّل على رسالة الطلب ← مشاركة ← «طلب سلة جديد».\n"
                + "٢. أو انسخ الرسالة واضغط الفقاعة 🧾.", 13, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.addView(button(this, "📋 طلب من المنسوخ", GOLD, INK, v -> startActivity(new Intent(this, OrderActivity.class).putExtra("clip", true))),
                new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        p2.setMarginStart(dp(this, 8));
        row.addView(button(this, "🌐 لوحة سلة", TEAL, WHITE, v -> startActivity(new Intent(this, SallaActivity.class))), p2);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(this, 10);
        setup.addView(row, rp);
        setup.addView(button(this, "➕ طلب يدوي (عميل في المستودع)", GOLD, INK,
                v -> startActivity(new Intent(this, OrderActivity.class).putExtra("manual", true))), full(this, 46, 8));
        boolean msgOn = Order.prefs(this).getBoolean("msgOn", true);
        setup.addView(button(this, "📩 رسالة تأكيد للعميل بعد الطلب: " + (msgOn ? "شغّالة ✅" : "موقفة"), PALE, INK, v -> editMessage()), full(this, 44, 8));
        float wal = Order.wallet(this);
        setup.addView(button(this, "💰 رصيد محفظة سلة: " + (wal < 0 ? "ما انكتب" : Order.money(wal) + " ريال"), wal >= 0 && wal < 30 ? 0xFFF6D5D0 : PALE, INK, v -> editWallet()), full(this, 44, 8));
        setup.addView(button(this, "⚙️ إعدادات متجري" + (Store.ready(this) ? " — المنتج: " + Store.product(this) : " (ما اكتملت)"), Store.ready(this) ? PALE : 0xFFF6D5D0, INK,
                v -> startActivity(new Intent(this, StoreActivity.class))), full(this, 44, 8));
        setup.addView(button(this, "🌐 سلة (متصفح) — تجربة", PALE, INK, v -> startActivity(new Intent(this, SallaWebActivity.class))), full(this, 44, 8));
        setup.addView(button(this, "📨 وش يوصل للعميل", PALE, INK, v -> sendsDialog()), full(this, 44, 8));
        sendsNote = tv(this, Bubble.sendsSummary(this), 13, MUTED, false);
        setup.addView(sendsNote);
        setup.addView(button(this, "🎙️ الرسالة الصوتية للعميل", PALE, INK, v -> startActivity(new Intent(this, VoiceActivity.class))), full(this, 44, 8));
        android.widget.CheckBox noDup = new android.widget.CheckBox(this);
        noDup.setText("🛡️ منع تكرار الطلب (نفس الرسالة ما تنضاف مرتين)");
        noDup.setTextSize(14);
        noDup.setChecked(Order.prefs(this).getBoolean("noDup", false));
        noDup.setOnCheckedChangeListener((b, yes) -> Order.prefs(this).edit().putBoolean("noDup", yes).apply());
        setup.addView(noDup);
        setup.addView(button(this, "📦 منتجاتي (" + Catalog.all(this).size() + ")", PALE, INK, v -> startActivity(new Intent(this, ProductsActivity.class))), full(this, 44, 8));
        setup.addView(button(this, "📤 أرسل السجل للمطوّر", PALE, INK, v -> {
            String s = !Pilot.lastLog(this).isEmpty() ? Pilot.lastLog(this) : "(ما فيه سجل — صار شي غلط؟ اكتب وش صار)";
            Bubble.sendToDeveloper(this, "مساعد الطلبات " + versionName() + " — Android " + android.os.Build.VERSION.RELEASE + "\n" + s);
        }), full(this, 44, 8));
        list.addView(setup);

        // ---- orders
        ArrayList<Order> all = Order.all(this);
        LinearLayout head = card(this);
        head.addView(tv(this, "📥 الطلبات (" + all.size() + ")", 17, INK, true));
        if (all.isEmpty()) head.addView(tv(this, "ما فيه طلبات للحين. شارك أول رسالة طلب من الواتساب.", 14, MUTED, false));
        list.addView(head);

        SimpleDateFormat f = new SimpleDateFormat("d/M  h:mm a", new Locale("ar"));
        for (Order o : all) {
            LinearLayout c = card(this);
            c.addView(tv(this, (o.done ? "✅ " : "🕓 ") + o.title() + (o.sallaNo.isEmpty() ? "" : "   #" + o.sallaNo), 16, INK, true));
            String sub = (o.phone.isEmpty() ? "" : o.phone + "   ") + o.fullAddress();
            if (!sub.trim().isEmpty()) c.addView(tv(this, sub, 13, MUTED, false));
            c.addView(tv(this, f.format(new Date(o.id)), 12, MUTED, false));
            c.setOnClickListener(v -> startActivity(new Intent(this, OrderActivity.class).putExtra("id", o.id)));
            list.addView(c);
        }
    }

    private void editWallet() {
        float w = Order.wallet(this);
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        EditText in = input(this, w < 0 ? "" : Order.money(w), "الرصيد بالريال", false);
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(in, full(this, 48, 2));
        TextView note = tv(this, "قبل أي بوليصة أشيّك عليه: الداخلي يحتاج " + Store.costLocal(this) + " ريال، والدولي " + Store.costIntl(this) + ". وبعد كل بوليصة أخصم منه لحالي. عدّله كل ما تشحن المحفظة.", 12, MUTED, false);
        note.setPadding(0, dp(this, 10), 0, 0);
        box.addView(note);
        new AlertDialog.Builder(this).setTitle("💰 رصيد محفظة سلة").setView(box)
                .setPositiveButton("حفظ", (d, x) -> {
                    String t = Order.latinDigits(in.getText().toString()).replace(",", "").trim();
                    if (t.isEmpty()) Order.prefs(this).edit().remove("wallet").apply();
                    else try { Order.setWallet(this, Float.parseFloat(t)); } catch (Exception e) { android.widget.Toast.makeText(this, "اكتب رقم", android.widget.Toast.LENGTH_SHORT).show(); }
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void editProduct() {
        android.content.SharedPreferences p = Order.prefs(this);
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        EditText name = input(this, p.getString("pName", "تيست"), "اسم المنتج", false);
        EditText price = input(this, p.getString("pPrice", "0"), "السعر", false);
        EditText weight = input(this, p.getString("pWeight", "1"), "الوزن", false);
        EditText cost = input(this, p.getString("pCost", "0"), "التكلفة", false);
        for (Object[] r : new Object[][]{{"اسم المنتج", name}, {"السعر", price}, {"الوزن (كجم)", weight}, {"التكلفة", cost}}) {
            box.addView(tv(this, (String) r[0], 13, MUTED, true));
            box.addView((View) r[1], full(this, 48, 2));
        }
        TextView note = tv(this, "سوّ هذا المنتج مرة وحدة في متجرك على سلة بنفس الاسم، ويكون مخفي عن العملاء، عشان تلقاه وقت إضافة الطلب.", 12, MUTED, false);
        note.setPadding(0, dp(this, 10), 0, 0);
        box.addView(note);
        new AlertDialog.Builder(this).setTitle("المنتج الافتراضي").setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    p.edit().putString("pName", name.getText().toString().trim())
                            .putString("pPrice", price.getText().toString().trim())
                            .putString("pWeight", weight.getText().toString().trim())
                            .putString("pCost", cost.getText().toString().trim()).apply();
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void editMessage() {
        android.content.SharedPreferences p = Order.prefs(this);
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        android.widget.CheckBox on = new android.widget.CheckBox(this);
        on.setText("أرسل الرسالة تلقائي بعد ما ينضاف الطلب في سلة");
        on.setChecked(p.getBoolean("msgOn", true));
        box.addView(on);
        box.addView(tv(this, "✅ رسالة الطلب المدفوع", 14, INK, true));
        EditText paid = input(this, p.getString("msgTpl", Bubble.DEFAULT_MSG), "", true);
        paid.setMinLines(4);
        box.addView(paid, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "⏳ رسالة الطلب غير المدفوع", 14, INK, true));
        EditText unpaid = input(this, p.getString("msgTplUnpaid", Bubble.DEFAULT_MSG_UNPAID), "", true);
        unpaid.setMinLines(6);
        box.addView(unpaid, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "تنبدل تلقائي: {الاسم} {رقم_الطلب} {المبلغ} {رابط_الدفع}\nإذا ما انوجد رابط الدفع ينشال سطره.", 12, MUTED, false));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("📩 رسالة تأكيد للعميل").setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    String a = paid.getText().toString().trim(), b = unpaid.getText().toString().trim();
                    p.edit().putBoolean("msgOn", on.isChecked())
                            .putString("msgTpl", a.isEmpty() ? Bubble.DEFAULT_MSG : a)
                            .putString("msgTplUnpaid", b.isEmpty() ? Bubble.DEFAULT_MSG_UNPAID : b).apply();
                    render();
                })
                .setNeutralButton("النص الأصلي", (d, w) -> { p.edit().remove("msgTpl").remove("msgTplUnpaid").apply(); render(); })
                .setNegativeButton("إلغاء", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private TextView sendsNote;

    /** 📨 three switches: the thank-you text, the invoice PDF, the voice message. */
    private void sendsDialog() {
        android.content.SharedPreferences p = Order.prefs(this);
        String[] keys = {"sendConfirm", "sendInvoice", "voiceOn"};
        String[] labels = {"📩 رسالة التأكيد والشكر", "🧾 الفاتورة PDF", "🔊 الرسالة الصوتية"};
        boolean[] on = new boolean[3];
        for (int i = 0; i < 3; i++) on[i] = p.getBoolean(keys[i], true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("📨 وش يوصل للعميل بعد الطلب؟")
                .setMultiChoiceItems(labels, on, (d, w, yes) -> on[w] = yes)
                .setPositiveButton("حفظ", (d, w) -> {
                    android.content.SharedPreferences.Editor e = p.edit();
                    for (int i = 0; i < 3; i++) e.putBoolean(keys[i], on[i]);
                    e.apply();
                    if (sendsNote != null) sendsNote.setText(Bubble.sendsSummary(this));
                    Toast.makeText(this, (on[0] || on[1] || on[2]) ? "انحفظ" : "انحفظ — ما بيوصل شي للعميل، الطلب ينشأ في سلة بس", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
