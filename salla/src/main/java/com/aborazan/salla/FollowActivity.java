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
        printCard();
        list.addView(button(this, "✏️ نصوص الرسائل", PALE, INK, v -> editMessages()), full(this, 46, 12));
        list.addView(button(this, "🔢 الحد اليومي: " + Follow.cap(this) + " — أرسلت اليوم " + Follow.sentToday(this), PALE, INK, v -> editCap()), full(this, 46, 6));
    }

    private void open(Intent i) { startActivity(i.setClass(this, SallaWebActivity.class)); }

    private void refresh(String kind) { open(new Intent().putExtra("follow", kind)); }

    /** Title, when it was read, how many are left; 🔄 read again, 📂 show / hide, 🗑️ clear. Returns true if the list is open. */
    private boolean head(LinearLayout c, String title, String kind, int left, int sent) {
        c.addView(tv(this, title, 17, INK, true));
        int n = Follow.list(this, kind).optInt("count", -1);
        String err = Follow.err(this, kind);
        long at = Follow.at(this, kind);
        boolean ranged = !Follow.CARTS.equals(kind);
        StringBuilder sub = new StringBuilder(Follow.when(at));
        if (ranged) sub.append(" — 📅 ").append(Follow.daysName(Follow.days(this, kind)));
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
        if (ranged) c.addView(button(this, "📅 المدة: " + Follow.daysName(Follow.days(this, kind)), PALE, INK, v -> pickDays(kind)), full(this, 40, 4));
        return open && left > 0;
    }

    private void pickDays(String kind) {
        String[] names = new String[Follow.DAYS.length];
        for (int i = 0; i < names.length; i++) names[i] = Follow.daysName(Follow.DAYS[i]);
        new AlertDialog.Builder(this).setTitle("📅 من متى يقرأ الطلبات؟")
                .setItems(names, (d, i) -> {
                    Follow.setDays(this, kind, Follow.DAYS[i]);
                    new AlertDialog.Builder(this).setMessage("✅ صارت المدة: " + names[i] + "\nأحدّث القائمة الحين؟")
                            .setPositiveButton("🔄 حدّث", (x, y) -> refresh(kind))
                            .setNegativeButton("بعدين", (x, y) -> render()).show();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        return p;
    }

    // ------------------------------------------------------------------ 🔔 الدفع، 📦 التتبع، 👀 المراجعة: one list with checkboxes

    private void payCard() {
        pickCard("🔔 بإنتظار الدفع", Follow.PAY, "📤 ذكّر المحددين في الواتساب",
                "بيفتح كل طلب في سلة، ياخذ رابط الدفع، ويرسل للعميل رسالة في الواتساب (الفقاعة تضغط إرسال).\nالعميل اللي له أكثر من طلب توصله رسالة وحدة.\nواللي انرسل له ينشال من القائمة لين بكرة.");
    }

    private void trackCard() {
        pickCard("📦 أرقام التتبع (جاري التوصيل)", Follow.TRACK, "📤 أرسل رقم التتبع للمحددين",
                "بيفتح كل طلب في سلة، ياخذ رقم التتبع، ويرسله للعميل في الواتساب (الفقاعة تضغط إرسال).\nواللي انرسل له ينشال من القائمة وما يتكرر عليه.");
    }

    /** Sent already? Payment and review: today (again tomorrow). Tracking: ever. */
    private boolean sent(String kind, String no) {
        long t = Follow.sentAt(this, kind, no);
        return Follow.TRACK.equals(kind) ? t > 0 : Follow.today(t);
    }

    private void pickCard(String title, String kind, String sendLabel, String explain) {
        LinearLayout c = card(this);
        JSONArray rows = Follow.list(this, kind).optJSONArray("rows");
        List<JSONObject> left = new ArrayList<>();
        int done = 0, days = Follow.days(this, kind);
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            // 📅 the range applies on screen too (a list read with a longer range): older ones, or of unknown age, hidden
            if (days > 0 && r.has("age") && (r.optDouble("age", -1) < 0 || r.optDouble("age", -1) > days)) continue;
            if (sent(kind, r.optString("no"))) done++; else left.add(r);
        }
        boolean open = head(c, title, kind, left.size(), done);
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
            c.addView(button(this, sendLabel, TEAL, WHITE, v -> {
                JSONArray pick = new JSONArray();
                for (int k = 0; k < boxes.size(); k++) if (boxes.get(k).isChecked()) pick.put(nos.get(k));
                if (pick.length() == 0) { Toast.makeText(this, "حدد طلب واحد على الأقل", Toast.LENGTH_SHORT).show(); return; }
                String warn = pick.length() > 20 ? "\n\n⚠️ العدد كبير (" + pick.length() + ")، بياخذ وقت تقريباً " + (pick.length() * 40 / 60) + " دقيقة. خل الجوال شغال." : "";
                confirm(title, explain + "\n\nالعدد: " + pick.length() + warn,
                        () -> open(new Intent().putExtra("follow", kind).putExtra("followNos", pick.toString())));
            }), full(this, 46, 6));
        }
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

    // ---- 🏷 the «بإنتظار المراجعة» orders: labels issued (sent to the customer or not), or printed with their invoices for the warehouse (17.84)
    private void labelsPart(LinearLayout c) {
        JSONArray rows = Follow.list(this, Follow.REVIEW).optJSONArray("rows");
        if (rows == null || rows.length() == 0) return;
        TextView h = tv(this, "🏷 البوليصات والطباعة", 16, INK, true);
        h.setPadding(0, dp(this, 16), 0, dp(this, 4));
        c.addView(h);
        c.addView(tv(this, "حدد الطلبات، واختر وش تبي. الملف للطباعة يروح لرقم الأوراق (إعدادات متجري)، وإذا ما فيه رقم ينفتح عندك.", 12, MUTED, false));
        final List<CheckBox> boxes = new ArrayList<>();
        final List<String> nos = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            int lbl = r.optInt("lbl", -1);
            CheckBox cb = new CheckBox(this);
            cb.setText("#" + r.optString("no") + " — " + r.optString("name") + (r.optString("amount").isEmpty() ? "" : " — " + r.optString("amount") + " ريال")
                    + (lbl == 1 ? "\n✅ البوليصة صادرة" : lbl == 0 ? "\n⬜ البوليصة ما صدرت" : "") + (r.optBoolean("cod") ? " • عند الاستلام" : ""));
            cb.setTextSize(14);
            c.addView(cb);
            boxes.add(cb);
            nos.add(r.optString("no"));
        }
        c.addView(button(this, "☑️ حدد الكل", PALE, INK, v -> { boolean all = true; for (CheckBox x : boxes) all &= x.isChecked(); for (CheckBox x : boxes) x.setChecked(!all); }), full(this, 40, 8));
        final CheckBox send = new CheckBox(this);
        send.setText("📤 أرسل للعميل بعد البوليصة (التأكيد والفاتورة والبوليصة حسب إعداداتك)");
        send.setTextSize(14);
        send.setChecked(false);   // never by itself: he ticks it when he wants the customer to get them
        c.addView(send);
        c.addView(button(this, "🏷 طلّع البوليصة للمحددين", TEAL, WHITE, v -> labelsGo(boxes, nos, send.isChecked() ? SallaWebActivity.RV_SEND : SallaWebActivity.RV_ISSUE)), full(this, 46, 6));
        c.addView(button(this, "🖨️ اطبع البوليصات", PALE, INK, v -> labelsGo(boxes, nos, SallaWebActivity.RV_PRINT)), full(this, 44, 6));
        c.addView(button(this, "🖨️ اطبع الفواتير + البوليصات (ملفين)", PALE, INK, v -> labelsGo(boxes, nos, SallaWebActivity.RV_PRINT_INV)), full(this, 44, 6));
    }

    // ---- 🖨️ أوراق للفريق: the latest orders whose label is out, all ticked — one press for the warehouse's file (17.85)
    private void printCard() {
        LinearLayout c = card(this);
        JSONArray rows = Follow.list(this, Follow.PRINT).optJSONArray("rows");
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; rows != null && i < rows.length(); i++) { JSONObject r = rows.optJSONObject(i); if (r != null && r.optInt("lbl", -1) == 1) out.add(r); }
        if (!shown.contains(Follow.PRINT)) shown.add(Follow.PRINT);
        boolean open = head(c, "🖨️ أوراق للفريق", Follow.PRINT, out.size(), 0);
        c.addView(tv(this, "«🔄 حدّث» يجيب آخر الطلبات اللي طلعت لها بوليصة، كلها محددة. شيل اللي ما تبيه واطبع.", 12, MUTED, false));
        if (open) {
            final List<CheckBox> boxes = new ArrayList<>();
            final List<String> nos = new ArrayList<>();
            for (JSONObject r : out) {
                CheckBox cb = new CheckBox(this);
                cb.setText("#" + r.optString("no") + " — " + r.optString("name") + (r.optString("amount").isEmpty() ? "" : " — " + r.optString("amount") + " ريال") + (r.optString("ago").isEmpty() ? "" : "\n" + r.optString("ago")));
                cb.setTextSize(14);
                cb.setChecked(true);
                c.addView(cb);
                boxes.add(cb);
                nos.add(r.optString("no"));
            }
            c.addView(button(this, "🖨️ الفواتير + البوليصات (ملفين)", TEAL, WHITE, v -> labelsGo(boxes, nos, SallaWebActivity.RV_PRINT_INV)), full(this, 46, 8));
            c.addView(button(this, "🖨️ البوليصات بس", PALE, INK, v -> labelsGo(boxes, nos, SallaWebActivity.RV_PRINT)), full(this, 44, 6));
        }
        list.addView(c);
    }

    private void labelsGo(List<CheckBox> boxes, List<String> nos, int mode) {
        JSONArray pick = new JSONArray();
        for (int k = 0; k < boxes.size(); k++) if (boxes.get(k).isChecked()) pick.put(nos.get(k));
        if (pick.length() == 0) { Toast.makeText(this, "حدد طلب واحد على الأقل", Toast.LENGTH_SHORT).show(); return; }
        if (SallaWebActivity.busy()) { Toast.makeText(this, "فيه شغل شغّال، انتظره يخلص", Toast.LENGTH_SHORT).show(); return; }
        if (mode == SallaWebActivity.RV_SEND && !Bubble.on()) { Toast.makeText(this, "⚠️ الفقاعة مطفية — شغّلها أول عشان تضغط إرسال", Toast.LENGTH_LONG).show(); return; }
        String what = mode == SallaWebActivity.RV_SEND ? "يصدر بوليصة كل طلب (اللي صادرة يطبعها بس)، ويرسل للعميل حسب إعداداتك. غير المدفوع يتخطاه."
                : mode == SallaWebActivity.RV_ISSUE ? "يصدر بوليصة كل طلب بدون ما يرسل لأحد، وفي الأخير ملف واحد فيها كلها للطباعة. غير المدفوع يتخطاه."
                : mode == SallaWebActivity.RV_PRINT ? "ملف واحد فيه بوليصات المحددين (اللي صادرة بس — ما يصدر شي جديد)."
                : "ملفين: الفواتير كلها في ملف، والبوليصات كلها في ملف ثاني، بنفس ترتيب الطلبات (ما يصدر بوليصة جديدة — اللي ما صدرت تطلع فاتورته بس).";
        final String job = "{\"nos\":" + pick + ",\"mode\":" + mode + "}";
        new AlertDialog.Builder(this).setTitle(SallaWebActivity.RV_NAMES[mode] + " — " + pick.length() + " طلب")
                .setMessage(what + (mode <= SallaWebActivity.RV_ISSUE ? "\n\n⚠️ إصدار البوليصة ينخصم من محفظة الشحن." : ""))
                .setPositiveButton("ابدأ", (d, w) -> startActivity(new Intent(this, SallaWebActivity.class).putExtra("reviewJob", job)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)))
                .setNegativeButton("إلغاء", null).show();
    }

    // ------------------------------------------------------------------ 👀 بإنتظار المراجعة

    private void reviewCard() {
        pickCard("👀 بإنتظار المراجعة", Follow.REVIEW, "📤 طمّن المحددين في الواتساب",
                "يرسل لكل عميل إن طلبه وصل وجاري مراجعته (الفقاعة تضغط إرسال).\nالعميل اللي له أكثر من طلب توصله رسالة وحدة.\nواللي انرسل له ينشال من القائمة لين بكرة.");
        LinearLayout c = (LinearLayout) list.getChildAt(list.getChildCount() - 1);
        c.addView(button(this, "👀 افتحها في سلة", PALE, TEAL, v -> refresh(Follow.REVIEW_OPEN)), full(this, 42, 6));
        labelsPart(c);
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
        box.addView(tv(this, "👀 طلبك بإنتظار المراجعة", 14, INK, true));
        EditText review = input(this, Follow.template(this, Follow.REVIEW), "", true);
        box.addView(review);
        box.addView(tv(this, "🛒 السلة المتروكة", 14, INK, true));
        EditText cart = input(this, Follow.template(this, Follow.CARTS), "", true);
        box.addView(cart);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("✏️ نصوص الرسائل").setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    Follow.setTemplate(this, Follow.PAY, pay.getText().toString());
                    Follow.setTemplate(this, Follow.TRACK, track.getText().toString());
                    Follow.setTemplate(this, Follow.REVIEW, review.getText().toString());
                    Follow.setTemplate(this, Follow.CARTS, cart.getText().toString());
                    Toast.makeText(this, "✅ حفظت", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("رجّع الأصل", (d, w) -> {
                    Follow.setTemplate(this, Follow.PAY, ""); Follow.setTemplate(this, Follow.TRACK, ""); Follow.setTemplate(this, Follow.REVIEW, ""); Follow.setTemplate(this, Follow.CARTS, "");
                    Toast.makeText(this, "رجعت النصوص الأصلية", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void confirm(String title, String msg, Runnable go) {
        if (!Bubble.on()) { Toast.makeText(this, "⚠️ الفقاعة مطفية — شغّلها أول عشان تضغط إرسال", Toast.LENGTH_LONG).show(); return; }
        int cap = Follow.cap(this), left = Math.max(0, cap - Follow.sentToday(this));
        if (left == 0) { Toast.makeText(this, "🔢 وصلت حد اليوم (" + cap + " رسالة) — كمّل بكرة، أو غيّر الحد تحت", Toast.LENGTH_LONG).show(); return; }
        Runnable ask = () -> new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setPositiveButton("ابدأ", (d, w) -> go.run())
                .setNegativeButton("إلغاء", null).show();
        if (Follow.warned(this)) { ask.run(); return; }
        new AlertDialog.Builder(this).setTitle("⚠️ تنبيه")
                .setMessage("الإرسال للعملاء يتم من رقم الواتساب حقك، وأي حظر أو مشكلة من الواتساب مسؤوليتك.")
                .setPositiveButton("موافق", (d, w) -> { Follow.setWarned(this); ask.run(); })
                .setNegativeButton("إلغاء", null).show();
    }

    private void editCap() {
        EditText n = input(this, String.valueOf(Follow.cap(this)), "50", false);
        n.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        LinearLayout box = column(this);
        box.addView(tv(this, "أقصى عدد رسائل جماعية في اليوم (الدفع والتتبع والمراجعة مع بعض). أرسلت اليوم: " + Follow.sentToday(this), 13, MUTED, false));
        box.addView(n, full(this, 48, 6));
        new AlertDialog.Builder(this).setTitle("🔢 الحد اليومي").setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    try { Follow.setCap(this, Integer.parseInt(n.getText().toString().trim())); } catch (Exception ignored) {}
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }
}
