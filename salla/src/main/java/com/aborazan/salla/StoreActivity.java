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
    private EditText product, intl, price, weight, cost, carrier, bank, intlTypes, intlPostal, staff, storeEn, maxFee, storeAddr, intlCarrier, claude;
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
        intl = field(c1, "منتج الطلبات الدولية (اختياري)", p.getString("pIntl", ""), "فاضي = نفس المنتج الافتراضي", null);
        price = field(c1, "السعر الافتراضي (لو الرسالة ما فيها مبلغ)", p.getString("pPrice", "0"), "0", null);
        weight = field(c1, "الوزن (كجم)", p.getString("pWeight", "1"), "1", null);
        cost = field(c1, "التكلفة", p.getString("pCost", "0"), "0", null);
        col.addView(c1);

        // ---- international orders (DHL)
        LinearLayout c3 = card(this);
        c3.addView(tv(this, "🌍 الطلبات الدولية (طلب دولي + أرقام)", 17, INK, true));
        c3.addView(tv(this, "المنتجات تتبدل بـ«منتج الطلبات الدولية» فوق بنفس المجموع، وتنصدر البوليصة، وتوصلك الأوراق على رقمك.", 12, MUTED, false));
        intlTypes = field(c3, "نوع المنتجات في البوليصة", p.getString("intlTypes", "Oud sample"), "Oud sample", null);
        intlCarrier = field(c3, "شركة الشحن الدولية (لو الرسالة ما فيها شركة)", p.getString("intlCarrier", "سمسا"), "سمسا / أرامكس / DHL / اسألني",
                "لو الرسالة فيها شركة ياخذها هي. «اسألني» = يسألك كل مرة.");
        intlPostal = field(c3, "الرمز البريدي لو العنوان ما فيه", p.getString("intlPostal", "00000"), "00000", null);
        staff = field(c3, "رقم الواتساب اللي توصله الأوراق *", p.getString("staffPhone", ""), "05xxxxxxxx", "البوليصة والفاتورة وقائمة المنتجات — ما يوصل العميل شي.");
        maxFee = field(c3, "أعلى رسوم للبوليصة (ريال)", p.getString("intlMaxFee", "100"), "100", "لو رسوم إصدار البوليصة أكثر منها ما يصدرها ويقول لك — 0 = بدون حد.");
        storeEn = field(c3, "اسم المتجر بالإنجليزي (في الفاتورة)", p.getString("storeEn", ""), "Al Nawar Perfumes", "الفاتورة الدولية تنرسل بالإنجليزي — فاضي = يبقى الاسم مثل ما هو.");
        storeAddr = field(c3, "عنوان المتجر بالإنجليزي (في الفاتورة)", p.getString("storeAddrEn", "Jeddah, Saudi Arabia"), "Jeddah, Saudi Arabia", "فاضي = يبقى عنوان المتجر مثل ما هو.");
        col.addView(c3);

        // ---- shipping & payment
        LinearLayout c2 = card(this);
        c2.addView(tv(this, "🚚 الشحن والدفع", 17, INK, true));
        carrier = field(c2, "شركة الشحن (لو الرسالة ما فيها شركة)", p.getString("carrier", "سمسا"), "سمسا / أرامكس / DHL / اسألني",
                "مثل ما تطلع في «خيارات الشحن» بعد ما ينكتب العنوان. لو الرسالة فيها شركة ياخذها هي. «اسألني» = يسألك كل مرة. ولو الشركة مو موجودة في سلة للطلب يوقف ويقولك."); 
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

        // ---- support
        LinearLayout c4 = card(this);
        c4.addView(tv(this, "🛟 الدعم", 17, INK, true));
        claude = field(c4, "رابط محادثة كلود", NoticeActivity.claudeLink(this), NoticeActivity.CLAUDE_DEF,
                "زر «📤 أرسل لكلود» تحت رسالة الخطأ يفتح هالمحادثة والسجل منسوخ — الصقه وأرسل.");
        col.addView(c4);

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
        Order.prefs(this).edit()
                .putString("pName", name)
                .putString("pIntl", intl.getText().toString().trim())
                .putString("pPrice", price.getText().toString().trim())
                .putString("pWeight", weight.getText().toString().trim())
                .putString("pCost", cost.getText().toString().trim())
                .putString("carrier", carrier.getText().toString().trim())
                .putString("intlCarrier", intlCarrier.getText().toString().trim())
                .putString("intlTypes", intlTypes.getText().toString().trim())
                .putString("intlPostal", intlPostal.getText().toString().trim())
                .putString("staffPhone", staff.getText().toString().trim())
                .putString("storeEn", storeEn.getText().toString().trim())
                .putString("intlMaxFee", maxFee.getText().toString().trim())
                .putString("storeAddrEn", storeAddr.getText().toString().trim())
                .putString("bankName", bank.getText().toString().trim())
                .putString("payMethods", methods.toString())
                .putBoolean("storeDone", true)
                .apply();
        getSharedPreferences("support", MODE_PRIVATE).edit().putString("claude", claude.getText().toString().trim()).apply();
        Toast.makeText(this, "✅ انحفظت إعدادات متجرك", Toast.LENGTH_SHORT).show();
        finish();
    }
}
