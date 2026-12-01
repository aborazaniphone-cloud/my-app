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

    /** The new APK opens in the browser (its download installs it): no install permission in the app. */
    private void update() {
        toast("⬇️ ينزّل التحديث من المتصفح — افتحه بعد ما يخلص");
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Store.UPDATE_BASE + "Salla.apk")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { toast("ما قدرت أفتح المتصفح"); }
    }

    private int myVersion() {
        try { return (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    /** First run: what's needed before the first order, with a ✓ for each. */
    private void onboarding() {
        boolean acc = Bubble.on();
        boolean wa = installed(Bubble.WA) || installed(Bubble.WAB);
        boolean store = Store.ready(this);
        if (acc && wa && store) return;
        LinearLayout c = card(this);
        c.addView(tv(this, "👋 أهلًا في مساعد الطلبات", 18, TEAL, true));
        c.addView(tv(this, "يشتغل على جوالات أندرويد مع الواتساب، والطلبات تنعمل في سلة داخل التطبيق. كمّل الخطوات:", 13, MUTED, false));
        step(c, wa, "١. الواتساب (العادي أو الأعمال) منزّل", null, null);
        step(c, acc, "٢. تشغيل الفقاعة (إمكانية الوصول)", "شغّل", v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        });
        step(c, store, "٣. إعدادات متجري (المنتج، الشحن، الدفع)", "افتح", v -> startActivity(new Intent(this, StoreActivity.class)));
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
        list.addView(button(this, "🏪 المتجر المفعّل: " + Stores.activeName(this) + "  ▾", TEAL, WHITE, v -> storesDialog()), full(this, 50, 8));
        onboarding();

        // ---- setup
        LinearLayout setup = card(this);
        setup.addView(tv(this, "⚙️ التشغيل", 17, INK, true));
        boolean on = Bubble.on();
        setup.addView(tv(this, on ? "✅ الفقاعة شغالة: تطلع في الواتساب لما تنسخ رسالة."
                : "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة مساعد الطلبات.", 14, on ? OK : MUTED, false));
        if (!on) setup.addView(button(this, "شغّل الفقاعة", TEAL, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), full(this, 46, 8));
        setup.addView(tv(this, "الطريقة: انسخ رسالة الطلب في الواتساب واضغط الفقاعة 🧾.", 13, MUTED, false));
        setup.addView(button(this, "📩 نص رسائل العميل (مدفوع / غير مدفوع / عند الاستلام)", PALE, INK, v -> editMessage()), full(this, 44, 8));
        setup.addView(button(this, "⚙️ إعدادات متجري" + (Store.ready(this) ? " — المنتج: " + Store.product(this) : " (ما اكتملت)"), Store.ready(this) ? PALE : 0xFFF6D5D0, INK,
                v -> startActivity(new Intent(this, StoreActivity.class))), full(this, 44, 8));
        setup.addView(button(this, "🌐 سلة (متصفح)", PALE, INK, v -> startActivity(new Intent(this, SallaWebActivity.class))), full(this, 44, 8));
        setup.addView(tv(this, storesLine(), 12, MUTED, false));
        setup.addView(button(this, "📨 وش يوصل للعميل", PALE, INK, v -> sendsDialog()), full(this, 44, 8));
        sendsNote = tv(this, Bubble.sendsSummary(this), 13, MUTED, false);
        setup.addView(sendsNote);
        setup.addView(button(this, "📋 المتابعة (الدفع، التتبع، السلات، المراجعة)", TEAL, WHITE,
                v -> startActivity(new Intent(this, FollowActivity.class))), full(this, 44, 8));
        Follow.schedule(this);
        setup.addView(button(this, "📊 تقرير اليوم", TEAL, WHITE,
                v -> startActivity(new Intent(this, ReportActivity.class))), full(this, 44, 8));
        Report.schedule(this);
        setup.addView(button(this, "📘 دليل الرسائل — كيف تكون رسالة الطلب", PALE, TEAL,
                v -> startActivity(new Intent(this, GuideActivity.class))), full(this, 44, 8));
        android.widget.CheckBox floatOn = new android.widget.CheckBox(this);
        floatOn.setText("🪟 يكمل الطلب وأنا برا التطبيق");
        floatOn.setTextSize(14);
        floatOn.setChecked(Order.prefs(this).getBoolean("floatOn", true));
        floatOn.setOnCheckedChangeListener((b, yes) -> Order.prefs(this).edit().putBoolean("floatOn", yes).apply());
        setup.addView(floatOn);
        android.widget.CheckBox noDup = new android.widget.CheckBox(this);
        noDup.setText("🛡️ منع تكرار الطلب (نفس الرسالة ما تنضاف مرتين)");
        noDup.setTextSize(14);
        noDup.setChecked(Order.prefs(this).getBoolean("noDup", false));
        noDup.setOnCheckedChangeListener((b, yes) -> Order.prefs(this).edit().putBoolean("noDup", yes).apply());
        setup.addView(noDup);
        setup.addView(button(this, "📤 أرسل السجل للمطوّر", PALE, INK, v -> {
            String s = !Pilot.lastLog(this).isEmpty() ? Pilot.lastLog(this) : "(ما فيه سجل — صار شي غلط؟ اكتب وش صار)";
            Bubble.sendToDeveloper(this, "مساعد الطلبات " + versionName() + " — Android " + android.os.Build.VERSION.RELEASE + "\n" + s);
        }), full(this, 44, 8));
        list.addView(setup);

    }

    // ------------------------------------------------------------------ 🏪 the stores

    private void storesDialog() {
        org.json.JSONArray a = Stores.all(this);
        String act = Stores.active(this);
        int n = a.length();
        String[] items = new String[n + 3];
        for (int i = 0; i < n; i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            items[i] = (o.optString("id").equals(act) ? "✅ " : "🏪 ") + o.optString("name");
        }
        items[n] = "➕ أضف متجر";
        items[n + 1] = "✏️ غيّر اسم المتجر المفعّل";
        items[n + 2] = "🗑️ احذف متجر";
        new AlertDialog.Builder(this).setTitle("🏪 المتاجر")
                .setItems(items, (d, i) -> {
                    if (i < n) {
                        org.json.JSONObject o = a.optJSONObject(i);
                        if (o.optString("id").equals(act)) return;
                        new AlertDialog.Builder(this).setTitle("🏪 " + o.optString("name"))
                                .setMessage("تبدّل للمتجر هذا؟\nالفقاعة والطلبات والمتابعة والتقرير كلها بتمشي عليه.\nوإذا فيه طلب شغّال الحين بيوقف.")
                                .setPositiveButton("بدّل", (x, y) -> {
                                    Stores.switchTo(this, o.optString("id"));
                                    toast("🏪 المتجر المفعّل: " + o.optString("name"));
                                    render();
                                })
                                .setNegativeButton("إلغاء", null).show();
                    } else if (i == n) addStore();
                    else if (i == n + 1) renameStore();
                    else removeStore();
                })
                .setNegativeButton("إغلاق", null).show();
    }

    private void addStore() {
        if (!Stores.multi()) {
            new AlertDialog.Builder(this).setTitle("🏪 أكثر من متجر")
                    .setMessage("جوالك ما يدعم حفظ أكثر من دخول للحين. حدّث «عارض الويب» من متجر قوقل بلاي وارجع جرّب.")
                    .setPositiveButton("تمام", null).show();
            return;
        }
        EditText name = input(this, "", "اسم المتجر", false);
        LinearLayout box = column(this);
        box.addView(name, full(this, 48, 4));
        new AlertDialog.Builder(this).setTitle("➕ متجر جديد").setView(box)
                .setPositiveButton("أضف", (d, w) -> {
                    String nm = name.getText().toString().trim();
                    if (nm.isEmpty()) { toast("اكتب اسم المتجر"); return; }
                    String id = Stores.add(this, nm);
                    Stores.switchTo(this, id);
                    render();
                    toast("🏪 سجّل دخولك في سلة لمتجر " + nm);
                    startActivity(new Intent(this, SallaWebActivity.class));
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void renameStore() {
        EditText name = input(this, Stores.activeName(this), "اسم المتجر", false);
        LinearLayout box = column(this);
        box.addView(name, full(this, 48, 4));
        new AlertDialog.Builder(this).setTitle("✏️ اسم المتجر").setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    String nm = name.getText().toString().trim();
                    if (!nm.isEmpty()) { Stores.rename(this, Stores.active(this), nm); render(); }
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void removeStore() {
        org.json.JSONArray a = Stores.all(this);
        String act = Stores.active(this);
        java.util.List<String> ids = new java.util.ArrayList<>(), names = new java.util.ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            if (!o.optString("id").equals(act)) { ids.add(o.optString("id")); names.add(o.optString("name")); }
        }
        if (ids.isEmpty()) { toast("ما فيه متجر ثاني تحذفه (المتجر المفعّل ما ينحذف)"); return; }
        new AlertDialog.Builder(this).setTitle("🗑️ أي متجر تحذف؟")
                .setItems(names.toArray(new String[0]), (d, i) -> new AlertDialog.Builder(this).setTitle("🗑️ " + names.get(i))
                        .setMessage("بيمسح دخوله في سلة وكل إعداداته ورسائله وتقريره ومتابعته من التطبيق.\nالمتجر نفسه في سلة ما يتأثر.")
                        .setPositiveButton("احذف", (x, y) -> { if (Stores.remove(this, ids.get(i))) { toast("انحذف"); render(); } })
                        .setNegativeButton("إلغاء", null).show())
                .setNegativeButton("إلغاء", null).show();
    }

    /** 🏪 Can this phone keep one Salla login per store? (the in-app browser's profiles) */
    private String storesLine() {
        String ver = "";
        try { android.content.pm.PackageInfo pi = android.webkit.WebView.getCurrentWebViewPackage(); if (pi != null) ver = pi.versionName; } catch (Throwable ignored) {}
        boolean ok = false;
        try { ok = androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE); } catch (Throwable ignored) {}
        String v = ver.isEmpty() ? "" : " (المتصفح الداخلي " + ver.split(" ")[0] + ")";
        return ok ? "🏪 ✅ جوالك يدعم أكثر من متجر، كل متجر بدخوله" + v
                : "🏪 ❌ جوالك ما يدعم أكثر من متجر للحين" + v + " — حدّث «عارض الويب» من متجر قوقل بلاي وارجع شيّك";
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
        box.addView(tv(this, "✅ رسالة الطلب المدفوع", 14, INK, true));
        EditText paid = input(this, p.getString("msgTpl", Bubble.DEFAULT_MSG), "", true);
        paid.setMinLines(4);
        box.addView(paid, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "⏳ رسالة الطلب غير المدفوع", 14, INK, true));
        EditText unpaid = input(this, p.getString("msgTplUnpaid", Bubble.DEFAULT_MSG_UNPAID), "", true);
        unpaid.setMinLines(6);
        box.addView(unpaid, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "💵 رسالة الدفع عند الاستلام", 14, INK, true));
        EditText cod = input(this, p.getString("msgTplCod", Bubble.DEFAULT_MSG_COD), "", true);
        cod.setMinLines(4);
        box.addView(cod, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "تنبدل تلقائي: {الاسم} {رقم_الطلب} {المبلغ} {رابط_الدفع} {طرق_الدفع}\nإذا ما انوجد رابط الدفع ينشال سطره. وتشغيلها وإيقافها من 📨.", 12, MUTED, false));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("📩 نص رسائل العميل").setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    String a = paid.getText().toString().trim(), b = unpaid.getText().toString().trim(), cc = cod.getText().toString().trim();
                    p.edit().putString("msgTplCod", cc.isEmpty() ? Bubble.DEFAULT_MSG_COD : cc)
                            .putString("msgTpl", a.isEmpty() ? Bubble.DEFAULT_MSG : a)
                            .putString("msgTplUnpaid", b.isEmpty() ? Bubble.DEFAULT_MSG_UNPAID : b).apply();
                    render();
                })
                .setNeutralButton("النص الأصلي", (d, w) -> { p.edit().remove("msgTpl").remove("msgTplUnpaid").remove("msgTplCod").apply(); render(); })
                .setNegativeButton("إلغاء", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private TextView sendsNote;

    /** 📨 two switches: the thank-you text and the invoice PDF. */
    private void sendsDialog() {
        android.content.SharedPreferences p = Order.prefs(this);
        String[] keys = {"sendConfirm", "sendInvoice"};
        String[] labels = {"📩 رسالة التأكيد والشكر", "🧾 الفاتورة PDF"};
        boolean[] on = new boolean[2];
        for (int i = 0; i < 2; i++) on[i] = p.getBoolean(keys[i], true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("📨 وش يوصل للعميل بعد الطلب؟")
                .setMultiChoiceItems(labels, on, (d, w, yes) -> on[w] = yes)
                .setPositiveButton("حفظ", (d, w) -> {
                    android.content.SharedPreferences.Editor e = p.edit();
                    for (int i = 0; i < 2; i++) e.putBoolean(keys[i], on[i]);
                    e.apply();
                    if (sendsNote != null) sendsNote.setText(Bubble.sendsSummary(this));
                    Toast.makeText(this, (on[0] || on[1]) ? "انحفظ" : "انحفظ — ما بيوصل شي للعميل، الطلب ينشأ في سلة بس", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
