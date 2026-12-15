package com.aborazan.salla;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/**
 * Bubble tapped in WhatsApp: a small box over the chat with the copied order in one line,
 * and two choices — do it in Salla right now, or open it in the app to review.
 */
public class QuickActivity extends Activity {
    private FrameLayout root;
    private boolean read;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.gate(this)) return;
        root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setBackgroundColor(0x33000000);
        root.setOnClickListener(v -> finish()); // tap outside = close
        setContentView(root);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has || read) return;
        read = true; // Android lets us read the clipboard only once this screen has focus
        String t = "";
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) t = String.valueOf(d.getItemAt(0).coerceToText(this));
        } catch (Exception ignored) {}
        if (getIntent().getBooleanExtra("auto", false)) { auto(t); return; }
        if (t.trim().isEmpty()) {
            Toast.makeText(this, "انسخ رسالة الطلب أول (اضغط عليها مطوّل ← نسخ)", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (showMulti(t)) return;
        if (startRead(this, t)) { finish(); return; }
        if (startTrack(this, t)) { finish(); return; }
        if (askCancel(t)) return;
        if (startLabels(this, t)) { finish(); return; }
        java.util.List<String> inos = Order.intlNos(t);
        intlPrint = Order.intlPrint(t);
        intlText = t;
        if (!inos.isEmpty()) { showIntl(inos); return; }
        if (Order.isOurConfirmation(t)) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("#\\s*(\\d{6,})").matcher(Order.latinDigits(t));
            if (!m.find()) {
                Toast.makeText(this, "⛔ هذي رسالة التأكيد حقتنا وما فيها رقم الطلب", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            String name = "";
            java.util.regex.Matcher g = java.util.regex.Pattern.compile("السلام عليكم\\s+([^\\n🌹]+)").matcher(t);
            if (g.find()) name = g.group(1).trim();
            showWaybill(m.group(1), name);
            return;
        }
        show(Order.receive(this, t));
    }

    /** A message was copied in WhatsApp: an order goes straight to Salla (inside the app); anything else is ignored. */
    private void auto(String t) {
        boolean tap = getIntent().getBooleanExtra("tap", false);
        if (t.trim().isEmpty()) { if (tap) Toast.makeText(this, "انسخ رسالة الطلب أول (اضغط عليها مطوّل ← نسخ)", Toast.LENGTH_LONG).show(); finish(); return; }
        if (showMulti(t)) return;
        if (startRead(this, t)) { finish(); return; }
        if (startTrack(this, t)) { finish(); return; }
        if (askCancel(t)) return;
        if (startLabels(this, t)) { finish(); return; }
        java.util.List<String> inos = Order.intlNos(t);
        intlPrint = Order.intlPrint(t);
        intlText = t;
        if (!inos.isEmpty()) { showIntl(inos); return; }
        if (Order.isOurConfirmation(t)) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("#\\s*(\\d{6,})").matcher(Order.latinDigits(t));
            if (!m.find()) { Toast.makeText(this, "⛔ هذي رسالة التأكيد حقتنا وما فيها رقم الطلب", Toast.LENGTH_LONG).show(); finish(); return; }
            String name = "";
            java.util.regex.Matcher g = java.util.regex.Pattern.compile("السلام عليكم\\s+([^\\n🌹]+)").matcher(t);
            if (g.find()) name = g.group(1).trim();
            showWaybill(m.group(1), name);
            return;
        }
        Order p = Order.parse(t);
        boolean looks = p.phone.replaceAll("\\D", "").length() >= 7 || !p.amount.isEmpty() || !p.items.isEmpty() || !p.shortAddr.isEmpty();
        // 🤖 a messy order: Claude writes it in the app's own shape (owners with a key; never twice; not a 2nd part of an order)
        if (!getIntent().getBooleanExtra("tidied", false) && Brain.ready(this)
                && (looks ? !p.missing().isEmpty() && !Order.openRecent(this) : orderish(t))) { tidy(t, p, tap); return; }
        if (!looks) { if (tap) Toast.makeText(this, "📋 اللي نسخته مو رسالة طلب", Toast.LENGTH_LONG).show(); finish(); return; }
        Order o = Order.receive(this, t);
        if (!o.missing().isEmpty()) {
            Toast.makeText(this, "📝 الطلب ناقص " + String.join(" و", o.missing()) + " — انسخ الباقي", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Order dup = Order.prefs(this).getBoolean("noDup", false) ? Order.sameAs(this, o) : null; // «منع تكرار الطلب» in the main screen
        if (dup != null) {
            Toast.makeText(this, "⚠️ هذا الطلب انضاف من قبل #" + dup.sallaNo + " — ما سويت شي (منع التكرار شغّال)", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        show(o); // 🤖 إنشاء بس / 📦 إنشاء + بوليصة
    }

    // ------------------------------------------------------------------ 🤖 tidying a messy order message
    private String aiNote;

    /** Not parsed, but maybe an order (worth asking about): digits enough for a phone, or order words. */
    private static boolean orderish(String t) {
        String l = Order.latinDigits(t);
        if (l.length() > 1500 || l.trim().length() < 12) return false;
        return l.replaceAll("\\D", "").length() >= 9 || java.util.regex.Pattern.compile("مدفوع|تحويل|حولت|ريال|عنوان|الطلب|حبة|حبتين|ثنتين|كرتون|شحن|سمسا|ارامكس").matcher(t).find();
    }

    private void tidy(String t, Order before, boolean tap) {
        Toast.makeText(this, "🤖 أرتب الرسالة…", Toast.LENGTH_SHORT).show();
        final String products = Products.forAi(this);
        new Thread(() -> {
            String sys = "You tidy a Saudi merchant's WhatsApp order message (Arabic, any dialect) into the exact shape his app reads. Reply ONE JSON object only:\n"
                    + "{\"order\": true|false, \"text\": \"the tidy message\", \"changes\": [\"short Arabic notes of what you rewrote\"], \"missing\": [\"what is really missing, in Arabic\"]}\n"
                    + "order=false if it is not an order at all (chat, question, ad) - then text is empty.\n"
                    + "The tidy message, one item per line, in this order, leaving out any line the message does not give:\n"
                    + "<customer name>\n<mobile, digits only, Saudi as 05XXXXXXXX>\n<national short address: 4 Latin letters + 4 digits, e.g. RRRD2929>\n<city and district / written address, one line>\nالطلب:\n<product> ×<qty>   (one line per product)\n<payment and amount: «مدفوع 250» | «غير مدفوع 250» | «الدفع عند الاستلام 250»>\n<courier if written: سمسا | ارامكس | DHL>\n"
                    + "Rules: NEVER invent anything - no name, number, address, product, amount or courier that is not in the message. Copy every number exactly (only turn Arabic-Indic digits to 0-9 and number words for a quantity like ثنتين=2). "
                    + "Keep the amount exactly as written; if payment state is not written, write only the amount with no payment word. "
                    + "If a product clearly matches one in the store list below, write the list's exact name; otherwise keep the words as written. "
                    + "Put what is missing (name, mobile, short address when it ships) in missing, do not fill it.\n\nStore products:\n" + (products.isEmpty() ? "(none saved)" : products);
            String[] err = new String[1];
            String r = Brain.ask(this, sys, t, 600, err);
            org.json.JSONObject j = Brain.json(r);
            runOnUiThread(() -> tidied(t, before, tap, j, err[0]));
        }).start();
    }

    private void tidied(String t, Order before, boolean tap, org.json.JSONObject j, String err) {
        if (isFinishing()) return;
        String text = j == null ? "" : j.optString("text").trim();
        if (j == null || !j.optBoolean("order") || text.isEmpty()) {
            if (j == null && err != null) Toast.makeText(this, "🤖 ما قدرت أرتبها (" + err + ")", Toast.LENGTH_SHORT).show();
            plain(t, tap);
            return;
        }
        Order a = Order.parse(text);
        // guards: nothing new — every digit of its phone and its amount was in the message
        String src = Order.latinDigits(t).replaceAll("\\D", "");
        String ph = a.phone.replaceAll("\\D", "");
        String ph9 = ph.length() > 9 ? ph.substring(ph.length() - 9) : ph;
        boolean phoneOk = ph.isEmpty() || src.contains(ph9);
        String am = Order.latinDigits(a.amount).replaceAll("[^0-9]", "");
        boolean amountOk = am.isEmpty() || src.contains(am) || (!before.amount.isEmpty() && Order.latinDigits(before.amount).replaceAll("[^0-9]", "").equals(am));
        boolean better = a.missing().size() < before.missing().size() || (before.phone.isEmpty() && !a.phone.isEmpty()) || (before.items.isEmpty() && !a.items.isEmpty());
        if (!phoneOk || !amountOk || !better) {
            if (!phoneOk || !amountOk) Toast.makeText(this, "🤖 رتبها بس غيّر رقم — تجاهلت ترتيبه", Toast.LENGTH_LONG).show();
            plain(t, tap);
            return;
        }
        StringBuilder note = new StringBuilder("رتبتها بالذكاء");
        org.json.JSONArray ch = j.optJSONArray("changes");
        for (int k = 0; ch != null && k < ch.length() && k < 4; k++) note.append("\n• ").append(ch.optString(k));
        Order o = Order.receive(this, text);
        if (!o.missing().isEmpty()) {
            Toast.makeText(this, "🤖 رتبتها — بس ناقص " + String.join(" و", o.missing()) + " — انسخ الباقي", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        aiNote = note.toString();
        show(o);
    }

    /** As before the tidying: the message as it came. */
    private void plain(String t, boolean tap) {
        Intent i = new Intent(getIntent()).putExtra("tidied", true);
        setIntent(i);
        auto(t);
    }

    /** Small bubbles right under the floating one (🤖 create / 📦 create + label) and a short summary beside them. */
    private void show(Order o) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int[] off = new int[2];
        root.getLocationOnScreen(off); // the bubble's position is on the whole screen; this view starts under the status bar
        int bw = getIntent().getIntExtra("bw", dp(this, 56)), bh = getIntent().getIntExtra("bh", dp(this, 56));
        int bx = getIntent().getIntExtra("bx", dp(this, 10)) - off[0];
        int by = getIntent().getIntExtra("by", dp(this, 220)) - off[1];
        int size = dp(this, 50), gap = dp(this, 8);
        int colX = bx + (bw - size) / 2;
        boolean ok0 = o.missing().isEmpty();
        boolean labelChoice = (o.paid() || o.cod()) && o.needsShipping(); // 📦: create + issue the shipping label — never for an unpaid order
        boolean onlyLabel = labelChoice && o.direct; // «هدية / بوليصة / كاش»: straight to create + label
        int colH = size * (labelChoice && !onlyLabel ? 2 : 1) + gap * (labelChoice && !onlyLabel ? 1 : 0);
        int top = by + bh + gap;
        if (top + colH > root.getHeight() - gap) top = Math.max(gap, by - gap - colH); // no room under it: above
        boolean ok = o.missing().isEmpty();

        // «الطلب:» lines → «منتجاتي»
        java.util.List<Catalog.Match> items = o.intl() || o.items.isEmpty() ? new java.util.ArrayList<>() : Catalog.matchAll(this, o.items);
        String itemsBad = null; // a line that isn't one product
        float sum = 0;
        boolean sumKnown = !items.isEmpty();
        for (Catalog.Match mm : items) {
            float t = mm.total();
            if (t < 0) sumKnown = false; else sum += t;
        }
        float amt = Catalog.parse(o.amount);
        String sumOff = sumKnown && amt >= 0 && Math.abs(sum - amt) > 0.5f
                ? "مجموع المنتجات " + Order.money(sum) + " والمبلغ في الرسالة " + Order.money(amt) : null;
        final String bad = itemsBad;

        Order dup = ok ? Order.sameAs(this, o) : null;
        String warn = dup != null ? "هذا الطلب انضاف من قبل #" + dup.sallaNo : sumOff;
        final boolean[] armed = {warn == null};
        View go = circle(ok ? "🤖" : "🚫", ok ? (bad != null ? ORANGE : warn != null ? ORANGE : TEAL) : 0xFFB9B4A8, v -> {
            if (!ok) { Toast.makeText(this, "⛔ ناقص " + String.join(" و", o.missing()), Toast.LENGTH_LONG).show(); return; }
            if (!armed[0]) { armed[0] = true; Toast.makeText(this, "⚠️ " + warn + " — اضغط مرة ثانية لو تبي تكمل", Toast.LENGTH_LONG).show(); return; }
            if (startInSalla(this, o)) finish();
        });
        int next = top;
        if (!onlyLabel) { root.addView(go, at(colX, top, size, size)); next = top + size + gap; }
        if (labelChoice) {
            final String lwarn = warn;
            final boolean[] larmed = {lwarn == null};
            View label = circle("📦", bad != null || lwarn != null ? ORANGE : 0xFF2E7D5B, v -> {
                    if (!larmed[0]) { larmed[0] = true; Toast.makeText(this, "⚠️ " + lwarn + " — اضغط مرة ثانية لو تبي تكمل", Toast.LENGTH_LONG).show(); return; }
                if (startInSalla(this, o, true)) finish();
            });
            root.addView(label, at(colX, next, size, size));
            next += size + gap;
        }

        // the summary card beside them, on the side with more room
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(round(this, WHITE, 14));
        card.setElevation(dp(this, 6));
        int pad = dp(this, 10);
        card.setPadding(pad, pad / 2 + 2, pad, pad / 2 + 2);
        card.setClickable(true);
        if (Stores.count(this) > 1) card.addView(tv(this, "🏪 " + Stores.activeName(this), 14, INK, true));
        card.addView(tv(this, o.title(), 15, TEAL, true));
        if (aiNote != null) card.addView(tv(this, "🤖 " + aiNote, 12, ORANGE, true));
        card.addView(tv(this, line(o), 13, INK, false));
        for (Catalog.Match mm : items) card.addView(itemRow(mm));
        if (sumKnown && sumOff == null) card.addView(tv(this, "الإجمالي " + Order.money(sum) + " ريال" + (amt >= 0 ? " ✓" : ""), 13, OK, true));
        if (bad != null) card.addView(tv(this, "⚠️ " + bad + " — بيحط المنتج الافتراضي", 13, RED, true));
        if (sumOff != null) card.addView(tv(this, "⚠️ " + sumOff, 13, RED, true));
        if (dup != null) card.addView(tv(this, "⚠️ هذا الطلب انضاف من قبل #" + dup.sallaNo + " يوم " + new java.text.SimpleDateFormat("d/M h:mm a", new java.util.Locale("ar")).format(new java.util.Date(dup.at)), 13, RED, true));
        String cn = o.courierFor(this);
        card.addView(tv(this, !ok ? "⛔ ناقص " + String.join(" و", o.missing())
                : onlyLabel ? (o.intl() ? "📦 إنشاء ← بوليصة " + (cn.isEmpty() ? "(يسألك عن الشركة)" : cn) + " ← الأوراق لرقمك" : "📦 إنشاء + بوليصة" + (cn.isEmpty() ? "" : " " + cn))
                : o.intl() ? (o.paid() ? "🤖 إنشاء بس   📦 إنشاء ← بوليصة " + (cn.isEmpty() ? "(يسألك عن الشركة)" : cn) + " ← الأوراق لرقمك" : "🤖 إنشاء + رابط دفع (البوليصة بعد الدفع: «طلب دولي»)")
                : labelChoice ? "🤖 إنشاء بس   📦 إنشاء + بوليصة" : !o.paid() ? "🤖 إنشاء (بدون بوليصة — غير مدفوع)" : "🤖 تنفيذ مباشر", 12, ok ? MUTED : RED, !ok));
        boolean rightSide = colX + size / 2 < dm.widthPixels / 2;
        int cardW = rightSide ? root.getWidth() - (colX + size + gap) - gap : colX - gap * 2;
        cardW = Math.max(dp(this, 150), Math.min(cardW, dp(this, 290)));
        int cardX = rightSide ? colX + size + gap : colX - gap - cardW;
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(cardW, -2);
        cl.gravity = Gravity.TOP | Gravity.LEFT;
        cl.leftMargin = Math.max(gap, cardX);
        cl.topMargin = top;
        root.addView(card, cl);
    }

    /** «طلب دولي» + order numbers copied: one 📦 — each order's products become the international one, its DHL label is issued, the papers go to his number. */
    private void showIntl(java.util.List<String> nos) {
        int[] off = new int[2];
        root.getLocationOnScreen(off);
        int bw = getIntent().getIntExtra("bw", dp(this, 56)), bh = getIntent().getIntExtra("bh", dp(this, 56));
        int bx = getIntent().getIntExtra("bx", dp(this, 10)) - off[0];
        int by = getIntent().getIntExtra("by", dp(this, 220)) - off[1];
        int size = dp(this, 50), gap = dp(this, 8);
        int colX = bx + (bw - size) / 2;
        int top = by + bh + gap;
        if (top + size > root.getHeight() - gap) top = Math.max(gap, by - gap - size);
        String staff = Store.staffPhone(this);
        final boolean pr = intlPrint;
        View go = circle(pr ? "🖨️" : "📦", staff.isEmpty() ? RED : TEAL, v -> {
            if (Store.staffPhone(this).isEmpty()) { Toast.makeText(this, "⚙️ اكتب «رقم الواتساب اللي توصله الأوراق» في إعدادات متجري أول", Toast.LENGTH_LONG).show(); return; }
            if (pr) { if (startIntl(this, nos, true, "", null)) finish(); return; }
            org.json.JSONObject per = couriersPerNo(intlText, nos);
            String all = Order.courierName(Order.courierIn(linesWithout(intlText, nos)));
            // international: the message's company; none written = whichever Salla offers for that address (never the store's default)
            String def = all;
            boolean missing = false;
            if (missing) {
                String[] names = {"سمسا", "أرامكس", "DHL"};
                new android.app.AlertDialog.Builder(this)
                        .setTitle("🚚 الشحن الدولي — " + (nos.size() - per.length()) + " طلب ما تحددت شركته")
                        .setItems(names, (d, w) -> { if (startIntl(this, nos, false, names[w], per)) finish(); })
                        .setNegativeButton("إلغاء", null).show();
                return;
            }
            if (startIntl(this, nos, false, def, per)) finish();
        });
        root.addView(go, at(colX, top, size, size));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(round(this, WHITE, 14));
        card.setElevation(dp(this, 6));
        int pad = dp(this, 10);
        card.setPadding(pad, pad / 2 + 2, pad, pad / 2 + 2);
        card.setClickable(true);
        card.addView(tv(this, (pr ? "🖨️ طباعة بوليصة — " : "🌍 طلب دولي — ") + nos.size() + (nos.size() == 1 ? " طلب" : " طلبات"), 15, TEAL, true));
        card.addView(tv(this, "#" + String.join(" • #", nos), 13, INK, false));
        String shipTo = "";
        if (!pr) {
            org.json.JSONObject per = couriersPerNo(intlText, nos);
            String all = Order.courierName(Order.courierIn(linesWithout(intlText, nos)));
            String def = all.isEmpty() ? Store.intlCarrier(this) : all;
            shipTo = per.length() == 0 ? (Store.ASK.equals(def) ? "(يسألك عن الشركة)" : def)
                    : per.length() == nos.size() ? "حسب المكتوب جنب كل رقم" : "حسب المكتوب، والباقي " + (Store.ASK.equals(def) ? "يسألك" : def);
        }
        if (Stores.count(this) > 1) card.addView(tv(this, "🏪 " + Stores.activeName(this), 14, INK, true));
        card.addView(tv(this, pr ? "البوليصة الصادرة + الفاتورة بالإنجليزي + جهّزوا ← لرقمك (ما يغيّر شي في الطلب)" : "📦 «" + Store.intlProduct(this) + "» بدل المنتجات ← بوليصة " + shipTo + " ← الأوراق لرقمك", 12, MUTED, false));
        if (staff.isEmpty()) card.addView(tv(this, "⛔ اكتب رقم الواتساب في ⚙️ إعدادات متجري", 13, RED, true));
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean rightSide = colX + size / 2 < dm.widthPixels / 2;
        int cardW = rightSide ? root.getWidth() - (colX + size + gap) - gap : colX - gap * 2;
        cardW = Math.max(dp(this, 150), Math.min(cardW, dp(this, 290)));
        int cardX = rightSide ? colX + size + gap : colX - gap - cardW;
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(cardW, -2);
        cl.gravity = Gravity.TOP | Gravity.LEFT;
        cl.leftMargin = Math.max(gap, cardX);
        cl.topMargin = top;
        root.addView(card, cl);
    }

    private boolean intlPrint;
    private String intlText = "";

    /** «طلب دولي» with a courier written beside a number: {number: courier as Salla names it}. */
    static org.json.JSONObject couriersPerNo(String text, java.util.List<String> nos) {
        org.json.JSONObject m = new org.json.JSONObject();
        if (text == null) return m;
        for (String line : text.split("\n")) {
            String l = Order.latinDigits(line), c = Order.courierName(Order.courierIn(line));
            if (c.isEmpty()) continue;
            for (String no : nos) if (l.contains(no)) try { m.put(no, c); } catch (Exception ignored) {}
        }
        return m;
    }

    /** «طلب دولي» with a city written beside a number («303837541 دبي»): {number: city}. */
    static org.json.JSONObject citiesPerNo(String text, java.util.List<String> nos) {
        org.json.JSONObject m = new org.json.JSONObject();
        if (text == null) return m;
        for (String line : text.split("\n")) {
            String l = Order.latinDigits(line);
            for (String no : nos) if (l.contains(no)) {
                String c = l.replace(no, " ").replaceAll("[0-9#]", " ");
                c = Order.COURIER_DHL.matcher(c).replaceAll(" ");
                c = Order.COURIER_SMSA.matcher(c).replaceAll(" ");
                c = Order.COURIER_ARAMEX.matcher(c).replaceAll(" ");
                c = c.replaceAll("[\\s\\p{P}\\p{S}]+", " ").trim();
                if (!c.isEmpty()) try { m.put(no, c); } catch (Exception ignored) {}
            }
        }
        return m;
    }

    /** The message's lines that have none of the numbers (a courier there is for all of them). */
    static String linesWithout(String text, java.util.List<String> nos) {
        StringBuilder b = new StringBuilder();
        if (text == null) return "";
        for (String line : text.split("\n")) {
            String l = Order.latinDigits(line);
            boolean has = false;
            for (String no : nos) if (l.contains(no)) { has = true; break; }
            if (!has) b.append(line).append('\n');
        }
        return b.toString();
    }

    /** «عدة طلبات»: each message an order, all made one after another (with or without labels). */
    private boolean showMulti(String t) {
        if (!Order.isMulti(t)) return false;
        if (!Store.ready(this)) { Toast.makeText(this, "⚙️ كمّل «إعدادات متجري» أول", Toast.LENGTH_LONG).show(); finish(); return true; }
        java.util.List<String> blocks = Order.multiBlocks(t);
        final java.util.List<Long> ok = new java.util.ArrayList<>();
        StringBuilder list = new StringBuilder();
        long base = System.currentTimeMillis();
        int k = 0, bad = 0;
        for (String b : blocks) {
            k++;
            Order o = Order.parse(b);
            o.id = base + k; o.at = o.id;
            java.util.List<String> miss = o.missing();
            String why = !miss.isEmpty() ? "ناقص " + String.join("، ", miss)
                    : SallaWebActivity.unsupported(o) != null ? "ما عرفت مدفوع ولا لا"
                    : (o.intl() || o.needsShipping()) && o.courierFor(this).isEmpty() ? "بدون شركة شحن" : null;
            list.append(k).append(". ").append(o.title());
            if (o.intl()) list.append(" 🌍 ").append(o.country);
            if (!o.amount.isEmpty()) list.append(" • ").append(o.amount);
            if (why != null) { list.append(" — ⛔ ").append(why).append(" (يتخطاه)"); bad++; }
            else { list.append(o.paid() ? " ✅ مدفوع" : o.cod() ? " 🚚 عند الاستلام" : " ⚠️ غير مدفوع"); o.save(this); ok.add(o.id); }
            list.append("\n");
        }
        if (ok.isEmpty()) { NoticeActivity.show(this, "🧾 عدة طلبات", (blocks.isEmpty() ? "ما لقيت طلبات — بين كل طلب والثاني سطر فاضي" : list.toString()) ); finish(); return true; }
        android.app.AlertDialog.Builder d = new android.app.AlertDialog.Builder(this)
                .setTitle("🧾 " + ok.size() + " طلب" + (bad > 0 ? " (" + bad + " يتخطاها)" : "") + " — 🏪 " + Stores.activeName(this))
                .setMessage(list.toString().trim())
                .setPositiveButton("🤖 أنشئها كلها", (x, w) -> { startMulti(ok, false); finish(); })
                .setNeutralButton("📦 مع البوليصات", (x, w) -> { startMulti(ok, true); finish(); })
                .setNegativeButton("إلغاء", (x, w) -> finish())
                .setOnCancelListener(x -> finish());
        d.show();
        return true;
    }
    private void startMulti(java.util.List<Long> ids, boolean label) {
        org.json.JSONArray a = new org.json.JSONArray();
        for (Long id : ids) a.put(id);
        startActivity(new Intent(this, SallaWebActivity.class).putExtra("multiIds", a.toString()).putExtra("multiLabel", label)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(this, "🧾 بدأ " + ids.size() + " طلب ورا بعض — التقدم فوق الفقاعة", Toast.LENGTH_LONG).show();
    }

    /** «بيانات طلبات» + numbers: each order read and sent to his number as a ready message. */
    static boolean startRead(Activity a, String t) {
        if (!Order.isRead(t)) return false;
        java.util.List<String> nos = Order.readNos(t);
        if (nos.isEmpty()) { Toast.makeText(a, "⛔ «بيانات طلبات» بدون أرقام", Toast.LENGTH_LONG).show(); return true; }
        String c = Order.courierName(Order.courierIn(QuickActivity.linesWithout(t, nos)));
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("readNos", new org.json.JSONArray(nos).toString()).putExtra("readCourier", c.isEmpty() ? "ارامكس" : c)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, "📖 يقرأ " + nos.size() + " طلب — التقدم فوق الفقاعة", Toast.LENGTH_LONG).show();
        return true;
    }

    /** «تتبع بوليصات» + numbers: their state read on the couriers' pages. */
    static boolean startTrack(Activity a, String t) {
        java.util.List<String> nos = Order.trackNos(t);
        if (!Order.isTrack(t)) return false;
        if (nos.isEmpty()) { Toast.makeText(a, "⛔ «تتبع بوليصات» بدون أرقام", Toast.LENGTH_LONG).show(); return true; }
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("trackNos", new org.json.JSONArray(nos).toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, "🔎 يتتبع " + nos.size() + " — التقدم فوق الفقاعة", Toast.LENGTH_LONG).show();
        return true;
    }

    /** «إلغاء بوليصات» + numbers: asked once (it can't be undone), then each label cancelled and checked. */
    private boolean askCancel(String t) {
        final java.util.List<String> nos = Order.cancelNos(t);
        if (!Order.isCancel(t)) return false;
        if (nos.isEmpty()) { Toast.makeText(this, "⛔ «إلغاء بوليصات» بدون أرقام طلبات", Toast.LENGTH_LONG).show(); finish(); return true; }
        new android.app.AlertDialog.Builder(this)
                .setTitle("🚫 إلغاء بوليصات")
                .setMessage("بيلغي بوليصات " + nos.size() + (nos.size() == 1 ? " طلب" : " طلبات") + " في متجر «" + Stores.activeName(this) + "»:\n#" + String.join(" • #", nos)
                        + "\n\nالإلغاء ما يرجع. متأكد؟")
                .setPositiveButton("ألغِها", (d, w) -> {
                    startActivity(new Intent(this, SallaWebActivity.class).putExtra("cancelNos", new org.json.JSONArray(nos).toString())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                    Toast.makeText(this, "🚫 بدأ إلغاء " + nos.size() + " بوليصة — التقدم فوق الفقاعة", Toast.LENGTH_LONG).show();
                    finish();
                })
                .setNegativeButton("لا", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
        return true;
    }

    /** «بوليصات» + numbers: the labels already out, in one PDF to his number. */
    static boolean startLabels(Activity a, String t) {
        java.util.List<String> nos = Order.labelsNos(t);
        if (nos.isEmpty()) return false;
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("labelsNos", new org.json.JSONArray(nos).toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, "🖨️ يجمع بوليصات " + nos.size() + " طلب — التقدم فوق الفقاعة", Toast.LENGTH_LONG).show();
        return true;
    }

    static boolean startIntl(Activity a, java.util.List<String> nos, boolean print, String courier, org.json.JSONObject per) {
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("intlNos", new org.json.JSONArray(nos).toString()).putExtra("intlPrint", print)
                .putExtra("intlCourier", courier == null ? "" : courier).putExtra("intlCouriers", per == null ? "" : per.toString())
                .putExtra("intlCities", a instanceof QuickActivity ? citiesPerNo(((QuickActivity) a).intlText, nos).toString() : "")
                .putExtra("bg", Order.prefs(a).getBoolean("floatOn", true) && Bubble.on())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, "🌍 بدأ " + nos.size() + " طلب دولي — التقدم فوق الفقاعة", Toast.LENGTH_LONG).show();
        return true;
    }

    /** Our own «تم إضافة طلبك… #رقم» message was copied: one 📦 choice — «تم التنفيذ» in Salla, then the label to the customer. */
    private void showWaybill(String no, String name) {
        Order o = Bubble.orderBySallaNo(this, no);
        int[] off = new int[2];
        root.getLocationOnScreen(off);
        int bw = getIntent().getIntExtra("bw", dp(this, 56)), bh = getIntent().getIntExtra("bh", dp(this, 56));
        int bx = getIntent().getIntExtra("bx", dp(this, 10)) - off[0];
        int by = getIntent().getIntExtra("by", dp(this, 220)) - off[1];
        int size = dp(this, 50), gap = dp(this, 8);
        int colX = bx + (bw - size) / 2;
        int top = by + bh + gap;
        if (top + size > root.getHeight() - gap) top = Math.max(gap, by - gap - size);
        boolean sent = o != null && o.labelAt > 0;
        final boolean[] armed = {!sent};
        View go = circle("📦", sent ? ORANGE : TEAL, v -> {
            if (!armed[0]) { armed[0] = true; Toast.makeText(this, "⚠️ البوليصة انرسلت من قبل — اضغط مرة ثانية لو تبي ترسلها مرة ثانية", Toast.LENGTH_LONG).show(); return; }
            if (startWaybill(this, no, o == null ? name : o.name)) finish();
        });
        root.addView(go, at(colX, top, size, size));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(round(this, WHITE, 14));
        card.setElevation(dp(this, 6));
        int pad = dp(this, 10);
        card.setPadding(pad, pad / 2 + 2, pad, pad / 2 + 2);
        card.setClickable(true);
        card.addView(tv(this, "📦 الطلب #" + no, 15, TEAL, true));
        card.addView(tv(this, o != null ? o.title() + " • 📱 " + o.phoneShown() : (name.isEmpty() ? "" : name + " • ") + "⚠️ مو محفوظ عندي: تختار المحادثة بنفسك", 13, o != null ? INK : RED, false));
        card.addView(tv(this, "📦 إصدار البوليصة في سلة + إرسالها للعميل مع الفاتورة", 12, MUTED, false));
        if (sent) card.addView(tv(this, "⚠️ البوليصة انرسلت للعميل " + new java.text.SimpleDateFormat("d/M h:mm a", new java.util.Locale("ar")).format(new java.util.Date(o.labelAt)), 13, RED, true));
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean rightSide = colX + size / 2 < dm.widthPixels / 2;
        int cardW = rightSide ? root.getWidth() - (colX + size + gap) - gap : colX - gap * 2;
        cardW = Math.max(dp(this, 150), Math.min(cardW, dp(this, 290)));
        int cardX = rightSide ? colX + size + gap : colX - gap - cardW;
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(cardW, -2);
        cl.gravity = Gravity.TOP | Gravity.LEFT;
        cl.leftMargin = Math.max(gap, cardX);
        cl.topMargin = top;
        root.addView(card, cl);
    }

    /** One «الطلب:» line on the card: the product's picture, name, quantity and price (or what's wrong with it). */
    private View itemRow(Catalog.Match mm) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(this, 3), 0, dp(this, 3));
        android.widget.ImageView im = new android.widget.ImageView(this);
        im.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        android.graphics.Bitmap bm = mm.product == null || mm.product.img.isEmpty() ? null
                : android.graphics.BitmapFactory.decodeFile(new java.io.File(Catalog.imgDir(this), mm.product.img).getPath());
        if (bm != null) { im.setImageBitmap(bm); row.addView(im, new LinearLayout.LayoutParams(dp(this, 34), dp(this, 34))); }
        String t;
        if (mm.product != null) {
            float tot = mm.total();
            t = "✅ " + mm.product.name + " × " + mm.item.qty + (tot >= 0 ? " = " + Order.money(tot) : "  (سعر سلة)");
        } else if (!mm.options.isEmpty()) {
            StringBuilder b = new StringBuilder("⚠️ «" + mm.item.query + "»: ");
            for (int i = 0; i < Math.min(3, mm.options.size()); i++) b.append(i == 0 ? "" : " / ").append(mm.options.get(i).name);
            t = b.toString();
        } else t = "• " + mm.item.query + " × " + mm.item.qty + (Catalog.parse(mm.item.price) >= 0 ? " = " + Order.money(Catalog.parse(mm.item.price)) : "");
        TextView tx = tv(this, t, 12, INK, false);
        tx.setPadding(dp(this, 6), 0, 0, 0);
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    static boolean startWaybill(Activity a, String no, String name) {
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("labelNo", no).putExtra("bg", Order.prefs(a).getBoolean("floatOn", true) && Bubble.on())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, "📦 أصدر بوليصة الطلب #" + no + " في سلة داخل التطبيق…", Toast.LENGTH_LONG).show();
        return true;
    }

    private FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h);
        p.gravity = Gravity.TOP | Gravity.LEFT; // real screen left, whatever the language
        p.leftMargin = Math.max(0, x);
        p.topMargin = Math.max(0, y);
        return p;
    }

    private View circle(String emoji, int color, View.OnClickListener l) {
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText(emoji);
        t.setTextSize(22);
        t.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(dp(this, 3), WHITE);
        t.setBackground(g);
        t.setElevation(dp(this, 6));
        t.setOnClickListener(l);
        return t;
    }

    /** "💰 3905 • 🏪 بدون شحن • ✅ مدفوع" */
    static String line(Order o) {
        return "💰 " + (o.amount.isEmpty() ? "سعر المنتج" : o.amount)
                + " • " + (o.needsShipping() ? "📦 شحن" : "🏪 بدون شحن")
                + " • " + (o.direct && o.paid() ? "🎁 مدفوع (هدية/كاش)" : o.paid() ? "✅ مدفوع" : o.cod() ? "💵 عند الاستلام" : "⏳ غير مدفوع");
    }

    static String summary(Order o) {
        StringBuilder s = new StringBuilder();
        s.append(o.phone.isEmpty() ? "📱 بدون جوال" : "📱 " + o.phoneShown());
        s.append("  •  💰 ").append(o.amount.isEmpty() ? "سعر المنتج" : o.amount + " ريال");
        s.append("\n").append(o.needsShipping() ? (o.intl() ? "🌍 شحن دولي — " + o.country : "📦 شحن سمسا " + o.shortAddr) : "🏪 بدون شحن");
        s.append("  •  ").append(o.direct && o.paid() ? "🎁 مدفوع (هدية/كاش)" : o.paid() ? "✅ مدفوع" : o.cod() ? "💵 الدفع عند الاستلام" : "⏳ غير مدفوع + رابط دفع");
        return s.toString();
    }

    /** Open the Salla app and let the bubble's autopilot create the order. False if it couldn't start. */
    static boolean startInSalla(Activity a, Order o) { return startInSalla(a, o, false); }

    /** withLabel: after creating it, «تم التنفيذ» + the shipping label to the customer. */
    static boolean startInSalla(Activity a, Order o, boolean withLabel) {
        if (!Store.ready(a)) {
            Toast.makeText(a, "⚙️ كمّل «إعدادات متجري» أول (المنتج الافتراضي على الأقل)", Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(a, StoreActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return false;
        }
        if (withLabel && !o.paid() && !o.cod()) { Toast.makeText(a, "⛔ الطلب غير مدفوع، ما تنطلع له بوليصة — ما سويت شي", Toast.LENGTH_LONG).show(); return false; }
        o.save(a);
        Order.setCurrent(a, o.id);
        // international with no courier in the message: asked here, the word added to the message, then on
        if ((o.intl() || o.needsShipping()) && o.courierFor(a).isEmpty()) {
            final Order fo = o; final boolean fl = withLabel;
            final String[] names = {"سمسا", "أرامكس", "DHL"};
            new android.app.AlertDialog.Builder(a)
                    .setTitle("🚚 شركة الشحن" + (o.intl() ? " — " + o.country : ""))
                    .setItems(names, (d, w) -> { fo.raw = fo.raw.trim() + "\n" + names[w]; fo.save(a); if (startInSalla(a, fo, fl)) a.finish(); })
                    .setNegativeButton("إلغاء", null)
                    .show();
            return false;
        }
        if (o.intl() && o.paid() && withLabel && Store.staffPhone(a).isEmpty()) {
            Toast.makeText(a, "⚙️ اكتب «رقم الواتساب اللي توصله الأوراق» في إعدادات متجري أول", Toast.LENGTH_LONG).show();
            return false;
        }
        String why = SallaWebActivity.unsupported(o);
        if (why != null) {
            NoticeActivity.show(a, "⏸️ هذا الطلب ما يمشي لسه", why + " — نضبطه في نسخة جاية. ما انعمل شي.");
            return false;
        }
        // the order is made in Salla inside this app (the Salla app isn't used any more)
        boolean bg = Order.prefs(a).getBoolean("floatOn", true) && Bubble.on();
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("orderId", o.id).putExtra("label", withLabel).putExtra("bg", bg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, bg ? (withLabel ? "🚀📦 بدأ الطلب والبوليصة — كمّل شغلك، التقدم فوق الفقاعة" : "🚀 بدأ الطلب — كمّل شغلك، التقدم فوق الفقاعة")
                : withLabel ? "🚀📦 أسوي الطلب والبوليصة في سلة داخل التطبيق…" : "🚀 أسوي الطلب في سلة داخل التطبيق…", Toast.LENGTH_LONG).show();
        return true;
    }
}
