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
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 📊 the daily report: every order the app made (or stopped on) is logged here, then counted per day. */
final class Report {
    private Report() {}

    static final String CH = "report";
    private static final long KEEP = 62L * 24 * 3600 * 1000; // two months

    static SharedPreferences p(Context c) { return c.getSharedPreferences("report" + Stores.suffix(c), Context.MODE_PRIVATE); }

    private static synchronized JSONArray events(Context c) {
        try { return new JSONArray(p(c).getString("ev", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static synchronized void put(Context c, JSONObject e) {
        try {
            JSONArray a = events(c), out = new JSONArray();
            long old = System.currentTimeMillis() - KEEP;
            for (int i = 0; i < a.length(); i++) { JSONObject x = a.optJSONObject(i); if (x != null && x.optLong("t") > old) out.put(x); }
            e.put("t", System.currentTimeMillis());
            out.put(e);
            while (out.length() > 4000) out.remove(0);
            p(c).edit().putString("ev", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---- what is logged ----

    /** A new order made in Salla from a message. */
    static void created(Context c, Order o, String no) {
        try {
            put(c, new JSONObject().put("k", "new").put("no", no).put("name", o.title())
                    .put("pay", o.cod() ? "cod" : o.paid() ? "paid" : "unpaid").put("amt", num(o.amount)).put("intl", o.intl()));
        } catch (Exception ignored) {}
    }

    /** The order's real total, read from its invoice. */
    static synchronized void total(Context c, String no, String total) {
        double v = num(total);
        if (no == null || no.isEmpty() || v <= 0) return;
        try {
            JSONArray a = events(c);
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject x = a.optJSONObject(i);
                if (x != null && "new".equals(x.optString("k")) && no.equals(x.optString("no"))) { x.put("amt", v); break; }
            }
            p(c).edit().putString("ev", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    static void label(Context c, String no) { try { put(c, new JSONObject().put("k", "label").put("no", no)); } catch (Exception ignored) {} }

    /** An international order's label + papers (or a reprint). */
    static void intl(Context c, String no, String courier, boolean print) {
        try { put(c, new JSONObject().put("k", print ? "print" : "intl").put("no", no).put("courier", courier == null || courier.isEmpty() ? "DHL" : courier)); } catch (Exception ignored) {}
    }

    static void stopped(Context c, String who, String why) {
        try { put(c, new JSONObject().put("k", "stop").put("name", who == null ? "" : who).put("why", why == null ? "" : why)); } catch (Exception ignored) {}
    }

    static double num(String s) {
        if (s == null) return 0;
        String d = Order.latinDigits(s).replaceAll("[^0-9.]", "");
        try { return d.isEmpty() ? 0 : Double.parseDouble(d); } catch (Exception e) { return 0; }
    }

    // ---- the report ----

    static long dayStart(int daysAgo) {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        k.add(Calendar.DAY_OF_MONTH, -daysAgo);
        return k.getTimeInMillis();
    }

    static String money(double v) { return String.format(Locale.US, "%,.0f", v); }

    static String text(Context c, long from, long to, String title) {
        JSONArray a = events(c);
        int n = 0, paid = 0, unpaid = 0, cod = 0, labels = 0, intlNew = 0, prints = 0;
        double sum = 0, sPaid = 0, sUnpaid = 0, sCod = 0;
        Map<String, Integer> intl = new LinkedHashMap<>();
        ArrayList<String> stops = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null) continue;
            long t = x.optLong("t");
            if (t < from || t >= to) continue;
            String k = x.optString("k");
            double amt = x.optDouble("amt", 0);
            switch (k) {
                case "new":
                    n++; sum += amt;
                    if (x.optBoolean("intl")) intlNew++;
                    String pay = x.optString("pay");
                    if ("cod".equals(pay)) { cod++; sCod += amt; } else if ("unpaid".equals(pay)) { unpaid++; sUnpaid += amt; } else { paid++; sPaid += amt; }
                    break;
                case "label": labels++; break;
                case "intl": String cr = x.optString("courier", "DHL"); intl.put(cr, (intl.containsKey(cr) ? intl.get(cr) : 0) + 1); break;
                case "print": prints++; break;
                case "stop": stops.add("• " + (x.optString("name").isEmpty() ? "طلب" : x.optString("name")) + " — " + x.optString("why")); break;
            }
        }
        int intlLabels = 0; for (int v : intl.values()) intlLabels += v;
        StringBuilder s = new StringBuilder("📊 ").append(title).append("\n\n");
        if (n == 0 && labels == 0 && intlLabels == 0 && prints == 0 && stops.isEmpty()) return s.append("ما مرّ على التطبيق ولا طلب في هالفترة.").toString();
        s.append("🛒 طلبات انضافت: ").append(n).append(intlNew > 0 ? " (منها " + intlNew + " دولي)" : "").append("\n");
        if (sum > 0) s.append("💰 المجموع: ").append(money(sum)).append(" ريال\n");
        if (paid > 0) s.append("✅ مدفوع: ").append(paid).append(sPaid > 0 ? " (" + money(sPaid) + " ريال)" : "").append("\n");
        if (unpaid > 0) s.append("⏳ غير مدفوع: ").append(unpaid).append(sUnpaid > 0 ? " (" + money(sUnpaid) + " ريال)" : "").append("\n");
        if (cod > 0) s.append("🚚 عند الاستلام: ").append(cod).append(sCod > 0 ? " (" + money(sCod) + " ريال)" : "").append("\n");
        s.append("\n");
        if (labels > 0) s.append("📦 بوالص محلية: ").append(labels).append("\n");
        if (intlLabels > 0) {
            StringBuilder by = new StringBuilder();
            for (Map.Entry<String, Integer> e : intl.entrySet()) by.append(by.length() > 0 ? "، " : "").append(e.getKey()).append(" ").append(e.getValue());
            s.append("🌍 بوالص دولية: ").append(intlLabels).append(" (").append(by).append(")\n");
        }
        if (prints > 0) s.append("🖨️ إعادة طباعة: ").append(prints).append("\n");
        if (!stops.isEmpty()) {
            s.append("\n⛔ طلبات وقفت: ").append(stops.size()).append("\n");
            for (int i = 0; i < stops.size() && i < 10; i++) s.append(stops.get(i)).append("\n");
            if (stops.size() > 10) s.append("• و").append(stops.size() - 10).append(" غيرها\n");
        }
        // by hand: ~4 min an order in Salla, +2 a label, +6 an international label, +2 a reprint
        int mins = n * 4 + labels * 2 + intlLabels * 6 + prints * 2;
        if (mins > 0) s.append("\n⏱️ الوقت اللي وفّره عليك: ").append(duration(mins)).append(" تقريباً");
        return s.toString().trim();
    }

    static String duration(int mins) {
        int h = mins / 60, m = mins % 60;
        String hs = h == 0 ? "" : h == 1 ? "ساعة" : h == 2 ? "ساعتين" : h + " ساعات";
        String ms = m == 0 ? "" : m + " دقيقة";
        return hs.isEmpty() ? ms : ms.isEmpty() ? hs : hs + " و " + ms;
    }

    /** Today's counts for the home screen: {orders made, labels issued, orders that stopped}. */
    static int[] todayCounts(Context c) {
        int[] n = new int[3];
        long from = dayStart(0);
        JSONArray a = events(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null || x.optLong("t") < from) continue;
            String k = x.optString("k");
            if ("new".equals(k)) n[0]++;
            else if ("label".equals(k) || "intl".equals(k)) n[1]++;
            else if ("stop".equals(k)) n[2]++;
        }
        return n;
    }

    /** One day's work, as the home screen shows it. */
    static final class Day {
        int orders, local, intl, prints, stops;
        double sum;
        int labels() { return local + intl; }
        /** by hand: ~4 min an order in Salla, +2 a label, +6 an international label, +2 a reprint (as in the report) */
        int mins() { return orders * 4 + local * 2 + intl * 6 + prints * 2; }
    }

    /** Everything the home screen needs, from one read of the log. */
    static final class Home {
        final Day today = new Day();
        int yesterday;
        final int[] week = new int[7]; // orders a day: [0] six days ago … [6] today
        final java.util.List<JSONObject> recent = new ArrayList<>(); // the newest orders and stops, newest first
    }

    static Home home(Context c, int recent) {
        Home h = new Home();
        JSONArray a = events(c);
        long[] start = new long[7];
        for (int j = 0; j < 7; j++) start[j] = dayStart(j);
        long end = dayStart(-1), yStart = dayStart(1);
        Map<String, String> lab = new java.util.HashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null) continue;
            long t = x.optLong("t");
            String k = x.optString("k");
            if ("label".equals(k)) lab.put(x.optString("no"), "بوليصة");
            else if ("intl".equals(k)) lab.put(x.optString("no"), x.optString("courier", "DHL"));
            if (t >= end || t < start[6]) continue;
            if ("new".equals(k)) {
                for (int j = 0; j < 7; j++) if (t >= start[j]) { h.week[6 - j]++; break; }
                if (t >= yStart && t < start[0]) h.yesterday++;
            }
            if (t < start[0]) continue;
            switch (k) {
                case "new": h.today.orders++; h.today.sum += x.optDouble("amt", 0); break;
                case "label": h.today.local++; break;
                case "intl": h.today.intl++; break;
                case "print": h.today.prints++; break;
                case "stop": h.today.stops++; break;
            }
        }
        for (int i = a.length() - 1; i >= 0 && h.recent.size() < recent; i--) {
            JSONObject x = a.optJSONObject(i);
            if (x == null) continue;
            String k = x.optString("k");
            if (!"new".equals(k) && !"stop".equals(k)) continue;
            try {
                JSONObject y = new JSONObject(x.toString());
                String l = lab.get(x.optString("no"));
                y.put("lab", l == null ? "" : l);
                h.recent.add(y);
            } catch (Exception ignored) {}
        }
        return h;
    }

    static String today(Context c) {
        return text(c, dayStart(0), dayStart(-1), "تقرير اليوم — " + new java.text.SimpleDateFormat("EEEE d MMMM", new Locale("ar")).format(new java.util.Date()));
    }

    // ---- the evening notification ----

    static boolean on(Context c) { return p(c).getBoolean("on", true); }
    static int hour(Context c) { return p(c).getInt("h", 23); }
    static int minute(Context c) { return p(c).getInt("m", 30); }
    static String timeText(Context c) {
        int h = hour(c), m = minute(c);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "ص" : "م");
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 7301, new Intent(c, Alarm.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (am == null) return;
        am.cancel(pi);
        if (!on(c)) return;
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, hour(c)); k.set(Calendar.MINUTE, minute(c)); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (k.getTimeInMillis() <= System.currentTimeMillis() + 30000) k.add(Calendar.DAY_OF_MONTH, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), pi);
    }

    static void notifyNow(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "📊 التقرير اليومي", NotificationManager.IMPORTANCE_DEFAULT));
        String t = today(c);
        PendingIntent open = PendingIntent.getActivity(c, 7302, new Intent(c, ReportActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent send = PendingIntent.getActivity(c, 7303, new Intent(c, ReportActivity.class).putExtra("send", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        String first = t.split("\n").length > 2 ? t.split("\n")[2] : "";
        b.setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("📊 تقرير اليوم")
                .setContentText(first)
                .setStyle(new Notification.BigTextStyle().bigText(t))
                .setContentIntent(open)
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(null, "📤 أرسله واتساب", send).build());
        try { nm.notify(7300, b.build()); } catch (SecurityException ignored) {}
    }

    /** Fires each evening (and after a restart, to set the next one). */
    public static class Alarm extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if ((i == null || i.getAction() == null) && License.allowed(c)) notifyNow(c);
            schedule(c);
        }
    }
}
