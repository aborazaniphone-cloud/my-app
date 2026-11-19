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
    private WindowManager wm;
    private TextView bubble;
    private View panel;
    private WindowManager.LayoutParams lp;
    private String where = "", sallaPkg = "";
    private boolean hiddenForNow;
    private Pilot pilot;
    /** Set when "add in the Salla app" is pressed: the autopilot starts as soon as Salla is on screen. */
    static boolean autoStart;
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
            if (isCopiedNotice(e)) { // "Message copied": show the bubble for 30 s
                copyUntil = System.currentTimeMillis() + 30_000;
                h.removeCallbacks(waUpdate);
                h.postDelayed(waUpdate, 30_200);
                updateWa();
            }
            if ("wa".equals(where) && System.currentTimeMillis() - lastTitleLook > 700) { lastTitleLook = System.currentTimeMillis(); placeTitleTap(); }
        }
        if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return;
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
            if (isSalla(p)) { hiddenForNow = false; removeTitleTap(); showBubble(); paint(); }
            else { updateWa(); placeTitleTap(); }
            if (isSalla(p) && autoStart && !piloting()) {
                autoStart = false;
                h.postDelayed(this::startPilot, 2500);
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

    private long copyUntil, lastTitleLook;
    private View titleTap;
    private WindowManager.LayoutParams titleLp;
    private final long[] taps = new long[3];
    private final Runnable waUpdate = this::updateWa;

    /** Shown by hand (3 taps on «WhatsApp») or for 30 s after copying a message. */
    private boolean waWanted() {
        return Order.prefs(this).getBoolean("waShow", false) || System.currentTimeMillis() < copyUntil;
    }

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

    /** An invisible pad over the «WhatsApp» title (chats list only): 3 quick taps show/hide the bubble. */
    private void placeTitleTap() {
        if (wm == null) return;
        android.graphics.Rect r = null;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null && (root.getPackageName().toString().equals(WA) || root.getPackageName().toString().equals(WAB))) {
                int top = getResources().getDisplayMetrics().heightPixels / 6;
                for (String w : new String[]{"WhatsApp", "WhatsApp Business", "واتساب", "واتساب للأعمال"})
                    for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(w)) {
                        CharSequence t = n.getText();
                        if (t == null || !t.toString().trim().equalsIgnoreCase(w)) continue;
                        android.graphics.Rect b = new android.graphics.Rect();
                        n.getBoundsInScreen(b);
                        if (!b.isEmpty() && b.top < top) { r = b; break; }
                    }
            }
        } catch (Exception ignored) {}
        if (r == null) { removeTitleTap(); return; }
        if (titleTap == null) {
            titleTap = new View(this);
            titleTap.setOnTouchListener((v, ev) -> {
                if (ev.getAction() != MotionEvent.ACTION_DOWN) return true;
                long now = System.currentTimeMillis();
                taps[0] = taps[1]; taps[1] = taps[2]; taps[2] = now;
                if (taps[2] - taps[0] < 900) {
                    taps[0] = taps[1] = taps[2] = 0;
                    boolean show = !Order.prefs(this).getBoolean("waShow", false);
                    Order.prefs(this).edit().putBoolean("waShow", show).apply();
                    if (!show) copyUntil = 0;
                    hiddenForNow = false;
                    updateWa();
                    toast(show ? "🧾 الفقاعة ظاهرة" : "الفقاعة مخفية — تطلع لحالها لما تنسخ رسالة");
                }
                return true;
            });
            titleLp = new WindowManager.LayoutParams(r.width(), r.height(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            titleLp.gravity = Gravity.TOP | Gravity.LEFT;
            titleLp.x = r.left; titleLp.y = r.top;
            try { wm.addView(titleTap, titleLp); } catch (Exception e) { titleTap = null; }
        } else if (titleLp.x != r.left || titleLp.y != r.top || titleLp.width != r.width()) {
            titleLp.x = r.left; titleLp.y = r.top; titleLp.width = r.width(); titleLp.height = r.height();
            try { wm.updateViewLayout(titleTap, titleLp); } catch (Exception ignored) {}
        }
    }

    private void removeTitleTap() {
        if (titleTap != null) { try { wm.removeView(titleTap); } catch (Exception ignored) {} titleTap = null; }
    }

    private void hideAll() {
        removeTitleTap();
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
        pilot = new Pilot(this, new Pilot.Host() {
            @Override public void say(String s) { toast(s); paint(); }
            @Override public void stopped(String why) {
                paint();
                Toast.makeText(Bubble.this, why, Toast.LENGTH_LONG).show();
                if (why.startsWith("✅") && Order.prefs(Bubble.this).getBoolean("msgOn", true)) {
                    Order done = Order.get(Bubble.this, o.id);
                    h.postDelayed(() -> sendConfirm(done != null ? done : o), 2500);
                }
            }
            @Override public void passThrough() { letTouchesThrough(); }
        }, o);
        pilot.start();
        paint();
    }

    // ------------------------------------------------------------------ "your order is in" message to the customer

    static final String DEFAULT_MSG = "السلام عليكم {الاسم} 🌹\nتم إضافة طلبك في نظامنا برقم {رقم_الطلب} ✅\nالمبلغ: {المبلغ} ريال\nشاكرين لك ثقتك 🙏";

    static String confirmText(android.content.Context c, Order o) {
        String t = Order.prefs(c).getString("msgTpl", DEFAULT_MSG);
        return t.replace("{الاسم}", o.name.trim())
                .replace("{رقم_الطلب}", o.sallaNo.isEmpty() ? "" : "#" + o.sallaNo)
                .replace("{المبلغ}", o.amount.isEmpty() ? "" : o.amount)
                .replaceAll("[ \t]+\n", "\n");
    }

    private Runnable confirm;

    /** Opens the customer's chat with the message typed in, then presses WhatsApp's send button. */
    private void sendConfirm(Order o) {
        if (o == null || o.phone9().length() < 9) { Pilot.note("📩 no message: no phone number"); return; }
        Pilot.note("📩 message to " + o.phone + " — opening WhatsApp");
        String pkg = Order.prefs(this).getString("waPkg", WA);
        String url = "https://api.whatsapp.com/send?phone=966" + o.phone9() + "&text=" + android.net.Uri.encode(confirmText(this, o));
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.setPackage(pkg);
        try { startActivity(i); }
        catch (Exception e) {
            try { i.setPackage(pkg.equals(WA) ? WAB : WA); startActivity(i); }
            catch (Exception e2) { Pilot.note("📩 FAILED: WhatsApp would not open (" + e2 + ")"); toast("ما قدرت أفتح الواتساب لرسالة التأكيد"); return; }
        }
        final long until = System.currentTimeMillis() + 15_000;
        final boolean[] sent = {false};
        final String[] seenPkg = {""};
        confirm = () -> {
            if (sent[0]) return;
            if (System.currentTimeMillis() > until) { confirm = null; Pilot.note("📩 FAILED: no send button within 15 s — screen: " + seenPkg[0]); toast("ما قدرت أضغط إرسال في الواتساب. أرسل الرسالة بيدك"); return; }
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return;
            String p = root.getPackageName().toString();
            if (!p.equals(seenPkg[0])) { seenPkg[0] = p; Pilot.note("📩 on screen: " + p); }
            if (!p.equals(WA) && !p.equals(WAB)) return;
            List<AccessibilityNodeInfo> b = root.findAccessibilityNodeInfosByViewId(p + ":id/send");
            AccessibilityNodeInfo send = b == null || b.isEmpty() ? null : b.get(0);
            if (send == null) send = byDesc(root, "Send", "إرسال", "ارسال");
            if (send == null || !send.isEnabled()) return;
            if (send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                sent[0] = true;
                confirm = null;
                Pilot.note("📩 SENT ✅ (" + p + ")");
                toast("📩 أرسلت للعميل إن طلبه انضاف");
            }
        };
        h.postDelayed(new Runnable() { // also check on a timer, in case the chat opens without screen events
            @Override public void run() { if (confirm != null) { confirm.run(); h.postDelayed(this, 700); } }
        }, 1200);
    }

    private static AccessibilityNodeInfo byDesc(AccessibilityNodeInfo n, String... words) {
        if (n == null) return null;
        CharSequence d = n.getContentDescription();
        if (d != null && n.isClickable()) for (String w : words) if (d.toString().trim().equalsIgnoreCase(w)) return n;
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
        h.postDelayed(touchBack, 600);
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

        TextView hint = tv(this, "🤖 يسوي الطلب كامل لحاله. أو اضغط الخانة في سلة ثم القيمة هنا. 📄 يرسل السجل.", 12, MUTED, false);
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
    private void dump() {
        AccessibilityNodeInfo r = sallaRoot();
        if (r == null) { toast("ما قدرت أقرأ الشاشة"); return; }
        StringBuilder b = new StringBuilder();
        if (Pilot.LOG.length() > 0) b.append(Pilot.LOG).append("\n\n=== NOW\n");
        b.append("SALLA SCREEN — ").append(r.getPackageName()).append(" — Android ").append(Build.VERSION.RELEASE).append('\n');
        walk(r, 0, b, new int[]{0});
        String s = b.toString();
        copy(s);
        hidePanel();
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s);
        Intent ch = Intent.createChooser(send, "أرسل نسخة الشاشة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(ch); } catch (Exception e) { toast("نسخت الشاشة، الصقها في المحادثة"); }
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
