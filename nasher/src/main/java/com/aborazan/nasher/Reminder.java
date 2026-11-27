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

import java.util.Calendar;

/**
 * The daily «⏰ حان وقت التحديث» notice. It only reminds: the refreshing itself runs when he taps it,
 * in front of him, so nothing touches Haraj while the phone is in his pocket.
 */
public class Reminder extends BroadcastReceiver {
    static final String ACTION = "com.aborazan.nasher.REMIND";
    private static final String CH = "remind";

    @Override public void onReceive(Context c, Intent i) {
        String a = i == null ? null : i.getAction();
        if (ACTION.equals(a)) notifyNow(c);
        schedule(c); // the next one (also after a restart)
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, Reminder.class).setAction(ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (!Prefs.remindOn(c)) return;
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, Prefs.hour(c));
        t.set(Calendar.MINUTE, Prefs.minute(c));
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 30_000) t.add(Calendar.DAY_OF_MONTH, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
    }

    private static void notifyNow(Context c) {
        int n = Ad.live(c).size();
        if (n == 0) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "تذكير التحديث", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, HarajActivity.class).putExtra(HarajActivity.EXTRA_REFRESH_ALL, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 2, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("⏰ حان وقت تحديث إعلاناتك")
                .setContentText("اضغط هنا، و«ناشر» يحدّث " + n + " إعلان في حراج وأنت تشوف")
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify(3, b.build()); } catch (SecurityException ignored) {}
    }
}
