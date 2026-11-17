package com.aborazan.radar;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.widget.Toast;

import java.net.URLEncoder;

/** Invisible: opens a private WhatsApp chat with the sender, the ready reply already typed. */
public class ReplyActivity extends Activity {

    static final String DEFAULT_BUY = "هلا والله أخوي {الاسم}، شفت طلبك في جروب {الجروب}. عندي اللي تبيه بإذن الله، أرسل لك صور وأسعار؟";
    static final String DEFAULT_SELL = "السلام عليكم أخوي {الاسم}، شفت عرضك في جروب {الجروب}. ممكن صور زيادة وآخر سعر؟";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        long id = getIntent().getLongExtra("id", -1);
        Store.Offer o = null;
        for (Store.Offer x : Store.load(this)) if (x.id == id) { o = x; break; }
        if (o == null) { finish(); return; }
        try { getSystemService(NotificationManager.class).cancel((int) (o.id % Integer.MAX_VALUE)); } catch (Exception ignored) {}
        reply(this, o);
        finish();
    }

    static String template(Activity a, Store.Offer o) {
        boolean buy = Store.BUY.equals(o.type);
        return Store.prefs(a).getString(buy ? "replyBuy" : "replySell", buy ? DEFAULT_BUY : DEFAULT_SELL);
    }

    static String personalize(String t, Store.Offer o) {
        String name = o.sender.replaceAll("[^0-9]", "").length() >= 7 ? "" : o.sender.trim();
        return t.replace("{الاسم}", name).replace("{الجروب}", o.group).replaceAll(" {2,}", " ").replace(" ،", "،").trim();
    }

    /** The sender's number: from the message itself, or from the phone contacts by name. */
    static String numberOf(Activity a, Store.Offer o) {
        if (!o.number.isEmpty()) return o.number;
        if (o.sender.isEmpty() || a.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "";
        Cursor c = a.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + "=?", new String[]{o.sender}, null);
        if (c == null) return "";
        try {
            while (c.moveToNext()) {
                String cn = Num.canon(c.getString(0));
                if (cn.length() >= 10) return cn;
            }
        } finally { c.close(); }
        return "";
    }

    static void reply(Activity a, Store.Offer o) {
        String num = numberOf(a, o);
        if (num.isEmpty()) {
            Toast.makeText(a, "ما عندي رقمه — بفتح الجروب ورد عليه من هناك", Toast.LENGTH_LONG).show();
            Intent launch = a.getPackageManager().getLaunchIntentForPackage(o.app);
            if (launch != null) a.startActivity(launch);
            return;
        }
        String pkg = o.app.contains("whatsapp") ? o.app : "com.whatsapp.w4b";
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + num
                    + "&text=" + URLEncoder.encode(personalize(template(a, o), o), "UTF-8")));
            try { a.getPackageManager().getPackageInfo(pkg, 0); i.setPackage(pkg); } catch (Exception ignored) {}
            a.startActivity(i);
            o.replied = true;
            if (o.status == Store.NEW) o.status = Store.DONE;
            Store.update(a, o);
        } catch (Exception e) {
            Toast.makeText(a, "ما قدرت أفتح الواتساب", Toast.LENGTH_LONG).show();
        }
    }
}
