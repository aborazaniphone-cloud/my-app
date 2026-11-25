package com.aborazan.salla;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The autopilot in the Salla merchant app — reads the screen like a person and taps like a finger,
 * following the steps of a real order:
 *  الطلبات → + طلب جديد → ابحث عن منتج (تيست) → شحن وتوصيل → العنوان الوطني المختصر → شحن مدفوع → سمسا → حفظ
 *  → مدفوع كاملاً → ابحث عن عميل (الجوال) → العميل أو + عميل جديد (الاسم الأول، الأخير، الجوال، حفظ) → إنشاء الطلب.
 * Every screen and every tap goes to a log that can be sent with 📄.
 */
final class Pilot {
    /** the bubble needs a frame to let touches through: every finger stroke starts this much later */
    private static final long THROUGH_MS = 200;

    interface Host { void say(String s); void stopped(String why); /** let a finger tap pass through the bubble */ void passThrough(); }

    private static final String[] STEP_NAME = {
            "فتح طلب جديد", "فتح طلب جديد", "البحث عن المنتج", "اختيار المنتج", "شحن وتوصيل", "العنوان المختصر",
            "اختيار العنوان", "شحن مدفوع", "سمسا", "حفظ العنوان", "التأكد من العنوان", "حالة الدفع",
            "البحث عن العميل", "اختيار العميل", "عميل جديد", "إنشاء الطلب", "التأكد من الطلب", "سمسا مرة ثانية", "تحويل بنكي", "حفظ الدفع", "التأكد من الدفع", "مسح المسودة القديمة", "تأكيد مسح المسودة", "البدء من جديد", "السعر", "الحساب البنكي", "اختيار الحساب", "رفع الإيصال", "اختيار صورة الإيصال", "انتظار رفع الإيصال", "الرجوع لقائمة الطلبات", "رابط الدفع", "عنوان دولي (يدوي)", "اختيار الدولة", "تعبئة العنوان الدولي", "تحديد المدينة على الخريطة", "", "", "", "",
            "البوليصة: البحث عن الطلب", "البوليصة: تحديد الطلب", "البوليصة: إجراءات الطلب", "البوليصة: تغيير حالة الطلب", "البوليصة: تم التنفيذ",
            "البوليصة: نموذج التنفيذ", "البوليصة: انتظار التنفيذ", "البوليصة: طباعة بوليصة الشحن", "البوليصة: قراءة الرابط", "البوليصة: التنزيل",
            "المنتجات: فتح القائمة", "المنتجات: القراءة", "", "", "", "", "", "", "", "",
            "مسودة: تعديل المنتجات", "المنتجات: السعر والكمية", "المنتجات: البحث عن منتج آخر", "المنتجات: اختيار المنتج", "المنتجات: حفظ",
            "العميل: فتح", "العميل: البحث بالجوال", "العميل: اختيار العميل", "العميل: عميل جديد", "العميل: حفظ",
            "العنوان: فتح", "العنوان: طريقة التوصيل", "العنوان: سعر الشحن", "", "", "", "العنوان: حفظ", "الدفع: فتح", "الدفع: الحالة",
            "العنوان الدولي (يدوي)", "الدفع: حفظ", "إغلاق التعديل", "المنتجات: بعد الشحن", "", "", "الفاتورة", "الرجوع من الطباعة"};

    private final AccessibilityService svc;
    private final Host host;
    private final Order order;
    private final String code, mobile;
    /** The product being added now (one of «lines»). */
    private String product;
    /** The products to add, in order: {name in Salla, quantity, unit price to type ("" = Salla's own price)}. */
    private final java.util.List<String[]> lines = new java.util.ArrayList<>();
    private int line;
    private String badItem; // a «الطلب:» line that isn't one of «منتجاتي»
    private boolean addNext;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean running, triedOrdersTab;
    private int step, ticks, wait, scrollsDown, scrollsUp, lastTypedTop;
    private String lastSig = "";
    static final StringBuilder LOG = new StringBuilder();

    Pilot(AccessibilityService svc, Host host, Order order) {
        this.svc = svc;
        this.host = host;
        this.order = order;
        if (!order.intl() && !order.items.isEmpty()) { // the message lists its products («الطلب:»)
            for (Catalog.Match m : Catalog.matchAll(svc, order.items)) {
                if (m.product == null) { badItem = m.item.query; break; }
                String up = m.unitPrice();
                lines.add(new String[]{m.product.name, String.valueOf(m.item.qty), up == null ? "" : up});
            }
        }
        if (lines.isEmpty() || badItem != null) {
            lines.clear(); // the default (or international) product, priced at the order's amount
            boolean amt = Catalog.parse(order.amount) >= 0;
            lines.add(new String[]{order.intl() ? Store.intlProduct(svc) : Store.product(svc), "1", amt && order.needsShipping() ? "" : order.amount});
            if (amt && order.needsShipping()) flexLine = 0; // the amount includes the shipping: the product gets what's left
        } else if (Catalog.parse(order.amount) >= 0) { // the message's amount rules: the last product without a price takes what's left
            for (int i = 0; i < lines.size(); i++) if (lines.get(i)[2].isEmpty()) flexLine = i;
        }
        sallaUnit = new float[lines.size()];
        java.util.Arrays.fill(sallaUnit, -1);
        this.product = lines.get(0)[0];
        this.code = order.shortAddr.trim().toUpperCase(Locale.ROOT);
        this.mobile = order.phone9();
    }

    /** The other job: an order already in Salla → «تم التنفيذ» → its shipping label as a PDF (steps 40–49). */
    private boolean waybill;
    private String wbNo = "";
    private volatile java.io.File wbFile;
    private volatile String wbErr;

    static Pilot waybill(AccessibilityService svc, Host host, Order order, String no) {
        Pilot p = new Pilot(svc, host, order);
        p.waybill = true;
        p.wbNo = no;
        return p;
    }

    /** The order's invoice («طباعة فاتورة الطلب») as a PDF — no status change, no wallet. Same steps as the label. */
    private boolean wbInvoice;
    static Pilot invoice(AccessibilityService svc, Host host, Order order, String no) {
        Pilot p = waybill(svc, host, order, no);
        p.wbInvoice = true;
        return p;
    }
    /** What this job prints: «طباعة بوليصة الشحن» or «طباعة فاتورة الطلب». */
    private String wbTarget() { return wbInvoice ? "طباعة فاتورة الطلب" : "طباعة بوليصة الشحن"; }
    private String wbWhat() { return wbInvoice ? "الفاتورة" : "البوليصة"; }

    /** The downloaded label once the job is done (null otherwise). */
    java.io.File waybillFile() { return wbFile; }

    /** We opened the browser ourselves (the label): Salla being gone is expected. */
    boolean away() { return running && (step == 48 || step == 49 || step == 86); } // the invoice/label in the browser, and backing out of it

    boolean running() { return running; }

    void start() {
        running = true;
        if (waybill) {
            if (wbInvoice) log("=== INVOICE " + new java.util.Date() + " | #" + wbNo + " | " + order.name);
            else { LOG.setLength(0); log("=== WAYBILL " + new java.util.Date() + " | #" + wbNo + " | " + order.name + " | " + order.phone); }
            host.say(wbInvoice ? "🧾 أطلع فاتورة الطلب #" + wbNo + "… لا تلمس الشاشة" : "🤖 أنفّذ الطلب #" + wbNo + " وأطلع البوليصة… لا تلمس الشاشة");
            step = 40;
            h.postDelayed(tick, 1200);
            return;
        }
        if (syncing) {
            LOG.setLength(0);
            log("=== PRODUCTS " + new java.util.Date());
            host.say("🔄 أقرأ منتجاتك من سلة… لا تلمس الشاشة");
            step = 50;
            h.postDelayed(tick, 1200);
            return;
        }
        if (badItem != null) { running = false; host.stopped("⛔ المنتج «" + badItem + "» مو في «منتجاتي». صحّح الرسالة أو حدّث المنتجات"); return; }
        if (order.paid()) receiptName = Receipt.make(svc, order);
        // keep the bubble's WhatsApp lines (🧾 / 📩) from before this run
        StringBuilder keep = new StringBuilder();
        for (String l : LOG.toString().split("\n")) if (l.startsWith("🧾") || l.startsWith("📩")) keep.append(l).append('\n');
        String k = keep.toString();
        if (k.length() > 3000) k = k.substring(k.length() - 3000);
        LOG.setLength(0);
        LOG.append(k);
        if (order.paid()) log("receipt picture: " + receiptName);
        StringBuilder ps = new StringBuilder();
        for (String[] l : lines) ps.append(l[0]).append(" ×").append(l[1]).append(l[2].isEmpty() ? "" : " @" + l[2]).append(" | ");
        log("=== START " + new java.util.Date() + " | " + order.title() + " | " + order.phone + " | " + code + " | products: " + ps);
        host.say("🤖 بدأت… لا تلمس الشاشة");
        h.postDelayed(tick, 1200);
    }

    void stop(String why) {
        if (!running) return;
        saveLog(why);
        if (confirmTaps > 0 && !order.done && !verifyFailed && !why.startsWith("✅")) { // stopped right after confirming: did it go through?
            String no = orderNumber(lastNs);
            if (no != null || findText(lastNs, "تم انشاء الطلب بنجاح") != null || findText(lastNs, "تم تحويل المبلغ") != null) {
                order.done = true;
                if (no != null) order.sallaNo = no;
                order.save(svc);
                why = "✅ تم إنشاء الطلب" + (no != null ? " #" + no : "") + ": " + order.title();
            }
        }
        running = false;
        h.removeCallbacks(tick);
        showKeyboard();
        log("=== STOP at step " + step + " (" + (step < STEP_NAME.length ? STEP_NAME[step] : "?") + "): " + why);
        host.stopped(why);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try { step(); } catch (Exception e) {
                StackTraceElement[] st = e.getStackTrace();
                log("ERR " + e + (st.length > 0 ? " at " + st[0] : "") + (st.length > 1 ? " ← " + st[1] : ""));
            }
            if (running) h.postDelayed(this, 1000);
        }
    };

    private String sigAtStep = "";

    /** Order.norm plus no tashkeel: "مدفوع كاملًا" → "مدفوع كاملا". */
    static String nz(String s) { return Order.norm(s == null ? "" : s).replaceAll("[\u064B-\u0652\u0670]", "").replaceAll("\\s+", " ").trim(); }

    /** Words worth using as a label: real letters or digits, not icon glyphs like "㑑" or "*". */
    private static boolean meaningful(String s) { return s.replaceAll("[^\u0621-\u064AA-Za-z]", "").length() >= 2; } // "+966" or "㑑" are not labels

    /** Where the box we last typed in is NOW (the page scrolls when the keyboard opens). */
    private AccessibilityNodeInfo lastTyped;

    private int typedTop() {
        if (lastTyped != null) {
            try {
                lastTyped.refresh();
                Rect r = new Rect();
                lastTyped.getBoundsInScreen(r);
                if (!r.isEmpty()) return r.top;
            } catch (Exception ignored) {}
        }
        return lastTypedTop;
    }

    private N firstEdit(ArrayList<N> ns) {
        for (N n : ns) if (n.edit) return n;
        return null;
    }

    private void go(int next) {
        log(">> step " + next + " " + (next < STEP_NAME.length ? STEP_NAME[next] : "?"));
        sigAtStep = lastSig;
        step = next;
        stepGen++;
        wait = 0; scrollsDown = 0; scrollsUp = 0; noMove = 0; seekUp = false; settle = false; centerTries = 0;
        wbAt = -10; // the waybill steps' own pause between taps
    }

    // ------------------------------------------------------------------ the steps

    private long holdUntil; // a tap is on its way (page moving first): don't act on the screen till it lands

    private void step() {
        if (System.currentTimeMillis() < holdUntil) return;
        if (step == 48 || step == 49) { browserStep(); return; }
        if (step == 86) { leavePrint(); return; }
        if (step != 32 && step != 33 && step != 34 && step != 35 && step != 79 && (step < 50 || step >= 60) && !dialManual && ++ticks > 420) { stop("طوّلت كثير ووقفت. أرسل السجل 📄"); return; }
        if (step == 28 && pickedReceipt && sallaOnTop()) { log("back in Salla"); pickerPkg = ""; go(29); }
        AccessibilityNodeInfo root = root();
        if (root == null) { if (++wait > (step >= 60 && step <= 85 ? 25 : 8)) stop("ما أشوف تطبيق سلة"); return; } // a system box (battery…) on top: wait it out
        ArrayList<N> ns = new ArrayList<>();
        collect(root, ns, new String[]{""}, 0);
        lastNs = ns;
        posSig = positions(ns);
        String sig = signature(ns);
        if (!sig.equals(lastSig)) { lastSig = sig; logScreen(ns); }
        if (step >= 50 && step < 60) { syncStep(root, ns); return; }

        // "تأكيد الانتقال": never leave the order page half done
        // before a new order starts (or once it's saved) nothing can be lost: leave; in the middle of one: stay
        boolean mayLeave = step <= 1 || staleSheet || step == 30 || step == 31 || (step >= 40 && step < 60); // 60–85 = the order sheet: never throw edits away
        N stay = findText(ns, "البقاء في هذه الصفحة");
        if (stay != null) {
            N leave = findText(ns, "مغادرة هذه الصفحة");
            if (mayLeave && leave != null) { tap(leave, "مغادرة هذه الصفحة"); return; }
            tap(stay, "البقاء في هذه الصفحة");
            return;
        }
        // «تغييرات غير محفوظة» (مغادرة / متابعة التعديل)
        if (findText(ns, "تغييرات غير محفوظه") != null) {
            N leave = button(ns, "مغادرة");
            if (mayLeave && leave != null) { tap(leave, "مغادرة"); return; }
            N keep = findText(ns, "متابعة التعديل");
            int back = step == 65 ? (shipFirst() ? -1 : 64) : step == 70 ? 69 : step == 77 ? (shipFirst() ? 64 : 76) : step == 82 ? 76 : step == 81 ? 80 : -1;
            if (keep != null) {
                tap(keep, "متابعة التعديل");
                if (back > 0) { log("the last tab wasn't saved — saving it again"); saveStage = 0; saveRetries = 0; closedTicks = 0; go(back); }
                return;
            }
        }

        // a Salla error message on screen?
        if (step >= 9 && step < 32 && !order.intl()) {
            N err = findText(ns, "تحديد موقع الشحن");
            if (err != null) { stop("⛔ سلة ما عرفت العنوان المختصر وتبي تحديد الموقع على الخريطة. حدده بيدك وكمّل"); return; }
        }

        // walked off the order page by mistake (home page, or the side menu opened)?
        if (((step >= 4 && step <= 20) || step == 24 || (step >= 32 && step <= 35))
                && (findText(ns, "حياك الله") != null || findText(ns, "الادوات المساعده") != null || findText(ns, "منتج جديد") != null)) {
            stop("⛔ طلعت من صفحة الطلب بالغلط. ارجع للطلب (المسودة) وكمّل بيدك، أو امسحها وأعد المحاولة");
            return;
        }

        // an order's details (or another sheet) left open on top of the orders list: close it first
        if (step <= 1 && sheetCloses < 3 && (findText(ns, "تغيير حالة الطلب") != null
                || (findText(ns, "رقم الطلب") != null && findText(ns, "تاريخ الطلب") != null))) {
            sheetCloses++;
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            acted();
            log("an order sheet is open — pressing back");
            return;
        }

        if (step >= 10 && step <= 16) {
            N tl = findText(ns, "اجمالي الطلب");
            if (tl != null) for (N x : ns) {
                if (x == tl || Math.abs(x.r.centerY() - tl.r.centerY()) > tl.r.height()) continue;
                String d = mathDigits(x.text).replace(",", "").replaceAll("[^0-9.]", "");
                if (d.matches("\\d+(\\.\\d+)?") && !d.equals(order.total)) { order.total = d.replaceAll("\\.0+$", ""); break; }
            }
        }

        if (step >= 40 && step < 60) { waybillStep(ns); return; }

        N n;
        // an edit sheet left open by an earlier run (before this order touched anything): close it, leave its changes, then clear the draft
        if (step <= 2 && !staleDone && anywhere("mobile-edit-tab-products") != null) {
            if (!staleSheet) { staleSheet = true; log("an old edit sheet is open — closing it"); }
            if (++staleTries > 12) { staleDone = true; staleSheet = false; return; }
            if (staleTries % 2 == 1) {
                N x = null;
                for (N y : ns) if (!y.edit && (y.label.equals("إغلاق") || y.norm.equals("اغلاق"))) x = y;
                if (x != null) press(x, "إغلاق نافذة التعديل القديمة");
                else { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); log("back (old edit sheet)"); }
            }
            return;
        }
        if (staleSheet) { staleSheet = false; staleDone = true; log("old edit sheet closed"); if (step == 2) { go(0); return; } }
        switch (step) {
            case 0: // home → orders tab (the one in the bar at the bottom)
                if (isNewDraft(ns)) { // Salla is still on a draft (left open last time): clear it, then start clean
                    if (draftClears < 2) { log("a draft is open — clearing it first"); go(21); return; }
                    stop("سلة مفتوحة على مسودة وما قدرت أمسحها. امسحها بيدك وأعد المحاولة");
                    return;
                }
                n = byId(ns, "add-new");
                if (n == null) n = button(ns, "طلب جديد");
                if (n != null) { tap(n, "طلب جديد"); go(2); return; }
                if (findText(ns, "كل الطلبات") != null) { revealHeader(); go(1); return; } // already on orders, header hidden by scrolling
                if (!triedOrdersTab && (n = lowest(ns, "الطلبات")) != null) { triedOrdersTab = true; tap(n, "الطلبات"); go(1); return; }
                if (++wait > 6) stop("ما لقيت «الطلبات» ولا «طلب جديد»");
                return;

            case 1: // orders list → + طلب جديد
                if (isNewDraft(ns) && draftClears < 2) { log("a draft is open — clearing it first"); go(21); return; }
                if (byId(ns, "add-new") == null && (findText(ns, "حياك الله") != null || findText(ns, "ملخص") != null)) { // still on the home page
                    N tabO = lowest(ns, "الطلبات");
                    if (tabO != null && ++wait % 3 == 1 && homeTabTaps++ < 3) { tap(tabO, "الطلبات (من الرئيسية)"); return; }
                    if (homeTabTaps >= 3 && wait > 10) stop("ما قدرت أنتقل من الرئيسية لـ«الطلبات». افتحها بيدك وأعد المحاولة");
                    return;
                }
                n = byId(ns, "add-new");
                if (n == null) n = button(ns, "طلب جديد");
                if (n != null) { tap(n, "طلب جديد"); go(2); return; }
                // Salla hides its top bar (with «طلب جديد») while the list is scrolled down: scroll back to the top
                if (++wait % 2 == 0) revealHeader();
                if (wait > 12) stop("ما لقيت زر «طلب جديد»");
                return;

            case 2: { // ابحث عن منتج — only once the orders page (with its own search box) is gone
                if (isNewDraft(ns)) { // Salla reopened an unfinished draft (the order sheet) instead of the product list
                    if (draftClears < 2) { log("old draft opened (new order sheet) — clearing it"); go(21); return; }
                    stop("سلة تفتح مسودة قديمة كل مرة. امسحها بيدك وأعد المحاولة");
                    return;
                }
                N addNew = byId(ns, "add-new");
                if (addNew != null) {
                    if (wait == 5 || wait == 10) tap(addNew, "طلب جديد مرة ثانية"); // the page didn't open: press again
                    if (++wait > 14) stop("ضغطت «طلب جديد» وما انفتحت صفحة المنتجات");
                    return;
                }
                // an old draft opens straight on «تعديل الطلب» (إضافة منتج + مسح المسودة) instead of the product search
                if (isOrderPage(ns) && !addingAgain) {
                    if (draftClears < 2) { log("old draft opened — clearing it"); go(21); return; }
                    stop("سلة تفتح مسودة قديمة كل مرة. امسحها بيدك وأعد المحاولة");
                    return;
                }
                n = productSearch(ns);
                if (n != null) { type(n, product, "منتج"); go(3); return; }
                if (++wait > 14) stop("ما لقيت خانة «ابحث عن منتج»");
                return;
            }

            case 3: // tap the product card
                n = valueBelow(ns, product, typedTop());
                if (n != null && wait >= 1) { addingAgain = false; tap(n, "المنتج " + product); go(60); return; }
                if (++wait > 8) stop("ما لقيت المنتج «" + product + "». تأكد إنه موجود وفيه كمية");
                return;

            case 24: { // the product's line: unit price (typed, then «حفظ») and quantity (+ / −); then the next product, or on
                wait++;
                String want = lines.get(line)[2]; // "" = keep Salla's price
                if (addNext) { // this line is done: «إضافة منتج» for the next one
                    N add = findText(ns, "إضافة منتج");
                    if (add == null) { seek("إضافة منتج"); if (wait > 14) stop("ما لقيت «إضافة منتج» للمنتج «" + product + "»"); return; }
                    addNext = false; addingAgain = true;
                    tap(add, "إضافة منتج (" + product + ")");
                    go(2);
                    return;
                }
                N price = null;
                String pk = nz(product);
                for (N x : ns) if (x.edit && x.id.startsWith("editable-input") && nz(x.label).contains(pk) && (price == null || x.r.top < price.r.top)) price = x;
                if (price == null && lines.size() == 1)
                    for (N x : ns) if (x.edit && x.id.startsWith("editable-input") && (price == null || x.r.top < price.r.top)) price = x;
                if (price == null && line == 0 && findText(ns, "ابدأ بإضافة أول منتج") != null) { // Salla didn't take the product: add it again
                    if (++emptyTicks < 4) return;
                    if (productRetries >= 2) { stop("سلة ما ضافت المنتج «" + product + "». أضفه بيدك وكمّل"); return; }
                    N add = findText(ns, "إضافة منتج");
                    if (add != null) {
                        productRetries++; emptyTicks = 0; addingAgain = true;
                        log("the product didn't go in — adding it again (" + productRetries + ")");
                        tap(add, "إضافة منتج"); go(2); return;
                    }
                }
                if (price == null) { // the page may be moving (keyboard closing), or the row is lower: only a long absence counts
                    if (wait % 4 == 3) seek(product);
                    if (!ns.isEmpty() && ++priceMissing > 10)
                        stop("ما لقيت سطر المنتج «" + product + "» في الطلب. كمّله بيدك");
                    return;
                }
                priceMissing = 0;
                if (want.isEmpty() && line == flexLine) { // what's left of the message's amount, after the other products
                    float amt = Catalog.parse(order.amount), others = 0;
                    boolean known = true;
                    for (int i = 0; i < lines.size(); i++) {
                        if (i == line) continue;
                        int q = 1;
                        try { q = Integer.parseInt(lines.get(i)[1]); } catch (Exception ignored) {}
                        float u = lines.get(i)[2].isEmpty() ? sallaUnit[i] : Catalog.parse(lines.get(i)[2]);
                        if (u < 0) { known = false; break; }
                        others += u * q;
                    }
                    int q = 1;
                    try { q = Integer.parseInt(lines.get(line)[1]); } catch (Exception ignored) {}
                    if (known) {
                        float rest = amt - others;
                        log("price for «" + product + "»: " + order.amount + " − " + Order.money(others) + " = " + Order.money(rest) + " (×" + q + ")");
                        if (rest <= 0) {
                            stop("⚠️ المبلغ " + Order.money(amt) + " أقل من سعر المنتجات الثانية في سلة (" + Order.money(others) + ") — ما يبقى شي لـ«" + product + "». صحّح المبلغ أو اكتب سعر كل منتج في الرسالة");
                            return;
                        }
                        float u = rest / Math.max(1, q);
                        u = Math.round(u * 100) / 100f;
                        want = u == Math.rint(u) ? String.valueOf((int) u) : String.format(Locale.US, "%.2f", u);
                        lines.get(line)[2] = want;
                    } else log("a product's Salla price wasn't read — «" + product + "» keeps Salla's price");
                    flexLine = -1;
                }
                if (want.isEmpty() && line < sallaUnit.length && sallaUnit[line] < 0) {
                    float u = Catalog.parse(mathDigits(price.text).replaceAll("[^0-9.]", ""));
                    if (u >= 0) { sallaUnit[line] = u; log("Salla price of «" + product + "»: " + u); }
                }
                boolean same = want.isEmpty() || sameAmount(digits(price.text), want);
                float d = svc.getResources().getDisplayMetrics().density;
                N save = buttonBelow(ns, "حفظ", price.r.top);
                if (save != null && save.r.top > price.r.bottom + 120 * d) save = null; // not the row under the price
                boolean toast = findText(ns, "تم حفظ الطلب بنجاح") != null;
                if (want.isEmpty()) { if (wait >= 2 && save == null) lineDone(ns, price); return; }
                if (same && saveTaps > 0 && (toast || (save == null && wait - priceSaveAt >= 2))) { lineDone(ns, price); return; }
                if (same && save == null && priceTries == 0 && wait >= 2) { log("price already " + price.text); lineDone(ns, price); return; }
                if (wait - priceSaveAt < 2) return; // give the last action time to work
                if (!same) {
                    if (priceTries > 2) { stop("ما قدرت أكتب السعر. اكتب " + want + " للمنتج «" + product + "» واضغط حفظ بيدك وكمّل"); return; }
                    priceTries++;
                    priceSaveAt = wait;
                    type(price, want, "السعر");
                    return;
                }
                if (save == null) { // still typing: tap outside the box so «حفظ» shows
                    if (blurTaps > 3) { stop("كتبت السعر بس ما طلع زر «حفظ». اضغط برا الخانة ثم «حفظ» بيدك وكمّل"); return; }
                    priceSaveAt = wait;
                    tapOutside(ns, price, blurTaps++);
                    return;
                }
                if (saveTaps > 5) { stop("كتبت السعر بس ما قدرت أحفظه. اضغط «حفظ» تحت السعر بيدك وكمّل"); return; }
                if (!safe(save) || (keyboardUp() && save.r.bottom > kbTop())) { // hidden by the keyboard or a bar
                    if (keyboardUp()) { priceSaveAt = wait; tapOutside(ns, price, blurTaps++); return; }
                    if (!ensureVisible(save, "حفظ السعر")) return;
                }
                priceSaveAt = wait;
                if (saveTaps++ < 2) tap(save, "حفظ السعر");
                else clickNode(save, "حفظ السعر (أمر)");
                return;
            }

            case 25: { // paid by bank transfer: the bank account list ("Select dropdown")
                wait++; // no fixed pause: it's on screen already
                N dd = null;
                for (N x : ns) if (x.label.contains("Select dropdown") || x.text.contains("Select dropdown") || x.norm.contains("اختر الحساب")) { dd = x; break; }
                if (dd == null) {
                    if (findText(ns, "تفاصيل التحويل البنكي") == null && wait > 4) { log("no bank details box — going on"); go(27); return; }
                    if (wait > 8) { log("no bank list — going on"); go(27); return; }
                    seek("تفاصيل التحويل البنكي");
                    return;
                }
                if (!center(dd, "الحساب البنكي")) return;
                beforeList.clear();
                for (N x : ns) beforeList.add(x.norm + "@" + x.r.left);
                ddTop = dd.r.top;
                tap(dd, "قائمة الحساب البنكي");
                go(26);
                return;
            }

            case 26: { // pick the merchant's account (إعدادات متجري), else the first one that showed up
                if (++wait < 2) return;
                N pick = null;
                String want = nz(Store.bank(svc));
                if (!want.isEmpty()) for (N x : ns)
                    if (!x.edit && x.norm.contains(want) && !beforeList.contains(x.norm + "@" + x.r.left) && !inBar(x) && !inHeader(x) && (pick == null || x.r.top < pick.r.top)) pick = x;
                if (pick != null) { pressFixed(pick, "الحساب البنكي «" + pick.label + "»"); go(27); return; }
                if (!want.isEmpty() && wait < 4) return; // give the list a moment to show the named account
                if (!want.isEmpty()) log("bank «" + want + "» not in the list — taking the first account");
                for (N x : ns) {
                    if (x.edit || x.norm.isEmpty() || !meaningful(x.norm) || beforeList.contains(x.norm + "@" + x.r.left)) continue;
                    if (inBar(x) || inHeader(x)) continue;
                    if (x.norm.toLowerCase().contains("select") || x.norm.contains("ابحث") || x.norm.contains("اختر")) continue;
                    if (pick == null || x.r.top < pick.r.top) pick = x;
                }
                if (pick != null) {
                    pressFixed(pick, "الحساب البنكي «" + pick.label + "»"); // a pop-up list: the page under it doesn't move
                    go(27);
                    return;
                }
                if (wait == 4 || wait == 8) { N dd = null; for (N x : ns) if (x.label.contains("Select dropdown")) dd = x; if (dd != null) tap(dd, "قائمة الحساب البنكي مرة ثانية"); }
                if (wait > 10) stop("فتحت قائمة الحساب البنكي وما عرفت الخيارات. اختر الحساب بيدك وكمّل، وأرسل السجل 📄");
                return;
            }

            case 27: { // receipt: «رفع»
                wait++; // no fixed pause: it's on screen already
                if (receiptName == null) { stop("ما قدرت أسوي صورة الإيصال. ارفع أي صورة بيدك وكمّل"); return; }
                if (uploadRetries > 0 && wait < 3) return; // let the removed picture go first
                N up = null;
                for (N x : ns) if (!x.edit && (x.norm.equals("رفع") || x.norm.contains("لم يتم اختيار اي ملف"))) { if (up == null || x.norm.equals("رفع")) up = x; }
                if (findText(ns, "Error during upload") != null) { uploadFailed(); return; }
                if (up == null) {
                    if (wait > 8 && uploadRetries > 0) { uploadFailed(); return; } // the failed picture is still there: never save the payment without it
                    if (wait > 8) { log("no upload button — going on"); go(80); return; }
                    seek("رفع");
                    return;
                }
                if (!center(up, "رفع")) return;
                tap(up, "رفع الإيصال");
                go(28);
                return;
            }

            case 28: { // the picker (another app): our receipt is the newest picture
                wait++;
                if (Bubble.isSalla(pickerPkg) || pickerPkg.isEmpty()) {
                    if (wait == 5) { N up = button(ns, "رفع"); if (up != null) clickNode(up, "رفع (أمر)"); }
                    if (wait > 10) stop("ضغطت «رفع» وما انفتح اختيار الصور. ارفع الإيصال بيدك وكمّل");
                    return;
                }
                if (wait < 2) return;
                // a confirm button some pickers show after choosing
                N done = null;
                for (N x : ns) {
                    if (x.edit) continue;
                    String w = x.norm.toLowerCase(Locale.ROOT).replaceAll("[()\\d\\s]+", " ").trim(); // "Add (1)" → "add"
                    if (w.equals("add") || w.equals("done") || w.equals("select") || w.equals("اضافه") || w.equals("تم") || w.equals("تحديد"))
                        done = x;
                }
                if (pickedReceipt && done != null) {
                    if (wait - addAt < 3) return; // one press, then give it time
                    addAt = wait;
                    // the picker has no Salla bars: press it right where it is, no dragging
                    boolean f = gesture(done.r.exactCenterX(), done.r.exactCenterY());
                    if (!f || addTaps >= 1) clickNode(done, "تأكيد الصورة (أمر)");
                    addTaps++;
                    log("tap تأكيد الصورة «" + done.label + "» at " + done.r.centerX() + "," + done.r.centerY() + " (finger)");
                    return;
                }
                if (pickedReceipt) { // chosen? the picker shows «Add (1)» / «View selected»; if nothing after 3 s, choose again
                    if (findText(ns, "View selected") != null || findText(ns, "عرض المحدد") != null) return;
                    if (wait - addAt < 3) return;
                    if (pickTries >= 3) { stop("ما قدرت أختار صورة الإيصال. اختر أول صورة واضغط Add بيدك، وكمّل"); return; }
                    log("receipt not selected yet — choosing it again");
                    pickedReceipt = false;
                }
                // the grid jumps while it says «Getting all your photos»: wait till it's loaded and still
                String sigNow = positions(ns);
                boolean loading = findText(ns, "Getting all your photos") != null || findText(ns, "جار") != null;
                boolean still = sigNow.equals(pickerSig);
                pickerSig = sigNow;
                if ((loading || !still) && wait < 10) return;
                N img = null;
                for (N x : ns) if (x.norm.contains(nz(receiptName)) || x.label.contains(receiptName)) { img = x; break; }
                if (img == null) img = firstThumb(ns);
                if (img == null) {
                    if (wait > 10) stop("انفتح اختيار الصور وما عرفت الصور. اختر صورة الإيصال (أحدث صورة) بيدك");
                    return;
                }
                pickTries++;
                if (pickTries == 1) {
                    boolean f = gesture(img.r.exactCenterX(), img.r.exactCenterY()); // no dragging in the picker either
                    if (!f) clickNode(img, "صورة الإيصال (أمر)");
                    log("tap صورة الإيصال «" + img.label + "» at " + img.r.centerX() + "," + img.r.centerY());
                } else {
                    clickNode(img, "صورة الإيصال (أمر) try " + pickTries); // the picker is a normal Android screen: a click works
                }
                addAt = wait;
                pickedReceipt = true;
                return;
            }

            case 29: { // back in Salla: wait for the upload to finish
                wait++;
                if (findText(ns, "Error during upload") != null || findText(ns, "tap to retry") != null) {
                    // Salla failed to upload: its own «tap to retry» first (twice, waiting longer each time), then remove and pick again
                    if (wait < 3 + uploadRetries * 2) return; // a little longer each time; no rush
                    if (uploadRetries >= 4) { uploadFailed(); return; }
                    if (retryTaps < 2) {
                        N rt = null;
                        for (N x : ns) if (!x.edit && (x.label.contains("tap to retry") || x.label.contains("Error during upload"))) { rt = x; break; }
                        if (rt != null) {
                            retryTaps++; uploadRetries++;
                            log("upload failed (" + uploadRetries + ") — pressing Salla's «tap to retry»");
                            clickNode(rt, "tap to retry");
                            wait = -4 - retryTaps * 3; // give the new upload a longer while
                            return;
                        }
                    }
                    N rm = null;
                    for (N x : ns) if (!x.edit && (x.norm.equalsIgnoreCase("remove") || x.label.toLowerCase(Locale.ROOT).contains("remove") || x.norm.equals("حذف") || x.norm.equals("ازاله"))) { rm = x; break; }
                    if (rm == null && wait < 10 + uploadRetries * 2) return; // the ✕ shows a moment later
                    if (rm == null) { uploadFailed(); return; } // nothing to remove it with: picking again only stacks a 2nd failure
                    uploadRetries++;
                    log("upload failed (" + uploadRetries + ") — removing the picture and uploading it again");
                    if (rm != null) clickNode(rm, "حذف الصورة الفاشلة");
                    pickedReceipt = false; pickTries = 0; addTaps = 0; addAt = -10; pickerSig = "";
                    go(27);
                    return;
                }
                boolean uploaded = findText(ns, "upload complete") != null || findText(ns, "Upload complete") != null
                        || findText(ns, "اكتمل الرفع") != null || findText(ns, "تم الرفع") != null
                        || findText(ns, "لم يتم اختيار اي ملف") == null;
                if (uploaded && wait >= 3) { log("receipt uploaded"); saveStage = 0; go(80); return; }
                if (wait > 15) { log("upload not confirmed — going on"); saveStage = 0; go(80); }
                return;
            }

            case 31: { // not paid: copy the payment link from «إجراءات الطلب» for the WhatsApp message
                wait++;
                if (wait > 24) { log("payment link: gave up"); go(30); return; }
                if (wait - linkAt < 2) return;
                if (linkPhase == 0) {
                    N act = null;
                    for (N x : ns) if (x.id.startsWith("dropdown") && (act == null || x.r.top < act.r.top)) act = x;
                    if (act == null) for (N x : ns) if (x.norm.equals("ቯ")) { act = x; break; }
                    if (act == null) { if (wait > 6) { log("payment link: no actions button"); go(30); } return; }
                    beforeList.clear();
                    for (N x : ns) beforeList.add(x.norm + "@" + x.r.left);
                    tap(act, "إجراءات الطلب");
                    linkPhase = 1; linkAt = wait;
                    return;
                }
                if (linkPhase == 1) {
                    StringBuilder items = new StringBuilder();
                    N pick = null;
                    for (N x : ns) {
                        if (x.edit || x.norm.isEmpty() || beforeList.contains(x.norm + "@" + x.r.left)) continue;
                        items.append('«').append(x.label).append("» ");
                        if (x.norm.equals(nz("نسخ رابط الدفع"))) pick = x; // never «إرسال رابط الدفع» (Salla would message the customer itself)
                        else if (pick == null && x.norm.contains("نسخ") && x.norm.contains("رابط")) pick = x;
                    }
                    log("order actions: " + items.toString().trim());
                    if (pick == null) {
                        if (wait > 8) { log("payment link: not in the menu"); svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); go(30); }
                        return;
                    }
                    clipBefore = Order.prefs(svc).getLong("clipAt", 0);
                    tap(pick, "«" + pick.label + "»");
                    linkPhase = 2; linkAt = wait;
                    return;
                }
                if (linkPhase == 2) { // the link may be shown on screen; otherwise it went to the clipboard
                    String url = findUrl(ns);
                    if (url != null) { gotLink(url); return; }
                    svc.startActivity(new android.content.Intent(svc, ClipActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    log("reading the copied link");
                    linkPhase = 3; linkAt = wait;
                    return;
                }
                // phase 3: what ClipActivity read
                String c = Order.prefs(svc).getString("clip", "");
                if (Order.prefs(svc).getLong("clipAt", 0) > clipBefore) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://\\S+").matcher(c);
                    if (m.find()) { gotLink(m.group()); return; }
                    log("clipboard had no link: " + (c.length() > 60 ? c.substring(0, 60) : c));
                    if (linkTries++ < 1) { log("payment link: trying «نسخ رابط الدفع» again"); linkPhase = 0; linkAt = wait; return; }
                    go(30);
                    return;
                }
                if (wait - linkAt > 4) { log("payment link: clipboard not read"); go(30); }
                return;
            }

            case 30: { // the order is in: close its sheet, then the «الطلبات» tab, so Salla is ready for the next order
                wait++;
                if (byId(ns, "add-new") != null || button(ns, "طلب جديد") != null) {
                    // the order was seen created (step 16): no checking the list — it lags behind
                    if (findText(ns, "تغيير حالة الطلب") == null) { log("orders list ready"); stop(doneMsg); return; }
                }
                if (wait > 24) { log("orders list not reached — the order is created anyway"); stop(doneMsg); return; }
                if (wait - backAt < 2) return;
                if (findText(ns, "تغيير حالة الطلب") != null && backs < 3) { // the order sheet covers everything, tabs included
                    backs++; backAt = wait;
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    acted();
                    log("back (close the order sheet)");
                    return;
                }
                N tab = lowest(ns, "الطلبات");
                if (tab != null && tabTaps < 3) { tabTaps++; backAt = wait; tap(tab, "تبويب الطلبات"); return; }
                return;
            }

            case 4: // الشحن: شحن وتوصيل — but first: is this an old draft Salla reopened?
                if (!draftCleared && looksLikeOldDraft(ns)) { log("old draft found"); go(21); return; }
                wait++;
                if (!order.needsShipping()) { // pickup / no national address → «لا يتطلب شحن», no address section at all
                    n = findText(ns, "لا يتطلب شحن");
                    if (n != null) { if (choose(ns, n, "لا يتطلب شحن")) { noShipping = true; go(10); } return; }
                    seek("لا يتطلب شحن");
                    return;
                }
                n = findText(ns, "شحن وتوصيل");
                if (n != null) { if (choose(ns, n, "شحن وتوصيل")) go(order.intl() ? 35 : 5); return; } // Gulf: the map search first (it sets the country too)
                seek("شحن وتوصيل");
                return;

            case 33: { // a Gulf address: «اختر الدولة» → the order's country
                wait++;
                if (wait < 2) return; // the shipping form is opening
                N lbl = findText(ns, "اختر الدولة");
                N dd = null; // the dropdown under the label: «السعودية»
                if (lbl != null) for (N x : ns)
                    if (!x.edit && x != lbl && !x.norm.trim().equals("*") && !x.norm.trim().isEmpty() && x.r.top > lbl.r.top + 20 && x.r.top < lbl.r.top + 260 && (dd == null || x.r.top < dd.r.top)) dd = x;
                if (dd != null && isCountry(dd)) { log("country chosen: " + dd.label); go(mapSet ? 34 : 35); return; }
                if (wait > 50) { log("country picker: couldn't do it — by hand"); go(32); return; }
                // Salla filled a Saudi national address (the map moved): «تعديل العنوان» brings the country box back
                N edit = findText(ns, "تعديل العنوان");
                if (lbl == null && edit != null && editTaps < 3 && wait - countryAt >= 3) {
                    if (!ensureVisible(edit, "تعديل العنوان")) return;
                    editTaps++; tap(edit, "تعديل العنوان (عنوان سعودي تعبّى من الخريطة)"); countryAt = wait; return;
                }
                if (countryTaps > 0 && wait - countryAt >= 2) { // the list is open (or should be)
                    N row = null;
                    for (N x : ns) if (!x.edit && x != dd && x.norm.length() < 40 && isCountry(x)) { row = x; break; }
                    if (row != null) { if (!ensureVisible(row, "الدولة")) return; tap(row, "الدولة " + row.label); countryAt = wait; return; }
                    if (!countryTyped) for (N x : ns) {
                        if (!x.edit) continue;
                        String l = nz(x.label);
                        boolean under = dd != null && x.r.top >= dd.r.bottom - 10 && x.r.top < dd.r.bottom + 320;
                        if (under || l.contains("بحث") || l.contains("search")) { type(x, order.country, "بحث الدولة"); countryTyped = true; countryAt = wait; return; }
                    }
                }
                if (lbl == null) { if (countryTaps == 0 && edit == null) seek("اختر الدولة"); return; }
                if (dd != null && (countryTaps == 0 || wait - countryAt > 6) && countryTaps < 3) {
                    if (!ensureVisible(dd, "اختر الدولة")) return;
                    countryTaps++; countryTyped = false; tap(dd, "اختر الدولة («" + dd.label + "»)"); countryAt = wait;
                }
                return;
            }

            case 35: { // the map must point inside that country (SMSA refuses otherwise): search «الدوحة» in the map box, pick it
                wait++;
                if (wait < 2) return;
                String city = order.city.isEmpty() ? capital(order.dial) : order.city;
                String q = mapTries < 2 ? city + " " + order.country : englishCity(order.dial) + " " + english(order.dial); // «الدوحة قطر»
                N box = null; // the search box over the map («بيانات الشحن» / «ابحث عن عنوان»)
                for (N x : ns) if (x.edit) { String l = nz(x.label); if (l.contains("بيانات الشحن") || l.contains("ابحث عن عنوان") || l.contains("عنوانك")) { box = x; break; } }
                if (box == null) {
                    if (wait > 20) { log("map search box not found — going on"); mapSet = true; go(34); return; }
                    seek("بيانات الشحن");
                    return;
                }
                if (!mapTyped) {
                    if (!ensureVisible(box, "بحث الخريطة")) return;
                    type(box, q, "بحث الخريطة"); mapTyped = true; mapAt = wait; mapTries++; return;
                }
                if (wait - mapAt < 2) return;
                N sug = null; // the suggestion naming the city AND the country («الدوحة، قطر») — never one in Saudi Arabia
                for (N x : ns) {
                    if (x.edit || x.norm.length() > 150) continue;
                    String t = x.norm;
                    boolean cityOk = t.contains(nz(city)) || t.contains(englishCity(order.dial).toLowerCase(Locale.ROOT));
                    boolean countryOk = t.contains(nz(order.country)) || t.contains(english(order.dial));
                    if (cityOk && countryOk && !t.contains("السعوديه") && !t.contains("saudi") && !t.contains("اختر") && (sug == null || x.r.top < sug.r.top)) sug = x;
                }
                if (sug != null) { // pressed where it is (the keyboard is up: the page can't move, so no dragging toward it)
                    pressFixed(sug, "الخريطة: " + sug.label); acted(); mapSet = true; log("map set to " + q);
                    countryTaps = 0; countryTyped = false; editTaps = 0; go(33); return; // the country again: picking a place may reset it
                }
                if (wait - mapAt > 6) {
                    if (mapTries < 3) { mapTyped = false; log("no suggestion for «" + q + "» — again"); return; }
                    log("map: no suggestion — going on"); mapSet = true; go(34);
                }
                return;
            }

            case 34: { // the city (a list like the country), then the street and building boxes; then the courier and حفظ
                wait++;
                if (wait < 2) return;
                if (wait == 2) for (N x : ns) if (x.edit) log("  box [" + x.label + "] = " + x.text);
                if (!citySet) {
                    N clbl = findText(ns, "اختر المدينة");
                    N cb = null; // the city dropdown under its label
                    if (clbl != null) for (N x : ns)
                        if (!x.edit && x != clbl && !x.norm.trim().equals("*") && !x.norm.trim().isEmpty() && x.r.top > clbl.r.top + 20 && x.r.top < clbl.r.top + 260 && (cb == null || x.r.top < cb.r.top)) cb = x;
                    String want = order.city.isEmpty() ? capital(order.dial) : order.city;
                    if (cb != null && !cb.norm.contains("اختر المدينه") && !cb.norm.contains("جاري التحميل")) { citySet = true; log("city chosen: " + cb.label); return; }
                    if (wait > 40) { log("city: couldn't choose it — by hand"); host.say("🌍 اختر المدينة (" + want + ") وكمّل العنوان واضغط «حفظ»، وأنا أكمل بعدها"); go(32); return; }
                    if (cb != null && cb.norm.contains("جاري التحميل")) return; // the cities are loading
                    if (cityTaps > 0 && wait - cityAt >= 2) {
                        N row = null;
                        for (N x : ns) {
                            if (x.edit || x == cb || x.norm.length() > 40) continue;
                            String t = x.norm.replaceAll("[^\\p{L} ]", " ").replaceAll("\\s+", " ").trim();
                            if (t.equals(nz(want)) || t.equals("doha") || t.startsWith(nz(want) + " ")) { row = x; break; }
                        }
                        if (row != null) { if (!ensureVisible(row, "المدينة")) return; tap(row, "المدينة " + row.label); cityAt = wait; return; }
                        if (!cityTyped) for (N x : ns) {
                            if (!x.edit) continue;
                            String l = nz(x.label);
                            boolean under = cb != null && x.r.top >= cb.r.bottom - 10 && x.r.top < cb.r.bottom + 320;
                            if (under || l.contains("بحث") || l.contains("search")) { type(x, want, "بحث المدينة"); cityTyped = true; cityAt = wait; return; }
                        }
                    }
                    if (cb != null && (cityTaps == 0 || wait - cityAt > 6) && cityTaps < 3) {
                        if (!ensureVisible(cb, "اختر المدينة")) return;
                        cityTaps++; cityTyped = false; tap(cb, "اختر المدينة"); cityAt = wait;
                    } else if (cb == null && clbl == null && cityTaps == 0) seek("اختر المدينة");
                    return;
                }
                for (N x : ns) {
                    if (!x.edit || x.r.top < headerBottom()) continue;
                    String l = nz(x.label);
                    String key = null, v = null;
                    if (l.contains("بريدي") || l.contains("postal") || l.contains("zip")) { key = "zip"; v = "00000"; }
                    else if (l.contains("المبني") || l.contains("المبنى") || l.contains("building")) { key = "bld"; v = intlPart("(?i)(?:house|villa|building|bldg|منزل|بيت|فيلا|مبنى|مبني)\\s*(?:no\\.?|#|رقم)?\\s*(\\d+)", "1"); }
                    else if (l.contains("الاضافي") || l.contains("additional")) { key = "add"; v = "0"; }
                    else if (l.contains("الشارع") || l.contains("street")) { key = "st"; v = shortStreet(); }
                    else if (l.contains("وصف العنوان") || l.contains("description")) { key = "desc"; v = shortStreet(); }
                    else if (l.contains("الحي") || l.contains("district") || l.contains("zone")) { key = "zone"; v = englishZone(); } // Salla wants it in English only
                    if (key == null || intlFilled.contains(key) || v == null || v.isEmpty()) continue;
                    if (!ensureVisible(x, "خانة " + key)) return;
                    intlFilled.add(key);
                    type(x, v, "عنوان دولي: " + key);
                    return;
                }
                if (wait < 5) return;
                if (!intlFilled.contains("st") || !intlFilled.contains("bld")) { // the boxes are further down: go and find them
                    if (wait > 40) { log("international address boxes not found — by hand"); host.say("🌍 عبّ الشارع ورقم المبنى (بالإنجليزي) واضغط «حفظ»، وأنا أكمل بعدها"); go(32); return; }
                    seek(!intlFilled.contains("st") ? "الشارع" : "رقم المبنى");
                    return;
                }
                log("international address boxes filled: " + intlFilled);
                go(7); // سمسا → شحن مدفوع → حفظ
                return;
            }

            case 32: { // a Gulf address (no Saudi short code): filled in by hand; we wait for it to be saved, then carry on
                wait++;
                if (wait == 1) log("international address (" + order.country + ") — waiting for it to be filled in by hand: " + order.district);
                if (wait == 1 || wait % 25 == 0)
                    host.say("🌍 عنوان دولي (" + order.country + "): اختر الدولة وعبّ العنوان واختر الشحن واضغط «حفظ»، وأنا أكمل بعدها");
                boolean open = byId(ns, "form-address_form-submit-button") != null || anywhere("form-address_form-submit-button") != null;
                if (open) intlFormSeen = true;
                if (wait >= 3 && !open && (addressSaved(ns) || anywhereText("مدة الشحن"))) { // the saved summary («سمسا … مدة الشحن»), not just a folded section
                    log("international address saved by hand");
                    for (N x : ns) if (!x.edit && x.norm.length() < 120 && (x.norm.contains("مده الشحن") || x.norm.contains(","))) log("  shipping summary: " + x.label);
                    go(11); return;
                }
                if (wait > 900) stop("ما انحفظ العنوان الدولي خلال ١٥ دقيقة. احفظه وكمّل بيدك");
                return;
            }

            case 5: // العنوان الوطني المختصر
                n = null;
                if (sheetAddress) { // the new sheet: the search box at the top (right above «العنوان المختصر يجب…») gives the suggestions
                    N hint = findText(ns, "العنوان المختصر يجب");
                    if (hint != null) for (N x : ns) if (x.edit && x.r.bottom <= hint.r.top + 40 && (n == null || x.r.bottom > n.r.bottom)) n = x;
                }
                if (n == null) n = edit(ns, "ادخل الرمز المختصر", "ابحث عن عنوانك", "الوطني المختصر");
                if (n != null && retypeCode && !n.text.trim().isEmpty()) { type(n, "", "مسح العنوان المختصر"); retypeCode = false; wait = 0; return; }
                if (n != null && wait >= 1) { retypeCode = false; type(n, code, "العنوان المختصر"); sugTaps = 0; go(6); return; }
                if (n != null) { wait++; return; } // let the shipping form open fully
                seek("العنوان الوطني المختصر");
                return;

            case 6: // pick the suggestion, then wait for Salla to fill the address and load the couriers
                if (sheetAddress && formLost()) { redoAddress(); return; }
                if (addressResolved(ns)) { log("address resolved"); go(7); return; }
                n = suggestion(ns);
                if (sheetAddress && n == null && pickedSuggestion && wait >= 6 && anywhereText("لا توجد طرق شحن")) { // the pick didn't take
                    if (++addressRedos > 3) { stop("سلة ما قبلت العنوان المختصر " + code + ". اختره بيدك وكمّل"); return; }
                    log("no couriers after the pick — typing the short address again (" + addressRedos + ")");
                    pickedSuggestion = false; retypeCode = true; go(5); return;
                }
                if (n != null && sheetAddress && wait % 3 == 1 && sugTaps++ % 2 == 0) { clickNode(n, "اقتراح " + code); pickedSuggestion = true; wait++; return; } // no finger: buttons/keyboard can't get in the way
                if (n != null && wait % 3 == 1) {
                    // with the keyboard up, the sheet's «حفظ / إلغاء تعديلات العنوان» sit over the list: never tap them
                    int btn = Integer.MAX_VALUE;
                    for (N b : ns) if (!b.edit && (b.norm.contains("الغاء تعديلات العنوان") || b.norm.contains("حفظ تعديلات العنوان")) && b.r.top > n.r.top - 10) btn = Math.min(btn, b.r.top);
                    if (btn < n.r.bottom) {
                        if (btn - n.r.top >= 40) { gesture(n.r.centerX(), n.r.top + (btn - n.r.top) / 2f); log("tap اقتراح " + code + " above the sheet buttons"); pickedSuggestion = true; }
                        else { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); log("keyboard down — the buttons cover the suggestion"); }
                    } else { tap(n, "اقتراح " + code); pickedSuggestion = true; }
                }
                if (++wait > 14) stop("⛔ سلة ما لقت العنوان المختصر " + code + ". تأكد منه أو حدد الموقع بيدك");
                return;

            case 7: // سمسا (Salla shows the couriers once the address is known)
                n = smsa(ns);
                if (n == null && sheetAddress && formLost()) { redoAddress(); return; }
                if (n != null) { if (choose(ns, n, Store.carrier(svc))) { saveStage = 0; if (step >= 60 || sheetAddress) go(72); else go(76); } return; }
                if (++wait < 3) return;
                if (order.intl() && wait > 15) { log("no SMSA for this address — by hand"); go(32); return; }
                seek(Store.carrier(svc));
                return;

            case 8: // شحن مدفوع — Salla picks "شحن مجاني" by itself, so this comes after the courier
                if (++wait < 2) return;
                n = findText(ns, "شحن مدفوع");
                if (n != null) { if (choose(ns, n, "شحن مدفوع")) go(17); return; }
                seek("شحن مدفوع");
                return;

            case 17: // سمسا again, in case choosing paid shipping cleared it
                if (++wait < 2) return;
                n = smsa(ns);
                if (n != null && !choose(ns, n, Store.carrier(svc) + " مرة ثانية")) return;
                go(9);
                return;

            case 9: // حفظ (the address form)
                if (addressSaved(ns)) { log("address already saved"); go(afterAddress); return; }
                n = byId(ns, "form-address_form-submit-button");
                if (n == null) n = buttonBelow(ns, "حفظ", typedTop() - 50);
                if (n == null) n = button(ns, "حفظ");
                if (n != null) {
                    // bring it into the clear FIRST and tap only then — a tap scheduled after a scroll was dropped once we moved on
                    if (!ensureVisible(n, "حفظ العنوان")) { if (++wait > 8) { tap(n, "حفظ العنوان"); go(10); } return; }
                    tap(n, "حفظ العنوان"); go(10); return;
                }
                android.graphics.Rect off = anywhere("form-address_form-submit-button");
                if (off != null) { // the form is open but scrolled out of sight: move toward it
                    boolean up = off.centerY() > svc.getResources().getDisplayMetrics().heightPixels / 2;
                    nudge(up); log("address «حفظ» is off screen — moving the page " + (up ? "up" : "down"));
                    if (++wait > 12) stop("ما قدرت أوصل لزر «حفظ» العنوان. احفظه بيدك");
                    return;
                }
                seek("حفظ");
                return;

            case 10: { // saving takes a few seconds: wait for the form to fold into its summary
                wait++;
                if (noShipping) { if (wait >= 2) go(11); return; }
                boolean formOpen = byId(ns, "form-address_form-submit-button") != null || anywhere("form-address_form-submit-button") != null;
                if (addressSaved(ns) || (wait >= 3 && !formOpen && (!order.intl() || anywhereText("مدة الشحن")))) { log("address saved"); go(afterAddress); return; }
                if (wait >= 6 && formOpen && !addressSaved(ns)) {
                    if (saveTries < 2) { saveTries++; log("address not saved yet — pressing حفظ again (" + saveTries + ")"); go(9); return; }
                    if (order.intl()) { log("international address not saved — something is missing; by hand"); host.say("🌍 كمّل خانات العنوان الناقصة واضغط «حفظ»، وأنا أكمل بعدها"); go(32); return; }
                    stop("ما قدرت أحفظ العنوان (زر «حفظ» حق الشحن). احفظه بيدك وكمّل");
                    return;
                }
                if (wait > 14) {
                    if (order.intl()) { log("international address: no saved summary — by hand"); host.say("🌍 تأكد من العنوان واضغط «حفظ»، وأنا أكمل بعدها"); go(32); return; }
                    log("address form closed — going on"); go(afterAddress);
                }
                return;
            }

            case 11: { // الدفع
                if (order.paid()) { paidStep(ns); return; }
                // غير مدفوع — confirmed only when "طريقة الدفع" opens under it
                if (findText(ns, "طريقة الدفع") != null || findText(ns, "تحويل بنكي") != null) { log("غير مدفوع chosen"); go(18); return; }
                n = findText(ns, "غير مدفوع");
                if (n != null) {
                    if (wait % 3 == 0) {
                        if (payAttempt > 5) { stop("ما قدرت أختار «غير مدفوع». أرسل السجل 📄"); return; }
                        if (!center(n, "غير مدفوع")) { wait++; return; }
                        radioTry(n, payAttempt++, "غير مدفوع");
                    }
                    wait++;
                    return;
                }
                if (scrollsDown + scrollsUp == 0 && !noShipping) seekUp = true; // payment sits above where the address leaves the page
                seek("غير مدفوع");
                return;
            }

            case 18: { // طريقة الدفع: تحويل بنكي — a tick box; Salla's «حفظ» under it lights up once a method is ticked
                if (++wait < 2) return; // the list opens after "غير مدفوع"
                if (!order.paid()) { unpaidMethods(ns); return; }
                n = findText(ns, "تحويل بنكي");
                if (n == null) { seek("تحويل بنكي"); return; }
                paymentTop = n.r.bottom;
                if (order.paid() && findText(ns, "تفاصيل التحويل البنكي") != null) { log("تحويل بنكي chosen (details opened)"); go(25); return; }
                if (order.paid() && tickAttempt > 0 && radioChecked(n)) { log("تحويل بنكي checked"); go(25); return; }
                N save = buttonBelow(ns, "حفظ", n.r.top);
                if (tickAttempt == 0) {
                    payCheckable = save != null && !save.enabled; // we can tell ticked from not ticked
                    log("payment حفظ " + (save == null ? "not seen" : save.enabled ? "enabled" : "disabled"));
                }
                if (tickAttempt > 0 && (!payCheckable || (save != null && save.enabled))) { log("تحويل بنكي ticked"); go(19); return; }
                if ((wait - 2) % 3 == 0) { // 3 s apart: a slow page must not get a second tap that unticks it
                    if (tickAttempt > 4) { stop("ما قدرت أختار «تحويل بنكي». أرسل السجل 📄"); return; }
                    if (!center(n, "تحويل بنكي")) return;
                    tickTry(n, tickAttempt++);
                }
                return;
            }

            case 19: // حفظ under the payment methods
                wait++; // no fixed pause: it's on screen already
                { // the page may have moved since: find the payment box again by «تحويل بنكي»
                    N anchor = findText(ns, "تحويل بنكي");
                    if (anchor == null) anchor = findText(ns, "تفاصيل التحويل البنكي");
                    if (anchor == null) anchor = findText(ns, "Upload complete");
                    if (anchor == null) for (N x : ns) if (x.label.contains("Select dropdown")) { anchor = x; break; }
                    if (anchor != null) paymentTop = anchor.r.top;
                    n = anchor == null ? null : buttonBelow(ns, "حفظ", anchor.r.top);
                    if (n != null) {
                        // in the clear already → press it; only move the page when it's under a bar
                        if (!safe(n) && !center(n, "حفظ الدفع")) return;
                        tap(n, "حفظ الدفع"); go(20); return;
                    }
                    if (anchor == null && scrollsDown + scrollsUp == 0) seekUp = true; // the payment box is above the customer part
                    seek(anchor == null ? "تحويل بنكي" : "حفظ الدفع");
                }
                return;

            case 20: { // the payment box folds up once saved; if not, press its حفظ again (finger, then click)
                wait++;
                N method = findText(ns, "تحويل بنكي");
                if (method == null && wait >= 2) { log("payment saved"); go(12); return; }
                if (method != null && (wait == 4 || wait == 8)) {
                    N save = buttonBelow(ns, "حفظ", method.r.top);
                    if (save != null) {
                        if (wait == 4) tap(save, "حفظ الدفع مرة ثانية");
                        else clickNode(save, "حفظ الدفع (أمر)");
                    }
                }
                if (wait > 12) { log("payment box still open — going on"); go(12); }
                return;
            }

            case 21: // «مسح المسودة» in the bottom bar
                n = button(ns, "مسح المسودة");
                if (n != null) { tap(n, "مسح المسودة"); go(22); return; }
                if (++wait > 6) stop("في مسودة قديمة وما قدرت أمسحها. امسحها بيدك وأعد المحاولة");
                return;

            case 22: { // the dialog: «هل تريد مسح هذه المسودة؟» → مسح المسودة
                wait++;
                N confirm = null;
                if (findText(ns, "هل تريد مسح هذه المسوده") != null || findText(ns, "مسح هذه المسوده") != null)
                    for (N x : ns) // the dialog's button sits above the one in the bottom bar
                        if (!x.edit && x.norm.equals(nz("مسح المسودة")) && (confirm == null || x.r.top < confirm.r.top)) confirm = x;
                if (confirm == null && wait >= 2) { // the new sheet: a second «مسح المسودة» (the dialog's) above the bottom one
                    int k = 0; N top = null;
                    for (N x : ns) if (!x.edit && x.norm.equals(nz("مسح المسودة"))) { k++; if (top == null || x.r.top < top.r.top) top = x; }
                    if (k >= 2) confirm = top;
                    if (confirm == null) for (N x : ns) if (!x.edit && (x.norm.equals("مسح") || x.norm.equals("نعم") || x.norm.equals("تاكيد"))) confirm = x;
                }
                if (confirm != null) { press(confirm, "تأكيد مسح المسودة"); draftCleared = true; draftClears++; go(23); return; }
                if (wait > 6) stop("طلعت رسالة مسح المسودة وما قدرت أأكدها");
                return;
            }

            case 23: // Salla goes back to the orders list: start the order again, clean
                if (++wait < 3) return;
                log("draft cleared — starting again");
                triedOrdersTab = false;
                go(0);
                return;

            case 12: // ابحث عن عميل
                n = edit(ns, "عميل");
                if (n != null) { type(n, mobile, "ابحث عن عميل"); go(13); return; }
                seek("ابحث عن عميل");
                return;

            case 13: // an existing customer with this number, or + عميل جديد
                n = customerRow(ns);
                if (n != null && wait >= 1) { tap(n, "العميل الموجود"); go(15); return; }
                if (++wait >= 4) {
                    N b = button(ns, "عميل جديد");
                    if (b != null) { tap(b, "عميل جديد"); go(14); return; }
                }
                if (wait > 10) stop("ما لقيت العميل ولا زر «عميل جديد»");
                return;

            case 14: // new customer form
                if (fillCustomer(ns)) return;
                if (filledFirst && filledLast && filledMobile) {
                    n = byId(ns, "form-customer_form-submit-button"); // the customer form's own «حفظ»
                    if (n == null) n = buttonBelow(ns, "حفظ", typedTop());
                    if (n == null) n = lowest(ns, "حفظ");
                    if (n != null) { tap(n, "حفظ العميل"); customerSavedAt = System.currentTimeMillis(); go(15); return; }
                    android.graphics.Rect offC = anywhere("form-customer_form-submit-button");
                    if (offC != null) { boolean up = offC.centerY() > svc.getResources().getDisplayMetrics().heightPixels / 2; nudge(up); log("customer «حفظ» off screen — moving the page " + (up ? "up" : "down")); return; }
                }
                seek("بيانات العميل");
                return;

            case 15: // إنشاء الطلب — but first save any section still open (Salla refuses otherwise)
                if (++wait < 2) return;
                if (false && openSaves < 2 && System.currentTimeMillis() - customerSavedAt > 2500) { // Salla needs a moment to save the customer
                    N pending = null;
                    for (N x : ns) if (!x.edit && x.norm.equals("حفظ") && x.enabled && !inBar(x)) { pending = x; break; }
                    if (pending != null) { openSaves++; tap(pending, "حفظ قسم مفتوح"); wait = 0; return; }
                }
                if (false && !noShipping && openSaves < 3 && anywhere("form-address_form-submit-button") != null) { // the shipping form is still open somewhere on the page
                    openSaves++; saveTries = 0; afterAddress = 15; log("shipping address still open (not saved) — saving it before «إنشاء الطلب»"); go(9); return;
                }
                if (!cartChecked && (!order.items.isEmpty() || shipFirst()) && !order.intl() && Catalog.parse(order.amount) >= 0) { // several products at Salla's prices: does the cart match the message?
                    N lbl = findText(ns, "إجمالي الطلب"); // the new sheet (with the shipping)
                    if (lbl == null) lbl = findText(ns, "إجمالي السلة");
                    if (lbl == null) {
                        if (++cartSeeks > 8) { cartChecked = true; log("cart total not found — not compared"); return; }
                        seek(cartSeeks % 2 == 0 ? "إجمالي الطلب" : "إجمالي السلة");
                        return;
                    }
                    N val = null;
                    for (N x : ns) if (x != lbl && !x.edit && Math.abs(x.r.centerY() - lbl.r.centerY()) < lbl.r.height() && !mathDigits(x.text).replaceAll("[^0-9.]", "").isEmpty()) val = x;
                    cartChecked = true;
                    float cart = val == null ? -1 : Catalog.parse(mathDigits(val.text));
                    float amt = Catalog.parse(order.amount);
                    log("cart total " + (val == null ? "?" : mathDigits(val.text)) + " vs message " + order.amount);
                    if (cart >= 0 && Math.abs(cart - amt) > 0.5f && amountBent) { log("total differs (the amount couldn't be split) — going on"); host.say("⚠️ إجمالي الطلب " + Order.money(cart) + " والمبلغ " + Order.money(amt)); }
                    else if (cart >= 0 && Math.abs(cart - amt) > 0.5f) {
                        stop("⚠️ إجمالي السلة " + Order.money(cart) + " والمبلغ في الرسالة " + Order.money(amt) + " — ما أنشأت الطلب. عدّل السعر في سلة بيدك وكمّل");
                        return;
                    }
                    wait = 0;
                    return;
                }
                n = button(ns, "إنشاء الطلب");
                if (n == null) n = button(ns, "انشاء الطلب");
                if (n != null) { tap(n, "إنشاء الطلب"); go(16); return; }
                if (wait > 8) stop("ما لقيت زر «إنشاء الطلب»");
                return;

            case 16: { // «هل أنت متأكد من إنشاء الطلب؟» → إنشاء الطلب; success only on «تم إنشاء الطلب بنجاح» / the order number
                wait++;
                if (findText(ns, "هل انت متاكد من انشاء الطلب") != null) {
                    if (confirmTaps < 3 && wait % 2 == 1) {
                        N c = null; // the dialog's button sits above the one in the bottom bar; «إلغاء» is never touched
                        for (N x : ns) if (!x.edit && x.norm.equals(nz("إنشاء الطلب")) && (c == null || x.r.top < c.r.top)) c = x;
                        if (c != null) { confirmTaps++; confirmAt = System.currentTimeMillis(); tap(c, "تأكيد إنشاء الطلب"); }
                    }
                    if (wait > 20) stop("طلعت رسالة التأكيد وما قدرت أضغط «إنشاء الطلب». اضغطها بيدك");
                    return;
                }
                N e = problem(ns);
                if (e != null) { stop("⛔ سلة رفضت: " + e.label); return; }
                if (byId(ns, "mobile-edit-tab-products") != null) { // Salla opened «تعديل على الطلب» instead of creating: something is missing
                    if (wait >= 4) stop("⛔ بعد «إنشاء الطلب» فتحت سلة نافذة التعديل (" + (sheetPanel("payment") ? "الدفع" : "قسم ناقص") + ") بدل ما تنشئ الطلب — ما أرسلت شي للعميل. كمّل القسم بيدك واضغط «إنشاء الطلب»");
                    return;
                }
                String no = orderNumber(ns);
                boolean stillDraft = button(ns, "مسح المسودة") != null || button(ns, "انشاء الطلب") != null;
                if (no == null) no = draftNo;
                // created = Salla's «تم إنشاء الطلب بنجاح», or the draft page turned into the order's page (its actions show)
                boolean orderPage = findText(ns, "تغيير حالة الطلب") != null || findText(ns, "فاتورة الطلب") != null || findText(ns, "إصدار البوليصة") != null || findText(ns, "طباعة بوليصة الشحن") != null;
                boolean toastOk = findText(ns, "تم انشاء الطلب بنجاح") != null;
                if (toastOk || (!stillDraft && orderPage)) {
                    log("order created ✓ (" + (toastOk ? "«تم إنشاء الطلب بنجاح»" : "the order page with its actions") + ")");
                    order.done = true;
                    if (no != null) order.sallaNo = no;
                    order.save(svc);
                    doneMsg = "✅ تم إنشاء الطلب" + (no != null ? " #" + no : "") + ": " + order.title();
                    if (Store.invoiceOn(svc) && no != null && Order.prefs(svc).getBoolean("msgOn", true)) { // the invoice from this very page
                        wbInvoice = true; wbNo = no; inlineInvoice = true; log("invoice from the order page");
                        go(85);
                        return;
                    }
                    log("order saved — back to the orders list for the next one");
                    go(order.paid() ? 30 : 31);
                    return;
                }
                if (confirmTaps == 0 && wait >= 6 && createRetries < 2) { // no «هل أنت متأكد؟» after ~3 s: say what Salla shows, press again
                    String h = hints(ns);
                    log("no confirm dialog after «إنشاء الطلب»" + (h.isEmpty() ? " — no message on screen" : " — screen says: " + h));
                    N b = null; // the bottom-bar button (lowest)
                    for (N x : ns) if (!x.edit && (x.norm.equals(nz("إنشاء الطلب")) || x.norm.equals(nz("انشاء الطلب"))) && (b == null || x.r.top > b.r.top)) b = x;
                    if (b != null) { createRetries++; tap(b, "إنشاء الطلب (مرة ثانية " + createRetries + ")"); wait = 0; return; }
                }
                if (wait > 25) {
                    String h = hints(ns);
                    stop("ضغطت «إنشاء الطلب» بس ما تأكدت إنه انحفظ" + (h.isEmpty() ? "" : " — سلة تقول: " + h) + ". شيّك على الطلبات");
                }
                return;
            }


            case 85: { // the new order's page: «فاتورة الطلب» (then «طباعة الفاتورة» if Salla asks), and on to the browser
                wait++;
                if (!sallaOnTop() && wait >= 2) { log("the invoice opened outside Salla"); go(48); return; }
                if (wait - wbAt < 2) return;
                N pr = button(ns, "طباعة فاتورة الطلب");
                if (pr == null) pr = button(ns, "طباعة الفاتورة");
                if (pr != null && invTaps > 0) { wbAt = wait; press(pr, "«" + pr.label + "»"); invTaps++; go(48); return; }
                N inv = null;
                for (N x : ns) if (!x.edit && x.norm.equals(nz("فاتورة الطلب")) && (inv == null || x.r.top > inv.r.top)) inv = x;
                if (inv != null && invTaps < 2) { wbAt = wait; invTaps++; press(inv, "فاتورة الطلب"); return; }
                if (invTaps > 0 && wait >= 6) { go(48); return; } // maybe it opened in Salla's own viewer: read the address there
                if (wait > 8) { log("no «فاتورة الطلب» on the order page — the usual way"); inlineInvoice = false; wbInvoice = false; go(order.paid() ? 30 : 31); }
                return;
            }

            // ============ Salla's new order sheet (Nov 2026): every part is edited in «تعديل على الطلب», tab by tab ============

            case 60: { // the draft sheet with the first product: open ✏️ المنتجات
                wait++;
                if (draftNo == null) { String no = orderNumber(ns); if (no != null) { draftNo = no; log("draft #" + no); } }
                if (sheetPanel("products")) { line = 0; product = lines.get(0)[0]; go(61); return; }
                n = findText(ns, "تعديل المنتجات");
                if (n != null && shipFirst() && !shipDone) { log("shipping order: customer and address first, then the prices (the amount includes the shipping)"); go(65); return; }
                if (n != null && n.r.centerY() < sheetTopBar()) { swipe(false); log("page up — «تعديل المنتجات» is under the top bar"); return; }
                if (n != null && wait >= 2) { press(n, "تعديل المنتجات"); return; }
                // the products part shows a few seconds late, at the TOP of the page: wait, never scroll down;
                // only if the page sits lower (no «تفاصيل الطلب» in sight) move it up
                if (n == null && (shipDone ? wait % 2 == 1 : wait >= 4 && wait % 3 == 1) && findText(ns, "تفاصيل الطلب") == null) { swipe(false); log("page up — the products part is at the top"); }
                if (wait > (shipDone ? 30 : 20)) stop("ما طلع قسم «المنتجات» بعد اختيار المنتج. أرسل السجل 📄");
                return;
            }

            case 61: { // one product at a time: its row (name, price, quantity); add the missing ones; then «حفظ تعديلات المنتجات»
                wait++;
                if (!sheetPanel("products")) { if (wait > 8) stop("انقفلت نافذة تعديل المنتجات. أرسل السجل 📄"); return; }
                if (line >= lines.size()) {
                    if (wait < 2) return; // a breath before saving
                    if (!productsChanged) { log("products as they are — nothing to save"); go(afterProducts()); return; } // Salla greys «حفظ» out when nothing changed
                    saveStage = 0; go(64); return;
                }
                product = lines.get(line)[0];
                N name = productRow(ns, product);
                if (name == null) {
                    if (line > 0 && !lineAdded[line]) { // not in the order yet: «اضافة منتج للطلب» — after a short pause
                        if (wait < 3) return;
                        N add = findText(ns, "اضافة منتج للطلب");
                        if (add == null) { seek("اضافة منتج للطلب"); return; }
                        lineAdded[line] = true; productsChanged = true;
                        press(add, "اضافة منتج للطلب (" + product + ")");
                        go(62);
                        return;
                    }
                    if (wait % 2 == 0) seek(product);
                    if (wait > 16) stop("ما لقيت «" + product + "» في نافذة المنتجات. أرسل السجل 📄");
                    return;
                }
                if (line > 0 && wait < 3) return; // a product just added: give its row a moment
                N price = null, qty = null, plus = null;
                N nextName = null;
                for (int i = line + 1; i < lines.size(); i++) { N o = productRow(ns, lines.get(i)[0]); if (o != null && o.r.top > name.r.top && (nextName == null || o.r.top < nextName.r.top)) nextName = o; }
                int lim = nextName == null ? Integer.MAX_VALUE : nextName.r.top;
                for (N x : ns) if (x.edit && x.id.startsWith("editable-input") && x.r.top > name.r.top && x.r.top < lim && (price == null || x.r.top < price.r.top)) price = x;
                if (price == null) { seek("سعر " + product); if (wait > 14) stop("ما لقيت خانة سعر «" + product + "». أرسل السجل 📄"); return; }
                for (N x : ns) if (x.edit && !x.id.startsWith("editable-input") && Math.abs(x.r.centerY() - price.r.centerY()) < Math.max(40, price.r.height())) qty = x;
                for (N x : ns) if (!x.edit && x.norm.contains("زياده الكميه") && Math.abs(x.r.centerY() - price.r.centerY()) < Math.max(40, price.r.height())) plus = x;
                if (!ensureVisible(price, "سطر " + product)) return;
                // the price: the message's amount rules (the last unpriced product takes what's left)
                String want = lines.get(line)[2];
                float shown = Catalog.parse(mathDigits(price.text).replaceAll("[^0-9.]", ""));
                if (sallaUnit[line] < 0 && shown >= 0 && priceTries == 0) { sallaUnit[line] = shown; log("Salla price of «" + product + "»: " + shown); }
                if (oneRiyal) want = "1"; // the amount doesn't cover the shipping: 1 riyal a piece, the shipping took the rest
                if (want.isEmpty() && line == flexLine) {
                    String w = flexPrice();
                    if (w == null) return; // stopped
                    want = w;
                }
                if (!want.isEmpty() && !sameAmount(digits(price.text), want)) {
                    if (wait - priceSaveAt < 2) return;
                    if (priceTries > 3) { stop("ما قدرت أكتب السعر " + want + " لـ«" + product + "». اكتبه بيدك وكمّل"); return; }
                    priceTries++; priceSaveAt = wait; productsChanged = true;
                    type(price, want, "سعر " + product);
                    return;
                }
                if (!want.isEmpty() && priceTries > 0 && wait - priceSaveAt < 2) return; // let the box settle
                // the quantity: «زيادة الكمية» one press at a time
                int wantQty = 1, have = 1;
                try { wantQty = Integer.parseInt(lines.get(line)[1]); } catch (Exception ignored) {}
                if (qty != null) try { have = Integer.parseInt(digits(qty.text)); } catch (Exception ignored) {}
                if (have < wantQty) {
                    if (wait - qtyAt < 2) return;
                    if (qtyFixes > wantQty + 4) { stop("ما قدرت أخلي كمية «" + product + "» " + wantQty + ". عدّلها بيدك وكمّل"); return; }
                    qtyFixes++; qtyAt = wait; productsChanged = true;
                    if (plus != null) press(plus, "زيادة الكمية (" + have + "→" + wantQty + ")");
                    else if (qty != null) type(qty, String.valueOf(wantQty), "الكمية");
                    else { stop("ما لقيت كمية «" + product + "». عدّلها بيدك وكمّل"); }
                    return;
                }
                if (have > wantQty && qty != null && qtyFixes < 3) { qtyFixes++; qtyAt = wait; productsChanged = true; type(qty, String.valueOf(wantQty), "الكمية"); return; }
                log("line done: " + product + " ×" + have + (want.isEmpty() ? " (Salla's price)" : " @" + want));
                line++; priceTries = 0; qtyFixes = 0; priceSaveAt = -10; qtyAt = -10; wait = 0;
                return;
            }

            case 62: { // the product list on top of the sheet: tap the product if it's in sight, else type it in the list's search box
                if (++wait < 2) return; // the list is opening
                int title = -1; // the list comes after its title «اضافة منتج للطلب» (the sheet under it comes before)
                for (int i = 0; i < ns.size(); i++) { N x = ns.get(i); if (!x.edit && x.norm.equals(nz("اضافة منتج للطلب"))) title = i; }
                if (title < 0) { if (wait > 12) stop("ضغطت «اضافة منتج للطلب» وما انفتحت قائمة المنتجات"); return; }
                String k = nz(product);
                for (int i = title + 1; i < ns.size(); i++) {
                    N x = ns.get(i);
                    if (!x.edit && x.norm.equals(k) && x.r.top > headerBottom()) { press(x, "المنتج " + product); go(61); return; }
                }
                N box = null;
                for (int i = title + 1; i < ns.size(); i++) { N x = ns.get(i); if (x.edit && !x.id.startsWith("editable-input")) { box = x; break; } }
                if (box != null) { type(box, product, "منتج"); go(63); return; }
                if (wait > 12) stop("انفتحت قائمة المنتجات وما لقيت «" + product + "» ولا خانة البحث. أرسل السجل 📄");
                return;
            }

            case 63: // tap the product card; the list closes and the product is a new row
                n = null;
                { int title = -1; for (int i = 0; i < ns.size(); i++) { N x = ns.get(i); if (!x.edit && x.norm.equals(nz("اضافة منتج للطلب"))) title = i; }
                  String k = nz(product);
                  for (int i = Math.max(0, title + 1); i < ns.size(); i++) { N x = ns.get(i); if (!x.edit && x.r.top > typedTop() + 20 && (x.norm.equals(k) || (x.norm.startsWith(k) && x.norm.length() < k.length() + 30))) { n = x; break; } } }
                if (n != null && wait >= 1) { press(n, "المنتج " + product); go(61); return; }
                if (++wait > 8) stop("ما لقيت المنتج «" + product + "». تأكد إنه موجود وفيه كمية");
                return;

            case 64: saveTab(ns, "حفظ تعديلات المنتجات", "products", afterProducts()); return;

            case 65: openTab(ns, "customer", "تعديل العميل", 66); return;

            case 66: { // the search box (the first box in the customer tab)
                wait++;
                if (!sheetPanel("customer")) { if (wait > 8) stop("ما انفتح تبويب العميل. أرسل السجل 📄"); return; }
                if (button(ns, "عميل جديد") != null && customerRow(ns) != null) { go(67); return; } // already searched
                N tabs = byId(ns, "mobile-edit-tab-customer");
                int below = tabs == null ? 0 : tabs.r.bottom;
                n = null;
                for (N x : ns) if (x.edit && x.r.top > below && !x.id.startsWith("editable-input") && (n == null || x.r.top < n.r.top)) n = x;
                if (n != null && wait >= 2) { type(n, mobile, "ابحث عن عميل"); go(67); return; }
                if (wait > 10) stop("ما لقيت خانة البحث عن العميل");
                return;
            }

            case 67: // the customer with this number, or «عميل جديد»
                n = customerRow(ns);
                if (n != null && wait >= 1) { press(n, "العميل الموجود"); saveStage = 0; go(69); return; }
                if (++wait >= 12) { // Salla's search can take a while: an existing customer is never made twice
                    N b = button(ns, "عميل جديد");
                    if (b != null) { log("no customer with this number after " + wait + " s — a new one"); press(b, "عميل جديد"); go(68); return; }
                }
                if (wait > 20) stop("ما لقيت العميل ولا زر «عميل جديد»");
                return;

            case 68: // new customer: first name (Salla puts the searched number in it), last name, mobile
                if (++wait < 2) return;
                if (fillCustomer(ns)) return;
                if (filledFirst && filledLast && filledMobile) { saveStage = 0; go(69); return; }
                seek("الاسم الأول");
                return;

            case 69: saveTab(ns, "حفظ تعديلات العميل", "customer", 70); return;

            case 70: openTab(ns, "address", "تعديل عنوان التوصيل", 71); return;

            case 71: { // طريقة التوصيل
                wait++;
                if (!sheetPanel("address")) { if (wait > 8) stop("ما انفتح تبويب عنوان التوصيل. أرسل السجل 📄"); return; }
                if (wait < 2) return;
                if (!order.needsShipping()) {
                    n = findText(ns, "لا يتطلب شحن");
                    if (n != null && wait - pickAt >= 2) { pickAt = wait; if (choose(ns, n, "لا يتطلب شحن")) { noShipping = true; saveStage = 0; go(76); } }
                    return;
                }
                if (order.intl()) {
                    n = findText(ns, "شحن وتوصيل");
                    if (n != null && choose(ns, n, "شحن وتوصيل")) {
                        host.say("🌍 عبّ العنوان الدولي وشركة التوصيل بيدك، واضغط «حفظ تعديلات العنوان» ثم «حفظ التعديلات». وأنا أكمل بعدها");
                        go(79);
                    }
                    return;
                }
                if (findText(ns, "العنوان المختصر يجب") != null || findText(ns, "اختر الدولة") != null || anywhere("address_form") != null
                        || edit(ns, "ادخل الرمز المختصر", "ابحث عن عنوانك", "الوطني المختصر") != null) { // the address form is open
                    sheetAddress = true; log("address form open"); go(5); return;
                }
                n = findText(ns, "شحن وتوصيل");
                if (n != null && wait - pickAt >= 3) { pickAt = wait; choose(ns, n, "شحن وتوصيل"); }
                if (wait > 14) stop("ما قدرت أختار «شحن وتوصيل». أرسل السجل 📄");
                return;
            }

            case 72: { // the courier's price (the amount in the message includes it): read it; if the amount is under it, products 1 riyal a piece and shipping the rest
                wait++;
                if (wait < 2) return;
                float amt = Catalog.parse(order.amount);
                N c = smsa(ns);
                N box = null;
                if (c != null) for (N x : ns) if (x.edit && Math.abs(x.r.centerY() - c.r.centerY()) < Math.max(60, c.r.height() * 2) && !digits(x.text).isEmpty() && (box == null || Math.abs(x.r.centerY() - c.r.centerY()) < Math.abs(box.r.centerY() - c.r.centerY()))) box = x;
                if (box == null && c != null) for (N x : ns) if (x.edit && x.r.top > c.r.top && x.r.top < c.r.bottom + 250 && !digits(x.text).isEmpty() && (box == null || x.r.top < box.r.top)) box = x;
                if (box == null) { if (wait > 6) { log("courier price box not found — the shipping cost is read after saving"); saveStage = 0; go(76); } return; }
                float ship = Catalog.parse(mathDigits(box.text).replaceAll("[^0-9.]", ""));
                if (shipCost < 0) { shipCost = ship; log("shipping " + Order.money(ship)); }
                if (amt < 0) { saveStage = 0; go(76); return; } // no amount in the message: Salla's prices and shipping
                int units = totalUnits();
                if (!oneRiyal && amt - shipCost >= units) { saveStage = 0; go(76); return; }
                if (!oneRiyal) { oneRiyal = true; log("amount " + Order.money(amt) + " ≤ shipping " + Order.money(shipCost) + " — products 1 riyal a piece, shipping gets the rest"); }
                String want = money2(Math.max(0, amt - units));
                if (sameAmount(digits(box.text), want)) { shipCost = Catalog.parse(want); log("shipping set to " + want); saveStage = 0; go(76); return; }
                if (wait - shipAt < 2) return;
                if (++shipTypes > 3) { log("couldn't set the shipping price — total may differ"); amountBent = true; saveStage = 0; go(76); return; }
                shipAt = wait;
                type(box, want, "سعر الشحن");
                return;
            }

            case 82: { // after the address (shipping known): the products tab, prices = amount − shipping
                if (!shipDone) {
                    shipDone = true;
                    if (shipCost < 0) { // not read in the courier row: «تكلفة الشحن» on the page under the sheet
                        N lbl = findText(ns, "تكلفة الشحن");
                        if (lbl != null) for (N x : ns) if (x != lbl && !x.edit && Math.abs(x.r.centerY() - lbl.r.centerY()) < lbl.r.height() && !mathDigits(x.text).replaceAll("[^0-9.]", "").isEmpty()) shipCost = Catalog.parse(mathDigits(x.text).replaceAll("[^0-9.]", ""));
                        log("shipping " + (shipCost < 0 ? "not found — the products take the whole amount" : Order.money(shipCost)));
                    }
                    float amt = Catalog.parse(order.amount);
                    if (amt >= 0 && shipCost >= 0 && !oneRiyal && amt - shipCost < totalUnits()) { oneRiyal = true; amountBent = true; log("amount under the shipping — products 1 riyal a piece"); }
                }
                go(60); // the products part is at the top: step 60 moves the page up to it (never down) and opens it
                return;
            }

            case 76: saveTab(ns, "حفظ تعديلات العنوان", "address", shipFirst() ? 82 : 77); return;

            case 77: openTab(ns, "payment", "تعديل الدفع", 78); return;

            case 78: { // مدفوع كاملًا → تحويل بنكي → the bank (step 25 on), or غير مدفوع
                wait++;
                if (!sheetPanel("payment")) { if (wait > 8) stop("ما انفتح تبويب الدفع. أرسل السجل 📄"); return; }
                if (wait < 2 || wait - pickAt < 2) return;
                // «غير مدفوع» shows the payment-link methods (مدى, أبل باي… tick boxes); «مدفوع كاملًا» shows تحويل بنكي / دفع خارجي
                boolean unpaidMode = findText(ns, "مدى") != null || findText(ns, "البطاقه الائتمانيه") != null || findText(ns, "ابل باي") != null;
                boolean paidMode = findText(ns, "دفع خارجي") != null || findText(ns, "اختر البنك") != null;
                if (!order.paid()) {
                    if (unpaidMode) { unpaidMethods(ns); return; } // ticks as in إعدادات متجري, then on to «حفظ»
                    n = findText(ns, "غير مدفوع");
                    if (n == null) { seek("غير مدفوع"); return; }
                    if (payAttempt > 5) { log("غير مدفوع: no sign either way — saving"); saveStage = 0; go(80); return; }
                    pickAt = wait; sheetRadio(n, 1, payAttempt++, "غير مدفوع");
                    return;
                }
                if (findText(ns, "اختر البنك") != null) { log("bank transfer chosen"); go(25); return; }
                N bank = paidMode ? findText(ns, "تحويل بنكي") : null;
                if (bank == null) { // «مدفوع كاملًا» first: the methods show under it
                    n = findText(ns, "مدفوع كاملا");
                    if (n == null) { seek("مدفوع كاملا"); return; }
                    if (payAttempt > 5) { stop("ما قدرت أختار «مدفوع كاملًا». اختره بيدك وكمّل، وأرسل السجل 📄"); return; }
                    pickAt = wait; sheetRadio(n, 0, payAttempt++, "مدفوع كاملا");
                    return;
                }
                if (tickAttempt > 5) { stop("ما قدرت أختار «تحويل بنكي». اختره بيدك وكمّل، وأرسل السجل 📄"); return; }
                pickAt = wait; sheetRadio(bank, 2, tickAttempt++, "تحويل بنكي");
                return;
            }

            case 79: // international address by hand: wait till it's saved
                wait++;
                if (findText(ns, "تم الحفظ بنجاح") != null || (wait > 4 && !sheetPanel("address") && findText(ns, "حفظ التعديلات") == null)) { log("address saved by hand"); go(shipFirst() ? 82 : 77); return; }
                if (wait > 600) stop("ما انحفظ العنوان الدولي. كمّل بيدك");
                return;

            case 80: saveTab(ns, "حفظ تعديلات الدفع", "payment", 81); return;

            case 81: { // the sheet's ✕ if it's still open; then the totals and «إنشاء الطلب» (step 15)
                wait++;
                if (byId(ns, "mobile-edit-tab-products") != null) {
                    if (wait - pickAt < 2) return;
                    N x = null;
                    for (N y : ns) if (!y.edit && (y.label.equals("إغلاق") || y.norm.equals("اغلاق"))) x = y;
                    if (x != null) { pickAt = wait; press(x, "إغلاق نافذة التعديل"); return; }
                    if (wait > 8) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); log("back (close the edit sheet)"); pickAt = wait; }
                    return;
                }
                if (wait >= 2) { cartSeeks = 0; go(15); }
                return;
            }
        }
    }


    // ------------------------------------------------------------------ the new order sheet: helpers

    private String draftNo;
    private int saveStage, saveAt = -10, saveRetries, pickAt = -10, qtyAt = -10, tabTries;
    private boolean[] lineAdded = new boolean[64];
    private boolean productsChanged, inlineInvoice, sheetAddress;
    private int homeTabTaps;
    private int invTaps;
    private float shipCost = -1;
    private boolean shipDone, oneRiyal, amountBent;
    private int shipTypes, shipAt = -10;

    /** Orders that ship: customer and address first, so the products get the amount minus the shipping. */
    private boolean shipFirst() { return order.needsShipping(); }
    private int afterProducts() { return shipFirst() && shipDone ? 77 : 65; }
    private int totalUnits() { int u = 0; for (String[] l : lines) { int q = 1; try { q = Integer.parseInt(l[1]); } catch (Exception ignored) {} u += Math.max(1, q); } return Math.max(1, u); }
    private static String money2(float v) { float u = Math.round(v * 100) / 100f; return u == Math.rint(u) ? String.valueOf((int) u) : String.format(Locale.US, "%.2f", u); }

    /** The draft sheet itself (number, «تعديل المنتجات», «مسح المسودة»), not the products list. */
    private boolean isNewDraft(ArrayList<N> ns) { // the bottom buttons stay in sight however far down the page is
        return button(ns, "مسح المسودة") != null && (button(ns, "انشاء الطلب") != null || button(ns, "إنشاء الطلب") != null || findText(ns, "تفاصيل الطلب") != null);
    }

    /** One of the «تعديل على الطلب» tabs is open (products, customer, address, payment). */
    private boolean sheetPanel(String which) { return anywhere("mobile-edit-panel-" + which) != null; }

    /** A product's name in the products tab. */
    private N productRow(ArrayList<N> ns, String name) {
        String k = nz(name);
        N best = null;
        for (N x : ns) {
            if (x.edit || x.r.top < headerBottom()) continue;
            if (x.norm.equals(k) || (x.norm.startsWith(k) && x.norm.length() < k.length() + 4)) best = x; // the last one: the sheet comes after the page under it
        }
        return best;
    }

    /** A plain finger tap where it is (the sheet's own buttons sit at the bottom, under where Salla's bar used to be). */
    private void press(N n, String why) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        try { n.node.refresh(); Rect r = new Rect(); n.node.getBoundsInScreen(r); if (!r.isEmpty()) n.r.set(r); } catch (Exception ignored) {}
        DisplayMetrics real = new DisplayMetrics();
        try { ((android.view.WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(real); } catch (Exception e) { real = m; }
        int h = Math.max(m.heightPixels, real.heightPixels), w = Math.max(m.widthPixels, real.widthPixels);
        float y = n.r.exactCenterY();
        if (y >= h - 4 && n.r.top < h - 10) y = (n.r.top + Math.min(h - 4, n.r.bottom)) / 2f; // only part of it on screen: the middle of that part
        boolean on = y > 0 && y < h && n.r.centerX() > 0 && n.r.centerX() < w;
        boolean f = on && gesture(n.r.exactCenterX(), y);
        if (!f) { log("no finger for «" + why + "» (" + n.r.toShortString() + ")"); clickNode(n, why); }
        else log("tap " + why + " → \"" + n.label + "\" at " + n.r.centerX() + "," + (int) y + " (finger)");
    }

    /** The open tab's «حفظ تعديلات …», then the «حفظ التعديلات» confirm; on once the tab closes or Salla says saved. */
    private void saveTab(ArrayList<N> ns, String label, String panel, int next) {
        wait++;
        if (panel.equals("payment") && order.paid() && findText(ns, "Error during upload") != null && wait > 2) { uploadFailed(); return; }
        N confirm = null;
        for (N x : ns) if (!x.edit && x.norm.equals(nz("حفظ التعديلات"))) confirm = x;
        boolean saved = findText(ns, "تم الحفظ بنجاح") != null;
        if (saved && confirm == null) { log("saved: " + panel); tabTries = 0; go(next); return; }
        if (confirm != null) {
            if (wait - saveAt < 2) return;
            if (saveStage >= 4) { stop("طلعت «حفظ التعديلات» وما قدرت أأكدها. اضغطها بيدك وكمّل"); return; }
            saveStage = Math.max(saveStage, 2) + 1; saveAt = wait;
            press(confirm, "حفظ التعديلات (" + panel + ")");
            return;
        }
        boolean open = sheetPanel(panel);
        closedTicks = open ? 0 : closedTicks + 1;
        if (!open && closedTicks < 3) return; // Salla hides the panel for a moment while saving: closed means closed 3 checks in a row
        if (saveStage >= 2 && !open && wait - saveAt >= 2) { log("saved (tab closed): " + panel); tabTries = 0; go(next); return; }
        N save = button(ns, label);
        if (save == null) {
            if (!open && wait >= 3) { log("tab closed: " + panel); tabTries = 0; go(next); return; }
            if (wait > 10) stop("ما لقيت «" + label + "». أرسل السجل 📄");
            return;
        }
        if (wait - saveAt < 3) return;
        boolean off = !save.enabled;
        if (!off) { AccessibilityNodeInfo c = save.node; for (int i = 0; i < 3 && c != null; i++, c = c.getParent()) if (!c.isEnabled()) { off = true; break; } }
        if (off && saveStage == 0 && wait >= 3) { log("«" + label + "» is greyed out — nothing to save, going on"); tabTries = 0; go(next); return; }
        N e = problem(ns);
        if (saveStage == 1 && e != null) { stop("⛔ سلة رفضت الحفظ: " + e.label); return; }
        if (saveStage >= 1 && ++saveRetries > 3) { String h = hints(ns); stop("ضغطت «" + label + "» وما انحفظ" + (h.isEmpty() ? "" : " — سلة تقول: " + h)); return; }
        saveStage = 1; saveAt = wait;
        press(save, label);
    }

    /** The next tab: in the open sheet its tab; otherwise the section's ✏️ on the draft page. */
    private void openTab(ArrayList<N> ns, String which, String pencil, int next) {
        wait++;
        if (sheetPanel(which)) { pencilNudges = 0; tabTries = 0; saveRetries = 0; payAttempt = 0; tickAttempt = 0; pickAt = -10; go(next); return; }
        if (wait - pickAt < 2) return;
        if (++tabTries > 8) { stop("ما قدرت أفتح «" + pencil + "». أرسل السجل 📄"); return; }
        N t = byId(ns, "mobile-edit-tab-" + which);
        if (t != null) { pickAt = wait; press(t, "تبويب " + which); return; }
        N p = findText(ns, pencil);
        if (p != null && p.r.centerY() < sheetTopBar() && pencilNudges++ < 4) { // under the draft's own top bar (arrows, «- من 15»): bring it lower first
            pickAt = wait; tabTries--; nudge(false); log("move page down — «" + pencil + "» is under the top bar"); return;
        }
        if (p != null) { pickAt = wait; press(p, pencil); return; }
        seek(pencil);
    }


    /** The real radio inputs of the payment tab — hidden under Salla's drawn circles (so not "visible" to the screen reading). */
    private ArrayList<AccessibilityNodeInfo> hiddenRadios() {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        AccessibilityNodeInfo r = root();
        if (r == null) return out;
        AccessibilityNodeInfo panel = null;
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(r);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 5000) {
            AccessibilityNodeInfo a = q.poll();
            if (a == null) continue;
            String v = a.getViewIdResourceName();
            if (v != null && v.endsWith("mobile-edit-panel-payment")) { panel = a; break; }
            for (int i = 0; i < a.getChildCount(); i++) { AccessibilityNodeInfo c = a.getChild(i); if (c != null) q.add(c); }
        }
        if (panel == null) return out;
        ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
        st.add(panel);
        while (!st.isEmpty() && out.size() < 20) { // depth first, in page order
            AccessibilityNodeInfo a = st.remove(st.size() - 1);
            if (a == null) continue;
            CharSequence cls = a.getClassName();
            if (cls != null && cls.toString().contains("RadioButton")) out.add(a);
            for (int i = a.getChildCount() - 1; i >= 0; i--) { AccessibilityNodeInfo c = a.getChild(i); if (c != null) st.add(c); }
        }
        return out;
    }

    /**
     * A choice in the payment tab, a different way each try: the hidden radio's own click (the one on the same row,
     * else the index-th), a longer finger press on the drawn circle, a tap on the words.
     */
    private void sheetRadio(N text, int index, int attempt, String why) {
        ArrayList<AccessibilityNodeInfo> rs = hiddenRadios();
        AccessibilityNodeInfo pick = null;
        StringBuilder where = new StringBuilder();
        for (AccessibilityNodeInfo a : rs) {
            Rect b = new Rect(); a.getBoundsInScreen(b);
            where.append(b.toShortString()).append(a.isChecked() ? "✓ " : " ");
            if (!b.isEmpty() && Math.abs(b.centerY() - text.r.centerY()) < Math.max(40, text.r.height())) pick = a;
        }
        if (pick == null && index < rs.size()) pick = rs.get(index);
        log(why + " try " + attempt + ": " + rs.size() + " hidden radios " + where.toString().trim());
        float d = svc.getResources().getDisplayMetrics().density;
        int w = svc.getResources().getDisplayMetrics().widthPixels;
        float cx = Math.min(text.r.right + 22 * d, w - 6), cy = text.r.exactCenterY();
        switch (attempt % 4) {
            case 0:
            case 2:
                if (pick != null) {
                    boolean ok = pick.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    if (!ok && pick.getParent() != null) ok = pick.getParent().performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    acted();
                    log("click hidden radio for " + why + (ok ? "" : " (FAILED)"));
                    if (ok) return;
                }
                // no radio: fall through to the long press
            case 1: { // a slower press: some pages ignore a quick tap
                acted();
                host.passThrough();
                Path p = new Path(); p.moveTo(cx, cy);
                try { svc.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, THROUGH_MS, 450)).build(), null, null); } catch (Exception ignored) {}
                log("long press " + why + " circle at " + (int) cx + "," + (int) cy);
                return;
            }
            default:
                press(text, why);
        }
    }

    /** What's left of the message's amount for the last unpriced product (null when stopped). */
    private String flexPrice() {
        float amt = Catalog.parse(order.amount), others = 0;
        if (shipFirst() && shipCost >= 0) { amt -= shipCost; log("the amount includes shipping " + Order.money(shipCost) + " → products " + Order.money(amt)); }
        for (int i = 0; i < lines.size(); i++) {
            if (i == line) continue;
            int q = 1;
            try { q = Integer.parseInt(lines.get(i)[1]); } catch (Exception ignored) {}
            float u = lines.get(i)[2].isEmpty() ? sallaUnit[i] : Catalog.parse(lines.get(i)[2]);
            if (u < 0) { log("a product's Salla price wasn't read — «" + product + "» keeps Salla's price"); flexLine = -1; return ""; }
            others += u * q;
        }
        int q = 1;
        try { q = Integer.parseInt(lines.get(line)[1]); } catch (Exception ignored) {}
        float rest = amt - others;
        log("price for «" + product + "»: " + order.amount + " − " + Order.money(others) + " = " + Order.money(rest) + " (×" + q + ")");
        if (rest < q) { // never stop over the amount: 1 riyal a piece, the total won't match
            log("only " + Order.money(rest) + " left for «" + product + "» — 1 riyal a piece");
            rest = q; amountBent = true;
        }
        float u = Math.round(rest / Math.max(1, q) * 100) / 100f;
        String w = u == Math.rint(u) ? String.valueOf((int) u) : String.format(Locale.US, "%.2f", u);
        lines.get(line)[2] = w;
        flexLine = -1;
        return w;
    }

    // ------------------------------------------------------------------ the waybill job (steps 40–49)

    private boolean wbOnePicked;
    private int wbSheetScrolls;
    private N wbListClose;
    private int wbExecScrolls, wbCartonFix, wbTickTries, wbDotTaps, wbWant, wbAt = -10, wbActTaps, wbExecTaps, wbForm, wbRetries, wbChipTaps, wbCartonTaps;
    private boolean wbOpened, wbNewLogged, wbUrlTapped, wbDownloading;
    private long wbBrowserAt;
    private final java.util.HashSet<String> wbBefore = new java.util.HashSet<>();

    /** The order's number in the (searched) orders list. */
    private N wbRow(ArrayList<N> ns) {
        N best = null;
        for (N x : ns) {
            if (x.edit) continue;
            String first = wbRowNo(x); // the list row is one button: "[㚳 when ticked] 301248619 944.39 منذ… إجراءات الطلب… الاسم… الحالة"
            if ((first.equals(wbNo) || (x.norm.length() <= wbNo.length() + 4 && digits(x.norm).equals(wbNo))) && (best == null || x.r.top < best.r.top)) best = x;
        }
        return best;
    }

    /** The number a list row starts with — after the ✓ mark («㚳») Salla puts in front once it's ticked. */
    private static String wbRowNo(N x) {
        String l = Order.latinDigits(x.norm).trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([^\\d\\s#]{0,3}\\s*)#?(\\d{6,})(\\s|$)").matcher(l);
        return m.find() ? m.group(2) : "";
    }

    /** Ticked: something (the ✓ «㚳») stands before the order number in its row. */
    private static boolean wbTicked(N row) {
        String l = Order.latinDigits(row.norm).trim();
        return !l.isEmpty() && !Character.isDigit(l.charAt(0)) && l.charAt(0) != '#';
    }

    /** The tick box on the order's row: right end of its first line (Arabic page). */
    private void wbTick(N row) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        float x = m.widthPixels * 0.925f;
        float y = row.r.top + Math.min(row.r.height() / 4f, 30 * m.density);
        gesture(x, y);
        log("tap ✓ the order's box at " + (int) x + "," + (int) y);
    }

    /** The «•••» (إجراءات الطلب) on the order's row: left end of its first line (it isn't a node of its own). */
    private void wbDots(N row) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        float x = row.r.left + m.widthPixels * 0.08f;
        float y = row.r.top + Math.min(row.r.height() / 4f, 30 * m.density);
        gesture(x, y);
        log("tap «•••» إجراءات الطلب at " + (int) x + "," + (int) y + " (row " + row.r.toShortString() + ")");
    }

    /** The button that opens the order's actions: «إجراءات الطلب», or the ⌄ icon on the order page. */
    private N wbActions(ArrayList<N> ns) {
        N a = button(ns, "إجراءات الطلب");
        if (a == null) a = button(ns, "الإجراءات");
        if (a == null) a = button(ns, "إجراءات");
        if (a == null) for (N x : ns) if (x.id.startsWith("dropdown") && (a == null || x.r.top < a.r.top)) a = x;
        if (a == null) for (N x : ns) if (x.norm.equals("ቯ")) { a = x; break; }
        return a;
    }

    /** «تم التنفيذ» among the status choices — not the status words shown on the list rows behind the sheet. */
    private N wbDoneChip(ArrayList<N> ns) {
        String[] other = {"بانتظار المراجعة", "قيد التنفيذ", "جاري التوصيل", "تم التوصيل", "تم الشحن", "ملغي", "مسترجع", "بانتظار الدفع", "جاري التجهيز", "جاهز للشحن"};
        int count = 0, sumY = 0;
        for (N x : ns) {
            if (x.edit) continue;
            for (String o : other) if (x.norm.equals(nz(o))) { count++; sumY += x.r.centerY(); break; }
        }
        if (count < 3) return null;
        int mid = sumY / count;
        N best = null;
        for (N x : ns)
            if (!x.edit && x.norm.equals(nz("تم التنفيذ")) && (best == null || Math.abs(x.r.centerY() - mid) < Math.abs(best.r.centerY() - mid))) best = x;
        return best;
    }

    /** A tick box on the same row as these words: untick it if it's ticked (left alone if its state can't be read). */
    private boolean wbUntick(ArrayList<N> ns, String words) {
        N t = findText(ns, words);
        if (t == null) { log("form: no «" + words + "»"); return false; }
        N box = t.checkable ? t : null;
        if (box == null) for (N x : ns)
            if (x.checkable && Math.abs(x.r.centerY() - t.r.centerY()) <= Math.max(40, t.r.height())) { box = x; break; }
        if (box == null) { log("form: «" + words + "» — can't read its box, leaving it"); return false; }
        if (!box.checked) { log("form: «" + words + "» is not ticked ✓"); return false; }
        wbPress(box, "إلغاء علامة «" + words + "»");
        return true;
    }

    /** The boxes that show once «تم التنفيذ» is chosen (also when they're below the screen). */
    private boolean wbFormOpen(ArrayList<N> ns) {
        return byId(ns, "boxes") != null || byId(ns, "send_status_sms") != null || findText(ns, "عدد الكراتين") != null
                || findText(ns, "اشعار العميل") != null || anywhere("boxes") != null || anywhere("send_status_sms") != null;
    }

    /** The «تم التنفيذ» form is still there (its cartons box or its button), on screen or below it. */
    private boolean wbFormStillOpen() {
        return anywhere("boxes") != null || anywhere("form-action-status_1-submit-button") != null;
    }

    /** «تنفيذ الإجراء» of the status window (by its id when Salla gives one). */
    private N wbExec(ArrayList<N> ns) {
        for (N x : ns) if (x.id.startsWith("form-action-status") && x.id.endsWith("submit-button") && !x.norm.isEmpty()) return x;
        return button(ns, "تنفيذ الإجراء");
    }

    /** The window is fixed on screen (the tabs only sit behind it): tap the button where it is, never drag the page. */
    private void wbPress(N b, String why) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        boolean on = !b.r.isEmpty() && b.r.centerY() > 0 && b.r.centerY() < m.heightPixels && b.r.centerX() > 0 && b.r.centerX() < m.widthPixels;
        if (on && gesture(b.r.exactCenterX(), b.r.exactCenterY())) { log("tap " + why + " at " + b.r.centerX() + "," + b.r.centerY() + " (finger)"); return; }
        clickNode(b, why);
    }

    private void waybillStep(ArrayList<N> ns) {
        N n;
        if ((step < 43 || step > 46) && button(ns, "تنفيذ الإجراء") != null) { // a Salla action window we didn't ask for (e.g. «إصدار البوليصة»)
            N x = null;
            for (N c : ns) if (c.norm.equals("⬵") && (x == null || c.r.top < x.r.top)) x = c;
            StringBuilder what = new StringBuilder();
            for (String t : new String[]{"إصدار البوليصة", "إلغاء بوليصة الشحن", "إنشاء بوليصة الإرجاع", "إلغاء بوليصة الإرجاع", "رفع شكوى", "تغيير حالة الطلب"})
                if (findText(ns, t) != null) { what.append(t); break; }
            log("⚠️ an action window opened by mistake (" + what + ") — closing it, nothing pressed in it");
            if (x != null) wbPress(x, "إغلاق النافذة"); else svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            stop("⛔ انفتحت نافذة «" + (what.length() == 0 ? "إجراء" : what) + "» بالغلط — سكّرتها بدون ما أضغط فيها شي. أرسل السجل 📄");
            return;
        }
        switch (step) {
            case 40: { // the orders list and its search box
                wait++;
                if (wait - wbAt < 2) return;
                if (findText(ns, "تغيير حالة الطلب") != null && wait < 8) { // something left open on top
                    wbAt = wait;
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    acted();
                    log("a sheet is open — back");
                    return;
                }
                N box = null; // the EditText — its wrapper View has the same id and takes no text
                for (N x : ns) if (x.edit && x.id.equals("resource-search")) { box = x; break; }
                if (box == null) for (N x : ns) if (x.edit && nz(x.label).contains("بحث")) { box = x; break; }
                if (box != null) { type(box, wbNo, "رقم الطلب"); go(41); return; }
                N tab = lowest(ns, "الطلبات");
                if (tab != null && wait % 3 == 0) { wbAt = wait; tap(tab, "تبويب الطلبات"); return; }
                if (wait % 4 == 1 && findText(ns, "كل الطلبات") != null) revealHeader();
                if (wait > 16) stop("ما لقيت خانة البحث في الطلبات. أرسل السجل 📄");
                return;
            }

            case 41: { // the searched order: tick its box
                wait++;
                N row = wbRow(ns);
                if (row == null || wait < 3) {
                    if (wait == 5 && android.os.Build.VERSION.SDK_INT >= 30 && lastTyped != null) { // the list didn't filter: press «بحث» on the keyboard
                        lastTyped.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
                        log("search: enter");
                    }
                    if (wait > 15) stop("ما لقيت الطلب #" + wbNo + " في قائمة الطلبات");
                    return;
                }
                hideKeyboard();
                wbBefore.clear();
                for (N x : ns) wbBefore.add(x.norm + "@" + x.r.left);
                wbWant = wbInvoice ? 1 : 0;
                go(42);
                return;
            }

            case 42: { // open «إجراءات الطلب» (for the status first, then for the label)
                wait++;
                if (button(ns, "تغيير حالة الطلب") != null || button(ns, "طباعة بوليصة الشحن") != null || button(ns, "طباعة فاتورة الطلب") != null) {
                    StringBuilder items = new StringBuilder();
                    for (N x : ns) if (!x.edit && !x.norm.isEmpty() && !wbBefore.contains(x.norm + "@" + x.r.left)) items.append('«').append(x.label).append("» ");
                    log("order actions: " + items.toString().trim());
                    if (wbWant == 0) {
                        N r0 = wbRow(ns);
                        String st = r0 == null ? "" : r0.norm;
                        for (String done : new String[]{"تم التنفيذ", "جاري التوصيل", "تم الشحن", "تم التوصيل"})
                            if (st.contains(nz(done))) {
                                log("order is already «" + done + "» — the label is ready: no status change");
                                host.say("📦 الطلب #" + wbNo + " منفّذ من قبل — أطلع البوليصة بس");
                                order.done = true;
                                wbWant = 1;
                                break;
                            }
                    }
                    if (wbWant == 0) { // a new label: is there money in the wallet?
                        float w = Order.wallet(svc);
                        int need = Order.labelCost(svc, order);
                        log("wallet: " + (w < 0 ? "not set" : Order.money(w)) + " (label needs " + need + ")");
                        if (w >= 0 && w < need) {
                            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                            stop("⛔ رصيد المحفظة " + Order.money(w) + " ريال ما يكفي (البوليصة تحتاج " + need + "). الطلب باقي «بإنتظار المراجعة». اشحن المحفظة وعدّل الرصيد في التطبيق، وبعدها اضغط 📦");
                            return;
                        }
                    }
                    go(wbWant == 0 ? 43 : 47);
                    return;
                }
                if (!wbNewLogged && wait == 2) { // what showed up after ticking the order (to learn the page)
                    wbNewLogged = true;
                    StringBuilder items = new StringBuilder();
                    for (N x : ns) if (!x.edit && !x.norm.isEmpty() && !wbBefore.contains(x.norm + "@" + x.r.left)) items.append('«').append(x.label).append("» ");
                    log("new after ticking: " + items.toString().trim());
                }
                if (wait < 2 || wait - wbAt < 3) return; // keyboard going down, or the last tap still opening
                N row = wbRow(ns);
                if (row != null && wbDotTaps < 3) {
                    if (!wbTicked(row)) { // ✓ first (Salla shows «㚳» before the number once it's ticked), then «•••»
                        if (wbTickTries < 4) { wbTickTries++; wbAt = wait; wbTick(row); return; }
                        log("✓ not showing after " + wbTickTries + " tries — «•••» anyway");
                    } else log("order is ticked ✓");
                    wbDotTaps++; wbAt = wait; wbDots(row);
                    return;
                }
                N act = wbActions(ns);
                if (act != null && wbActTaps < 4) { wbActTaps++; wbAt = wait; tap(act, "إجراءات الطلب"); return; }
                if (!wbOpened && row != null) { wbOpened = true; wbAt = wait; clickNode(row, "فتح الطلب #" + wbNo); return; }
                if (wait > 22) stop("حددت الطلب بس ما لقيت «إجراءات الطلب». أرسل السجل 📄");
                return;
            }

            case 43: { // «تغيير حالة الطلب» → the status choices
                wait++;
                if (wbDoneChip(ns) != null) { go(44); return; }
                if (wait % 3 == 1 && (n = button(ns, "تغيير حالة الطلب")) != null) { tap(n, "تغيير حالة الطلب"); return; }
                if (wait > 14) stop("ضغطت «تغيير حالة الطلب» وما طلعت الحالات. أرسل السجل 📄");
                return;
            }

            case 44: { // «تم التنفيذ» once; the form is open when its boxes (ids boxes / send_status_sms) exist, even below the screen
                wait++;
                if (wbFormOpen(ns)) { log("«تم التنفيذ» form is open"); wbForm = 0; wbCartonTaps = 0; go(45); return; }
                if (wbChipTaps > 0 && wait - wbAt < 3) return;
                N chip = wbDoneChip(ns); // where it is now (the window moves)
                if (chip != null && wbChipTaps < 3) { wbChipTaps++; wbAt = wait; wbPress(chip, "تم التنفيذ"); return; }
                if (wait > 20) stop("اخترت «تم التنفيذ» وما طلع نموذج التنفيذ. أرسل السجل 📄");
                return;
            }

            case 45: { // عدد الكراتين = 1 (a dropdown), SMS and «عدم ارسال تفاصيل المنتجات» left unticked, then «تنفيذ الإجراء»
                wait++;
                N exec = wbExec(ns); // may be below the screen (null) while the form is open
                if (exec == null && !wbFormStillOpen()) { if (wait > 10) stop("راح نموذج «تم التنفيذ» قبل لا أعبّيه. أرسل السجل 📄"); return; }
                if (wait - wbAt < 2) return;
                wbAt = wait;
                if (wbForm == 0) { // open the cartons list
                    if (wbCartonTaps >= 4) { stop("ما قدرت أختار «عدد الكراتين». اختر 1 بيدك واضغط «تنفيذ الإجراء»"); return; }
                    N box = byId(ns, "boxes");
                    if (box == null) {
                        if (anywhere("boxes") == null) { log("no cartons box in this form — straight to «تنفيذ الإجراء»"); wbForm = 3; return; }
                        swipe(true);
                        log("cartons box is below the screen — moving the window up");
                        return;
                    }
                    wbBefore.clear();
                    for (N x : ns) wbBefore.add(x.norm + "@" + x.r.left + "," + x.r.top);
                    wbCartonTaps++;
                    wbPress(box, "عدد الكراتين");
                    wbForm = 1;
                    return;
                }
                if (wbForm == 1) { // the list is open: 1 is pressed ONCE (a second press un-picks it), then the list is closed
                    N one = null, close = null;
                    StringBuilder nu = new StringBuilder();
                    for (N x : ns) {
                        if (x.edit || wbBefore.contains(x.norm + "@" + x.r.left + "," + x.r.top)) continue;
                        if (nu.length() < 300) nu.append('«').append(x.label).append(x.checkable ? (x.checked ? "(●)" : "(○)") : "").append("» ");
                        if (digits(x.norm).equals("1") && x.norm.length() <= 3 && (one == null || x.r.top < one.r.top)) one = x;
                        if (x.norm.equals("⬵") && (close == null || x.r.top > close.r.top)) close = x;
                    }
                    log("cartons list: " + nu.toString().trim());
                    if (one == null) { wbForm = 0; return; } // not open yet: tap the box again
                    wbListClose = close;
                    if (!wbOnePicked) { wbOnePicked = true; wbPress(one, "1 كرتون"); wbForm = 5; return; }
                    // already pressed before: press again only if it reads as NOT picked
                    if (one.checkable && !one.checked) { wbPress(one, "1 كرتون (كان مو محدد)"); wbForm = 5; return; }
                    if (one.checkable && one.checked) { log("1 is picked ✓"); wbForm = 5; return; }
                    stop("ما قدرت أتأكد إن «عدد الكراتين» = 1. اختر 1 بيدك واضغط «تنفيذ الإجراء»");
                    return;
                }
                if (wbForm == 5) { // close the cartons list with its own ⬵ (not the window's)
                    N close = null;
                    for (N x : ns) if (!x.edit && x.norm.equals("⬵") && !wbBefore.contains(x.norm + "@" + x.r.left + "," + x.r.top) && (close == null || x.r.top > close.r.top)) close = x;
                    if (close != null) wbPress(close, "إغلاق قائمة الكراتين"); // only while the list is really still open
                    else log("cartons list closed by itself");
                    wbForm = 3;
                    return;
                }
                if (wbForm == 2) wbForm = 3;
                if (exec == null) { // below the screen: move the window up till it shows
                    if (++wbExecScrolls > 6) { stop("ما بان زر «تنفيذ الإجراء». اضغطه بيدك"); return; }
                    swipe(true);
                    log("«تنفيذ الإجراء» is below the screen — moving the window up");
                    return;
                }
                wbExecTaps++;
                wbPress(exec, "تنفيذ الإجراء");
                go(46);
                return;
            }

            case 46: { // waiting for Salla to apply «تم التنفيذ»
                wait++;
                N exec = wbExec(ns);
                if (exec != null || wbFormStillOpen()) {
                    if (findText(ns, "اختر قيمة واحدة") != null && wbCartonFix < 1) { // Salla: cartons empty
                        wbCartonFix++;
                        log("Salla says the cartons are empty — choosing again");
                        wbForm = 0; wbCartonTaps = 0;
                        go(45);
                        return;
                    }
                    N e = problem(ns);
                    if (e != null && wait >= 3) { log("Salla says: " + e.label); stop("⛔ سلة رفضت «تم التنفيذ»: " + e.label); return; }
                    if (wait == 6 && wbExecTaps < 2 && exec != null) { wbExecTaps++; wbPress(exec, "تنفيذ الإجراء (مرة ثانية)"); return; }
                    if (wait > 20) stop("ضغطت «تنفيذ الإجراء» والنموذج ما تسكّر. شيّك على الطلب");
                    return;
                }
                if (wait < 3) return;
                log("status changed: تم التنفيذ ✅ (" + hints(ns) + ")");
                order.done = true;
                float w = Order.wallet(svc);
                if (w >= 0) {
                    float left = Math.max(0, w - Order.labelCost(svc, order));
                    Order.setWallet(svc, left);
                    log("wallet: " + Order.money(w) + " → " + Order.money(left));
                    if (left < 60) host.say("💰 باقي " + Order.money(left) + " ريال في محفظة سلة");
                }
                wbWant = 1; wbActTaps = 0; wbDotTaps = 0; wbTickTries = 0;
                go(42);
                return;
            }

            case 47: { // «طباعة بوليصة الشحن» (Salla may need a moment to issue the label)
                wait++;
                N pr = button(ns, wbTarget());
                if (pr == null && !wbInvoice) pr = button(ns, "طباعة البوليصة");
                if (pr == null && wbInvoice) pr = button(ns, "طباعة الفاتورة");
                boolean sheetOpen = button(ns, "تغيير حالة الطلب") != null || button(ns, "نسخ رابط الدفع") != null
                        || button(ns, "طباعة بوليصة الشحن") != null || button(ns, "رفع شكوى") != null || findText(ns, "فاتورة الطلب") != null;
                if (pr == null && sheetOpen) { // the list is open but the button is lower: move inside it, never tap its title
                    if (wait - wbAt >= 2) {
                        if (++wbSheetScrolls > 6) { stop("ما لقيت «" + wbTarget() + "» في قائمة الإجراءات. أرسل السجل 📄"); return; }
                        wbAt = wait;
                        swipe(true);
                        log("«" + wbTarget() + "» is lower in the actions list — moving it up");
                    }
                    return;
                }
                if (pr == null) { // the list is closed: open it again from the order's row («•••»), else the ⌄ on the order page
                    if (wait - wbAt >= 3) {
                        N row = wbRow(ns), act = wbActions(ns);
                        if (row != null && wbDotTaps < 3) { wbDotTaps++; wbAt = wait; wbDots(row); }
                        else if (act != null && wbActTaps < 6) { wbActTaps++; wbAt = wait; tap(act, "إجراءات الطلب"); }
                    }
                    if (wait > 25) stop("ما لقيت «" + wbTarget() + "». أرسل السجل 📄");
                    return;
                }
                if (!pr.enabled) {
                    if (wait % 6 == 0) {
                        if (++wbRetries > 8) { stop(wbWhat() + " ما جهزت للحين. جرّب بعد دقيقة"); return; }
                        log("label not ready yet — closing the sheet and trying again (" + wbRetries + ")");
                        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                        acted();
                        wbActTaps = 0; wbDotTaps = 0;
                        go(42);
                    }
                    return;
                }
                tap(pr, wbTarget());
                wbBrowserAt = System.currentTimeMillis();
                wbUrlTapped = false;
                go(48);
                return;
            }
        }
    }

    private int printBacks, printBackAt = -10, staleTries;
    private boolean staleSheet, staleDone;

    /** Step 86: after the invoice — «back» till Salla is on top again (print screen, Chrome), then the orders list (step 30). */
    private void leavePrint() {
        wait++;
        if (sallaOnTop()) { log("back in Salla — to the orders list"); backs = 0; backAt = -10; go(30); return; }
        if (wait > 20 || printBacks >= 6) { log("Salla not back on top — the confirmation goes anyway"); stop(doneMsg); return; }
        if (wait - printBackAt < 2) return;
        printBacks++; printBackAt = wait;
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        acted();
        log("back (close the print screen / browser) " + printBacks);
    }

    /** Steps 48–49: the label opened in the browser — read its address, download it as a PDF. */
    private void browserStep() {
        if (step == 49) {
            if (inlineInvoice) wait++;
            if (inlineInvoice && (wbFile != null || wbErr != null || wait > 40)) { // the order is created either way: its ✅ goes on
                log(wbFile != null ? "invoice ready ✓" : "invoice not downloaded — the confirmation goes without it");
                printBacks = 0; printBackAt = -10; go(86); // close the print screen and Chrome, back to the orders list
                return;
            }
            if (wbFile != null) { stop(wbInvoice ? "🧾✅ فاتورة الطلب #" + wbNo + " جاهزة" : "📦✅ بوليصة الطلب #" + wbNo + " جاهزة"); return; }
            if (wbErr != null) { stop("⛔ ما قدرت أنزّل " + wbWhat() + " (" + wbErr + ")"); return; }
            if (++wait > 60) stop("⛔ تنزيل " + wbWhat() + " طوّل");
            return;
        }
        wait++;
        String url = null, pkg = "";
        AccessibilityNodeInfo bar = null;
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null) continue;
                String p = r.getPackageName().toString();
                if (p.equals(svc.getPackageName()) || p.equals("com.android.systemui")) continue;
                r.refresh();
                java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
                q.add(r);
                int seen = 0;
                while (!q.isEmpty() && seen++ < 3000) {
                    AccessibilityNodeInfo a = q.poll();
                    if (a == null) continue;
                    String id = a.getViewIdResourceName() == null ? "" : a.getViewIdResourceName();
                    String t = a.getText() == null ? "" : a.getText().toString().trim();
                    boolean isBar = id.endsWith("url_bar") || id.endsWith("location_bar_edit_text") || id.endsWith("url_field") || id.endsWith("mozac_browser_toolbar_url_view");
                    if (isBar && bar == null) bar = a;
                    if (!t.isEmpty() && t.length() < 2000 && (isBar || t.matches("(?i)(https?://)?[\\w.-]*salla\\.\\w+/\\S+") || t.matches("(?i)https?://\\S+\\.pdf\\S*"))) {
                        if (url == null || isBar) { url = t; pkg = p; }
                    }
                    for (int i = 0; i < a.getChildCount(); i++) { AccessibilityNodeInfo c = a.getChild(i); if (c != null) q.add(c); }
                }
                if (url != null && !Bubble.isSalla(p)) break;
            }
        } catch (Exception e) { log("browser read: " + e); }
        if (url != null) {
            boolean cut = url.contains("…") || url.endsWith("...") || !url.contains("/");
            if (cut && bar != null && !wbUrlTapped) { // shortened on screen: tap the address bar to see it whole
                wbUrlTapped = true;
                bar.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                acted();
                log("address shortened (" + url + ") — tapping the bar");
                return;
            }
            if (!cut) {
                java.util.regex.Matcher pm = java.util.regex.Pattern.compile("(?i)(https?://)?[^\\s]+?\\.pdf(\\?[^\\s]*)?").matcher(url);
                if (pm.find()) url = pm.group(); // Chrome's bar also says e.g. ". Connection is not secure"
                else url = url.split("\\s+")[0].replaceAll("[.,،]+$", "");
                if (!url.matches("(?i)^https?://.*")) url = "https://" + url;
                log((wbInvoice ? "invoice" : "label") + " address (" + pkg + "): " + url);
                if (wbUrlTapped) svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); // leave the address bar
                final String u = url;
                go(49);
                new Thread(() -> {
                    for (int t = 1; t <= 3; t++) {
                        try { wbFile = Waybill.fetch(svc, u, (wbInvoice ? "inv-" : "") + wbNo); return; }
                        catch (Exception e) {
                            log("📦 download failed (" + t + "/3): " + e);
                            if (t == 3) { wbErr = e.getMessage() == null ? e.toString() : e.getMessage(); return; }
                            try { Thread.sleep(2500L * t); } catch (InterruptedException ignored) {}
                        }
                    }
                }).start();
                return;
            }
        }
        if (wait % 5 == 0) log("waiting for the label page… (on screen: " + (pkg.isEmpty() ? "?" : pkg) + ")");
        if (wait > 20 && inlineInvoice) { log("the invoice page didn't open — the confirmation goes without it"); printBacks = 0; printBackAt = -10; go(86); return; }
        if (wait > 20) {
            if (sallaOnTop() && wbRetries++ < 3) { log("the label didn't open — trying again"); wbActTaps = 0; wbDotTaps = 0; wbWant = 1; go(42); return; }
            stop("⛔ ما قدرت أقرأ رابط " + wbWhat());
        }
    }

    private int createRetries;
    private int confirmTaps, sheetCloses, backs, tabTaps, backAt = -10, linkPhase, linkTries, linkAt = -10;
    private long clipBefore;

    private String findUrl(ArrayList<N> ns) {
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("https?://\\S+");
        for (N x : ns) {
            java.util.regex.Matcher m = p.matcher(x.text + " " + x.label);
            if (m.find()) return m.group();
        }
        return null;
    }

    private void gotLink(String url) {
        order.payLink = url;
        order.save(svc);
        log("payment link: " + url);
        go(30);
    }
    private String doneMsg = "";
    private int retryTaps, closedTicks, verifyTicks;
    private boolean verifyFailed, refreshed;

    /** The receipt never uploaded: stop BEFORE «إنشاء الطلب» — nothing is created and nothing goes to the customer. */
    private void uploadFailed() {
        log("receipt upload failed — stopping before «إنشاء الطلب»");
        stop("⛔ سلة ما قبلت صورة الإيصال (" + uploadRetries + " محاولات) — ما أنشأت الطلب ولا أرسلت شي للعميل. ارفع الإيصال بيدك، احفظ الدفع، واضغط «إنشاء الطلب»");
    }

    /** Back on the orders list: the new order's row must be a real order (not «مسودة»), and paid if it should be. ✅ (and the WhatsApp) only then. */
    private void verifyOrder(ArrayList<N> ns) {
        String no = order.sallaNo == null ? "" : order.sallaNo;
        if (no.isEmpty() || !doneMsg.startsWith("✅")) { stop(doneMsg); return; }
        N row = null;
        for (N x : ns) if (!x.edit && x.norm.contains("#" + no)) { row = x; break; }
        if (row == null) {
            if (++verifyTicks == 4 && !refreshed) { N r = button(ns, "تحديث"); if (r == null) r = findText(ns, "تحديث"); if (r != null) { refreshed = true; tap(r, "تحديث القائمة"); } }
            if (verifyTicks < 10) return;
            notVerified("⚠️ ما لقيت الطلب #" + no + " في قائمة الطلبات عشان أتأكد منه — ما أرسلت شي للعميل. شيّك عليه في سلة");
            return;
        }
        log("order row: " + row.label);
        if (row.norm.contains(nz("مسودة"))) {
            notVerified("❌ الطلب #" + no + " باقي «مسودة» في سلة — ما انحفظ، وما أرسلت شي للعميل. افتحه واضغط «إنشاء الطلب» بيدك");
            return;
        }
        if (order.paid() && (row.norm.contains(nz("بإنتظار الدفع")) || row.norm.contains(nz("بانتظار الدفع")) || row.norm.contains(nz("ارسال رابط الدفع")))) {
            notVerified("⚠️ الطلب #" + no + " انضاف بس «غير مدفوع» وبدون إيصال — ما أرسلت شي للعميل. عدّل الدفع وارفع الإيصال بيدك");
            return;
        }
        log("verified in the orders list ✓");
        stop(doneMsg);
    }

    private void notVerified(String why) {
        verifyFailed = true;
        order.done = false;
        order.save(svc);
        stop(why);
    }
    private long confirmAt, lastActionAt;
    private boolean earlyArmed;

    /** The order was just confirmed: Salla is switching pages, don't let the bubble stop us now. */
    boolean finishing() { return running && (step == 30 || step == 31 || (confirmTaps > 0 && System.currentTimeMillis() - confirmAt < 10_000)); }

    /** After a tap or typing, check the screen as soon as it changes instead of waiting the whole second. */
    private void acted() { lastActionAt = System.currentTimeMillis(); earlyArmed = true; }

    void onScreenChanged() {
        if (!running || !earlyArmed) return;
        long since = System.currentTimeMillis() - lastActionAt;
        if (since < 350) return;
        earlyArmed = false;
        h.removeCallbacks(tick);
        h.postDelayed(tick, 150);
    }
    private boolean noShipping;

    /** «#300838545» on the new order's page. */
    private String orderNumber(ArrayList<N> ns) {
        for (N n : ns) {
            if (n.edit) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^#(\\d{6,})$").matcher(n.norm.trim());
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private boolean filledFirst, filledLast, filledMobile;
    private boolean mapSet, mapTyped, addingAgain;
    private long customerSavedAt;
    // ------------------------------------------------------------------ «جيب منتجاتي من سلة» (steps 50–51)

    private boolean syncing;
    private final java.util.LinkedHashMap<String, Catalog.Product> synced = new java.util.LinkedHashMap<>();
    /** names seen whose picture was never wholly on screen — kept (without a picture) only if the list ends first */
    private final java.util.LinkedHashMap<String, Catalog.Product> noPic = new java.util.LinkedHashMap<>();
    private int syncIdle, syncScrolls, syncShotsPending;
    private String syncLastSig = "";

    static Pilot sync(AccessibilityService svc, Host host) {
        Order o = new Order();
        Pilot p = new Pilot(svc, host, o);
        p.syncing = true;
        return p;
    }

    /** One node of the product list, kept with its class (pictures have no text). */
    private static final class V { String text = "", cls = ""; Rect r = new Rect(); boolean edit; }

    private void walkAll(AccessibilityNodeInfo n, ArrayList<V> out, int depth) {
        if (n == null || depth > 60 || out.size() > 4000) return;
        if (n.isVisibleToUser()) {
            V v = new V();
            CharSequence t = n.getText(), d = n.getContentDescription();
            v.text = (t != null ? t.toString() : d != null ? d.toString() : "").trim();
            v.cls = n.getClassName() == null ? "" : n.getClassName().toString();
            v.edit = n.isEditable();
            n.getBoundsInScreen(v.r);
            if (!v.r.isEmpty()) out.add(v);
        }
        for (int i = 0; i < n.getChildCount(); i++) walkAll(n.getChild(i), out, depth + 1);
    }

    private static boolean isType(String t) {
        return t.matches("^(?:منتج ملموس|منتج رقمي|منتج رقمى|خدمة حسب الطلب|خدمه حسب الطلب|مجموعة منتجات|مجموعه منتجات|بطاقة رقمية|بطاقه رقميه|اكل|أكل|طعام|حجوزات|اشتراك)$");
    }

    private static boolean isNumber(String t) { return t.matches("^[\\d٠-٩][\\d٠-٩.,٫٬]*$"); }

    /** Salla's own product picker (طلب جديد → ابحث عن منتج) shows the names as text — the «المنتجات» page hides them. */
    private void syncStep(AccessibilityNodeInfo root, ArrayList<N> ns) {
        wait++;
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        N box = productSearch(ns);
        if (step == 50) { // to the picker: الطلبات → طلب جديد (an old draft opens on its order page: «إضافة منتج» there)
            if (box != null) { log("product picker is open"); hideKeyboard(); go(51); return; }
            if (wait - syncAt < 3) return;
            syncAt = wait;
            N addNew = byId(ns, "add-new");
            if (addNew != null) { tap(addNew, "طلب جديد"); return; }
            N add = findText(ns, "إضافة منتج");
            if (add != null && isOrderPage(ns)) { tap(add, "إضافة منتج"); return; }
            N tab = lowest(ns, "الطلبات");
            if (tab != null) { tap(tab, "تبويب الطلبات"); return; }
            if (wait > 30) stop("ما قدرت أفتح قائمة المنتجات («طلب جديد»). أرسل السجل 📄");
            return;
        }
        // step 51: the names on screen (the search box scrolls away with the list), then move the list up
        if (wait - syncAt < 3 || syncShotsPending > 0) return;
        if (syncSwipeDue) { syncSwipeDue = false; syncScrolls++; syncAt = wait; slowSwipe(); return; } // after the screenshot: never mid-move
        int bar = barTop(m);
        int listTop = box != null ? box.r.bottom : headerBottom();
        if (box == null && wait < 3 && synced.isEmpty()) return;
        ArrayList<N> names = new ArrayList<>();
        for (N x : ns) {
            if (x.edit || x.r.top < listTop || x.r.bottom >= bar || inBar(x) || inHeader(x)) continue;
            if (x.text.replaceAll("[^\\p{L}]", "").length() < 2 || !meaningful(x.norm)) continue;
            names.add(x);
        }
        int found = 0, seen = 0;
        ArrayList<Object[]> shots = new ArrayList<>();
        int half = m.widthPixels / 2, pad = (int) (12 * m.density);
        boolean canShoot = android.os.Build.VERSION.SDK_INT >= 30;
        for (N x : names) {
            String nm = x.text.replaceAll("\\s+", " ").trim();
            String k = Catalog.key(nm);
            if (k.isEmpty() || synced.containsKey(k)) continue;
            // the card: from this name down to the next name in the same column (two cards a row)
            boolean rightCol = x.r.centerX() > half;
            int left = rightCol ? half : 0, right = rightCol ? m.widthPixels : half;
            int top = x.r.top - pad / 2, bottom = -1;
            for (N y : names) if (y != x && y.r.top > x.r.top + 20 * m.density && (y.r.centerX() > half) == rightCol)
                bottom = bottom < 0 ? y.r.top - pad / 2 : Math.min(bottom, y.r.top - pad / 2);
            boolean known = bottom > 0;
            if (!known) bottom = top + (int) ((right - left) * 1.6f); // no card under it on screen: a card is about this tall
            boolean whole = bottom <= bar && top >= listTop - pad;
            log("  «" + nm + "» name " + x.r.toShortString() + " card " + left + "," + top + "-" + right + "," + bottom + (known ? "" : " (est)") + (whole ? "" : " CUT"));
            if (!noPic.containsKey(k) && !synced.containsKey(k)) seen++;
            if (canShoot && !whole) {
                if (!noPic.containsKey(k)) { Catalog.Product q = new Catalog.Product(); q.name = nm; noPic.put(k, q); }
                continue;
            }
            Catalog.Product p = new Catalog.Product();
            p.name = nm;
            synced.put(k, p);
            noPic.remove(k);
            found++;
            if (canShoot) shots.add(new Object[]{p, new Rect(left, top, right, Math.min(bottom, bar)), k});
        }
        log("products: +" + found + " (" + synced.size() + " so far), pictures " + shots.size());
        if (found == 0 && seen == 0) syncIdle++; else syncIdle = 0;
        if (syncIdle >= 3 || synced.size() >= 800 || syncScrolls > 300) { finishSync(); return; }
        if (!shots.isEmpty() && android.os.Build.VERSION.SDK_INT >= 30) { shoot(shots); syncSwipeDue = true; syncAt = wait; return; }
        syncScrolls++;
        syncAt = wait;
        slowSwipe();
    }
    private boolean syncSwipeDue;

    /** The product list moves a third of the screen, slowly, and the finger rests before lifting: no fling, no row skipped. */
    private void slowSwipe() {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        float x = m.widthPixels / 2f, a = m.heightPixels * 0.68f, b = m.heightPixels * 0.36f;
        host.passThrough();
        if (android.os.Build.VERSION.SDK_INT < 26) { drag(x, a, b, 1500); return; }
        try {
            Path p1 = new Path(); p1.moveTo(x, a); p1.lineTo(x, b);
            final GestureDescription.StrokeDescription s1 = new GestureDescription.StrokeDescription(p1, THROUGH_MS, 1400, true);
            svc.dispatchGesture(new GestureDescription.Builder().addStroke(s1).build(), new AccessibilityService.GestureResultCallback() {
                @Override public void onCompleted(GestureDescription g) {
                    try {
                        Path p2 = new Path(); p2.moveTo(x, b); p2.lineTo(x, b + 1);
                        svc.dispatchGesture(new GestureDescription.Builder().addStroke(s1.continueStroke(p2, 0, 500, false)).build(), null, null);
                    } catch (Exception e) { log("swipe hold: " + e); }
                }
            }, null);
        } catch (Exception e) { log("slow swipe: " + e); drag(x, a, b, 1500); }
    }
    private int syncAt = -10;

    /** One screenshot, cut into each new product's picture (Android 11+). */
    private void shoot(ArrayList<Object[]> shots) {
        syncShotsPending++;
        try {
            svc.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, svc.getMainExecutor(), new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    try {
                        android.graphics.Bitmap hw = android.graphics.Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                        android.graphics.Bitmap bm = hw == null ? null : hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                        r.getHardwareBuffer().close();
                        if (bm != null) for (Object[] s : shots) {
                            Catalog.Product p = (Catalog.Product) s[0];
                            Rect c = (Rect) s[1];
                            c.intersect(0, 0, bm.getWidth(), bm.getHeight());
                            Rect pic = c.width() < 10 || c.height() < 10 ? null : picture(bm, c);
                            if (pic == null) { // nothing picture-like in the card: look again on the next screen (twice at most)
                                String k = (String) s[2];
                                int n = picTries.containsKey(k) ? picTries.get(k) : 0;
                                log("  no picture in «" + p.name + "» card " + c.toShortString() + (n < 2 ? " — again later" : ""));
                                if (n < 2) { picTries.put(k, n + 1); synced.remove(k); noPic.put(k, p); }
                                continue;
                            }
                            android.graphics.Bitmap cut = android.graphics.Bitmap.createBitmap(bm, pic.left, pic.top, pic.width(), pic.height());
                            java.io.File f = new java.io.File(Catalog.imgDir(svc), Integer.toHexString(Catalog.key(p.name).hashCode()) + ".jpg");
                            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { cut.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, o); }
                            p.img = f.getName();
                            log("  picture «" + p.name + "» " + pic.toShortString());
                        }
                    } catch (Exception e) { log("picture: " + e); }
                    syncShotsPending--;
                }
                @Override public void onFailure(int code) { log("screenshot failed (" + code + ")"); syncShotsPending--; }
            });
        } catch (Exception e) { log("screenshot: " + e); syncShotsPending--; }
    }

    private final java.util.HashMap<String, Integer> picTries = new java.util.HashMap<>();

    /**
     * The product photo inside a card: the tallest block of "busy" rows (pixels unlike the card's background),
     * then trimmed left/right. Text lines are thin, the photo is tall. Null if none, or if it runs off the card's bottom.
     */
    private static Rect picture(android.graphics.Bitmap bm, Rect c) {
        int w = c.width(), h = c.height();
        int[] px = new int[w * h];
        bm.getPixels(px, 0, w, c.left, c.top, w, h);
        // the background: the commonest colour on the card's edges
        java.util.HashMap<Integer, Integer> tally = new java.util.HashMap<>();
        for (int i = 0; i < w; i += 3) { tally.merge(px[i] | 0xFF000000, 1, Integer::sum); tally.merge(px[(h - 1) * w + i] | 0xFF000000, 1, Integer::sum); }
        for (int j = 0; j < h; j += 3) { tally.merge(px[j * w] | 0xFF000000, 1, Integer::sum); tally.merge(px[j * w + w - 1] | 0xFF000000, 1, Integer::sum); }
        int bg = 0, most = -1;
        for (java.util.Map.Entry<Integer, Integer> e : tally.entrySet()) if (e.getValue() > most) { most = e.getValue(); bg = e.getKey(); }
        boolean[] busy = new boolean[h];
        for (int j = 0; j < h; j++) {
            int n = 0, all = 0;
            for (int i = 0; i < w; i += 3) { all++; if (far(px[j * w + i], bg)) n++; }
            busy[j] = n > all * 0.12f;
        }
        // tallest run of busy rows (small gaps allowed)
        int bestA = -1, bestB = -1, a = -1, lastBusy = -1, gap = (int) Math.max(4, h * 0.01f);
        for (int j = 0; j <= h; j++) {
            boolean b = j < h && busy[j];
            if (b) { if (a < 0) a = j; lastBusy = j; }
            else if (a >= 0 && j - lastBusy > gap) {
                if (lastBusy - a > bestB - bestA) { bestA = a; bestB = lastBusy; }
                a = -1;
            }
        }
        if (a >= 0 && lastBusy - a > bestB - bestA) { bestA = a; bestB = lastBusy; }
        if (bestA < 0 || bestB - bestA < w * 0.4f) return null;
        if (bestB >= h - 3) return null; // runs off the bottom: the photo is cut
        // trim left/right
        int l = w, r = -1;
        for (int i = 0; i < w; i++) {
            int n = 0, all = 0;
            for (int j = bestA; j <= bestB; j += 3) { all++; if (far(px[j * w + i], bg)) n++; }
            if (n > all * 0.12f) { if (i < l) l = i; r = i; }
        }
        if (r - l < w * 0.3f) return null;
        return new Rect(c.left + l, c.top + bestA, c.left + r + 1, c.top + bestB + 1);
    }

    private static boolean far(int p, int q) {
        int dr = ((p >> 16) & 255) - ((q >> 16) & 255), dg = ((p >> 8) & 255) - ((q >> 8) & 255), db = (p & 255) - (q & 255);
        return dr * dr + dg * dg + db * db > 30 * 30;
    }

    private void finishSync() {
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); // out of the picker, nothing added
        for (java.util.Map.Entry<String, Catalog.Product> e : noPic.entrySet()) if (!synced.containsKey(e.getKey())) synced.put(e.getKey(), e.getValue());
        if (synced.isEmpty()) { stop("ما قدرت أقرأ أي منتج من القائمة. أرسل السجل 📄"); return; }
        Catalog.replace(svc, new ArrayList<>(synced.values()));
        int pics = 0;
        for (Catalog.Product p : synced.values()) if (!p.img.isEmpty()) pics++;
        log("sync done: " + synced.size() + " products, " + pics + " pictures");
        stop("✅ جبت " + synced.size() + " منتج من سلة، منها " + pics + " بصورة");
    }

    private int emptyTicks, productRetries;
    /** the line whose price makes the total equal the message's amount (-1: none); Salla's unit price of each line as read */
    private int flexLine = -1;
    private float[] sallaUnit;

    /** The price is in: make the quantity right (+ / − on the same row), then the next product or on to shipping. */
    private void lineDone(ArrayList<N> ns, N price) {
        int wantQty = 1;
        try { wantQty = Integer.parseInt(lines.get(line)[1]); } catch (Exception ignored) {}
        N qty = null;
        for (N x : ns) if (x.edit && x != price && Math.abs(x.r.centerY() - price.r.centerY()) < price.r.height() && x.r.right <= price.r.left) qty = x;
        int have = wantQty;
        if (qty != null) try { have = Integer.parseInt(digits(qty.text)); } catch (Exception ignored) {}
        if (have != wantQty && qtyFixes < wantQty + 6) {
            boolean up = have < wantQty;
            N b = null;
            for (N x : ns) {
                if (x.edit || Math.abs(x.r.centerY() - price.r.centerY()) >= price.r.height()) continue;
                boolean isPlus = x.text.equals("+") || x.norm.equals("+");
                boolean isMinus = x.norm.equals("−") || x.text.equals("−") || x.text.equals("-");
                if (up ? isPlus : isMinus) b = x;
            }
            if (b != null) { qtyFixes++; tap(b, (up ? "+" : "−") + " (الكمية " + have + " ← " + wantQty + ")"); priceSaveAt = wait; return; }
            log("quantity " + have + " (wanted " + wantQty + "): no +/− found");
        }
        log("product " + (line + 1) + "/" + lines.size() + " ✓ " + product + " × " + have + " @ " + price.text);
        if (line + 1 < lines.size()) {
            line++;
            product = lines.get(line)[0];
            priceTries = 0; saveTaps = 0; blurTaps = 0; qtyFixes = 0; priceMissing = 0; emptyTicks = 0;
            addNext = true;
            wait = 0;
            priceSaveAt = -10;
            return;
        }
        go(4);
    }
    private int mapTries, mapAt = -10;

    private static String englishCity(String dial) {
        switch (dial) { case "974": return "Doha"; case "965": return "Kuwait City"; case "971": return "Dubai"; case "973": return "Manama"; case "968": return "Muscat"; }
        return "";
    }

    private boolean intlFormSeen, dialSet, dialManual, dialTyped, countryTyped, citySet, cityTyped;
    private int countryTaps, countryAt = -10, countrySwipes, editTaps, cityTaps, cityAt = -10;
    private final java.util.HashSet<String> intlFilled = new java.util.HashSet<>();

    /** The order's country on this row: «قطر» / «Qatar» (not a longer text that happens to mention it). */
    private boolean isCountry(N x) {
        String t = x.norm.replaceAll("[^\\p{L} ]", " ").replaceAll("\\s+", " ").trim();
        return t.equals(nz(order.country)) || t.equals(english(order.dial)) || t.startsWith(nz(order.country) + " ") || t.startsWith(english(order.dial) + " ");
    }

    /** A number out of the order's address ("House 16" → 16), or the fallback. */
    private String intlPart(String re, String fallback) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(re).matcher(order.district + " " + order.raw);
        return m.find() ? m.group(1) : fallback;
    }

    /**
     * A short, clean street line for a Gulf address: no country or city, no house/building (it has its own box),
     * no dashes or marks — "Doha qatar - Zone 55 - Baida algaa ST 778 - House 16" → "Baida algaa ST 778 Zone 55".
     */
    private String shortStreet() {
        String d = order.district.replace('_', ' ');
        d = d.replaceAll("(?i)\\b(?:house|villa|building|bldg|flat|apt)\\s*(?:no\\.?|#)?\\s*\\d+", " ")
             .replaceAll("(?:منزل|بيت|فيلا|مبنى|مبني|شقة|شقه)\\s*(?:رقم)?\\s*\\d+", " ");
        String zone = "";
        java.util.regex.Matcher z = java.util.regex.Pattern.compile("(?i)\\b(?:zone|منطقة|منطقه)\\s*(\\d+)").matcher(d);
        if (z.find()) { zone = "Zone " + z.group(1); d = d.replace(z.group(), " "); }
        d = d.replaceAll("(?i)\\b(?:qatar|doha|kuwait|bahrain|manama|oman|muscat|uae|dubai|state of)\\b", " ")
             .replaceAll("(?:قطر|الدوحة|الدوحه|الكويت|البحرين|المنامة|مسقط|عمان|الإمارات|الامارات|دبي)", " ")
             .replaceAll("[\\-_,،.:;#/\\\\|()\\[\\]*+\"']", " ")
             .replaceAll("\\s+", " ").trim();
        String st = (d + (zone.isEmpty() ? "" : " " + zone)).trim();
        if (st.isEmpty()) st = zone.isEmpty() ? capital(order.dial) : zone;
        if (st.length() > 40) st = st.substring(0, 40).replaceAll("\\s+\\S*$", "").trim();
        return st;
    }

    /** «Zone 55» out of the address, else the city in English (Salla takes the district in English only). */
    private String englishZone() {
        java.util.regex.Matcher z = java.util.regex.Pattern.compile("(?i)(?:zone|منطقة|منطقه)\\s*(\\d+)").matcher(order.district + " " + order.raw);
        return z.find() ? "Zone " + z.group(1) : englishCity(order.dial);
    }

    private static String capital(String dial) {
        switch (dial) { case "974": return "الدوحة"; case "965": return "الكويت"; case "971": return "دبي"; case "973": return "المنامة"; case "968": return "مسقط"; }
        return "";
    }
    private int dialTaps, dialAt = -10, dialWait;

    /**
     * Gulf customer: the mobile box sits after a «+966 ⥥» country picker. Open it, search the code, pick the
     * country; if that can't be done, ask for it by hand and wait till the picker shows the right code.
     */
    private boolean pickDial(ArrayList<N> ns, N mobileBox) {
        String dial = order.intl() ? order.dial : "966", country = order.intl() ? order.country : "السعودية";
        String want = "+" + dial;
        dialWait++;
        N pk = null; // the picker: a short "+966 ⥥" next to the mobile box
        for (N x : ns) {
            if (x.edit) continue;
            String t = x.norm.replaceAll("[^+0-9]", "");
            // the picker itself shows the arrow («+966 ⥥»); the rows of its open list («قطر +974») don't
            if (t.matches("\\+\\d{1,4}") && x.norm.contains("⥥") && x.norm.length() <= 12 && Math.abs(x.r.centerY() - mobileBox.r.centerY()) < 150) pk = x;
            else if (pk == null && t.isEmpty() && x.norm.trim().equals("⥥") && Math.abs(x.r.centerY() - mobileBox.r.centerY()) < 150) pk = x; // an empty picker: only its arrow
        }
        if (pk != null && pk.norm.replaceAll("[^+0-9]", "").equals(want)) {
            dialSet = true; dialManual = false; log("country code " + want + " chosen");
            return true;
        }
        if (dialManual) {
            if (dialWait % 25 == 0) host.say("📱 اختر مفتاح الدولة " + want + " (" + country + ") جنب رقم الجوال بيدك، وأنا أكمل");
            if (dialWait > 600) stop("ما تغيّر مفتاح الجوال لـ " + want + ". غيّره وكمّل بيدك");
            return true;
        }
        if (dialWait - dialAt < 2) return true;
        // the list is open: a search box, then the country's row
        if (dialTaps > 0) {
            N row = null;
            for (N x : ns) {
                if (x.edit || x == pk || x.norm.length() > 60) continue;
                String t = x.norm.replaceAll("\\s", "");
                if (t.contains(want) || t.contains(dial + "+") || x.norm.contains(Order.norm(country)) || x.norm.contains(english(dial)))
                    if (pk == null || Math.abs(x.r.centerY() - pk.r.centerY()) > 20) { row = x; break; }
            }
            if (row != null) { tap(row, "الدولة " + row.label); dialAt = dialWait; return true; }
            if (!dialTyped) for (N x : ns) {
                if (!x.edit || x == mobileBox) continue;
                String l = nz(x.label);
                if (l.contains("بحث") || l.contains("search") || l.contains("country") || l.contains("الدوله")) { type(x, dial, "بحث الدولة"); dialTyped = true; dialAt = dialWait; return true; }
            }
        }
        if (pk != null && dialTaps < 3 && (dialTaps == 0 || dialWait - dialAt > 5)) { dialTaps++; tap(pk, "مفتاح الدولة " + pk.label); dialAt = dialWait; return true; }
        if (dialWait > 14) {
            dialManual = true; dialWait = 0;
            log("country picker: couldn't do it — asking for it by hand");
            host.say("📱 اختر مفتاح الدولة " + want + " (" + country + ") جنب رقم الجوال بيدك، وأنا أكمل");
        }
        return true;
    }

    /** The «+966 ⥥» picker next to the mobile box shows no code (Salla sometimes leaves it empty). */
    private boolean dialEmpty(ArrayList<N> ns, N box) {
        boolean code = false, arrow = false;
        for (N x : ns) {
            if (x.edit || Math.abs(x.r.centerY() - box.r.centerY()) > 150) continue;
            if (x.norm.contains("⥥")) arrow = true;
            if (x.norm.replaceAll("[^+0-9]", "").matches("\\+\\d{1,4}")) code = true;
        }
        return arrow && !code;
    }

    private static String english(String dial) {
        switch (dial) { case "974": return "qatar"; case "965": return "kuwait"; case "971": return "emirates"; case "973": return "bahrain"; case "968": return "oman"; case "966": return "saudi"; }
        return "\u0000";
    }

    private boolean fillCustomer(ArrayList<N> ns) {
        for (N n : ns) {
            if (!n.edit) continue;
            String l = nz(n.label);
            if (!filledFirst && l.contains("الاسم الاول")) { type(n, order.firstName(), "الاسم الأول"); filledFirst = true; return true; }
            if (!filledLast && (l.contains("الاسم الاخير") || l.contains("العائله"))) {
                String last = order.lastName().isEmpty() ? order.firstName() : order.lastName();
                type(n, last, "الاسم الأخير"); filledLast = true; return true;
            }
            if (!filledMobile && (l.contains("جوال") || l.contains("000-000") || l.contains("966"))) {
                if (order.intl() && !dialSet) return pickDial(ns, n);
                if (!order.intl() && !dialSet && dialEmpty(ns, n)) { log("country code empty — choosing +966"); return pickDial(ns, n); }
                type(n, mobile, "رقم الجوال"); filledMobile = true; return true;
            }
        }
        return false;
    }

    /** Scroll down the long order page to find something, then back up; give up after that. */
    private String posSig = "", posBeforeSeek = "";
    private int noMove;
    private boolean seekUp, seekSwipe, settle;

    /** Words AND where they sit: the page has moved if anything moved, even when the same words stay on screen. */
    private String positions(ArrayList<N> ns) {
        StringBuilder b = new StringBuilder();
        int k = 0;
        for (N n : ns) if (!n.edit && !n.norm.isEmpty() && k++ < 40) b.append(n.norm).append('@').append(n.r.top).append('|');
        return Integer.toHexString(b.toString().hashCode());
    }

    /** The top of the order page: «العودة لتفاصيل الطلب» / «تعديل الطلب» with «المنتجات». */
    private boolean atTop() {
        return findText(lastNs, "العودة لتفاصيل الطلب") != null
                || (findText(lastNs, "تعديل الطلب") != null && findText(lastNs, "المنتجات") != null);
    }

    /**
     * Look for something on the long order page. After every scroll it waits a second for the page to settle
     * before judging whether it moved. Going down, two "didn't move" mean the bottom: turn up. Going up it only
     * gives up at the real top of the order page; a stuck page just gets the other way of scrolling.
     */
    private void seek(String what) {
        if (settle) { settle = false; return; }
        if (scrollsDown + scrollsUp > 0) {
            if (posSig.equals(posBeforeSeek)) noMove++; else noMove = 0;
            if (noMove == 1) seekSwipe = !seekSwipe;
            if (noMove >= 2) {
                noMove = 0;
                if (!seekUp) { seekUp = true; log("bottom of the page — turning up"); }
                else if (atTop()) { stop("وصلت أول الصفحة وما لقيت «" + what + "». أرسل السجل 📄"); return; }
                else { seekSwipe = !seekSwipe; log("page didn't move — trying again"); }
            }
        }
        if (!seekUp && scrollsDown >= 10) seekUp = true;
        if (seekUp && scrollsUp >= 20) { stop("ما لقيت «" + what + "». أرسل السجل 📄"); return; }
        posBeforeSeek = posSig;
        if (seekUp) scrollsUp++; else scrollsDown++;
        boolean done = false;
        if (!seekSwipe) {
            AccessibilityNodeInfo r = root();
            AccessibilityNodeInfo sc = r == null ? null : biggestScrollable(r);
            done = sc != null && sc.performAction(seekUp ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        }
        if (!done) swipe(!seekUp);
        settle = true;
        log((seekUp ? "scroll ↑" : "scroll ↓") + (seekSwipe || !done ? " (finger)" : "") + " looking for " + what);
    }

    // ------------------------------------------------------------------ finding things

    private static final class N {
        AccessibilityNodeInfo node;
        String text = "", label = "", norm = "", id = "";
        boolean edit, checkable, checked, enabled = true;
        Rect r = new Rect();
    }

    private N button(ArrayList<N> ns, String w) {
        String nw = nz(w);
        for (N n : ns) if (!n.edit && !n.norm.isEmpty() && n.norm.length() <= nw.length() + 6 && n.norm.contains(nw)) return n;
        return null;
    }

    private N byId(ArrayList<N> ns, String id) {
        for (N n : ns) if (n.id.equals(id)) return n;
        return null;
    }

    private N buttonBelow(ArrayList<N> ns, String w, int y) {
        String nw = nz(w);
        N best = null;
        for (N n : ns)
            if (!n.edit && n.norm.equals(nw) && n.r.top >= y && (best == null || n.r.top < best.r.top)) best = n;
        return best;
    }

    private N lowest(ArrayList<N> ns, String w) {
        String nw = nz(w);
        N best = null;
        for (N n : ns) if (!n.edit && n.norm.equals(nw) && (best == null || n.r.top > best.r.top)) best = n;
        return best;
    }

    private N findText(ArrayList<N> ns, String w) {
        String nw = nz(w);
        for (N n : ns) if (!n.edit && n.norm.contains(nw) && n.norm.length() < nw.length() + 30) return n;
        return null;
    }

    /** The first box whose label has the first word; if none, the second word… */
    private N edit(ArrayList<N> ns, String... words) {
        for (String w : words) {
            String nw = nz(w);
            for (N n : ns) if (n.edit && nz(n.label).contains(nw)) return n;
        }
        return null;
    }

    /** The product card under the search box. */
    private N valueBelow(ArrayList<N> ns, String v, int y) {
        String nv = nz(v);
        for (N n : ns)
            if (!n.edit && n.r.top > y + 20 && (n.norm.equals(nv) || n.norm.startsWith(nv + " ")
                    || (n.norm.contains(nv) && n.norm.length() < nv.length() + 30))) return n;
        return null;
    }

    private N suggestion(ArrayList<N> ns) {
        String c = code.toLowerCase(Locale.ROOT);
        // Salla lists the matches under the box (#predictions-list); never the box itself
        int top = typedTop();
        N best = null;
        for (N n : ns) if (!n.edit && n.norm.contains(c) && n.r.top >= top && (best == null || n.norm.length() > best.norm.length())) best = n;
        return best;
    }

    /** After the short address is accepted Salla shows "العنوان الوطني: XXXX0000" and fills the street. */
    private boolean pickedSuggestion, payCheckable;
    private int tickAttempt;

    /** Each try hits a different spot of the tick box (right of the words in Arabic pages). */
    private void tickTry(N n, int attempt) {
        float d = svc.getResources().getDisplayMetrics().density;
        int w = svc.getResources().getDisplayMetrics().widthPixels;
        float y = n.r.exactCenterY();
        float x;
        switch (attempt) {
            case 0: x = n.r.right + 22 * d; break;
            case 1: x = n.r.exactCenterX(); break;
            case 2: x = n.r.right + 38 * d; break;
            case 3: {
                AccessibilityNodeInfo c = n.node;
                for (int i = 0; i < 4 && c != null; i++, c = c.getParent())
                    if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { log("click تحويل بنكي (level " + i + ")"); return; }
                return;
            }
            default: x = n.r.right + 10 * d;
        }
        x = Math.min(x, w - 4);
        gesture(x, y);
        log("tick تحويل بنكي try " + attempt + " at " + (int) x + "," + (int) y);
    }

    /** After حفظ the form folds into a summary line: "سمسا - شحن عادي - (مدة الشحن: …)". */
    private boolean addressSaved(ArrayList<N> ns) {
        if (findText(ns, "تم الحفظ بنجاح") != null) return true;
        for (N n : ns) if (!n.edit && n.norm.contains("مده الشحن")) return true;
        return false;
    }

    // ---- not paid: tick the methods the customer may pay with (card, mada, Apple Pay, bank transfer), and only those
    /** The methods the merchant takes for unpaid orders (إعدادات متجري); every other one stays unticked. */
    private String[] payYesCache, payNoCache;
    private String[] payYes() { if (payYesCache == null) payYesCache = Store.payMethods(svc); return payYesCache; }
    private String[] payNo() {
        if (payNoCache == null) {
            java.util.ArrayList<String> no = new java.util.ArrayList<>(java.util.Arrays.asList("الدفع عند الاستلام", "محفظة العميل محلي", "محفظة العميل"));
            for (String m : Store.PAY_ALL) no.add(m);
            no.removeAll(java.util.Arrays.asList(payYes()));
            payNoCache = no.toArray(new String[0]);
        }
        return payNoCache;
    }
    private final java.util.HashMap<String, Integer> methodTries = new java.util.HashMap<>();
    private int methodAt = -10;

    private N methodRow(ArrayList<N> ns, String w) {
        String nw = nz(w);
        for (N x : ns) if (!x.edit && x.norm.equals(nw)) return x;
        return null;
    }

    /** A ticked method shows a tick glyph on its row (to the right of the words); an unticked one shows nothing there. */
    private boolean ticked(ArrayList<N> ns, N t) {
        if (t.checked || radioChecked(t)) return true;
        for (N x : ns) {
            if (x == t || x.edit || x.norm.isEmpty() || meaningful(x.norm)) continue;
            if (Math.abs(x.r.centerY() - t.r.centerY()) < Math.max(30, t.r.height()) && x.r.left > t.r.left) return true;
        }
        return false;
    }

    private void unpaidMethods(ArrayList<N> ns) {
        N bank = methodRow(ns, "تحويل بنكي");
        if (bank == null && findText(ns, "طريقة الدفع") == null) { seek("طريقة الدفع"); return; }
        if (wait - methodAt < 2) return; // let the last tick show
        // first anything that must NOT be ticked, then the ones that must
        for (int pass = 0; pass < 2; pass++) {
            for (String w : pass == 0 ? payNo() : payYes()) {
                N t = methodRow(ns, w);
                if (t == null) continue;
                boolean on = ticked(ns, t);
                if ((pass == 0) != on) continue; // pass 0: untick if on; pass 1: tick if off
                int tries = methodTries.getOrDefault(w, 0);
                if (tries >= 4) continue;
                if (!center(t, w)) return;
                methodTries.put(w, tries + 1);
                methodAt = wait;
                tickTry(t, tries);
                log((pass == 0 ? "untick " : "tick ") + w + " (try " + tries + ")");
                return;
            }
        }
        StringBuilder sum = new StringBuilder();
        for (String w : payYes()) { N t = methodRow(ns, w); sum.append(w).append(t == null ? ":—" : ticked(ns, t) ? ":✓" : ":✗").append(' '); }
        log("payment methods: " + sum.toString().trim());
        if (bank != null) paymentTop = bank.r.bottom;
        if (step >= 60) { saveStage = 0; go(80); return; } // the new order sheet: its own «حفظ تعديلات الدفع»
        go(19);
    }

    private int payAttempt, priceTries, ddTop;
    private String receiptName, pickerPkg = "";
    private boolean pickedReceipt;
    private int addAt = -10, addTaps, pickTries, uploadRetries;
    private String pickerSig = "";
    private final java.util.HashSet<String> beforeList = new java.util.HashSet<>();

    /** True while the bubble must not stop us for leaving Salla (we opened the photo picker ourselves). */
    boolean inPicker() { return running && step == 28; }

    private boolean sallaOnTop() {
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null) continue;
                String p = r.getPackageName().toString();
                if (p.equals(svc.getPackageName())) continue;
                return Bubble.isSalla(p);
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** The first picture in a picker grid: the top row, first from the right in Arabic (left in English). */
    private N firstThumb(ArrayList<N> ns) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        ArrayList<N> sq = new ArrayList<>();
        for (N x : ns) {
            int w = x.r.width(), h = x.r.height();
            if (w < m.widthPixels * 0.18f || w > m.widthPixels * 0.6f || Math.abs(w - h) > w * 0.25f) continue;
            if (x.r.top < m.heightPixels * 0.12f) continue;
            sq.add(x);
        }
        if (sq.isEmpty()) return null;
        int top = Integer.MAX_VALUE;
        for (N x : sq) top = Math.min(top, x.r.top);
        boolean rtl = svc.getResources().getConfiguration().getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL;
        N best = null;
        for (N x : sq) if (Math.abs(x.r.top - top) < x.r.height() / 2
                && (best == null || (rtl ? x.r.right > best.r.right : x.r.left < best.r.left))) best = x;
        return best;
    }


    private int saveTaps, blurTaps, priceMissing, qtyFixes, priceSaveAt = -10;

    /** Top of the keyboard on screen (or the screen bottom). */
    private int kbTop() {
        int top = svc.getResources().getDisplayMetrics().heightPixels;
        try {
            for (AccessibilityWindowInfo w : svc.getWindows())
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { Rect r = new Rect(); w.getBoundsInScreen(r); top = Math.min(top, r.top); }
        } catch (Exception ignored) {}
        return top;
    }

    /** A finger on something harmless outside the price box: the «المنتجات» title, or the blank space by the product name. */
    private void tapOutside(ArrayList<N> ns, N price, int attempt) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        // a plain section title far from the quantity buttons: «خيارات السلة» (below) or «المنتجات» (above)
        N title = null;
        for (N x : ns) {
            if (x.edit || !safe(x) || inHeader(x)) continue;
            if ((x.norm.equals("خيارات السله") && x.r.top > price.r.bottom) || (x.norm.equals("المنتجات") && x.r.bottom < price.r.top && x.r.top > headerBottom()))
                if (title == null || Math.abs(x.r.centerY() - price.r.centerY()) < Math.abs(title.r.centerY() - price.r.centerY())) title = x;
        }
        if (title != null && attempt < 2) {
            // the words sit at the right; tap on the words themselves, not the empty row (which may be a button)
            gesture(title.r.exactCenterX(), title.r.exactCenterY());
            log("tap outside the price: «" + title.label + "»");
            return;
        }
        // fallback: just under the product name, at the right (far from − 1 + on the left)
        N name = null;
        String pn = nz(product);
        for (N x : ns)
            if (!x.edit && x.norm.equals(pn) && x.r.bottom <= price.r.top && (name == null || x.r.top > name.r.top)) name = x;
        float y = name != null ? name.r.top + 4 * m.density : price.r.top - 40 * m.density;
        float x = m.widthPixels * 0.62f;
        if (y <= headerBottom() + 10) y = price.r.bottom + 16 * m.density;
        gesture(x, y);
        log("tap outside the price at " + (int) x + "," + (int) y);
    }

    /** Salla shows prices in Arabic digits (٣٩٠٥٫٠٠): latin digits and a plain dot. */
    /** Salla writes money in "math" digits (𝟨𝟧.𝟢𝟢) and Arabic digits: plain 0-9. */
    private static String mathDigits(String t) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            if (cp >= 0x1D7CE && cp <= 0x1D7FF) b.append((char) ('0' + (cp - 0x1D7CE) % 10));
            else b.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return Order.latinDigits(b.toString());
    }

    private boolean cartChecked;
    private int cartSeeks;

    private static String digits(String t) {
        return Order.latinDigits(t).replace('٫', '.').replaceAll("[^0-9.]", "");
    }

    private boolean keyboardUp() {
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : svc.getWindows())
                if (w.getType() == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) return true;
        } catch (Exception ignored) {}
        return false;
    }

    private boolean keyboardHidden;

    private void hideKeyboard() {
        try {
            svc.getSoftKeyboardController().setShowMode(AccessibilityService.SHOW_MODE_HIDDEN);
            keyboardHidden = true;
            log("hide keyboard");
        } catch (Exception e) { log("hide keyboard failed"); }
    }

    private void showKeyboard() {
        if (!keyboardHidden) return;
        keyboardHidden = false;
        try { svc.getSoftKeyboardController().setShowMode(AccessibilityService.SHOW_MODE_AUTO); } catch (Exception ignored) {}
    }

    private static boolean sameAmount(String a, String b) {
        try { return !a.isEmpty() && Math.abs(Double.parseDouble(a) - Double.parseDouble(b)) < 0.005; }
        catch (Exception e) { return false; }
    }

    /** «مدفوع كاملًا»: ticked when its radio reads checked, or when Salla opens the payment methods under it. */
    private void paidStep(ArrayList<N> ns) {
        if (payAttempt > 0 && (findText(ns, "طريقة الدفع") != null || findText(ns, "تحويل بنكي") != null)) {
            log("مدفوع كاملا chosen (methods opened)"); go(18); return;
        }
        N n = findText(ns, "مدفوع كاملا");
        if (n == null) {
            if (scrollsDown + scrollsUp == 0 && !noShipping) seekUp = true;
            seek("مدفوع كاملا");
            return;
        }
        if (payAttempt > 0 && radioChecked(n)) { log("مدفوع كاملا checked"); go(12); return; }
        if (wait % 3 == 0) {
            if (payAttempt > 3) { log("مدفوع كاملا: no sign either way — going on"); go(12); return; }
            if (!center(n, "مدفوع كاملا")) { wait++; return; }
            radioTry(n, payAttempt++, "مدفوع كاملا");
        }
        wait++;
    }

    private static boolean radioChecked(N n) {
        if (n.checked || n.node.isChecked()) return true;
        AccessibilityNodeInfo p = n.node.getParent();
        return p != null && p.isCheckable() && p.isChecked();
    }

    /** Salla's payment circles ignore some taps: try a different spot each time until the next part opens. */
    private void radioTry(N n, int attempt, String why) {
        float d = svc.getResources().getDisplayMetrics().density;
        int w = svc.getResources().getDisplayMetrics().widthPixels;
        float y = n.r.exactCenterY();
        switch (attempt) {
            case 0: tap(n, why); return;
            case 1: { float x = Math.min(n.r.right + 16 * d, w - 4); gesture(x, y); log("tap " + why + " circle at " + (int) x); return; }
            case 2: { float x = Math.min(n.r.right + 34 * d, w - 4); gesture(x, y); log("tap " + why + " circle at " + (int) x); return; }
            case 3: {
                AccessibilityNodeInfo c = n.node;
                for (int i = 0; i < 4 && c != null; i++, c = c.getParent())
                    if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { log("click " + why + " (level " + i + ")"); return; }
                log("click " + why + " failed");
                return;
            }
            default: { float x = Math.max(n.r.left - 20 * d, 4); gesture(x, y); log("tap " + why + " left at " + (int) x); }
        }
    }
    private int paymentTop, openSaves;
    private boolean draftCleared;
    private int draftClears;

    /** «تعديل الطلب» page: has «إضافة منتج» and the bottom bar «مسح المسودة». */
    private boolean isOrderPage(ArrayList<N> ns) {
        return findText(ns, "اضافة منتج") != null && button(ns, "مسح المسودة") != null;
    }

    /** The product search box only — never the orders search, a price or a quantity box. */
    private N productSearch(ArrayList<N> ns) {
        for (N n : ns) {
            if (!n.edit || n.id.equals("resource-search") || n.id.startsWith("editable-input")) continue;
            String l = nz(n.label);
            if (l.contains("منتج") || l.contains("الطلبات") || l.trim().isEmpty() || !meaningful(l)) {
                if (n.text.matches("[0-9٠-٩.,٫]+")) continue; // a price/quantity box
                return n;
            }
        }
        return null;
    }

    /** A fresh order has no address or customer yet: seeing either at this point means Salla reopened an old draft. */
    private boolean looksLikeOldDraft(ArrayList<N> ns) {
        if (addressSaved(ns)) return true;
        for (N n : ns) if (!n.edit && n.norm.replaceAll("\\D", "").startsWith("00966")) return true; // a saved customer
        return false;
    }

    private void clickNode(N n, String why) {
        acted();
        AccessibilityNodeInfo c = n.node;
        for (int i = 0; i < 4 && c != null; i++, c = c.getParent())
            if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { log("click " + why + " (level " + i + ")"); return; }
        log("click " + why + " failed");
    }

    /** Scroll the page back to the top so Salla's top bar shows again. */
    private void revealHeader() {
        swipe(false);
        log("finger drag down to show «طلب جديد»");
    }

    /** A tick box: use its state when Salla shows it; otherwise tap the box right of the words, once. */
    private void tick(ArrayList<N> ns, N text, String why) {
        int cy = text.r.centerY();
        for (N n : ns) {
            if (!n.checkable || Math.abs(n.r.centerY() - cy) > Math.max(40, text.r.height())) continue;
            if (n.checked) { log("already ticked: " + why); return; }
            tap(n, why + " (المربع)");
            return;
        }
        int gap = (int) (22 * svc.getResources().getDisplayMetrics().density);
        int x = Math.min(text.r.right + gap, svc.getResources().getDisplayMetrics().widthPixels - gap / 2);
        gesture(x, text.r.exactCenterY());
        log("tap " + why + " (المربع) at " + x + "," + cy);
    }

    private int addressRedos, sugTaps;
    private boolean retypeCode;

    /** The sheet's address form is gone (only the three «طريقة التوصيل» choices left): it was cancelled. */
    private boolean formLost() {
        return sheetPanel("address") && !anywhereText("العنوان المختصر يجب") && !anywhereText("اختر الدولة") && !anywhereText("الوطني المختصر")
                && !anywhereText("سمسا") && anywhereText("لا يتطلب شحن");
    }

    private void redoAddress() {
        if (++addressRedos > 2) { stop("انمسح نموذج العنوان أكثر من مرة. أرسل السجل 📄"); return; }
        log("the address form is gone — choosing «شحن وتوصيل» again (" + addressRedos + ")");
        pickedSuggestion = false; pickAt = -10;
        go(71);
    }

    private boolean addressResolved(ArrayList<N> ns) {
        if (sheetAddress && formLost()) return false;
        String c = code.toLowerCase(Locale.ROOT);
        // the couriers (سمسا) only show once Salla knows the address
        if (smsa(ns) != null) return true;
        if (sheetAddress) return !anywhereText("لا توجد طرق شحن") && anywhereText(Store.carrier(svc)); // the sheet: only the couriers count
        // the suggestion was tapped and the list closed
        if (pickedSuggestion && suggestion(ns) == null && wait >= 3) return true;
        for (N n : ns) {
            if (n.edit) {
                String l = nz(n.label);
                if ((l.contains("الشارع") || l.contains("رقم المبني") || l.contains("الرمز البريدي")) && !n.text.isEmpty() && !nz(n.text).equals(l)) return true;
            } else if (n.norm.contains("العنوان الوطني") && n.norm.contains(c)) return true;
        }
        return false;
    }

    /** The merchant's courier among Salla's shipping options (إعدادات متجري: شركة الشحن). */
    private N smsa(ArrayList<N> ns) {
        String c = nz(Store.carrier(svc)).toLowerCase();
        boolean isSmsa = c.contains("سمسا") || c.contains("smsa");
        for (N n : ns) {
            if (n.edit) continue;
            String t = n.norm.toLowerCase();
            if (t.contains(c) || (isSmsa && (t.contains("سمسا") || t.contains("smsa")))) return n;
        }
        return null;
    }

    private N customerRow(ArrayList<N> ns) {
        for (N n : ns) {
            if (n.edit) continue;
            String digits = n.norm.replaceAll("\\D", "");
            if (digits.endsWith(mobile) && n.r.top > typedTop()) return n;
        }
        return null;
    }

    /** Short texts that look like a Salla warning (logged only, never acted on). */
    private String hints(ArrayList<N> ns) {
        StringBuilder b = new StringBuilder();
        for (N n : ns) {
            if (n.edit || n.norm.length() < 4 || n.norm.length() > 120) continue;
            String t = n.norm;
            if (t.contains("الرجاء") || t.contains("يرجي") || t.contains("يرجى") || t.contains("مطلوب") || t.contains("يجب") || t.contains("خطا")
                    || t.contains("فشل") || t.contains("اكمل") || t.contains("لا يمكن") || t.contains("غير صالح") || t.contains("حدد") || t.contains("اختر ")) {
                if (b.length() > 0) b.append(" | ");
                b.append(n.label);
                if (b.length() > 300) break;
            }
        }
        return b.toString();
    }

    private N problem(ArrayList<N> ns) {
        for (N n : ns)
            if (!n.edit && n.norm.length() < 120 && !n.norm.contains("4 حروف") && (n.norm.contains("الرجاء") || n.norm.contains("مطلوب") || n.norm.contains("يجب")
                    || n.norm.contains("خطا") || n.norm.contains("فشل") || n.norm.contains("اكمل الاقسام"))) return n;
        return null;
    }

    // ------------------------------------------------------------------ reading the screen

    private AccessibilityNodeInfo root() {
        if (step == 28) { // the photo/file picker is another app on top of Salla
            try {
                for (AccessibilityWindowInfo w : svc.getWindows()) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r == null || r.getPackageName() == null) continue;
                    String p = r.getPackageName().toString();
                    if (p.equals(svc.getPackageName())) continue;
                    r.refresh();
                    pickerPkg = p;
                    return r;
                }
            } catch (Exception ignored) {}
        }
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && Bubble.isSalla(r.getPackageName().toString())) { r.refresh(); return r; }
            }
        } catch (Exception ignored) {}
        AccessibilityNodeInfo r = svc.getRootInActiveWindow();
        if (r != null) r.refresh();
        return r != null && r.getPackageName() != null && Bubble.isSalla(r.getPackageName().toString()) ? r : null;
    }

    /** Flattens the screen; a box's label is its hint/description plus the words shown just before it. */
    private void collect(AccessibilityNodeInfo a, ArrayList<N> out, String[] lastText, int depth) {
        if (a == null || depth > 50 || out.size() > 900) return;
        if (!a.isVisibleToUser()) return;
        String t = a.getText() == null ? "" : a.getText().toString().trim();
        String d = a.getContentDescription() == null ? "" : a.getContentDescription().toString().trim();
        String hint = android.os.Build.VERSION.SDK_INT >= 26 && a.getHintText() != null ? a.getHintText().toString().trim() : "";
        boolean edit = a.isEditable() || (a.getClassName() != null && a.getClassName().toString().contains("EditText"));
        String vid = a.getViewIdResourceName() == null ? "" : a.getViewIdResourceName();
        vid = vid.substring(vid.indexOf('/') + 1);
        if (edit || !t.isEmpty() || !d.isEmpty() || a.isCheckable() || (!vid.isEmpty() && a.isClickable())) {
            N n = new N();
            n.node = a;
            n.id = vid;
            n.edit = edit;
            n.text = t;
            n.checkable = a.isCheckable();
            n.checked = a.isChecked();
            n.enabled = a.isEnabled();
            a.getBoundsInScreen(n.r);
            if (edit) {
                String id = a.getViewIdResourceName() == null ? "" : a.getViewIdResourceName();
                n.label = (hint + " " + d + " " + id.substring(id.indexOf('/') + 1).replace('_', ' ') + " " + lastText[0]).trim();
                if (hint.isEmpty() && d.isEmpty() && !t.isEmpty() && lastText[0].isEmpty()) n.label = t;
            } else {
                String words = (!t.isEmpty() ? t : d).replace('\n', ' ').trim();
                n.label = words;
                n.norm = nz(words);
                if (!words.isEmpty() && words.length() < 50 && meaningful(words)) lastText[0] = words;
            }
            out.add(n);
        }
        for (int i = 0; i < a.getChildCount(); i++) collect(a.getChild(i), out, lastText, depth + 1);
    }

    private String signature(ArrayList<N> ns) {
        StringBuilder b = new StringBuilder();
        int k = 0;
        for (N n : ns) if (!n.edit && k++ < 30) b.append(n.norm).append('|');
        return Integer.toHexString(b.toString().hashCode());
    }

    private AccessibilityNodeInfo biggestScrollable(AccessibilityNodeInfo r) {
        AccessibilityNodeInfo best = null;
        int area = 0;
        ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
        st.add(r);
        int guard = 0;
        while (!st.isEmpty() && guard++ < 4000) {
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

    private void type(N n, String v, String what) {
        acted();
        n.node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        n.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, v);
        boolean ok = n.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        lastTypedTop = n.r.top;
        lastTyped = n.node;
        log("type " + what + " [" + n.label + "] = " + v + (ok ? "" : " (FAILED)"));
    }

    /**
     * A real finger tap on the middle of the thing. Salla's pages ignore the "click" that
     * accessibility sends (the button reports success and nothing happens), so the finger comes first.
     */
    private ArrayList<N> lastNs = new ArrayList<>();
    private int saveTries, afterAddress = 11;

    /**
     * Salla keeps a bar with «إنشاء الطلب» fixed at the bottom (and a header at the top). A button sliding
     * under it would get the tap meant for it — so first move the page a little, then tap.
     */
    private void tap(N n, String why) { tap(n, why, 0); }

    private void tap(N n, String why, int attempt) { tap(n, why, attempt, stepGen); }

    /**
     * Under a bar: move the page, then tap. The steps are held still meanwhile (holdUntil), so the caller may move
     * on to its next step right away and the tap still lands — only the caller's own step change is allowed.
     */
    private void tap(N n, String why, int attempt, final int gen) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        if (attempt < 3 && !safe(n)) {
            boolean up = n.r.centerY() >= barTop(m) - 20; // under the bottom bar → move the page up; under the top bar → down
            nudge(up);
            log("move page " + (up ? "up" : "down") + " so «" + why + "» isn't under the " + (up ? "bottom" : "top") + " bar");
            holdUntil = System.currentTimeMillis() + 1500;
            h.postDelayed(() -> {
                if (!running || stepGen > gen + 1) { holdUntil = 0; log("dropped late tap «" + why + "»"); return; }
                try { n.node.refresh(); n.node.getBoundsInScreen(n.r); } catch (Exception ignored) {}
                tap(n, why, attempt + 1, gen);
            }, 700);
            return;
        }
        holdUntil = 0;
        Rect r = n.r;
        int realH = realHeight();
        float ty = r.exactCenterY();
        if (ty >= realH - 4 && r.top < realH - 10) ty = (r.top + Math.min(realH - 4, r.bottom)) / 2f;
        boolean onScreen = safe(n) && !r.isEmpty() && r.centerX() > 0 && ty > 0 && r.centerX() < m.widthPixels && ty < realH;
        boolean finger = onScreen && gesture(r.exactCenterX(), ty);
        if (!finger) {
            AccessibilityNodeInfo c = n.node;
            for (int i = 0; i < 5 && c != null && !c.isClickable(); i++) c = c.getParent();
            if (c != null) c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        log("tap " + why + " → \"" + n.label + "\" at " + r.centerX() + "," + r.centerY() + (finger ? " (finger)" : " (click)"));
    }

    /** The whole screen's height, the system bar at the bottom included (taps there are fine). */
    private int realHeight() {
        DisplayMetrics m = svc.getResources().getDisplayMetrics(), real = new DisplayMetrics();
        try { ((android.view.WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(real); } catch (Exception e) { return m.heightPixels; }
        return Math.max(m.heightPixels, real.heightPixels);
    }

    /** Bottom of Salla's fixed green top bar («الطلبات»). */
    /** The draft sheet's top bar (Salla's header + the sheet's arrows row) ends about here. */
    private int pencilNudges;

    private int sheetTopBar() { return Math.max(headerBottom() + 120, (int) (realHeight() * 0.17f)); }

    private int headerBottom() { return (int) (svc.getResources().getDisplayMetrics().heightPixels * 0.13f) + 20; }

    /** Things that live in the top bar themselves (طلب جديد). */
    private boolean inHeader(N n) {
        return n.id.equals("add-new") || n.norm.contains("طلب جديد") || (n.r.top < headerBottom() && n.norm.startsWith("الطلبات"));
    }

    /** Clear of both fixed bars, so a finger tap lands on it and not on a bar. */
    private boolean safe(N n) {
        if (inBar(n) || inHeader(n)) return true;
        int cy = n.r.centerY();
        return cy > headerBottom() && cy < barTop(svc.getResources().getDisplayMetrics()) - 20;
    }

    /** True if n can be tapped now; otherwise moves the page a little toward it and returns false (try next second). */
    private boolean ensureVisible(N n, String why) {
        if (safe(n)) return true;
        boolean up = n.r.centerY() >= barTop(svc.getResources().getDisplayMetrics()) - 20;
        nudge(up);
        log("move page " + (up ? "up" : "down") + " to bring «" + why + "» into view");
        return false;
    }

    /** Some words anywhere on the page, also scrolled out of sight. */
    private boolean anywhereText(String w) {
        AccessibilityNodeInfo r = root();
        if (r == null) return false;
        String nw = nz(w);
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(r);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 4000) {
            AccessibilityNodeInfo a = q.poll();
            if (a == null) continue;
            CharSequence t = a.getText();
            if (t != null && t.length() < 200 && nz(t.toString()).contains(nw)) return true;
            for (int i = 0; i < a.getChildCount(); i++) { AccessibilityNodeInfo c = a.getChild(i); if (c != null) q.add(c); }
        }
        return false;
    }

    /** A node by its id anywhere on the page, also scrolled out of sight (null if none). */
    private android.graphics.Rect anywhere(String id) {
        AccessibilityNodeInfo r = root();
        if (r == null) return null;
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(r);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 4000) {
            AccessibilityNodeInfo a = q.poll();
            if (a == null) continue;
            String v = a.getViewIdResourceName();
            if (v != null && v.endsWith(id)) { android.graphics.Rect b = new android.graphics.Rect(); a.getBoundsInScreen(b); return b; }
            for (int i = 0; i < a.getChildCount(); i++) { AccessibilityNodeInfo c = a.getChild(i); if (c != null) q.add(c); }
        }
        return null;
    }

    private boolean inBar(N n) {
        // by name only: a choice that happens to sit at the bottom of the page is NOT part of the bar
        if (n.norm.contains("انشاء الطلب") || n.norm.contains("مسح المسوده")) return true;
        if (n.r.top < svc.getResources().getDisplayMetrics().heightPixels * 0.8f) return false;
        String t = n.norm.replaceAll("[^\u0621-\u064A ]", "").trim();
        return t.equals("الرئيسيه") || t.equals("الطلبات") || t.equals("المنتجات") || t.equals("التقارير") || t.contains("مشمر");
    }

    /** Top of the fixed bottom bar («إنشاء الطلب» / «مسح المسودة»), or of the tab bar. */
    private int barTop(DisplayMetrics m) {
        int top = (int) (m.heightPixels * 0.92f);
        boolean navHigh = false; // the keyboard is up: the bottom bar (and the tabs) float right above it
        for (N x : lastNs)
            if (!x.edit && x.r.top > m.heightPixels * 0.25f && x.r.top <= m.heightPixels * 0.6f && (x.norm.contains("الرئيسيه") || x.norm.contains("التقارير") || x.norm.contains("مشمر")))
                navHigh = true;
        for (N x : lastNs) {
            if (x.edit) continue;
            boolean nav = x.norm.contains("الرئيسيه") || x.norm.equals("الطلبات") || x.norm.contains("التقارير") || x.norm.contains("مشمر");
            boolean bar = x.norm.contains("انشاء الطلب") || x.norm.contains("مسح المسوده");
            float low = navHigh ? m.heightPixels * 0.25f : m.heightPixels * 0.6f;
            if ((nav || bar) && x.r.top > low) top = Math.min(top, x.r.top - 40);
        }
        return top;
    }

    /** A short drag: up = the page moves up (to bring something from under the bottom bar). */
    private void nudge(boolean up) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        float x = m.widthPixels / 2f, a = m.heightPixels * 0.55f, b = m.heightPixels * 0.35f;
        drag(x, up ? a : b, up ? b : a, 400);
    }

    /**
     * Where Salla's Google map sits on screen {top, bottom}, or null. A finger drag on the map moves the map,
     * not the page — and Salla then fills in a Saudi national address from wherever the map stopped.
     */
    private int[] mapBand() {
        ArrayList<N> ns = lastNs;
        if (ns == null) return null;
        int top = Integer.MAX_VALUE, bot = -1;
        for (N n : ns) {
            if (n.edit) continue;
            String t = n.norm;
            if (t.contains("map data") || t.contains("خرائط google") || t.contains("عناصر التحك") || t.equals("google")
                    || t.contains("show your location") || t.equals("البنود") || t.startsWith("البنود (")) { top = Math.min(top, n.r.top); bot = Math.max(bot, n.r.bottom); }
        }
        if (bot < 0) return null;
        int h = svc.getResources().getDisplayMetrics().heightPixels;
        int mapTop = Math.min(top, bot - (int) (h * 0.38f)); // the controls sit at the map's bottom; the map is about a third of the screen tall
        for (N n : ns) // its top is right under the short-address hint when that's on screen
            if (!n.edit && n.norm.contains("العنوان المختصر يجب") && n.r.bottom < bot - 200 && n.r.bottom > mapTop - 250) mapTop = Math.max(mapTop, n.r.bottom);
        return new int[]{Math.max(0, mapTop - 30), bot + 50};
    }

    /** A vertical finger drag that never starts or passes over the map; if there's no room, the page's own scroll. */
    private void drag(float x, float a, float b, long ms) {
        int[] map = mapBand();
        if (map != null && Math.max(a, b) > map[0] && Math.min(a, b) < map[1]) {
            DisplayMetrics m = svc.getResources().getDisplayMetrics();
            float upTop = headerBottom() + 30, upBot = map[0], dnTop = map[1], dnBot = barTop(m) - 30;
            float upRoom = upBot - upTop, dnRoom = dnBot - dnTop;
            float room = Math.max(upRoom, dnRoom), len = Math.min(Math.abs(a - b), room - 40);
            if (len >= 150) {
                float mid = upRoom >= dnRoom ? (upTop + upBot) / 2f : (dnTop + dnBot) / 2f;
                float na = a > b ? mid + len / 2f : mid - len / 2f, nb = a > b ? mid - len / 2f : mid + len / 2f;
                log("drag beside the map (" + (int) na + "→" + (int) nb + ", map " + map[0] + "-" + map[1] + ")");
                a = na; b = nb;
            } else {
                AccessibilityNodeInfo r = root();
                AccessibilityNodeInfo sc = r == null ? null : biggestScrollable(r);
                boolean ok = sc != null && sc.performAction(a > b ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                acted();
                log("map fills the screen — page scroll " + (a > b ? "down" : "up") + (ok ? "" : " (FAILED)"));
                return;
            }
        }
        host.passThrough();
        Path p = new Path();
        p.moveTo(x, a);
        p.lineTo(x, b);
        try {
            svc.dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, THROUGH_MS, ms)).build(), null, null);
        } catch (Exception ignored) {}
    }

    private int centerTries, stepGen;

    /**
     * The payment part is done in the middle of the screen, so it can be watched (and pop-up lists open in view).
     * True when n is there; otherwise drags the page toward it (at most 3 times, then goes on).
     */
    private boolean center(N n, String why) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        float cy = n.r.exactCenterY(), want = m.heightPixels * 0.4f;
        boolean ok = cy > headerBottom() + 40 && cy < m.heightPixels * 0.58f;
        if (ok || centerTries >= 3) return safe(n) || centerTries >= 3;
        centerTries++;
        float dist = Math.max(-m.heightPixels * 0.45f, Math.min(m.heightPixels * 0.45f, cy - want)); // >0: page up
        float x = m.widthPixels / 2f, mid = m.heightPixels * 0.5f;
        float a = mid + dist / 2f, b = mid - dist / 2f;
        drag(x, a, b, 500);
        log("bring «" + why + "» to the middle (" + (int) cy + " → " + (int) want + ")");
        return false;
    }

    /** A tap that never drags the page: finger if it's in the clear, otherwise the node's own click. */
    private void pressFixed(N n, String why) {
        boolean finger = safe(n) && gesture(n.r.exactCenterX(), n.r.exactCenterY());
        if (!finger) {
            AccessibilityNodeInfo c = n.node;
            for (int i = 0; i < 5 && c != null && !c.isClickable(); i++) c = c.getParent();
            if (c != null) c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        log("tap " + why + " at " + n.r.centerX() + "," + n.r.centerY() + (finger ? " (finger)" : " (click)"));
    }

    /** A radio choice: tap its circle on the same row if there is one, else the words. */
    private boolean choose(ArrayList<N> ns, N text, String why) {
        if (!ensureVisible(text, why)) return false;
        if (text.checkable && text.checked) { log("already chosen: " + why); return true; }
        N best = null;
        int cy = text.r.centerY(), dist = Integer.MAX_VALUE;
        for (N n : ns) {
            if (!n.checkable || n == text) continue;
            if (Math.abs(n.r.centerY() - cy) > Math.max(40, text.r.height())) continue;
            int dx = Math.abs(n.r.centerX() - text.r.centerX());
            if (dx < dist && (n.r.contains(text.r.centerX(), cy) || dx < text.r.width() + 250)) { dist = dx; best = n; }
        }
        if (best != null) {
            if (best.checked) { log("already chosen: " + why); return true; }
            tap(best, why + " (الدائرة)");
            return true;
        }
        // Salla's circles aren't readable: tap the words, then the circle just to their right (Arabic pages)
        tap(text, why);
        final Rect r = new Rect(text.r);
        final int gap = (int) (24 * svc.getResources().getDisplayMetrics().density);
        final int w = svc.getResources().getDisplayMetrics().widthPixels;
        h.postDelayed(() -> {
            int x = Math.min(r.right + gap, w - gap / 2);
            gesture(x, r.exactCenterY());
            log("tap " + why + " (الدائرة) at " + x + "," + r.centerY());
        }, 450);
        return true;
    }

    private boolean gesture(float x, float y) {
        acted();
        host.passThrough();
        Path p = new Path();
        p.moveTo(x, y);
        try {
            return svc.dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, THROUGH_MS, 80)).build(), null, null);
        } catch (Exception e) { return false; }
    }

    private void swipe(boolean down) {
        DisplayMetrics m = svc.getResources().getDisplayMetrics();
        float x = m.widthPixels / 2f, a = m.heightPixels * 0.70f, b = m.heightPixels * 0.35f;
        drag(x, down ? a : b, down ? b : a, 350);
    }

    // ------------------------------------------------------------------ log

    /** Lines from the bubble (the WhatsApp message after the order) go in the same log. */
    static void note(String s) { log(s); }

    /** The log survives Android closing the app: 📄 reads it back from a file. */
    private void saveLog(String why) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(svc.getFilesDir(), "last-log.txt"))) {
            o.write((LOG + "=== STOP: " + why + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    static String lastLog(android.content.Context c) {
        if (LOG.length() > 0) return LOG.toString();
        try { return new String(java.nio.file.Files.readAllBytes(new java.io.File(c.getFilesDir(), "last-log.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8); }
        catch (Exception e) { return ""; }
    }

    private static void log(String s) {
        if (LOG.length() > 80000) return;
        LOG.append(s).append('\n');
    }

    private void logScreen(ArrayList<N> ns) {
        log("--- SCREEN " + lastSig + " step=" + step);
        int k = 0;
        for (N n : ns) {
            if (k++ > 140) { log("  …"); break; }
            String box = "[" + n.r.left + "," + n.r.top + "]";
            if (n.edit) log("  [EDIT] " + box + " label=\"" + n.label + "\" text=\"" + n.text + "\"");
            else log("  " + (n.checkable ? (n.checked ? "(●) " : "(○) ") : "") + box + " \"" + n.label + "\"");
        }
    }
}
