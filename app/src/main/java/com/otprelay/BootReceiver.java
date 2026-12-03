package com.otprelay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Tablet side: start listening again after a restart. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Relay.MODE_RECEIVER.equals(Relay.mode(context))) {
            ListenService.start(context);
        }
    }
}
