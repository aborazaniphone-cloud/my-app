package com.aborazan.asmaai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Spanned;
import android.text.style.ClickableSpan;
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
import java.util.HashMap;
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
        final String canon, raw; String name; final String app, group;
        Found(String canon, String raw, String name, String app, String group) {
            this.canon = canon; this.raw = raw; this.name = name; this.app = app; this.group = group;
        }
    }

    static CollectorService instance;
    static final LinkedHashMap<String, Found> found = new LinkedHashMap<>();
    /** Title of the group / chat the bubble was started in (read from the top of the screen). */
    static String sourceTitle = "";

    /** One piece of text on screen; link = the author-name kind (clickable or a heading). */
    private static final class Item {
        final String text; final boolean link;
        Item(String text, boolean link) { this.text = text; this.link = link; }
    }

    private static final String[] MORE = {"see more", "عرض المزيد", "قراءة المزيد", "اقرأ المزيد", "read more", "المزيد", "more"};
    private static final HashSet<String> NOT_NAME = new HashSet<>(Arrays.asList(
            "السلام", "عليكم", "مرحبا", "هلا", "للبيع", "بيع", "للتواصل", "التواصل", "تواصل", "متوفر", "متوفره", "متوفرة",
            "سعر", "السعر", "عود", "العود", "دهن", "بخور", "عطر", "واتساب", "واتس", "جوال", "الجوال", "رقم", "الرقم", "اتصال",
            "للطلب", "الطلب", "خاص", "الخاص", "جديد", "جديدة", "عرض", "عروض", "كمية", "جملة", "كيلو", "تولة", "شحن",
            "dijual", "jual", "ready", "stok", "harga", "wa", "hubungi", "call", "contact", "price", "sale", "gaharu",
            "info", "order", "minat", "kirim", "agarwood", "oud", "new", "available"));
    private static final Pattern NAME_IN_TEXT = Pattern.compile(
            "(?:الاسم|الإسم|اسمي|nama saya|nama|name|my name is)\\s*[:：\\-]?\\s*([\\p{L}]+(?:\\s[\\p{L}]+){0,2})"
            + "|((?:Pak|Bapak|Ibu|Bu|Mas|Haji|H\\.|أبو|ابو)\\s+[\\p{L}]{2,20}(?:\\s[\\p{L}]{2,20})?)",
            Pattern.CASE_INSENSITIVE);
    private final HashMap<String, Integer> tried = new HashMap<>();

    private static final int GOLD = 0xFFC9A24A, RED = 0xFFB3412E, GREEN = 0xFF1F3B2D;
    private static final long STEP_MS = 1900, MAX_MS = 20 * 60 * 1000;
    private static final Pattern NUM = Pattern.compile("(?:\\+|00)?[0-9٠-٩۰-۹][0-9٠-٩۰-۹ \\-\\.() ‎‏]{7,20}[0-9٠-٩۰-۹]");
    private static final HashSet<String> UI_WORDS = new HashSet<>(Arrays.asList(
            "أعجبني", "تعليق", "مشاركة", "إرسال", "رد", "متابعة", "انضمام", "عرض المزيد", "المزيد", "عرض الترجمة",
            "like", "comment", "share", "send", "reply", "follow", "join", "see more", "more", "see translation",
            "الكل", "مسؤول", "مشرف", "admin", "moderator", "top contributor", "مساهم بارز", "الآن", "just now",
            "اكتب تعليقًا", "write a comment", "مجموعة عامة", "public group", "منشور", "post",
            "بحث", "البحث", "search", "رجوع", "back", "القائمة", "menu", "الإشعارات", "notifications"));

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
        // No bubble at start-up: it shows only when you press "أظهر الفقاعة" in the app.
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
        bubble.setOnClickListener(v -> {
            if (running) stop(true);
            else if (SendQueue.active()) {
                if (!SendQueue.openNext(this)) toast("خلصت المجموعة ✅");
                else if (!SendQueue.active()) toast("هذا آخر واحد ✅");
            } else start();
        });
        bubble.setOnLongClickListener(v -> {
            if (moved[0]) return false;
            if (SendQueue.active() && !running) {
                SendQueue.stop();
                toast("وقفت الإرسال. تكمل بعدين من أسمائي ← الفقاعة");
                return true;
            }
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

    /** Repaint after the send queue changes (shows "Next 3/40"). */
    void refresh() { h.post(this::paintBubble); }

    private void paintBubble() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        boolean sending = !running && SendQueue.active();
        g.setColor(running ? RED : sending ? 0xFF2F8F5B : GOLD);
        g.setStroke(dp(3), GREEN);
        bubble.setBackground(g);
        bubble.setTextColor(running || sending ? 0xFFFFFFFF : 0xFF1B1B1B);
        if (sending) {
            int next = SendQueue.nextIndex(null);
            bubble.setText("التالي\n" + (next + 1) + "/" + SendQueue.people.size());
        } else {
            bubble.setText(running ? "⏹\n" + found.size() : "جمع\n" + (found.isEmpty() ? "📞" : String.valueOf(found.size())));
        }
    }

    // ------------------------------------------------------------------ collecting

    private void start() {
        running = true;
        startedAt = System.currentTimeMillis();
        sameCount = 0;
        lastScreen = "";
        tried.clear();
        sourceTitle = screenTitle();
        paintBubble();
        toast("بدأت أجمع" + (sourceTitle.isEmpty() ? "" : " من: " + sourceTitle) + " … اضغط الفقاعة عشان توقف");
        h.postDelayed(tick, 400);
    }

    private void stop(boolean openReview) {
        if (!running) return;
        running = false;
        h.removeCallbacks(tick);
        h.removeCallbacks(readAndScroll);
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
            int opened = expandSeeMore();
            h.postDelayed(readAndScroll, opened > 0 ? 1000 : 0);
        }
    };

    private final Runnable readAndScroll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            String screen = scan();
            paintBubble();
            if (screen.equals(lastScreen)) sameCount++; else sameCount = 0;
            lastScreen = screen;
            if (sameCount >= 3) { toast("وصلت للآخر ✅"); stop(true); return; }
            if (System.currentTimeMillis() - startedAt > MAX_MS) { toast("وقفت بعد 20 دقيقة"); stop(true); return; }
            scrollDown();
            h.postDelayed(tick, STEP_MS);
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
            ArrayList<Item> items = new ArrayList<>();
            collect(root, items, 0);
            for (int i = 0; i < items.size(); i++) {
                String t = items.get(i).text;
                sig.append(t.length() > 40 ? t.substring(0, 40) : t).append('|');
                Matcher m = NUM.matcher(t);
                while (m.find()) {
                    String raw = m.group().trim();
                    String cn = Num.canon(raw);
                    if (!looksLikePhone(raw, cn)) continue;
                    Found old = found.get(cn);
                    if (old != null) {
                        if (old.name.isEmpty()) old.name = guessName(items, i, t);
                        continue;
                    }
                    found.put(cn, new Found(cn, raw, guessName(items, i, t), appName(app), sourceTitle));
                }
            }
        }
        return String.valueOf(sig.toString().hashCode());
    }

    private void collect(AccessibilityNodeInfo n, ArrayList<Item> out, int depth) {
        if (n == null || depth > 60) return;
        CharSequence t = n.getText(), d = n.getContentDescription();
        AccessibilityNodeInfo par = n.getParent();
        boolean link = n.isClickable() || n.isHeading() || (par != null && par.isClickable() && par.getChildCount() <= 3);
        if (t != null && t.length() > 0) out.add(new Item(t.toString(), link));
        if (d != null && d.length() > 0 && (t == null || !d.toString().equals(t.toString()))) out.add(new Item(d.toString(), link));
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, depth + 1);
    }

    static boolean looksLikePhone(String raw, String cn) {
        if (cn.length() < 9 || cn.length() > 15 || Num.isService(cn)) return false;
        String t = raw.replaceAll("[\\s\\-\\.()\u00A0\u200E\u200F]", "");
        boolean intl = t.startsWith("+") || t.startsWith("00");
        if (cn.startsWith("966")) return cn.length() == 12 && (cn.charAt(3) == '5' || cn.charAt(3) == '1');
        if (cn.startsWith("62")) return cn.length() >= 10 && cn.length() <= 14 && cn.charAt(2) == '8';
        if (cn.startsWith("971") || cn.startsWith("965") || cn.startsWith("974") || cn.startsWith("973")
                || cn.startsWith("968") || cn.startsWith("60") || cn.startsWith("65")) return intl || cn.length() >= 10;
        return intl && cn.length() >= 10;
    }

    /**
     * Best guess of the real name, in this order:
     * WhatsApp "~Name" next to the number → "Name: …" / "Pak …" inside the text → first line of the same post
     * → the nearest author-style (clickable) name above → the nearest plain name-like text just above.
     */
    private static String guessName(ArrayList<Item> items, int at, String text) {
        for (int j = Math.max(0, at - 3); j <= Math.min(items.size() - 1, at + 3); j++) {
            String c = items.get(j).text.trim();
            if (c.startsWith("~")) {
                String n = clean(c.substring(1));
                if (isNameLike(n)) return n;
            }
        }
        Matcher m = NAME_IN_TEXT.matcher(text);
        while (m.find()) {
            String n = clean(m.group(1) != null ? m.group(1) : m.group(2));
            if (isNameLike(n)) return n;
        }
        String[] lines = text.split("[\\n·•|،,]");
        if (lines.length > 1 && isNameLike(lines[0])) return clean(lines[0]);
        for (int j = at - 1; j >= 0 && j >= at - 25; j--) {
            Item c = items.get(j);
            if (c.link && isNameLike(c.text)) return clean(c.text);
        }
        for (int j = at - 1; j >= 0 && j >= at - 6; j--) {
            String c = items.get(j).text;
            if (isNameLike(c)) return clean(c);
        }
        return "";
    }

    private static boolean isNameLike(String s) {
        String t = clean(s);
        if (t.length() < 2 || t.length() > 35) return false;
        if (t.matches(".*[0-9٠-٩].*") || t.contains("http") || t.contains("@") || t.contains("؟") || t.contains("?")
                || t.contains(":") || t.contains("!")) return false;
        if (UI_WORDS.contains(t.toLowerCase())) return false;
        String[] w = t.split(" ");
        if (w.length > 4) return false;
        for (String x : w) if (NOT_NAME.contains(x.toLowerCase()) || NOT_NAME.contains(x.replace("ال", ""))) return false;
        int letters = 0;
        for (int i = 0; i < t.length(); i++) if (Character.isLetter(t.charAt(i))) letters++;
        return letters >= t.replace(" ", "").length() * 0.85;
    }

    /** Group or chat name from the top of the screen (WhatsApp header, Facebook group title…). */
    private String screenTitle() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        for (AccessibilityNodeInfo root : appRoots()) {
            String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
            if (pkg.contains("whatsapp")) {
                List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(pkg + ":id/conversation_contact_name");
                if (l != null && !l.isEmpty() && l.get(0).getText() != null) return clean(l.get(0).getText().toString());
            }
            String best = "";
            int bestTop = Integer.MAX_VALUE;
            ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
            stack.add(root);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
                if (n == null) continue;
                CharSequence t = n.getText();
                if (t != null) {
                    String c = clean(t.toString());
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (c.length() >= 3 && c.length() <= 60 && !c.contains("http") && !UI_WORDS.contains(c.toLowerCase())
                            && r.top > dm.heightPixels * 0.03 && r.top < dm.heightPixels * 0.25 && r.top < bestTop) {
                        best = c;
                        bestTop = r.top;
                    }
                }
                for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
            }
            if (!best.isEmpty()) return best;
        }
        return "";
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

    /** Opens every "See more / المزيد" on screen. Returns how many it opened. */
    private int expandSeeMore() {
        int opened = 0;
        for (AccessibilityNodeInfo root : appRoots()) {
            ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
            stack.add(root);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 4000 && opened < 15) {
                AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
                if (n == null) continue;
                for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
                CharSequence t = n.getText();
                if (t == null) t = n.getContentDescription();
                if (t == null || t.length() == 0) continue;
                int[] hit = moreAt(t.toString());
                if (hit == null) continue;
                String key = t.length() > 60 ? t.subSequence(0, 60).toString() : t.toString();
                int tries = tried.containsKey(key) ? tried.get(key) : 0;
                if (tries >= 2) continue;
                tried.put(key, tries + 1);
                if (openMore(n, t, hit[0], hit[1])) opened++;
            }
        }
        return opened;
    }

    /** Where "see more" sits in the text: {start, length}, only if it is the whole text or at its very end. */
    private static int[] moreAt(String text) {
        String low = text.toLowerCase();
        String trimmed = low.trim();
        for (String m : MORE) {
            int i = low.lastIndexOf(m);
            if (i < 0) continue;
            boolean whole = trimmed.equals(m) || trimmed.equals("… " + m) || trimmed.equals("..." + m) || trimmed.equals("…" + m);
            boolean atEnd = i + m.length() >= low.replaceAll("\\s+$", "").length() - 1;
            boolean ownWord = i == 0 || !Character.isLetter(low.charAt(i - 1));
            if ((whole || (atEnd && text.length() > m.length() + 15)) && ownWord) return new int[]{i, m.length()};
        }
        return null;
    }

    private boolean openMore(AccessibilityNodeInfo n, CharSequence t, int start, int len) {
        // 1) The link inside the text itself (how Facebook and WhatsApp put it).
        if (t instanceof Spanned) {
            ClickableSpan[] spans = ((Spanned) t).getSpans(0, t.length(), ClickableSpan.class);
            for (ClickableSpan sp : spans) {
                int s0 = ((Spanned) t).getSpanStart(sp), s1 = ((Spanned) t).getSpanEnd(sp);
                if (s1 > start && s0 < start + len) {
                    try { sp.onClick(null); return true; } catch (Exception ignored) {}
                }
            }
        }
        // 2) Tap exactly on the words, using where the app says those letters are drawn.
        try {
            List<String> keys = n.getAvailableExtraData();
            if (keys != null && keys.contains(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)) {
                Bundle args = new Bundle();
                args.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, start);
                args.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, len);
                if (n.refreshWithExtraData(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, args)) {
                    Parcelable[] rs = n.getExtras().getParcelableArray(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY);
                    if (rs != null) for (Parcelable p : rs) {
                        if (p instanceof RectF && !((RectF) p).isEmpty()) {
                            RectF r = (RectF) p;
                            tap(r.centerX(), r.centerY());
                            return true;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        // 3) A small "See more" button on its own.
        if (t.length() <= len + 4) {
            AccessibilityNodeInfo c = n;
            for (int k = 0; k < 2 && c != null && !c.isClickable(); k++) c = c.getParent();
            if (c != null && c.isClickable()) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        // 4) Last try: tap the end of the text box, where "See more" is drawn.
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        if (b.height() > 0 && b.bottom < dm.heightPixels * 0.92 && b.top > dm.heightPixels * 0.08) {
            boolean rtl = t.toString().matches("(?s).*[\\u0600-\\u06FF].*") && start > 0
                    && t.toString().substring(start).matches("(?s).*[\\u0600-\\u06FF].*");
            float x = rtl ? b.left + b.width() * 0.12f : b.right - b.width() * 0.12f;
            tap(x, b.bottom - Math.min(b.height() / 2f, 30));
            return true;
        }
        return false;
    }

    private void tap(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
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
