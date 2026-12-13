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
import org.json.JSONArray;
import org.json.JSONObject;

import static com.aborazan.salla.Ui.*;

/**
 * 🗑 حذف المنتجات: opens only after the store's products were read whole from Salla (just now).
 * He picks: all of them, some of them, or all but some — then types the count to start. Nothing is deleted here:
 * the chosen ones (id + name) go to Salla's screen, which checks each name again before deleting it.
 */
public class ProductsDeleteActivity extends Activity {
    private static final long FRESH = 15 * 60_000L;   // a read older than this is read again first

    static void open(Context c, String err) {
        c.startActivity(new Intent(c, ProductsDeleteActivity.class).putExtra("err", err == null ? "" : err)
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
        TextView t = tv(this, "🗑 حذف المنتجات", 22, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "🏪 " + Stores.activeName(this), 14, MUTED, true));

        String err = getIntent().getStringExtra("err");
        rows = Products.all(this);
        long age = System.currentTimeMillis() - Products.at(this);
        String no = err != null && !err.isEmpty() ? err
                : !Products.complete(this) ? "المنتجات ما انقرت كاملة من هذا المتجر"
                : age > FRESH ? "القراءة قديمة (قبل " + (age / 60_000L) + " دقيقة) — لازم تنقرى من جديد قبل الحذف" : null;
        if (no != null) {
            LinearLayout c = card(this);
            c.addView(tv(this, "⛔ ما أقدر أفتح الحذف", 16, RED, true));
            c.addView(tv(this, no, 14, INK, false));
            c.addView(tv(this, "الحذف ما ينفتح إلا بعد ما تنقرى كل المنتجات من سلة.", 13, MUTED, false));
            c.addView(button(this, "🔄 اقرأ المنتجات من جديد", TEAL, WHITE, v -> reread()), full(this, 48, 10));
            col.addView(c);
            col.addView(button(this, "🧰 رجوع للأدوات", PALE, INK, v -> { startActivity(new Intent(this, ToolsActivity.class)); finish(); }), full(this, 46, 10));
            setContentView(sv);
            return;
        }
        int n = rows.length(), total = Products.total(this);
        LinearLayout c1 = card(this);
        c1.addView(tv(this, "✅ قريت كل المنتجات: " + n + " منتج", 16, OK, true));
        c1.addView(tv(this, (total >= 0 ? "سلة تقول: " + total + " — " : "وصلت لآخر القائمة — ") + (age < 60_000L ? "الحين" : "قبل " + (age / 60_000L) + " د"), 13, MUTED, false));
        col.addView(c1);
        if (n == 0) {
            col.addView(tv(this, "المتجر ما فيه منتجات.", 15, INK, false));
            col.addView(button(this, "🧰 رجوع للأدوات", PALE, INK, v -> { startActivity(new Intent(this, ToolsActivity.class)); finish(); }), full(this, 46, 10));
            setContentView(sv);
            return;
        }

        LinearLayout c2 = card(this);
        c2.addView(tv(this, "وش تبغى تحذف؟", 16, INK, true));
        bAll = button(this, "كل المنتجات (" + n + ")", PALE, INK, v -> setMode(0));
        bSome = button(this, "منتجات معيّنة أحددها", PALE, INK, v -> setMode(1));
        bBut = button(this, "كل المنتجات إلا اللي أحددها", PALE, INK, v -> setMode(2));
        c2.addView(bAll, full(this, 46, 8));
        c2.addView(bSome, full(this, 46, 6));
        c2.addView(bBut, full(this, 46, 6));
        hint = tv(this, "", 13, MUTED, false);
        hint.setPadding(0, dp(this, 8), 0, 0);
        c2.addView(hint);
        col.addView(c2);

        pick = card(this);
        find = input(this, "", "🔎 ابحث بالاسم", false);
        find.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable e) { filter(); }
        });
        pick.addView(find, full(this, 48, 0));
        LinearLayout two = new LinearLayout(this);
        two.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(0, dp(this, 40), 1), h2 = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
        h2.setMarginStart(dp(this, 8));
        two.addView(button(this, "☑️ حدد الظاهر", PALE, INK, v -> tick(true)), h1);
        two.addView(button(this, "⬜ شيل التحديد", PALE, INK, v -> tick(false)), h2);
        pick.addView(two, full(this, 40, 8));
        for (int k = 0; k < n; k++) {
            JSONObject p = rows.optJSONObject(k);
            CheckBox cb = new CheckBox(this);
            cb.setText(p == null ? "" : (p.optString("n").isEmpty() ? "(بدون اسم)" : "") + Products.line(p));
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
        col.addView(tv(this, "الحذف من سلة نهائي وما يرجع. قبل ما يبدأ يطلع لك تأكيد بالأسماء، وتكتب العدد بيدك.", 12, MUTED, false));
        col.addView(button(this, "🧰 رجوع للأدوات", PALE, INK, v -> { startActivity(new Intent(this, ToolsActivity.class)); finish(); }), full(this, 46, 12));
        setContentView(sv);
        setMode(-1);
    }

    private void reread() {
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        startActivity(ToolsActivity.runIntent(this).putExtra("products", true).putExtra("prodPurpose", "delete"));
        toast("📦 يقرأ المنتجات — شاشة الحذف تنفتح لك لما يخلص");
        finish();
    }

    private void setMode(int m) {
        mode = m;
        paint(bAll, m == 0); paint(bSome, m == 1); paint(bBut, m == 2);
        for (CheckBox cb : boxes) cb.setChecked(false);   // a tick means something else in each way: never carried over
        find.setText("");
        pick.setVisibility(m == 1 || m == 2 ? View.VISIBLE : View.GONE);
        hint.setText(m == 0 ? "بينحذف كل شي في المتجر." : m == 1 ? "أشّر على المنتجات اللي تبغى تحذفها." : m == 2 ? "أشّر على المنتجات اللي تبغى تبقيها — والباقي كله ينحذف." : "اختر واحد من الثلاثة.");
        sum();
    }

    private void paint(Button b, boolean on) {
        b.setBackground(round(this, on ? TEAL : PALE, 12));
        b.setTextColor(on ? WHITE : INK);
    }

    private void filter() {
        String q = Order.norm(find.getText().toString());
        for (int k = 0; k < boxes.size(); k++) {
            JSONObject p = rows.optJSONObject(k);
            boolean show = q.isEmpty() || (p != null && Order.norm(p.optString("n")).contains(q));
            boxes.get(k).setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void tick(boolean on) {
        for (CheckBox cb : boxes) if (cb.getVisibility() == View.VISIBLE) cb.setChecked(on);
    }

    /** The products to delete, as [{id,n}] (in the list's order). */
    private JSONArray targets() {
        JSONArray a = new JSONArray();
        if (mode < 0) return a;
        for (int k = 0; k < boxes.size(); k++) {
            boolean ticked = boxes.get(k).isChecked();
            boolean del = mode == 0 || (mode == 1 && ticked) || (mode == 2 && !ticked);
            JSONObject p = rows.optJSONObject(k);
            if (!del || p == null || p.optString("id").isEmpty()) continue;
            try { a.put(new JSONObject().put("id", p.optString("id")).put("n", p.optString("n"))); } catch (Exception ignored) {}
        }
        return a;
    }

    private void sum() {
        if (sum == null) return;
        int x = targets().length(), n = rows.length();
        boolean ready = mode >= 0 && x > 0 && !(mode == 2 && x == n);
        sum.setText(mode < 0 ? "" : mode == 2 && x == n ? "أشّر على اللي تبغى تبقيه (أو اختر «كل المنتجات»)" : "بينحذف " + x + " — يبقى " + (n - x));
        sum.setTextColor(x > 0 ? RED : INK);
        bGo.setEnabled(ready);
        bGo.setAlpha(ready ? 1f : 0.4f);
        bGo.setText(ready ? "🗑 احذف " + x + " منتج…" : "🗑 احذف…");
    }

    /** The last word is his: the store, the names, and the count typed by hand. */
    private void ask() {
        final JSONArray t = targets();
        final int x = t.length(), n = rows.length();
        if (x == 0) return;
        if (System.currentTimeMillis() - Products.at(this) > FRESH || !Products.complete(this)) { toast("القراءة صارت قديمة — اقرأ من جديد"); recreate(); return; }
        StringBuilder m = new StringBuilder("بينحذف (" + x + "):\n");
        for (int k = 0; k < x && k < 40; k++) m.append("• ").append(name(t.optJSONObject(k))).append('\n');
        if (x > 40) m.append("… و").append(x - 40).append(" غيرها\n");
        m.append("\nيبقى (").append(n - x).append(")");
        if (n - x > 0 && n - x <= 15) {
            m.append(":\n");
            java.util.Set<String> del = new java.util.HashSet<>();
            for (int k = 0; k < x; k++) del.add(t.optJSONObject(k).optString("id"));
            for (int k = 0; k < n; k++) { JSONObject p = rows.optJSONObject(k); if (p != null && !del.contains(p.optString("id"))) m.append("• ").append(name(p)).append('\n'); }
        } else m.append('\n');
        m.append("\n⚠️ الحذف من سلة نهائي وما يرجع.\nاكتب العدد ").append(x).append(" عشان يبدأ:");

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = dp(this, 20);
        box.setPadding(pad, dp(this, 8), pad, 0);
        ScrollView sc = new ScrollView(this);
        TextView msg = tv(this, m.toString(), 14, INK, false);
        sc.addView(msg);
        box.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));
        final EditText num = input(this, "", "العدد", false);
        num.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(num, full(this, 48, 8));
        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("حذف " + x + " منتج من «" + Stores.activeName(this) + "»؟")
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

    private static String name(JSONObject p) { return p == null || p.optString("n").isEmpty() ? "(بدون اسم)" : p.optString("n"); }

    private void start(JSONArray t) {
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        startActivity(ToolsActivity.runIntent(this).putExtra("prodDelete", t.toString()).putExtra("prodStore", Stores.active(this)));
        toast("🗑 يحذف " + t.length() + " منتج — التقرير يطلع لك لما يخلص");
        finish();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
