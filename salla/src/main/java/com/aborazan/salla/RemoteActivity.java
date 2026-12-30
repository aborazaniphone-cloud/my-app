package com.aborazan.salla;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 💬 a command from the Claude chat (Inbox). Lines starting with «#» say what to do, the rest is an order message:
 *   #متجر: كسرة عودة       run on this store (switched to, and back after); alone = just switch
 *   #بوليصة                the order + its shipping label
 *   #حالة                  the phone's state and settings, back to the chat
 *   #إعداد: key = value    a setting (store./follow./report./support. as #حالة lists them; store. by default)
 *   #دولي: 303938048 …     international orders by number;  #شركة: أرامكس
 *   #بوليصة_رقم: 305023153 a label for an order already made
 *   #منتجات                the store's products read from Salla's products page (nothing touched)
 *   #كوبونات               the store's coupons read from Salla's coupons page (nothing touched; the codes come back masked)
 *   #كوبون_تجربة           Salla's new-coupon form filled with a made-up coupon and read back — never saved (to see the form takes it)
 *   #استكشاف: products     a dashboard page opened and read, for building new steps: then, in order, any of
 *       #اضغط: css|k  /  #لمس: css|k   (refused on anything that changes the store)   #حوم: css|k   #مرر: 3   #انتظر: 2
 *       #كم: css   #كود: css|k 6000   #نص: css|k   #شكل: [css]   #تكرارات   #حد: 800
 *     (css|k = the k-th element matching; «text:الكلام|k» = by its words). The answer: logs/…/<time> استكشاف <id>.txt
 *   #تعديل: themes/editor/…  or channel/pages/…  (the owner's phones only) the same, with changes allowed there:
 *       #اكتب: css|k => الكلام   #بدل: css|k => القديم => الجديد   — no delete, purchase or publish; a step that fails ends it
 * The answer (and the state after it) goes back to inbox-done/<code>/<id>.txt.
 */
public class RemoteActivity extends Activity {
    private final StringBuilder out = new StringBuilder();
    private String id;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        id = getIntent().getStringExtra("id");
        String text = getIntent().getStringExtra("text");
        try { handle(text == null ? "" : text.trim()); }
        catch (Exception e) { say("⛔ " + e); done(); }
    }

    private void say(String s) { out.append(s).append('\n'); }

    /** does this command need Salla's screen (an order, international orders, a label)? */
    static boolean needsScreen(String all) {
        for (String raw : all.split("\n")) {
            String l = raw.trim();
            if (l.isEmpty()) continue;
            if (!l.startsWith("#")) return true;
            if (l.matches("#\\s*(دولي|بوليصة_رقم|حذف|قائمة|تتبع|استكشاف|تعديل)\\s*:.*") || l.matches("#\\s*(منتجات|كوبونات|كوبون_تجربة|استكشاف)\\s*")) return true;
        }
        return false;
    }

    /** state / settings / store switch: done right here, nothing opens on his screen (main thread) */
    static void quiet(Context c, String id, String all) {
        StringBuilder o = new StringBuilder();
        if (!License.allowed(c)) o.append("⛔ الجهاز غير مفعّل\n");
        else {
            String store = null; List<String> sets = new ArrayList<>(); boolean any = false;
            for (String raw : all.split("\n")) {
                String l = raw.trim();
                if (!l.startsWith("#")) continue;
                String k = l.substring(1).trim(), v = "";
                int i = k.indexOf(':');
                if (i >= 0) { v = k.substring(i + 1).trim(); k = k.substring(0, i).trim(); }
                if ("متجر".equals(k)) store = v;
                else if ("إعداد".equals(k) || "اعداد".equals(k)) sets.add(v);
                else if ("حالة".equals(k)) any = true;
                else o.append("⚠️ أمر ما أعرفه: #").append(k).append('\n');
            }
            if (store != null && !store.isEmpty()) {
                String sid = storeId(c, store);
                if (sid == null) o.append("⛔ ما فيه متجر باسم «").append(store).append("» — المتاجر: ").append(storeNames(c)).append('\n');
                else if (sid.equals(Stores.active(c))) o.append("🏪 المتجر «").append(Stores.activeName(c)).append("»\n");
                else if (SallaWebActivity.busy()) o.append("⛔ فيه شغل شغّال الحين على «").append(Stores.activeName(c)).append("» — ما بدّلت\n");
                else { Stores.switchTo(c, sid); o.append("🏪 بدّلت إلى «").append(Stores.activeName(c)).append("»\n"); }
            }
            for (String s : sets) o.append(set(c, s)).append('\n');
            if (store == null && sets.isEmpty() && !any) o.append("⚠️ ما فيه شي أسويه\n");
        }
        Inbox.reply(id, (o.toString().trim() + "\n\n" + status(c)).trim());
    }

    private void done() {
        Inbox.reply(id, out.toString().trim() + "\n\n" + status(this));
        finish();
    }

    private void handle(String all) {
        if (!License.allowed(this)) { say("⛔ الجهاز غير مفعّل"); done(); return; }
        String store = null, courier = "", labelNo = null, listSt = null, listPage = null;
        int listLim = 0; boolean listLabels = false;
        boolean label = false, wantStatus = false;
        List<String> intl = new ArrayList<>(), sets = new ArrayList<>(), del = new ArrayList<>(), trk = new ArrayList<>();
        String explore = null; boolean edit = false; boolean products = false, coupons = false, couponTry = false;
        JSONArray steps = new JSONArray();
        StringBuilder msg = new StringBuilder();
        for (String raw : all.split("\n")) {
            String l = raw.trim();
            if (!l.startsWith("#")) { msg.append(raw).append('\n'); continue; }
            String k = l.substring(1).trim(), v = "";
            int c = k.indexOf(':');
            if (c >= 0) { v = k.substring(c + 1).trim(); k = k.substring(0, c).trim(); }
            switch (k) {
                case "متجر": store = v; break;
                case "بوليصة": label = true; break;
                case "حالة": wantStatus = true; break;
                case "إعداد": case "اعداد": sets.add(v); break;
                case "دولي": for (String n : v.split("[\\s,،]+")) if (n.replaceAll("\\D", "").length() >= 5) intl.add(n.replaceAll("\\D", "")); break;
                case "شركة": courier = v; break;
                case "بوليصة_رقم": labelNo = v.replaceAll("\\D", ""); break;
                case "قائمة": listSt = v; break;
                case "تتبع": for (String n : v.split("[\\s,،#]+")) if (n.replaceAll("\\D", "").length() >= 5) trk.add(n.replaceAll("\\D", "")); break;
                case "صفحة": listPage = v; break;
                case "عدد": try { listLim = Integer.parseInt(v.replaceAll("\\D", "")); } catch (Exception ignored) {} break;
                case "بوليصات_فقط": listLabels = true; break;
                case "حذف": for (String n : v.split("[\\s,،#]+")) if (n.replaceAll("\\D", "").length() >= 5) del.add(n.replaceAll("\\D", "")); break;
                case "منتجات": products = true; break;
                case "كوبونات": coupons = true; break;
                case "كوبون_تجربة": couponTry = true; break;
                case "استكشاف": explore = v.isEmpty() ? "products" : v.replaceFirst("^https://s\\.salla\\.sa/", "").replaceFirst("^/+", ""); break;
                case "تعديل": edit = true; explore = v.replaceFirst("^https://s\\.salla\\.sa/", "").replaceFirst("^/+", ""); break;
                case "اكتب": step(steps, "write", v); break;
                case "بدل": step(steps, "swap", v); break;
                case "اضغط": step(steps, "click", v); break;
                case "لمس": step(steps, "tap", v); break;
                case "حوم": step(steps, "hover", v); break;
                case "مرر": case "مرّر": step(steps, "scroll", v); break;
                case "انتظر": step(steps, "wait", v); break;
                case "كم": step(steps, "count", v); break;
                case "كود": step(steps, "html", v); break;
                case "نص": step(steps, "text", v); break;
                case "شكل": step(steps, "outline", v); break;
                case "تكرارات": step(steps, "repeats", v); break;
                case "حد": step(steps, "cap", v); break;
                default: say("⚠️ أمر ما أعرفه: #" + k);
            }
        }
        String fMsg = msg.toString().trim();
        // a dashboard page only, and never a link that does something by being opened
        if (explore != null && (!explore.matches("[\\w\\-./?=&%\\[\\]]{1,200}") || explore.contains("..") || explore.matches("(?i).*(logout|signout|delete|destroy|remove).*"))) { say("⛔ صفحة ما تنفتح من هنا: " + explore); done(); return; }
        if (edit && !License.owner(this)) { say("⛔ التعديل على جوال المالك فقط"); done(); return; }
        if (edit && !explore.matches("(themes/editor/|channel/pages(/|$)).*")) { say("⛔ التعديل في صفحات التصميم والصفحات التعريفية فقط"); done(); return; }
        boolean work = !fMsg.isEmpty() || !intl.isEmpty() || (labelNo != null && !labelNo.isEmpty()) || !del.isEmpty() || (listSt != null && !listSt.isEmpty()) || !trk.isEmpty() || explore != null || products || coupons || couponTry;

        // the store first (Salla's screen closes and opens again on it)
        String back = null;
        boolean switched = false;
        if (store != null && !store.isEmpty()) {
            String sid = storeId(this, store);
            if (sid == null) { say("⛔ ما فيه متجر باسم «" + store + "» — المتاجر: " + storeNames(this)); done(); return; }
            if (!sid.equals(Stores.active(this))) {
                if (SallaWebActivity.busy()) { say("⛔ فيه شغل شغّال الحين على «" + Stores.activeName(this) + "» — ما بدّلت"); done(); return; }
                if (work) back = Stores.active(this);
                Stores.switchTo(this, sid);
                switched = true;
                say("🏪 بدّلت إلى «" + Stores.activeName(this) + "»" + (work ? " (وأرجع بعد ما يخلص)" : ""));
            } else say("🏪 المتجر «" + Stores.activeName(this) + "»");
        }
        for (String s : sets) say(set(this, s)); // after the switch: on the store the command is for

        if (!work) { if (sets.isEmpty() && store == null && !wantStatus) say("⚠️ ما فيه شي أسويه"); done(); return; }
        final String fBack = back, fCourier = courier, fLabelNo = labelNo;
        final boolean fLabel = label;
        final List<String> fIntl = intl, fDel = del, fTrk = trk;
        final String fList = listSt, fPage = listPage, fExplore = explore; final boolean fEdit = edit;
        final boolean fProducts = products, fCoupons = coupons, fCouponTry = couponTry; final JSONArray fSteps = steps;
        final int fLim = listLim; final boolean fLabels = listLabels;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            boolean started;
            if (fExplore != null) {
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("explore", fExplore).putExtra("exploreEdit", fEdit).putExtra("exploreSteps", fSteps.toString()).putExtra("exploreId", id)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say((fEdit ? "✏️ بدأ تعديل «" : "🔭 بدأ استكشاف «") + fExplore + "» على «" + Stores.activeName(this) + "» — " + fSteps.length() + " خطوة");
                started = true;
            }
            else if (fProducts) {
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("products", true).putExtra("quiet", true).putExtra("remoteId", id)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say("📦 بدأ يقرأ المنتجات على «" + Stores.activeName(this) + "»");
                started = true;
            }
            else if (fCouponTry) {
                // a made-up coupon with every condition the app can ask for: filled into Salla's form, read back, never saved
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.add(java.util.Calendar.DAY_OF_YEAR, 7);
                String spec = "{\"c\":\"TST" + (100 + new java.util.Random().nextInt(900)) + "\",\"n\":\"تجربة\",\"t\":\"percentage\",\"a\":\"10\",\"exp\":[" + cal.get(java.util.Calendar.YEAR) + "," + (cal.get(java.util.Calendar.MONTH) + 1) + "," + cal.get(java.util.Calendar.DAY_OF_MONTH) + ",23,59],\"lim\":1,\"per\":1,\"min\":100,\"max\":50}";
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("couponNew", spec).putExtra("dry", true).putExtra("remoteId", id)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say("🧪 بدأ يجرب نموذج الكوبون على «" + Stores.activeName(this) + "» — بدون حفظ");
                started = true;
            }
            else if (fCoupons) {
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("coupons", true).putExtra("quiet", true).putExtra("remoteId", id)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say("🎁 بدأ يقرأ الكوبونات على «" + Stores.activeName(this) + "»");
                started = true;
            }
            else if (!fTrk.isEmpty()) {
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("trackNos", new JSONArray(fTrk).toString()).putExtra("quiet", true)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say("🔎 بدأ تتبع " + fTrk.size() + " على «" + Stores.activeName(this) + "»: #" + String.join(" #", fTrk));
                started = true;
            }
            else if (fList != null && !fList.isEmpty()) {
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("listStatus", fList)
                        .putExtra("listPage", fPage).putExtra("listLimit", fLim).putExtra("listLabels", fLabels)
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say("📋 بدأ يقرأ «" + fList + "» على «" + Stores.activeName(this) + "»");
                started = true;
            }
            else if (!fDel.isEmpty()) {
                startActivity(new android.content.Intent(this, SallaWebActivity.class).putExtra("deleteNos", new JSONArray(fDel).toString())
                        .putExtra("bg", Order.prefs(this).getBoolean("floatOn", true) && Bubble.on())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                say("🗑 بدأ حذف " + fDel.size() + " طلب على «" + Stores.activeName(this) + "»: #" + String.join(" #", fDel));
                started = true;
            }
            else if (fLabelNo != null && !fLabelNo.isEmpty()) started = QuickActivity.startWaybill(this, fLabelNo, "");
            else if (!fIntl.isEmpty()) started = QuickActivity.startIntl(this, fIntl, false, fCourier, null);
            else started = order(fMsg, fLabel);
            if (started) {
                if (fLabelNo != null && !fLabelNo.isEmpty()) say("🚀 بدأ: بوليصة #" + fLabelNo);
                else if (!fIntl.isEmpty()) say("🚀 بدأ: طلبات دولية " + fIntl + (fCourier.isEmpty() ? "" : " — " + fCourier));
                say("السجل يوصل بعد ما يخلص.");
                if (fBack != null) Inbox.returnTo(this, fBack);
            } else if (fBack != null) { Stores.switchTo(this, fBack); say("🏪 رجعت إلى «" + Stores.activeName(this) + "»"); }
            done();
        }, switched ? 2000 : 0); // after a switch: Salla's old screen closes first
    }

    private static void step(JSONArray steps, String what, String v) {
        try { steps.put(new JSONObject().put("do", what).put("v", v)); } catch (Exception ignored) {}
    }

    private boolean order(String t, boolean label) {
        if (Order.isOurConfirmation(t)) { say("⛔ هذي رسالة تأكيد، مو رسالة طلب"); return false; }
        if (!Store.ready(this)) { say("⛔ «إعدادات متجري» ناقصة"); return false; }
        Order o = Order.receive(this, t);
        if (!o.missing().isEmpty()) { say("⛔ الطلب ناقص: " + String.join(" و", o.missing())); return false; }
        Order dup = Order.prefs(this).getBoolean("noDup", false) ? Order.sameAs(this, o) : null;
        if (dup != null) { say("⛔ هذا الطلب انضاف من قبل #" + dup.sallaNo + " (منع التكرار شغّال)"); return false; }
        if ((o.intl() || o.needsShipping()) && o.courierFor(this).isEmpty()) { say("⛔ ما تحددت شركة الشحن"); return false; }
        if (label && !o.paid() && !o.cod()) { say("⛔ الطلب غير مدفوع، ما تنطلع له بوليصة"); return false; }
        String no = SallaWebActivity.unsupported(o);
        if (no != null) { say("⛔ " + no); return false; }
        if (!QuickActivity.startInSalla(this, o, label)) { say("⛔ ما بدأ الطلب"); return false; }
        say("🚀 بدأ" + (label ? " (طلب + بوليصة)" : "") + " — " + Stores.activeName(this) + "\n" + QuickActivity.summary(o));
        return true;
    }

    // ---------- stores
    static String storeId(Context c, String name) {
        String want = Order.norm(name);
        JSONArray a = Stores.all(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.optJSONObject(i); if (s == null) continue;
            String n = Order.norm(s.optString("name"));
            if (!n.isEmpty() && !want.isEmpty() && (n.equals(want) || n.contains(want) || want.contains(n))) return s.optString("id");
        }
        return null;
    }
    static String storeNames(Context c) {
        JSONArray a = Stores.all(c); List<String> n = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) { JSONObject s = a.optJSONObject(i); if (s != null) n.add(s.optString("name")); }
        return String.join("، ", n);
    }

    // ---------- settings
    private static SharedPreferences file(Context c, String which) {
        if ("support".equals(which)) return c.getSharedPreferences("support", MODE_PRIVATE);
        if ("follow".equals(which)) return Follow.p(c);
        if ("report".equals(which)) return Report.p(c);
        return Order.prefs(c);
    }
    private static boolean hidden(String k) { return "orders".equals(k); }
    /** A key or a password: its name goes back to the chat, never its value (the answers land in a public branch). */
    private static boolean secret(String k) { return k.matches("(?i).*(key|token|secret|pass).*"); }

    static String set(Context c, String line) {
        int eq = line.indexOf('=');
        if (eq <= 0) return "⛔ الإعداد لازم يكون «المفتاح = القيمة»: " + line;
        String key = line.substring(0, eq).trim(), val = line.substring(eq + 1).trim();
        String which = "store";
        int dot = key.indexOf('.');
        if (dot > 0 && key.substring(0, dot).matches("support|follow|report|store")) { which = key.substring(0, dot); key = key.substring(dot + 1); }
        if (hidden(key)) return "⛔ «" + key + "» ما ينعدل من هنا";
        SharedPreferences p = file(c, which);
        Object old = p.getAll().get(key);
        SharedPreferences.Editor e = p.edit();
        try {
            if (old instanceof Boolean) e.putBoolean(key, val.matches("(?i)true|1|نعم|شغّال|شغال|on"));
            else if (old instanceof Integer) e.putInt(key, Integer.parseInt(val));
            else if (old instanceof Long) e.putLong(key, Long.parseLong(val));
            else if (old instanceof Float) e.putFloat(key, Float.parseFloat(val));
            else e.putString(key, val);
        } catch (NumberFormatException x) { return "⛔ «" + key + "» يبي رقم: " + val; }
        e.commit();
        if (secret(key)) return "⚙️ " + which + "." + key + ": 🔒 انحفظ";
        return "⚙️ " + which + "." + key + ": " + (old == null ? "(جديد)" : "«" + old + "»") + " ← «" + p.getAll().get(key) + "»";
    }

    /** what the chat sees: the phone, the stores, the settings */
    static String status(Context c) {
        StringBuilder s = new StringBuilder("===== حالة الجهاز =====\n");
        String ver = "؟";
        try { ver = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        s.append("الجهاز: ").append(License.code(c)).append(" — نسخة ").append(ver).append('\n');
        s.append("المتجر المفتوح: ").append(Stores.activeName(c)).append('\n');
        JSONArray a = Stores.all(c);
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) s.append("  • ").append(o.optString("name")).append('\n'); }
        s.append("فيه شغل الحين: ").append(SallaWebActivity.busy() ? "نعم" : "لا").append('\n');
        String[][] files = {{"store", "إعدادات المتجر المفتوح"}, {"follow", "المتابعة"}, {"report", "التقارير"}, {"support", "الدعم"}};
        for (String[] f : files) {
            s.append("\n===== ").append(f[1]).append(" (").append(f[0]).append(".) =====\n");
            for (Map.Entry<String, ?> en : new TreeMap<>(file(c, f[0]).getAll()).entrySet()) {
                if (hidden(en.getKey())) continue;
                String v = secret(en.getKey()) ? "🔒 مخفي" : String.valueOf(en.getValue());
                if (v.length() > 160) v = v.substring(0, 160) + "…";
                s.append(en.getKey()).append(" = ").append(v.replace('\n', ' ')).append('\n');
            }
        }
        return s.toString();
    }
}
