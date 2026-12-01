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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.aborazan.salla.Ui.*;

/**
 * 📋 المتابعة: four lists read from Salla inside the app —
 * 🔔 بإنتظار الدفع (a reminder with the payment link), 📦 جاري التوصيل (the tracking number),
 * 🛒 السلات المتروكة (his own message, he presses send), 👀 بإنتظار المراجعة (a daily reminder).
 * Each list is folded until he opens it; whoever was already sent to drops out of it.
 */
public class FollowActivity extends Activity {
    private LinearLayout list;
    private static final Set<String> shown = new HashSet<>(); // the lists he opened (kept while the app runs)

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
        list.addView(tv(this, "القوائم تنقرى من سلة داخل التطبيق (لازم تكون مسجّل فيها). كل تحديث يمسح القديم ويجيب الجديد.", 13, MUTED, false));
        payCard();
        trackCard();
        cartsCard();
        reviewCard();
        list.addView(button(this, "✏️ نصوص الرسائل", PALE, INK, v -> editMessages()), full(this, 46, 12));
    }

    private void open(Intent i) { startActivity(i.setClass(this, SallaWebActivity.class)); }

    private void refresh(String kind) { open(new Intent().putExtra("follow", kind)); }

    /** Title, when it was read, how many are left; 🔄 read again, 📂 show / hide, 🗑️ clear. Returns true if the list is open. */
    private boolean head(LinearLayout c, String title, String kind, int left, int sent) {
        c.addView(tv(this, title, 17, INK, true));
        int n = Follow.list(this, kind).optInt("count", -1);
        String err = Follow.err(this, kind);
        long at = Follow.at(this, kind);
        StringBuilder sub = new StringBuilder(Follow.when(at));
        if (at > 0) {
            if (n >= 0 && !Follow.CARTS.equals(kind)) sub.append(" — في سلة: ").append(n);
            sub.append(" — باقي: ").append(left);
            if (sent > 0) sub.append(" — ✅ انرسل لـ ").append(sent);
        }
        c.addView(tv(this, sub + (err.isEmpty() ? "" : "\n⛔ " + err), 13, err.isEmpty() ? MUTED : RED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        boolean open = shown.contains(kind);
        row.addView(button(this, "🔄 حدّث", PALE, TEAL, v -> refresh(kind)), weight());
        if (left > 0) row.addView(button(this, open ? "📁 أخفِ" : "📂 اعرض (" + left + ")", PALE, INK, v -> {
            if (!shown.remove(kind)) shown.add(kind);
            render();
        }), weight());
        if (at > 0) row.addView(button(this, "🗑️ امسح", PALE, RED, v -> {
            Follow.clearList(this, kind);
            shown.remove(kind);
            render();
        }), weight());
        c.addView(row, full(this, 42, 6));
        return open && left > 0;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        return p;
    }

    // ------------------------------------------------------------------ 🔔 بإنتظار الدفع

    private void payCard() {
        LinearLayout c = card(this);
        JSONArray rows = Follow.list(this, Follow.PAY).optJSONArray("rows");
        List<JSONObject> left = new ArrayList<>();
        int sent = 0;
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            if (Follow.today(Follow.sentAt(this, Follow.PAY, r.optString("no")))) sent++; else left.add(r);
        }
        boolean open = head(c, "🔔 بإنتظار الدفع", Follow.PAY, left.size(), sent);
        if (open) {
            final List<CheckBox> boxes = new ArrayList<>();
            final List<String> nos = new ArrayList<>();
            for (JSONObject r : left) {
                CheckBox cb = new CheckBox(this);
                cb.setText("#" + r.optString("no") + " — " + r.optString("name") + (r.optString("amount").isEmpty() ? "" : " — " + r.optString("amount") + " ريال")
                        + (r.optString("ago").isEmpty() ? "" : "\n" + r.optString("ago")));
                cb.setTextSize(14);
                c.addView(cb);
                boxes.add(cb);
                nos.add(r.optString("no"));
            }
            c.addView(button(this, "☑️ حدد الكل", PALE, INK, v -> { boolean all = true; for (CheckBox x : boxes) all &= x.isChecked(); for (CheckBox x : boxes) x.setChecked(!all); }), full(this, 40, 8));
            c.addView(button(this, "📤 ذكّر المحددين في الواتساب", TEAL, WHITE, v -> {
                JSONArray pick = new JSONArray();
                for (int k = 0; k < boxes.size(); k++) if (boxes.get(k).isChecked()) pick.put(nos.get(k));
                if (pick.length() == 0) { Toast.makeText(this, "حدد طلب واحد على الأقل", Toast.LENGTH_SHORT).show(); return; }
                confirm("🔔 تذكير الدفع", "بيفتح كل طلب في سلة، ياخذ رابط الدفع، ويرسل للعميل رسالة في الواتساب (الفقاعة تضغط إرسال).\n\nالعدد: " + pick.length()
                                + "\nالعميل اللي له أكثر من طلب توصله رسالة وحدة.\nواللي انرسل له ينشال من القائمة لين بكرة.",
                        () -> open(new Intent().putExtra("follow", Follow.PAY).putExtra("followNos", pick.toString())));
            }), full(this, 46, 6));
        }
        list.addView(c);
    }

    // ------------------------------------------------------------------ 📦 جاري التوصيل

    private void trackCard() {
        LinearLayout c = card(this);
        JSONArray rows = Follow.list(this, Follow.TRACK).optJSONArray("rows");
        List<JSONObject> left = new ArrayList<>();
        int sent = 0;
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            if (Follow.sentAt(this, Follow.TRACK, r.optString("no")) > 0) sent++; else left.add(r);
        }
        boolean open = head(c, "📦 أرقام التتبع (جاري التوصيل)", Follow.TRACK, left.size(), sent);
        if (open) {
            for (int i = 0; i < left.size() && i < 30; i++)
                c.addView(tv(this, "⬜ #" + left.get(i).optString("no") + " — " + left.get(i).optString("name"), 14, INK, false));
            if (left.size() > 30) c.addView(tv(this, "… و" + (left.size() - 30) + " غيرها", 13, MUTED, false));
        }
        if (!left.isEmpty()) {
            final JSONArray batch = new JSONArray();
            for (int k = 0; k < left.size() && k < 20; k++) batch.put(left.get(k).optString("no"));
            c.addView(button(this, "📤 أرسل رقم التتبع لـ " + batch.length() + " عميل", TEAL, WHITE, v ->
                    confirm("📦 أرقام التتبع", "بيفتح كل طلب في سلة، ياخذ رقم التتبع، ويرسله للعميل في الواتساب (الفقاعة تضغط إرسال).\n\nالعدد: " + batch.length()
                                    + (left.size() > 20 ? "\n(الباقي " + (left.size() - 20) + " في المرة الجاية)" : "") + "\nاللي انرسل له ينشال من القائمة وما يتكرر عليه.",
                            () -> open(new Intent().putExtra("follow", Follow.TRACK).putExtra("followNos", batch.toString())))), full(this, 46, 8));
        } else if (Follow.at(this, Follow.TRACK) > 0) c.addView(tv(this, "✅ كلهم وصلهم رقم التتبع.", 14, OK, false));
        list.addView(c);
    }

    // ------------------------------------------------------------------ 🛒 السلات المتروكة

    private void cartsCard() {
        LinearLayout c = card(this);
        JSONArray rows = Follow.list(this, Follow.CARTS).optJSONArray("rows");
        List<JSONObject> left = new ArrayList<>();
        int sent = 0;
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            if (Follow.sentAt(this, Follow.CARTS, r.optString("name")) > 0) sent++; else left.add(r);
        }
        boolean open = head(c, "🛒 السلات المتروكة", Follow.CARTS, left.size(), sent);
        if (open) {
            c.addView(tv(this, "اضغط على العميل: يجيب جواله من سلة ويفتح محادثته والرسالة مكتوبة، وأنت تضغط إرسال. ولما ترجع يسألك: أرسلت؟", 12, MUTED, false));
            for (int i = 0; i < left.size() && i < 40; i++) {
                JSONObject r = left.get(i);
                final int idx = r.optInt("i", i);
                final String name = r.optString("name"), amount = r.optString("amount");
                String t = (name.isEmpty() ? "(بدون اسم)" : name) + (amount.isEmpty() ? "" : " — " + amount + " ريال")
                        + (r.optString("ago").isEmpty() ? "" : " — " + r.optString("ago")) + (r.optString("status").isEmpty() ? "" : "\n" + r.optString("status"));
                c.addView(button(this, t, PALE, INK, v -> {
                    Follow.p(this).edit().putString("cartAmount", amount).apply();
                    open(new Intent().putExtra("follow", "cart").putExtra("cartIdx", idx).putExtra("cartName", name));
                }), full(this, 58, 6));
            }
        }
        list.addView(c);
    }

    // ------------------------------------------------------------------ 👀 بإنتظار المراجعة

    private void reviewCard() {
        LinearLayout c = card(this);
        JSONArray rows = Follow.list(this, Follow.REVIEW).optJSONArray("rows");
        int n = rows == null ? 0 : rows.length();
        boolean open = head(c, "👀 بإنتظار المراجعة", Follow.REVIEW, n, 0);
        if (open) for (int i = 0; i < n && i < 40; i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r != null) c.addView(tv(this, "#" + r.optString("no") + " — " + r.optString("name") + (r.optString("amount").isEmpty() ? "" : " — " + r.optString("amount") + " ريال"), 14, INK, false));
        }
        c.addView(button(this, "👀 افتحها في سلة", TEAL, WHITE, v -> refresh(Follow.REVIEW_OPEN)), full(this, 44, 6));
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
