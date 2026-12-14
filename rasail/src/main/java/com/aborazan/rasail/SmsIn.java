package com.aborazan.rasail;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Every new SMS passes here (the system app still receives and keeps it); only codes get a notification. */
public class SmsIn extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try { SmsInBase.handle(c, i); } catch (RuntimeException ignored) { }
    }
}
