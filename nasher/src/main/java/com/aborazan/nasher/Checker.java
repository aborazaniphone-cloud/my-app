package com.aborazan.nasher;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * «🔍 افحص الإعلان»: before an ad goes to Haraj, the things Haraj bans an account for, without warning
 * (haraj.com.sa/notallowed.php): a generic ad that names no item, a title that doesn't match the ad,
 * wrong information (price or city), the wrong section, and the same ad twice.
 * Plain Java on the phone (no Android, no internet), so it can be tried on its own.
 */
final class Checker {
    private Checker() {}

    static final class Issue {
        final boolean stop;   // true = Haraj bans for this: not published unattended
        final String text;
        Issue(boolean stop, String text) { this.stop = stop; this.text = text; }
        @Override public String toString() { return (stop ? "⛔ " : "⚠️ ") + text; }
    }

    /** Another ad of his: its title, and whether it is up in Haraj now. */
    static final class Other {
        final long id; final String title; final boolean live;
        Other(long id, String title, boolean live) { this.id = id; this.title = title; this.live = live; }
    }

    static List<Issue> check(long id, String title, String body, String price, String city, String category, List<Other> others) {
        List<Issue> out = new ArrayList<>();
        title = title == null ? "" : title.trim();
        body = body == null ? "" : body.trim();
        price = price == null ? "" : price.trim();
        city = city == null ? "" : city.trim();
        category = category == null ? "" : category.trim();
        if (title.isEmpty() || body.isEmpty()) {
            out.add(new Issue(true, "العنوان أو الوصف فاضي"));
            return out;
        }

        String nt = norm(title), all = norm(title + " " + body);

        // 1) a generic ad: no one item named
        boolean generic = false;
        for (String g : GENERIC) if (all.contains(norm(g))) { generic = true; break; }
        Set<String> tw = words(title);
        if (generic || tw.isEmpty())
            out.add(new Issue(true, "إعلان عام: حراج يمنع العروض اللي ما تحدد السلعة بعينها. اكتب وش تبيع بالضبط، وكل سلعة في إعلان."));

        // 2) the title has to be what the description sells
        if (!tw.isEmpty()) {
            String nb = norm(body);
            int hit = 0;
            for (String w : tw) if (nb.contains(w)) hit++;
            if (hit == 0)
                out.add(new Issue(true, "العنوان ما يطابق الوصف: ولا كلمة من العنوان موجودة في الوصف. حراج يمنع العنوان المخالف لمحتوى العرض."));
            else if (tw.size() >= 3 && hit * 2 < tw.size())
                out.add(new Issue(false, "نص كلمات العنوان أو أكثر مو في الوصف. تأكد إن العنوان يوصف نفس السلعة."));
        }

        // 3) the same price everywhere
        String p = digits(price);
        if (!p.isEmpty()) {
            double want = num(p);
            for (String s : pricesIn(body)) {
                double got = num(s);
                if (got > 0 && Math.abs(got - want) > 0.5) {
                    out.add(new Issue(true, "السعر في الوصف (" + s + ") غير السعر المكتوب (" + p + "). حراج يعتبرها معلومة خطأ."));
                    break;
                }
            }
            if (norm(body).contains(norm("السوم على الخاص")))
                out.add(new Issue(false, "الوصف يقول «السوم على الخاص» وأنت كاتب سعر " + p + ". خلّها وحدة منهم."));
        }

        // 4) the same city everywhere
        Matcher mc = Pattern.compile("المدينة\\s*[:：]\\s*([^\\n•]+)").matcher(body);
        if (!city.isEmpty() && mc.find()) {
            String inBody = norm(mc.group(1)), want = norm(city);
            if (!inBody.isEmpty() && !inBody.contains(want) && !want.contains(inBody))
                out.add(new Issue(true, "المدينة في الوصف («" + mc.group(1).trim() + "») غير المدينة المختارة («" + city + "»)."));
        }

        // 5) the right section
        if (category.isEmpty())
            out.add(new Issue(false, "ما كتبت القسم. العرض في قسم خطأ مخالفة في حراج، فاكتب القسم اللي تختاره هناك عشان أقدر أراجعه."));
        else {
            String looks = section(all), says = section(norm(category));
            if (looks != null && says != null && !looks.equals(says))
                out.add(new Issue(true, "القسم «" + category + "» شكله " + says + "، والإعلان نفسه شكله " + looks + ". حراج يمنع العرض في قسم خطأ."));
            else if (looks != null && says == null && !norm(category).contains(norm(looks)))
                out.add(new Issue(false, "الإعلان شكله " + looks + ". تأكد إن القسم «" + category + "» هو الصحيح."));
        }

        // 6) the same ad twice
        for (Other o : others) {
            if (o.id == id || !o.live) continue;
            if (similar(nt, norm(o.title)) >= 0.8) {
                out.add(new Issue(false, "عندك إعلان منشور بنفس العنوان تقريباً («" + o.title + "»). حراج ما يحب المكرر، والأفضل «🔄 حدّث» الإعلان القديم."));
                break;
            }
        }

        // 7) a title too short to say what it is
        if (!tw.isEmpty() && title.length() < 12)
            out.add(new Issue(false, "العنوان قصير. زد عليه النوع أو الموديل أو المقاس عشان يطلع في البحث."));
        return out;
    }

    static boolean stops(List<Issue> l) { for (Issue i : l) if (i.stop) return true; return false; }

    static String text(List<Issue> l) {
        StringBuilder b = new StringBuilder();
        for (Issue i : l) {
            if (i.stop) b.append("⛔ ").append(i.text).append("\n\n");
        }
        for (Issue i : l) {
            if (!i.stop) b.append("⚠️ ").append(i.text).append("\n\n");
        }
        return b.toString().trim();
    }

    // ------------------------------------------------------------------ the rules' word lists

    private static final String[] GENERIC = {
            "اغراض متنوعه", "أغراض متنوعة", "اغراض منوعه", "منوعات", "أغراض متفرقة", "اغراض متفرقه", "كل شي", "كل شيء",
            "جميع الأغراض", "عدة أغراض", "اغراض مختلفه", "أشياء متنوعة", "أشياء كثيرة", "جميع الانواع متوفره", "كل ما تحتاجه"
    };

    private static final String[] STOP = {
            "للبيع", "بيع", "مطلوب", "عرض", "جديد", "مستعمل", "نظيف", "نظيفه", "بحاله", "حاله", "ممتازه", "ممتاز", "جدا",
            "مع", "في", "من", "على", "الى", "عن", "او", "و", "سعر", "السعر", "ريال", "فقط", "مستخدم", "استخدام", "خفيف",
            "اصلي", "قوي", "رهيب", "فرصه", "لقطه", "عاجل", "حراج", "المدينه", "الشحن", "متاح", "متوفر"
    };

    /** Haraj's big sections, and the words that give each one away. */
    private static final String[][] SECTIONS = {
            {"قسم السيارات", "سيارة", "سيارات", "تويوتا", "هونداي", "نيسان", "كامري", "لاندكروزر", "شفروليه", "فورد", "كيا", "لكزس",
                    "جيب", "هايلكس", "يوكن", "تاهو", "مرسيدس", "بي ام", "اكسنت", "النترا", "سوناتا", "ممشى", "موديل 20", "قير", "ماكينه"},
            {"قسم العقار", "عقار", "عقارات", "أرض", "ارض", "شقة", "شقه", "فيلا", "فله", "عمارة", "عماره", "استراحة", "استراحه", "دور", "مخطط", "صك"},
            {"قسم الجوالات", "جوال", "جوالات", "ايفون", "آيفون", "iphone", "سامسونج", "جالكسي", "galaxy", "هواوي", "شاومي", "ريدمي"},
            {"قسم الأثاث", "أثاث", "اثاث", "كنب", "كنبه", "غرفة نوم", "غرفه نوم", "دولاب", "سرير", "طاولة", "طاوله", "مجلس", "كراسي"},
            {"قسم الأجهزة", "أجهزة", "اجهزه", "لابتوب", "لاب توب", "كمبيوتر", "شاشة", "شاشه", "بلايستيشن", "سوني", "ثلاجة", "ثلاجه", "غسالة", "غساله", "مكيف"},
            {"قسم الحيوانات", "حيوانات", "مواشي", "غنم", "حاشي", "ناقة", "ناقه", "قطط", "قطه", "طيور", "خيل", "حمام", "تيس"},
            {"قسم العطور", "عطور", "عطر", "عود", "دهن عود", "بخور", "مسك", "دهن"},
    };

    /** The section the words point to most, or null when nothing (or a tie) points anywhere. */
    static String section(String n) {
        String best = null; int bestHits = 0; boolean tie = false;
        for (String[] s : SECTIONS) {
            int hits = 0;
            if (n.contains(norm(s[0]).replace("قسم ", ""))) hits += 2;
            for (int i = 1; i < s.length; i++) if (hasWord(n, norm(s[i]))) hits++;
            if (hits > bestHits) { best = s[0]; bestHits = hits; tie = false; }
            else if (hits == bestHits && hits > 0) tie = true;
        }
        return tie ? null : best;
    }

    // ------------------------------------------------------------------ text helpers

    /** Arabic spelled one way: no tashkeel or tatweel, أإآ→ا, ة→ه, ى→ي, Arabic-Indic digits → 0-9, lower case. */
    static String norm(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= 'ً' && ch <= 'ْ' || ch == 'ـ') continue;
            if (ch == 'أ' || ch == 'إ' || ch == 'آ') ch = 'ا';
            else if (ch == 'ة') ch = 'ه';
            else if (ch == 'ى') ch = 'ي';
            else if (ch >= '٠' && ch <= '٩') ch = (char) ('0' + (ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') ch = (char) ('0' + (ch - '۰'));
            b.append(ch);
        }
        return b.toString().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /** The words that say what it is (3+ letters, not «للبيع», «نظيف», …), with a leading «ال» kept off. */
    static Set<String> words(String s) {
        Set<String> stop = new HashSet<>();
        for (String w : STOP) stop.add(norm(w));
        Set<String> out = new HashSet<>();
        for (String w : norm(s).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() < 3 || stop.contains(w)) continue;
            if (w.matches("\\d+")) continue;
            String bare = w.startsWith("ال") && w.length() > 4 ? w.substring(2) : w;
            if (stop.contains(bare)) continue;
            out.add(bare);
        }
        return out;
    }

    private static boolean hasWord(String n, String w) {
        if (w.contains(" ")) return n.contains(w);
        return Pattern.compile("(^|[^\\p{L}])(ال)?" + Pattern.quote(w) + "($|[^\\p{L}])").matcher(n).find();
    }

    /** The prices written in the text: a number after «السعر» or before «ريال». */
    static List<String> pricesIn(String body) {
        List<String> out = new ArrayList<>();
        String n = norm(body).replace(",", "").replace("٬", "");
        Matcher m = Pattern.compile("السعر\\s*[:：]?\\s*(\\d+(?:\\.\\d+)?)").matcher(n);
        while (m.find()) out.add(m.group(1));
        m = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:ريال|رس|ر\\.س|sar)").matcher(n);
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }

    static String digits(String s) {
        return norm(s).replace(",", "").replaceAll("[^0-9.]", "");
    }

    private static double num(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return -1; }
    }

    /** How alike two titles are: shared words over all words (0..1). */
    static double similar(String a, String b) {
        Set<String> x = words(a), y = words(b);
        if (x.isEmpty() || y.isEmpty()) return a.equals(b) ? 1 : 0;
        int same = 0;
        for (String w : x) if (y.contains(w)) same++;
        return same / (double) (x.size() + y.size() - same);
    }
}
