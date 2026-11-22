package com.aborazan.tasheel;

import android.app.Notification;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PersistableBundle;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bank codes: pulls the one-time code (and amount / shop) out of an SMS notification,
 * copies it, and hands it to the bubble. Nothing is saved; it is forgotten after two minutes.
 */
final class Otp {
    private Otp() {}

    static final long LIFE = 2 * 60 * 1000L;

    // the code that is waiting right now (in memory only)
    static String code, amount, shop;
    static long at;
    static boolean filled;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Context appCtx;

    // "الرمز:283436" / "رمز التحقق 1234" / "code: 5678" / "OTP 1234"
    private static final Pattern AFTER = Pattern.compile(
            "(?:رمز|الرمز|كود|الكود|كلمة المرور|كلمة السر|code|otp|pin|passcode|password)[^0-9*]{0,20}?(?<![0-9*])([0-9]{4,8})(?![0-9])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // "283436 is your code" / "1234 هو رمز التحقق"
    private static final Pattern BEFORE = Pattern.compile(
            "(?<![0-9*.,])([0-9]{4,8})(?![0-9.,])[^0-9]{0,25}?(?:is your|هو رمز|هو الرمز|رمز|code|otp)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern AMOUNT = Pattern.compile(
            "(?:مبلغ|المبلغ|بمبلغ|amount)[^0-9]{0,10}([0-9][0-9,]*(?:\\.[0-9]+)?)|(?:SAR|ر\\.س)\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHOP = Pattern.compile("(?:لدى|من|at)\\s*[:：]\\s*([^\\n]{2,40})", Pattern.CASE_INSENSITIVE);

    /** Only text messages (not WhatsApp chats etc.), plus this app's own test. */
    static boolean fromSms(String pkg, Context c) {
        if (pkg == null) return false;
        if (pkg.equals(c.getPackageName())) return true;
        String p = pkg.toLowerCase();
        if (p.contains("whatsapp") || p.contains("telegram") || p.contains("facebook") || p.contains("instagram")) return false;
        return p.contains("mms") || p.contains("sms") || p.contains("messag");
    }

    /** Arabic-Indic digits → 0-9, and drop invisible direction marks. */
    static String normal(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= '٠' && ch <= '٩') b.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') b.append((char) ('0' + ch - '۰'));
            else if (ch == '‏' || ch == '‎' || ch == '‪' || ch == '‫' || ch == '‬'
                    || ch == '⁦' || ch == '⁧' || ch == '⁨' || ch == '⁩') continue;
            else b.append(ch);
        }
        return b.toString();
    }

    static String findCode(String t) {
        Matcher m = AFTER.matcher(t);
        if (m.find()) return m.group(1);
        m = BEFORE.matcher(t);
        if (m.find()) return m.group(1);
        return null;
    }

    static String findAmount(String t) {
        Matcher m = AMOUNT.matcher(t);
        if (!m.find()) return null;
        String a = m.group(1) != null ? m.group(1) : m.group(2);
        return a == null ? null : a.replace(",", "");
    }

    static String findShop(String t) {
        Matcher m = SHOP.matcher(t);
        if (!m.find()) return null;
        String s = m.group(1).trim();
        if (s.startsWith("www.")) s = s.substring(4);
        return s;
    }

    /** All the readable text of a notification. */
    static String text(Notification n) {
        if (n == null) return "";
        StringBuilder b = new StringBuilder();
        Bundle x = n.extras;
        if (x != null) {
            add(b, x.getCharSequence(Notification.EXTRA_TITLE));
            add(b, x.getCharSequence(Notification.EXTRA_BIG_TEXT));
            add(b, x.getCharSequence(Notification.EXTRA_TEXT));
            try {
                Parcelable[] ms = x.getParcelableArray(Notification.EXTRA_MESSAGES);
                if (ms != null && ms.length > 0 && ms[ms.length - 1] instanceof Bundle)
                    add(b, ((Bundle) ms[ms.length - 1]).getCharSequence("text"));
            } catch (Exception ignored) {}
        }
        add(b, n.tickerText);
        return b.toString();
    }

    private static void add(StringBuilder b, CharSequence s) {
        if (s != null && s.length() > 0) b.append(s).append('\n');
    }

    /** A message came in. If it holds a code: copy it, show the bubble, try to paste. */
    static void incoming(Context c, String pkg, String raw) {
        if (!Store.on(c) || raw == null || raw.isEmpty() || !fromSms(pkg, c)) return;
        String t = normal(raw);
        String k = findCode(t);
        if (k == null) return;
        long now = System.currentTimeMillis();
        // the same message often arrives twice (bubble + notification reader)
        if (k.equals(code) && now - at < LIFE) return;
        code = k;
        amount = findAmount(t);
        shop = findShop(t);
        at = now;
        filled = false;
        appCtx = c.getApplicationContext();
        main.post(() -> {
            copy(appCtx, k);
            Bot.codeArrived();
        });
        main.removeCallbacks(forget);
        main.postDelayed(forget, LIFE);
    }

    static boolean fresh() {
        return code != null && System.currentTimeMillis() - at < LIFE;
    }

    static void copy(Context c, String k) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = ClipData.newPlainText("رمز التحقق", k);
            PersistableBundle extra = new PersistableBundle();
            extra.putBoolean("android.content.extra.IS_SENSITIVE", true); // no preview of the code
            clip.getDescription().setExtras(extra);
            cm.setPrimaryClip(clip);
        } catch (Exception ignored) {}
    }

    /** After two minutes: forget the code, and wipe it from the clipboard if it is still there. */
    private static final Runnable forget = () -> {
        String k = code;
        code = null; amount = null; shop = null; filled = false;
        Bot.codeGone();
        if (k == null || appCtx == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) appCtx.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cur = cm.getPrimaryClip();
            ClipDescription d = cm.getPrimaryClipDescription();
            boolean ours = d != null && "رمز التحقق".contentEquals(d.getLabel() == null ? "" : d.getLabel());
            if (cur != null && cur.getItemCount() > 0 && cur.getItemAt(0).getText() != null)
                ours = k.contentEquals(cur.getItemAt(0).getText());
            if (ours) cm.clearPrimaryClip();
        } catch (Exception ignored) {}
    };
}
