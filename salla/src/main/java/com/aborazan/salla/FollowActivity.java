package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import static com.aborazan.salla.Ui.*;

/**
 * 📋 المتابعة: four lists read from Salla inside the app —
 * 🔔 بإنتظار الدفع (a reminder with the payment link), 📦 جاري التوصيل (the tracking number),
 * 🛒 السلات المتروكة (his own message, he presses send), 👀 بإنتظار المراجعة (a daily reminder).
 */
public class FollowActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        list = column(this);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(list);
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); render(); }

    private void render() {
        list.removeAllViews();
        list.addView(tv(this, "📋 المتابعة", 22, TEAL, true));
        list.addView(tv(this, "القوائم تنقرى من سلة داخل التطبيق (لازم تكون مسجّل فيها). اضغط «🔄 حدّث» وارجع هنا.", 13, MUTED, false));
        payCard();
        trackCard();
        cartsCard();
        reviewCard();
        list.addView(button(this, "✏️ نصوص الرسائل", PALE, INK, v -> editMessages()), full(this, 46, 12));
    }

    private void open(Intent i) { startActivity(i.setClass(this, SallaWebActivity.class)); }

    private void refresh(String kind) { open(new Intent().putExtra("follow", kind)); }

    private TextView head(LinearLayout c, String title, String kind) {
        c.addView(tv(this, title, 17, INK, true));
        JSONObject l = Follow.list(this, kind);
        int n = l.optInt("count", -1);
        String err = Follow.err(this, kind);
        String sub = Follow.when(Follow.at(this, kind)) + (n >= 0 && !Follow.CARTS.equals(kind) ? " — العدد في سلة: " + n : "");
        TextView t = tv(this, sub + (err.isEmpty() ? "" : "\n⛔ " + err), 13, err.isEmpty() ? MUTED : RED, false);
        c.addView(t);
        c.addView(button(this, "🔄 حدّث من سلة", PALE, TEAL, v -> refresh(kind)), full(this, 42, 6));
        return t;
    }

    // ------------------------------------------------------------------ 🔔 بإنتظار الدفع

    private void payCard() {
        LinearLayout c = card(this);
        head(c, "🔔 بإنتظار الدفع", Follow.PAY);
        JSONArray rows = Follow.list(this, Follow.PAY).optJSONArray("rows");
        final List<CheckBox> boxes = new ArrayList<>();
        final List<String> nos = new ArrayList<>();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            String no = r.optString("no");
            boolean done = Follow.today(Follow.sentAt(this, Follow.PAY, no));
            CheckBox cb = new CheckBox(this);
            cb.setText("#" + no + " — " + r.optString("name") + (r.optString("amount").isEmpty() ? "" : " — " + r.optString("amount") + " ريال")
                    + (r.optString("ago").isEmpty() ? "" : "\n" + r.optString("ago")) + (done ? "  ✅ ذكّرته اليوم" : ""));
            cb.setTextSize(14);
            cb.setEnabled(!done);
            c.addView(cb);
            if (!done) { boxes.add(cb); nos.add(no); }
        }
        if (rows == null || rows.length() == 0) { c.addView(tv(this, "ما فيه طلبات في القائمة.", 14, MUTED, false)); list.addView(c); return; }
        if (!boxes.isEmpty()) {
            c.addView(button(this, "☑️ حدد الكل", PALE, INK, v -> { boolean all = true; for (CheckBox x : boxes) all &= x.isChecked(); for (CheckBox x : boxes) x.setChecked(!all); }), full(this, 40, 8));
            c.addView(button(this, "📤 ذكّر المحددين في الواتساب", TEAL, WHITE, v -> {
                JSONArray pick = new JSONArray();
                for (int k = 0; k < boxes.size(); k++) if (boxes.get(k).isChecked()) pick.put(nos.get(k));
                if (pick.length() == 0) { Toast.makeText(this, "حدد طلب واحد على الأقل", Toast.LENGTH_SHORT).show(); return; }
                confirm("🔔 تذكير الدفع", "بيفتح كل طلب في سلة، ياخذ رابط الدفع، ويرسل للعميل رسالة في الواتساب (الفقاعة تضغط إرسال).\n\nالعدد: " + pick.length() + "\nكل عميل ياخذ تذكير واحد في اليوم.",
                        () -> open(new Intent().putExtra("follow", Follow.PAY).putExtra("followNos", pick.toString())));
            }), full(this, 46, 6));
        }
        list.addView(c);
    }

    // ------------------------------------------------------------------ 📦 جاري التوصيل

    private void trackCard() {
        LinearLayout c = card(this);
        head(c, "📦 أرقام التتبع (جاري التوصيل)", Follow.TRACK);
        JSONArray rows = Follow.list(this, Follow.TRACK).optJSONArray("rows");
        final JSONArray todo = new JSONArray();
        int shown = 0;
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            String no = r.optString("no");
            boolean sent = Follow.sentAt(this, Follow.TRACK, no) > 0;
            if (!sent) todo.put(no);
            if (shown++ < 30) c.addView(tv(this, (sent ? "✅ " : "⬜ ") + "#" + no + " — " + r.optString("name"), 14, sent ? OK : INK, false));
        }
        if (rows == null || rows.length() == 0) { c.addView(tv(this, "ما فيه طلبات في القائمة.", 14, MUTED, false)); list.addView(c); return; }
        if (shown > 30) c.addView(tv(this, "… و" + (shown - 30) + " غيرها", 13, MUTED, false));
        if (todo.length() > 0) {
            final JSONArray batch = new JSONArray();
            for (int k = 0; k < todo.length() && k < 20; k++) batch.put(todo.optString(k));
            c.addView(button(this, "📤 أرسل رقم التتبع لـ " + batch.length() + " عميل", TEAL, WHITE, v ->
                    confirm("📦 أرقام التتبع", "بيفتح كل طلب في سلة، ياخذ رقم التتبع، ويرسله للعميل في الواتساب (الفقاعة تضغط إرسال).\n\nالعدد: " + batch.length()
                                    + (todo.length() > 20 ? "\n(الباقي " + (todo.length() - 20) + " في المرة الجاية)" : "") + "\nاللي انرسل له ما يتكرر عليه.",
                            () -> open(new Intent().putExtra("follow", Follow.TRACK).putExtra("followNos", batch.toString())))), full(this, 46, 8));
        } else c.addView(tv(this, "✅ كلهم وصلهم رقم التتبع.", 14, OK, false));
        list.addView(c);
    }

    // ------------------------------------------------------------------ 🛒 السلات المتروكة

    private void cartsCard() {
        LinearLayout c = card(this);
        head(c, "🛒 السلات المتروكة", Follow.CARTS);
        JSONArray rows = Follow.list(this, Follow.CARTS).optJSONArray("rows");
        if (rows == null || rows.length() == 0) { c.addView(tv(this, "ما فيه سلات في القائمة.", 14, MUTED, false)); list.addView(c); return; }
        c.addView(tv(this, "اضغط على العميل: يجيب جواله من سلة ويفتح محادثته والرسالة مكتوبة، وأنت تضغط إرسال.", 12, MUTED, false));
        for (int i = 0; i < rows.length() && i < 40; i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            final int idx = r.optInt("i", i);
            final String name = r.optString("name"), amount = r.optString("amount");
            boolean sent = Follow.sentAt(this, Follow.CARTS, name) > 0;
            String t = (sent ? "✅ " : "") + (name.isEmpty() ? "(بدون اسم)" : name) + (amount.isEmpty() ? "" : " — " + amount + " ريال")
                    + (r.optString("ago").isEmpty() ? "" : " — " + r.optString("ago")) + (r.optString("status").isEmpty() ? "" : "\n" + r.optString("status"));
            c.addView(button(this, t, sent ? CREAM : PALE, INK, v -> {
                Follow.p(this).edit().putString("cartAmount", amount).apply();
                open(new Intent().putExtra("follow", "cart").putExtra("cartIdx", idx).putExtra("cartName", name));
            }), full(this, 58, 6));
        }
        list.addView(c);
    }

    // ------------------------------------------------------------------ 👀 بإنتظار المراجعة

    private void reviewCard() {
        LinearLayout c = card(this);
        c.addView(tv(this, "👀 بإنتظار المراجعة", 17, INK, true));
        int n = Follow.list(this, Follow.REVIEW).optInt("count", -1);
        c.addView(tv(this, (n >= 0 ? "آخر عدد: " + n + " — " : "") + Follow.when(Follow.at(this, Follow.REVIEW)), 13, MUTED, false));
        c.addView(button(this, "👀 افتحها في سلة", TEAL, WHITE, v -> refresh(Follow.REVIEW)), full(this, 44, 6));
        CheckBox on = new CheckBox(this);
        on.setText("⏰ ذكّرني كل يوم الساعة " + Follow.time(this));
        on.setTextSize(14);
        on.setChecked(Follow.alarmOn(this));
        on.setOnCheckedChangeListener((x, yes) -> {
            Follow.setAlarm(this, yes, Follow.hour(this), Follow.minute(this));
            if (yes && android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 8);
        });
        c.addView(on);
        c.addView(button(this, "🕘 غيّر الساعة", PALE, INK, v -> new android.app.TimePickerDialog(this, (tp, h, m) -> {
            Follow.setAlarm(this, Follow.alarmOn(this), h, m);
            render();
        }, Follow.hour(this), Follow.minute(this), false).show()), full(this, 40, 4));
        list.addView(c);
    }

    // ------------------------------------------------------------------ ✏️ the messages

    private void editMessages() {
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.addView(tv(this, "الكلمات اللي بين { } تنبدل لحالها: {الاسم} {رقم} {المبلغ} {الرابط} {الشركة} {التتبع} {رابط_التتبع}. والسطر اللي قيمته فاضية ينشال.", 12, MUTED, false));
        box.addView(tv(this, "🔔 تذكير الدفع", 14, INK, true));
        EditText pay = input(this, Follow.template(this, Follow.PAY), "", true);
        box.addView(pay);
        box.addView(tv(this, "📦 رقم التتبع", 14, INK, true));
        EditText track = input(this, Follow.template(this, Follow.TRACK), "", true);
        box.addView(track);
        box.addView(tv(this, "🛒 السلة المتروكة", 14, INK, true));
        EditText cart = input(this, Follow.template(this, Follow.CARTS), "", true);
        box.addView(cart);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("✏️ نصوص الرسائل").setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    Follow.setTemplate(this, Follow.PAY, pay.getText().toString());
                    Follow.setTemplate(this, Follow.TRACK, track.getText().toString());
                    Follow.setTemplate(this, Follow.CARTS, cart.getText().toString());
                    Toast.makeText(this, "✅ حفظت", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("رجّع الأصل", (d, w) -> {
                    Follow.setTemplate(this, Follow.PAY, ""); Follow.setTemplate(this, Follow.TRACK, ""); Follow.setTemplate(this, Follow.CARTS, "");
                    Toast.makeText(this, "رجعت النصوص الأصلية", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void confirm(String title, String msg, Runnable go) {
        if (!Bubble.on()) { Toast.makeText(this, "⚠️ الفقاعة مطفية — شغّلها أول عشان تضغط إرسال", Toast.LENGTH_LONG).show(); return; }
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setPositiveButton("ابدأ", (d, w) -> go.run())
                .setNegativeButton("إلغاء", null).show();
    }
}
