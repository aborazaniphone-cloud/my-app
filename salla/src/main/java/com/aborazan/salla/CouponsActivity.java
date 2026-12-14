package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

import static com.aborazan.salla.Ui.*;

/**
 * 🎁 الكوبونات: the store's coupons as read from Salla's coupons page, and deleting from them.
 * Deleting opens only after the coupons were read whole (just now). He picks: all of them, some of them, or all but
 * some (with one press for a whole state: «مفعل», «منتهي الصلاحية»…), then types the count to start. Nothing is deleted
 * here: the chosen ones (code + Salla's number) go to Salla's screen, which checks each code again before deleting it.
 */
public class CouponsActivity extends Activity {
    private static final long FRESH = 15 * 60_000L;   // a read older than this is read again before deleting

    static void open(Context c, String err) {
        c.startActivity(new Intent(c, CouponsActivity.class).putExtra("err", err == null ? "" : err)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));   // as a tool's result opens
    }

    private JSONArray rows = new JSONArray();
    private final List<CheckBox> boxes = new ArrayList<>();
    private int mode = -1;                  // 0 all · 1 the ticked ones · 2 all but the ticked ones
    private Button bAll, bSome, bBut, bGo;
    private LinearLayout pick;
    private TextView hint, sum;
    private EditText find;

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
        TextView t = tv(this, "🎁 الكوبونات", 22, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "🏪 " + Stores.activeName(this), 14, MUTED, true));

        String err = getIntent().getStringExtra("err");
        rows = Coupons.all(this);
        long at = Coupons.at(this), age = System.currentTimeMillis() - at;
        shownAt = at; shownOld = Coupons.isOld(this);
        boolean mine = Coupons.complete(this);          // whole, and of the store open now
        int n = rows.length(), total = Coupons.total(this);
        boolean never = at == 0;
        String no = err != null && !err.isEmpty() ? err
                : never ? "الكوبونات ما انقرت من سلة للحين"
                : !mine ? "الكوبونات ما انقرت كاملة من هذا المتجر"
                : Coupons.isOld(this) ? "انحذف من الكوبونات بعد آخر قراءة — لازم تنقرى من جديد"
                : age > FRESH ? "القراءة قديمة (قبل " + ago(age) + ") — لازم تنقرى من جديد قبل الحذف" : null;

        // ---- what was read
        LinearLayout c1 = card(this);
        if (no == null) {
            c1.addView(tv(this, "✅ قريت كل الكوبونات: " + n + " كوبون", 16, OK, true));
            if (n > 0) c1.addView(tv(this, Coupons.statesLine(rows), 14, INK, false));
            c1.addView(tv(this, (total >= 0 && total != n ? "⚠️ سلة تقول: " + total + " — " : "وصلت لآخر القائمة — ") + (age < 60_000L ? "الحين" : "قبل " + ago(age)), 13, total >= 0 && total != n ? RED : MUTED, false));
        } else {
            c1.addView(tv(this, never ? "🎁 اقرأ كوبونات المتجر أول" : "⛔ " + no, 16, never ? INK : RED, true));
            if (never) c1.addView(tv(this, "يفتح صفحة الكوبونات في سلة ويقرأها كلها (ما يغيّر فيها شي). بعدها تقدر تشوفها وتحذف منها.", 13, MUTED, false));
            else if (mine && n > 0) c1.addView(tv(this, "آخر قراءة: " + n + " كوبون — " + Coupons.statesLine(rows), 13, MUTED, false));
        }
        c1.addView(button(this, never ? "🎁 اقرأ الكوبونات من سلة" : "🔄 اقرأ الكوبونات من جديد", no == null ? PALE : TEAL, no == null ? TEAL : WHITE, v -> reread()), full(this, 46, 10));
        if (mine && n > 0) c1.addView(button(this, "👀 اعرض الكوبونات (" + n + ")", PALE, INK, v -> showAll()), full(this, 46, 6));
        col.addView(c1);

        // ---- a new coupon (it needs no read: Salla itself refuses a code it already has)
        LinearLayout cNew = card(this);
        cNew.addView(tv(this, "➕ كوبون جديد", 16, TEAL, true));
        Button nAll = button(this, "🎁 كوبون للكل", PALE, INK, v -> CouponNewActivity.open(this, false));
        Button nOne = button(this, "👤 كوبون لعميل (واتساب)", PALE, INK, v -> CouponNewActivity.open(this, true));
        LinearLayout nRow = new LinearLayout(this);
        nRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams n1 = new LinearLayout.LayoutParams(0, dp(this, 46), 1), n2 = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        n2.setMarginStart(dp(this, 8));
        nRow.addView(nAll, n1);
        nRow.addView(nOne, n2);
        cNew.addView(nRow, full(this, 46, 8));
        col.addView(cNew);

        if (no != null || n == 0) {
            if (no == null) col.addView(tv(this, "المتجر ما فيه كوبونات.", 15, INK, false));
            else if (!never) col.addView(tv(this, "الحذف ما ينفتح إلا بعد قراءة كاملة وجديدة لكوبونات المتجر.", 13, MUTED, false));
            col.addView(button(this, "🧰 رجوع للأدوات", PALE, INK, v -> back()), full(this, 46, 12));
            setContentView(sv);
            return;
        }

        // ---- deleting
        LinearLayout c2 = card(this);
        c2.addView(tv(this, "🗑 حذف كوبونات — وش تبغى تحذف؟", 16, RED, true));
        bAll = button(this, "كل الكوبونات (" + n + ")", PALE, INK, v -> setMode(0));
        bSome = button(this, "كوبونات أحددها", PALE, INK, v -> setMode(1));
        bBut = button(this, "كل الكوبونات إلا اللي أحددها", PALE, INK, v -> setMode(2));
        c2.addView(bAll, full(this, 46, 8));
        c2.addView(bSome, full(this, 46, 6));
        c2.addView(bBut, full(this, 46, 6));
        hint = tv(this, "", 13, MUTED, false);
        hint.setPadding(0, dp(this, 8), 0, 0);
        c2.addView(hint);
        col.addView(c2);

        pick = card(this);
        find = input(this, "", "🔎 ابحث بالرمز", false);
        find.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable e) { filter(); }
        });
        pick.addView(find, full(this, 48, 0));
        // one press for a whole state (as Salla names it), and for everything that is not «مفعل»
        List<Button> chips = new ArrayList<>();
        Map<String, Integer> states = Coupons.states(rows);
        int active = states.containsKey(Coupons.ACTIVE) ? states.get(Coupons.ACTIVE) : 0;
        for (Map.Entry<String, Integer> e : states.entrySet()) {
            final String st = e.getKey();
            chips.add(button(this, "☑️ " + st + " (" + e.getValue() + ")", PALE, INK, v -> tickState(st, false)));
        }
        if (active > 0 && active < n && states.size() > 2) chips.add(button(this, "☑️ غير المفعّلة (" + (n - active) + ")", PALE, INK, v -> tickState(Coupons.ACTIVE, true)));
        chips.add(button(this, "☑️ حدد الظاهر", PALE, INK, v -> tick(true)));
        chips.add(button(this, "⬜ شيل التحديد", PALE, INK, v -> tick(false)));
        for (int k = 0; k < chips.size(); k += 2) {
            LinearLayout two = new LinearLayout(this);
            two.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(0, dp(this, 40), 1), h2 = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
            h2.setMarginStart(dp(this, 8));
            two.addView(chips.get(k), h1);
            if (k + 1 < chips.size()) two.addView(chips.get(k + 1), h2); else two.addView(new View(this), h2);
            pick.addView(two, full(this, 40, 8));
        }
        for (int k = 0; k < n; k++) {
            JSONObject p = rows.optJSONObject(k);
            CheckBox cb = new CheckBox(this);
            cb.setText(p == null ? "" : Coupons.line(p));
            cb.setTextDirection(View.TEXT_DIRECTION_RTL);   // a line starts with a Latin code: still read right to left
            cb.setTextSize(14);
            cb.setTextColor(INK);
            cb.setTypeface(font(this, false));
            cb.setPadding(dp(this, 4), dp(this, 8), dp(this, 4), dp(this, 8));
            cb.setOnCheckedChangeListener((v, on) -> sum());
            boxes.add(cb);
            pick.addView(cb);
        }
        pick.setVisibility(View.GONE);
        col.addView(pick);

        sum = tv(this, "", 15, INK, true);
        sum.setPadding(dp(this, 6), dp(this, 10), dp(this, 6), dp(this, 4));
        col.addView(sum);
        bGo = button(this, "🗑 احذف…", RED, WHITE, v -> ask());
        col.addView(bGo, full(this, 52, 6));
        col.addView(tv(this, "الحذف من سلة نهائي وما يرجع. قبل ما يبدأ يطلع لك تأكيد بالرموز، وتكتب العدد بيدك.", 12, MUTED, false));
        col.addView(button(this, "🧰 رجوع للأدوات", PALE, INK, v -> back()), full(this, 46, 12));
        setContentView(sv);
        setMode(-1);
    }

    // back on this screen after a job read the coupons again (a delete, a new coupon): what it shows is the list as it is now
    private long shownAt; private boolean shownOld;
    @Override protected void onRestart() {
        super.onRestart();
        if (Coupons.at(this) != shownAt || Coupons.isOld(this) != shownOld) { getIntent().removeExtra("err"); recreate(); }
    }

    private static String ago(long ms) {
        long m = ms / 60_000L;
        return m < 60 ? m + " د" : m < 48 * 60 ? (m / 60) + " س" : (m / 1440) + " يوم";
    }

    private void back() { startActivity(new Intent(this, ToolsActivity.class)); finish(); }

    private void reread() {
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        startActivity(ToolsActivity.runIntent(this).putExtra("coupons", true).putExtra("couponsScreen", true));
        toast("🎁 يقرأ الكوبونات — الشاشة ترجع لك لما يخلص");
        finish();
    }

    private void showAll() {
        StringBuilder t = new StringBuilder("🎁 " + rows.length() + " كوبون — 🏪 " + Stores.activeName(this) + "\n" + Coupons.statesLine(rows) + "\n\n");
        for (int k = 0; k < rows.length(); k++) { JSONObject p = rows.optJSONObject(k); if (p != null) t.append(Coupons.RTL).append("• ").append(Coupons.line(p)).append('\n'); }
        ResultActivity.show(this, "🎁 الكوبونات", t.toString());
    }

    private void setMode(int m) {
        mode = m;
        paint(bAll, m == 0); paint(bSome, m == 1); paint(bBut, m == 2);
        for (CheckBox cb : boxes) cb.setChecked(false);   // a tick means something else in each way: never carried over
        find.setText("");
        pick.setVisibility(m == 1 || m == 2 ? View.VISIBLE : View.GONE);
        hint.setText(m == 0 ? "بينحذف كل كوبون في المتجر." : m == 1 ? "أشّر على الكوبونات اللي تبغى تحذفها." : m == 2 ? "أشّر على الكوبونات اللي تبغى تبقيها — والباقي كله ينحذف." : "اختر طريقة.");
        sum();
    }

    private void paint(Button b, boolean on) {
        b.setBackground(round(this, on ? TEAL : PALE, 12));
        b.setTextColor(on ? WHITE : INK);
    }

    private void filter() {
        String q = find.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        for (int k = 0; k < boxes.size(); k++) {
            JSONObject p = rows.optJSONObject(k);
            boolean show = q.isEmpty() || (p != null && (p.optString("c").toLowerCase(java.util.Locale.ROOT).contains(q) || p.optString("d").toLowerCase(java.util.Locale.ROOT).contains(q)));
            boxes.get(k).setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void tick(boolean on) {
        for (CheckBox cb : boxes) if (cb.getVisibility() == View.VISIBLE) cb.setChecked(on);
    }

    /** Ticks every coupon in that state (or, with not, every one that is not in it); the other ticks stay. */
    private void tickState(String st, boolean not) {
        int hit = 0;
        for (int k = 0; k < boxes.size(); k++) {
            JSONObject p = rows.optJSONObject(k);
            if (p == null) continue;
            if (Coupons.state(p).equals(st) != not) { boxes.get(k).setChecked(true); hit++; }
        }
        toast("تأشّر " + hit + (mode == 2 ? " — هذي اللي تبقى" : " — هذي اللي تنحذف"));
    }

    /** The coupons to delete, as [{c,id}] (in the list's order). */
    private JSONArray targets() {
        JSONArray a = new JSONArray();
        if (mode < 0) return a;
        for (int k = 0; k < boxes.size(); k++) {
            boolean ticked = boxes.get(k).isChecked();
            boolean del = mode == 0 || (mode == 1 && ticked) || (mode == 2 && !ticked);
            JSONObject p = rows.optJSONObject(k);
            if (!del || p == null || p.optString("c").isEmpty()) continue;
            try { a.put(new JSONObject().put("c", p.optString("c")).put("id", p.optString("id"))); } catch (Exception ignored) {}
        }
        return a;
    }

    private void sum() {
        if (sum == null) return;
        int x = targets().length(), n = rows.length();
        boolean ready = mode >= 0 && x > 0 && !(mode == 2 && x == n);
        sum.setText(mode < 0 ? "" : mode == 2 && x == n ? "أشّر على اللي تبغى تبقيه (أو اختر «كل الكوبونات»)" : "بينحذف " + x + " — يبقى " + (n - x));
        sum.setTextColor(x > 0 ? RED : INK);
        bGo.setEnabled(ready);
        bGo.setAlpha(ready ? 1f : 0.4f);
        bGo.setText(ready ? "🗑 احذف " + x + " كوبون…" : "🗑 احذف…");
    }

    /** The last word is his: the store, the codes, and the count typed by hand. */
    private void ask() {
        final JSONArray t = targets();
        final int x = t.length(), n = rows.length();
        if (x == 0) return;
        if (System.currentTimeMillis() - Coupons.at(this) > FRESH || !Coupons.complete(this)) { toast("القراءة صارت قديمة — اقرأ من جديد"); recreate(); return; }
        StringBuilder m = new StringBuilder("بينحذف (" + x + "):\n");
        java.util.Set<String> del = new java.util.HashSet<>();
        for (int k = 0; k < x; k++) { JSONObject o = t.optJSONObject(k); del.add(o.optString("c") + "|" + o.optString("id")); }
        int listed = 0;
        for (int k = 0; k < n && listed < 40; k++) {
            JSONObject p = rows.optJSONObject(k);
            if (p != null && del.contains(p.optString("c") + "|" + p.optString("id"))) { m.append(Coupons.RTL).append("• ").append(p.optString("c")).append(" — ").append(Coupons.state(p)).append('\n'); listed++; }
        }
        if (x > 40) m.append("… و").append(x - 40).append(" غيرها\n");
        m.append("\nيبقى (").append(n - x).append(")");
        if (n - x > 0 && n - x <= 15) {
            m.append(":\n");
            for (int k = 0; k < n; k++) { JSONObject p = rows.optJSONObject(k); if (p != null && !del.contains(p.optString("c") + "|" + p.optString("id"))) m.append(Coupons.RTL).append("• ").append(p.optString("c")).append(" — ").append(Coupons.state(p)).append('\n'); }
        } else m.append('\n');
        m.append("\n⚠️ الحذف من سلة نهائي وما يرجع.\nاكتب العدد ").append(x).append(" عشان يبدأ:");

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = dp(this, 20);
        box.setPadding(pad, dp(this, 8), pad, 0);
        ScrollView sc = new ScrollView(this);
        TextView msg = tv(this, m.toString(), 14, INK, false);
        msg.setTextDirection(View.TEXT_DIRECTION_RTL);
        sc.addView(msg);
        box.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));
        final EditText num = input(this, "", "العدد", false);
        num.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(num, full(this, 48, 8));
        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("حذف " + x + " كوبون من «" + Stores.activeName(this) + "»؟")
                .setView(box)
                .setPositiveButton("احذف", (dd, w) -> start(t))
                .setNegativeButton("لا", null)
                .create();
        d.show();
        final Button yes = d.getButton(AlertDialog.BUTTON_POSITIVE);
        yes.setEnabled(false);
        num.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable e) { yes.setEnabled(Order.latinDigits(e.toString()).trim().equals(String.valueOf(x))); }
        });
    }

    private void start(JSONArray t) {
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        startActivity(ToolsActivity.runIntent(this).putExtra("couponDelete", t.toString()).putExtra("couponStore", Stores.active(this)));
        toast("🗑 يحذف " + t.length() + " كوبون — التقرير يطلع لك لما يخلص");
        finish();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
