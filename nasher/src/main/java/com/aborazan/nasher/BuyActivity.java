package com.aborazan.nasher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import static com.aborazan.nasher.Ui.*;

/** «🛒 دوّر بايعين»: what to buy, how many ads to read; then the sellers, cheapest first. */
public class BuyActivity extends Activity {
    private EditText q, city, max;
    private TextView countBtn;
    private int count;
    private LinearLayout list;
    private boolean onlyStars;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);

        col.addView(tv(this, "🛒 دوّر بايعين", 22, GREEN, true));
        col.addView(tv(this, "يدوّر في حراج على اللي تبي تشتريه، ويقرأ كل إعلان: السعر والمدينة والبايع ورقمه إذا كاتبه.", 13, MUTED, false));

        LinearLayout c1 = card(this);
        q = input(this, Buy.lastQuery(this), "وش تبي تشتري؟ مثل: عود كمبودي", false);
        c1.addView(q, lp(0));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        city = input(this, Buy.lastCity(this), "المدينة (اختياري)", false);
        max = input(this, Buy.lastMax(this), "أعلى سعر (اختياري)", false);
        max.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams h = new LinearLayout.LayoutParams(0, -2, 1);
        h.setMarginEnd(dp(this, 6));
        r.addView(city, h);
        r.addView(max, new LinearLayout.LayoutParams(0, -2, 1));
        c1.addView(r, lp(8));
        count = Buy.lastCount(this);
        countBtn = button(this, "", PALE, INK, v -> pickCount());
        c1.addView(countBtn, full(this, 44, 8));
        showCount();
        c1.addView(button(this, "🔍 ابدأ البحث", GREEN, WHITE, v -> start()), full(this, 50, 8));
        col.addView(c1);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
        t1.setMarginEnd(dp(this, 6));
        tabs.addView(button(this, "📋 نتيجة آخر بحث", WHITE, INK, v -> { onlyStars = false; fill(); }), t1);
        tabs.addView(button(this, "⭐ المحفوظين", WHITE, INK, v -> { onlyStars = true; fill(); }), new LinearLayout.LayoutParams(0, dp(this, 42), 1));
        col.addView(tabs, lp(10));

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); fill(); }

    private LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(this, top), 0, 0);
        return p;
    }

    private void showCount() {
        int sec = count * 9; // open + read + a person's pause
        String t = sec < 120 ? sec + " ثانية" : (sec / 60) + " دقيقة";
        countBtn.setText("عدد الإعلانات: " + count + "  (تقريبًا " + t + ")");
    }

    private void pickCount() {
        final int[] opts = {10, 20, 30, 50, 75, 100, 150, 200, 300};
        String[] names = new String[opts.length];
        for (int i = 0; i < opts.length; i++) names[i] = opts[i] + " إعلان";
        new AlertDialog.Builder(this).setTitle("كم إعلان أقرأ؟")
                .setItems(names, (d, w) -> { count = opts[w]; showCount(); }).show();
    }

    private void start() {
        String s = q.getText().toString().trim();
        if (s.isEmpty()) { Toast.makeText(this, "اكتب وش تبي تشتري", Toast.LENGTH_SHORT).show(); return; }
        Buy.form(this, s, city.getText().toString().trim(), max.getText().toString().trim(), count);
        startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_BUY, s).putExtra(HarajActivity.EXTRA_BUY_COUNT, count));
    }

    // ------------------------------------------------------------------ the sellers

    private void fill() {
        list.removeAllViews();
        JSONArray a = onlyStars ? Buy.starred(this) : Buy.results(this);
        String wantCity = Buy.lastCity(this);
        long maxP = -1;
        try { maxP = Long.parseLong(Buy.lastMax(this).replaceAll("[^0-9]", "")); } catch (Exception ignored) {}
        List<JSONObject> rows = new ArrayList<>();
        int hidden = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (!onlyStars) {
                long p = Buy.price(o);
                if (maxP > 0 && p > maxP) { hidden++; continue; }
                if (!wantCity.isEmpty() && !o.optString("city").isEmpty() && !o.optString("city").contains(wantCity) && !wantCity.contains(o.optString("city"))) { hidden++; continue; }
            }
            rows.add(o);
        }
        rows.sort((x, y) -> {
            long px = Buy.price(x), py = Buy.price(y);
            if (px < 0 && py < 0) return 0;
            if (px < 0) return 1;
            if (py < 0) return -1;
            return Long.compare(px, py);
        });
        int withPhone = 0;
        for (JSONObject o : rows) if (o.optJSONArray("phones") != null && o.optJSONArray("phones").length() > 0) withPhone++;
        String head = onlyStars ? "⭐ " + rows.size() + " بايع محفوظ"
                : rows.isEmpty() ? "ما فيه نتيجة للحين — اكتب وش تبي واضغط «🔍 ابدأ البحث»."
                : "📋 «" + Buy.lastQuery(this) + "»: " + rows.size() + " إعلان · 📞 " + withPhone + " فيه رقم" + (hidden > 0 ? " · مخفي " + hidden + " (السعر أو المدينة)" : "");
        TextView ht = tv(this, head, 13, MUTED, false);
        ht.setPadding(dp(this, 6), dp(this, 12), dp(this, 6), dp(this, 4));
        list.addView(ht);
        Deals.Report rep = Deals.judge(rows);
        if (!rows.isEmpty()) {
            LinearLayout acts = new LinearLayout(this);
            acts.setOrientation(LinearLayout.HORIZONTAL);
            acts.addView(small("💬 رسالة واتساب", v -> whatsappMenu(rep)));
            acts.addView(small("📤 أرسل لـClaude", v -> toClaude(rep)));
            acts.addView(small("📋 انسخ", v -> copyList(rows)));
            list.addView(acts, lp(4));
            if (!rep.top.isEmpty()) {
                LinearLayout tc = card(this);
                tc.setBackground(round(this, 0xFFFFF4D6, 16));
                StringBuilder tb = new StringBuilder("⭐ أحسن العروض (تقييم ناشر بالأرقام)\n");
                for (int i = 0; i < rep.top.size(); i++)
                    tb.append(i == 0 ? "🥇 " : i == 1 ? "🥈 " : "🥉 ").append(rep.top.get(i).o.optString("title")).append("\n    ").append(rep.top.get(i).reason).append('\n');
                if (rep.median > 0) tb.append(String.format(java.util.Locale.US, "\n📊 المتوسط %,d ريال · من %,d إلى %,d", rep.median, rep.min, rep.max));
                tc.addView(tv(this, tb.toString().trim(), 13, INK, false));
                list.addView(tc);
            }
        }

        for (Deals.Deal dl : rep.deals) {
            JSONObject o = dl.o;
            LinearLayout c = card(this);
            c.addView(tv(this, o.optString("title", "(بدون عنوان)"), 15, INK, true));
            long p = Buy.price(o);
            String pt = o.optString("priceText");
            StringBuilder line = new StringBuilder(!pt.isEmpty() ? "💰 " + pt : p >= 0 ? String.format(java.util.Locale.US, "💰 %,d ريال", p) : "💰 السعر غير مكتوب");
            if (!o.optString("city").isEmpty()) line.append(" · 📍 ").append(o.optString("city"));
            if (!o.optString("time").isEmpty()) line.append(" · ").append(o.optString("time"));
            if (!o.optString("seller").isEmpty()) line.append("\n👤 ").append(o.optString("seller"));
            JSONArray ph = o.optJSONArray("phones");
            String phone = ph != null && ph.length() > 0 ? ph.optString(0) : "";
            if (!phone.isEmpty()) line.append("\n📞 ").append(phone);
            String sl = dl.specs.line();
            if (!sl.isEmpty()) line.append("\n⚙️ ").append(sl);
            c.addView(tv(this, line.toString(), 13, MUTED, false));
            if (!dl.badge.isEmpty()) c.addView(tv(this, dl.badge, 13, dl.suspicious ? RED : OK, true));

            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(0, dp(this, 8), 0, 0);
            if (!phone.isEmpty()) {
                r.addView(small("📞", v -> open("tel:" + phone)));
                r.addView(small("💬 واتساب", v -> open("https://wa.me/966" + phone.substring(1))));
            }
            r.addView(small("🗨️ الإعلان", v -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_OPEN, o.optString("url")))));
            boolean st = Buy.isStarred(this, o.optString("id"));
            r.addView(small(st ? "★ محفوظ" : "☆ احفظ", v -> { Buy.star(this, o, !Buy.isStarred(this, o.optString("id"))); fill(); }));
            c.addView(r);
            list.addView(c);
        }
    }

    // ------------------------------------------------------------------ 💬 the WhatsApp message · 📤 for Claude

    private void whatsappMenu(Deals.Report rep) {
        String[] opts = {"أول 10 عروض (الأرخص)", "كل العروض (" + rep.deals.size() + ")", "⭐ المحفوظين بس"};
        new AlertDialog.Builder(this).setTitle("💬 وش أحط في الرسالة؟").setItems(opts, (d, w) -> {
            Deals.Report r = rep;
            int limit = w == 0 ? 10 : 1000;
            if (w == 2) {
                JSONArray s = Buy.starred(this);
                List<JSONObject> st = new ArrayList<>();
                for (int i = 0; i < s.length(); i++) st.add(s.optJSONObject(i));
                if (st.isEmpty()) { Toast.makeText(this, "ما عندك محفوظين — اضغط ☆ احفظ على العروض", Toast.LENGTH_LONG).show(); return; }
                r = Deals.judge(st);
            }
            String msg = Deals.whatsapp(onlyStars || w == 2 ? "عروض محفوظة" : Buy.lastQuery(this), r, limit);
            preview("💬 رسالة واتساب", msg, true);
        }).show();
    }

    private void toClaude(Deals.Report rep) {
        String msg = Deals.forClaude(onlyStars ? "عروض محفوظة" : Buy.lastQuery(this), rep);
        preview("📤 أرسل لـClaude", msg, false);
    }

    /** The text, then: WhatsApp / share (Claude app…) / copy. */
    private void preview(String title, String msg, boolean whatsapp) {
        TextView t = tv(this, msg, 12, INK, false);
        t.setTextIsSelectable(true);
        t.setPadding(dp(this, 18), dp(this, 8), dp(this, 18), dp(this, 8));
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title).setView(sv)
                .setNeutralButton("📋 نسخ", (d, w) -> {
                    ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(title, msg));
                    Toast.makeText(this, "✅ نسخت", Toast.LENGTH_SHORT).show();
                });
        if (whatsapp) b.setPositiveButton("💬 افتح الواتساب", (d, w) -> share(msg, "com.whatsapp"));
        else b.setPositiveButton("📤 شارك (اختر Claude)", (d, w) -> share(msg, null));
        b.setNegativeButton("إغلاق", null).show();
    }

    private void share(String text, String pkg) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        if (pkg != null) {
            try { startActivity(new Intent(i).setPackage(pkg)); return; } catch (Exception ignored) {}
            try { startActivity(new Intent(i).setPackage("com.whatsapp.w4b")); return; } catch (Exception ignored) {}
        }
        try { startActivity(Intent.createChooser(i, "أرسل إلى")); }
        catch (Exception e) { Toast.makeText(this, "ما لقيت تطبيق", Toast.LENGTH_SHORT).show(); }
    }

    private View small(String text, View.OnClickListener l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 38), 1);
        p.setMarginEnd(dp(this, 4));
        View b = button(this, text, PALE, INK, l);
        b.setLayoutParams(p);
        return b;
    }

    private void open(String uri) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri))); }
        catch (Exception e) { Toast.makeText(this, "ما قدرت أفتحه", Toast.LENGTH_SHORT).show(); }
    }

    private void copyList(List<JSONObject> rows) {
        StringBuilder b = new StringBuilder("🛒 «" + Buy.lastQuery(this) + "» من حراج\n\n");
        int n = 1;
        for (JSONObject o : rows) {
            long p = Buy.price(o);
            JSONArray ph = o.optJSONArray("phones");
            b.append(n++).append(") ").append(o.optString("title")).append('\n')
                    .append(!o.optString("priceText").isEmpty() ? o.optString("priceText") : p >= 0 ? p + " ريال" : "السعر غير مكتوب")
                    .append(o.optString("city").isEmpty() ? "" : " · " + o.optString("city"))
                    .append(ph != null && ph.length() > 0 ? " · " + ph.optString(0) : "").append('\n')
                    .append(o.optString("url")).append("\n\n");
        }
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("البايعين", b.toString().trim()));
        Toast.makeText(this, "✅ نسخت القائمة", Toast.LENGTH_SHORT).show();
    }
}
