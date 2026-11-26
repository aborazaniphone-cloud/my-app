package com.aborazan.salla;

import android.content.Context;
import android.content.SharedPreferences;

/** The merchant's own store settings (إعدادات متجري) — nothing about one store is written in the code. */
final class Store {
    private Store() {}

    static final String DEV_PHONE = "966599776340"; // «أرسل السجل للمطوّر»
    static final String APK_URL = "https://github.com/aborazaniphone-cloud/my-app/releases/latest/download/Salla.apk";
    static final String VERSION_URL = "https://github.com/aborazaniphone-cloud/my-app/releases/latest/download/salla-version.txt";
    /** The public repo with only the built app (the code repo is private, so the app can't read it). */
    static final String UPDATE_BASE = "https://github.com/aborazaniphone-cloud/salla-releases/releases/latest/download/";
    static final String[] PAY_ALL = {"البطاقة الائتمانية", "مدى", "أبل باي", "أس تي سي باي", "تحويل بنكي"};
    static final String PAY_DEFAULT = "البطاقة الائتمانية,مدى,أبل باي,تحويل بنكي";

    private static SharedPreferences p(Context c) { return Order.prefs(c); }

    /** Phones that used the app before these settings existed keep working as they did. */
    static void migrate(Context c) {
        SharedPreferences s = p(c);
        if (s.getBoolean("storeV1", false)) return;
        SharedPreferences.Editor e = s.edit().putBoolean("storeV1", true);
        boolean old = s.contains("orders") || s.contains("pName");
        if (old) {
            if (!s.contains("pIntl")) e.putString("pIntl", "Oud sample");
            if (!s.contains("pName")) e.putString("pName", "تيست");
            e.putBoolean("storeDone", true);
        }
        e.apply();
    }

    static String product(Context c) { return p(c).getString("pName", "").trim(); }
    /** Gulf orders' product; empty = the default product. */
    static String intlProduct(Context c) {
        String s = p(c).getString("pIntl", "").trim();
        return s.isEmpty() ? product(c) : s;
    }
    static String carrier(Context c) { String s = p(c).getString("carrier", "سمسا").trim(); return s.isEmpty() ? "سمسا" : s; }
    /** Empty = the first account in Salla's list. */
    static String bank(Context c) { return p(c).getString("bankName", "").trim(); }
    static String[] payMethods(Context c) {
        String s = p(c).getString("payMethods", PAY_DEFAULT);
        if (s.trim().isEmpty()) s = PAY_DEFAULT;
        return s.split(",");
    }
    static int costLocal(Context c) { return p(c).getInt("costLocal", 30); }
    static int costIntl(Context c) { return p(c).getInt("costIntl", 60); }
    static boolean invoiceOn(Context c) { return p(c).getBoolean("invoiceOn", true); }
    static boolean labelOn(Context c) { return p(c).getBoolean("labelOn", true); }
    /** The settings were filled at least once (the default product is the one thing that can't be guessed). */
    static boolean ready(Context c) { return p(c).getBoolean("storeDone", false) && !product(c).isEmpty(); }
}
