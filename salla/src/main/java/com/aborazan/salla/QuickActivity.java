package com.aborazan.salla;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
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
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(0x66000000);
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
        if (t.trim().isEmpty()) {
            Toast.makeText(this, "انسخ رسالة الطلب أول (اضغط عليها مطوّل ← نسخ)", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        show(Order.receive(this, t));
    }

    private void show(Order o) {
        LinearLayout box = card(this);
        box.setClickable(true); // taps inside don't close it
        box.addView(tv(this, "🧾 " + o.title(), 18, TEAL, true));
        box.addView(tv(this, summary(o), 14, INK, false));

        java.util.ArrayList<String> miss = o.missing();
        if (miss.isEmpty()) {
            box.addView(button(this, "🤖 نفّذ مباشرة في سلة", TEAL, WHITE, v -> {
                if (startInSalla(this, o)) finish();
            }), full(this, 52, 12));
        } else {
            box.addView(tv(this, "⛔ ناقص " + String.join(" و", miss)
                    + "\nإذا باقيها في رسالة ثانية انسخها واضغط الفقاعة.", 14, RED, true));
        }
        box.addView(button(this, "📋 افتح في التطبيق", PALE, INK, v -> {
            startActivity(new Intent(this, OrderActivity.class).putExtra("id", o.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        }), full(this, 46, 8));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        int m = dp(this, 12);
        lp.setMargins(m, m, m, dp(this, 40));
        root.addView(box, lp);
    }

    static String summary(Order o) {
        StringBuilder s = new StringBuilder();
        s.append(o.phone.isEmpty() ? "📱 بدون جوال" : "📱 " + o.phone);
        s.append("  •  💰 ").append(o.amount.isEmpty() ? "سعر المنتج" : o.amount + " ريال");
        s.append("\n").append(o.needsShipping() ? "📦 شحن سمسا " + o.shortAddr : "🏪 بدون شحن");
        s.append("  •  ").append(o.paid() ? "✅ مدفوع" : "⏳ غير مدفوع + تحويل بنكي");
        return s.toString();
    }

    /** Open the Salla app and let the bubble's autopilot create the order. False if it couldn't start. */
    static boolean startInSalla(Activity a, Order o) {
        o.save(a);
        Order.setCurrent(a, o.id);
        if (!Bubble.on()) {
            Toast.makeText(a, "شغّل الفقاعة أول من الإعدادات عشان تكتب في تطبيق سلة", Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return false;
        }
        String pkg = sallaApp(a);
        Intent i = pkg == null ? null : a.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(a, "ما لقيت تطبيق سلة في الجوال", Toast.LENGTH_LONG).show();
            return false;
        }
        Bubble.autoStart = true;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i);
        Toast.makeText(a, "🤖 أفتح سلة وأسوي الطلب… لا تلمس الشاشة", Toast.LENGTH_LONG).show();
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
