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
        if (!rows.isEmpty()) list.addView(button(this, "📋 انسخ القائمة", PALE, INK, v -> copyList(rows)), full(this, 40, 4));

        for (JSONObject o : rows) {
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
            c.addView(tv(this, line.toString(), 13, MUTED, false));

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
