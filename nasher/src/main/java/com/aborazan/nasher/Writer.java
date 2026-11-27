package com.aborazan.nasher;

import android.content.Context;

/**
 * «✍️ رتّب الإعلان»: from a few words («دهن عود كمبودي ١٢ مل») to a clean title and description.
 * Plain templates on the phone (no internet): the same words he wrote, put in order.
 */
final class Writer {
    private Writer() {}

    static final class Result { String title, body; }

    static Result write(Context c, String words, String extra, String price, String city) {
        String w = tidy(words);
        String item = w.replaceFirst("^(للبيع|للبيع:|بيع)\\s*:?\\s*", "");
        Result r = new Result();
        r.title = cut("للبيع " + item, 70);

        StringBuilder b = new StringBuilder();
        b.append("للبيع ").append(item).append('\n');
        String ex = extra == null ? "" : extra.trim();
        if (!ex.isEmpty()) {
            b.append('\n');
            for (String line : ex.split("\\n")) {
                String l = tidy(line);
                if (l.isEmpty()) continue;
                b.append(l.startsWith("•") || l.startsWith("-") ? l : "• " + l).append('\n');
            }
        }
        b.append('\n');
        String p = price == null ? "" : price.trim();
        b.append("• السعر: ").append(p.isEmpty() ? "السوم على الخاص" : p + " ريال").append('\n');
        String ct = city == null || city.trim().isEmpty() ? Prefs.city(c) : city.trim();
        if (!ct.isEmpty()) b.append("• المدينة: ").append(ct).append('\n');
        String sig = Prefs.signature(c);
        if (!sig.isEmpty()) b.append('\n').append(sig);
        r.body = b.toString().trim();
        return r;
    }

    private static String tidy(String s) {
        if (s == null) return "";
        return s.replace(' ', ' ').replaceAll("[ \\t]+", " ").trim();
    }

    private static String cut(String s, int n) {
        if (s.length() <= n) return s;
        int sp = s.lastIndexOf(' ', n);
        return s.substring(0, sp > n / 2 ? sp : n).trim();
    }
}
