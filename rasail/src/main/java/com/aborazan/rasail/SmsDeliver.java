package com.aborazan.rasail;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import static com.aborazan.rasail.Ui.*;

/** While Rasail is the default, new SMS come here: keep each one in the inbox, as the system app would, and say so. */
public class SmsDeliver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(i.getAction())) return;
        try {
            SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(i);
            if (parts == null || parts.length == 0 || parts[0] == null) return;
            String from = parts[0].getDisplayOriginatingAddress();
            StringBuilder sb = new StringBuilder();
            for (SmsMessage m : parts) if (m != null && m.getDisplayMessageBody() != null) sb.append(m.getDisplayMessageBody());
            String body = sb.toString();
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, from);
            v.put(Telephony.Sms.BODY, body);
            v.put(Telephony.Sms.DATE, System.currentTimeMillis());
            v.put(Telephony.Sms.DATE_SENT, parts[0].getTimestampMillis());
            v.put(Telephony.Sms.READ, 0);
            v.put(Telephony.Sms.SEEN, 0);
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
            int sub = i.getIntExtra("subscription", -1);
            if (sub >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, sub);
            c.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v);
            // codes already get their own notification from SmsIn
            if (Classify.category(from, body) != Sms.OTP) notifyNew(c, from, body);
        } catch (RuntimeException ignored) { }
    }

    private static void notifyNew(Context c, String from, String body) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return;
        nm.createNotificationChannel(new NotificationChannel("msgs", "رسائل جديدة", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(c, 7, new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String bank = Classify.bankName(from);
        nm.notify((int) (System.currentTimeMillis() & 0x0FFFFFFF), new Notification.Builder(c, "msgs")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("✉️ " + (bank != null ? bank : from))
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body + "\n\n⚠️ رسائلي هو تطبيق الرسائل الافتراضي الحين. رجّع تطبيقك الأصلي."))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }
}
