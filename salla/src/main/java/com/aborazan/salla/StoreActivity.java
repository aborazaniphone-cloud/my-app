package com.aborazan.salla;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.List;

import static com.aborazan.salla.Ui.*;

/** إعدادات متجري: everything that differs from one Salla store to another. */
public class StoreActivity extends Activity {
    private EditText product, intl, price, weight, cost, carrier, bank, costLocal, costIntl, wbMsg;
    private CheckBox invoice, label;
    private final CheckBox[] pay = new CheckBox[Store.PAY_ALL.length];

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.migrate(this);
        getWindow().setStatusBarColor(TEAL);
        SharedPreferences p = Order.prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "⚙️ إعدادات متجري", 24, WHITE, true));
        header.addView(tv(this, "اكتب الأسماء بالضبط مثل ما تطلع في تطبيق سلة", 13, MINT, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        // ---- products
        LinearLayout c1 = card(this);
        c1.addView(tv(this, "📦 المنتج", 17, INK, true));
        product = field(c1, "المنتج الافتراضي *", p.getString("pName", ""), "مثال: طلب واتساب",
                "سوّه مرة وحدة في سلة (تقدر تخفيه عن العملاء). كل طلب ينضاف عليه، وسعره يصير مبلغ الطلب.");
        c1.addView(button(this, "📦 اختر من «منتجاتي»", PALE, INK, v -> startActivity(new android.content.Intent(this, ProductsActivity.class))), full(this, 42, 4));
        intl = field(c1, "منتج الطلبات الدولية (اختياري)", p.getString("pIntl", ""), "فاضي = نفس المنتج الافتراضي", null);
        price = field(c1, "السعر الافتراضي (لو الرسالة ما فيها مبلغ)", p.getString("pPrice", "0"), "0", null);
        weight = field(c1, "الوزن (كجم)", p.getString("pWeight", "1"), "1", null);
        cost = field(c1, "التكلفة", p.getString("pCost", "0"), "0", null);
        col.addView(c1);

        // ---- shipping & payment
        LinearLayout c2 = card(this);
        c2.addView(tv(this, "🚚 الشحن والدفع", 17, INK, true));
        carrier = field(c2, "شركة الشحن", p.getString("carrier", "سمسا"), "سمسا / أرامكس / SPL …",
                "مثل ما تطلع في «خيارات الشحن» بعد ما ينكتب العنوان.");
        bank = field(c2, "الحساب البنكي للطلب المدفوع (اختياري)", p.getString("bankName", ""), "فاضي = أول حساب في القائمة",
                "مثال: مصرف الراجحي");
        c2.addView(tv(this, "طرق الدفع اللي يعلّم عليها في الطلب غير المدفوع:", 13, MUTED, true));
        List<String> on = Arrays.asList(Store.payMethods(this));
        for (int i = 0; i < Store.PAY_ALL.length; i++) {
            pay[i] = new CheckBox(this);
            pay[i].setText(Store.PAY_ALL[i]);
            pay[i].setChecked(on.contains(Store.PAY_ALL[i]));
            c2.addView(pay[i]);
        }
        col.addView(c2);

        // ---- label & invoice
        LinearLayout c3 = card(this);
        c3.addView(tv(this, "🧾 الفاتورة والبوليصة", 17, INK, true));
        invoice = check(c3, "أرسل فاتورة الطلب PDF مع رسالة التأكيد", Store.invoiceOn(this));
        label = check(c3, "زر 📦 «إنشاء + بوليصة» للطلبات المدفوعة اللي تحتاج شحن", Store.labelOn(this));
        costLocal = field(c3, "تكلفة البوليصة (داخلي) بالريال", String.valueOf(Store.costLocal(this)), "30",
                "قبل البوليصة يتأكد إن رصيد المحفظة يكفي، وبعدها يخصمها منه.");
        costIntl = field(c3, "تكلفة البوليصة (دولي) بالريال", String.valueOf(Store.costIntl(this)), "60", null);
        costLocal.setInputType(InputType.TYPE_CLASS_NUMBER);
        costIntl.setInputType(InputType.TYPE_CLASS_NUMBER);
        wbMsg = field(c3, "رسالة البوليصة للعميل", p.getString("wbMsg", Bubble.DEFAULT_WB_MSG), "", "تنبدل: {الاسم} {رقم_الطلب}");
        wbMsg.setMinLines(2);
        col.addView(c3);

        col.addView(button(this, "💾 حفظ", TEAL, WHITE, v -> save()), full(this, 50, 12));
        setContentView(root);
    }

    @Override protected void onRestart() { // back from «منتجاتي» (⭐ / 🌍 chosen there)
        super.onRestart();
        SharedPreferences p = Order.prefs(this);
        product.setText(p.getString("pName", ""));
        intl.setText(p.getString("pIntl", ""));
        price.setText(p.getString("pPrice", "0"));
    }

    private EditText field(LinearLayout parent, String title, String value, String hint, String note) {
        parent.addView(tv(this, title, 13, INK, true));
        EditText e = input(this, value, hint, false);
        parent.addView(e, full(this, 48, 2));
        if (note != null) parent.addView(tv(this, note, 12, MUTED, false));
        return e;
    }

    private CheckBox check(LinearLayout parent, String text, boolean value) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setChecked(value);
        parent.addView(c);
        return c;
    }

    private static int num(EditText e, int dflt) {
        try { return Integer.parseInt(Order.latinDigits(e.getText().toString()).replaceAll("[^0-9]", "")); } catch (Exception x) { return dflt; }
    }

    private void save() {
        String name = product.getText().toString().trim();
        if (name.isEmpty()) { Toast.makeText(this, "اكتب اسم المنتج الافتراضي", Toast.LENGTH_LONG).show(); product.requestFocus(); return; }
        StringBuilder methods = new StringBuilder();
        for (int i = 0; i < pay.length; i++) if (pay[i].isChecked()) methods.append(methods.length() == 0 ? "" : ",").append(Store.PAY_ALL[i]);
        if (methods.length() == 0) { Toast.makeText(this, "اختر طريقة دفع وحدة على الأقل", Toast.LENGTH_LONG).show(); return; }
        String wb = wbMsg.getText().toString().trim();
        Order.prefs(this).edit()
                .putString("pName", name)
                .putString("pIntl", intl.getText().toString().trim())
                .putString("pPrice", price.getText().toString().trim())
                .putString("pWeight", weight.getText().toString().trim())
                .putString("pCost", cost.getText().toString().trim())
                .putString("carrier", carrier.getText().toString().trim())
                .putString("bankName", bank.getText().toString().trim())
                .putString("payMethods", methods.toString())
                .putBoolean("invoiceOn", invoice.isChecked())
                .putBoolean("labelOn", label.isChecked())
                .putInt("costLocal", num(costLocal, 30))
                .putInt("costIntl", num(costIntl, 60))
                .putString("wbMsg", wb.isEmpty() ? Bubble.DEFAULT_WB_MSG : wb)
                .putBoolean("storeDone", true)
                .apply();
        Toast.makeText(this, "✅ انحفظت إعدادات متجرك", Toast.LENGTH_SHORT).show();
        finish();
    }
}
