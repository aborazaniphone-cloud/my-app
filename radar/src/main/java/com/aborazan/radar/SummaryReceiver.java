package com.aborazan.radar;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Evening summary: "today: 14 offers from 6 groups". */
public class SummaryReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        int[] t = Store.today(c);
        if (t[0] == 0) return;
        RadarService.channels(c);
        PendingIntent pi = PendingIntent.getActivity(c, 3, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, RadarService.CH_SUMMARY)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFC9A24A)
                .setContentTitle("📡 ملخص اليوم")
                .setContentText("اليوم " + t[0] + " رسالة (طلبات وعروض) من " + t[1] + " جروب")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try { c.getSystemService(NotificationManager.class).notify(9, n); } catch (Exception ignored) {}
    }
}
