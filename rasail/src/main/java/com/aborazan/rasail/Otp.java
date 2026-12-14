package com.aborazan.rasail;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.PersistableBundle;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.widget.Toast;

/** Verification codes: a notification with a copy button as soon as the SMS lands, and copying to the clipboard. */
final class Otp {
    private Otp() {}

    static final String PREFS = "rasail", AUTO_COPY = "auto_copy", CHANNEL = "otp";

    static void copy(Context c, String label, String text) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        ClipData cd = ClipData.newPlainText(label, text);
        if (Build.VERSION.SDK_INT >= 33 && "code".equals(label)) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            cd.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(cd);
    }

    static boolean autoCopy(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(AUTO_COPY, false);
    }

    static void show(Context c, String from, String code, String body) {
        boolean copied = false;
        if (autoCopy(c)) {
            try { copy(c, "code", code); copied = true; } catch (RuntimeException ignored) { }
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "رموز التحقق", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("إشعار فيه الرمز وزر نسخ");
        nm.createNotificationChannel(ch);

        int id = (int) (System.currentTimeMillis() & 0x0FFFFFFF);
        Intent cp = new Intent(c, CopyCode.class).putExtra("code", code).putExtra("nid", id);
        PendingIntent copyPi = PendingIntent.getBroadcast(c, id, cp,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent open = new Intent(c, MainActivity.class).putExtra("tab", Sms.OTP)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(c, id + 1, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        String bank = Classify.bankName(from);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("🔑 " + code + (copied ? "  ✓ انتسخ" : ""))
                .setContentText("من " + (bank != null ? bank : from))
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(c, R.drawable.ic_stat), "📋 نسخ الرمز", copyPi).build())
                .setAutoCancel(true)
                .setTimeoutAfter(15 * 60 * 1000L)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .build();
        nm.notify(id, n);
    }
}

/** A new SMS: when it carries a verification code, show it with a copy button. */
class SmsInBase {
    static void handle(Context c, Intent i) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(i.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(i);
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        String from = parts[0].getDisplayOriginatingAddress();
        StringBuilder sb = new StringBuilder();
        for (SmsMessage m : parts) if (m != null && m.getDisplayMessageBody() != null) sb.append(m.getDisplayMessageBody());
        String body = sb.toString();
        if (Classify.category(from, body) != Sms.OTP) return;
        String code = Classify.code(body);
        if (code != null) Otp.show(c, from, code, body);
    }
}
