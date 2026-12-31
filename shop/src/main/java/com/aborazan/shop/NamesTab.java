package com.aborazan.shop;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentProviderOperation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.aborazan.shop.Ui.*;

/**
 * «الأسماء»: the contacts this app saved, group by group (named «<group> <n> <name> <country>»): how many, which need
 * tidying (a name of only lines or «ـ», one name shared by many, a missing country, the same number twice), and per
 * group: see them, rename the group, tidy, or delete them all. Nothing in the phone changes before the owner says so.
 */
final class NamesTab {
    private NamesTab() {}

    /** One saved contact. */
    static final class Row {
        long raw;          // RawContacts._ID
        long nameId;       // its StructuredName row
        String name = "", num = "", group = "", rest = "";
        int n;
        String fixed;      // the tidy name, or null when it is fine
        boolean dup;       // the same number saved again under this group: to remove
    }

    /** A member's own «~ name» as it may go into a contact: no «ـ», and nothing when it has no letter or digit. */
    static String cleanOwn(String own) {
        if (own == null) return "";
        String t = own.replace("\u0640", "").replaceAll("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "")
                .replaceAll("\\s+", " ").trim();
        return t.matches(".*[\\p{L}\\p{N}].*") ? t : "";
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    /** The groups this app has saved members for (as their names go in contacts). */
    static ArrayList<String> groups(Context c) {
        ArrayList<String> g = new ArrayList<>();
        for (String k : Data.prefs(c).getAll().keySet()) if (k.startsWith("cn:")) g.add(k.substring(3));
        // longest first, so «السوق الحرة للعود vip» wins over «السوق الحرة»
        Collections.sort(g, (a, b) -> b.length() - a.length());
        return g;
    }

    /**
     * Every saved contact of these groups, grouped, with what needs tidying worked out. A contact belongs to a group when
     * this app remembers making it there, when its name starts with the group's, or when its number is in the group's
     * people list (whatever name pattern was used).
     */
    static LinkedHashMap<String, ArrayList<Row>> load(Context c) {
        LinkedHashMap<String, ArrayList<Row>> by = new LinkedHashMap<>();
        ArrayList<String> gs = groups(c);
        if (gs.isEmpty()) return by;
        HashMap<Long, Row> all = new HashMap<>();
        try (Cursor cu = c.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data._ID, ContactsContract.Data.RAW_CONTACT_ID,
                        ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME},
                ContactsContract.Data.MIMETYPE + "=?", new String[]{ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE}, null)) {
            while (cu != null && cu.moveToNext()) {
                Row r = new Row();
                r.nameId = cu.getLong(0);
                r.raw = cu.getLong(1);
                r.name = cu.getString(2) == null ? "" : cu.getString(2).trim();
                all.put(r.raw, r);
            }
        } catch (Exception ignored) {}
        HashMap<String, ArrayList<Row>> byNum = new HashMap<>();
        try (Cursor cu = c.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data.RAW_CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER},
                ContactsContract.Data.MIMETYPE + "=?", new String[]{ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE}, null)) {
            while (cu != null && cu.moveToNext()) {
                Row r = all.get(cu.getLong(0));
                if (r == null || cu.getString(1) == null) continue;
                if (r.num.isEmpty()) r.num = cu.getString(1);
                String k = key(cu.getString(1));
                if (!k.isEmpty()) byNum.computeIfAbsent(k, x -> new ArrayList<>()).add(r);
            }
        } catch (Exception ignored) {}
        // the people list, group by group
        HashMap<String, HashSet<String>> pplNums = new HashMap<>();
        for (Data.Person p : Data.persons(c)) for (String t : p.tags) pplNums.computeIfAbsent(t, x -> new HashSet<>()).add(key(p.num));
        Pattern np = Pattern.compile("^([0-9]{1,5})(?: (.*))?$");
        HashSet<Long> taken = new HashSet<>();
        for (String g : gs) {
            ArrayList<Row> l = new ArrayList<>();
            java.util.LinkedHashSet<Long> ids = new java.util.LinkedHashSet<>();
            for (String id : Data.prefs(c).getString("cnIds:" + g, "").split(","))
                try { if (!id.isEmpty()) ids.add(Long.parseLong(id)); } catch (Exception ignored) {}
            for (Row r : all.values()) if (r.name.startsWith(g + " ")) ids.add(r.raw);
            HashSet<String> pn = pplNums.get(g);
            if (pn != null) for (String k : pn) { ArrayList<Row> rs = byNum.get(k); if (rs != null) for (Row r : rs) ids.add(r.raw); }
            for (Long id : ids) {
                Row r = all.get(id);
                if (r == null || taken.contains(id)) continue;
                taken.add(id);
                r.group = g;
                Matcher m = r.name.startsWith(g + " ") ? np.matcher(r.name.substring(g.length() + 1)) : null;
                if (m != null && m.matches()) { r.n = Integer.parseInt(m.group(1)); r.rest = m.group(2) == null ? "" : m.group(2).trim(); }
                else { r.n = -1; r.rest = ""; }   // saved under another name pattern: listed and removable, its name left as it is
                l.add(r);
            }
            if (l.isEmpty()) continue;
            Collections.sort(l, (a, b) -> a.n != b.n ? a.n - b.n : a.name.compareTo(b.name));
            tidy(l);
            by.put(g, l);
        }
        return by;
    }

    private static String key(String num) {
        String d = Num.canon(num).replaceAll("[^0-9]", "");
        return d.length() > 9 ? d.substring(d.length() - 9) : d;
    }

    /** Works out each row's tidy name and the repeated numbers. */
    private static void tidy(ArrayList<Row> l) {
        HashMap<String, Integer> own = new HashMap<>();
        HashSet<String> seen = new HashSet<>();
        for (Row r : l) {
            String o = cleanOwn(Num.stripCountry(r.rest));
            if (!o.isEmpty()) own.merge(o, 1, Integer::sum);
        }
        for (Row r : l) {
            String k = key(r.num);
            if (!k.isEmpty() && !seen.add(k)) { r.dup = true; continue; }
            if (r.n < 0) continue;                           // not «<group> <n> …»: its name is the owner's choice
            String country = Num.endCountry(r.rest);
            if (country.isEmpty()) country = Num.countryName(r.num);
            String o = cleanOwn(Num.stripCountry(r.rest));
            if (own.getOrDefault(o, 0) >= 3) o = "";            // a neighbour's name given to many
            String want = r.group + " " + r.n + (o.isEmpty() ? "" : " " + o) + (country.isEmpty() ? "" : " " + country);
            if (!want.equals(r.name)) r.fixed = want;
        }
    }

    static int needs(List<Row> l) {
        int k = 0;
        for (Row r : l) if (r.fixed != null || r.dup) k++;
        return k;
    }

    // ------------------------------------------------------------------ the tab

    static void render(MainActivity a, LinearLayout col) {
        col.addView(tv(a, "📇 الأسماء", 20, INK, true));
        col.addView(tv(a, "جهات الاتصال اللي حفظها متجري من الجروبات. ما يتغيّر شي في جوالك إلا لما توافق. "
                + "وبعد أي تعديل سوّ Refresh في واتساب (💬 ← ⋮ ← Refresh).", 13, MUTED, false));
        if (!allowed(a)) {
            col.addView(button(a, "🔓 اسمح لمتجري يقرأ جهات الاتصال", GOLD, INK, v -> a.requestPermissions(
                    new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 7)), full(a, 46, 12));
            return;
        }
        TextView wait = tv(a, "⏳ أجمع الأسماء…", 15, MUTED, true);
        wait.setPadding(0, dp(a, 16), 0, 0);
        col.addView(wait);
        new Thread(() -> {
            LinkedHashMap<String, ArrayList<Row>> by = load(a);
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                col.removeView(wait);
                missing(a, col, by);
                if (by.isEmpty()) { col.addView(tv(a, "\nما فيه أسماء محفوظة من الجروبات للحين.", 15, MUTED, false)); return; }
                int total = 0, fix = 0;
                for (ArrayList<Row> l : by.values()) { total += l.size(); fix += needs(l); }
                col.addView(tv(a, "\n" + total + " جهة اتصال في " + by.size() + " جروب" + (fix > 0 ? " · " + fix + " تحتاج تنظيف" : " · كلها نظيفة ✅"),
                        15, fix > 0 ? RED : OK, true));
                if (fix > 0) {
                    ArrayList<Row> everyone = new ArrayList<>();
                    for (ArrayList<Row> l : by.values()) everyone.addAll(l);
                    col.addView(button(a, "🧹 نظّف الكل (" + fix + ")", GOLD, INK, v -> askTidy(a, "كل الجروبات", everyone)), full(a, 44, 8));
                }
                for (java.util.Map.Entry<String, ArrayList<Row>> e : by.entrySet()) col.addView(groupCard(a, e.getKey(), e.getValue()));
            });
        }).start();
    }

    /** Your groups (the ones you publish to) whose members' numbers this app hasn't gathered yet, each with what to do about it. */
    private static void missing(MainActivity a, LinearLayout col, LinkedHashMap<String, ArrayList<Row>> by) {
        SharedPreferences p = Data.prefs(a);
        if (!p.getBoolean("aliasFix76", false)) {   // 7.5 also tied names that only shared words («نوادر العود الطبيعي» ≠ «تجارة العود الطبيعي»)
            SharedPreferences.Editor ed = p.edit().putBoolean("aliasFix76", true);
            for (String g : Data.groups(a)) {
                String al = p.getString("cnAlias:" + g, null);
                if (al == null) continue;
                String lg = ShopBubble.loose(ShopBubble.uncut(g)), la = ShopBubble.loose(al);
                if (!(la.length() >= 4 && (lg.contains(la) || la.contains(lg)))) {
                    ed.remove("cnAlias:" + g);
                    Journal.w(a, "🔗 فكّيت ربط «" + g + "» بـ«" + al + "» — الاسمين مو نفس الجروب");
                }
            }
            ed.commit();
        }
        ArrayList<String> saved = new ArrayList<>(groups(a));   // the names contacts were saved under
        for (String k : by.keySet()) if (!saved.contains(k)) saved.add(k);
        ArrayList<String> todo = new ArrayList<>(), skipped = new ArrayList<>();
        for (String g : Data.groups(a)) {
            if (p.getBoolean("cnSkip:" + g, false)) { skipped.add(g); continue; }
            if (Data.membersTaken(a, g) || by.containsKey(g) || by.containsKey(Data.groupAlias(a, g))) continue;
            String m = alike(g, saved);
            if (m != null) {   // saved before under a name like this one: tie them, the next gathering adds to it
                Data.setGroupAlias(a, g, m);
                Journal.w(a, "🔗 ربطت جروب «" + g + "» بالأسماء المحفوظة «" + m + "»");
                continue;
            }
            todo.add(g);
        }
        if (!todo.isEmpty()) {
            col.addView(tv(a, "\n⚠️ " + todo.size() + " جروب من جروباتك ما أخذت أرقام أعضائه", 15, RED, true));
            for (String g : todo) {
                LinearLayout c = card(a);
                c.addView(tv(a, "⚠️ " + g, 16, INK, true));
                c.addView(tv(a, "ما أخذت جهات اتصاله للحين", 13, RED, false));
                c.addView(button(a, "📇 اجمع جهات اتصاله", GOLD, INK, v -> {
                    if (!ShopBubble.collectStart(a, g))
                        Toast.makeText(a, "شغّل فقاعة متجري أول (من «الإعداد»)، وارجع اضغط الزر", Toast.LENGTH_LONG).show();
                }), full(a, 44, 8));
                LinearLayout r = new LinearLayout(a);
                r.setPadding(0, dp(a, 6), 0, 0);
                r.addView(button(a, "🔗 محفوظة باسم ثاني", PALE, INK, v -> link(a, g, saved, by)), new LinearLayout.LayoutParams(0, dp(a, 40), 1));
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(a, 40), 1);
                sp.setMarginStart(dp(a, 6));
                r.addView(button(a, "🙈 تجاهل", PALE, MUTED, v -> {
                    p.edit().putBoolean("cnSkip:" + g, true).apply();
                    Toast.makeText(a, "ما راح أنبهك على «" + g + "»", Toast.LENGTH_SHORT).show();
                    a.refresh();
                }), sp);
                c.addView(r);
                col.addView(c);
            }
        }
        if (!skipped.isEmpty()) {
            TextView t = tv(a, "🙈 متجاهلة: " + String.join("، ", skipped) + " — اضغط هنا ترجعها", 12, MUTED, false);
            t.setPadding(0, dp(a, 10), 0, 0);
            t.setOnClickListener(v -> {
                SharedPreferences.Editor ed = p.edit();
                for (String g : skipped) ed.remove("cnSkip:" + g);
                ed.apply();
                a.refresh();
            });
            col.addView(t);
        }
    }

    /** A saved name that is plainly this group's under another wording, or null when none (or more than one) fits. */
    static String alike(String g, List<String> saved) {
        String lg = ShopBubble.loose(ShopBubble.uncut(g));
        String best = null; int bestScore = 0, ties = 0;
        for (String s : saved) {
            String ls = ShopBubble.loose(s);
            int score = 0;
            if (ls.length() >= 6 && lg.length() >= 6 && (lg.contains(ls) || ls.contains(lg))) score = 100;
            if (score == 0) continue;
            if (score > bestScore) { best = s; bestScore = score; ties = 0; } else if (score == bestScore) ties++;
        }
        return ties == 0 ? best : null;
    }

    private static HashSet<String> words(String t) {
        HashSet<String> out = new HashSet<>();
        for (String w : ShopBubble.norm(t).split("\\s+")) {
            String l = ShopBubble.loose(w);
            if (l.length() >= 3 && !l.equals("جروب") && !l.equals("قروب") && !l.equals("مجموعه") && !l.equals("مجموعة")) out.add(l);
        }
        return out;
    }

    /** «🔗 محفوظة باسم ثاني»: pick the name this group's members were saved under. */
    private static void link(MainActivity a, String g, ArrayList<String> saved, LinkedHashMap<String, ArrayList<Row>> by) {
        if (saved.isEmpty()) { Toast.makeText(a, "ما فيه أسماء محفوظة أربطه فيها", Toast.LENGTH_LONG).show(); return; }
        String[] items = new String[saved.size()];
        for (int i = 0; i < saved.size(); i++) {
            ArrayList<Row> l = by.get(saved.get(i));
            items[i] = saved.get(i) + (l == null ? "" : " (" + l.size() + ")");
        }
        new AlertDialog.Builder(a).setTitle("أعضاء «" + g + "» محفوظين باسم:")
                .setItems(items, (d, w) -> {
                    String s = saved.get(w);
                    Data.setGroupAlias(a, g, s);
                    Journal.w(a, "🔗 ربطت جروب «" + g + "» بالأسماء المحفوظة «" + s + "»");
                    Toast.makeText(a, "✅ انربط «" + g + "» بـ«" + s + "»، والأرقام الجديدة تنحفظ بنفس الاسم", Toast.LENGTH_LONG).show();
                    a.refresh();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private static View groupCard(MainActivity a, String g, ArrayList<Row> l) {
        LinearLayout c = card(a);
        c.addView(tv(a, "📇 " + g, 16, INK, true));
        int k = needs(l);
        c.addView(tv(a, l.size() + " رقم" + (k > 0 ? " · " + k + " تحتاج تنظيف" : " · نظيفة ✅"), 13, k > 0 ? RED : OK, true));
        LinearLayout r1 = new LinearLayout(a);
        r1.setPadding(0, dp(a, 8), 0, 0);
        r1.addView(button(a, "👁 الأسماء", PALE, INK, v -> show(a, g, l)), new LinearLayout.LayoutParams(0, dp(a, 40), 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(a, 40), 1);
        sp.setMarginStart(dp(a, 6));
        r1.addView(button(a, "✏️ غيّر الاسم", PALE, INK, v -> a.renameGroup(g)), sp);
        c.addView(r1);
        LinearLayout r2 = new LinearLayout(a);
        r2.setPadding(0, dp(a, 6), 0, 0);
        android.widget.Button t = button(a, "🧹 نظّف" + (k > 0 ? " (" + k + ")" : ""), k > 0 ? GOLD : PALE, INK, v -> askTidy(a, g, l));
        t.setEnabled(k > 0);
        r2.addView(t, new LinearLayout.LayoutParams(0, dp(a, 40), 1));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, dp(a, 40), 1);
        dl.setMarginStart(dp(a, 6));
        r2.addView(button(a, "🗑️ احذفهم كلهم", PALE, RED, v -> askDelete(a, g, l)), dl);
        c.addView(r2);
        return c;
    }

    private static void show(Activity a, String g, ArrayList<Row> l) {
        StringBuilder sb = new StringBuilder();
        for (Row r : l) {
            sb.append(r.name).append("\n").append(Num.pretty(Num.canon(r.num).replaceAll("[^0-9]", "")));
            if (r.dup) sb.append("  ⚠️ مكرر");
            else if (r.fixed != null) sb.append("\n  ← ").append(r.fixed);
            sb.append("\n\n");
        }
        TextView t = tv(a, sb.toString().trim(), 14, INK, false);
        t.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), dp(a, 8));
        t.setTextIsSelectable(true);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(t);
        new AlertDialog.Builder(a).setTitle("📇 " + g + " (" + l.size() + ")").setView(sv).setPositiveButton("تم", null).show();
    }

    private static void askTidy(MainActivity a, String what, ArrayList<Row> l) {
        int names = 0, dups = 0;
        Row ex = null;
        for (Row r : l) { if (r.dup) dups++; else if (r.fixed != null) { names++; if (ex == null) ex = r; } }
        if (names + dups == 0) return;
        StringBuilder m = new StringBuilder();
        if (names > 0) m.append("✏️ ").append(names).append(" اسم يتصلّح (يشيل الخطوط والتطويل والاسم المكرر، ويضيف الدولة للأرقام الدولية)");
        if (ex != null) m.append("\nمثال: «").append(ex.name).append("»\n← «").append(ex.fixed).append("»");
        if (dups > 0) m.append(names > 0 ? "\n\n" : "").append("🗑️ ").append(dups).append(" رقم محفوظ مرتين: تنحذف النسخة الزايدة وتبقى الأولى");
        m.append("\n\nالأرقام نفسها ما تتغيّر.");
        new AlertDialog.Builder(a).setTitle("🧹 تنظيف " + what).setMessage(m.toString())
                .setPositiveButton("نظّف", (d, w) -> new Thread(() -> {
                    ArrayList<ContentProviderOperation> ops = new ArrayList<>();
                    for (Row r : l) {
                        if (r.dup) ops.add(ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                                .withSelection(ContactsContract.RawContacts._ID + "=?", new String[]{String.valueOf(r.raw)}).build());
                        else if (r.fixed != null) ops.add(ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                                .withSelection(ContactsContract.Data._ID + "=?", new String[]{String.valueOf(r.nameId)})
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, r.fixed)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, null)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, null)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, null).build());
                    }
                    String err = apply(a, ops);
                    Journal.w(a, err == null ? "🧹 نظّفت " + ops.size() + " جهة اتصال في «" + what + "»" : "❌ التنظيف: " + err);
                    done(a, err == null ? "✅ نظّفت " + ops.size() + " — سوّ Refresh في واتساب" : "⛔ " + err);
                }).start())
                .setNegativeButton("لا", null).show();
    }

    private static void askDelete(MainActivity a, String g, ArrayList<Row> l) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
        box.addView(tv(a, "تنحذف " + l.size() + " جهة اتصال باسم «" + g + "» من جوالك، وما ترجع.\nجهات الاتصال الثانية ما تنلمس.", 14, INK, false));
        CheckBox ppl = new CheckBox(a);
        ppl.setText("👥 واحذف مجموعتهم من «الأفراد» في متجري");
        ppl.setChecked(true);
        box.addView(ppl);
        new AlertDialog.Builder(a).setTitle("🗑️ حذف أسماء «" + g + "»").setView(box)
                .setPositiveButton("احذفهم", (d, w) -> {
                    boolean alsoPeople = ppl.isChecked();
                    new Thread(() -> {
                        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
                        for (Row r : l) ops.add(ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                                .withSelection(ContactsContract.RawContacts._ID + "=?", new String[]{String.valueOf(r.raw)}).build());
                        String err = apply(a, ops);
                        if (err == null) {
                            SharedPreferences p = Data.prefs(a);
                            SharedPreferences.Editor ed = p.edit().remove("cn:" + g).remove("cnIds:" + g);
                            for (String k : p.getAll().keySet()) if (k.startsWith("cnAlias:") && g.equals(p.getString(k, ""))) ed.remove(k);
                            ed.apply();
                            if (alsoPeople) Data.removePeopleGroup(a, g);
                        }
                        Journal.w(a, err == null ? "🗑️ حذفت " + l.size() + " جهة اتصال باسم «" + g + "»" : "❌ الحذف: " + err);
                        done(a, err == null ? "✅ انحذف " + l.size() + " — سوّ Refresh في واتساب" : "⛔ " + err);
                    }).start();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private static String apply(Context c, ArrayList<ContentProviderOperation> ops) {
        try {
            for (int i = 0; i < ops.size(); i += 300)
                c.getContentResolver().applyBatch(ContactsContract.AUTHORITY, new ArrayList<>(ops.subList(i, Math.min(ops.size(), i + 300))));
            return null;
        } catch (Exception e) { return String.valueOf(e.getMessage()); }
    }

    private static void done(MainActivity a, String msg) {
        a.runOnUiThread(() -> {
            if (a.isFinishing()) return;
            Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
            a.refresh();
        });
    }
}
