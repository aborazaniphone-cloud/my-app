package com.aborazan.nasher;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

import java.util.Calendar;
import java.util.List;

/**
 * The clock of «ناشر»:
 *  🔄 the refresh rounds spread over the day (each ad in its own round, 24 h after its last refresh),
 *  📅 the publish queue (one new ad every 24 h).
 * With «يشتغل لحاله» on (and «الظهور فوق التطبيقات» allowed) it opens Haraj by itself and works;
 * otherwise it sends a notice, and the work starts when he taps it.
 */
public class Reminder extends BroadcastReceiver {
    static final String ROUND = "com.aborazan.nasher.ROUND", PUBLISH = "com.aborazan.nasher.PUBLISH", NO = "com.aborazan.nasher.NO";
    private static final String OLD = "com.aborazan.nasher.REMIND";
    private static final String CH = "remind";

    @Override public void onReceive(Context c, Intent i) {
        String a = i == null ? null : i.getAction();
        if (NO.equals(a)) { cancelNotice(c, i.getIntExtra("notice", 0)); return; } // ❌ لا: nothing changes
        if (ROUND.equals(a)) round(c, i.getIntExtra("round", 0));
        else if (PUBLISH.equals(a)) publish(c);
        Drops.check(c);
        schedule(c); // the next ones (also after a restart)
    }

    // ------------------------------------------------------------------ setting the alarms

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pi(c, 1, new Intent(c, Reminder.class).setAction(OLD))); // the old single daily reminder
        for (int r = 0; r < 6; r++) {
            PendingIntent p = pi(c, 10 + r, new Intent(c, Reminder.class).setAction(ROUND).putExtra("round", r));
            am.cancel(p);
            if (Prefs.roundsOn(c) && r < Prefs.rounds(c)) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt(Prefs.roundMinute(c, r)), p);
        }
        PendingIntent p = pi(c, 30, new Intent(c, Reminder.class).setAction(PUBLISH));
        am.cancel(p);
        if (!Ad.queue(c).isEmpty()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPublishTime(c), p);
    }

    private static PendingIntent pi(Context c, int code, Intent i) {
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** The next time the clock shows this minute of the day. */
    private static long nextAt(int minuteOfDay) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        t.set(Calendar.MINUTE, minuteOfDay % 60);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 30_000) t.add(Calendar.DAY_OF_MONTH, 1);
        return t.getTimeInMillis();
    }

    /** The queue's next ad: at the publish hour, and never before 24 h after the last new ad. */
    static long nextPublishTime(Context c) {
        long at = nextAt(Prefs.pubHour(c) * 60);
        long allowed = Prefs.nextPublishAllowed(c);
        // today's publish hour still ahead but too early → later today, not tomorrow
        long todayHour = at - Prefs.DAY;
        if (todayHour > System.currentTimeMillis() && todayHour >= allowed) at = todayHour;
        return Math.max(at, allowed + 60_000);
    }

    // ------------------------------------------------------------------ when an alarm rings

    private static void round(Context c, int r) {
        List<Ad> live = Ad.live(c);
        long soon = System.currentTimeMillis() + 30 * 60_000L;
        int n = 0;
        for (Ad a : live) if ((a.slotIn(c) == r || a.slot < 0) && a.due() <= soon) n++;
        if (n == 0) return; // nothing due in this round: stay quiet
        Intent open = new Intent(c, HarajActivity.class).putExtra(HarajActivity.EXTRA_ROUND, r)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String title = "🔄 دورة التحديث " + Prefs.roundTime(c, r) + ": " + n + " إعلان مستحق";
        if (selfRunOk(c)) {
            notice(c, 4, title, "يحدّثها الحين… (إذا ما فتح، اضغط هنا)", open);
            try { c.startActivity(new Intent(open).putExtra(HarajActivity.EXTRA_AUTO, true)); } catch (Exception ignored) {}
        } else notice(c, 4, title, "اضغط هنا، و«ناشر» يحدّثها وأنت تشوف", open);
    }

    private static void publish(Context c) {
        List<Ad> q = Ad.queue(c);
        if (q.isEmpty()) return;
        if (System.currentTimeMillis() < Prefs.nextPublishAllowed(c)) return; // schedule() sets the right time
        // the first one Haraj won't ban for; the others wait in the queue with a notice
        Ad a = null;
        for (Ad x : q) {
            java.util.List<Checker.Issue> found = AdActivity.issues(c, x);
            if (!Checker.stops(found)) { a = x; break; }
            notice(c, 700 + (int) (x.id % 1000), "⛔ «" + x.title + "» ما انشر من الطابور", "فيه أشياء حراج يحظر عليها — افتحه وعدّله:\n\n" + Checker.text(found),
                    new Intent(c, AdActivity.class).putExtra("id", x.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        if (a == null) return;
        java.util.List<String> sites = Prefs.chainSites(c);
        if (false && sites.contains("haraj") && Recipes.get(c, a.recipe) == null) { // 3.4: 🧠 needs no learnt steps
            notice(c, 6, "📅 «" + a.title + "» ينتظر في الطابور", "ما له خطوات نشر — افتحه وعلّمني الخطوات مرة وحدة",
                    new Intent(c, AdActivity.class).putExtra("id", a.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        Intent open = new Intent(c, HarajActivity.class).putExtra(HarajActivity.EXTRA_CHAIN, a.id)
                .putExtra(HarajActivity.EXTRA_CHAIN_SITES, android.text.TextUtils.join(",", sites)).putExtra(HarajActivity.EXTRA_AUTO, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String title = "📅 وقت نشر «" + a.title + "»";
        if (selfRunOk(c)) {
            notice(c, 4, title, "ينشره الحين… (إذا ما فتح، اضغط هنا)", open);
            try { c.startActivity(open); } catch (Exception ignored) {}
        } else notice(c, 4, title, "اضغط هنا، و«ناشر» ينشره بخطواته", open);
    }

    /** Android lets an app open itself from the background only with «الظهور فوق التطبيقات». */
    static boolean selfRunOk(Context c) {
        return Prefs.selfRun(c) && (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c));
    }

    // ------------------------------------------------------------------ notices

    static void notice(Context c, int id, String title, String text) {
        notice(c, id, title, text, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static void notice(Context c, int id, String title, String text, Intent tap) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "ناشر: التحديث والنشر", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent pi = PendingIntent.getActivity(c, 100 + id, tap, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify(id, b.build()); } catch (SecurityException ignored) {}
    }

    /** A notice with ✅ وافق (opens «yes») and ❌ لا (just closes it). */
    static void ask(Context c, int id, String title, String text, Intent yes) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "ناشر: التحديث والنشر", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent ok = PendingIntent.getActivity(c, 100 + id, yes, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent no = pi(c, 5000 + id, new Intent(c, Reminder.class).setAction(NO).putExtra("notice", id));
        PendingIntent open = PendingIntent.getActivity(c, 3000 + id, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "✅ وافق", ok).build())
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "❌ لا", no).build())
                .setAutoCancel(true);
        try { nm.notify(id, b.build()); } catch (SecurityException ignored) {}
    }

    static void cancelNotice(Context c, int id) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(id);
    }
}
