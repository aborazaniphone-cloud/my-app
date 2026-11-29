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
 * The 🧾 bubble, in WhatsApp only: copy the order message, tap the bubble → the order is made in Salla inside the app.
 * It also sends the confirmation, the invoice, the label and the voice message to the customer (pressing send).
 */
public class Bubble extends AccessibilityService {
    static final String WA = "com.whatsapp", WAB = "com.whatsapp.w4b";
    private static Bubble instance;
    private long lastAuto;
    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams lp;
    private String where = "";
    private boolean hiddenForNow;
    private boolean dragging; // his finger is on the bubble: it doesn't time out under it
    private boolean dropHidden; // thrown on the ✕: back with the next copied message
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());

    static boolean on() { return instance != null; }

    /** Holds a view in a window above every app — see-through and untouchable — so Android keeps it running at full speed. */
    static boolean hold(View v) {
        Bubble b = instance;
        if (b == null || b.wm == null) return false;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.alpha = 0.02f;
        try { b.wm.addView(v, p); return true; } catch (Exception e) { Pilot.note("float failed: " + e); return false; }
    }

    // ------------------------------------------------------------------ progress of an order, above the bubble (in any app)

    private TextView chip, chipStop;
    private android.widget.LinearLayout chipBox;
    private WindowManager.LayoutParams chipLp;
    /** ⏹ pressed: whatever is still to go to the customer is dropped. */
    static volatile boolean halt;
    private int chipPct, chipCap;
    private String chipNext = "";
    private final Runnable creep = new Runnable() {
        @Override public void run() {
            if (chip == null) return;
            if (chipPct < chipCap) { chipPct++; paintChip(); }
            h.postDelayed(this, 700);
        }
    };

    /** pct = done so far; next = the step under way. pct 100 → done (no = order number); pct < 0 → stopped there. */
    static void progress(int pct, String next) {
        Bubble b = instance;
        if (b == null) return;
        b.h.post(() -> b.showProgress(pct, next));
    }

    private void showProgress(int pct, String next) {
        if (wm == null) return;
        if (chip == null) {
            chip = new TextView(this);
            chip.setTextSize(13);
            chip.setTextColor(WHITE);
            chip.setPadding(px(12), px(6), px(12), px(6));
            chip.setOnClickListener(v -> {
                try { startActivity(new Intent(this, SallaWebActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); } catch (Exception ignored) {}
            });
            // ⏹ beside it: stops the order where it is (and anything still to go on WhatsApp)
            chipStop = new TextView(this);
            chipStop.setText("⏹");
            chipStop.setTextSize(18);
            chipStop.setTextColor(WHITE);
            chipStop.setGravity(Gravity.CENTER);
            chipStop.setPadding(px(10), px(2), px(10), px(2));
            chipStop.setBackground(round(this, 0xFFC0392B, 16));
            chipStop.setOnClickListener(v -> {
                halt = true;
                confirm = null;
                SallaWebActivity.cancelRun();
                chipStop.setVisibility(View.GONE);
                h.removeCallbacks(creep);
                chip.setBackground(round(this, 0xFF7F8C8D, 16));
                chip.setText("⏹ أوقفت التنفيذ");
                h.removeCallbacks(hideChip);
                h.postDelayed(hideChip, 6000);
            });
            chipBox = new android.widget.LinearLayout(this);
            chipBox.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            chipBox.setElevation(px(8));
            android.widget.LinearLayout.LayoutParams sp = new android.widget.LinearLayout.LayoutParams(-2, -1);
            sp.setMarginStart(px(6));
            chipBox.addView(chip);
            chipBox.addView(chipStop, sp);
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP | Gravity.START;
            // its own place once he has moved it; above the bubble till then
            p.x = Order.prefs(this).getInt("cx", Order.prefs(this).getInt("bx", px(10)));
            p.y = Order.prefs(this).getInt("cy", Math.max(px(30), Order.prefs(this).getInt("by", px(220)) - px(44)));
            chipLp = p;
            final float[] cd = new float[4];
            final boolean[] cm = {false};
            View.OnTouchListener drag = (v, ev) -> {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        cd[0] = ev.getRawX(); cd[1] = ev.getRawY(); cd[2] = chipLp.x; cd[3] = chipLp.y; cm[0] = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - cd[0], dy = ev.getRawY() - cd[1];
                        if (Math.abs(dx) + Math.abs(dy) > px(8)) cm[0] = true;
                        if (cm[0] && chipBox != null) {
                            chipLp.x = (int) (cd[2] + dx); chipLp.y = (int) (cd[3] + dy);
                            try { wm.updateViewLayout(chipBox, chipLp); } catch (Exception ignored) {}
                        }
                        return cm[0];
                    case MotionEvent.ACTION_UP:
                        if (cm[0]) Order.prefs(this).edit().putInt("cx", chipLp.x).putInt("cy", chipLp.y).apply();
                        return cm[0];
                    default:
                        return cm[0];
                }
            };
            chip.setOnTouchListener(drag);
            try { wm.addView(chipBox, p); } catch (Exception e) { chip = null; chipBox = null; return; }
            chipPct = 0;
            h.removeCallbacks(creep);
            h.postDelayed(creep, 700);
        }
        if (pct == 0 || pct == 1) halt = false; // a new order
        chipStop.setVisibility(pct < 0 ? View.GONE : View.VISIBLE);
        h.removeCallbacks(hideChip);
        if (pct < 0) { // stopped
            h.removeCallbacks(creep);
            chip.setBackground(round(this, 0xFFC0392B, 16));
            chip.setText("⛔ وقف عند " + next + " — اضغط للسجل");
            h.postDelayed(hideChip, 60_000);
            return;
        }
        if (pct >= 100) {
            h.removeCallbacks(creep);
            chip.setBackground(round(this, 0xFF2E7D5B, 16));
            chip.setText("✅ تم" + (next == null || next.isEmpty() ? "" : " " + next));
            h.postDelayed(hideChip, 8000);
            return;
        }
        chipPct = Math.max(chipPct, pct);
        chipCap = Math.min(99, pct + 12); // creeps on a little while the next step runs
        chipNext = next == null ? "" : next;
        paintChip();
    }

    private void paintChip() {
        if (chip == null) return;
        chip.setBackground(round(this, TEAL, 16));
        chip.setText("⏳ " + chipPct + "٪" + (chipNext.isEmpty() ? "" : " — " + chipNext));
    }

    private final Runnable hideChip = () -> {
        h.removeCallbacks(creep);
        if (chipBox != null) { try { wm.removeView(chipBox); } catch (Exception ignored) {} }
        chip = null; chipBox = null; chipStop = null;
    };

    static void release(View v) {
        Bubble b = instance;
        if (b == null || b.wm == null) return;
        try { b.wm.removeViewImmediate(v); } catch (Exception ignored) {}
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
                if (dropHidden) { dropHidden = false; hiddenForNow = false; }
                h.removeCallbacks(waUpdate);
                h.postDelayed(waUpdate, 30_200);
                updateWa();
            }
        }
        if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED || e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) return;
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (confirm != null) confirm.run();
            return;
        }
        String p = e.getPackageName().toString();
        if (p.equals(WA) || p.equals(WAB)) {
            Order.prefs(this).edit().putString("waPkg", p).apply();
            where = "wa";
            updateWa();
            return;
        }
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || isKeyboard(p)) return;
        hiddenForNow = false;
        where = "";
        hideAll();
    }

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
        g.setColor(WHITE);
        g.setStroke(px(3), TEAL);
        bubble.setBackground(g);
        bubble.setText("🧾");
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
                    if (Math.abs(dx) + Math.abs(dy) > px(8)) { if (!moved[0]) { dragging = true; v.cancelLongPress(); showDrop(); } moved[0] = true; }
                    if (moved[0]) {
                        lp.x = (int) (d[2] + dx); lp.y = (int) (d[3] + dy);
                        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) {}
                        markDrop(overDrop(ev.getRawX(), ev.getRawY()));
                    }
                    return moved[0];
                case MotionEvent.ACTION_CANCEL:
                    // the drag was cut off (a call, …): no ✕ left behind, the bubble back where it was
                    dragging = false;
                    hideDrop();
                    if (moved[0]) { lp.x = (int) d[2]; lp.y = (int) d[3]; try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) {} }
                    return moved[0];
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    if (moved[0]) {
                        boolean drop = overDrop(ev.getRawX(), ev.getRawY());
                        hideDrop();
                        if (drop) {
                            // on the ✕: gone until the next copied message, and back where it was
                            lp.x = (int) d[2]; lp.y = (int) d[3];
                            dropHidden = true; hiddenForNow = true;
                            hideAll();
                            toast("خفيت الفقاعة — ترجع أول ما تنسخ طلب");
                        } else {
                            Order.prefs(this).edit().putInt("bx", lp.x).putInt("by", lp.y).apply();
                            // a fresh 30 s in its new place
                            copyUntil = Math.max(copyUntil, System.currentTimeMillis() + 30_000);
                            h.removeCallbacks(waUpdate);
                            h.postDelayed(waUpdate, copyUntil - System.currentTimeMillis() + 200);
                        }
                    }
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> {
            {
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
            if (moved[0] || dragging) return true; // a drag, not a long press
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
        if (dragging) { h.removeCallbacks(waUpdate); h.postDelayed(waUpdate, 1000); return; } // not from under his finger
        if (waWanted() && !hiddenForNow) { showBubble(); paint(); }
        else { if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; } }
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

    // the ✕ at the top while the bubble is dragged: dropped on it, the bubble goes
    private TextView drop;
    private void showDrop() {
        if (drop != null || wm == null) return;
        drop = new TextView(this);
        drop.setText("✕");
        drop.setTextSize(24);
        drop.setTextColor(WHITE);
        drop.setGravity(Gravity.CENTER);
        drop.setBackground(round(this, 0xAA000000, 32));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(px(64), px(64), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = px(60);
        try { wm.addView(drop, p); } catch (Exception e) { drop = null; }
    }
    private boolean dropHot;
    private void markDrop(boolean hot) {
        if (drop == null || hot == dropHot) return;
        dropHot = hot;
        drop.setBackground(round(this, hot ? 0xFFC0392B : 0xAA000000, 32));
        drop.setScaleX(hot ? 1.25f : 1f); drop.setScaleY(hot ? 1.25f : 1f);
    }
    private boolean overDrop(float x, float y) {
        int w = getResources().getDisplayMetrics().widthPixels;
        return y < px(170) && Math.abs(x - w / 2f) < px(90);
    }
    private void hideDrop() {
        dropHot = false;
        if (drop != null) { try { wm.removeView(drop); } catch (Exception ignored) {} drop = null; }
    }

    private void hideAll() {
        dragging = false;
        hideDrop(); // the ✕ never stays behind
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; }
    }

    // ------------------------------------------------------------------ sending to the customer

    /** The saved order with this Salla number, or a bare one (no phone: the chat is then picked by hand). */
    static Order orderBySallaNo(android.content.Context c, String no) {
        for (Order o : Order.all(c)) if (no.equals(o.sallaNo)) return o;
        return null;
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
        return sendOrderToCustomer(name, phoneDigits, no, total, paid, pdf, label, "");
    }

    static boolean sendOrderToCustomer(String name, String phoneDigits, String no, String total, boolean paid, java.io.File pdf, java.io.File label, String payLink) {
        return sendOrderToCustomer(name, phoneDigits, no, total, paid, pdf, label, payLink, false);
    }

    static boolean sendOrderToCustomer(String name, String phoneDigits, String no, String total, boolean paid, java.io.File pdf, java.io.File label, String payLink, boolean cod) {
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
        o.pay = cod ? "cod" : paid ? "paid" : "unpaid";
        o.payLink = payLink == null ? "" : payLink;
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
            if (halt) return;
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
        if (halt) { Pilot.note("⏹ stopped — nothing sent"); return true; }
        if (conf) b.h.post(() -> b.sendConfirm(o, () -> { if (!halt) b.h.postDelayed(invStep, 2500); }));
        else b.h.post(invStep);
        return true;
    }



    /** International orders' papers to his own number: a text, then each PDF; «done» after the last (sent or not). */
    static boolean sendToStaff(String phoneDigits, String text, java.util.List<java.io.File> files, Runnable done) {
        final Bubble b = instance;
        if (b == null) return false;
        final Order o = new Order();
        String d = phoneDigits == null ? "" : phoneDigits.replaceAll("\\D", "");
        if (d.startsWith("00")) d = d.substring(2);
        if (d.startsWith("966")) { o.dial = "966"; o.phone = d.substring(3); }
        else if (d.startsWith("05")) { o.dial = "966"; o.phone = d.substring(1); }
        else if (d.length() > 9) { o.dial = d.substring(0, d.length() - 9); o.phone = d.substring(d.length() - 9); }
        else { o.dial = "966"; o.phone = d; }
        o.sallaNo = "staff";
        final java.util.List<java.io.File> fs = new java.util.ArrayList<>();
        if (files != null) for (java.io.File f : files) if (f != null && f.exists()) fs.add(f);
        final Runnable[] next = new Runnable[1];
        final int[] i = {0};
        next[0] = () -> {
            if (halt) { if (done != null) done.run(); return; }
            if (i[0] >= fs.size()) { if (done != null) b.h.postDelayed(done, 1500); return; }
            java.io.File f = fs.get(i[0]++);
            b.sendPdf(o, f, "📄", () -> b.h.postDelayed(next[0], 2500));
        };
        if (text != null && !text.isEmpty()) b.h.post(() -> b.sendText(o, text, "📩", () -> b.h.postDelayed(next[0], 2500)));
        else b.h.post(next[0]);
        return true;
    }

    /** A PDF (📦 label / 🧾 invoice) to the customer's chat — WhatsApp asks «إرسال؟», pressed for him — then «after». */
    private void sendPdf(Order o, java.io.File f, String tag, Runnable after) {
        if (halt) { Pilot.note(tag + " not sent — ⏹ stopped"); return; }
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
        final Intent again = i;
        pressSend("🔊", "🔊 أرسلت الرسالة الصوتية للعميل", null, false, () -> voiceNotSent(o, again));
    }

    /** The voice message didn't go (he left WhatsApp before its send button): a notice that opens it again. */
    private void voiceNotSent(Order o, Intent send) {
        toast("🔊 الرسالة الصوتية ما انرسلت — شوف الإشعار");
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            String ch = "voice";
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ch) == null)
                nm.createNotificationChannel(new android.app.NotificationChannel(ch, "رسالة صوتية ما انرسلت", android.app.NotificationManager.IMPORTANCE_HIGH));
            int id = 7000 + (int) (System.currentTimeMillis() % 1000);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(this, id, send,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(this, ch) : new android.app.Notification.Builder(this);
            nb.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("🔊 الرسالة الصوتية ما انرسلت")
                    .setContentText("طلب #" + o.sallaNo + " — اضغط هنا وأرسلها للعميل")
                    .setContentIntent(pi).setAutoCancel(true);
            nm.notify(id, nb.build());
        } catch (Exception e) { Pilot.note("🔊 notice failed: " + e); }
    }

    // ------------------------------------------------------------------ "your order is in" message to the customer

    static final String DEFAULT_MSG = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\nشاكرين لك ثقتك 🙏";

    static final String OLD_MSG_UNPAID = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\n⏳ الطلب غير مدفوع حتى الآن\n\n💳 طرق الدفع المتوفرة:\n• البطاقة الائتمانية\n• مدى\n• أبل باي\n• تحويل بنكي\n\nللدفع اضغط على الرابط:\n{رابط_الدفع}\n\nشاكرين لك ثقتك 🙏";
    static final String DEFAULT_MSG_UNPAID = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\n⏳ الطلب غير مدفوع حتى الآن\n\n💳 طرق الدفع المتوفرة:\n{طرق_الدفع}\n\nللدفع اضغط على الرابط:\n{رابط_الدفع}\n\nشاكرين لك ثقتك 🙏";

    static final String DEFAULT_MSG_COD = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\n💵 الدفع عند الاستلام\nشاكرين لك ثقتك 🙏";

    static String confirmText(android.content.Context c, Order o) {
        boolean paid = o.paid() || o.cod(); // cash on delivery: no payment link
        String t = o.cod() ? Order.prefs(c).getString("msgTplCod", DEFAULT_MSG_COD)
                : paid ? Order.prefs(c).getString("msgTpl", DEFAULT_MSG) : Order.prefs(c).getString("msgTplUnpaid", DEFAULT_MSG_UNPAID);
        if (t.equals(OLD_MSG_UNPAID)) t = DEFAULT_MSG_UNPAID; // the old fixed list → his own methods
        StringBuilder ms = new StringBuilder();
        for (String m : Store.payMethods(c)) if (!m.trim().isEmpty()) ms.append(ms.length() == 0 ? "" : "\n").append("• ").append(m.trim());
        t = t.replace("{طرق_الدفع}", ms.toString());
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
    private void pressSend(String tag, String doneToast, Runnable after, boolean afterAnyway) { pressSend(tag, doneToast, after, afterAnyway, null); }

    /** onFail: what to do when the send button never showed (he left WhatsApp, …). */
    private void pressSend(String tag, String doneToast, Runnable after, boolean afterAnyway, Runnable onFail) {
        final long until = System.currentTimeMillis() + 15_000;
        final boolean[] sent = {false};
        final String[] seenPkg = {""};
        confirm = () -> {
            if (sent[0]) return;
            if (halt) { confirm = null; return; }
            if (System.currentTimeMillis() > until) { confirm = null; Pilot.note(tag + " FAILED: no send button within 15 s — screen: " + seenPkg[0]); if (onFail != null) onFail.run(); else toast("ما قدرت أضغط إرسال في الواتساب. أرسل بيدك"); if (afterAnyway && after != null) h.postDelayed(after, 1500); return; }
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

    // ------------------------------------------------------------------ the log to the developer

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

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
