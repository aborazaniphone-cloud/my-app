package com.aborazan.salla;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import static com.aborazan.salla.Ui.*;

/**
 * The 🧾 bubble.
 * In WhatsApp: copy the order message, tap the bubble → the order opens ready.
 * In the Salla app: tap a box in Salla, then tap a value in the bubble's panel → it is typed in.
 */
public class Bubble extends AccessibilityService {
    static final String WA = "com.whatsapp", WAB = "com.whatsapp.w4b";
    private static Bubble instance;
    private long lastAuto;
    private WindowManager wm;
    private TextView bubble;
    private View panel;
    private WindowManager.LayoutParams lp;
    private String where = "", sallaPkg = "";
    private boolean hiddenForNow;
    private Pilot pilot;
    /** Set when "add in the Salla app" is pressed: the autopilot starts as soon as Salla is on screen. */
    static boolean autoStart;
    /** Set from the 📦 choice on our own confirmation message: run the waybill job on this Salla order number. */
    static String waybillNo;
    /** Set from the 📦 «إنشاء + بوليصة» choice: once the order is created and confirmed, run the label job on it. */
    static boolean waybillAfter;
    /** Set from «منتجاتي»: read the store's products from Salla once it's open. */
    static boolean syncProducts;
    static String waybillName = "";
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());

    static boolean on() { return instance != null; }

    static boolean isSalla(String pkg) {
        return pkg != null && pkg.toLowerCase().contains("salla") && !pkg.startsWith("com.aborazan");
    }

    @Override
    protected void onServiceConnected() { wm = (WindowManager) getSystemService(WINDOW_SERVICE); instance = this; }

    @Override
    public boolean onUnbind(Intent i) { hideAll(); instance = null; return super.onUnbind(i); }

    @Override public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getPackageName() == null) return;
        String ep = e.getPackageName().toString();
        if ((ep.equals(WA) || ep.equals(WAB)) && e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String why = copyTapped(e);
            if (why == null && isCopiedNotice(e)) why = "notice";
            if (why != null) { // a message was copied: show the bubble for 30 s
                Pilot.note("🧾 copy seen in WhatsApp (" + why + ") — bubble for 30 s");
                copyUntil = System.currentTimeMillis() + 30_000;
                h.removeCallbacks(waUpdate);
                h.postDelayed(waUpdate, 30_200);
                updateWa();
            }
        }
        if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED || e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) return;
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (piloting()) pilot.onScreenChanged(); // the page moved on: the autopilot can look now
            if (confirm != null) confirm.run();
            return;
        }
        String p = e.getPackageName().toString();
        if (p.equals(WA) || p.equals(WAB)) Order.prefs(this).edit().putString("waPkg", p).apply();
        if (p.equals(WA) || p.equals(WAB) || isSalla(p)) {
            String now = isSalla(p) ? "salla" : "wa";
            if (isSalla(p)) sallaPkg = p;
            if (!now.equals(where)) { hidePanel(); where = now; }
            if (isSalla(p)) { hiddenForNow = false; showBubble(); paint(); }
            else updateWa();
            if (isSalla(p) && autoStart && !piloting()) {
                autoStart = false;
                h.postDelayed(this::startPilot, 2500);
            }
            if (isSalla(p) && syncProducts && !piloting()) {
                syncProducts = false;
                h.postDelayed(this::startSync, 2500);
            }
            if (isSalla(p) && waybillNo != null && !piloting()) {
                String no = waybillNo;
                waybillNo = null;
                h.postDelayed(() -> startWaybill(no), 2500);
            }
            return;
        }
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || isKeyboard(p)) return;
        if (piloting()) {
            // a keyboard, a pop-up or a toast can report itself as "another app": only stop if Salla is really gone
            h.removeCallbacks(checkStillInSalla);
            h.postDelayed(checkStillInSalla, 1500);
            return;
        }
        hiddenForNow = false;
        where = "";
        hideAll();
    }

    private final Runnable checkStillInSalla = () -> {
        if (!piloting()) return;
        if (sallaOnScreen()) return;
        if (pilot.finishing()) { h.postDelayed(this.checkStillInSalla, 2000); return; } // order just confirmed: Salla is changing pages
        if (pilot.inPicker()) return; // we opened the photo picker ourselves (receipt)
        if (pilot.away()) return; // the shipping label opened in the browser — on purpose
        pilot.stop("طلعت من سلة فوقفت");
        where = "";
        hideAll();
    };

    private boolean sallaOnScreen() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && isSalla(r.getPackageName().toString())) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** Any keyboard (SwiftKey, Gboard, Honor's…), including whichever one is set as the phone's keyboard. */
    private boolean isKeyboard(String p) {
        String l = p.toLowerCase();
        if (l.contains("inputmethod") || l.contains("keyboard") || l.contains("honeyboard") || l.contains("swiftkey")
                || l.contains("touchtype") || l.contains("gboard") || l.contains(".ime")) return true;
        try {
            String ime = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime != null && ime.startsWith(p + "/");
        } catch (Exception e) { return false; }
    }

    // ------------------------------------------------------------------ bubble

    private int px(float v) { return dp(this, v); }

    private void paint() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(piloting() ? GOLD : "salla".equals(where) ? MINT : WHITE);
        g.setStroke(px(3), TEAL);
        bubble.setBackground(g);
        bubble.setText(piloting() ? "🤖" : "salla".equals(where) ? "✍️" : "🧾");
    }

    private void showBubble() {
        if (bubble != null || wm == null) return;
        bubble = new TextView(this);
        bubble.setTextSize(24);
        bubble.setGravity(Gravity.CENTER);
        bubble.setElevation(px(6));
        lp = new WindowManager.LayoutParams(px(56), px(56), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Order.prefs(this).getInt("bx", px(10));
        lp.y = Order.prefs(this).getInt("by", px(220));
        final float[] d = new float[4];
        final boolean[] moved = {false};
        bubble.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    d[0] = ev.getRawX(); d[1] = ev.getRawY(); d[2] = lp.x; d[3] = lp.y; moved[0] = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - d[0], dy = ev.getRawY() - d[1];
                    if (Math.abs(dx) + Math.abs(dy) > px(8)) moved[0] = true;
                    if (moved[0]) {
                        lp.x = (int) (d[2] + dx); lp.y = (int) (d[3] + dy);
                        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) {}
                    }
                    return moved[0];
                case MotionEvent.ACTION_UP:
                    if (moved[0]) Order.prefs(this).edit().putInt("bx", lp.x).putInt("by", lp.y).apply();
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> {
            if (piloting()) { pilot.stop("وقفته أنت"); return; }
            if ("salla".equals(where)) { if (panel == null) showPanel(); else hidePanel(); }
            else {
                int[] at = new int[2];
                bubble.getLocationOnScreen(at);
                Intent i = new Intent(this, QuickActivity.class)
                        .putExtra("auto", true).putExtra("tap", true) // one tap: the copied order goes straight to Salla
                        .putExtra("bx", at[0]).putExtra("by", at[1]).putExtra("bw", bubble.getWidth()).putExtra("bh", bubble.getHeight())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            }
        });
        bubble.setOnLongClickListener(v -> {
            hiddenForNow = true;
            hideAll();
            toast("خفيت الفقاعة، ترجع لما تفتح التطبيق مرة ثانية");
            return true;
        });
        try { wm.addView(bubble, lp); } catch (Exception e) { bubble = null; }
    }

    // ------------------------------------------------------------------ WhatsApp: bubble only when wanted

    private long copyUntil;
    private final Runnable waUpdate = this::updateWa;

    /** In WhatsApp the bubble shows only for 30 s after a message is copied. */
    private boolean waWanted() { return System.currentTimeMillis() < copyUntil; }

    private void updateWa() {
        if (!"wa".equals(where)) return;
        if (waWanted() && !hiddenForNow) { showBubble(); paint(); }
        else { hidePanel(); if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; } }
    }

    private static boolean isCopiedNotice(AccessibilityEvent e) {
        StringBuilder b = new StringBuilder();
        for (CharSequence c : e.getText()) b.append(c).append(' ');
        String t = b.toString().trim().toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty() || t.length() > 40) return false;
        return t.contains("message copied") || t.contains("messages copied") || t.contains("تم نسخ") || t.contains("تم النسخ");
    }

    /** The «Copy / نسخ» button in WhatsApp was pressed (top bar icon or the ⋮ menu). */
    private static String copyTapped(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED) return null;
        StringBuilder b = new StringBuilder();
        for (CharSequence c : e.getText()) b.append(c).append(' ');
        if (e.getContentDescription() != null) b.append(e.getContentDescription());
        String t = b.toString().trim().toLowerCase(java.util.Locale.ROOT);
        String id = "";
        try { AccessibilityNodeInfo src = e.getSource(); if (src != null && src.getViewIdResourceName() != null) id = src.getViewIdResourceName(); } catch (Exception ignored) {}
        if (t.equals("copy") || t.equals("نسخ") || t.equals("نسخ الرسالة") || t.equals("copy message") || id.contains("copy")) return "button «" + t + "» " + id; // only copy taps are logged (by the caller) — no names, no other taps
        return null;
    }

    private void hideAll() {
        hidePanel();
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; }
    }

    // ------------------------------------------------------------------ autopilot

    private boolean piloting() { return pilot != null && pilot.running(); }

    private void startPilot() {
        Order o = Order.current(this);
        if (o == null) { toast("ما فيه طلب. شارك رسالة الطلب من الواتساب أول"); return; }
        if (!o.missing().isEmpty()) {
            Toast.makeText(this, "⛔ لا يمكن قبول الطلب: ناقص " + String.join(" و", o.missing()), Toast.LENGTH_LONG).show();
            return;
        }
        if (piloting()) return;
        hidePanel();
        final boolean thenLabel = waybillAfter;
        waybillAfter = false;
        pilot = new Pilot(this, new Pilot.Host() {
            @Override public void say(String s) { toast(s); paint(); }
            @Override public void stopped(String why) {
                paint();
                Toast.makeText(Bubble.this, why, Toast.LENGTH_LONG).show();
                if (!why.startsWith("✅")) return;
                Order done0 = Order.get(Bubble.this, o.id);
                final Order done = done0 != null ? done0 : o;
                Runnable label = thenLabel ? () -> labelAfterCreate(done) : null;
                java.io.File inv = pilot == null ? null : pilot.waybillFile(); // the invoice taken right on the order page
                if (Order.prefs(Bubble.this).getBoolean("msgOn", true) && inv != null) {
                    final Runnable afterConfirm = () -> h.postDelayed(() -> sendPdf(done, inv, "🧾", label), 2500);
                    h.postDelayed(() -> sendConfirm(done, afterConfirm), 2000);
                } else if (Order.prefs(Bubble.this).getBoolean("msgOn", true))
                    h.postDelayed(() -> { if (Store.invoiceOn(Bubble.this)) invoiceThenConfirm(done, label); else sendConfirm(done, label); }, 2000);
                else if (label != null) h.postDelayed(() -> { if (!done.sallaNo.isEmpty()) { waybillName = done.name; startWaybill(done.sallaNo); } }, 2500);
            }
            @Override public void passThrough() { letTouchesThrough(); }
        }, o);
        pilot.start();
        paint();
    }

    // ------------------------------------------------------------------ the waybill job: «تم التنفيذ» + the label to the customer

    /** The saved order with this Salla number, or a bare one (no phone: the chat is then picked by hand). */
    static Order orderBySallaNo(android.content.Context c, String no) {
        for (Order o : Order.all(c)) if (no.equals(o.sallaNo)) return o;
        return null;
    }

    /** Right after the order is created (Salla still open): its invoice as a PDF, then «تم إضافة طلبك…» + the invoice to the customer, then «then». */
    private void invoiceThenConfirm(Order d, Runnable then) {
        boolean hasPhone = d.phone9().length() >= (d.dial.isEmpty() ? 9 : 7);
        if (d.sallaNo.isEmpty() || !hasPhone || piloting()) { sendConfirm(d, then); return; }
        pilot = Pilot.invoice(this, new Pilot.Host() {
            @Override public void say(String s) { toast(s); paint(); }
            @Override public void stopped(String why) {
                paint();
                java.io.File f = pilot == null ? null : pilot.waybillFile();
                if (f == null) Toast.makeText(Bubble.this, "🧾 ما قدرت أطلع الفاتورة — أرسل التأكيد بس", Toast.LENGTH_LONG).show();
                Runnable afterConfirm = f == null ? then : () -> h.postDelayed(() -> sendPdf(d, f, "🧾", then), 2500);
                h.postDelayed(() -> sendConfirm(d, afterConfirm), 1500);
            }
            @Override public void passThrough() { letTouchesThrough(); }
        }, d, d.sallaNo);
        pilot.start();
        paint();
    }

    /** After «إنشاء + بوليصة»: back to Salla and run the label job on the new order. */
    private void labelAfterCreate(Order d) {
        if (d.sallaNo.isEmpty()) { toast("ما عرفت رقم الطلب في سلة — انسخ رسالة التأكيد واضغط 📦"); return; }
        float w = Order.wallet(this);
        int need = Order.labelCost(this, d);
        if (w >= 0 && w < need) {
            Pilot.note("📦 no label for #" + d.sallaNo + ": wallet " + Order.money(w) + " < " + need);
            NoticeActivity.show(this, "⛔ رصيد المحفظة ما يكفي", "رصيد المحفظة " + Order.money(w) + " ريال، والبوليصة تحتاج " + need + ".\n\nالطلب #" + d.sallaNo + " انضاف ورسالة التأكيد انرسلت، وباقي «بإنتظار المراجعة».\n\nاشحن المحفظة وعدّل الرصيد في التطبيق، وبعدها انسخ رسالة التأكيد واضغط 📦.");
            return;
        }
        String pkg = QuickActivity.sallaApp(this);
        Intent i = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { toast("ما لقيت تطبيق سلة"); return; }
        waybillName = d.name;
        waybillNo = d.sallaNo;
        Pilot.note("📦 order #" + d.sallaNo + " created — now the label");
        h.postDelayed(() -> { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }, 1500);
    }

    private void startSync() {
        if (piloting()) return;
        hidePanel();
        if (bubble != null) bubble.setVisibility(View.INVISIBLE); // out of the product pictures
        pilot = Pilot.sync(this, new Pilot.Host() {
            @Override public void say(String s) { toast(s); paint(); }
            @Override public void stopped(String why) {
                if (bubble != null) bubble.setVisibility(View.VISIBLE);
                paint();
                Toast.makeText(Bubble.this, why, Toast.LENGTH_LONG).show();
                if (why.startsWith("✅")) h.postDelayed(() -> {
                    try { startActivity(new Intent(Bubble.this, ProductsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
                }, 1500);
            }
            @Override public void passThrough() { letTouchesThrough(); }
        });
        pilot.start();
        paint();
    }

    private void startWaybill(String no) {
        if (piloting()) return;
        Order found = orderBySallaNo(this, no);
        final Order o;
        if (found != null) o = found;
        else { o = new Order(); o.sallaNo = no; o.name = waybillName; }
        Pilot.note("📦 waybill job for #" + no + (found == null ? " (order not saved here: no phone)" : " → " + o.phone));
        hidePanel();
        pilot = Pilot.waybill(this, new Pilot.Host() {
            @Override public void say(String s) { toast(s); paint(); }
            @Override public void stopped(String why) {
                paint();
                Toast.makeText(Bubble.this, why, Toast.LENGTH_LONG).show();
                java.io.File f = pilot == null ? null : pilot.waybillFile();
                if (why.contains("رصيد المحفظة")) NoticeActivity.show(Bubble.this, "⛔ رصيد المحفظة ما يكفي", why.replace("⛔ ", ""));
                if (f != null) h.postDelayed(() -> sendWaybill(o, no, f), 1500);
            }
            @Override public void passThrough() { letTouchesThrough(); }
        }, o, no);
        pilot.start();
        paint();
    }

    /**
     * From the in-app Salla browser: «your order is in» to the customer, then the invoice PDF — both sent by
     * pressing WhatsApp's send button for him. False when this service is off (nothing sent).
     */
    /** 📨 what goes to the customer: the thank-you text, the invoice, the voice. */
    static boolean sendsAnything(android.content.Context c) {
        android.content.SharedPreferences p = Order.prefs(c);
        return p.getBoolean("sendConfirm", true) || p.getBoolean("sendInvoice", true) || p.getBoolean("voiceOn", true);
    }

    static String sendsSummary(android.content.Context c) {
        android.content.SharedPreferences p = Order.prefs(c);
        return (p.getBoolean("sendConfirm", true) ? "✅" : "⛔") + " تأكيد  •  "
                + (p.getBoolean("sendInvoice", true) ? "✅" : "⛔") + " فاتورة  •  "
                + (p.getBoolean("voiceOn", true) ? "✅" : "⛔") + " صوت";
    }

    static boolean sendOrderToCustomer(String name, String phoneDigits, String no, String total, boolean paid, java.io.File pdf) {
        return sendOrderToCustomer(name, phoneDigits, no, total, paid, pdf, null);
    }

    /** label: the shipping label PDF, sent on its own right after the invoice (always, when there is one). */
    static boolean sendOrderToCustomer(String name, String phoneDigits, String no, String total, boolean paid, java.io.File pdf, java.io.File label) {
        final Bubble b = instance;
        if (b == null) return false;
        final Order o = new Order();
        o.name = name == null ? "" : name;
        String d = phoneDigits == null ? "" : phoneDigits.replaceAll("\\D", "");
        if (d.startsWith("966")) { o.dial = "966"; o.phone = d.substring(3); }
        else if (d.length() > 8) { o.dial = d.substring(0, d.length() - 8); o.phone = d.substring(d.length() - 8); }
        else o.phone = d;
        o.sallaNo = no == null ? "" : no;
        o.total = total == null ? "" : total;
        o.pay = paid ? "paid" : "unpaid";
        // the spoken message is made while the text and the invoice go; sent last if it's ready
        final java.io.File[] voice = {null};
        final boolean[] voiceDone = {!Order.prefs(b).getBoolean("voiceOn", true)};
        if (!voiceDone[0]) {
            Voice.build(b, o, new java.io.File(Waybill.dir(b), "voice-" + o.sallaNo + ".wav"), new Voice.Done() {
                @Override public void ok(java.io.File f) { voice[0] = f; voiceDone[0] = true; Pilot.note("🔊 voice ready " + f.getName() + " (" + f.length() / 1024 + " KB)"); }
                @Override public void fail(String why) { voiceDone[0] = true; Pilot.note("🔊 no voice: " + why); b.h.post(() -> b.toast("🔊 " + why)); }
            });
        }
        // the voice may still be coming from ElevenLabs: wait for it (up to 25 s) before giving up
        final long since = System.currentTimeMillis();
        Runnable[] wait = new Runnable[1];
        wait[0] = () -> {
            if (voice[0] != null) b.sendAudio(o, voice[0]);
            else if (!voiceDone[0] && System.currentTimeMillis() - since < 25000) b.h.postDelayed(wait[0], 500);
            else if (!voiceDone[0]) Pilot.note("🔊 voice took too long — not sent");
        };
        Runnable sendVoice = () -> b.h.postDelayed(wait[0], 2500);
        // what goes to the customer is his choice (📨 in the main screen)
        boolean conf = Order.prefs(b).getBoolean("sendConfirm", true), inv = Order.prefs(b).getBoolean("sendInvoice", true);
        // 📩 thanks → 🧾 invoice → 📦 label → 🔊 voice (each only if on / there)
        Runnable labelStep = label != null ? () -> b.sendPdf(o, label, "📦", sendVoice) : () -> wait[0].run();
        Runnable invStep = pdf != null && inv ? () -> b.sendPdf(o, pdf, "🧾", () -> b.h.postDelayed(labelStep, 2500)) : labelStep;
        if (conf) b.h.post(() -> b.sendConfirm(o, () -> b.h.postDelayed(invStep, 2500)));
        else b.h.post(invStep);
        return true;
    }

    static final String DEFAULT_WB_MSG = "هذي بوليصة شحن طلبك رقم {رقم_الطلب} 📦";

    /** The PDF to the customer's chat (WhatsApp asks «إرسال؟» — pressed for him), then a short line about it. */
    private void sendWaybill(Order o, String no, java.io.File f) {
        sendPdf(o, f, "📦", () -> {
            o.labelAt = System.currentTimeMillis();
            if (o.id != 0) o.save(this);
            String t = Order.prefs(this).getString("wbMsg", DEFAULT_WB_MSG)
                    .replace("{رقم_الطلب}", "#" + no).replace("{الاسم}", o.name.trim()).trim();
            h.postDelayed(() -> sendText(o, t, "📦"), 2500);
        });
    }

    /** A PDF (📦 label / 🧾 invoice) to the customer's chat — WhatsApp asks «إرسال؟», pressed for him — then «after». */
    private void sendPdf(Order o, java.io.File f, String tag, Runnable after) {
        boolean hasPhone = o.phone9().length() >= (o.dial.isEmpty() ? 9 : 7);
        boolean invoice = tag.equals("🧾");
        String pkg = Order.prefs(this).getString("waPkg", WA);
        android.net.Uri u = Waybill.uri(f);
        Intent i = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(invoice ? "فاتورة" : "بوليصة", u));
        if (hasPhone) i.putExtra("jid", o.dialCode() + o.phone9() + "@s.whatsapp.net");
        i.setPackage(pkg);
        Pilot.note(tag + " sending " + f.getName() + " to " + (hasPhone ? o.phone : "(chat picked by hand)") + " via " + pkg);
        try { startActivity(i); }
        catch (Exception e) {
            try { i.setPackage(pkg.equals(WA) ? WAB : WA); startActivity(i); }
            catch (Exception e2) { Pilot.note(tag + " FAILED: WhatsApp would not open (" + e2 + ")"); toast("ما قدرت أفتح الواتساب"); if (after != null) h.postDelayed(after, 1500); return; }
        }
        if (!hasPhone) { toast(tag + " الطلب مو محفوظ عندي: اختر محادثة العميل وأرسل"); return; }
        pressSend(tag, invoice ? "🧾 أرسلت الفاتورة للعميل" : "📦 أرسلت البوليصة للعميل", after, true);
    }

    /** The spoken «your order is in» as an audio file to the customer's chat; send pressed for him. */
    private void sendAudio(Order o, java.io.File f) {
        String pkg = Order.prefs(this).getString("waPkg", WA);
        android.net.Uri u = Waybill.uri(f);
        Intent i = new Intent(Intent.ACTION_SEND).setType("audio/wav")
                .putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("رسالة صوتية", u));
        i.putExtra("jid", o.dialCode() + o.phone9() + "@s.whatsapp.net");
        i.setPackage(pkg);
        Pilot.note("🔊 sending " + f.getName() + " to " + o.phone);
        try { startActivity(i); }
        catch (Exception e) {
            try { i.setPackage(pkg.equals(WA) ? WAB : WA); startActivity(i); }
            catch (Exception e2) { Pilot.note("🔊 FAILED: WhatsApp would not open (" + e2 + ")"); return; }
        }
        pressSend("🔊", "🔊 أرسلت الرسالة الصوتية للعميل", null);
    }

    // ------------------------------------------------------------------ "your order is in" message to the customer

    static final String DEFAULT_MSG = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\nشاكرين لك ثقتك 🙏";

    static final String DEFAULT_MSG_UNPAID = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\n⏳ الطلب غير مدفوع حتى الآن\n\n💳 طرق الدفع المتوفرة:\n• البطاقة الائتمانية\n• مدى\n• أبل باي\n• تحويل بنكي\n\nللدفع اضغط على الرابط:\n{رابط_الدفع}\n\nشاكرين لك ثقتك 🙏";

    static String confirmText(android.content.Context c, Order o) {
        boolean paid = o.paid();
        String t = paid ? Order.prefs(c).getString("msgTpl", DEFAULT_MSG) : Order.prefs(c).getString("msgTplUnpaid", DEFAULT_MSG_UNPAID);
        String link = paid ? "" : o.payLink;
        if (link.isEmpty()) {
            // no link: drop its line, and the "اضغط على الرابط:" line right above it
            StringBuilder b = new StringBuilder();
            String[] lines = t.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].contains("{رابط_الدفع}")) continue;
                if (i + 1 < lines.length && lines[i + 1].contains("{رابط_الدفع}") && lines[i].trim().endsWith(":")) continue;
                b.append(lines[i]).append('\n');
            }
            t = b.toString();
        } else if (!t.contains("{رابط_الدفع}")) t = t + "\n💳 رابط الدفع: " + link;
        String amount = !o.total.isEmpty() ? o.total : o.amount;
        return t.replace("{رابط_الدفع}", link)
                .replace("{الاسم}", o.name.trim())
                .replace("{رقم_الطلب}", o.sallaNo.isEmpty() ? "" : "#" + o.sallaNo)
                .replace("{المبلغ}", amount)
                .replaceAll("[ \t]+\n", "\n").replaceAll("\n{3,}", "\n\n").trim();
    }

    private Runnable confirm;

    /** «تم إضافة طلبك…» to the customer; then (sent or not) the next job, if any. */
    private void sendConfirm(Order o, Runnable then) {
        if (o == null || o.phone9().length() < (o.dial.isEmpty() ? 9 : 7)) {
            Pilot.note("📩 no message: no phone number");
            if (then != null) h.postDelayed(then, 1000);
            return;
        }
        sendText(o, confirmText(this, o), "📩", then);
    }

    /** Opens the customer's chat with the message typed in, then presses WhatsApp's send button. */
    private void sendText(Order o, String text, String tag) { sendText(o, text, tag, null); }

    private void sendText(Order o, String text, String tag, Runnable then) {
        Pilot.note(tag + " message to " + o.phone + " — opening WhatsApp");
        String pkg = Order.prefs(this).getString("waPkg", WA);
        String url = "https://api.whatsapp.com/send?phone=" + o.dialCode() + o.phone9() + "&text=" + android.net.Uri.encode(text);
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.setPackage(pkg);
        try { startActivity(i); }
        catch (Exception e) {
            try { i.setPackage(pkg.equals(WA) ? WAB : WA); startActivity(i); }
            catch (Exception e2) { Pilot.note(tag + " FAILED: WhatsApp would not open (" + e2 + ")"); toast("ما قدرت أفتح الواتساب"); if (then != null) h.postDelayed(then, 1000); return; }
        }
        pressSend(tag, tag.equals("📩") ? "📩 أرسلت للعميل إن طلبه انضاف" : "📦 أرسلت رسالة البوليصة", then, then != null);
    }

    /** Presses WhatsApp's send button (the chat's arrow, or «إرسال» in its "send this file?" box) within 15 s. */
    private void pressSend(String tag, String doneToast, Runnable after) { pressSend(tag, doneToast, after, false); }

    /** afterAnyway: the next job runs even if the send button wasn't found. */
    private void pressSend(String tag, String doneToast, Runnable after, boolean afterAnyway) {
        final long until = System.currentTimeMillis() + 15_000;
        final boolean[] sent = {false};
        final String[] seenPkg = {""};
        confirm = () -> {
            if (sent[0]) return;
            if (System.currentTimeMillis() > until) { confirm = null; Pilot.note(tag + " FAILED: no send button within 15 s — screen: " + seenPkg[0]); toast("ما قدرت أضغط إرسال في الواتساب. أرسل بيدك"); if (afterAnyway && after != null) h.postDelayed(after, 1500); return; }
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return;
            String p = root.getPackageName().toString();
            if (!p.equals(seenPkg[0])) { seenPkg[0] = p; Pilot.note(tag + " on screen: " + p); }
            if (!p.equals(WA) && !p.equals(WAB)) return;
            List<AccessibilityNodeInfo> b = root.findAccessibilityNodeInfosByViewId(p + ":id/send");
            AccessibilityNodeInfo send = b == null || b.isEmpty() ? null : b.get(0);
            if (send == null) send = byDesc(root, "Send", "إرسال", "ارسال");
            if (send == null) send = shareOk(root); // an audio file: «Share with <name>?» Cancel / OK
            if (send == null) send = sendLike(root); // other send screens: any «send» button
            if (send == null || !send.isEnabled()) return;
            if (send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                sent[0] = true;
                confirm = null;
                Pilot.note(tag + " SENT ✅ (" + p + ")");
                toast(doneToast);
                if (after != null) after.run();
            }
        };
        h.postDelayed(new Runnable() { // also check on a timer, in case the chat opens without screen events
            @Override public void run() { if (confirm != null) { confirm.run(); h.postDelayed(this, 700); } }
        }, 1200);
    }

    /** WhatsApp's «Share with X?» / «مشاركة مع X؟» dialog: its OK button (OK nowhere else). */
    private static AccessibilityNodeInfo shareOk(AccessibilityNodeInfo root) {
        if (!hasText(root, "Share with", "مشاركة مع", "إرسال إلى", "ارسال الى", "Send to ")) return null;
        List<AccessibilityNodeInfo> b = root.findAccessibilityNodeInfosByViewId("android:id/button1");
        if (b != null && !b.isEmpty() && b.get(0).isClickable()) return b.get(0);
        return byDesc(root, "OK", "موافق", "حسنًا", "حسنا");
    }

    private static boolean hasText(AccessibilityNodeInfo n, String... words) {
        if (n == null) return false;
        CharSequence t = n.getText();
        if (t != null) for (String w : words) if (t.toString().contains(w)) return true;
        for (int i = 0; i < n.getChildCount(); i++) if (hasText(n.getChild(i), words)) return true;
        return false;
    }

    /** A clickable thing whose id, description or text has «send»/«إرسال» in it (or the clickable box around it). */
    private static AccessibilityNodeInfo sendLike(AccessibilityNodeInfo n) {
        if (n == null) return null;
        String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName().toLowerCase(java.util.Locale.ROOT);
        String d = (n.getContentDescription() == null ? "" : n.getContentDescription().toString()) + " " + (n.getText() == null ? "" : n.getText().toString());
        String dl = d.toLowerCase(java.util.Locale.ROOT);
        boolean hit = (id.endsWith("/send") || id.contains("send_btn") || id.contains("send_button") || id.contains("send_media"))
                || (d.length() < 30 && (dl.contains("send") || d.contains("إرسال") || d.contains("ارسال")));
        if (hit) {
            AccessibilityNodeInfo c = n;
            for (int k = 0; k < 3 && c != null && !c.isClickable(); k++) c = c.getParent();
            if (c != null && c.isClickable()) return c;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = sendLike(n.getChild(i));
            if (r != null) return r;
        }
        return null;
    }

    private static AccessibilityNodeInfo byDesc(AccessibilityNodeInfo n, String... words) {
        if (n == null) return null;
        CharSequence d = n.getContentDescription();
        if (d != null && n.isClickable()) for (String w : words) if (d.toString().trim().equalsIgnoreCase(w)) return n;
        CharSequence t = n.getText(); // a dialog button («Send» / «إرسال»)
        if (t != null && n.isClickable()) for (String w : words) if (t.toString().trim().equalsIgnoreCase(w)) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = byDesc(n.getChild(i), words);
            if (r != null) return r;
        }
        return null;
    }

    /** For half a second the bubble doesn't catch touches, so the autopilot's finger reaches Salla underneath. */
    private void letTouchesThrough() {
        if (bubble == null || lp == null) return;
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) {}
        h.removeCallbacks(touchBack);
        h.postDelayed(touchBack, 800); // the stroke starts 200 ms in and lasts ≤ 450 ms; you can still stop it between taps
    }

    private final Runnable touchBack = () -> {
        if (bubble == null || lp == null) return;
        lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) {}
    };

    // ------------------------------------------------------------------ panel inside Salla

    private void hidePanel() {
        if (panel != null) { try { wm.removeView(panel); } catch (Exception ignored) {} panel = null; }
    }

    private void showPanel() {
        hidePanel();
        Order o = Order.current(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, WHITE, 18));
        box.setElevation(px(10));
        box.setPadding(px(10), px(8), px(10), px(10));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv(this, o == null ? "ما فيه طلب" : "🧾 " + o.title(), 15, INK, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (o != null) {
            top.addView(small("◀", v -> { step(o, 1); }));
            top.addView(small("▶", v -> { step(o, -1); }));
            top.addView(small(o.done ? "↩️" : "✅", v -> {
                o.done = !o.done; o.save(this);
                toast(o.done ? "✅ انحفظ إنه مضاف" : "رجع غير مضاف");
                showPanel();
            }));
        }
        if (o != null) top.addView(small("🤖", v -> { hidePanel(); startPilot(); }));
        top.addView(small("📄", v -> dump()));
        top.addView(small("✕", v -> hidePanel()));
        box.addView(top);

        TextView hint = tv(this, "🤖 يسوي الطلب كامل لحاله. أو اضغط الخانة في سلة ثم القيمة هنا. 📄 ينسخ السجل.", 12, MUTED, false);
        hint.setPadding(0, px(2), 0, px(6));
        box.addView(hint);

        ScrollView sv = new ScrollView(this);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.VERTICAL);
        sv.addView(chips);
        if (o == null) chips.addView(tv(this, "شارك رسالة الطلب من الواتساب أول.", 14, MUTED, false));
        else {
            ArrayList<String[]> l = o.chips(this);
            LinearLayout row = null;
            for (int i = 0; i < l.size(); i++) {
                if (i % 2 == 0) {
                    row = new LinearLayout(this);
                    chips.addView(row, new LinearLayout.LayoutParams(-1, -2));
                }
                String[] c = l.get(i);
                LinearLayout chip = new LinearLayout(this);
                chip.setOrientation(LinearLayout.VERTICAL);
                chip.setBackground(round(this, CREAM, 12));
                chip.setPadding(px(10), px(6), px(10), px(6));
                chip.addView(tv(this, c[0], 11, TEAL2, true));
                TextView val = tv(this, c[1], 14, INK, false);
                val.setSingleLine(true);
                val.setEllipsize(TextUtils.TruncateAt.END);
                chip.addView(val);
                chip.setOnClickListener(v -> type(c[1]));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
                cp.setMargins(px(3), px(3), px(3), px(3));
                row.addView(chip, cp);
            }
            if (l.size() % 2 == 1 && row != null) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        }
        box.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(px(300), px(52) * ((o == null ? 1 : (o.chips(this).size() + 1) / 2)) + px(8))));

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-1, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.BOTTOM;
        p.x = 0;
        p.y = 0;
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
        wrap.setPadding(px(8), 0, px(8), px(8));
        wrap.addView(box);
        panel = wrap;
        try { wm.addView(panel, p); } catch (Exception e) { panel = null; }
    }

    /** Move to the next/previous saved order. */
    private void step(Order o, int dir) {
        ArrayList<Order> all = Order.all(this);
        for (int i = 0; i < all.size(); i++)
            if (all.get(i).id == o.id) {
                int j = i + dir;
                if (j < 0 || j >= all.size()) { toast(dir > 0 ? "هذا أقدم طلب" : "هذا أحدث طلب"); return; }
                Order.setCurrent(this, all.get(j).id);
                showPanel();
                return;
            }
    }

    private TextView small(String s, View.OnClickListener l) {
        TextView t = tv(this, s, 17, INK, false);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(this, PALE, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(40), px(36));
        p.setMarginStart(px(5));
        t.setLayoutParams(p);
        t.setOnClickListener(l);
        return t;
    }

    // ------------------------------------------------------------------ typing into Salla

    private AccessibilityNodeInfo sallaRoot() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && isSalla(r.getPackageName().toString())) return r;
            }
        } catch (Exception ignored) {}
        return getRootInActiveWindow();
    }

    private void type(String value) {
        AccessibilityNodeInfo r = sallaRoot();
        AccessibilityNodeInfo f = r == null ? null : r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && f.isEditable()) {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
            if (f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) { toast("✓ " + value); return; }
        }
        copy(value);
        toast("ما لقيت خانة مختارة، نسخته لك: اضغط الخانة مطوّل ← لصق");
    }

    private void copy(String s) {
        try { ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("salla", s)); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ screen copy (to automate Salla later)

    /** Writes what's on the Salla screen as text and shares it, so the full auto-fill can be built from it. */
    /** The log straight to the developer's WhatsApp (Store.DEV_PHONE); any app to share with if WhatsApp won't take it. */
    static void sendToDeveloper(android.content.Context c, String s) {
        String pkg = Order.prefs(c).getString("waPkg", WA);
        for (String p : new String[]{pkg, pkg.equals(WA) ? WAB : WA}) {
            try {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s)
                        .putExtra("jid", Store.DEV_PHONE + "@s.whatsapp.net").setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                Toast.makeText(c, "📤 السجل للمطوّر — اضغط إرسال", Toast.LENGTH_LONG).show();
                return;
            } catch (Exception ignored) {}
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s);
        try { c.startActivity(Intent.createChooser(send, "أرسل السجل").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(c, "نسخت السجل، الصقه في المحادثة", Toast.LENGTH_LONG).show(); }
    }

    private void dump() {
        AccessibilityNodeInfo r = sallaRoot();
        if (r == null) { toast("ما قدرت أقرأ الشاشة"); return; }
        StringBuilder b = new StringBuilder();
        String last = Pilot.lastLog(this);
        if (!last.isEmpty()) b.append(last).append("\n\n=== NOW\n");
        b.append("SALLA SCREEN — ").append(r.getPackageName()).append(" — Android ").append(Build.VERSION.RELEASE).append('\n');
        walk(r, 0, b, new int[]{0});
        String s = b.toString();
        copy(s);
        hidePanel();
        Toast.makeText(this, "✅ نسخت السجل", Toast.LENGTH_SHORT).show();
    }

    private void walk(AccessibilityNodeInfo n, int depth, StringBuilder b, int[] count) {
        if (n == null || count[0]++ > 1500 || depth > 40) return;
        StringBuilder line = new StringBuilder();
        String cls = n.getClassName() == null ? "?" : n.getClassName().toString();
        line.append(cls.substring(cls.lastIndexOf('.') + 1));
        if (n.getViewIdResourceName() != null) line.append(" #").append(n.getViewIdResourceName());
        if (!TextUtils.isEmpty(n.getText())) line.append(" \"").append(n.getText()).append('"');
        if (!TextUtils.isEmpty(n.getContentDescription())) line.append(" desc=\"").append(n.getContentDescription()).append('"');
        if (Build.VERSION.SDK_INT >= 26 && !TextUtils.isEmpty(n.getHintText())) line.append(" hint=\"").append(n.getHintText()).append('"');
        if (n.isEditable()) line.append(" [EDIT]");
        if (n.isClickable()) line.append(" [CLICK]");
        if (n.isScrollable()) line.append(" [SCROLL]");
        if (n.isFocused()) line.append(" [FOCUSED]");
        boolean useful = n.isEditable() || n.isClickable() || n.isScrollable() || !TextUtils.isEmpty(n.getText())
                || !TextUtils.isEmpty(n.getContentDescription()) || n.getViewIdResourceName() != null;
        if (useful) {
            for (int i = 0; i < depth; i++) b.append("  ");
            b.append(line).append('\n');
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), useful ? depth + 1 : depth, b, count);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
