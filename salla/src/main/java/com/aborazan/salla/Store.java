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
    /** Same files on GitHub Pages (another server): works where release downloads hang. Always the newest. */
    static final String PAGES_BASE = "https://aborazaniphone-cloud.github.io/salla-releases/";
    static final String UPDATE_BASE = "https://github.com/aborazaniphone-cloud/salla-releases/releases/latest/download/";
    static final String[] PAY_ALL = {"البطاقة الائتمانية", "مدى", "أبل باي", "أس تي سي باي", "محفظة العميل محلي", "تحويل بنكي"};
    /** The same, as Salla names them in an unpaid order's payment box. */
    static final String[] PAY_SALLA = {"credit_card", "mada", "apple_pay", "stc_pay", "mahally_customer_wallet", "bank"};

    /** The ticked methods as Salla's values. */
    static org.json.JSONArray payValues(Context c) {
        org.json.JSONArray a = new org.json.JSONArray();
        java.util.List<String> on = java.util.Arrays.asList(payMethods(c));
        for (int i = 0; i < PAY_ALL.length; i++) if (on.contains(PAY_ALL[i])) a.put(PAY_SALLA[i]);
        return a;
    }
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
    /** International (DHL) orders: «نوع المنتجات» on the label, the postal code put in when empty, and the WhatsApp number their papers go to. */
    static String intlTypes(Context c) { String s = p(c).getString("intlTypes", "Oud sample").trim(); return s.isEmpty() ? "Oud sample" : s; }
    static String intlPostal(Context c) { String s = p(c).getString("intlPostal", "00000").trim(); return s.isEmpty() ? "00000" : s; }
    /** The store's English name on international invoices (empty = as Salla shows it). */
    static String storeEn(Context c) { return p(c).getString("storeEn", "").trim(); }
    /** International: no label when its fee is over this (SAR); 0 = no limit. */
    static String intlMaxFee(Context c) { String s = p(c).getString("intlMaxFee", "100").trim(); return s.isEmpty() ? "0" : s; }
    /** The store's address in English on international invoices (empty = left as it is). */
    static String storeAddrEn(Context c) { return p(c).getString("storeAddrEn", "Jeddah, Saudi Arabia").trim(); }
    static String staffPhone(Context c) { return p(c).getString("staffPhone", "").replaceAll("\\D", ""); }
    static final String ASK = "اسألني";
    /** The courier when the message names none (as Salla names it, or «اسألني»). */
    static String carrier(Context c) { String s = p(c).getString("carrier", "سمسا").trim(); return s.isEmpty() ? "سمسا" : s; }
    static String intlCarrier(Context c) { String s = p(c).getString("intlCarrier", "سمسا").trim(); return s.isEmpty() ? "سمسا" : s; }
    /** Empty = the first account in Salla's list. */
    static String bank(Context c) { return p(c).getString("bankName", "").trim(); }
    static String[] payMethods(Context c) {
        String s = p(c).getString("payMethods", PAY_DEFAULT);
        if (s.trim().isEmpty()) s = PAY_DEFAULT;
        return s.split(",");
    }
    /** The settings were filled at least once (the default product is the one thing that can't be guessed). */
    static boolean ready(Context c) { return p(c).getBoolean("storeDone", false) && !product(c).isEmpty(); }
}
