package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

import static com.aborazan.salla.Ui.*;

/** 🧰 الأدوات: lists, tracking, delete, a label — the same things the Claude chat can ask, as buttons. */
public class ToolsActivity extends Activity {
    static final String[] STATUSES = {"الكل", "بإنتظار المراجعة", "بإنتظار الدفع", "قيد التنفيذ", "تم التنفيذ", "جاري التوصيل", "تم الشحن", "تم التوصيل", "ملغي", "مسترجع"};
    private Spinner listSt, listCr, trkCr;
    private TextView crNote, prNote;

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
        TextView t = tv(this, "🧰 الأدوات", 22, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "🏪 " + Stores.activeName(this) + " — الشغل يصير في الخلفية، والنتيجة تطلع لك مرتبة للواتساب", 13, MUTED, false));
        if (License.owner(this))
            col.addView(button(this, "🤖 المساعد — اكتب وش تبغى بكلامك", TEAL, WHITE, v -> startActivity(new Intent(this, AssistActivity.class))), full(this, 52, 10));

        // 📋 a list
        LinearLayout c1 = card(this);
        c1.addView(tv(this, "📋 قائمة طلبات", 16, INK, true));
        // 🕒 the newest 5, whatever their status or date
        c1.addView(button(this, "🕒 آخر 5 طلبات", TEAL, WHITE, v ->
                go(run().putExtra("listStatus", "الكل").putExtra("listLimit", 5).putExtra("listLabels", false), "🕒 يجيب آخر 5 طلبات")), full(this, 48, 8));
        c1.addView(tv(this, "أو اختر حالة وعدد:", 13, MUTED, false));
        c1.addView(tv(this, "الحالة", 13, MUTED, false));
        listSt = spinner(STATUSES);
        c1.addView(listSt, full(this, 48, 4));
        c1.addView(tv(this, "شركة الشحن", 13, MUTED, false));
        listCr = spinner(courierNames());
        c1.addView(listCr, full(this, 48, 4));
        EditText n1 = number("20");
        c1.addView(tv(this, "العدد (أقصى شي 100)", 13, MUTED, false));
        c1.addView(n1, full(this, 48, 4));
        CheckBox lab1 = new CheckBox(this);
        lab1.setText("اللي لها بوليصة بس");
        lab1.setTypeface(font(this, false));
        c1.addView(lab1);
        c1.addView(button(this, "📋 اعرض", TEAL, WHITE, v -> {
            Intent i = run().putExtra("listStatus", STATUSES[listSt.getSelectedItemPosition()])
                    .putExtra("listLimit", count(n1, 20)).putExtra("listLabels", lab1.isChecked());
            String p = page(listCr); if (p != null) i.putExtra("listPage", p);
            go(i, "📋 يقرأ القائمة");
        }), full(this, 48, 8));
        col.addView(c1);

        // 🔎 tracking
        LinearLayout c2 = card(this);
        c2.addView(tv(this, "🔎 تتبع الشحنات", 16, INK, true));
        c2.addView(tv(this, "آخر طلبات لها بوليصة", 13, MUTED, false));
        trkCr = spinner(courierNames());
        c2.addView(trkCr, full(this, 48, 4));
        EditText n2 = number("20");
        c2.addView(n2, full(this, 48, 4));
        c2.addView(button(this, "🔎 تتبع آخر العدد", TEAL, WHITE, v -> {
            Intent i = run().putExtra("listStatus", "الكل").putExtra("listLimit", count(n2, 20)).putExtra("listLabels", true).putExtra("listThenTrack", true);
            String p = page(trkCr); if (p != null) i.putExtra("listPage", p);
            go(i, "🔎 يجيب الطلبات ويتتبعها");
        }), full(this, 48, 8));
        c2.addView(tv(this, "أو أرقام طلبات معيّنة", 13, MUTED, false));
        EditText nos2 = input(this, "", "أرقام الطلبات، مثل 304059357 304648393", true);
        c2.addView(nos2, full(this, 90, 4));
        c2.addView(button(this, "🔎 تتبع الأرقام", PALE, INK, v -> {
            List<String> l = nos(nos2);
            if (l.isEmpty()) { toast("اكتب أرقام الطلبات"); return; }
            go(run().putExtra("trackNos", new JSONArray(l).toString()), "🔎 يتتبع " + l.size());
        }), full(this, 46, 8));
        col.addView(c2);

        // 🏷 a label
        LinearLayout c4 = card(this);
        c4.addView(tv(this, "🏷 بوليصة لطلب", 16, INK, true));
        EditText one = number("");
        one.setHint("رقم الطلب");
        c4.addView(one, full(this, 48, 4));
        c4.addView(button(this, "🏷 طلّع البوليصة", PALE, INK, v -> {
            String no = one.getText().toString().replaceAll("\\D", "");
            if (no.length() < 5) { toast("اكتب رقم الطلب"); return; }
            if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
            QuickActivity.startWaybill(this, no, "");
        }), full(this, 46, 8));
        col.addView(c4);

        // 🗑 delete
        LinearLayout c3 = card(this);
        c3.addView(tv(this, "🗑 حذف طلبات", 16, RED, true));
        c3.addView(tv(this, "الحذف من سلة نهائي وما يرجع", 13, MUTED, false));
        EditText nos3 = input(this, "", "أرقام الطلبات", true);
        c3.addView(nos3, full(this, 90, 4));
        c3.addView(button(this, "🗑 احذف…", PALE, RED, v -> {
            List<String> l = nos(nos3);
            if (l.isEmpty()) { toast("اكتب أرقام الطلبات"); return; }
            new AlertDialog.Builder(this)
                    .setTitle("حذف " + l.size() + " طلب من «" + Stores.activeName(this) + "»؟")
                    .setMessage("#" + String.join("\n#", l) + "\n\nالحذف ما يرجع.")
                    .setPositiveButton("احذف", (d, w) -> go(run().putExtra("deleteNos", new JSONArray(l).toString()), "🗑 يحذف " + l.size()))
                    .setNegativeButton("لا", null).show();
        }), full(this, 46, 8));
        col.addView(c3);

        // 📊 numbers
        LinearLayout c7 = card(this);
        c7.addView(tv(this, "📊 أرقام وإحصائيات", 16, INK, true));
        Spinner kind = spinner(Stats.KIND_NAMES);
        c7.addView(kind, full(this, 48, 4));
        Spinner per = spinner(Stats.PERIOD_NAMES);
        c7.addView(tv(this, "الفترة", 13, MUTED, false));
        c7.addView(per, full(this, 48, 4));
        EditText n7 = number("100");
        c7.addView(tv(this, "العدد (لو اخترت «آخر عدد» — أقصى شي 300)", 13, MUTED, false));
        c7.addView(n7, full(this, 48, 4));
        c7.addView(button(this, "📊 احسب", TEAL, WHITE, v -> {
            int cnt; try { cnt = Math.max(1, Math.min(300, Integer.parseInt(n7.getText().toString().trim()))); } catch (Exception x) { cnt = 100; }
            go(statsIntent(this, Stats.KINDS[kind.getSelectedItemPosition()], Stats.PERIODS[per.getSelectedItemPosition()], cnt, null), "📊 يحسب");
        }), full(this, 48, 8));
        col.addView(c7);

        // 📦 the store's products, kept on the phone
        LinearLayout c6 = card(this);
        c6.addView(tv(this, "📦 منتجاتي", 16, INK, true));
        prNote = tv(this, "", 13, MUTED, false);
        c6.addView(prNote);
        c6.addView(button(this, "📦 جيب منتجاتي من سلة", TEAL, WHITE, v -> go(run().putExtra("products", true), "📦 يقرأ المنتجات")), full(this, 46, 8));
        c6.addView(button(this, "👀 اعرض المحفوظة", PALE, INK, v -> {
            JSONArray a = Products.all(this);
            if (a == null || a.length() == 0) { toast("ما فيه منتجات محفوظة — اضغط «جيب منتجاتي» أول"); return; }
            StringBuilder t2 = new StringBuilder("📦 " + a.length() + " منتج — 🏪 " + Stores.activeName(this) + "\n\n");
            for (int k = 0; k < a.length(); k++) { JSONObject p = a.optJSONObject(k); if (p != null) t2.append("• ").append(Products.line(p)).append('\n'); }
            ResultActivity.show(this, "📦 منتجاتي", t2.toString());
        }), full(this, 46, 6));
        col.addView(c6);

        // 🗑 products deleted from Salla: read whole first, then all / some / all but some
        LinearLayout c8 = card(this);
        c8.addView(tv(this, "🗑 حذف منتجات", 16, RED, true));
        c8.addView(tv(this, "يقرأ كل منتجات المتجر من سلة أول، وبعدها تختار: الكل، أو منتجات معيّنة، أو الكل إلا اللي تحدده. الحذف نهائي وما يرجع.", 13, MUTED, false));
        c8.addView(button(this, "🗑 حذف المنتجات…", PALE, RED, v -> go(run().putExtra("products", true).putExtra("prodPurpose", "delete"), "📦 يقرأ المنتجات أول")), full(this, 46, 8));
        col.addView(c8);

        // 🎁 the store's coupons: read whole from Salla, shown, deleted from (all / some / all but some); a new one made
        LinearLayout c9 = card(this);
        c9.addView(tv(this, "🎁 الكوبونات", 16, INK, true));
        c9.addView(tv(this, "يقرأ كل كوبونات المتجر من سلة، وتشوفها بحالتها (مفعل، منتهي…). وتحذف منها: الكل، أو كوبونات تحددها، أو الكل إلا اللي تحدده — مثل «الكل إلا المفعّلة». وتضيف كوبون جديد: للكل، أو لعميل واحد وتنفتح محادثته في الواتساب.", 13, MUTED, false));
        c9.addView(button(this, "🎁 الكوبونات…", TEAL, WHITE, v -> startActivity(new Intent(this, CouponsActivity.class))), full(this, 46, 8));
        col.addView(c9);

        // 🚚 couriers of this store
        LinearLayout c5 = card(this);
        c5.addView(tv(this, "🚚 شركات الشحن في هذا المتجر", 16, INK, true));
        crNote = tv(this, "", 13, MUTED, false);
        c5.addView(crNote);
        c5.addView(button(this, "🔄 جيب شركات الشحن من سلة", PALE, INK, v -> go(run().putExtra("couriers", true), "🚚 يقرأ شركات الشحن")), full(this, 46, 8));
        col.addView(c5);

        setContentView(sv);
    }

    @Override protected void onResume() {
        super.onResume();
        if (prNote != null) {
            JSONArray pa = Products.all(this); long at = Products.at(this);
            prNote.setText(pa == null || pa.length() == 0 ? "ما انقرت للحين" : pa.length() + " منتج — آخر تحديث " + new java.text.SimpleDateFormat("d/M h:mm a", new java.util.Locale("ar")).format(new java.util.Date(at)));
        }
        if (crNote == null) return;
        String[] n = courierNames();
        crNote.setText(n.length <= 1 ? "ما انقرت للحين — اضغط الزر تحت مرة وحدة" : String.join("، ", java.util.Arrays.copyOfRange(n, 1, n.length)));
        for (Spinner s : new Spinner[]{listCr, trkCr}) if (s.getCount() != n.length) s.setAdapter(adapter(n));
    }

    // ---------- helpers
    static JSONArray couriers(android.content.Context c) { try { return new JSONArray(Order.prefs(c).getString("couriers", "[]")); } catch (Exception e) { return new JSONArray(); } }
    private JSONArray couriers() { return couriers(this); }
    private String[] courierNames() { return courierNames(this); }
    static String[] courierNames(android.content.Context c) {
        JSONArray a = couriers(c); List<String> l = new ArrayList<>(); l.add("كل الشركات");
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null && !o.optString("name").isEmpty()) l.add(o.optString("name")); }
        return l.toArray(new String[0]);
    }
    private String page(Spinner s) {
        int p = s.getSelectedItemPosition();
        if (p <= 0) return null;
        return pageFor(this, (String) s.getSelectedItem());
    }
    /** The orders page of one courier (its id in the URL), or "name:<name>" for Salla's filter. */
    static String pageFor(android.content.Context c, String name) {
        if (name == null || name.isEmpty()) return null;
        JSONArray a = couriers(c);
        // exact name first, then a loose one («سمسا» ↔ «سمسا إكسبرس» / «SMSA»): a saved id beats Salla's filter
        String want = loose(name);
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || o.optString("id").isEmpty()) continue;
                String n = o.optString("name"), ln = loose(n);
                boolean hit = pass == 0 ? name.equals(n) : !ln.isEmpty() && !want.isEmpty() && (ln.contains(want) || want.contains(ln));
                if (hit) return "orders?shipping_company_id[]=" + o.optString("id");
            }
        // ids already seen working on a store, for when Salla's filter won't give them
        String st = Stores.activeName(c);
        if (st.contains("النوار") && want.equals("سمسا")) return "orders?shipping_company_id[]=1723506348";
        return "name:" + name;
    }

    /** 🚚 a courier's id learned from a run that worked (its page + Salla's «شركة الشحن: X» tag), kept for next time */
    static void learnCourier(android.content.Context c, String name, String id) {
        if (name == null || name.trim().isEmpty() || id == null || !id.matches("\\d+")) return;
        name = name.trim();
        JSONArray a = couriers(c);
        boolean found = false;
        try {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && loose(o.optString("name")).equals(loose(name))) { o.put("id", id); found = true; }
            }
            if (!found) a.put(new JSONObject().put("name", name).put("id", id));
        } catch (Exception ignored) {}
        Order.prefs(c).edit().putString("couriers", a.toString()).apply();
    }
    static String looseName(String s) { return loose(s); }
    private static String loose(String s) {
        String t = (s == null ? "" : s).toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[أإآ]", "ا").replace('ة', 'ه').replace('ى', 'ي').replaceAll("[\\s\\-_.ـ]+", "");
        return t.replace("smsa", "سمسا").replace("aramex", "ارامكس").replace("express", "").replace("اكسبرس", "").replace("إكسبرس", "");
    }
    private ArrayAdapter<String> adapter(String[] items) {
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return ad;
    }
    private Spinner spinner(String[] items) { Spinner s = new Spinner(this); s.setAdapter(adapter(items)); s.setBackground(stroke(this, WHITE, SAGE, 12)); return s; }
    private EditText number(String v) { EditText e = input(this, v, "", false); e.setInputType(InputType.TYPE_CLASS_NUMBER); return e; }
    private int count(EditText e, int def) { try { return Math.max(1, Math.min(100, Integer.parseInt(e.getText().toString().trim()))); } catch (Exception x) { return def; } }
    private List<String> nos(EditText e) {
        List<String> l = new ArrayList<>();
        for (String n : e.getText().toString().split("[\\s,،#]+")) { n = n.replaceAll("\\D", ""); if (n.length() >= 5 && !l.contains(n)) l.add(n); }
        return l;
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private Intent run() { return runIntent(this); }
    /** 📊 a number from the orders list (or 🚚 the stuck shipments, tracked). */
    static Intent statsIntent(android.content.Context c, String kind, String period, int count, String courierName) {
        Intent i = runIntent(c).putExtra("listStatus", "الكل");
        if ("stuck".equals(kind)) {
            i.putExtra("listMaxAge", 30).putExtra("listLabels", true).putExtra("listThenTrack", true).putExtra("trackMinAge", 3);
        } else {
            JSONObject spec = new JSONObject();
            try { spec.put("kind", kind).put("period", period).put("count", count); } catch (Exception ignored) {}
            int ma = Stats.maxAge(kind, period);
            i.putExtra("listStats", spec.toString()).putExtra("listMaxAge", ma);
            if (ma < 0) i.putExtra("listLimit", Math.max(1, Math.min(300, count)));
        }
        String pg = pageFor(c, courierName); if (pg != null) i.putExtra("listPage", pg);
        return i;
    }

    static Intent runIntent(android.content.Context c) {
        return new Intent(c, SallaWebActivity.class).putExtra("tools", true)
                .putExtra("bg", Order.prefs(c).getBoolean("floatOn", true) && Bubble.on())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    }
    private void go(Intent i, String msg) {
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        startActivity(i);
        toast(msg + " — النتيجة تطلع لك لما يخلص");
    }
}
