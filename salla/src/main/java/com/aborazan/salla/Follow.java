package com.aborazan.salla;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Iterator;
import java.util.Locale;

/**
 * 📋 المتابعة: the lists read from Salla (بإنتظار الدفع، جاري التوصيل، بإنتظار المراجعة، السلات المتروكة),
 * who was already sent what, the messages' wording, and the daily «بإنتظار المراجعة» reminder.
 */
final class Follow {
    private Follow() {}

    static final String PAY = "pay", TRACK = "track", REVIEW = "review", CARTS = "carts", REVIEW_OPEN = "reviewOpen", PRINT = "print";
    static final String CH = "follow";
    private static final long KEEP = 60L * 24 * 3600 * 1000;

    static SharedPreferences p(Context c) { return c.getSharedPreferences("follow" + Stores.suffix(c), Context.MODE_PRIVATE); }

    /** The status button's words in Salla's orders list. */
    static String status(String kind) {
        switch (kind) {
            case PAY: return "بإنتظار الدفع";
            case TRACK: return "جاري التوصيل";
            case PRINT: return "كل الطلبات";
            default: return "بإنتظار المراجعة";
        }
    }

    // ---- the lists

    static void saveList(Context c, String kind, String json, String err) {
        SharedPreferences.Editor e = p(c).edit().putLong("at_" + kind, System.currentTimeMillis()).putString("err_" + kind, err == null ? "" : err);
        if (json != null && !json.isEmpty()) e.putString("list_" + kind, json);
        e.apply();
    }

    /** 🗑️ the list gone (who was sent what is kept). */
    static void clearList(Context c, String kind) {
        p(c).edit().remove("list_" + kind).remove("err_" + kind).remove("at_" + kind).apply();
    }

    /** {count, rows:[…]} for orders; for carts, {rows:[…]}. */
    static JSONObject list(Context c, String kind) {
        String s = p(c).getString("list_" + kind, "");
        try {
            if (s.startsWith("[")) return new JSONObject().put("count", new JSONArray(s).length()).put("rows", new JSONArray(s));
            return s.isEmpty() ? new JSONObject().put("count", -1).put("rows", new JSONArray()) : new JSONObject(s);
        } catch (Exception e) { return new JSONObject(); }
    }

    static long at(Context c, String kind) { return p(c).getLong("at_" + kind, 0); }
    static String err(Context c, String kind) { return p(c).getString("err_" + kind, ""); }

    static String when(long t) {
        if (t <= 0) return "ما تحدّثت للحين";
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "الحين";
        if (m < 60) return "قبل " + m + " دقيقة";
        if (m < 24 * 60) return "قبل " + (m / 60) + " ساعة";
        return "قبل " + (m / 1440) + " يوم";
    }

    /**
     * How many in a list are still to be sent, as 📋 المتابعة counts them (its 📅 range, who was sent already);
     * -1 when the list was never read or is more than a day old.
     */
    static int left(Context c, String kind) {
        long at = at(c, kind);
        if (at <= 0 || System.currentTimeMillis() - at > 24L * 3600 * 1000) return -1;
        JSONArray rows = list(c, kind).optJSONArray("rows");
        if (rows == null) return -1;
        JSONObject sent;
        try { sent = new JSONObject(p(c).getString("sent_" + kind, "{}")); } catch (Exception e) { sent = new JSONObject(); }
        int days = days(c, kind), n = 0;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            if (days > 0 && r.has("age") && (r.optDouble("age", -1) < 0 || r.optDouble("age", -1) > days)) continue;
            long t = sent.optLong(r.optString("no"), 0);
            if (!(TRACK.equals(kind) ? t > 0 : today(t))) n++;
        }
        return n;
    }

    // ---- 📅 how far back a list is read (days; 0 = all)

    static final int[] DAYS = {3, 7, 10, 14, 30, 0};

    static int days(Context c, String kind) {
        return p(c).getInt("days_" + kind, TRACK.equals(kind) ? 10 : PRINT.equals(kind) ? 1 : 7);
    }

    static void setDays(Context c, String kind, int d) { p(c).edit().putInt("days_" + kind, d).apply(); }

    static String daysName(int d) {
        switch (d) {
            case 0: return "الكل";
            case 3: return "آخر 3 أيام";
            case 7: return "آخر أسبوع";
            case 10: return "آخر 10 أيام";
            case 14: return "آخر أسبوعين";
            case 30: return "آخر شهر";
            default: return "آخر " + d + " يوم";
        }
    }

    // ---- who was sent what

    static synchronized void markSent(Context c, String kind, String no) {
        try {
            JSONObject j = new JSONObject(p(c).getString("sent_" + kind, "{}"));
            long old = System.currentTimeMillis() - KEEP;
            JSONObject out = new JSONObject();
            for (Iterator<String> it = j.keys(); it.hasNext(); ) { String k = it.next(); if (j.optLong(k) > old) out.put(k, j.optLong(k)); }
            out.put(no, System.currentTimeMillis());
            p(c).edit().putString("sent_" + kind, out.toString()).apply();
        } catch (Exception ignored) {}
    }

    static long sentAt(Context c, String kind, String no) {
        try { return new JSONObject(p(c).getString("sent_" + kind, "{}")).optLong(no, 0); } catch (Exception e) { return 0; }
    }

    static boolean today(long t) {
        if (t <= 0) return false;
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        b.setTimeInMillis(t);
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    // ---- 🔢 how many follow-up messages a day (WhatsApp bans numbers that send too many alike)

    static int cap(Context c) { return p(c).getInt("cap", 50); }
    static void setCap(Context c, int n) { p(c).edit().putInt("cap", Math.max(1, n)).apply(); }

    private static String todayKey() {
        Calendar k = Calendar.getInstance();
        return "sentDay_" + k.get(Calendar.YEAR) + "_" + k.get(Calendar.DAY_OF_YEAR);
    }

    static int sentToday(Context c) { return p(c).getInt(todayKey(), 0); }

    static void countSent(Context c) {
        SharedPreferences.Editor e = p(c).edit();
        for (String k : p(c).getAll().keySet()) if (k.startsWith("sentDay_") && !k.equals(todayKey())) e.remove(k);
        e.putInt(todayKey(), sentToday(c) + 1).apply();
    }

    static boolean warned(Context c) { return p(c).getBoolean("warned", false); }
    static void setWarned(Context c) { p(c).edit().putBoolean("warned", true).apply(); }

    // ---- the messages

    static final String DEF_PAY = "هلا {الاسم} 👋\nطلبك رقم #{رقم} بمبلغ {المبلغ} ريال ينتظر الدفع.\nتقدر تدفع من هنا:\n{الرابط}\nوإذا دفعت تجاهل الرسالة 🌹";
    static final String DEF_TRACK = "هلا {الاسم} 👋\nطلبك رقم #{رقم} طلع مع {الشركة} 🚚\nرقم التتبع: {التتبع}\n{رابط_التتبع}";
    static final String DEF_REVIEW = "هلا {الاسم} 👋\nطلبك رقم #{رقم} وصلنا، وجاري مراجعته والتأكد من الدفع.\nبنبلغك أول ما يتأكد ويبدأ تجهيزه 🌹";
    static final String DEF_CART = "هلا {الاسم} 👋\nلاحظنا إن سلتك فيها منتجات بـ {المبلغ} ريال وما كمل الطلب.\nتبغى نساعدك تكمله؟ 🌹";

    static String template(Context c, String kind) {
        String d = PAY.equals(kind) ? DEF_PAY : TRACK.equals(kind) ? DEF_TRACK : REVIEW.equals(kind) ? DEF_REVIEW : DEF_CART;
        String s = p(c).getString("msg_" + kind, "");
        return s.trim().isEmpty() ? d : s;
    }

    static void setTemplate(Context c, String kind, String text) { p(c).edit().putString("msg_" + kind, text == null ? "" : text).apply(); }

    /** The template with the order's values; a line whose value is empty is left out. */
    static String message(Context c, String kind, JSONObject j) {
        String name = j.optString("name").trim();
        String courier = j.optString("courier").trim();
        String track = j.optString("track").trim();
        String amount = j.optString("total").isEmpty() ? j.optString("amount") : j.optString("total");
        String[][] vals = {
                {"{الاسم}", name}, {"{رقم}", j.optString("no")}, {"{المبلغ}", amount}, {"{الرابط}", j.optString("link")},
                {"{الشركة}", courier.isEmpty() ? "شركة الشحن" : courier}, {"{التتبع}", track}, {"{رابط_التتبع}", trackUrl(courier, track)}};
        StringBuilder out = new StringBuilder();
        for (String line : template(c, kind).split("\n", -1)) {
            boolean empty = false;
            for (String[] v : vals) if (line.contains(v[0]) && v[1].isEmpty()) { empty = true; break; }
            if (empty) {
                // a greeting keeps its line without the name
                if (line.contains("{الاسم}") && name.isEmpty()) line = line.replace(" {الاسم}", "").replace("{الاسم}", "");
                else continue;
            }
            for (String[] v : vals) line = line.replace(v[0], v[1]);
            out.append(line).append('\n');
        }
        return out.toString().trim();
    }

    static String trackUrl(String courier, String no) {
        if (no == null || no.isEmpty()) return "";
        String c = courier == null ? "" : courier;
        if (c.contains("سمسا") || c.toUpperCase(Locale.ROOT).contains("SMSA")) return "https://www.smsaexpress.com/en/gb/track-shipment?track=" + no;
        if (c.contains("رامكس") || c.toLowerCase(Locale.ROOT).contains("aramex")) return "https://www.aramex.com/sa/ar/track/results?ShipmentNumber=" + no;
        if (c.contains("DHL")) return "https://www.dhl.com/sa-ar/home/tracking/tracking-express.html?tracking-id=" + no;
        return "";
    }

    /** WhatsApp opened on the customer's chat with the message written — he presses send. */
    static boolean openChat(Context c, String phone, String text) {
        String d = phone == null ? "" : phone.replaceAll("\\D", "");
        if (d.startsWith("00")) d = d.substring(2);
        if (d.startsWith("05") && d.length() == 10) d = "966" + d.substring(1);
        if (d.startsWith("5") && d.length() == 9) d = "966" + d;
        if (d.length() < 8) return false;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + d + "?text=" + Uri.encode(text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String pkg = Order.prefs(c).getString("waPkg", Bubble.WA);
        i.setPackage(pkg);
        try { c.startActivity(i); return true; }
        catch (Exception e) {
            try { i.setPackage(pkg.equals(Bubble.WA) ? Bubble.WAB : Bubble.WA); c.startActivity(i); return true; }
            catch (Exception e2) { i.setPackage(null); try { c.startActivity(i); return true; } catch (Exception e3) { return false; } }
        }
    }

    // ---- 👀 the daily «بإنتظار المراجعة» reminder

    static boolean alarmOn(Context c) { return p(c).getBoolean("revOn", false); }
    static int hour(Context c) { return p(c).getInt("revH", 10); }
    static int minute(Context c) { return p(c).getInt("revM", 0); }

    static String time(Context c) {
        int h = hour(c), m = minute(c);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "ص" : "م");
    }

    static void setAlarm(Context c, boolean on, int h, int m) {
        p(c).edit().putBoolean("revOn", on).putInt("revH", h).putInt("revM", m).apply();
        schedule(c);
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 7401, new Intent(c, Alarm.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (am == null) return;
        am.cancel(pi);
        if (!alarmOn(c)) return;
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, hour(c)); k.set(Calendar.MINUTE, minute(c)); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (k.getTimeInMillis() <= System.currentTimeMillis() + 30000) k.add(Calendar.DAY_OF_MONTH, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), pi);
    }

    static void notifyReview(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "📋 المتابعة", NotificationManager.IMPORTANCE_DEFAULT));
        int n = list(c, REVIEW).optInt("count", -1);
        long t = at(c, REVIEW);
        String text = n > 0 ? "آخر مرة كان فيه " + n + " طلب بإنتظار المراجعة (" + when(t) + ") — اضغط تشوفها الحين"
                : n == 0 ? "آخر مرة ما كان فيه شي (" + when(t) + ") — اضغط تتأكد"
                : "اضغط وتنفتح لك الطلبات اللي بإنتظار المراجعة في سلة";
        PendingIntent open = PendingIntent.getActivity(c, 7402,
                new Intent(c, SallaWebActivity.class).putExtra("follow", REVIEW_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("👀 الطلبات بإنتظار المراجعة")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true);
        try { nm.notify(7400, b.build()); } catch (SecurityException ignored) {}
    }

    /** Fires each day at his time, then sets the next one. */
    public static class Alarm extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (License.allowed(c)) notifyReview(c);
            schedule(c);
        }
    }
}
