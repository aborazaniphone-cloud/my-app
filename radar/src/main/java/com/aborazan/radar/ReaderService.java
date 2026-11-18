package com.aborazan.radar;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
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
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.aborazan.radar.Ui.*;

/**
 * Reading bubble for groups that block "Export chat": open the group, tap the bubble, pick a period;
 * it scrolls the chat up by itself and saves every message it sees into the radar.
 * Shows only when you turn it on from the app — never at start-up, never in the background.
 */
public class ReaderService extends AccessibilityService {
    static ReaderService instance;

    private WindowManager wm;
    private TextView bubble;
    private View panel;
    private WindowManager.LayoutParams lp;
    private final Handler h = new Handler(Looper.getMainLooper());

    private boolean reading;
    private String group = "", pkg = "";
    private long cutoff;
    private int scrolls, still;
    /** What's been read so far, top (oldest) to bottom: "D|divider text" or "M|sender|time|text". */
    private final ArrayList<String> seq = new ArrayList<>();

    @Override protected void onServiceConnected() { wm = (WindowManager) getSystemService(WINDOW_SERVICE); instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
    @Override public boolean onUnbind(Intent i) { hide(); instance = null; return super.onUnbind(i); }

    private int px(float v) { return dp(this, v); }

    // ------------------------------------------------------------------ bubble

    boolean shown() { return bubble != null; }

    void show() {
        if (bubble != null || wm == null) return;
        bubble = new TextView(this);
        bubble.setGravity(Gravity.CENTER);
        bubble.setTextSize(13);
        paint();
        lp = new WindowManager.LayoutParams(px(60), px(60), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = px(10);
        lp.y = px(260);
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
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> {
            if (reading) finish(true);
            else if (panel == null) choose();
            else closePanel();
        });
        bubble.setOnLongClickListener(v -> {
            if (moved[0]) return false;
            if (reading) finish(true);
            hide();
            toast("انخفت. ترجعها من الرادار ← الجروبات");
            return true;
        });
        try { wm.addView(bubble, lp); } catch (Exception e) { bubble = null; }
    }

    void hide() {
        closePanel();
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; }
    }

    private void paint() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(reading ? OK : GOLD);
        g.setStroke(px(3), GREEN);
        bubble.setBackground(g);
        bubble.setTextColor(reading ? WHITE : INK);
        bubble.setText(reading ? "📖\n" + count() : "📡\nاقرأ");
    }

    private int count() {
        int n = 0;
        for (String s : seq) if (s.startsWith("M|")) n++;
        return n;
    }

    // ------------------------------------------------------------------ choose the period

    private void choose() {
        AccessibilityNodeInfo r = waRoot();
        String title = r == null ? "" : chatTitle(r);
        if (title.isEmpty()) { toast("افتح الجروب في الواتساب أول، وبعدين اضغط الفقاعة"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 18));
        box.setElevation(px(12));
        box.setPadding(px(14), px(12), px(14), px(12));
        box.addView(tv(this, "📡 أقرأ جروب: " + title, 16, INK, true));
        box.addView(tv(this, "كم ترجع لورا؟ لا تلمس الشاشة وهي تقرأ.", 13, MUTED, false));
        int[] days = {1, 2, 3, 7};
        String[] names = {"اليوم", "يومين", "3 أيام", "أسبوع"};
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, px(10), 0, 0);
        for (int i = 0; i < days.length; i++) {
            final int d = days[i];
            android.widget.Button b = button(this, names[i], GOLD, INK, v -> { closePanel(); start(title, d); });
            b.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, px(44), 1);
            p.setMargins(px(2), 0, px(2), 0);
            row.addView(b, p);
        }
        box.addView(row);
        box.addView(button(this, "إلغاء", GREEN2, 0xFFF3E9D2, v -> closePanel()), full(this, 40, 8));
        DisplayMetrics dm = getResources().getDisplayMetrics();
        WindowManager.LayoutParams p = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.9), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        panel = box;
        try { wm.addView(panel, p); } catch (Exception e) { panel = null; }
    }

    private void closePanel() {
        if (panel != null) { try { wm.removeView(panel); } catch (Exception ignored) {} panel = null; }
    }

    // ------------------------------------------------------------------ reading

    private void start(String title, int days) {
        group = title;
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        k.add(Calendar.DAY_OF_MONTH, -(days - 1));
        cutoff = k.getTimeInMillis();
        seq.clear();
        scrolls = 0; still = 0;
        reading = true;
        paint();
        toast("أقرأ… اضغط الفقاعة عشان توقف");
        h.postDelayed(step, 600);
    }

    private final Runnable step = new Runnable() {
        @Override public void run() {
            if (!reading) return;
            AccessibilityNodeInfo r = waRoot();
            if (r == null || !group.equals(chatTitle(r))) { finish(true); return; }
            int before = seq.size();
            merge(screen(r));
            paint();
            still = seq.size() == before ? still + 1 : 0;
            if (reachedCutoff() || still >= 4 || ++scrolls > 400) { finish(true); return; }
            scrollUp(r);
            h.postDelayed(this, 900);
        }
    };

    private void finish(boolean save) {
        reading = false;
        h.removeCallbacks(step);
        paint();
        if (!save) return;
        String text = toExport();
        if (text.isEmpty()) { toast("ما قريت رسائل"); return; }
        try {
            int added = Chats.addText(this, group, text);
            toast("✅ " + group + ": انضاف " + added + " رسالة للرادار");
        } catch (Exception e) {
            toast("ما انحفظت: " + e.getMessage());
        }
    }

    private AccessibilityNodeInfo waRoot() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && r.getPackageName().toString().startsWith("com.whatsapp")) {
                    pkg = r.getPackageName().toString();
                    return r;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String chatTitle(AccessibilityNodeInfo r) {
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(pkg + ":id/conversation_contact_name");
        if (l != null && !l.isEmpty() && l.get(0).getText() != null) return l.get(0).getText().toString().trim();
        return "";
    }

    private AccessibilityNodeInfo messageList(AccessibilityNodeInfo r) {
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(pkg + ":id/conversation_list");
        if (l != null && !l.isEmpty()) return l.get(0);
        l = r.findAccessibilityNodeInfosByViewId("android:id/list");
        if (l != null && !l.isEmpty()) return l.get(0);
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

    private void scrollUp(AccessibilityNodeInfo r) {
        AccessibilityNodeInfo list = messageList(r);
        if (list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect b = new Rect(0, (int) (dm.heightPixels * 0.2), dm.widthPixels, (int) (dm.heightPixels * 0.8));
        if (list != null) list.getBoundsInScreen(b);
        Path p = new Path();
        p.moveTo(b.exactCenterX(), b.top + b.height() * 0.2f);
        p.lineTo(b.exactCenterX(), b.top + b.height() * 0.85f);
        dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 400)).build(), null, null);
    }

    // ------------------------------------------------------------------ what's on screen

    private static final Pattern TIME = Pattern.compile("^(\\d{1,2}):(\\d{2})\\s*([AaPp]\\.?\\s?[Mm]\\.?|ص|م)?$");

    /** The rows on screen, top to bottom, as sequence keys. */
    private ArrayList<String> screen(AccessibilityNodeInfo r) {
        ArrayList<String> out = new ArrayList<>();
        AccessibilityNodeInfo list = messageList(r);
        if (list == null) return out;
        for (int i = 0; i < list.getChildCount(); i++) {
            AccessibilityNodeInfo row = list.getChild(i);
            if (row == null) continue;
            ArrayList<AccessibilityNodeInfo> texts = new ArrayList<>();
            collect(row, texts, 0);
            String body = "", sender = "", time = "", divider = "";
            boolean mine = false;
            for (AccessibilityNodeInfo n : texts) {
                String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
                CharSequence cs = n.getText() != null ? n.getText() : n.getContentDescription();
                if (cs == null) continue;
                String t = Chats.clean(cs.toString()).trim();
                if (t.isEmpty()) continue;
                String low = t.toLowerCase();
                if (id.contains("status") || low.equals("read") || low.equals("delivered") || low.equals("sent")
                        || t.equals("مقروءة") || t.equals("تم التسليم") || t.equals("مُرسلة") || t.equals("تم الإرسال")) { mine = true; continue; }
                if (id.contains("date_divider") || id.contains("conversation_row_date") || isDivider(t)) { divider = t; continue; }
                if (id.endsWith(":id/date") || TIME.matcher(t).matches()) { time = t; continue; }
                if (id.contains("name_in_group") || (sender.isEmpty() && t.startsWith("~"))) { sender = t.replaceFirst("^~\\s*", ""); continue; }
                if (id.contains("message_text") || id.contains("caption")) { body = t; continue; }
                if (t.length() > body.length() && !id.contains("forwarded") && !id.contains("quoted")) body = t;
            }
            if (!divider.isEmpty() && body.isEmpty() && time.isEmpty()) { out.add("D|" + divider); continue; }
            if (body.isEmpty()) body = divider; // a short message like "الخميس" with a time is a message, not a date
            if (body.isEmpty() || time.isEmpty()) continue;
            out.add("M|" + (mine ? "أنا" : sender) + "|" + time + "|" + body.replace('\n', ' '));
        }
        return out;
    }

    private void collect(AccessibilityNodeInfo n, ArrayList<AccessibilityNodeInfo> out, int depth) {
        if (n == null || depth > 12) return;
        if ((n.getText() != null && n.getText().length() > 0) || (n.getContentDescription() != null && n.getChildCount() == 0)) out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, depth + 1);
    }

    /** Puts a new screen (which sits above what we have) in front, skipping the overlap. */
    private void merge(ArrayList<String> s) {
        if (s.isEmpty()) return;
        if (seq.isEmpty()) { seq.addAll(s); return; }
        int best = 0;
        for (int k = Math.min(s.size(), seq.size()); k >= 1; k--) {
            boolean ok = true;
            for (int j = 0; j < k && ok; j++) ok = s.get(s.size() - k + j).equals(seq.get(j));
            if (ok) { best = k; break; }
        }
        if (best == s.size()) return; // nothing new
        seq.addAll(0, s.subList(0, s.size() - best));
    }

    // ------------------------------------------------------------------ dates

    private static final String[] EN_M = {"january", "february", "march", "april", "may", "june", "july", "august", "september",
            "october", "november", "december"};
    private static final String[] AR_M = {"يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر",
            "أكتوبر", "نوفمبر", "ديسمبر"};
    private static final String[][] WEEK = {{"sunday", "الأحد", "الاحد"}, {"monday", "الاثنين", "الإثنين"}, {"tuesday", "الثلاثاء"},
            {"wednesday", "الأربعاء", "الاربعاء"}, {"thursday", "الخميس"}, {"friday", "الجمعة"}, {"saturday", "السبت"}};

    private static boolean isDivider(String t) { return t.length() < 40 && dayOf(t) > 0; }

    /** Start of the day a divider stands for, or 0 if it isn't a date. */
    static long dayOf(String raw) {
        String t = raw.toLowerCase(Locale.ROOT).replace(",", " ").replaceAll("\\s+", " ").trim();
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (t.equals("today") || t.equals("اليوم")) return k.getTimeInMillis();
        if (t.equals("yesterday") || t.equals("أمس") || t.equals("امس") || t.equals("البارحة")) { k.add(Calendar.DAY_OF_MONTH, -1); return k.getTimeInMillis(); }
        for (int w = 0; w < WEEK.length; w++)
            for (String n : WEEK[w]) if (t.equals(n)) {
                for (int back = 1; back <= 7; back++) {
                    k.add(Calendar.DAY_OF_MONTH, -1);
                    if (k.get(Calendar.DAY_OF_WEEK) == w + 1) return k.getTimeInMillis();
                }
            }
        Matcher m = Pattern.compile("^(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{2,4})$").matcher(t);
        if (m.matches()) {
            int y = Integer.parseInt(m.group(3));
            k.set(y < 100 ? 2000 + y : y, Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(1)));
            return k.getTimeInMillis();
        }
        int month = -1, day = -1, year = k.get(Calendar.YEAR);
        for (String part : t.split(" ")) {
            for (int i = 0; i < 12; i++) if (part.equals(EN_M[i]) || part.equals(AR_M[i]) || part.equals(AR_M[i].replace('أ', 'ا'))) month = i;
            if (part.matches("\\d{1,2}")) day = Integer.parseInt(part);
            if (part.matches("\\d{4}")) year = Integer.parseInt(part);
        }
        if (month >= 0 && day > 0) { k.set(year, month, day); return k.getTimeInMillis(); }
        return 0;
    }

    private boolean reachedCutoff() {
        for (String s : seq) if (s.startsWith("D|")) {
            long d = dayOf(s.substring(2));
            if (d > 0 && d < cutoff) return true;
        }
        return false;
    }

    /** The read messages as WhatsApp-export lines ("18/11/2026, 14:37 - Sender: text"), only inside the period. */
    private String toExport() {
        StringBuilder b = new StringBuilder();
        long day = 0;
        String lastSender = "";
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy", Locale.US);
        for (String s : seq) {
            if (s.startsWith("D|")) { day = dayOf(s.substring(2)); continue; }
            String[] p = s.split("\\|", 4);
            if (p.length < 4 || day == 0 || day < cutoff) continue;
            String sender = p[1].isEmpty() ? lastSender : p[1];
            if (sender.isEmpty()) sender = "؟";
            lastSender = sender;
            Matcher m = TIME.matcher(p[2]);
            if (!m.matches()) continue;
            int hr = Integer.parseInt(m.group(1));
            String ap = m.group(3) == null ? "" : m.group(3).toLowerCase().replace(".", "").replace(" ", "");
            if ((ap.equals("pm") || ap.equals("م")) && hr < 12) hr += 12;
            if ((ap.equals("am") || ap.equals("ص")) && hr == 12) hr = 0;
            b.append(f.format(new java.util.Date(day))).append(", ").append(String.format(Locale.US, "%02d:%s", hr, m.group(2)))
                    .append(" - ").append(sender).append(": ").append(p[3]).append('\n');
        }
        return b.toString().trim();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
