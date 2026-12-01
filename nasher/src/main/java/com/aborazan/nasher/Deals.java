package com.aborazan.nasher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading the offers with fixed rules (no AI): each price against the middle price of all of them,
 * laptop specs against the price, too-cheap-to-be-true, the best three with a reason —
 * and the WhatsApp message / the full text for Claude.
 */
final class Deals {
    private Deals() {}

    // ------------------------------------------------------------------ specs (laptops; any item still gets its lines)

    static final class Specs {
        String cpu = ""; int gen; int ram; int ssd; String screen = "";
        double score; // 0 = no specs found

        String line() {
            List<String> p = new ArrayList<>();
            if (!cpu.isEmpty()) p.add(cpu + (gen > 0 ? " جيل " + gen : ""));
            if (ram > 0) p.add("رام " + ram);
            if (ssd > 0) p.add(ssd >= 1000 ? "SSD " + (ssd / 1000) + "TB" : "SSD " + ssd);
            if (!screen.isEmpty()) p.add("شاشة " + screen);
            return String.join(" · ", p);
        }
    }

    static String digits(String s) {
        StringBuilder o = new StringBuilder();
        for (char ch : (s == null ? "" : s).toCharArray()) {
            if (ch >= '٠' && ch <= '٩') o.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') o.append((char) ('0' + ch - '۰'));
            else o.append(ch);
        }
        return o.toString();
    }

    private static Matcher m(String re, String t) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE).matcher(t); }

    static Specs specs(JSONObject o) {
        String t = digits(o.optString("title") + "\n" + o.optString("desc") + "\n" + join(o.optJSONArray("details")));
        Specs s = new Specs();
        double tier = 0;
        Matcher x;
        if ((x = m("\\b(?:core\\s*)?i\\s?([3579])(?:\\s*[-–]?\\s*(\\d{4,5}))?", t)).find()) {
            s.cpu = "i" + x.group(1);
            tier = (Integer.parseInt(x.group(1)) - 1) / 2.0; // i3 1 · i5 2 · i7 3 · i9 4
            if (x.group(2) != null) {
                String n = x.group(2);
                s.gen = n.length() == 5 ? Integer.parseInt(n.substring(0, 2)) : Integer.parseInt(n.substring(0, 1));
            }
        } else if ((x = m("ryzen\\s*([3579])|رايزن\\s*([3579])", t)).find()) {
            String g = x.group(1) != null ? x.group(1) : x.group(2);
            s.cpu = "Ryzen " + g;
            tier = (Integer.parseInt(g) - 1) / 2.0;
        } else if ((x = m("\\bm\\s?([1-4])\\b(?:\\s*(pro|max))?", t)).find()) {
            s.cpu = "Apple M" + x.group(1) + (x.group(2) == null ? "" : " " + x.group(2));
            tier = 2.5 + 0.5 * Integer.parseInt(x.group(1)) + (x.group(2) == null ? 0 : 0.5);
        }
        if (s.gen == 0 && (x = m("(?:الجيل|جيل|gen(?:eration)?)\\s*(?:ال)?\\s*(\\d{1,2})", t)).find()) s.gen = Integer.parseInt(x.group(1));
        if (s.gen == 0 && (x = m("(?:الجيل|جيل)\\s*(?:ال)?(سادس|سابع|ثامن|تاسع|عاشر)", t)).find()) {
            String w = x.group(1);
            s.gen = w.contains("سادس") ? 6 : w.contains("سابع") ? 7 : w.contains("ثامن") ? 8 : w.contains("تاسع") ? 9 : 10;
        }
        if ((x = m("(?:رام|ram|ذاكرة|ميموري)\\s*[:：]?\\s*(\\d{1,2})|(\\d{1,2})\\s*(?:gb|g|جيجا|جيقا|قيقا|جيجابايت)?\\s*(?:رام|ram|ddr)", t)).find())
            s.ram = Integer.parseInt(x.group(1) != null ? x.group(1) : x.group(2));
        if ((x = m("(\\d)\\s*(?:tb|تيرا)", t)).find()) s.ssd = Integer.parseInt(x.group(1)) * 1000;
        else if ((x = m("(?:ssd|اس اس دي|هارد|تخزين|nvme)\\s*[:：]?\\s*(\\d{3,4})|(\\d{3,4})\\s*(?:gb|g|جيجا|جيقا|قيقا)?\\s*(?:ssd|اس اس دي|nvme|هارد)", t)).find())
            s.ssd = Integer.parseInt(x.group(1) != null ? x.group(1) : x.group(2));
        if ((x = m("(1[0-8](?:\\.\\d)?)\\s*(?:انش|إنش|بوصة|بوصه|inch|\")", t)).find()) s.screen = x.group(1);
        if (s.ram > 128) s.ram = 0;
        boolean any = tier > 0 || s.ram > 0 || s.ssd > 0;
        if (any) {
            double genBonus = s.gen > 0 ? Math.max(-0.6, Math.min(1.6, (s.gen - 8) * 0.2)) : 0;
            s.score = tier + genBonus + s.ram / 8.0 + s.ssd / 512.0;
        }
        return s;
    }

    private static String join(JSONArray a) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; a != null && i < a.length(); i++) b.append(a.optString(i)).append('\n');
        return b.toString();
    }

    // ------------------------------------------------------------------ judging the offers

    static final class Deal {
        JSONObject o; long price; Specs specs; String badge = ""; String reason = ""; double rank; boolean suspicious;
    }

    static final class Report {
        List<Deal> deals = new ArrayList<>(); // cheapest first
        List<Deal> top = new ArrayList<>();
        long median, min, max;
    }

    static Report judge(List<JSONObject> rows) {
        Report r = new Report();
        List<Long> ps = new ArrayList<>();
        for (JSONObject o : rows) { long p = Buy.price(o); if (p > 0) ps.add(p); }
        ps.sort(Long::compare);
        if (!ps.isEmpty()) {
            r.min = ps.get(0); r.max = ps.get(ps.size() - 1);
            r.median = ps.size() % 2 == 1 ? ps.get(ps.size() / 2) : (ps.get(ps.size() / 2 - 1) + ps.get(ps.size() / 2)) / 2;
        }
        List<Double> values = new ArrayList<>();
        for (JSONObject o : rows) {
            Deal d = new Deal();
            d.o = o; d.price = Buy.price(o); d.specs = specs(o);
            if (d.price > 0 && d.specs.score > 0) values.add(d.specs.score / d.price);
            r.deals.add(d);
        }
        values.sort(Double::compare);
        double midValue = values.isEmpty() ? 0 : values.get(values.size() / 2);
        for (Deal d : r.deals) {
            if (d.price <= 0 || r.median <= 0) continue;
            double vsMid = (double) d.price / r.median;
            double value = d.specs.score > 0 && midValue > 0 ? (d.specs.score / d.price) / midValue : 1;
            if (ps.size() >= 4 && vsMid < 0.5) {
                d.suspicious = true;
                d.badge = "⚠️ رخيص بشكل مريب";
                d.reason = "أقل من نص المتوسط — غالبًا نصب أو فيه عيب، لا تحوّل قبل المعاينة";
            } else if (vsMid <= 0.8) {
                d.badge = String.format(Locale.US, "💎 أرخص من المتوسط بـ%d٪", Math.round((1 - vsMid) * 100));
            } else if (value >= 1.25) {
                d.badge = "👍 مواصفاته أعلى من سعره";
            }
            d.rank = d.suspicious ? -1 : (1 / vsMid) * Math.sqrt(value);
            if (!d.suspicious) {
                List<String> why = new ArrayList<>();
                String sl = d.specs.line();
                if (!sl.isEmpty()) why.add(sl);
                why.add(String.format(Locale.US, "بـ%,d", d.price));
                if (vsMid <= 0.9) why.add(String.format(Locale.US, "أرخص من المتوسط بـ%d٪", Math.round((1 - vsMid) * 100)));
                else if (value >= 1.15) why.add("مواصفات أعلى من سعره");
                d.reason = String.join("، ", why);
            }
        }
        r.deals.sort((a, b) -> {
            if (a.price <= 0 && b.price <= 0) return 0;
            if (a.price <= 0) return 1;
            if (b.price <= 0) return -1;
            return Long.compare(a.price, b.price);
        });
        List<Deal> best = new ArrayList<>();
        for (Deal d : r.deals) if (d.price > 0 && !d.suspicious) best.add(d);
        best.sort((a, b) -> Double.compare(b.rank, a.rank));
        r.top = best.subList(0, Math.min(3, best.size()));
        return r;
    }

    // ------------------------------------------------------------------ 💬 the WhatsApp message

    private static final String[] NUM = {"1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣", "9️⃣", "🔟"};

    static String whatsapp(String query, Report r, int limit) {
        StringBuilder b = new StringBuilder();
        b.append("🛒 *").append(query).append("* — حراج\n");
        int priced = 0;
        for (Deal d : r.deals) if (d.price > 0) priced++;
        b.append("📊 ").append(r.deals.size()).append(" عرض");
        if (priced > 0) b.append(String.format(Locale.US, " · من %,d إلى %,d ريال · المتوسط %,d", r.min, r.max, r.median));
        b.append('\n');
        if (!r.top.isEmpty()) {
            b.append("\n⭐ *أحسن العروض*\n");
            for (int i = 0; i < r.top.size(); i++) {
                Deal d = r.top.get(i);
                b.append(i == 0 ? "🥇 " : i == 1 ? "🥈 " : "🥉 ").append(title(d)).append("\n   ").append(d.reason).append('\n');
            }
        }
        b.append("━━━━━━━━━━━━\n");
        int n = 0;
        for (Deal d : r.deals) {
            if (n >= limit) break;
            b.append(n < NUM.length ? NUM[n] : (n + 1) + ")").append(" *").append(title(d)).append("*\n");
            String pt = d.o.optString("priceText");
            b.append("💰 *").append(d.price > 0 ? String.format(Locale.US, "%,d ريال", d.price) : "السعر غير مكتوب").append('*');
            if (!pt.isEmpty() && !pt.equals(String.valueOf(d.price))) b.append(" (").append(pt).append(')');
            if (!d.o.optString("city").isEmpty()) b.append(" · 📍 ").append(d.o.optString("city"));
            b.append('\n');
            if (!d.badge.isEmpty()) b.append(d.badge).append('\n');
            String sl = d.specs.line();
            if (!sl.isEmpty()) b.append("⚙️ ").append(sl).append('\n');
            String note = firstNote(d);
            if (!note.isEmpty()) b.append("📝 ").append(note).append('\n');
            JSONArray ph = d.o.optJSONArray("phones");
            String who = d.o.optString("seller").trim();
            if (ph != null && ph.length() > 0) b.append("📞 ").append(ph.optString(0)).append(who.isEmpty() ? "" : " — 👤 " + who).append('\n');
            else if (!who.isEmpty()) b.append("👤 ").append(who).append('\n');
            b.append("🔗 ").append(d.o.optString("url")).append('\n');
            b.append("━━━━━━━━━━━━\n");
            n++;
        }
        if (r.deals.size() > n) b.append("… و").append(r.deals.size() - n).append(" عروض ثانية\n");
        return b.toString().trim();
    }

    private static String title(Deal d) {
        String t = d.o.optString("title").replace(" | موقع حراج", "").trim();
        return t.length() > 60 ? t.substring(0, 60) + "…" : t;
    }

    /** One line from the seller about the condition (not the specs, not the price). */
    private static String firstNote(Deal d) {
        JSONArray a = d.o.optJSONArray("details");
        String t = d.o.optString("title");
        for (int i = 0; a != null && i < a.length(); i++) {
            String x = a.optString(i).trim();
            if (x.isEmpty() || x.equals(t) || x.length() < 6) continue;
            if (m("ريال|السعر|سعر|^بـ?\\s*\\d", digits(x)).find()) continue;
            if (!d.specs.line().isEmpty() && m("\\bi[3579]\\b|رام|ram|ssd|جيل", x).find()) continue;
            return x.length() > 90 ? x.substring(0, 90) + "…" : x;
        }
        return "";
    }

    // ------------------------------------------------------------------ 📤 everything, for Claude

    static String forClaude(String query, Report r) {
        StringBuilder b = new StringBuilder();
        b.append("هذي عروض «").append(query).append("» من حراج جمعها تطبيق ناشر (").append(r.deals.size()).append(" عرض).\n")
                .append("ادرسها: أي العروض تستاهل وليش، وقارن المواصفات بالأسعار، ونبّهني على أي شيء مريب، وبعدها رتّب لي رسالة واتساب حلوة.\n\n");
        int i = 1;
        for (Deal d : r.deals) {
            b.append("### ").append(i++).append(") ").append(d.o.optString("title")).append('\n');
            b.append("السعر: ").append(d.price > 0 ? d.price + " ريال" : "غير مكتوب");
            if (!d.o.optString("priceText").isEmpty()) b.append(" — «").append(d.o.optString("priceText")).append("»");
            b.append('\n');
            if (!d.o.optString("city").isEmpty()) b.append("المدينة: ").append(d.o.optString("city")).append('\n');
            if (!d.o.optString("seller").isEmpty()) b.append("البايع: ").append(d.o.optString("seller")).append('\n');
            if (!d.o.optString("time").isEmpty()) b.append("نُشر: ").append(d.o.optString("time")).append('\n');
            JSONArray ph = d.o.optJSONArray("phones");
            if (ph != null && ph.length() > 0) b.append("الجوال: ").append(ph.optString(0)).append('\n');
            if (!d.specs.line().isEmpty()) b.append("مواصفات (قراءة ناشر): ").append(d.specs.line()).append('\n');
            if (!d.badge.isEmpty()) b.append("تقييم ناشر: ").append(d.badge).append('\n');
            String desc = d.o.optString("desc");
            if (!desc.isEmpty()) b.append("الوصف:\n").append(desc).append('\n');
            b.append("الرابط: ").append(d.o.optString("url")).append("\n\n");
        }
        return b.toString().trim();
    }
}
