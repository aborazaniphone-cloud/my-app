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

/** "Reply by message" from a declined call: required of the default app; Rasail does not send. */
public class QuickReply extends Service {
    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        stopSelf(id);
        return START_NOT_STICKY;
    }
}
