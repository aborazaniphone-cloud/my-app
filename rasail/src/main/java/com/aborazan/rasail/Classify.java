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

    static final Pattern OTP_WORDS = Pattern.compile(
            "(?i)(رمز|الرمز|كود|الكود|التحقق|تحقق|التفعيل|كلمة المرور|كلمة السر|المؤقت|لمرة واحدة|verification|verify|code|otp|passcode|password|\\bpin\\b)");
    static final Pattern CODE = Pattern.compile("(?<![\\d.,/:\\-*])(\\d{4,8})(?![\\d.,/:%\\-*])");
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

    /** The verification code in a message: the first 4–8 digit number after a code word, else the first one. */
    static String code(String body) {
        String b = norm(body);
        Matcher w = OTP_WORDS.matcher(b);
        if (w.find()) {
            Matcher m = CODE.matcher(b);
            if (m.find(w.end())) return m.group(1);
            if (m.find(0)) return m.group(1);
        }
        return null;
    }

    static int category(String address, String body) {
        String b = norm(body);
        if (isAdSender(address)) return Sms.ADS;
        if (OTP_WORDS.matcher(b).find() && code(b) != null) return Sms.OTP;
        if (bankName(address) != null) return Sms.BANK;
        if (!isPhone(address) && TXN_WORDS.matcher(b).find() && Money.hasAmount(b)) return Sms.BANK;
        if (isPhone(address)) return Sms.PERSONAL;
        if (AD_WORDS.matcher(b).find()) return Sms.ADS;
        return Sms.OTHER;
    }
}
