package com.aborazan.rasail;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sorts a message by its sender and text: bank, verification code, ad, personal, other. Plain Java (tested off-device). */
final class Classify {
    private Classify() {}

    /** sender key (lower case, no spaces or dashes) → bank name. Keys of 4 letters or fewer must start the sender. */
    private static final String[][] BANKS = {
            {"alrajhi", "الراجحي"}, {"rajhi", "الراجحي"}, {"alahli", "الأهلي"}, {"snb", "الأهلي"}, {"ncb", "الأهلي"},
            {"riyad", "الرياض"}, {"sabb", "ساب"}, {"anb", "العربي"}, {"alinma", "الإنماء"}, {"inma", "الإنماء"},
            {"bankalbilad", "البلاد"}, {"albilad", "البلاد"}, {"bsf", "الفرنسي"}, {"fransi", "الفرنسي"},
            {"saib", "الاستثمار"}, {"aljazira", "الجزيرة"}, {"bankaljazira", "الجزيرة"}, {"gib", "الخليج الدولي"},
            {"meem", "ميم"}, {"stcpay", "STC Bank"}, {"stcbank", "STC Bank"}, {"urpay", "urpay"}, {"d360", "D360"},
            {"visionbank", "فيجن"}, {"tamara", "تمارا"}, {"tabby", "تابي"}, {"barq", "برق"}, {"enjaz", "إنجاز"},
            {"mobilypay", "Mobily Pay"}, {"halalah", "هللة"}, {"alawwal", "الأول"}, {"emiratesnbd", "الإمارات دبي"},
    };

    /** A code word: the code must stand right after it (or right before it), not anywhere in the message. */
    static final Pattern OTP_WORDS = Pattern.compile(
            "(?i)(رمز التحقق|رمز التفعيل|رمز الدخول|رمز التأكيد|رمز المرور|الرمز السري|الرمز المؤقت|رمزك|الرمز|رمز"
            + "|كود التحقق|كود التفعيل|كود الدخول|الكود|كود|كلمة المرور المؤقتة|كلمة المرور لمرة واحدة|كلمة المرور|كلمة السر"
            + "|verification code|security code|login code|one[- ]time (?:password|code|pin)|\\botp\\b|\\bcode\\b|passcode"
            + "|\\bpin\\b|\\btac\\b|\\bkode\\b)");
    /** 4–8 digits on their own: not part of a longer number, an amount, a date, a time, a card mask or a *USSD#. */
    static final Pattern CODE = Pattern.compile("(?<![\\d.,/:\\-*#+])(\\d{4,8})(?![\\d/:%\\-*#]|[.,]\\d)");
    /** What may stand between the word and the code: "رمز التحقق الخاص بك هو: 1234", "OTP: 1234", "code is 1234". */
    private static final Pattern GAP_AFTER = Pattern.compile(
            "(?i)^[\\s:：\\-–=]*(?:(?:الخاص|بك|لك|هو|هي|الجديد|للدخول|لدخول|المؤقت|الخاصة|لمرة|واحدة|your|is|for|code|otp|anda|adalah|verifikasi|kamu|ini|[^\\s\\d:]{2,15}(?=:)|:)[\\s:：\\-–=]*){0,5}(\\d{4,8}|\\d{3}[- ]\\d{3})(?![\\d/:%\\-*#]|[.,]\\d)");
    /** Or the code first: "1234 هو رمز التحقق", "1234 is your code". */
    private static final Pattern GAP_BEFORE = Pattern.compile(
            "(?i)(?<![\\d.,/:*#+])(\\d{4,8})[\\s:：\\-–]*(?:هو|هي|is|adalah|merupakan)?\\s*(?:your|anda|kamu)?(?:\\s+[A-Za-z]{2,12})?\\s*$");
    /** "send the code 1101 to 1100" or "call 1101": a short number to use, not a code you received. */
    private static final Pattern INSTRUCTION = Pattern.compile("(?i)(أرسل|ارسل|اتصل|send|call|kirim|ketik|sms)\\s*\\S*\\s*$");
    private static final Pattern TO_AFTER = Pattern.compile("(?i)^\\s*(إلى|الى|على|to|ke)\\s");

    private static final Pattern AD_WORDS = Pattern.compile(
            "(?i)(خصم|عرض|عروض|تخفيض|كوبون|الجمعة البيضاء|تسوق|اطلب الآن|احجز|لإلغاء الاشتراك|للإلغاء|لإيقاف|للايقاف|stop|sale|% ?off|promo|offer|discount)");
    private static final Pattern TXN_WORDS = Pattern.compile(
            "(?i)(شراء|purchase|\\bpos\\b|نقاط البيع|مدى|\\bmada\\b|بطاقة|حوالة|رصيد|balance|سحب|withdraw|إيداع|ايداع)");
    private static final Pattern PHONE = Pattern.compile("\\+?\\d{7,15}");

    /** Arabic-Indic and Persian digits to 0-9, Arabic decimal and thousands marks to . and , */
    static String norm(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '٠' && ch <= '٩') ch = (char) ('0' + (ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') ch = (char) ('0' + (ch - '۰'));
            else if (ch == '٫') ch = '.';
            else if (ch == '٬') ch = ',';
            b.append(ch);
        }
        return b.toString();
    }

    private static String key(String address) {
        return address == null ? "" : address.toLowerCase(Locale.ROOT).replaceAll("[\\s\\-_.]", "");
    }

    static String bankName(String address) {
        String k = key(address);
        if (k.isEmpty()) return null;
        for (String[] b : BANKS) {
            if (b[0].length() <= 4 ? k.startsWith(b[0]) : k.contains(b[0])) return b[1];
        }
        return null;
    }

    static boolean isPhone(String address) {
        return address != null && PHONE.matcher(address.replaceAll("[\\s\\-()]", "")).matches();
    }

    static boolean isAdSender(String address) {
        String a = address == null ? "" : address.trim().toUpperCase(Locale.ROOT);
        return a.endsWith("-AD") || a.endsWith("_AD") || a.endsWith(" AD") || a.startsWith("AD-");
    }

    /** The verification code: 4–8 digits right after a code word, or right before one; else null. */
    static String code(String body) {
        String b = norm(body);
        Matcher w = OTP_WORDS.matcher(b);
        while (w.find()) {
            if (INSTRUCTION.matcher(b.substring(Math.max(0, w.start() - 14), w.start())).find()) continue;
            String after = b.substring(w.end(), Math.min(b.length(), w.end() + 40));
            Matcher a = GAP_AFTER.matcher(after);
            if (a.find() && !TO_AFTER.matcher(after.substring(a.end())).find()) return a.group(1).replaceAll("[- ]", "");
            int ws = Math.max(0, w.start() - 30);
            Matcher f = GAP_BEFORE.matcher(b.substring(ws, w.start()));
            if (f.find() && (ws + f.start(1) == 0 || !Character.isDigit(b.charAt(ws + f.start(1) - 1)))) return f.group(1);
        }
        return null;
    }

    static int category(String address, String body) {
        String b = norm(body);
        if (isAdSender(address)) return Sms.ADS;
        if (code(b) != null) return Sms.OTP;
        if (bankName(address) != null) return Sms.BANK;
        if (!isPhone(address) && TXN_WORDS.matcher(b).find() && Money.hasAmount(b)) return Sms.BANK;
        if (isPhone(address)) return Sms.PERSONAL;
        if (AD_WORDS.matcher(b).find()) return Sms.ADS;
        return Sms.OTHER;
    }
}
