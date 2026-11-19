package com.aborazan.salla;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;

/** Invisible for a moment: Android lets an app read the clipboard only while it has focus. */
public class ClipActivity extends Activity {
    private boolean read;

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has || read) return;
        read = true;
        String t = "";
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) t = String.valueOf(d.getItemAt(0).coerceToText(this));
        } catch (Exception ignored) {}
        Order.prefs(this).edit().putString("clip", t).putLong("clipAt", System.currentTimeMillis()).apply();
        finish();
        overridePendingTransition(0, 0);
    }
}
