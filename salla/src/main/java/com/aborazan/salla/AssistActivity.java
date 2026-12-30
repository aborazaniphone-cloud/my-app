package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

import static com.aborazan.salla.Ui.*;

/**
 * 🤖 المساعد (owners only): his words → one of the tools' commands, through the Claude API with his own key
 * (kept on this phone only). Nothing runs before he presses «نفذ»; a delete asks once more.
 */
public class AssistActivity extends Activity {
    private static final String API = "https://api.anthropic.com/v1/messages";
    private static final String DEF_MODEL = "claude-haiku-5-5";
    private static final String OLD_MODEL = "claude-haiku-4-5";

    private EditText ask;
    private TextView out;
    private Button go;
    private JSONObject plan;

    private SharedPreferences p() { return getSharedPreferences("assist", MODE_PRIVATE); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.gate(this)) return;
        if (!License.owner(this)) { finish(); return; }
        getWindow().setStatusBarColor(TEAL2);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);
        TextView t = tv(this, "🤖 المساعد", 22, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "🏪 " + Stores.activeName(this) + " — اكتب وش تبغى، وأنا أعرض لك الأمر قبل ما أشغّله", 13, MUTED, false));

        LinearLayout c = card(this);
        ask = input(this, "", "مثل: تتبع آخر 20 طلب سمسا\nأو: وش الطلبات اللي بانتظار الدفع", true);
        c.addView(ask, full(this, 120, 4));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(this, 50), 1);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(this, 50), 1);
        half2.setMarginStart(dp(this, 8));
        row.addView(button(this, "🎤 تكلم", PALE, INK, v -> listen()), half);
        row.addView(button(this, "💬 اسأل", TEAL, WHITE, v -> send()), half2);
        c.addView(row, full(this, 50, 8));
        col.addView(c);

        LinearLayout r = card(this);
        out = tv(this, "", 15, INK, false);
        out.setTextIsSelectable(true);
        r.addView(out);
        go = button(this, "✅ نفذ", TEAL, WHITE, v -> execute());
        go.setVisibility(View.GONE);
        r.addView(go, full(this, 50, 10));
        col.addView(r);

        col.addView(button(this, "⚙️ المفتاح والنموذج", PALE, INK, v -> settings()), full(this, 46, 12));
        setContentView(sv);
        if (p().getString("key", "").isEmpty()) settings();
        String q = b == null ? getIntent().getStringExtra("q") : null; // said in «تحدث معي»: the plan is shown here, and waits for «نفذ»
        if (q != null && !q.isEmpty()) { ask.setText(q); send(); }
    }

    // ---------- settings: the key stays in this phone's private storage
    private void settings() {
        LinearLayout l = column(this);
        EditText k = input(this, "", p().getString("key", "").isEmpty() ? "الصق مفتاح API (يبدأ بـ sk-ant-api)" : "المفتاح محفوظ — الصق جديد لو تبغى تغيّره", false);
        k.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText m = input(this, p().getString("model", DEF_MODEL), "النموذج", false);
        l.addView(tv(this, "مفتاح Claude API", 13, MUTED, false));
        l.addView(k, full(this, 48, 4));
        l.addView(tv(this, "النموذج", 13, MUTED, false));
        l.addView(m, full(this, 48, 4));
        new AlertDialog.Builder(this).setTitle("⚙️ المساعد").setView(l)
                .setPositiveButton("احفظ", (d, w) -> {
                    SharedPreferences.Editor e = p().edit();
                    String key = k.getText().toString().trim();
                    if (!key.isEmpty()) e.putString("key", key);
                    String mo = m.getText().toString().trim();
                    e.putString("model", mo.isEmpty() ? DEF_MODEL : mo);
                    e.apply();
                    toast("✅ انحفظ في جوالك");
                })
                .setNeutralButton("امسح المفتاح", (d, w) -> { p().edit().remove("key").apply(); toast("انمسح"); })
                .setNegativeButton("إلغاء", null).show();
    }

    // ---------- 🎤 his voice → text (Android's own speech typing, free), then asked straight away
    private static final int VOICE = 41;
    private void listen() {
        Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "قل وش تبغى");
        try { startActivityForResult(i, VOICE); }
        catch (Exception e) { toast("ما لقيت خدمة تحويل الصوت في الجوال — فعّل الكتابة بالصوت من قوقل"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != VOICE || res != RESULT_OK || data == null) return;
        java.util.ArrayList<String> r = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty() || r.get(0).trim().isEmpty()) { toast("ما سمعت شي، جرّب مرة ثانية"); return; }
        ask.setText(r.get(0).trim());
        send();
    }

    // ---------- asking
    private void send() {
        String q = ask.getText().toString().trim();
        if (q.isEmpty()) { toast("اكتب طلبك"); return; }
        String key = p().getString("key", "");
        if (key.isEmpty()) { settings(); return; }
        plan = null; go.setVisibility(View.GONE);
        out.setText("⏳ أفكر…");
        final String sys = system();
        new Thread(() -> {
            String model = p().getString("model", DEF_MODEL);
            String[] r = call(key, model, sys, q);
            if ("404".equals(r[0]) && DEF_MODEL.equals(model)) { r = call(key, OLD_MODEL, sys, q); if ("200".equals(r[0])) p().edit().putString("model", OLD_MODEL).apply(); }
            final String[] res = r;
            runOnUiThread(() -> show(res));
        }).start();
    }

    private void show(String[] r) {
        if (!"200".equals(r[0])) {
            String why = "401".equals(r[0]) ? "المفتاح مو صحيح — تأكد إنه مفتاح API (sk-ant-api…)"
                    : "429".equals(r[0]) ? "ضغط على الخدمة، جرّب بعد شوي"
                    : "400".equals(r[0]) && r[1].contains("credit") ? "الرصيد خلص أو الحد الشهري"
                    : "0".equals(r[0]) ? "النت؟ " + r[1] : "خطأ " + r[0] + "\n" + cut(r[1]);
            out.setText("⛔ " + why);
            return;
        }
        try {
            JSONObject res = new JSONObject(r[1]);
            JSONArray content = res.optJSONArray("content");
            StringBuilder tx = new StringBuilder();
            if (content != null) for (int i = 0; i < content.length(); i++) { JSONObject o = content.optJSONObject(i); if (o != null && "text".equals(o.optString("type"))) tx.append(o.optString("text")); }
            String s = tx.toString();
            int a = s.indexOf('{'), z = s.lastIndexOf('}');
            JSONObject j = new JSONObject(s.substring(a, z + 1));
            String act = j.optString("action");
            String say = j.optString("say");
            if (act.isEmpty() || "none".equals(act)) { out.setText("🤖 " + (say.isEmpty() ? "ما فهمت الطلب، وضّحه أكثر" : say)); return; }
            plan = j;
            out.setText("🤖 " + say + "\n\n" + describe(j));
            go.setText("delete".equals(act) ? "🗑 نفذ الحذف…" : "✅ نفذ");
            go.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            out.setText("⛔ ما قدرت أقرأ الرد\n" + cut(r[1]));
        }
    }

    private String describe(JSONObject j) {
        String act = j.optString("action");
        String cr = j.optString("courier");
        StringBuilder d = new StringBuilder("📌 الأمر: ");
        switch (act) {
            case "list": d.append("📋 قائمة «").append(status(j)).append("»"); break;
            case "track_last": d.append("🔎 تتبع آخر طلبات لها بوليصة"); break;
            case "track": d.append("🔎 تتبع طلبات معيّنة"); break;
            case "label": d.append("🏷 بوليصة طلب"); break;
            case "delete": d.append("🗑 حذف طلبات (نهائي)"); break;
            case "stats": d.append("📊 ").append(Stats.kindName(j.optString("kind")));
                if (!"stuck".equals(j.optString("kind"))) d.append("\n🗓 ").append(Stats.periodName(j.optString("period", "count"), statCount(j)));
                break;
            default: d.append(act);
        }
        if (act.equals("list") || act.equals("track_last")) {
            d.append("\n🔢 العدد: ").append(count(j));
            if (!cr.isEmpty()) d.append("\n🚚 الشركة: ").append(cr);
            if (act.equals("list") && j.optBoolean("labels_only")) d.append("\n🏷 اللي لها بوليصة بس");
        }
        JSONArray n = j.optJSONArray("nos");
        if (n != null && n.length() > 0) d.append("\n#️⃣ ").append(nos(j).toString().replaceAll("[\\[\\]\"]", "").replace(",", "، "));
        d.append("\n🏪 ").append(Stores.activeName(this));
        return d.toString();
    }

    // ---------- running: the same intents as the tool buttons
    private void execute() {
        if (plan == null) return;
        if (SallaWebActivity.busy()) { toast("فيه شغل شغّال، انتظره يخلص"); return; }
        String act = plan.optString("action");
        JSONArray n = nos(plan);
        Intent i = ToolsActivity.runIntent(this);
        switch (act) {
            case "list": {
                i.putExtra("listStatus", status(plan)).putExtra("listLimit", count(plan)).putExtra("listLabels", plan.optBoolean("labels_only"));
                String pg = ToolsActivity.pageFor(this, courier(plan)); if (pg != null) i.putExtra("listPage", pg);
                break;
            }
            case "track_last": {
                i.putExtra("listStatus", "الكل").putExtra("listLimit", count(plan)).putExtra("listLabels", true).putExtra("listThenTrack", true);
                String pg = ToolsActivity.pageFor(this, courier(plan)); if (pg != null) i.putExtra("listPage", pg);
                break;
            }
            case "stats": {
                String k = plan.optString("kind");
                if (java.util.Arrays.asList(Stats.KINDS).indexOf(k) < 0) { toast("حساب ما أعرفه"); return; }
                String per = plan.optString("period", "count");
                if (java.util.Arrays.asList(Stats.PERIODS).indexOf(per) < 0) per = "count";
                startActivity(ToolsActivity.statsIntent(this, k, per, statCount(plan), courier(plan)));
                done();
                return;
            }
            case "track":
                if (n.length() == 0) { toast("ما فيه أرقام"); return; }
                i.putExtra("trackNos", n.toString());
                break;
            case "label":
                if (n.length() == 0) { toast("ما فيه رقم"); return; }
                QuickActivity.startWaybill(this, n.optString(0), "");
                done();
                return;
            case "delete": {
                if (n.length() == 0) { toast("ما فيه أرقام"); return; }
                StringBuilder l = new StringBuilder();
                for (int k = 0; k < n.length(); k++) l.append("#").append(n.optString(k)).append('\n');
                new AlertDialog.Builder(this)
                        .setTitle("حذف " + n.length() + " طلب من «" + Stores.activeName(this) + "»؟")
                        .setMessage(l + "\nالحذف ما يرجع.")
                        .setPositiveButton("احذف", (d, w) -> { startActivity(i.putExtra("deleteNos", n.toString())); done(); })
                        .setNegativeButton("لا", null).show();
                return;
            }
            default: toast("أمر ما أعرفه"); return;
        }
        startActivity(i);
        done();
    }

    private void done() {
        toast("⏳ شغّال — النتيجة تطلع لك لما يخلص");
        plan = null; go.setVisibility(View.GONE);
    }

    // ---------- the plan's fields, checked
    private static String status(JSONObject j) {
        String s = j.optString("status");
        for (String x : ToolsActivity.STATUSES) if (x.equals(s)) return s;
        return "الكل";
    }
    private static int statCount(JSONObject j) { return Math.max(1, Math.min(300, j.optInt("count", 100))); }
    private static int count(JSONObject j) { return Math.max(1, Math.min(100, j.optInt("count", 20))); }
    private String courier(JSONObject j) {
        String c = j.optString("courier");
        if (c.isEmpty()) return null;
        for (String x : ToolsActivity.courierNames(this)) if (x.equals(c)) return c;
        return c;
    }
    private static JSONArray nos(JSONObject j) {
        JSONArray a = j.optJSONArray("nos"), o = new JSONArray();
        if (a != null) for (int k = 0; k < a.length(); k++) { String s = a.optString(k).replaceAll("\\D", ""); if (s.length() >= 5) o.put(s); }
        return o;
    }

    private String system() {
        String[] cr = ToolsActivity.courierNames(this);
        StringBuilder c = new StringBuilder();
        for (int i = 1; i < cr.length; i++) c.append(i > 1 ? ", " : "").append(cr[i]);
        return "You turn a Saudi Salla merchant's Arabic request into ONE command for his order app. Reply with ONE JSON object only, no other text.\n"
                + "Fields: action, status, courier, count, labels_only, nos, kind, period, say.\n"
                + "action is one of:\n"
                + "- \"list\": list orders. status = one of: " + String.join(" | ", ToolsActivity.STATUSES) + " (default الكل). count 1-100 (default 20). labels_only true if he wants only orders that have a shipping label/بوليصة. courier optional. list gives order number, name, amount and status only.\n"
                + "- \"track_last\": the latest N orders that have a label, WITH each one's tracking/waybill number (رقم البوليصة / أرقام البوليصات / رقم التتبع / رقم الشحنة) and where the shipment is now. count (default 20), courier optional.\n"
                + "Whenever he asks for أرقام البوليصات, أرقام التتبع, رقم الشحنة, or وين وصلت/تتبع, use track_last (or track if he gave order numbers) — NEVER list: list shows no tracking numbers.\n"
                + "- \"track\": track specific order numbers in nos.\n"
                + "- \"label\": issue/print the shipping label of one order number (nos with one number).\n"
                + "- \"delete\": delete specific order numbers in nos (only if he clearly asks to delete/حذف/امسح with numbers).\n"
                + "- \"stats\": numbers computed from the orders list. kind = total (إجمالي/كم بعنا/المبيعات) | avg (متوسط) | minmax (أكبر/أصغر طلب) | compare (مقارنة اليوم بأمس → period today; الأسبوع بالأسبوع → period week) | by_status (كم طلب في كل حالة) | to_ship (وش لازم أشحن / الطلبات اللي تنتظر بوليصة) | late (طلبات متأخرة) | top_customers (أفضل/أكثر العملاء) | repeat (عملاء طلبوا أكثر من مرة) | stuck (شحنات متعطلة/واقفة). period = today | yesterday | week (هالأسبوع/آخر 7 أيام) | last_week | month (هالشهر/آخر 30 يوم) | count (آخر N طلب, with count 1-300; default when no period is said, count 100). courier optional.\n"
                + "- \"none\": anything else or unclear; then say explains briefly what you can do.\n"
                + "courier must be exactly one of these names or \"\": " + (c.length() == 0 ? "(none known)" : c) + ". Map سمسا/smsa, ارامكس/aramex, مندوب etc. to the closest name.\n"
                + "nos: array of order number strings (digits only). Never invent numbers; if a needed number is missing use action none.\n"
                + "say: one short sentence in Saudi Arabic dialect saying what will be done. Never guess when unclear.";
    }

    // ---------- the API
    private static String[] call(String key, String model, String sys, String q) {
        try {
            JSONObject body = new JSONObject()
                    .put("model", model).put("max_tokens", 400).put("system", sys)
                    .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", q)));
            HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
            h.setRequestMethod("POST");
            h.setConnectTimeout(15000); h.setReadTimeout(45000);
            h.setDoOutput(true);
            h.setRequestProperty("content-type", "application/json");
            h.setRequestProperty("x-api-key", key);
            h.setRequestProperty("anthropic-version", "2023-06-01");
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
            int code = h.getResponseCode();
            InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) b.write(buf, 0, n); in.close(); }
            return new String[]{String.valueOf(code), b.toString("UTF-8")};
        } catch (Exception e) {
            return new String[]{"0", String.valueOf(e.getMessage())};
        }
    }

    private static String cut(String s) { return s == null ? "" : s.length() > 300 ? s.substring(0, 300) : s; }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
