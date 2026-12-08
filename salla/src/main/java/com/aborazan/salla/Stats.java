package com.aborazan.salla;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** 📊 numbers from the orders list (no order opened): totals, averages, comparisons, what's waiting, customers. */
final class Stats {
    private Stats() {}

    static final String[] KINDS = {"total", "avg", "minmax", "compare", "by_status", "to_ship", "late", "top_customers", "repeat", "stuck"};
    static final String[] KIND_NAMES = {"💰 الإجمالي", "➗ متوسط الطلب", "↕️ أكبر وأصغر طلب", "📈 مقارنة", "🗂 عدد كل حالة", "📦 وش لازم أشحن", "⏰ طلبات متأخرة", "👑 أفضل العملاء", "🔁 عملاء رجعوا", "🚚 شحنات متعطلة"};
    static final String[] PERIODS = {"today", "yesterday", "week", "last_week", "month", "count"};
    static final String[] PERIOD_NAMES = {"اليوم", "أمس", "هالأسبوع (٧ أيام)", "الأسبوع اللي قبله", "هالشهر (٣٠ يوم)", "آخر عدد"};

    static String kindName(String k) { for (int i = 0; i < KINDS.length; i++) if (KINDS[i].equals(k)) return KIND_NAMES[i]; return k; }
    static String periodName(String p, int count) {
        if ("count".equals(p)) return "آخر " + count + " طلب";
        for (int i = 0; i < PERIODS.length; i++) if (PERIODS[i].equals(p)) return PERIOD_NAMES[i];
        return p;
    }

    /** How far back the list must be read (days; -1 = by count only). */
    static int maxAge(String kind, String period) {
        if ("stuck".equals(kind)) return 30;
        if ("compare".equals(kind)) return "today".equals(period) || "yesterday".equals(period) ? 1 : 13;
        switch (period == null ? "" : period) {
            case "today": return 0;
            case "yesterday": return 1;
            case "week": return 6;
            case "last_week": return 13;
            case "month": return 30;
            default: return -1;
        }
    }

    /** Salla's «منذ …» in days (0 = today: minutes/hours). */
    static int ageDays(String s) {
        if (s == null) return 9999;
        s = Order.latinDigits(s);
        Matcher m = Pattern.compile("منذ\\s*(\\d+)?\\s*(ثانية|ثوان|دقيقة|دقيقتين|دقائق|ساعة|ساعتين|ساعات|يومين|يوم|أيام|ايام|أسبوعين|أسبوع|أسابيع|اسبوع|شهرين|شهر|أشهر|اشهر|سنتين|سنة|سنوات|عامين|عام|أعوام|اعوام)").matcher(s);
        if (!m.find()) return 9999;
        int n = m.group(1) == null ? 1 : Integer.parseInt(m.group(1));
        String u = m.group(2);
        if (u.matches("ثانية|ثوان|دقيقة|دقيقتين|دقائق|ساعة|ساعتين|ساعات")) return 0;
        if (u.equals("يومين")) return 2;
        if (u.matches("يوم|أيام|ايام")) return n;
        if (u.equals("أسبوعين")) return 14;
        if (u.matches("أسبوع|أسابيع|اسبوع")) return n * 7;
        if (u.equals("شهرين")) return 60;
        if (u.matches("شهر|أشهر|اشهر")) return n * 30;
        if (u.matches("سنتين|عامين")) return 730;
        return n * 365;
    }

    static final class Row {
        String no, name, status, raw; double amt; int age; boolean label;
    }

    static List<Row> rows(List<String> lines) {
        List<Row> out = new ArrayList<>();
        for (String l : lines) {
            String[] f = Fmt.row(l);
            if (f[0].isEmpty()) continue;
            Row r = new Row();
            r.no = f[0]; r.name = f[1].trim(); r.status = f[3].trim(); r.raw = l;
            try { r.amt = Double.parseDouble(f[2].replace(",", "")); } catch (Exception e) { r.amt = -1; }
            r.age = ageDays(f[4].isEmpty() ? l : f[4]);
            r.label = l.contains("🏷");
            out.add(r);
        }
        return out;
    }

    private static boolean in(Row r, String period) {
        switch (period == null ? "" : period) {
            case "today": return r.age == 0;
            case "yesterday": return r.age == 1;
            case "week": return r.age <= 6;
            case "last_week": return r.age >= 7 && r.age <= 13;
            case "month": return r.age <= 30;
            default: return true;
        }
    }
    private static boolean dead(Row r) { return r.status.contains("ملغي") || r.status.contains("مسترجع"); }
    private static String money(double v) { return String.format(Locale.US, "%,.2f", v).replace(".00", ""); }

    /** The answer, laid out for WhatsApp. */
    static String make(String store, JSONObject spec, List<String> lines) {
        String kind = spec.optString("kind", "total"), period = spec.optString("period", "count");
        int count = spec.optInt("count", 100);
        List<Row> all = rows(lines), rs = new ArrayList<>();
        for (Row r : all) if (in(r, period)) rs.add(r);
        StringBuilder t = new StringBuilder("📊 *").append(kindName(kind)).append(" — ").append(periodName(period, count)).append(" — ").append(store).append("*\n");
        List<Row> live = new ArrayList<>();
        for (Row r : rs) if (!dead(r)) live.add(r);
        switch (kind) {
            case "total": {
                double sum = 0; int cod = 0, n = 0;
                for (Row r : live) { if (r.amt >= 0) { sum += r.amt; n++; } else cod++; }
                t.append("\n💰 *").append(money(sum)).append(" ريال*\n🧾 ").append(n).append(" طلب");
                if (cod > 0) t.append("\n💵 و").append(cod).append(" طلب «عند الاستلام» بدون مبلغ (ما انحسبت)");
                break;
            }
            case "avg": {
                double sum = 0; int n = 0;
                for (Row r : live) if (r.amt >= 0) { sum += r.amt; n++; }
                t.append("\n➗ متوسط الطلب: *").append(n == 0 ? "0" : money(sum / n)).append(" ريال*\n🧾 من ").append(n).append(" طلب — الإجمالي ").append(money(sum));
                break;
            }
            case "minmax": {
                Row mx = null, mn = null;
                for (Row r : live) if (r.amt >= 0) { if (mx == null || r.amt > mx.amt) mx = r; if (mn == null || r.amt < mn.amt) mn = r; }
                if (mx == null) { t.append("\nما فيه طلبات بمبلغ"); break; }
                t.append("\n⬆️ أكبر طلب: *").append(money(mx.amt)).append("* — #").append(mx.no).append(" ").append(mx.name);
                t.append("\n⬇️ أصغر طلب: *").append(money(mn.amt)).append("* — #").append(mn.no).append(" ").append(mn.name);
                break;
            }
            case "compare": {
                boolean days = "today".equals(period) || "yesterday".equals(period);
                String a = days ? "today" : "week", b = days ? "yesterday" : "last_week";
                double sa = 0, sb = 0; int na = 0, nb = 0;
                for (Row r : all) { if (dead(r) || r.amt < 0) continue; if (in(r, a)) { sa += r.amt; na++; } else if (in(r, b)) { sb += r.amt; nb++; } }
                t.setLength(0);
                t.append("📈 *مقارنة — ").append(days ? "اليوم وأمس" : "هالأسبوع واللي قبله").append(" — ").append(store).append("*\n");
                t.append("\n• ").append(days ? "اليوم" : "هالأسبوع").append(": *").append(money(sa)).append("* — ").append(na).append(" طلب");
                t.append("\n• ").append(days ? "أمس" : "اللي قبله").append(": *").append(money(sb)).append("* — ").append(nb).append(" طلب");
                if (sb > 0) { double d = (sa - sb) * 100 / sb; t.append("\n").append(d >= 0 ? "📈 زيادة " : "📉 نقص ").append(Math.round(Math.abs(d))).append("٪"); }
                if (days) t.append("\n(اليوم لين الحين)");
                break;
            }
            case "by_status": {
                Map<String, double[]> by = new LinkedHashMap<>();
                for (Row r : rs) { String k = r.status.isEmpty() ? "بدون حالة" : r.status; double[] v = by.get(k); if (v == null) by.put(k, v = new double[2]); v[0]++; if (r.amt > 0) v[1] += r.amt; }
                for (Map.Entry<String, double[]> e : by.entrySet()) t.append("\n").append(Fmt.icon(e.getKey())).append(" ").append(e.getKey()).append(": *").append((int) e.getValue()[0]).append("* — ").append(money(e.getValue()[1])).append(" ريال");
                t.append("\n\n🧾 المجموع ").append(rs.size()).append(" طلب");
                break;
            }
            case "to_ship": {
                int n = 0;
                for (Row r : rs) if (r.status.contains("قيد التنفيذ") && !r.label) { n++; t.append("\n• #").append(r.no).append(" — ").append(r.name).append(r.amt >= 0 ? " — " + money(r.amt) : "").append(" — ").append(ago(r.age)); }
                t.append(n == 0 ? "\n✅ ما فيه طلبات تنتظر الشحن" : "\n\n📦 ").append(n == 0 ? "" : n + " طلب «قيد التنفيذ» بدون بوليصة");
                break;
            }
            case "late": {
                int n = 0;
                for (Row r : rs) if ((r.status.contains("قيد التنفيذ") || r.status.contains("المراجعة")) && r.age >= 2) { n++; t.append("\n• #").append(r.no).append(" — ").append(r.name).append(" — ").append(r.status).append(" — ").append(ago(r.age)); }
                t.append(n == 0 ? "\n✅ ما فيه طلبات متأخرة (يومين وأكثر)" : "\n\n⏰ " + n + " طلب لها يومين وأكثر وما تحركت");
                break;
            }
            case "top_customers": case "repeat": {
                Map<String, double[]> by = new LinkedHashMap<>();
                for (Row r : live) { if (r.name.isEmpty()) continue; double[] v = by.get(r.name); if (v == null) by.put(r.name, v = new double[2]); v[0]++; if (r.amt > 0) v[1] += r.amt; }
                List<Map.Entry<String, double[]>> l = new ArrayList<>(by.entrySet());
                boolean rep = "repeat".equals(kind);
                if (rep) l.removeIf(e -> e.getValue()[0] < 2);
                l.sort((x, y) -> rep ? Double.compare(y.getValue()[0], x.getValue()[0]) : Double.compare(y.getValue()[1], x.getValue()[1]));
                int k = 0;
                for (Map.Entry<String, double[]> e : l) { if (!rep && k >= 5) break; k++; t.append("\n").append(rep ? "🔁" : k == 1 ? "🥇" : k == 2 ? "🥈" : k == 3 ? "🥉" : "•").append(" ").append(e.getKey()).append(" — ").append((int) e.getValue()[0]).append(" طلب — ").append(money(e.getValue()[1])).append(" ريال"); }
                if (k == 0) t.append(rep ? "\nما فيه عميل طلب أكثر من مرة" : "\nما فيه طلبات");
                break;
            }
            default: t.append("\nما أعرف هالحساب");
        }
        if (!"compare".equals(kind)) t.append("\n\n(من ").append(rs.size()).append(" طلب").append(lines.size() > rs.size() ? " — قريت " + lines.size() : "").append(")");
        if (!"by_status".equals(kind) && !"late".equals(kind) && !"to_ship".equals(kind)) {
            int dead = 0; for (Row r : rs) if (dead(r)) dead++;
            if (dead > 0) t.append("\n(الملغي والمسترجع ما انحسب: ").append(dead).append(")");
        }
        return t.toString();
    }

    private static String ago(int d) { return d == 0 ? "اليوم" : d == 1 ? "أمس" : "قبل " + d + " أيام"; }
}
