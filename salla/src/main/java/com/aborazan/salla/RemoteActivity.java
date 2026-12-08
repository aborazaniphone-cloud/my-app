package com.aborazan.salla;

import android.app.Activity;
import android.os.Bundle;

/** 💬 a message from the Claude chat (Inbox): checked like a WhatsApp one, then run; the result goes back. */
public class RemoteActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String id = getIntent().getStringExtra("id"), text = getIntent().getStringExtra("text");
        String why = run(text == null ? "" : text.trim());
        Inbox.reply(id, why);
        finish();
    }

    private String run(String t) {
        if (!License.allowed(this)) return "⛔ الجهاز غير مفعّل";
        boolean label = false;
        if (t.startsWith("#بوليصة")) { label = true; t = t.substring("#بوليصة".length()).trim(); }
        if (t.isEmpty()) return "⛔ الرسالة فاضية";
        if (Order.isOurConfirmation(t)) return "⛔ هذي رسالة تأكيد، مو رسالة طلب";
        if (!Store.ready(this)) return "⛔ «إعدادات متجري» ناقصة";
        Order o = Order.receive(this, t);
        if (!o.missing().isEmpty()) return "⛔ الطلب ناقص: " + String.join(" و", o.missing());
        Order dup = Order.prefs(this).getBoolean("noDup", false) ? Order.sameAs(this, o) : null;
        if (dup != null) return "⛔ هذا الطلب انضاف من قبل #" + dup.sallaNo + " (منع التكرار شغّال)";
        if ((o.intl() || o.needsShipping()) && o.courierFor(this).isEmpty()) return "⛔ ما تحددت شركة الشحن";
        if (label && !o.paid() && !o.cod()) return "⛔ الطلب غير مدفوع، ما تنطلع له بوليصة";
        String no = SallaWebActivity.unsupported(o);
        if (no != null) return "⛔ " + no;
        if (!QuickActivity.startInSalla(this, o, label)) return "⛔ ما بدأ الطلب";
        return "🚀 بدأ" + (label ? " (طلب + بوليصة)" : "") + " — " + Stores.activeName(this) + "\n" + QuickActivity.summary(o)
                + "\n\nالسجل يوصل بعد ما يخلص.";
    }
}
