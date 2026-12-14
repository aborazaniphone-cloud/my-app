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

/** "Send a message" while Rasail is the default: Rasail does not send, so it points back to the person's own app. */
public class Compose extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setBackgroundColor(BG);
        col.setGravity(Gravity.CENTER);
        LinearLayout c = card(this);
        c.addView(tv(this, "رسائلي ما يرسل رسائل", 18, INK, true));
        c.addView(tv(this, "رجّع تطبيق رسائلك الأصلي عشان ترسل:\n" + DefaultApp.backHint(this), 14, MUTED, false));
        c.addView(button(this, "⚙️ افتح التطبيقات الافتراضية", NAVY, WHITE, v -> { DefaultApp.openDefaultApps(this); finish(); }),
                full(this, 46, 12));
        col.addView(c);
        setContentView(col);
    }
}
