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
            if (!Store.labelOn(this)) { Toast.makeText(this, "📦 البوليصة موقفة من «إعدادات متجري»", Toast.LENGTH_LONG).show(); finish(); return; }
            Toast.makeText(this, "📦 البوليصة توقفت مؤقتًا — بنسويها في سلة داخل التطبيق قريب", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        show(Order.receive(this, t));
    }

    /** A message was copied in WhatsApp: an order goes straight to Salla (inside the app); anything else is ignored. */
    private void auto(String t) {
        boolean tap = getIntent().getBooleanExtra("tap", false);
        if (t.trim().isEmpty()) { if (tap) Toast.makeText(this, "انسخ رسالة الطلب أول (اضغط عليها مطوّل ← نسخ)", Toast.LENGTH_LONG).show(); finish(); return; }
        if (Order.isOurConfirmation(t)) { if (tap) Toast.makeText(this, "📋 هذي رسالة التأكيد حقتنا، مو طلب", Toast.LENGTH_LONG).show(); finish(); return; }
        Order p = Order.parse(t);
        boolean looks = p.phone.replaceAll("\\D", "").length() >= 7 || !p.amount.isEmpty() || !p.items.isEmpty() || !p.shortAddr.isEmpty();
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
        startInSalla(this, o);
        finish();
    }

    /** Two small bubbles right under the floating one (🤖 do it now / 📋 open in app) and a short summary beside them. */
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
        boolean labelChoice = false; // the 📦 label was made in the Salla app — off until it's done in the in-app browser
        int colH = size * (labelChoice ? 3 : 2) + gap * (labelChoice ? 2 : 1);
        int top = by + bh + gap;
        if (top + colH > root.getHeight() - gap) top = Math.max(gap, by - gap - colH); // no room under it: above
        boolean ok = o.missing().isEmpty();

        // «الطلب:» lines → «منتجاتي»
        java.util.List<Catalog.Match> items = o.intl() || o.items.isEmpty() ? new java.util.ArrayList<>() : Catalog.matchAll(this, o.items);
        String itemsBad = null; // a line that isn't one product
        float sum = 0;
        boolean sumKnown = !items.isEmpty();
        for (Catalog.Match mm : items) {
            if (mm.product == null && itemsBad == null) itemsBad = "«" + mm.item.query + "»" + (mm.options.isEmpty() ? " مو في منتجاتي" : " يطابق أكثر من منتج — اكتبه أوضح");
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
        View go = circle(ok ? "🤖" : "🚫", ok ? (bad != null ? 0xFFB9B4A8 : warn != null ? ORANGE : TEAL) : 0xFFB9B4A8, v -> {
            if (!ok) { Toast.makeText(this, "⛔ ناقص " + String.join(" و", o.missing()), Toast.LENGTH_LONG).show(); return; }
            if (bad != null) { Toast.makeText(this, "⛔ " + bad, Toast.LENGTH_LONG).show(); return; }
            if (!armed[0]) { armed[0] = true; Toast.makeText(this, "⚠️ " + warn + " — اضغط مرة ثانية لو تبي تكمل", Toast.LENGTH_LONG).show(); return; }
            if (startInSalla(this, o)) finish();
        });
        View open = circle("📋", GOLD, v -> {
            startActivity(new Intent(this, OrderActivity.class).putExtra("id", o.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
        root.addView(go, at(colX, top, size, size));
        int next = top + size + gap;
        if (labelChoice) {
            View label = circle("📦", bad != null ? 0xFFB9B4A8 : warn != null ? ORANGE : 0xFF2E7D5B, v -> {
                if (bad != null) { Toast.makeText(this, "⛔ " + bad, Toast.LENGTH_LONG).show(); return; }
                if (!armed[0]) { armed[0] = true; Toast.makeText(this, "⚠️ " + warn + " — اضغط مرة ثانية لو تبي تكمل", Toast.LENGTH_LONG).show(); return; }
                if (startInSalla(this, o, true)) finish();
            });
            root.addView(label, at(colX, next, size, size));
            next += size + gap;
        }
        root.addView(open, at(colX, next, size, size));

        // the summary card beside them, on the side with more room
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(round(this, WHITE, 14));
        card.setElevation(dp(this, 6));
        int pad = dp(this, 10);
        card.setPadding(pad, pad / 2 + 2, pad, pad / 2 + 2);
        card.setClickable(true);
        card.addView(tv(this, o.title(), 15, TEAL, true));
        card.addView(tv(this, line(o), 13, INK, false));
        for (Catalog.Match mm : items) card.addView(itemRow(mm));
        if (sumKnown && sumOff == null) card.addView(tv(this, "الإجمالي " + Order.money(sum) + " ريال" + (amt >= 0 ? " ✓" : ""), 13, OK, true));
        if (bad != null) card.addView(tv(this, "⛔ " + bad, 13, RED, true));
        if (sumOff != null) card.addView(tv(this, "⚠️ " + sumOff, 13, RED, true));
        if (dup != null) card.addView(tv(this, "⚠️ هذا الطلب انضاف من قبل #" + dup.sallaNo + " يوم " + new java.text.SimpleDateFormat("d/M h:mm a", new java.util.Locale("ar")).format(new java.util.Date(dup.at)), 13, RED, true));
        card.addView(tv(this, !ok ? "⛔ ناقص " + String.join(" و", o.missing())
                : labelChoice ? "🤖 إنشاء بس   📦 إنشاء + بوليصة   📋 افتح" : "🤖 تنفيذ مباشر   📋 افتح في التطبيق", 12, ok ? MUTED : RED, !ok));
        if (labelChoice) {
            float w = Order.wallet(this);
            int need = Order.labelCost(this, o);
            if (w >= 0) card.addView(tv(this, "💰 المحفظة " + Order.money(w) + " ريال" + (w < need ? " — ما تكفي البوليصة (" + need + ")" : ""), 12, w < need ? RED : MUTED, w < need));
        }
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
        card.addView(tv(this, "📦 تم التنفيذ في سلة + إرسال البوليصة PDF للعميل", 12, MUTED, false));
        if (sent) card.addView(tv(this, "⚠️ البوليصة انرسلت للعميل " + new java.text.SimpleDateFormat("d/M h:mm a", new java.util.Locale("ar")).format(new java.util.Date(o.labelAt)), 13, RED, true));
        float w = Order.wallet(this);
        if (w >= 0) card.addView(tv(this, "💰 المحفظة " + Order.money(w) + " ريال", 12, w < 30 ? RED : MUTED, w < 30));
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
        } else t = "⛔ «" + mm.item.query + "» مو في منتجاتي";
        TextView tx = tv(this, t, 12, mm.product != null ? INK : RED, mm.product == null);
        tx.setPadding(dp(this, 6), 0, 0, 0);
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    static boolean startWaybill(Activity a, String no, String name) {
        if (!Bubble.on()) {
            Toast.makeText(a, "شغّل الفقاعة أول من الإعدادات", Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return false;
        }
        String pkg = sallaApp(a);
        Intent i = pkg == null ? null : a.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { Toast.makeText(a, "ما لقيت تطبيق سلة في الجوال", Toast.LENGTH_LONG).show(); return false; }
        Bubble.waybillName = name == null ? "" : name;
        Bubble.waybillNo = no;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i);
        Toast.makeText(a, "🤖 أفتح سلة وأنفّذ الطلب #" + no + "… لا تلمس الشاشة", Toast.LENGTH_LONG).show();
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
                + " • " + (o.paid() ? "✅ مدفوع" : "⏳ غير مدفوع");
    }

    static String summary(Order o) {
        StringBuilder s = new StringBuilder();
        s.append(o.phone.isEmpty() ? "📱 بدون جوال" : "📱 " + o.phoneShown());
        s.append("  •  💰 ").append(o.amount.isEmpty() ? "سعر المنتج" : o.amount + " ريال");
        s.append("\n").append(o.needsShipping() ? (o.intl() ? "🌍 شحن دولي — " + o.country + " (العنوان تعبّيه بيدك)" : "📦 شحن سمسا " + o.shortAddr) : "🏪 بدون شحن");
        s.append("  •  ").append(o.paid() ? "✅ مدفوع" : "⏳ غير مدفوع + تحويل بنكي");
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
        o.save(a);
        Order.setCurrent(a, o.id);
        String why = SallaWebActivity.unsupported(o);
        if (why != null) {
            NoticeActivity.show(a, "⏸️ هذا الطلب ما يمشي لسه", why + " — نضبطه في نسخة جاية. ما انعمل شي.");
            return false;
        }
        // the order is made in Salla inside this app (the Salla app isn't used any more)
        a.startActivity(new Intent(a, SallaWebActivity.class).putExtra("orderId", o.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toast.makeText(a, "🚀 أسوي الطلب في سلة داخل التطبيق…", Toast.LENGTH_LONG).show();
        return true;
    }

    /** The installed Salla merchant app, whatever its exact package name. */
    static String sallaApp(Context c) {
        try {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (android.content.pm.ResolveInfo r : c.getPackageManager().queryIntentActivities(q, 0))
                if (Bubble.isSalla(r.activityInfo.packageName)) return r.activityInfo.packageName;
        } catch (Exception ignored) {}
        return null;
    }
}
