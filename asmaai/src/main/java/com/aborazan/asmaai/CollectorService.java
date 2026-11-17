package com.aborazan.asmaai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The collecting bubble. Lives in an accessibility service so it can float over any app,
 * read the text on screen (Facebook, WhatsApp, Telegram, Chrome…) and scroll by itself.
 */
public class CollectorService extends AccessibilityService {

    /** One phone number found on screen, with the best guess of whose it is. */
    static final class Found {
        final String canon, raw; String name; final String app;
        Found(String canon, String raw, String name, String app) {
            this.canon = canon; this.raw = raw; this.name = name; this.app = app;
        }
    }

    static CollectorService instance;
    static final LinkedHashMap<String, Found> found = new LinkedHashMap<>();

    private static final int GOLD = 0xFFC9A24A, RED = 0xFFB3412E, GREEN = 0xFF1F3B2D;
    private static final long STEP_MS = 1900, MAX_MS = 20 * 60 * 1000;
    private static final Pattern NUM = Pattern.compile("(?:\\+|00)?[0-9٠-٩۰-۹][0-9٠-٩۰-۹ \\-\\.() ‎‏]{7,20}[0-9٠-٩۰-۹]");
    private static final HashSet<String> UI_WORDS = new HashSet<>(Arrays.asList(
            "أعجبني", "تعليق", "مشاركة", "إرسال", "رد", "متابعة", "انضمام", "عرض المزيد", "المزيد", "عرض الترجمة",
            "like", "comment", "share", "send", "reply", "follow", "join", "see more", "more", "see translation",
            "الكل", "مسؤول", "مشرف", "admin", "moderator", "top contributor", "مساهم بارز", "الآن", "just now",
            "اكتب تعليقًا", "write a comment", "مجموعة عامة", "public group", "منشور", "post"));

    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams lp;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean running;
    private long startedAt;
    private int sameCount;
    private String lastScreen = "";
    private String currentApp = "";

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        showBubble();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        stop(false);
        hideBubble();
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getPackageName() != null && !e.getPackageName().toString().equals(getPackageName()))
            currentApp = e.getPackageName().toString();
    }

    @Override
    public void onInterrupt() {}

    // ------------------------------------------------------------------ bubble

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    void showBubble() {
        if (bubble != null || wm == null) return;
        bubble = new TextView(this);
        bubble.setGravity(Gravity.CENTER);
        bubble.setTextColor(0xFF1B1B1B);
        bubble.setTypeface(Typeface.DEFAULT_BOLD);
        bubble.setTextSize(13);
        paintBubble();

        lp = new WindowManager.LayoutParams(dp(62), dp(62),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(12);
        lp.y = dp(220);

        final float[] down = new float[4];
        final boolean[] moved = {false};
        bubble.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getRawX(); down[1] = ev.getRawY(); down[2] = lp.x; down[3] = lp.y;
                    moved[0] = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - down[0], dy = ev.getRawY() - down[1];
                    if (Math.abs(dx) + Math.abs(dy) > dp(8)) moved[0] = true;
                    if (moved[0]) {
                        lp.x = (int) (down[2] + dx);
                        lp.y = (int) (down[3] + dy);
                        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) {}
                    }
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> { if (running) stop(true); else start(); });
        bubble.setOnLongClickListener(v -> {
            if (moved[0]) return false;
            if (running) stop(true);
            hideBubble();
            toast("انقفلت الفقاعة. ترجعها من أسمائي ← الفقاعة");
            return true;
        });
        try { wm.addView(bubble, lp); } catch (Exception e) { bubble = null; }
    }

    void hideBubble() {
        if (bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        }
    }

    boolean bubbleShown() { return bubble != null; }

    private void paintBubble() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(running ? RED : GOLD);
        g.setStroke(dp(3), GREEN);
        bubble.setBackground(g);
        bubble.setTextColor(running ? 0xFFFFFFFF : 0xFF1B1B1B);
        bubble.setText(running ? "⏹\n" + found.size() : "جمع\n" + (found.isEmpty() ? "📞" : String.valueOf(found.size())));
    }

    // ------------------------------------------------------------------ collecting

    private void start() {
        running = true;
        startedAt = System.currentTimeMillis();
        sameCount = 0;
        lastScreen = "";
        paintBubble();
        toast("بدأت أجمع وأنزّل… اضغط الفقاعة عشان توقف");
        h.postDelayed(tick, 400);
    }

    private void stop(boolean openReview) {
        if (!running) return;
        running = false;
        h.removeCallbacks(tick);
        paintBubble();
        if (!openReview) return;
        if (found.isEmpty()) { toast("ما لقيت أرقام في هذي الصفحة"); return; }
        Intent i = new Intent(this, ReviewActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            String screen = scan();
            paintBubble();
            if (screen.equals(lastScreen)) sameCount++; else sameCount = 0;
            lastScreen = screen;
            if (sameCount >= 3) { toast("وصلت للآخر ✅"); stop(true); return; }
            if (System.currentTimeMillis() - startedAt > MAX_MS) { toast("وقفت بعد 20 دقيقة"); stop(true); return; }
            expandSeeMore();
            scrollDown();
            h.postDelayed(this, STEP_MS);
        }
    };

    /** Roots of the app windows under the bubble (not our own overlay, not the system bars). */
    private List<AccessibilityNodeInfo> appRoots() {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null
                        && !r.getPackageName().toString().equals(getPackageName())) out.add(r);
            }
        } catch (Exception ignored) {}
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) out.add(r);
        }
        return out;
    }

    /** Reads every text on screen, picks out phone numbers and a name for each. Returns a fingerprint of the screen. */
    private String scan() {
        StringBuilder sig = new StringBuilder();
        for (AccessibilityNodeInfo root : appRoots()) {
            String app = root.getPackageName() == null ? currentApp : root.getPackageName().toString();
            ArrayList<String> items = new ArrayList<>();
            collect(root, items, 0);
            for (int i = 0; i < items.size(); i++) {
                String t = items.get(i);
                sig.append(t.length() > 40 ? t.substring(0, 40) : t).append('|');
                Matcher m = NUM.matcher(t);
                while (m.find()) {
                    String raw = m.group().trim();
                    String cn = Num.canon(raw);
                    if (!looksLikePhone(raw, cn) || found.containsKey(cn)) continue;
                    found.put(cn, new Found(cn, raw, guessName(items, i, t), appName(app)));
                }
            }
        }
        return String.valueOf(sig.toString().hashCode());
    }

    private void collect(AccessibilityNodeInfo n, ArrayList<String> out, int depth) {
        if (n == null || depth > 60) return;
        CharSequence t = n.getText(), d = n.getContentDescription();
        if (t != null && t.length() > 0) out.add(t.toString());
        if (d != null && d.length() > 0 && (t == null || !d.toString().equals(t.toString()))) out.add(d.toString());
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, depth + 1);
    }

    static boolean looksLikePhone(String raw, String cn) {
        if (cn.length() < 9 || cn.length() > 15 || Num.isService(cn)) return false;
        String t = raw.replaceAll("[\\s\\-\\.() ‎‏]", "");
        boolean intl = t.startsWith("+") || t.startsWith("00");
        if (cn.startsWith("966")) return cn.length() == 12 && (cn.charAt(3) == '5' || cn.charAt(3) == '1');
        if (cn.startsWith("62")) return cn.length() >= 10 && cn.length() <= 14 && cn.charAt(2) == '8';
        if (cn.startsWith("971") || cn.startsWith("965") || cn.startsWith("974") || cn.startsWith("973")
                || cn.startsWith("968") || cn.startsWith("60") || cn.startsWith("65")) return intl || cn.length() >= 10;
        return intl && cn.length() >= 10;
    }

    /** The poster's name: first line of the same text if it looks like a name, else the nearest name-like text above. */
    private static String guessName(ArrayList<String> items, int at, String text) {
        String[] lines = text.split("[\\n·•|]");
        if (lines.length > 1 && isNameLike(lines[0])) return clean(lines[0]);
        for (int j = at - 1; j >= 0 && j >= at - 25; j--) {
            String c = items.get(j);
            if (isNameLike(c)) return clean(c);
        }
        return "";
    }

    private static boolean isNameLike(String s) {
        String t = clean(s);
        if (t.length() < 2 || t.length() > 35) return false;
        if (t.matches(".*[0-9٠-٩].*") || t.contains("http") || t.contains("@") || t.contains("؟") || t.contains("?")) return false;
        if (UI_WORDS.contains(t.toLowerCase())) return false;
        String[] w = t.split(" ");
        if (w.length > 5) return false;
        int letters = 0;
        for (int i = 0; i < t.length(); i++) if (Character.isLetter(t.charAt(i))) letters++;
        return letters >= t.replace(" ", "").length() * 0.8;
    }

    private static String clean(String s) {
        return s.replaceAll("[\\p{So}\\p{Cn}‎‏]", "").replaceAll("\\s+", " ").trim();
    }

    private static String appName(String pkg) {
        if (pkg == null) return "";
        if (pkg.contains("facebook")) return "فيسبوك";
        if (pkg.contains("whatsapp")) return "واتساب";
        if (pkg.contains("telegram")) return "تيليقرام";
        if (pkg.contains("chrome") || pkg.contains("browser")) return "المتصفح";
        if (pkg.contains("instagram")) return "إنستقرام";
        return pkg;
    }

    /** Opens "See more" on cut posts so their numbers become readable. */
    private void expandSeeMore() {
        int clicks = 0;
        for (AccessibilityNodeInfo root : appRoots()) {
            for (String label : new String[]{"عرض المزيد", "See more", "…المزيد", "... المزيد"}) {
                List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText(label);
                if (hits == null) continue;
                for (AccessibilityNodeInfo n : hits) {
                    if (clicks >= 3) return;
                    CharSequence t = n.getText() == null ? n.getContentDescription() : n.getText();
                    if (t == null || t.toString().trim().length() > label.length() + 3) continue;
                    AccessibilityNodeInfo c = n;
                    for (int k = 0; k < 2 && c != null && !c.isClickable(); k++) c = c.getParent();
                    if (c != null && c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) clicks++;
                }
            }
        }
    }

    private void scrollDown() {
        AccessibilityNodeInfo best = null;
        int bestArea = 0;
        for (AccessibilityNodeInfo root : appRoots()) {
            ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
            stack.add(root);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 4000) {
                AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
                if (n == null) continue;
                if (n.isScrollable()) {
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    int area = r.width() * r.height();
                    if (area > bestArea) { bestArea = area; best = n; }
                }
                for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
            }
        }
        if (best != null && best.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return;
        swipe();
    }

    private void swipe() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float x = dm.widthPixels * 0.5f;
        Path p = new Path();
        p.moveTo(x, dm.heightPixels * 0.75f);
        p.lineTo(x, dm.heightPixels * 0.28f);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 450)).build();
        dispatchGesture(g, null, null);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
