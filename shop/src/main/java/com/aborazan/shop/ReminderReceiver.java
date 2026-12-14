package com.aborazan.shop;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.Calendar;

/** Weekly "time to post your offers" reminder (re-set after the phone restarts). */
public class ReminderReceiver extends BroadcastReceiver {
    static final String[] DAYS = {"السبت", "الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة"};
    static final int[] CAL = {Calendar.SATURDAY, Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
            Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY};

    @Override
    public void onReceive(Context c, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) { schedule(c); return; }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("remind", "تذكير النشر", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent pi = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class).putExtra("tab", 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, "remind")
                .setSmallIcon(R.drawable.ic_stat).setColor(0xFFC9A24A)
                .setContentTitle("📣 وقت نشر العروض")
                .setContentText("افتح متجري وانشر إعلاناتك في الجروبات")
                .setContentIntent(pi).setAutoCancel(true).build();
        try { nm.notify(5, n); } catch (Exception ignored) {}
    }

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 2, new Intent(c, ReminderReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        if (!Data.prefs(c).getBoolean("remind", false)) return;
        int day = Data.prefs(c).getInt("remindDay", 5), hour = Data.prefs(c).getInt("remindHour", 20);
        Calendar k = Calendar.getInstance();
        k.set(Calendar.DAY_OF_WEEK, CAL[day]);
        k.set(Calendar.HOUR_OF_DAY, hour); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        while (k.getTimeInMillis() <= System.currentTimeMillis()) k.add(Calendar.DAY_OF_MONTH, 7);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), AlarmManager.INTERVAL_DAY * 7, pi);
    }
}
