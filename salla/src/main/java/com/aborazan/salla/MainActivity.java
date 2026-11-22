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
        header.addView(tv(this, "🧾 طلبات سلة", 26, WHITE, true));
        header.addView(tv(this, "من رسالة الواتساب إلى طلب في سلة", 13, 0xFFBAF3E6, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() { super.onResume(); render(); }

    private void render() {
        list.removeAllViews();

        // ---- setup
        LinearLayout setup = card(this);
        setup.addView(tv(this, "⚙️ التشغيل", 17, INK, true));
        boolean on = Bubble.on();
        setup.addView(tv(this, on ? "✅ الفقاعة شغالة: تطلع في الواتساب وفي تطبيق سلة."
                : "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة طلبات سلة.", 14, on ? OK : MUTED, false));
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
        setup.addView(button(this, "📦 المنتج الافتراضي: " + Order.prefs(this).getString("pName", "تيست"), PALE, INK, v -> editProduct()), full(this, 44, 8));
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
        TextView note = tv(this, "قبل أي بوليصة أشيّك عليه: سمسا داخلي يحتاج 30 ريال، والدولي 60. وبعد كل بوليصة أخصم منه لحالي. عدّله كل ما تشحن المحفظة.", 12, MUTED, false);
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
}
