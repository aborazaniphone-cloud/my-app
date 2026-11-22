package com.aborazan.tasheel;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Reads new text-message notifications and passes them on to look for a bank code. */
public class Catcher extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || !Otp.fromSms(sbn.getPackageName(), this)) return;
            Otp.incoming(this, sbn.getPackageName(), Otp.text(sbn.getNotification()));
        } catch (Exception ignored) {}
    }
}
