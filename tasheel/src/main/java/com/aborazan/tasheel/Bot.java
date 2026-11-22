package com.aborazan.tasheel;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * تسهيل فقاعة: the bubble. When a bank code arrives it shows the code + amount on top of the screen,
 * and pastes it into the verification box by itself when it recognises the page.
 * It never presses Submit / Pay.
 */
public class Bot extends AccessibilityService {
    private static Bot instance;
    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout bubble;
    private WindowManager.LayoutParams blp;
    private TextView codeTv, subTv;
    private long lastTry;

    // words that mean "this page wants the code"
    private static final String[] PAGE_WORDS = {"verification", "verify", "otp", "one-time", "one time", "passcode",
            "authentication", "authenticate", "security code", "sms code", "enter code", "enter the code", "3d secure",
            "رمز", "تحقق", "التحقق", "كلمة المرور المؤقتة", "كلمة مرور لمرة"};
    // words on the box itself
    private static final String[] BOX_WORDS = {"otp", "code", "verif", "passcode", "pin", "رمز", "تحقق", "كود"};
    // boxes we must never fill
    private static final String[] NOT_BOX = {"coupon", "promo", "discount", "voucher", "خصم", "كوبون", "قسيمة",
            "card number", "رقم البطاقة", "cvv", "phone", "mobile", "جوال", "email", "بريد", "search", "بحث"};

    static boolean on() { return instance != null; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (Otp.fresh()) showBubble();
    }

    @Override
    public boolean onUnbind(android.content.Intent i) {
        hideBubble();
        instance = null;
        return super.onUnbind(i);
    }

    @Override
    public void onDestroy() {
        hideBubble();
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null) return;
        try {
            if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
                String pkg = e.getPackageName() == null ? null : e.getPackageName().toString();
                if (!Otp.fromSms(pkg, this)) return;
                StringBuilder t = new StringBuilder();
                Parcelable p = e.getParcelableData();
                if (p instanceof Notification) t.append(Otp.text((Notification) p));
                for (CharSequence s : e.getText()) if (s != null) t.append(s).append('\n');
                Otp.incoming(this, pkg, t.toString());
                return;
            }
            // a page changed while a code is waiting → see if it is the code page
            if (Otp.fresh() && !Otp.filled && Store.autoPaste(this)) {
                long now = System.currentTimeMillis();
                if (now - lastTry < 500) { h.removeCallbacks(autoTry); h.postDelayed(autoTry, 500); return; }
                lastTry = now;
                tryFill(false);
            }
        } catch (Exception ignored) {}
    }

    private final Runnable autoTry = () -> {
        if (Otp.fresh() && !Otp.filled && Store.autoPaste(this)) { lastTry = System.currentTimeMillis(); tryFill(false); }
    };

    // ---------------------------------------------------------------- called by Otp

    static void codeArrived() {
        Bot b = instance;
        if (b == null) return;
        b.showBubble();
        if (Store.autoPaste(b)) {
            b.h.postDelayed(b.autoTry, 300);
            b.h.postDelayed(b.autoTry, 1500);
            b.h.postDelayed(b.autoTry, 4000);
        }
    }

    static void codeGone() {
        Bot b = instance;
        if (b != null) b.hideBubble();
    }

    // ---------------------------------------------------------------- pasting

    /** byHand = the bubble was tapped: paste into the box in front of you even if the page is not recognised. */
    private boolean tryFill(boolean byHand) {
        String code = Otp.code;
        if (code == null) return false;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
        // not inside the messages app itself
        if (!pkg.equals(getPackageName()) && Otp.fromSms(pkg, this)) return false;

        List<AccessibilityNodeInfo> boxes = new ArrayList<>();
        StringBuilder page = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen < 2000) {
            AccessibilityNodeInfo n = q.poll();
            seen++;
            if (n == null) continue;
            if (n.getText() != null) page.append(n.getText()).append(' ');
            if (n.getContentDescription() != null) page.append(n.getContentDescription()).append(' ');
            if (n.getHintText() != null) page.append(n.getHintText()).append(' ');
            if (n.isEditable() && n.isVisibleToUser() && n.isEnabled()) boxes.add(n);
            for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
        }
        if (boxes.isEmpty()) return false;
        String words = page.toString().toLowerCase(Locale.ROOT);
        if (!byHand && !has(words, PAGE_WORDS)) return false;

        // keep only boxes that may take a code
        List<AccessibilityNodeInfo> ok = new ArrayList<>();
        for (AccessibilityNodeInfo b : boxes) if (!has(label(b), NOT_BOX)) ok.add(b);
        if (ok.isEmpty()) return false;

        // already there?
        for (AccessibilityNodeInfo b : ok) if (code.equals(value(b))) return done();

        // one small box per digit (like [ ][ ][ ][ ][ ][ ])
        if (ok.size() >= 4 && ok.size() == code.length() && allSmall(ok)) {
            boolean all = true;
            for (int i = 0; i < ok.size(); i++) all &= setText(ok.get(i), String.valueOf(code.charAt(i)));
            if (all) return done();
        }

        AccessibilityNodeInfo target = null;
        for (AccessibilityNodeInfo b : ok) if (has(label(b), BOX_WORDS) && value(b).isEmpty()) { target = b; break; }
        if (target == null) for (AccessibilityNodeInfo b : ok) if (b.isFocused()) { target = b; break; }
        if (target == null && ok.size() == 1) target = ok.get(0);
        if (target == null && byHand) for (AccessibilityNodeInfo b : ok) if (value(b).isEmpty()) { target = b; break; }
        if (target == null) return false;
        // never overwrite something you typed, unless you asked by tapping
        if (!byHand && !value(target).isEmpty() && !has(label(target), BOX_WORDS)) return false;

        if (setText(target, code)) return done();
        // fallback: paste from the clipboard
        Otp.copy(this, code);
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (target.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return done();
        return false;
    }

    private boolean done() {
        Otp.filled = true;
        if (subTv != null) subTv.setText("✅ انلصق في الخانة – تأكد من المبلغ واضغط الدفع");
        return true;
    }

    private static boolean setText(AccessibilityNodeInfo n, String s) {
        Bundle a = new Bundle();
        a.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s);
        boolean r = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, a);
        if (!r) return false;
        n.refresh();
        String v = value(n);
        return v.isEmpty() || v.contains(s) || n.isPassword();
    }

    /** The text inside a box (empty if it only shows its hint). */
    private static String value(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        if (t == null) return "";
        if (n.isShowingHintText()) return "";
        CharSequence hint = n.getHintText();
        if (hint != null && hint.toString().contentEquals(t)) return "";
        return Otp.normal(t.toString()).trim();
    }

    private static String label(AccessibilityNodeInfo n) {
        StringBuilder b = new StringBuilder();
        if (n.getHintText() != null) b.append(n.getHintText()).append(' ');
        if (n.getContentDescription() != null) b.append(n.getContentDescription()).append(' ');
        if (n.getViewIdResourceName() != null) b.append(n.getViewIdResourceName()).append(' ');
        if (n.getPaneTitle() != null) b.append(n.getPaneTitle()).append(' ');
        AccessibilityNodeInfo lb = n.getLabeledBy();
        if (lb != null && lb.getText() != null) b.append(lb.getText());
        return b.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean allSmall(List<AccessibilityNodeInfo> list) {
        for (AccessibilityNodeInfo n : list) {
            int max = n.getMaxTextLength();
            if (max != 1 && value(n).length() > 1) return false;
        }
        return true;
    }

    private static boolean has(String s, String[] words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    // ---------------------------------------------------------------- the bubble

    private int px(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void showBubble() {
        if (wm == null || Otp.code == null) return;
        if (bubble == null) build();
        codeTv.setText("🔑 " + spaced(Otp.code));
        StringBuilder s = new StringBuilder("📋 منسوخ");
        if (Otp.amount != null) s.append("  •  ").append(Otp.amount).append(" ريال");
        if (Otp.shop != null) s.append("  •  ").append(Otp.shop);
        subTv.setText(s.toString());
        if (bubble.getParent() == null) {
            try { wm.addView(bubble, blp); } catch (Exception ignored) {}
        }
    }

    private void hideBubble() {
        if (bubble != null && bubble.getParent() != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
        }
    }

    private static String spaced(String k) {
        if (k.length() == 6) return k.substring(0, 3) + " " + k.substring(3);
        return k;
    }

    private void build() {
        bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.HORIZONTAL);
        bubble.setGravity(Gravity.CENTER_VERTICAL);
        bubble.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bubble.setBackground(Ui.round(this, 0xF20B5D7A, 26));
        bubble.setPadding(px(16), px(8), px(10), px(8));
        bubble.setElevation(px(6));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        codeTv = new TextView(this);
        codeTv.setTextColor(0xFFFFFFFF);
        codeTv.setTextSize(22);
        codeTv.setTypeface(Typeface.DEFAULT_BOLD);
        codeTv.setLetterSpacing(0.08f);
        codeTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        subTv = new TextView(this);
        subTv.setTextColor(0xFFBAF3E6);
        subTv.setTextSize(12);
        col.addView(codeTv);
        col.addView(subTv);
        bubble.addView(col);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xFFFFFFFF);
        close.setTextSize(18);
        close.setGravity(Gravity.CENTER);
        close.setPadding(px(10), px(4), px(4), px(4));
        close.setOnClickListener(v -> hideBubble());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(px(40), px(40));
        clp.setMarginStart(px(10));
        bubble.addView(close, clp);

        blp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        blp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        blp.y = px(60);

        // tap = paste here (or copy again); drag up/down = move it out of the way
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float downY; int startY; boolean moved;
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = ev.getRawY(); startY = blp.y; moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dy = ev.getRawY() - downY;
                        if (Math.abs(dy) > px(8)) moved = true;
                        if (moved) {
                            blp.y = Math.max(0, startY + (int) dy);
                            try { wm.updateViewLayout(bubble, blp); } catch (Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) tapped();
                        return true;
                }
                return false;
            }
        });
    }

    private void tapped() {
        String k = Otp.code;
        if (k == null) { hideBubble(); return; }
        Otp.copy(this, k);
        if (tryFill(true)) return;
        Toast.makeText(this, "نسخت الرمز " + k + " – سوِّ لصق في الخانة", Toast.LENGTH_SHORT).show();
    }
}
