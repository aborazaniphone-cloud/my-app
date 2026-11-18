package com.aborazan.salla;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * The autopilot inside the Salla app: reads the screen like a person and taps like a finger.
 * 1) press "new order"  2) add the default product  3) the customer and address from the WhatsApp message.
 * It stops before the final "create order" so you look it over and press it yourself.
 * Every screen it sees and every tap is written to a log you can send, to fix any step that misses.
 */
final class Pilot {
    interface Host { void say(String s); void stopped(String why); }

    private static final int OPEN = 0, PRODUCT = 1, CUSTOMER = 2, ADDRESS = 3, END = 4;
    private static final String[] PHASE_NAME = {"فتح طلب جديد", "اختيار المنتج", "بيانات العميل", "العنوان", "النهاية"};

    private final AccessibilityService svc;
    private final Host host;
    private final Order order;
    private final String product;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean running;
    private int phase = OPEN, ticks, idle, scrolls, pickTries;
    private String pendingPick, lastSig = "";
    private boolean productTyped, productPicked, customerTouched, ordersTabTried;
    private final HashSet<String> clicked = new HashSet<>(), filled = new HashSet<>();
    static final StringBuilder LOG = new StringBuilder();

    Pilot(AccessibilityService svc, Host host, Order order) {
        this.svc = svc;
        this.host = host;
        this.order = order;
        this.product = Order.prefs(svc).getString("pName", "تيست");
    }

    boolean running() { return running; }

    void start() {
        running = true;
        LOG.setLength(0);
        log("=== START " + new java.util.Date() + " order=" + order.title() + " product=" + product);
        host.say("🤖 بدأت: " + PHASE_NAME[phase] + "… لا تلمس الشاشة");
        h.postDelayed(tick, 1200);
    }

    void stop(String why) {
        if (!running) return;
        running = false;
        h.removeCallbacks(tick);
        log("=== STOP: " + why);
        host.stopped(why);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try { step(); } catch (Exception e) { log("ERR " + e); }
            if (running) h.postDelayed(this, 1100);
        }
    };

    // ------------------------------------------------------------------ one look at the screen, one move

    private static final class N {
        AccessibilityNodeInfo node;
        String text = "", label = "", norm = "";
        boolean edit, click;
        Rect r = new Rect();
    }

    private void step() {
        if (++ticks > 90) { stop("طوّلت كثير ووقفت. أرسل السجل 📄"); return; }
        AccessibilityNodeInfo root = root();
        if (root == null) { idle(); return; }
        ArrayList<N> ns = new ArrayList<>();
        collect(root, ns, new String[]{""}, 0);
        String sig = signature(ns);
        if (!sig.equals(lastSig)) { lastSig = sig; scrolls = 0; idle = 0; logScreen(ns); }

        // the last screen: hand over to the person
        if (phase >= CUSTOMER && find(ns, new String[]{"إنشاء الطلب", "انشاء الطلب", "تأكيد الطلب", "اتمام الطلب", "إتمام الطلب", "حفظ الطلب"}, false) != null
                && !hasEmptyKnownField(ns)) {
            stop("✅ خلصت. راجع الطلب واضغط «إنشاء الطلب» بنفسك");
            return;
        }

        // 1) after typing in a search/city box: tap the matching result
        if (pendingPick != null) {
            N hit = findValue(ns, pendingPick);
            if (hit != null) {
                tap(hit, "pick " + pendingPick);
                if (phase == PRODUCT && pendingPick.equals(product)) productPicked = true;
                pendingPick = null; pickTries = 0;
                return;
            }
            if (++pickTries > 4) { log("no result for " + pendingPick); pendingPick = null; pickTries = 0; }
            else return; // give the list time to load
        }

        // 2) fill every empty box we understand
        if (fill(ns)) return;

        // 3) press the next button of this phase
        if (pressNext(ns)) return;

        // 4) maybe the button is further down
        if (scrolls < 3) {
            AccessibilityNodeInfo sc = biggestScrollable(root);
            if (sc != null && sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) { scrolls++; log("scroll"); return; }
        }
        idle();
    }

    private void idle() {
        if (++idle >= 5) stop("وقفت عند: " + PHASE_NAME[phase] + ". ما عرفت الخطوة الجاية. أرسل السجل 📄 عشان أعدّلها");
    }

    // ------------------------------------------------------------------ buttons

    private static final String[] W_NEW = {"إضافة طلب", "اضافة طلب", "طلب جديد", "إنشاء طلب", "انشاء طلب", "طلب يدوي", "أضف طلب", "اضف طلب"};
    private static final String[] W_ORDERS = {"الطلبات"};
    private static final String[] W_PRODUCT = {"إضافة منتج", "اضافة منتج", "إضافة منتجات", "اضافة منتجات", "أضف منتج", "اضف منتج",
            "اختر المنتجات", "اختيار المنتجات", "اختر منتج", "اختيار منتج", "المنتجات"};
    private static final String[] W_CONFIRM = {"إضافة", "اضافة", "تأكيد", "تم", "حفظ", "اختيار", "إضافة للطلب", "اضافة للطلب", "متابعة", "التالي"};
    private static final String[] W_CUSTOMER = {"عميل جديد", "إضافة عميل", "اضافة عميل", "أضف عميل", "اضف عميل", "اختر العميل", "اختيار العميل",
            "بيانات العميل", "العميل"};
    private static final String[] W_ADDRESS = {"إضافة عنوان", "اضافة عنوان", "عنوان جديد", "عنوان الشحن", "العنوان", "الشحن"};
    private static final String[] W_NEXT = {"حفظ", "التالي", "متابعة", "تأكيد", "إضافة", "اضافة"};

    private boolean pressNext(ArrayList<N> ns) {
        switch (phase) {
            case OPEN: {
                N b = find(ns, W_NEW, true);
                if (b != null) { tap(b, "new order"); phase = PRODUCT; say(); return true; }
                if (!ordersTabTried) {
                    N o = find(ns, W_ORDERS, true);
                    if (o != null) { ordersTabTried = true; tap(o, "orders tab"); return true; }
                }
                // already on the add-order screen?
                if (find(ns, W_PRODUCT, true) != null) { phase = PRODUCT; say(); return true; }
                return false;
            }
            case PRODUCT: {
                if (productPicked) {
                    N c = find(ns, W_CONFIRM, true);
                    if (c != null) { tap(c, "confirm product"); }
                    phase = CUSTOMER; say();
                    return c != null;
                }
                N b = find(ns, W_PRODUCT, true);
                if (b != null) { tap(b, "add product"); return true; }
                // product already on screen without searching?
                N p = findValue(ns, product);
                if (p != null) { tap(p, "pick product"); productPicked = true; return true; }
                return false;
            }
            case CUSTOMER: {
                if (customerTouched) {
                    N n = find(ns, W_NEXT, true);
                    if (n != null) { tap(n, "save customer"); phase = ADDRESS; say(); return true; }
                }
                N b = find(ns, W_CUSTOMER, true);
                if (b != null) { tap(b, "customer"); return true; }
                if (find(ns, W_ADDRESS, true) != null) { phase = ADDRESS; say(); return true; }
                return false;
            }
            case ADDRESS: {
                N b = find(ns, W_ADDRESS, true);
                if (b != null) { tap(b, "address"); return true; }
                N n = find(ns, W_NEXT, true);
                if (n != null) { tap(n, "next"); return true; }
                return false;
            }
            default: return false;
        }
    }

    private void say() { host.say("🤖 " + PHASE_NAME[phase] + "…"); }

    /** A clickable thing whose words match; each button is pressed once per screen. */
    private N find(ArrayList<N> ns, String[] words, boolean unpressed) {
        for (String w : words) {
            String nw = Order.norm(w);
            for (N n : ns) {
                if (n.edit || n.norm.isEmpty() || n.norm.length() > 40) continue;
                boolean match = nw.length() <= 4 ? n.norm.equals(nw) : n.norm.contains(nw);
                if (!match) continue;
                if (unpressed && clicked.contains(lastSig + "|" + n.norm)) continue;
                return n;
            }
        }
        return null;
    }

    /** A result row that shows the value we typed (not the box we typed it in). */
    private N findValue(ArrayList<N> ns, String v) {
        String nv = Order.norm(v.trim());
        N best = null;
        for (N n : ns) {
            if (n.edit || n.norm.isEmpty()) continue;
            if (n.norm.equals(nv) || (n.norm.contains(nv) && n.norm.length() < nv.length() + 25)) {
                if (best == null || n.r.top > best.r.top) best = n; // lower on screen = the list, not a title
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ boxes

    /** Which piece of the order a box wants, from its hint or the words next to it. */
    private String keyOf(String label) {
        String s = Order.norm(label);
        if (s.matches(".*(بريد|email|ايميل).*")) return null;
        if (s.matches(".*(رمز بريدي|الرمز البريدي|postal|zip).*")) return null;
        if (s.matches(".*(مختصر|الوطني|short).*")) return "short";
        if (s.matches(".*(بحث|search|ابحث).*")) return "search";
        if (s.matches(".*(الاسم الاول|first).*")) return "first";
        if (s.matches(".*(العائله|الاخير|last|family).*")) return "last";
        if (s.matches(".*(جوال|هاتف|mobile|phone|رقم التواصل).*")) return "mobile";
        if (s.matches(".*(مدينه|city).*")) return "city";
        if (s.matches(".*(الحي|district|neighborhood).*") || s.trim().equals("حي")) return "district";
        if (s.matches(".*(شارع|street).*")) return "street";
        if (s.matches(".*(عنوان|address|وصف الموقع).*")) return "address";
        if (s.matches(".*(اسم المنتج|المنتج|product).*")) return "search";
        if (s.matches(".*(الاسم|اسم|name).*")) return "name";
        return null;
    }

    private String valueOf(String key) {
        switch (key) {
            case "short": return order.shortAddr;
            case "first": return order.firstName();
            case "last": return order.lastName();
            case "name": return order.name;
            case "mobile": return order.phone9();
            case "city": return order.city;
            case "district": case "street": return order.district;
            case "address": return order.district + (order.shortAddr.isEmpty() ? "" : " - " + order.shortAddr);
            case "search": return phase <= PRODUCT ? product : order.phone9();
            default: return "";
        }
    }

    private boolean fill(ArrayList<N> ns) {
        boolean did = false;
        for (N n : ns) {
            if (!n.edit) continue;
            String key = keyOf(n.label);
            if (key == null) continue;
            String slot = phase + ":" + key;
            if (filled.contains(slot)) continue;
            if (!n.text.isEmpty() && !n.text.equals(n.label)) { filled.add(slot); continue; } // already has something
            String v = valueOf(key);
            if (v == null || v.isEmpty()) { filled.add(slot); continue; }
            if (key.equals("search") && phase != PRODUCT && phase != CUSTOMER) continue;
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, v);
            n.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            boolean ok = n.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            log("type " + key + " [" + n.label + "] = " + v + (ok ? "" : " (FAILED)"));
            filled.add(slot);
            did = true;
            if (phase >= CUSTOMER) customerTouched = true;
            if (key.equals("search")) {
                if (phase == PRODUCT) productTyped = true;
                pendingPick = phase == PRODUCT ? product : null;
                if (pendingPick == null) { // customer search by phone: pick the row showing the number, if any
                    pendingPick = order.phone9();
                }
                return true;
            }
            if (key.equals("city")) { pendingPick = order.city; return true; }
        }
        return did;
    }

    private boolean hasEmptyKnownField(ArrayList<N> ns) {
        for (N n : ns) {
            if (!n.edit) continue;
            String key = keyOf(n.label);
            if (key == null || key.equals("search")) continue;
            if (filled.contains(phase + ":" + key)) continue;
            String v = valueOf(key);
            if (n.text.isEmpty() && v != null && !v.isEmpty()) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ reading the screen

    private AccessibilityNodeInfo root() {
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && Bubble.isSalla(r.getPackageName().toString())) return r;
            }
        } catch (Exception ignored) {}
        AccessibilityNodeInfo r = svc.getRootInActiveWindow();
        return r != null && r.getPackageName() != null && Bubble.isSalla(r.getPackageName().toString()) ? r : null;
    }

    /** Flattens the screen; a box's label is its hint, or the last words shown before it. */
    private void collect(AccessibilityNodeInfo a, ArrayList<N> out, String[] lastText, int depth) {
        if (a == null || depth > 45 || out.size() > 800) return;
        if (!a.isVisibleToUser()) return;
        String t = a.getText() == null ? "" : a.getText().toString().trim();
        String d = a.getContentDescription() == null ? "" : a.getContentDescription().toString().trim();
        String hint = android.os.Build.VERSION.SDK_INT >= 26 && a.getHintText() != null ? a.getHintText().toString().trim() : "";
        boolean edit = a.isEditable() || (a.getClassName() != null && a.getClassName().toString().contains("EditText"));
        if (edit || !t.isEmpty() || !d.isEmpty()) {
            N n = new N();
            n.node = a;
            n.edit = edit;
            n.text = t;
            n.click = a.isClickable();
            a.getBoundsInScreen(n.r);
            if (edit) {
                String id = a.getViewIdResourceName() == null ? "" : a.getViewIdResourceName();
                n.label = (hint + " " + d + " " + id.substring(id.indexOf('/') + 1).replace('_', ' ') + " " + lastText[0]).trim();
                if (hint.isEmpty() && d.isEmpty() && t.length() > 0 && t.length() < 25 && lastText[0].isEmpty()) n.label = t;
            } else {
                String words = !t.isEmpty() ? t : d;
                n.label = words;
                n.norm = Order.norm(words.replace('\n', ' ').trim());
                if (words.length() < 40) lastText[0] = words;
            }
            out.add(n);
        }
        for (int i = 0; i < a.getChildCount(); i++) collect(a.getChild(i), out, lastText, depth + 1);
    }

    private String signature(ArrayList<N> ns) {
        StringBuilder b = new StringBuilder();
        int k = 0;
        for (N n : ns) if (!n.edit && k++ < 25) b.append(n.norm).append('|');
        return Integer.toHexString(b.toString().hashCode());
    }

    private AccessibilityNodeInfo biggestScrollable(AccessibilityNodeInfo r) {
        AccessibilityNodeInfo best = null;
        int area = 0;
        ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
        st.add(r);
        int guard = 0;
        while (!st.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = st.remove(st.size() - 1);
            if (n == null) continue;
            if (n.isScrollable()) {
                Rect b = new Rect();
                n.getBoundsInScreen(b);
                if (b.width() * b.height() > area) { area = b.width() * b.height(); best = n; }
            }
            for (int i = 0; i < n.getChildCount(); i++) st.add(n.getChild(i));
        }
        return best;
    }

    // ------------------------------------------------------------------ the finger

    private void tap(N n, String why) {
        clicked.add(lastSig + "|" + n.norm);
        AccessibilityNodeInfo c = n.node;
        for (int i = 0; i < 5 && c != null && !c.isClickable(); i++) c = c.getParent();
        boolean ok = c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (!ok) gesture(n.r);
        log("tap " + why + " → \"" + n.label + "\"" + (ok ? "" : " (finger)"));
        idle = 0;
    }

    private void gesture(Rect b) {
        if (b == null || b.isEmpty()) return;
        Path p = new Path();
        p.moveTo(b.exactCenterX(), b.exactCenterY());
        try {
            svc.dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ log

    private static void log(String s) {
        if (LOG.length() > 60000) return;
        LOG.append(s).append('\n');
    }

    private void logScreen(ArrayList<N> ns) {
        log("--- SCREEN " + lastSig + " phase=" + PHASE_NAME[phase]);
        int k = 0;
        for (N n : ns) {
            if (k++ > 120) { log("  …"); break; }
            log("  " + (n.edit ? "[EDIT] label=\"" + n.label + "\" text=\"" + n.text + "\"" : (n.click ? "[BTN] " : "") + "\"" + n.label + "\""));
        }
    }

}
