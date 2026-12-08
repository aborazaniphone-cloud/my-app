package com.aborazan.salla;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 🧰 results written the way they go on WhatsApp: *bold* headers, one «•» line an order. */
final class Fmt {
    private Fmt() {}

    static String today() {
        SimpleDateFormat f = new SimpleDateFormat("d MMMM yyyy", new Locale("ar"));
        f.setTimeZone(License.KSA);
        return "🗓️ " + f.format(new Date());
    }

    /** one list row («no | منذ … - #no NAME AMOUNT توصيل STATUS») → {no, name, amount, status, age} */
    private static final Pattern ROW = Pattern.compile("^(?:🏷 ?)?(?:\\+\\d+ ?)?(منذ [^-]+?) - #(\\d+)\\s*(.+?)\\s*([\\d,]+\\.\\d{2}|عند الاستلام)\\s*(?:توصيل|استلام من الفرع|لا يتطلب شحن)?\\s*(.*)$");

    static String[] row(String line) {
        int bar = line.indexOf(" | ");
        String no = bar > 0 ? line.substring(0, bar).trim() : "";
        String rest = bar > 0 ? line.substring(bar + 3).trim() : line.trim();
        Matcher m = ROW.matcher(rest);
        if (m.find()) return new String[]{m.group(2), m.group(3).trim(), m.group(4), m.group(5).trim(), m.group(1).trim()};
        return new String[]{no, "", "", rest, ""};
    }

    static String list(String store, String what, String filter, List<String> rows) {
        Map<String, List<String[]>> by = new LinkedHashMap<>();
        for (String l : rows) {
            String[] r = row(l);
            String k = r[3].isEmpty() ? "بدون حالة" : r[3];
            List<String[]> g = by.get(k);
            if (g == null) by.put(k, g = new ArrayList<>());
            g.add(r);
        }
        StringBuilder t = new StringBuilder("📋 *").append(what);
        if (!filter.isEmpty()) t.append(" — ").append(filter.replace("شركة الشحن: ", ""));
        t.append(" — ").append(store).append("*\n").append(today()).append("\n");
        for (Map.Entry<String, List<String[]>> e : by.entrySet()) {
            t.append("\n").append(icon(e.getKey())).append(" *").append(e.getKey()).append(" (").append(e.getValue().size()).append(")*");
            for (String[] r : e.getValue()) {
                t.append("\n• #").append(r[0]);
                if (!r[1].isEmpty()) t.append(" — ").append(r[1]);
                if (!r[2].isEmpty()) t.append(" — ").append(r[2]);
                if (!r[4].isEmpty()) t.append(" (").append(r[4].replace("منذ ", "")).append(")");
            }
            t.append("\n");
        }
        if (rows.isEmpty()) t.append("\nما فيه طلبات\n");
        return t.toString().trim();
    }

    static String icon(String status) {
        if (status.contains("تم التوصيل")) return "✅";
        if (status.contains("جاري التوصيل") || status.contains("تم الشحن")) return "🚚";
        if (status.contains("بإنتظار الدفع")) return "💳";
        if (status.contains("بإنتظار المراجعة")) return "👀";
        if (status.contains("ملغي") || status.contains("مسترجع")) return "🔙";
        return "📦";
    }

    /** tracking results {no, cat, line, courier, trk}, grouped */
    static String track(String store, List<String[]> res, Map<String, String> names) {
        java.util.LinkedHashSet<String> crs = new java.util.LinkedHashSet<>();
        for (String[] r : res) crs.add(r[3].isEmpty() ? "شركة غير معروفة" : r[3]);
        if (crs.size() <= 1) return trackOne(store, res, names, null);
        StringBuilder t = new StringBuilder("📦 *تتبع الشحنات — ").append(res.size()).append(" طلب — ").append(store).append("*\n").append(today()).append("\n");
        for (String cr : crs) {
            List<String[]> part = new ArrayList<>();
            for (String[] r : res) if ((r[3].isEmpty() ? "شركة غير معروفة" : r[3]).equals(cr)) part.add(r);
            t.append("\n━━━━━━━━━━\n🚚 *").append(cr).append(" (").append(part.size()).append(")*\n");
            t.append(trackOne(null, part, names, cr)).append("\n");
        }
        return t.toString().trim();
    }

    private static String trackOne(String store, List<String[]> res, Map<String, String> names, String courier) {
        String[][] groups = {{"ret", "🔙 *راجعة للمرسل*"}, {"cus", "🛃 *في الجمارك / موقوفة*"}, {"trn", "🚚 *في الطريق*"}, {"del", "✅ *وصلت*"},
                {"nf", "❓ *الرقم ما طلع عند الشركة*"}, {"block", "❓ *الشركة حجبت القراءة*"}, {"x", "❓ *ما انقرأ*"}};
        StringBuilder t = new StringBuilder();
        if (store != null) t.append("📦 *تتبع الشحنات — ").append(res.size()).append(" طلب — ").append(store).append("*\n").append(today()).append("\n");
        for (String[] g : groups) {
            StringBuilder b = new StringBuilder(); int n = 0;
            for (String[] r : res) if (r[1].equals(g[0])) {
                n++;
                b.append("\n• #").append(r[0]);
                if (!r[4].isEmpty() && !r[4].equals(r[0])) b.append(" — ").append(r[4]);
                String nm = names == null ? null : names.get(r[0]);
                if (nm != null && !nm.isEmpty()) b.append(" — ").append(nm);
                if (!r[2].isEmpty()) b.append("\n  ").append(r[2]);
            }
            if (n > 0) t.append("\n").append(g[1].replace("*‏", "")).append(" (").append(n).append(")").append(b).append("\n");
        }
        return t.toString().trim();
    }
}
