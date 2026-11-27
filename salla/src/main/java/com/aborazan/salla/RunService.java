package com.aborazan.salla;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** While an order is being made: a notice that keeps the app (and its Salla page) running when he leaves it. */
public class RunService extends Service {
    private static final String CH = "run";

    static void start(Context c, String what) {
        try {
            Intent i = new Intent(c, RunService.class).putExtra("what", what);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) {}
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, RunService.class)); } catch (Exception ignored) {}
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "طلب شغّال", NotificationManager.IMPORTANCE_LOW));
        String what = i == null ? null : i.getStringExtra("what");
        android.app.PendingIntent open = android.app.PendingIntent.getActivity(this, 0,
                new Intent(this, SallaWebActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                android.app.PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("⏳ طلب شغّال في سلة")
                .setContentText(what == null || what.isEmpty() ? "يكمل حتى لو طلعت من التطبيق" : what)
                .setOngoing(true)
                .setContentIntent(open)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(7, n);
        } catch (Exception e) { stopSelf(); }
        // never left on: a run takes a couple of minutes at most
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::stopSelf, 6 * 60_000L);
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
