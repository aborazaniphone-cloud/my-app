package com.aborazan.asmaai;

import java.util.ArrayList;
import java.util.Locale;

/** Arabic-aware name normalisation so "عبدالله" = "عبد الله" and "فاطمة" = "فاطمه". */
final class Text {
    private Text() {}

    static String norm(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT);
        t = t.replaceAll("[\\u064B-\\u0652\\u0670\\u0640]", "");
        t = t.replaceAll("[أإآٱ]", "ا").replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي');
        t = t.replaceAll("[^\\p{L}\\p{N} ]", " ");
        t = t.replaceAll("\\s+", " ").trim();
        t = t.replace("عبد ", "عبد");
        return t;
    }

    /** Display words of a name (diacritics, emoji, symbols removed; "عبد الله" joined). */
    static ArrayList<String> words(String name) {
        ArrayList<String> out = new ArrayList<>();
        if (name == null) return out;
        String t = name.replaceAll("[\\u064B-\\u0652\\u0670\\u0640]", "")
                .replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return out;
        String[] parts = t.split(" ");
        for (int i = 0; i < parts.length; i++) {
            String w = parts[i];
            if (w.equals("عبد") && i + 1 < parts.length) { w = w + parts[i + 1]; i++; }
            out.add(w);
        }
        return out;
    }
}
