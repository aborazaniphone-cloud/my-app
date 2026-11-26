package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/** One order: read from a shared/copied WhatsApp message, fix anything, then send it to Salla. */
public class OrderActivity extends Activity {
    private Order order;
    private boolean waitingClip;
    private LinearLayout col;
    private EditText name, phone, city, district, shortAddr, location, notes, amount;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        Intent i = getIntent();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            String txt = t == null ? "" : t.toString();
            if (Order.isOurConfirmation(txt)) {
                Toast.makeText(this, "⛔ هذي رسالة التأكيد حقتنا، شارك رسالة الطلب نفسها", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            order = Order.receive(this, txt);
        } else if (i.hasExtra("id")) {
            order = Order.get(this, i.getLongExtra("id", 0));
        } else if (i.getBooleanExtra("manual", false)) {
            order = Order.manual(this);
        } else if (i.getBooleanExtra("clip", false)) {
            waitingClip = true; // Android lets us read the clipboard only once this screen has focus
        }

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        sv.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col = column(this);
        sv.addView(col);
        setContentView(sv);
        if (order != null) render();
        else if (!waitingClip) finish();
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has || !waitingClip) return;
        waitingClip = false;
        String t = "";
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) t = String.valueOf(d.getItemAt(0).coerceToText(this));
        } catch (Exception ignored) {}
        if (t.trim().isEmpty()) {
            Toast.makeText(this, "انسخ رسالة الطلب أول (اضغط عليها مطوّل ← نسخ)", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (Order.isOurConfirmation(t)) {
            Toast.makeText(this, "⛔ هذي رسالة التأكيد حقتنا، انسخ رسالة الطلب نفسها", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        order = Order.receive(this, t);
        render();
    }

    private void render() {
        col.removeAllViews();
        LinearLayout head = card(this);
        head.setBackground(round(this, TEAL, 16));
        head.addView(tv(this, "🧾 " + (order.done ? "طلب مضاف ✅" + (order.sallaNo.isEmpty() ? "" : "  #" + order.sallaNo) : "طلب جديد"), 22, WHITE, true));
        head.addView(tv(this, "راجع البيانات وعدّل اللي يحتاج، بعدين أضفه في سلة.", 13, MINT, false));
        col.addView(head);

        java.util.ArrayList<String> miss = order.missing();
        if (!miss.isEmpty() && !order.done) {
            LinearLayout warn = card(this);
            warn.setBackground(round(this, 0xFFFBE3DE, 16));
            warn.addView(tv(this, "⛔ لا يمكن قبول الطلب: ناقص " + String.join(" و", miss), 15, RED, true));
            warn.addView(tv(this, "إذا باقي البيانات في رسالة ثانية، شاركها أو انسخها واضغط الفقاعة خلال 10 دقايق، وتنضاف لهذا الطلب.", 13, INK, false));
            col.addView(warn);
        }

        LinearLayout opt = card(this);
        amount = field(opt, "💰 المبلغ (ريال)", order.amount);
        amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setHint("اتركه فاضي = سعر المنتج الأصلي");
        boolean ship = order.needsShipping();
        opt.addView(toggle(
                "📦 يحتاج شحن", ship, v -> { collect(); order.ship = "ship"; order.save(this); render(); },
                "🏪 لا يحتاج شحن", !ship, v -> { collect(); order.ship = "pickup"; order.save(this); render(); }));
        boolean paid = order.paid();
        opt.addView(toggle(
                "✅ مدفوع", paid, v -> { collect(); order.pay = "paid"; order.save(this); render(); },
                "⏳ غير مدفوع", !paid, v -> { collect(); order.pay = "unpaid"; order.save(this); render(); }));
        opt.addView(tv(this, (ship ? (order.intl() ? "🌍 شحن دولي " + order.country : "📦 شحن سمسا") : "🏪 بدون شحن") + "  •  "
                + (paid ? "مدفوع كاملًا" : "غير مدفوع + تحويل بنكي")
                + ("auto".equals(order.ship) && "auto".equals(order.pay) ? "  (تلقائي)" : ""), 13, MUTED, false));
        col.addView(opt);

        LinearLayout c = card(this);
        name = field(c, "👤 الاسم", order.name);
        phone = field(c, "📱 الجوال", order.phoneShown());
        phone.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        city = field(c, "🏙️ المدينة", order.city);
        district = field(c, "📍 الحي والعنوان", order.district);
        shortAddr = field(c, "🏷️ العنوان المختصر", order.shortAddr);
        location = field(c, "🗺️ رابط الموقع", order.location);
        notes = field(c, "📝 ملاحظات", order.notes);
        col.addView(c);

        LinearLayout prod = card(this);
        android.content.SharedPreferences p = Order.prefs(this);
        prod.addView(tv(this, "📦 المنتج: " + (order != null && order.intl() ? Store.intlProduct(this) : Store.product(this)) + "   •  السعر " + p.getString("pPrice", "0")
                + "  •  الوزن " + p.getString("pWeight", "1") + "  •  التكلفة " + p.getString("pCost", "0"), 14, INK, false));
        col.addView(prod);

        boolean hasSallaApp = sallaApp() != null;
        if (hasSallaApp)
            col.addView(button(this, "🤖 أضفه في تطبيق سلة تلقائي", TEAL, WHITE, v -> go(true)), full(this, 54, 10));
        col.addView(button(this, "🌐 أضفه في لوحة سلة", hasSallaApp ? TEAL2 : TEAL, WHITE, v -> go(false)), full(this, 54, 8));

        LinearLayout row = new LinearLayout(this);
        row.addView(button(this, order.done ? "↩️ رجّعه غير مضاف" : "✅ تم إضافته", PALE, INK, v -> {
            collect();
            order.done = !order.done;
            order.save(this);
            render();
        }), new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        lp.setMarginStart(dp(this, 8));
        row.addView(button(this, "🗑 حذف", PALE, RED, v -> new AlertDialog.Builder(this).setMessage("تحذف هذا الطلب من التطبيق؟")
                .setPositiveButton("حذف", (d, w) -> { Order.delete(this, order.id); order = null; finish(); })
                .setNegativeButton("لا", null).show()), lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(this, 8);
        col.addView(row, rp);

        LinearLayout raw = card(this);
        raw.addView(tv(this, "الرسالة الأصلية", 13, MUTED, true));
        raw.addView(tv(this, order.raw, 14, INK, false));
        col.addView(raw);
    }

    private EditText field(LinearLayout parent, String label, String value) {
        parent.addView(tv(this, label, 13, MUTED, true));
        EditText e = input(this, value, "", false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(this, 2), 0, dp(this, 8));
        parent.addView(e, p);
        return e;
    }

    private LinearLayout toggle(String a, boolean aOn, View.OnClickListener la, String b, boolean bOn, View.OnClickListener lb) {
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        row.addView(button(this, a, aOn ? TEAL : PALE, aOn ? WHITE : INK, la), p1);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        p2.setMarginStart(dp(this, 8));
        row.addView(button(this, b, bOn ? TEAL : PALE, bOn ? WHITE : INK, lb), p2);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.bottomMargin = dp(this, 8);
        row.setLayoutParams(rp);
        return row;
    }

    private void collect() {
        order.amount = Order.latinDigits(amount.getText().toString()).replaceAll("[^0-9.]", "");
        order.name = name.getText().toString().trim();
        order.setPhone(phone.getText().toString());
        order.city = city.getText().toString().trim();
        order.district = district.getText().toString().trim();
        order.shortAddr = shortAddr.getText().toString().trim().toUpperCase(java.util.Locale.ROOT);
        order.location = location.getText().toString().trim();
        order.notes = notes.getText().toString().trim();
    }

    private void go(boolean app) {
        collect();
        order.save(this);
        java.util.ArrayList<String> miss = order.missing();
        if (!miss.isEmpty()) {
            Toast.makeText(this, "⛔ لا يمكن قبول الطلب: ناقص " + String.join(" و", miss), Toast.LENGTH_LONG).show();
            render();
            return;
        }
        Order.setCurrent(this, order.id);
        if (app) {
            QuickActivity.startInSalla(this, order); // made in Salla inside this app now
            finish();
            return;
        }
        if (false) {
            if (!Bubble.on()) {
                Toast.makeText(this, "شغّل الفقاعة أول من الإعدادات عشان تكتب في تطبيق سلة", Toast.LENGTH_LONG).show();
                startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                return;
            }
            Intent i = getPackageManager().getLaunchIntentForPackage(sallaApp());
            if (i != null) {
                Bubble.autoStart = true;
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                Toast.makeText(this, "🤖 أفتح سلة وأسوي الطلب… لا تلمس الشاشة", Toast.LENGTH_LONG).show();
                finish();
            }
        } else {
            startActivity(new Intent(this, SallaActivity.class).putExtra("id", order.id).putExtra("new", true));
        }
    }

    /** The installed Salla merchant app, whatever its exact package name. */
    private String sallaApp() {
        try {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (android.content.pm.ResolveInfo r : getPackageManager().queryIntentActivities(q, 0))
                if (Bubble.isSalla(r.activityInfo.packageName)) return r.activityInfo.packageName;
        } catch (Exception ignored) {}
        return null;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (order != null && name != null) {
            collect();
            if (order.raw.isEmpty() && order.name.isEmpty() && order.phone.isEmpty() && !order.done) {
                Order.delete(this, order.id); // empty manual order the user backed out of
                if (isFinishing()) order = null;
            } else order.save(this);
        }
    }
}
