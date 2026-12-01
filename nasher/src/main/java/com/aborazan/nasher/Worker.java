package com.aborazan.nasher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps «ناشر» alive while Haraj works behind his other apps: a fixed notice with the progress
 * («🛒 ١٢/٥٠»). Android doesn't close an app that shows one.
 */
public class Worker extends Service {
    private static final String CH = "work";
    private static final int ID = 9;

    static void start(Context c, String text) {
        Intent i = new Intent(c, Worker.class).putExtra("t", text);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) {}
    }

    static void update(Context c, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        try { nm.notify(ID, build(c, text)); } catch (SecurityException ignored) {}
    }

    static void stop(Context c) { c.stopService(new Intent(c, Worker.class)); }

    private static Notification build(Context c, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "ناشر يشتغل", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(c, HarajActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent pi = PendingIntent.getActivity(c, 90, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        return b.setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("ناشر يشتغل في الخلفية")
                .setContentText(text == null || text.isEmpty() ? "…" : text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        Notification n = build(this, i == null ? "" : i.getStringExtra("t"));
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, n);
        } catch (Exception e) { stopSelf(); }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
