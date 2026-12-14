package com.aborazan.rasail;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** The notification's copy button. */
public class CopyCode extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String code = i.getStringExtra("code");
        if (code == null) return;
        Otp.copy(c, "code", code);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(i.getIntExtra("nid", 0));
        Toast.makeText(c, "انتسخ الرمز " + code, Toast.LENGTH_SHORT).show();
    }
}
