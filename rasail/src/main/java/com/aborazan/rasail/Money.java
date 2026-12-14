package com.aborazan.rasail;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a spend out of a bank message: amount, currency, merchant, kind. Plain Java (tested off-device). */
final class Money {
    private Money() {}

    static final String PURCHASE = "شراء", WITHDRAW = "سحب", TRANSFER = "تحويل", BILL = "سداد";

    /** One spend. */
    static final class Txn {
        final double amount;
        final String cur, merchant, kind;
        long date;
        String bank;
        Object sms;

        Txn(double amount, String cur, String merchant, String kind) {
            this.amount = amount;
            this.cur = cur;
            this.merchant = merchant;
            this.kind = kind;
        }

        boolean sar() { return "SAR".equals(cur); }
    }

    private static final String NUM = "(\\d[\\d,]*(?:\\.\\d+)?)";
    private static final String CUR = "((?<![A-Za-z])(?:SAR|SR|USD|AED|EUR|GBP|KWD|BHD|QAR|OMR|EGP)(?![A-Za-z])|ر\\.?\\s?س\\.?|ريال|\\$)";
    private static final Pattern CUR_FIRST = Pattern.compile("(?i)" + CUR + "\\s*:?\\s*" + NUM);
    private static final Pattern NUM_FIRST = Pattern.compile("(?i)" + NUM + "\\s*" + CUR);
    private static final Pattern LABELLED = Pattern.compile("(?i)(?:مبلغ|المبلغ|amount)\\s*:?\\s*" + NUM);
    private static final Pattern NOT_SPEND_BEFORE = Pattern.compile("(?i)(رصيد|balance|متاح|متوفر|available|الحد|limit)");

    private static final Pattern FAILED = Pattern.compile("(?i)(مرفوض|رفض|declined|فشل|failed|غير ناجح|لم تتم|تم إلغاء|ملغ[اى]ة?|cancel)");
    private static final Pattern CREDIT = Pattern.compile(
            "(?i)(إيداع|ايداع|وارد|واردة|استرداد|مسترد|مسترجع|استرجاع|refund|reversal|credit(?!\\s*card)|deposit|راتب|salary|إضافة|اضافة|received|incoming)");
    private static final Pattern DEBIT = Pattern.compile(
            "(?i)(شراء|purchase|\\bpos\\b|نقاط البيع|مدى|\\bmada\\b|سحب|withdraw|\\batm\\b|صراف|دفع|مدفوع|payment|سداد|فاتورة|خصم|debit|حوالة|تحويل|transfer|apple pay|اشتراك)");
    private static final Pattern K_WITHDRAW = Pattern.compile("(?i)(سحب|withdraw|\\batm\\b|صراف)");
    private static final Pattern K_TRANSFER = Pattern.compile("(?i)(حوالة|تحويل|transfer)");
    private static final Pattern K_BILL = Pattern.compile("(?i)(سداد|فاتورة|bill|sadad)");

    private static final Pattern MER_LINE = Pattern.compile(
            "(?im)^[\\s\\-•]*(?:لدى|من|عند|المتجر|التاجر|اسم التاجر|الجهة|إلى|الى|المستفيد|at|from|merchant|to)\\s*[:：]\\s*(.+)$");
    private static final Pattern MER_INLINE = Pattern.compile("(?i)(?:لدى|عند|\\bat\\b|\\bfrom\\b|إلى|الى|للمستفيد)\\s*:?\\s*([^\\n]{2,40})");
    private static final Pattern MER_CUT = Pattern.compile(
            "(?i)(\\s+(بـ|ب\\s|بمبلغ|مبلغ|by|on|في|بتاريخ|يوم|بقيمة|via)|\\s*SAR|\\s*\\d{1,2}[:/\\-]\\d{1,2}|[\\n،,;|]).*$");

    static boolean hasAmount(String b) {
        return CUR_FIRST.matcher(b).find() || NUM_FIRST.matcher(b).find();
    }

    private static String curCode(String raw) {
        String c = raw.trim().toUpperCase(Locale.ROOT);
        if (c.equals("SR") || c.startsWith("ر") || c.equals("ريال")) return "SAR";
        if (c.equals("$")) return "USD";
        return c;
    }

    private static double num(String s) {
        try { return Double.parseDouble(s.replace(",", "")); } catch (NumberFormatException e) { return -1; }
    }

    private static boolean balanceBefore(String b, int start) {
        String before = b.substring(Math.max(0, start - 22), start);
        return NOT_SPEND_BEFORE.matcher(before).find();
    }

    /** {amount, currency} of the spend, skipping balances and limits; null when there is none. */
    static Object[] amount(String b) {
        Matcher m = LABELLED.matcher(b);
        while (m.find()) {
            double v = num(m.group(1));
            if (v <= 0) continue;
            String tail = b.substring(m.end(), Math.min(b.length(), m.end() + 8));
            Matcher c = Pattern.compile("(?i)^\\s*" + CUR).matcher(tail);
            String before = b.substring(m.start(), m.start(1));
            Matcher c2 = Pattern.compile("(?i)" + CUR).matcher(before);
            String cur = c.find() ? curCode(c.group(1)) : c2.find() ? curCode(c2.group(1)) : "SAR";
            return new Object[]{v, cur};
        }
        Object[] best = null;
        int bestAt = Integer.MAX_VALUE;
        m = CUR_FIRST.matcher(b);
        while (m.find()) {
            if (balanceBefore(b, m.start())) continue;
            double v = num(m.group(2));
            if (v > 0 && m.start() < bestAt) { best = new Object[]{v, curCode(m.group(1))}; bestAt = m.start(); }
            break;
        }
        m = NUM_FIRST.matcher(b);
        while (m.find()) {
            if (balanceBefore(b, m.start())) continue;
            double v = num(m.group(1));
            if (v > 0 && m.start() < bestAt) { best = new Object[]{v, curCode(m.group(2))}; bestAt = m.start(); }
            break;
        }
        return best;
    }

    private static String clean(String s) {
        String t = MER_CUT.matcher(s.trim()).replaceAll("").trim();
        t = t.replaceAll("^[:：\\-\\s]+|[\\s.:\\-]+$", "");
        if (t.length() > 32) t = t.substring(0, 32).trim();
        String low = t.toLowerCase(Locale.ROOT);
        if (t.length() < 2) return null;
        if (t.replaceAll("[\\d*xX#\\s]", "").length() < 2) return null; // a card or account number
        if (low.contains("حساب") || low.contains("بطاقة") || low.contains("account") || low.contains("card")) return null;
        return t;
    }

    static String merchant(String b) {
        Matcher m = MER_LINE.matcher(b);
        while (m.find()) {
            String t = clean(m.group(1));
            if (t != null) return t;
        }
        m = MER_INLINE.matcher(b);
        while (m.find()) {
            String t = clean(m.group(1));
            if (t != null) return t;
        }
        return null;
    }

    /** The spend in a bank message, or null for codes, deposits, refunds, declined payments and plain notices. */
    static Txn parse(String body) {
        String b = Classify.norm(body);
        if (FAILED.matcher(b).find() || CREDIT.matcher(b).find() || !DEBIT.matcher(b).find()) return null;
        Object[] a = amount(b);
        if (a == null) return null;
        String kind = K_WITHDRAW.matcher(b).find() ? WITHDRAW
                : K_TRANSFER.matcher(b).find() ? TRANSFER
                : K_BILL.matcher(b).find() ? BILL : PURCHASE;
        String mer = merchant(b);
        if (mer == null) mer = kind.equals(WITHDRAW) ? "صراف آلي" : "غير معروف";
        return new Txn((Double) a[0], (String) a[1], mer, kind);
    }
}
