package com.aborazan.nasher;

import android.content.Context;
import android.content.Intent;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 💸 «اقترح تخفيض»: off unless he turns it on. An ad still up after N days gets a suggested lower price in a notice:
 * ✅ وافق opens the ad's edit page in Haraj with the new price filled in (he presses save himself), ❌ لا leaves it.
 * Nothing changes without his ✅. Never under the lowest price he wrote for that ad.
 * 🧮 Haraj's 1% on what he sold.
 */
final class Drops {
    private Drops() {}

    /** Look through his ads; one notice per ad that has waited long enough. */
    static void check(Context c) {
        if (!Prefs.dropOn(c)) return;
        long now = System.currentTimeMillis(), wait = Prefs.dropDays(c) * Prefs.DAY;
        for (Ad a : Ad.live(c)) {
            long since = Math.max(Math.max(a.postedAt, a.priceAt), a.dropAskedAt);
            if (since == 0 || now - since < wait) continue;
            long p = money(a.price);
            if (p <= 0) continue;
            long to = suggest(p, Prefs.dropPct(c), money(a.floor));
            a.dropAskedAt = now;
            a.save(c);
            if (to <= 0 || to >= p) continue; // already at his lowest price
            Intent yes = new Intent(c, HarajActivity.class).putExtra(HarajActivity.EXTRA_EDIT, a.id).putExtra(HarajActivity.EXTRA_NEW_PRICE, String.valueOf(to))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            long days = (now - Math.max(a.postedAt, a.priceAt)) / Prefs.DAY;
            Reminder.ask(c, noticeId(a), "💸 «" + a.title + "» له " + days + " يوم ما انباع",
                    String.format(Locale.US, "أنزّل السعر من %,d إلى %,d ريال؟\n✅ وافق: أفتح الإعلان في حراج وأعبّي السعر الجديد، وأنت تضغط حفظ.", p, to),
                    yes);
        }
    }

    static int noticeId(Ad a) { return 1000 + (int) (a.id % 1000); }

    /** The price less pct%, rounded down to a round number, and not under the floor (floor ≤ 0 = none). */
    static long suggest(long p, int pct, long floor) {
        double x = p * (100 - pct) / 100.0;
        long step = p < 200 ? 5 : p < 2000 ? 10 : p < 20000 ? 50 : p < 200000 ? 500 : 1000;
        long to = (long) Math.floor(x / step) * step;
        if (to <= 0) to = (long) Math.floor(x);
        if (floor > 0 && to < floor) to = floor;
        return to;
    }

    /** «3,500» / «٣٥٠٠» / «3500 ريال» → 3500; nothing → -1. */
    static long money(String s) {
        String d = Checker.digits(s == null ? "" : s);
        int dot = d.indexOf('.');
        if (dot >= 0) d = d.substring(0, dot);
        try { return d.isEmpty() ? -1 : Long.parseLong(d); } catch (Exception e) { return -1; }
    }

    /** The ad with its new price: the price box, and the same number in the description. */
    static void apply(Ad a, String to) {
        String from = a.price == null ? "" : a.price.trim();
        if (!from.isEmpty()) {
            String plain = Checker.digits(from);
            for (String old : new String[]{from, plain, String.format(Locale.US, "%,d", Math.max(0, money(from)))}) {
                if (old.isEmpty() || "0".equals(old)) continue;
                a.body = a.body.replaceAll("(?<![0-9٠-٩,.])" + Pattern.quote(old) + "(?![0-9٠-٩])", Matcher.quoteReplacement(to));
            }
        }
        a.price = to;
        a.priceAt = System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ 🧮 Haraj's 1%

    /** 1% of what it sold for; real estate has none (haraj.com.sa/faq). */
    static double fee(Ad a) {
        if ("قسم العقار".equals(Checker.section(Checker.norm(a.section + " " + a.category)))) return 0; // Haraj: no fee on real estate
        long p = money(a.soldPrice.isEmpty() ? a.price : a.soldPrice);
        return p > 0 ? p / 100.0 : 0;
    }
}
