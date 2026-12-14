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

/**
 * Only the default SMS app may delete messages, so Rasail becomes the default for a moment to delete, then sends
 * the person back to choose their own app. While it is the default it must keep every message that arrives: SmsDeliver.
 */
final class DefaultApp {
    private DefaultApp() {}

    static final String PREV = "prev_default";

    /** Asks both ways: some phones answer one and not the other right after the switch. */
    static boolean isDefault(Context c) {
        try {
            android.app.role.RoleManager rm = c.getSystemService(android.app.role.RoleManager.class);
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_SMS)
                    && rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)) return true;
        } catch (RuntimeException ignored) { }
        try {
            return c.getPackageName().equals(Telephony.Sms.getDefaultSmsPackage(c));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The label of the app that was the default before Rasail took over, or null. */
    static String previousName(Context c) {
        String p = c.getSharedPreferences(Otp.PREFS, Context.MODE_PRIVATE).getString(PREV, null);
        if (p == null || p.equals(c.getPackageName())) return null;
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(p, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    static void rememberPrevious(Context c) {
        String p = Telephony.Sms.getDefaultSmsPackage(c);
        if (p != null && !p.equals(c.getPackageName())) {
            c.getSharedPreferences(Otp.PREFS, Context.MODE_PRIVATE).edit().putString(PREV, p).apply();
        }
    }

    /** The system screen where the person picks their SMS app again. */
    static void openDefaultApps(Context c) {
        Intent i = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); }
        catch (RuntimeException e) {
            c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    static String backHint(Context c) {
        String prev = previousName(c);
        return "التطبيقات الافتراضية ← تطبيق الرسائل ← اختر " + (prev != null ? "«" + prev + "»" : "تطبيق رسائلك الأصلي");
    }
}
