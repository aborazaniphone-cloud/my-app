package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Calendar;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

import static com.aborazan.salla.Ui.*;

/**
 * ➕ كوبون جديد: a coupon for everyone, or one for a single customer (used once, sent to him on WhatsApp).
 * Nothing is made here: he fills the few fields, sees the summary and presses «أنشئ»; then Salla's own «كوبون مخصص»
 * form is filled on Salla's screen, read back, and saved only when it holds exactly this.
 */
public class CouponNewActivity extends Activity {
    static final String MSG = "هلا {الاسم} 🌹\nهذا كوبون خصم خاص لك من {المتجر}:\n\n*{الرمز}*\n\nالخصم: {الخصم}\n{الصلاحية}\nاكتبه في خانة الكوبون عند إتمام الطلب 🎁";

    static void open(Context c, boolean customer) {
        c.startActivity(new Intent(c, CouponNewActivity.class).putExtra("customer", customer));
    }

    /** For a customer already known (his name and number written for him). */
    static void open(Context c, String name, String phone) {
        c.startActivity(new Intent(c, CouponNewActivity.class).putExtra("customer", true).putExtra("name", name).putExtra("phone", phone));
    }

    private boolean customer, fixed;
    private String lastAuto = "", lastFor = "";
    private EditText name, phone, code, amount, days, limit, per, min, max, msg;
    private Button bAll, bOne, bPct, bFix;
    private LinearLayout who, msgCard;
    private TextView maxLabel;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.gate(this)) return;
        getWindow().setStatusBarColor(TEAL2);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);
        TextView t = tv(this, "➕ كوبون جديد", 22, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "🏪 " + Stores.activeName(this), 14, MUTED, true));

        // ---- for whom
        LinearLayout c0 = card(this);
        c0.addView(tv(this, "لمين الكوبون؟", 16, INK, true));
        bAll = button(this, "🎁 للكل", PALE, INK, v -> setCustomer(false));
        bOne = button(this, "👤 لعميل واحد", PALE, INK, v -> setCustomer(true));
        c0.addView(two(bAll, bOne), full(this, 46, 8));
        who = new LinearLayout(this);
        who.setOrientation(LinearLayout.VERTICAL);
        name = input(this, "", "اسم العميل", false);
        phone = input(this, "", "جوال العميل (05…)", false);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setTextDirection(View.TEXT_DIRECTION_LTR);
        who.addView(name, full(this, 48, 8));
        who.addView(phone, full(this, 48, 6));
        who.addView(tv(this, "بعد ما ينضاف الكوبون تنفتح لك محادثته في الواتساب والرسالة مكتوبة — تضغط إرسال. (ينستخدم مرة وحدة إلا إذا غيّرت العدد تحت.)", 12, MUTED, false));
        name.setOnFocusChangeListener((v, has) -> { if (!has) suggest(); });
        c0.addView(who);
        col.addView(c0);

        // ---- the coupon
        LinearLayout c1 = card(this);
        c1.addView(tv(this, "الكوبون", 16, INK, true));
        code = input(this, "", "الرمز (حروف إنجليزية وأرقام)", false);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        c1.addView(code, full(this, 48, 8));
        c1.addView(button(this, "🎲 رمز تلقائي", PALE, INK, v -> { lastFor = Coupons.fromName(text(name)); lastAuto = auto(); code.setText(lastAuto); }), full(this, 40, 6));
        c1.addView(label("نوع الخصم"));
        bPct = button(this, "٪ نسبة", PALE, INK, v -> setFixed(false));
        bFix = button(this, "ر.س مبلغ ثابت", PALE, INK, v -> setFixed(true));
        c1.addView(two(bPct, bFix), full(this, 46, 4));
        amount = num("قيمة الخصم");
        c1.addView(amount, full(this, 48, 8));
        days = num("ينتهي بعد كم يوم؟ (فاضي = ما ينتهي)");
        c1.addView(days, full(this, 48, 8));
        limit = num("كم مرة ينستخدم كله؟ (فاضي = بلا حد)");
        c1.addView(limit, full(this, 48, 8));
        per = num("كم مرة للعميل الواحد؟ (فاضي = بلا حد)");
        c1.addView(per, full(this, 48, 8));
        min = num("أقل مبلغ للطلب بالريال (فاضي = بلا حد)");
        c1.addView(min, full(this, 48, 8));
        max = num("أقصى خصم بالريال (فاضي = بلا حد)");
        c1.addView(max, full(this, 48, 8));
        maxLabel = tv(this, "أقصى خصم: للنسبة بس.", 12, MUTED, false);
        c1.addView(maxLabel);
        col.addView(c1);

        // ---- the customer's message
        msgCard = card(this);
        msgCard.addView(tv(this, "💬 رسالة الواتساب", 16, INK, true));
        msgCard.addView(tv(this, "عدّلها مثل ما تبغى. اللي بين الأقواس ينكتب بنفسه: {الاسم} {الرمز} {الخصم} {الصلاحية} {المتجر}", 12, MUTED, false));
        msg = input(this, Order.prefs(this).getString("couponMsg", MSG), "", true);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.setMargins(0, dp(this, 8), 0, 0);
        msgCard.addView(msg, mp);
        col.addView(msgCard);

        col.addView(button(this, "👀 راجع وأنشئ", TEAL, WHITE, v -> review()), full(this, 52, 12));
        col.addView(tv(this, "ما ينضاف شي في سلة إلا بعد ما تشوف الملخص وتضغط «أنشئ».", 12, MUTED, false));
        col.addView(button(this, "🎁 رجوع للكوبونات", PALE, INK, v -> finish()), full(this, 46, 12));
        setContentView(sv);
        setFixed(false);
        setCustomer(getIntent().getBooleanExtra("customer", false));
        // what the screen that opened this one already knows
        String n0 = getIntent().getStringExtra("name"), p0 = getIntent().getStringExtra("phone"), a0 = getIntent().getStringExtra("amount");
        if (n0 != null) name.setText(n0);
        if (p0 != null) phone.setText(p0);
        if (a0 != null) amount.setText(a0);
        suggest();
    }

    private TextView label(String s) {
        TextView t = tv(this, s, 13, MUTED, false);
        t.setPadding(0, dp(this, 10), 0, 0);
        return t;
    }

    private EditText num(String hint) {
        EditText e = input(this, "", hint, false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }

    private LinearLayout two(View a, View b) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, dp(this, 46), 1), p2 = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        p2.setMarginStart(dp(this, 8));
        row.addView(a, p1);
        row.addView(b, p2);
        return row;
    }

    private void paint(Button b, boolean on) {
        b.setBackground(round(this, on ? TEAL : PALE, 12));
        b.setTextColor(on ? WHITE : INK);
    }

    private void setCustomer(boolean on) {
        customer = on;
        paint(bAll, !on); paint(bOne, on);
        who.setVisibility(on ? View.VISIBLE : View.GONE);
        msgCard.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            if (text(limit).isEmpty()) limit.setText("1");
            if (text(days).isEmpty()) days.setText("7");
        }
    }

    private void setFixed(boolean on) {
        fixed = on;
        paint(bPct, !on); paint(bFix, on);
        amount.setHint(on ? "قيمة الخصم بالريال" : "نسبة الخصم ٪ (مثلًا 10)");
        max.setVisibility(on ? View.GONE : View.VISIBLE);
        maxLabel.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    private static String text(EditText e) { return e.getText().toString().trim(); }

    /** A code of his name and two digits, or six random letters and digits. */
    private String auto() {
        String base = customer ? Coupons.fromName(text(name)) : "";
        JSONArray have = Coupons.all(this);
        for (int k = 0; k < 20; k++) {
            String c = base.length() >= 2 ? base + (10 + new java.util.Random().nextInt(90)) : Coupons.random(6);
            if (Coupons.find(have, c) == null) return c;
        }
        return Coupons.random(7);
    }

    /** His name typed and the code still empty (or still the one suggested for another name): a code from the name. */
    private void suggest() {
        if (!customer || text(name).isEmpty()) return;
        String base = Coupons.fromName(text(name));
        if (!text(code).isEmpty() && (!text(code).equals(lastAuto) || base.equals(lastFor))) return;
        lastFor = base;
        lastAuto = auto();
        code.setText(lastAuto);
    }

    private static int whole(EditText e) {
        String s = text(e);
        if (s.isEmpty()) return 0;
        try { return Integer.parseInt(s); } catch (Exception x) { return -1; }
    }

    private void review() {
        suggest();
        String c = text(code), a = text(amount);
        int nDays = whole(days), nLim = whole(limit), nPer = whole(per), nMin = whole(min), nMax = fixed ? 0 : whole(max), nAmt;
        try { nAmt = Integer.parseInt(a); } catch (Exception e) { nAmt = -1; }
        String no = customer && text(name).isEmpty() ? "اكتب اسم العميل"
                : customer && phone.getText().toString().replaceAll("\\D", "").length() < 9 ? "اكتب جوال العميل"
                : !c.matches("[A-Za-z0-9_-]{3,30}") ? "الرمز: حروف إنجليزية وأرقام بس، ٣ أو أكثر، بدون مسافات"
                : nAmt <= 0 ? "اكتب قيمة الخصم (رقم صحيح)"
                : !fixed && nAmt > 100 ? "النسبة ما تزيد عن 100"
                : nDays < 0 || nDays > 3650 ? "عدد الأيام مو صحيح"
                : nLim < 0 || nPer < 0 || nMin < 0 || nMax < 0 ? "فيه رقم مو صحيح"
                : Coupons.complete(this) && !Coupons.isOld(this) && Coupons.find(Coupons.all(this), c) != null ? "الرمز «" + c + "» موجود في كوبونات المتجر — اختر غيره"
                : null;
        if (no != null) { toast("⛔ " + no); return; }

        int[] exp = null;
        String until = "";
        if (nDays > 0) {
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_YEAR, nDays);
            exp = new int[]{cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), 23, 59};
            until = String.format(Locale.US, "%04d-%02d-%02d", exp[0], exp[1], exp[2]);
        }
        String off = fixed ? nAmt + " ر.س" : nAmt + "%";
        String say = "";
        if (customer) {
            String tpl = msg.getText().toString().trim();
            if (!tpl.contains("{الرمز}")) { toast("⛔ الرسالة لازم يكون فيها {الرمز}"); return; }
            Order.prefs(this).edit().putString("couponMsg", tpl).apply();
            say = tpl.replace("{الاسم}", text(name).split("\\s+")[0]).replace("{الرمز}", c).replace("{الخصم}", off)
                    .replace("{الصلاحية}", until.isEmpty() ? "" : "صالح لين " + until).replace("{المتجر}", Stores.activeName(this))
                    .replaceAll("\n{3,}", "\n\n").trim();
        }

        JSONObject s = new JSONObject();
        try {
            s.put("c", c).put("n", customer ? "عميل: " + text(name) : "كوبون " + c).put("t", fixed ? "fixed" : "percentage").put("a", String.valueOf(nAmt));
            if (exp != null) { JSONArray e = new JSONArray(); for (int x : exp) e.put(x); s.put("exp", e); } else s.put("exp", JSONObject.NULL);
            s.put("lim", nLim).put("per", nPer).put("min", nMin).put("max", nMax);
            s.put("off", off).put("until", until);
            if (customer) s.put("who", text(name)).put("phone", phone.getText().toString().replaceAll("\\D", "")).put("msg", say);
        } catch (Exception ignored) {}

        StringBuilder m = new StringBuilder();
        m.append("الرمز: ").append(c).append('\n');
        m.append("الخصم: ").append(off).append(nMax > 0 ? " (أقصى خصم " + nMax + " ر.س)" : "").append('\n');
        m.append("ينتهي: ").append(until.isEmpty() ? "ما ينتهي" : until + " آخر اليوم").append('\n');
        m.append("مرات الاستخدام: ").append(nLim > 0 ? String.valueOf(nLim) : "بلا حد").append(" — للعميل الواحد: ").append(nPer > 0 ? String.valueOf(nPer) : "بلا حد").append('\n');
        m.append("أقل طلب: ").append(nMin > 0 ? nMin + " ر.س" : "بلا حد").append('\n');
        m.append("الباقي مثل ما تحطه سلة (كل قنوات البيع، يبدأ من الحين).\n");
        if (customer) m.append("\n👤 ").append(text(name)).append(" — ").append(text(phone)).append("\n\n💬 الرسالة:\n").append(say).append('\n');
        TextView body = tv(this, m.toString(), 14, INK, false);
        body.setTextDirection(View.TEXT_DIRECTION_RTL);
        body.setTextIsSelectable(true);
        ScrollView sc = new ScrollView(this);
        int pad = dp(this, 20);
        sc.setPadding(pad, dp(this, 8), pad, 0);
        sc.addView(body);
        new AlertDialog.Builder(this)
                .setTitle("أنشئ الكوبون في «" + Stores.activeName(this) + "»؟")
                .setView(sc)
                .setPositiveButton("أنشئ", (d, w) -> start(s))
                .setNegativeButton("تراجع", null)
                .show();
    }

    private void start(JSONObject s) {
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        startActivity(ToolsActivity.runIntent(this).putExtra("couponNew", s.toString()).putExtra("couponStore", Stores.active(this)));
        toast("➕ ينشئ الكوبون في سلة — النتيجة تطلع لك لما يخلص");
        finish();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
