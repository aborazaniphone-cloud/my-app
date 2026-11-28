package com.aborazan.salla;

import android.content.Context;

/** Salla's store wallet (labels are paid from it): the balance read from Salla, less the labels issued since. */
final class Wallet {
    static final String URL = "https://s.salla.sa/payments/wallet/store-wallet";

    static boolean known(Context c) { return Order.prefs(c).contains("walletBal"); }
    static float balance(Context c) { return Order.prefs(c).getFloat("walletBal", -1f); }
    static float fee(Context c) { return Order.prefs(c).getFloat("labelFee", -1f); }

    /** Read from Salla just now. */
    static void set(Context c, float bal) {
        Order.prefs(c).edit().putFloat("walletBal", bal).putLong("walletAt", System.currentTimeMillis()).putBoolean("walletExact", true).apply();
    }

    /** A label was issued for this fee: taken off the kept balance (an estimate till the next read). */
    static void spent(Context c, float fee) {
        android.content.SharedPreferences.Editor e = Order.prefs(c).edit().putFloat("labelFee", fee);
        if (known(c)) e.putFloat("walletBal", Math.round((balance(c) - fee) * 100) / 100f).putBoolean("walletExact", false);
        e.apply();
    }

    /** «💰 رصيد سلة: 42.25 ريال — آخر تحديث 02:07», or null when never read. */
    static String line(Context c) {
        if (!known(c)) return null;
        long at = Order.prefs(c).getLong("walletAt", 0);
        String t = at == 0 ? "" : new java.text.SimpleDateFormat("d/M HH:mm", java.util.Locale.US).format(new java.util.Date(at));
        String b = String.valueOf(balance(c)).replaceAll("\\.0$", "");
        return "💰 رصيد سلة: " + b + " ريال" + (Order.prefs(c).getBoolean("walletExact", true) ? "" : " (تقريبي)") + (t.isEmpty() ? "" : " — آخر تحديث " + t);
    }

    /** Not enough for one more label (as far as we know): why, else null. */
    static String low(Context c) {
        if (!known(c) || fee(c) <= 0) return null;
        float b = balance(c), f = fee(c);
        if (b >= f) return null;
        return "💰 الرصيد " + String.valueOf(b).replaceAll("\\.0$", "") + " ريال وما يكفي بوليصة (" + String.valueOf(f).replaceAll("\\.0$", "") + ") — اشحن المحفظة";
    }
}
