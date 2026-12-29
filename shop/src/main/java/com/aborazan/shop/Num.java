package com.aborazan.shop;

import java.util.HashMap;

/** Phone-number helpers: one canonical form per number, country, carrier, "special number" score. */
final class Num {
    private Num() {}

    static final class Country {
        final String code, name, flag;
        Country(String code, String name, String flag) { this.code = code; this.name = name; this.flag = flag; }
    }

    private static final Country[] LIST = {
            new Country("966", "السعودية", "🇸🇦"), new Country("971", "الإمارات", "🇦🇪"),
            new Country("965", "الكويت", "🇰🇼"), new Country("974", "قطر", "🇶🇦"),
            new Country("973", "البحرين", "🇧🇭"), new Country("968", "عُمان", "🇴🇲"),
            new Country("967", "اليمن", "🇾🇪"), new Country("962", "الأردن", "🇯🇴"),
            new Country("963", "سوريا", "🇸🇾"), new Country("961", "لبنان", "🇱🇧"),
            new Country("964", "العراق", "🇮🇶"), new Country("970", "فلسطين", "🇵🇸"),
            new Country("20", "مصر", "🇪🇬"), new Country("249", "السودان", "🇸🇩"),
            new Country("212", "المغرب", "🇲🇦"), new Country("213", "الجزائر", "🇩🇿"),
            new Country("216", "تونس", "🇹🇳"), new Country("218", "ليبيا", "🇱🇾"),
            new Country("252", "الصومال", "🇸🇴"), new Country("253", "جيبوتي", "🇩🇯"),
            new Country("251", "إثيوبيا", "🇪🇹"), new Country("254", "كينيا", "🇰🇪"),
            new Country("234", "نيجيريا", "🇳🇬"), new Country("27", "جنوب أفريقيا", "🇿🇦"),
            new Country("62", "إندونيسيا", "🇮🇩"), new Country("60", "ماليزيا", "🇲🇾"),
            new Country("65", "سنغافورة", "🇸🇬"), new Country("66", "تايلند", "🇹🇭"),
            new Country("84", "فيتنام", "🇻🇳"), new Country("855", "كمبوديا", "🇰🇭"),
            new Country("856", "لاوس", "🇱🇦"), new Country("95", "ميانمار", "🇲🇲"),
            new Country("63", "الفلبين", "🇵🇭"), new Country("673", "بروناي", "🇧🇳"),
            new Country("675", "بابوا غينيا الجديدة", "🇵🇬"), new Country("670", "تيمور الشرقية", "🇹🇱"),
            new Country("91", "الهند", "🇮🇳"), new Country("92", "باكستان", "🇵🇰"),
            new Country("880", "بنغلاديش", "🇧🇩"), new Country("94", "سريلانكا", "🇱🇰"),
            new Country("977", "نيبال", "🇳🇵"), new Country("93", "أفغانستان", "🇦🇫"),
            new Country("98", "إيران", "🇮🇷"), new Country("90", "تركيا", "🇹🇷"),
            new Country("86", "الصين", "🇨🇳"), new Country("852", "هونغ كونغ", "🇭🇰"),
            new Country("886", "تايوان", "🇹🇼"), new Country("81", "اليابان", "🇯🇵"),
            new Country("82", "كوريا", "🇰🇷"), new Country("61", "أستراليا", "🇦🇺"),
            new Country("44", "بريطانيا", "🇬🇧"), new Country("33", "فرنسا", "🇫🇷"),
            new Country("49", "ألمانيا", "🇩🇪"), new Country("39", "إيطاليا", "🇮🇹"),
            new Country("34", "إسبانيا", "🇪🇸"), new Country("31", "هولندا", "🇳🇱"),
            new Country("41", "سويسرا", "🇨🇭"), new Country("7", "روسيا", "🇷🇺"),
            new Country("1", "أمريكا وكندا", "🇺🇸"),
    };
    private static final HashMap<String, Country> BY_CODE = new HashMap<>();
    static { for (Country c : LIST) BY_CODE.put(c.code, c); }

    /** Digits only, international form without "+" (e.g. 966501234567). Short/service numbers stay as dialed. */
    static String canon(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        boolean plus = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
            else if (c >= '٠' && c <= '٩') sb.append((char) ('0' + (c - '٠')));
            else if (c >= '۰' && c <= '۹') sb.append((char) ('0' + (c - '۰')));
            else if (c == '+' && sb.length() == 0) plus = true;
        }
        String d = sb.toString();
        if (plus) return d;
        if (d.startsWith("00")) return d.substring(2);
        if ((d.startsWith("05") || d.startsWith("01")) && d.length() == 10) return "966" + d.substring(1);
        if (d.startsWith("5") && d.length() == 9) return "966" + d;
        if (d.startsWith("08") && d.length() >= 10 && d.length() <= 13) return "62" + d.substring(1); // Indonesian local
        return d;
    }

    /** Saved without "+" or "00" — works at home but can break abroad / on WhatsApp. */
    static boolean isLocalFormat(String raw) {
        if (raw == null) return false;
        String t = raw.replaceAll("[\\s\\-()]", "");
        if (t.startsWith("+") || t.startsWith("00")) return false;
        return canon(raw).length() >= 9;
    }

    static boolean isService(String n) {
        return (n.startsWith("800") && n.length() == 10) || (n.startsWith("920") && n.length() == 9)
                || (n.startsWith("9668") && n.length() == 13) || (n.startsWith("966920") && n.length() == 12);
    }

    static Country country(String n) {
        if (n.length() < 8 || isService(n)) return null;
        for (int len = 3; len >= 1; len--) {
            if (n.length() <= len) continue;
            Country c = BY_CODE.get(n.substring(0, len));
            if (c != null) return c;
        }
        return null;
    }

    static String ksaOperator(String n) {
        switch (n.charAt(4)) {
            case '0': case '3': case '5': return "STC";
            case '4': case '6': return "موبايلي";
            case '8': case '9': return "زين";
            case '7': return "فيرجن / ليبارا";
            case '1': return "سلام وغيرها";
            default: return "أخرى";
        }
    }

    static String ksaRegion(String n) {
        switch (n.charAt(4)) {
            case '1': return "الرياض والوسطى (011)";
            case '2': return "مكة وجدة والطائف (012)";
            case '3': return "الشرقية (013)";
            case '4': return "المدينة وتبوك والشمال (014)";
            case '6': return "القصيم وحائل (016)";
            case '7': return "الجنوب: عسير وجازان ونجران (017)";
            default: return "غيرها";
        }
    }

    static String indoOperator(String n) {
        if (n.length() < 6 || n.charAt(2) != '8') return "أرضي أو غيره";
        String p = n.substring(2, 5);
        switch (p) {
            case "811": case "812": case "813": case "821": case "822": case "823":
            case "851": case "852": case "853": return "Telkomsel";
            case "814": case "815": case "816": case "855": case "856": case "857": case "858": return "Indosat";
            case "817": case "818": case "819": case "859": case "877": case "878": return "XL";
            case "831": case "832": case "833": case "838": return "Axis";
            case "895": case "896": case "897": case "898": case "899": return "Tri (3)";
            default:
                if (p.startsWith("88")) return "Smartfren";
                return "أخرى";
        }
    }

    /** Higher = easier to remember (repeated digits, runs, palindromes, pairs). */
    static int specialScore(String n) {
        if (n.length() < 9 || isService(n)) return 0;
        String s = n.substring(n.length() - 7);
        int distinct = (int) s.chars().distinct().count();
        int run = 1, maxRun = 1, up = 1, down = 1, maxSeq = 1;
        for (int i = 1; i < s.length(); i++) {
            int diff = s.charAt(i) - s.charAt(i - 1);
            run = diff == 0 ? run + 1 : 1;
            up = diff == 1 ? up + 1 : 1;
            down = diff == -1 ? down + 1 : 1;
            maxRun = Math.max(maxRun, run);
            maxSeq = Math.max(maxSeq, Math.max(up, down));
        }
        boolean pal = new StringBuilder(s).reverse().toString().equals(s);
        boolean pairs = s.substring(1, 3).equals(s.substring(3, 5)) && s.substring(3, 5).equals(s.substring(5, 7));
        int score = (7 - distinct) * 2;
        if (maxRun >= 3) score += maxRun * 3;
        if (maxSeq >= 4) score += maxSeq * 2;
        if (pal) score += 6;
        if (pairs) score += 6;
        return score;
    }

    /** Human form: Saudi numbers as 05x xxx xxxx, others +code… */
    static String pretty(String n) {
        if (n.startsWith("966") && n.length() == 12) {
            String l = "0" + n.substring(3);
            return l.substring(0, 3) + " " + l.substring(3, 6) + " " + l.substring(6);
        }
        if (n.length() >= 8 && !isService(n)) return "+" + n;
        return n;
    }

    static String flag(String n) {
        Country c = country(n);
        return c == null ? "" : c.flag;
    }

    /** The country name of an international number («+62 812…» → «إندونيسيا»), "" for Saudi or unknown. */
    static String countryName(String raw) {
        String d = canon(raw).replaceAll("[^0-9]", "");
        if (d.startsWith("00")) d = d.substring(2);
        Country c = country(d);
        return c == null || "966".equals(c.code) ? "" : c.name;
    }

    /** A country name this app writes at the end of a contact. */
    static boolean isCountry(String s) {
        if (s == null) return false;
        for (Country c : LIST) if (c.name.equals(s.trim())) return true;
        return false;
    }

    /** The country name a contact's tail ends with («أبو فهد إندونيسيا» → «إندونيسيا»), "" for none. */
    static String endCountry(String s) {
        if (s == null) return "";
        String t = s.trim(), best = "";
        for (Country c : LIST) if ((t.equals(c.name) || t.endsWith(" " + c.name)) && c.name.length() > best.length()) best = c.name;
        return best;
    }

    /** The tail without its country. */
    static String stripCountry(String s) {
        String k = endCountry(s);
        return k.isEmpty() ? (s == null ? "" : s.trim()) : s.trim().substring(0, s.trim().length() - k.length()).trim();
    }
}
