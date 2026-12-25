package com.aborazan.shop;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import static com.aborazan.shop.Ui.*;

/** The 🛍️ bubble: shows only inside WhatsApp; pick items and they go into the open chat. */
public class ShopBubble extends AccessibilityService {
    private WindowManager wm;
    private TextView bubble;
    private View panel;
    private WindowManager.LayoutParams lp;
    private String waPkg = "";
    private static ShopBubble instance;
    private final Handler h = new Handler(Looper.getMainLooper());
    private int tries;

    static boolean on() { return instance != null; }

    /** A person's chat is opening with the offer: press Send when it's there. */
    static void sendSoon() {
        ShopBubble b = instance;
        if (b == null) return;
        b.h.post(() -> {
            Publish.sending = true;
            b.presses = 0;
            b.sendTries = 0;
            b.h.postDelayed(b.send, 2000);
        });
    }

    @Override
    protected void onServiceConnected() { wm = (WindowManager) getSystemService(WINDOW_SERVICE); instance = this; }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        boolean wa = p.equals(Data.WA) || p.equals(Data.WAB);
        if (wa && Publish.selecting) { h.removeCallbacks(pick); h.postDelayed(pick, 700); }
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (wa) {
            waPkg = p;
            if (shouldShow()) { showBubble(); paintBubble(); } else hideAll();
            if (collecting) { h.removeCallbacks(collect); h.postDelayed(collect, 600); }
            return;
        }
        if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.contains("inputmethod")
                || p.contains("keyboard") || p.contains("honeyboard") || p.equals("android")) return;
        hiddenForNow = false;
        hideAll();
    }

    /** Hidden "until I leave WhatsApp" — back next time WhatsApp opens. */
    private boolean hiddenForNow;

    /** The user can hide the bubble; it still comes back by itself while an offer is being posted to groups. */
    private boolean shouldShow() {
        if (Publish.selecting || Publish.active(this) || dStage != D_OFF || cStage != C_OFF) return true;
        return Data.prefs(this).getBoolean("bubbleShow", true) && !hiddenForNow;
    }

    @Override public void onInterrupt() {}

    @Override
    public boolean onUnbind(Intent i) { hideAll(); instance = null; return super.onUnbind(i); }

    // ------------------------------------------------------------------ forwarding from your own chat
    //
    // 1) the offer is shared to your own number and Send is pressed;
    // 2) the bubble waits in your chat until those messages are fully uploaded (no ⏱, no progress circle);
    // 3) each round: open your chat, long-press the offer, tick the rest of it, ↪️ forward, then tick the groups.

    private static final int F_OFF = 0, F_SEND = 1, F_UPLOAD = 2, F_SELECT = 3;
    private int fStage, fSub, fRows, fTries, fPresses, fStable, fPicked;
    private long fUntil;
    private boolean fLoggedWait;

    static boolean fwdBusy() { ShopBubble b = instance; return b != null && b.fStage != F_OFF; }

    static void fwdStop() {
        ShopBubble b = instance;
        if (b == null) return;
        b.h.post(() -> { b.fStage = F_OFF; b.h.removeCallbacks(b.fwd); });
    }

    /** Step 1: the share to your own number is opening now. */
    static void fwdSelf(int rows) {
        ShopBubble b = instance;
        if (b == null) return;
        b.h.post(() -> {
            b.fStage = F_SEND; b.fRows = rows; b.fTries = 0; b.fPresses = 0; b.fStable = 0; b.fLoggedWait = false;
            b.fUntil = System.currentTimeMillis() + 5 * 60_000;
            b.h.removeCallbacks(b.fwd);
            b.h.postDelayed(b.fwd, 2500);
        });
    }

    /** Step 3: forward the offer from your chat to this round's groups (Publish.batch). */
    static void fwdRound(int rows) {
        ShopBubble b = instance;
        if (b == null) return;
        b.h.post(() -> {
            b.fStage = F_SELECT; b.fSub = 0; b.fRows = rows; b.fTries = 0; b.fStable = 0;
            b.fUntil = System.currentTimeMillis() + 90_000;
            b.openOwnChat();
            b.h.removeCallbacks(b.fwd);
            b.h.postDelayed(b.fwd, 2000);
        });
    }

    private void openOwnChat() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://api.whatsapp.com/send?phone=" + Publish.myNum(this)))
                    .setPackage(Data.waPkg(this)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) { Journal.w(this, "❌ ما انفتحت محادثتك: " + ex); }
    }

    /** Stops forwarding; when the groups of this round were already marked, they go back to the list. */
    private void fwdFail(String why, boolean unmark) {
        fStage = F_OFF;
        h.removeCallbacks(fwd);
        if (unmark) {
            Data.Entry e = Publish.post(this);
            if (e != null) { e.doneGroups.removeAll(Publish.round); Data.put(this, Data.POSTS, e); }
        }
        Journal.w(this, "❌ " + why + " — وقفت");
        Publish.stop(this);
        paintBubble();
        toast(why + " — وقفت");
    }

    private boolean inChat(AccessibilityNodeInfo r) {
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + ":id/entry");
        return l != null && !l.isEmpty();
    }

    private static AccessibilityNodeInfo byIdSuffix(AccessibilityNodeInfo n, String suffix) {
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(n);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 400) {
            AccessibilityNodeInfo c = stack.remove(stack.size() - 1);
            if (c == null) continue;
            String id = c.getViewIdResourceName();
            if (id != null && id.endsWith(suffix)) return c;
            for (int i = 0; i < c.getChildCount(); i++) stack.add(c.getChild(i));
        }
        return null;
    }

    /** The chat's message list (WhatsApp's own list, else the biggest scrolling view). */
    private AccessibilityNodeInfo messageList(AccessibilityNodeInfo r) {
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId("android:id/list");
        if (l != null) for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser()) return n;
        return biggestScrollable(r);
    }

    /**
     * The offer at the bottom of your chat: the last sent messages that carry the same time as the very last one,
     * at most rows+1 (photos/videos, and maybe the words on their own). Bottom first.
     */
    private ArrayList<AccessibilityNodeInfo> offerRows(AccessibilityNodeInfo r, int rows) {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        AccessibilityNodeInfo list = messageList(r);
        if (list == null) return out;
        String time = null;
        for (int i = list.getChildCount() - 1; i >= 0 && out.size() < rows + 1; i--) {
            AccessibilityNodeInfo row = list.getChild(i);
            if (row == null) continue;
            AccessibilityNodeInfo st = byIdSuffix(row, ":id/status"), dt = byIdSuffix(row, ":id/date");
            if (st == null || dt == null || dt.getText() == null) { if (out.isEmpty()) continue; else break; }
            String t = dt.getText().toString().trim();
            if (time == null) time = t;
            if (!t.equals(time)) break;
            out.add(row);
        }
        return out;
    }

    /** Still uploading: a progress circle, a ⏱ (pending) tick, or a retry button in the row. */
    private static boolean uploading(AccessibilityNodeInfo row) {
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(row);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 400) {
            AccessibilityNodeInfo c = stack.remove(stack.size() - 1);
            if (c == null) continue;
            CharSequence cls = c.getClassName();
            if (cls != null && cls.toString().contains("ProgressBar") && c.isVisibleToUser()) return true;
            String id = c.getViewIdResourceName() == null ? "" : c.getViewIdResourceName();
            String d = (c.getContentDescription() == null ? "" : c.getContentDescription().toString()) + " "
                    + (c.getText() == null ? "" : c.getText().toString());
            d = d.toLowerCase();
            if (id.endsWith(":id/status") && (d.contains("pending") || d.contains("انتظار") || d.contains("قيد"))) return true;
            if (d.contains("retry") || d.contains("إعادة المحاولة") || d.contains("cancel") || d.contains("إلغاء")) return true;
            for (int i = 0; i < c.getChildCount(); i++) stack.add(c.getChild(i));
        }
        return false;
    }

    /** Every WhatsApp window on screen (the chat, and pop-ups like the emoji bar over it). */
    private ArrayList<AccessibilityNodeInfo> waRoots() {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && r.getPackageName().toString().startsWith("com.whatsapp")) out.add(r);
            }
        } catch (Exception ignored) {}
        if (out.isEmpty()) { AccessibilityNodeInfo r = getRootInActiveWindow(); if (r != null) out.add(r); }
        return out;
    }

    private static final String[] FWD_WORDS = {"forward", "إعادة توجيه", "إعادة التوجيه", "توجيه", "تحويل"};

    private static boolean saysForward(AccessibilityNodeInfo n) {
        String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName().toLowerCase();
        if (id.contains("forward")) return true;
        CharSequence d = n.getContentDescription();
        if (d == null) d = n.getText();
        if (d == null || n.isEditable()) return false;
        String t = d.toString().trim().toLowerCase();
        for (String w : FWD_WORDS) if (t.equals(w) || t.startsWith(w + " ")) return true;
        return false;
    }

    /** The round ↪️ WhatsApp puts beside a photo/video: one tap opens "Forward to…" for that message. */
    private AccessibilityNodeInfo quickForward(AccessibilityNodeInfo row) {
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(row);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 400) {
            AccessibilityNodeInfo c = stack.remove(stack.size() - 1);
            if (c == null) continue;
            if (c.isVisibleToUser() && saysForward(c)) return c;
            for (int i = 0; i < c.getChildCount(); i++) stack.add(c.getChild(i));
        }
        return null;
    }

    /** ↪️ in the selection bar, looked for in every WhatsApp window; else under ⋮. */
    private AccessibilityNodeInfo forwardAnywhere() {
        for (AccessibilityNodeInfo r : waRoots()) {
            AccessibilityNodeInfo f = forwardButton(r);
            if (f != null) return f;
        }
        return null;
    }

    private AccessibilityNodeInfo moreButton() {
        for (AccessibilityNodeInfo r : waRoots()) {
            for (String w : new String[]{"More options", "خيارات إضافية", "المزيد من الخيارات", "المزيد"}) {
                List<AccessibilityNodeInfo> f = r.findAccessibilityNodeInfosByText(w);
                if (f == null) continue;
                for (AccessibilityNodeInfo n : f) {
                    CharSequence d = n.getContentDescription();
                    if (d != null && d.toString().trim().equalsIgnoreCase(w) && n.isVisibleToUser()) return n;
                }
            }
        }
        return null;
    }

    private void tap(AccessibilityNodeInfo n) {
        if (!clickable(n).performAction(AccessibilityNodeInfo.ACTION_CLICK)) tapOn(n);
    }

    /** "Forward to…" is opening: hand over to the group picker. */
    private void toPicker() {
        fStage = F_OFF;
        query = 0; tries = 0; scrolls = 0; typed = -1; settleSig = "";
        Publish.deadline = System.currentTimeMillis() + 25_000;
        Publish.selecting = true; pasteWarned = false;
        h.removeCallbacks(pick);
        h.postDelayed(pick, 1500);
    }

    private AccessibilityNodeInfo forwardButton(AccessibilityNodeInfo r) {
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + ":id/menuitem_forward");
        if (l != null) for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser()) return n;
        for (String w : new String[]{"Forward", "إعادة توجيه", "إعادة التوجيه", "تحويل", "توجيه"}) {
            List<AccessibilityNodeInfo> f = r.findAccessibilityNodeInfosByText(w);
            if (f == null) continue;
            for (AccessibilityNodeInfo n : f) {
                CharSequence d = n.getContentDescription();
                if (d != null && d.toString().trim().equalsIgnoreCase(w) && n.isVisibleToUser() && !n.isEditable()) return n;
            }
        }
        return null;
    }

    private void longPress(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo c = n;
        while (c != null && !c.isLongClickable()) c = c.getParent();
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return;
        android.graphics.Rect b = new android.graphics.Rect();
        n.getBoundsInScreen(b);
        if (b.isEmpty()) return;
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(b.exactCenterX(), b.exactCenterY());
        dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, 900)).build(), null, null);
    }

    private final Runnable fwd = new Runnable() {
        @Override public void run() {
            if (fStage == F_OFF) return;
            if (System.currentTimeMillis() > fUntil) {
                if (fStage == F_SELECT) fwdFail("ما قدرت أحوّل العرض من محادثتك", true);
                else fwdFail("ما اكتمل رفع العرض لرقمك (النت ضعيف؟)", false);
                return;
            }
            AccessibilityNodeInfo r = waRoot();
            if (r == null) { h.postDelayed(this, 1000); return; }

            if (fStage == F_SEND) {
                AccessibilityNodeInfo btn = sendButton(r);
                // A second press only if we're still on the preview (the first didn't take) — never a second copy in the chat.
                if (btn != null && (fPresses == 0 || (fPresses < 2 && !inChat(r)))) {
                    Journal.w(ShopBubble.this, "📤 ضغطت إرسال لرقمي (" + (fPresses + 1) + ")");
                    if (!clickable(btn).performAction(AccessibilityNodeInfo.ACTION_CLICK)) tapOn(btn);
                    fPresses++;
                    h.postDelayed(this, 1800);
                    return;
                }
                if (fPresses > 0 || ++fTries > 12) {
                    if (fPresses == 0) { fwdFail("ما لقيت زر الإرسال لرقمك", false); return; }
                    fStage = F_UPLOAD; fTries = 0; fStable = 0;
                }
                h.postDelayed(this, 1200);
                return;
            }

            if (fStage == F_SELECT && fSub == 2) {
                AccessibilityNodeInfo fb = forwardAnywhere();
                if (fb != null) {
                    Journal.w(ShopBubble.this, "↪️ ضغطت إعادة توجيه");
                    tap(fb);
                    toPicker();
                    return;
                }
                if (++fTries == 4) {
                    AccessibilityNodeInfo more = moreButton();
                    if (more != null) { Journal.w(ShopBubble.this, "أفتح ⋮ أدوّر على إعادة التوجيه"); tap(more); }
                }
                if (fTries > 8) { fwdFail("ما لقيت زر إعادة التوجيه ↪️", true); return; }
                h.postDelayed(this, 800);
                return;
            }
            if (fStage == F_SELECT && fSub == 1) {
                // ticking the rest of the offer (more than one message); rows are read from whichever window holds the chat
                for (AccessibilityNodeInfo w : waRoots()) {
                    if (!inChat(w)) continue;
                    ArrayList<AccessibilityNodeInfo> more = offerRows(w, fRows);
                    for (int i = 1; i < more.size(); i++) tap(more.get(i));
                    break;
                }
                fSub = 2; fTries = 0;
                h.postDelayed(this, 1000);
                return;
            }

            if (!inChat(r)) {
                for (AccessibilityNodeInfo w : waRoots()) if (inChat(w)) { r = w; break; }
            }
            if (!inChat(r)) {
                if (fTries++ % 6 == 0) { Journal.w(ShopBubble.this, "أفتح محادثتك"); openOwnChat(); }
                h.postDelayed(this, 1500);
                return;
            }
            ArrayList<AccessibilityNodeInfo> rows = offerRows(r, fRows);
            if (rows.isEmpty()) { h.postDelayed(this, 1500); return; }
            boolean busy = false;
            for (AccessibilityNodeInfo row : rows) if (uploading(row)) { busy = true; break; }

            if (fStage == F_UPLOAD) {
                if (busy) {
                    fStable = 0;
                    if (!fLoggedWait) { Journal.w(ShopBubble.this, "⏳ أنتظر يرتفع العرض كامل…"); fLoggedWait = true; }
                    if (bubble != null) { bubble.setText("⏳"); bubble.setTextSize(22); }
                    h.postDelayed(this, 1500);
                    return;
                }
                if (++fStable < 3) { h.postDelayed(this, 1000); return; }
                Data.Entry e = Publish.post(ShopBubble.this);
                Publish.readyFor = e == null ? "" : e.id;
                fStage = F_OFF;
                paintBubble();
                Journal.w(ShopBubble.this, "✅ وصل العرض لرقمك كامل (" + rows.size() + " رسالة) — أبدأ التحويل");
                toast("✅ وصل لرقمك كامل — أبدأ التحويل للجروبات");
                h.postDelayed(() -> {
                    try {
                        ArrayList<String> now = Publish.next(ShopBubble.this);
                        if (now != null && !now.isEmpty()) toast("↪️ " + String.join("، ", now));
                    } catch (IllegalStateException ex) { limitOr(ex); paintBubble(); }
                    catch (Exception ex) { Journal.w(ShopBubble.this, "❌ خطأ: " + ex); }
                }, 1500);
                return;
            }

            // F_SELECT, step 0
            if (busy) { h.postDelayed(this, 1500); return; }
            fPicked = rows.size();
            if (rows.size() == 1) {
                AccessibilityNodeInfo q = quickForward(rows.get(0));
                if (q != null) {
                    Journal.w(ShopBubble.this, "↪️ ضغطت سهم التحويل اللي جنب العرض");
                    tap(q);
                    toPicker();
                    return;
                }
                Journal.w(ShopBubble.this, "ما لقيت سهم التحويل جنب العرض — أحدده بضغطة طويلة");
            }
            Journal.w(ShopBubble.this, "☝️ أحدد العرض في محادثتك (" + fPicked + " رسالة)");
            longPress(rows.get(0));
            fSub = rows.size() > 1 ? 1 : 2;
            fTries = 0;
            h.postDelayed(this, 1200);
        }
    };

    // ------------------------------------------------------------------ deleting an offer from the groups
    //
    // For each group that got the offer: back to the chat list, search the group, open it, find my message
    // that carries the offer's words, long-press → 🗑️ → «حذف لدى الجميع». WhatsApp allows that for a bit over 2 days.

    static final long DELETE_WINDOW = 60L * 3_600_000L;
    private static final int D_OFF = 0, D_OPEN = 1, D_FIND = 2, D_DEL = 3, D_CONFIRM = 4;
    private int dStage, dTries, dScrolls, dOk, dTyped, dWord, dTapFails;
    private boolean dOpened, dExact, dDumped;
    private String dLastSeen = "", dTapped = "";
    /** Result rows that opened a wrong chat for the group in hand: not tried again. */
    private final java.util.HashSet<String> dRejected = new java.util.HashSet<>();
    private long dUntil;
    private String dPost = "", dFp = "";
    private final ArrayList<String> dQueue = new ArrayList<>(), dMissed = new ArrayList<>();

    /** Groups (from your list) that this offer went to. */
    static ArrayList<String> deletable(android.content.Context c, Data.Entry e) {
        ArrayList<String> out = new ArrayList<>();
        for (String g : Data.groups(c)) if (e.doneGroups.contains(g)) out.add(g);
        return out;
    }

    /** People ("p:<number>") this offer went to — never your own number: your chat is where forwarding starts from. */
    static ArrayList<String> deletablePeople(android.content.Context c, Data.Entry e) {
        ArrayList<String> out = new ArrayList<>();
        String me = Publish.myNum(c);
        for (String k : e.doneGroups) {
            if (!k.startsWith("p:") || k.length() <= 4) continue;
            String num = k.substring(2).replace("+", "");
            if (!me.isEmpty() && (num.equals(me) || num.endsWith(me.length() > 9 ? me.substring(me.length() - 9) : me))) continue;
            out.add(k);
        }
        return out;
    }

    /** What the log shows for a queue entry: the group name, or the person's name and number. */
    private String label(String key) {
        return key.startsWith("p:") ? "👤 " + Publish.nameOf(this, key) + " (+" + key.substring(2) + ")" : key;
    }

    /** The offer's first line, loosened: how its message is recognised in a group. */
    private static String fingerprint(Data.Entry e) {
        for (String line : e.desc.split("\n")) {
            String l = loose(line);
            if (l.length() >= 4) return l.length() > 24 ? l.substring(0, 24) : l;
        }
        return loose(e.desc);
    }

    static void delStart(android.content.Context c, Data.Entry e, ArrayList<String> groups) {
        ShopBubble b = instance;
        if (b == null) return;
        b.h.post(() -> {
            b.dQueue.clear(); b.dQueue.addAll(groups); b.dMissed.clear();
            b.dPost = e.id; b.dFp = fingerprint(e); b.dOk = 0;
            if (e.id.equals(Publish.postId(b))) {
                Publish.finish(b); // deleting it: the old publish order must not send it again
                Journal.w(b, "⏹ لغيت أمر نشر هذا العرض عشان ما يرجع ينرسل");
            }
            Journal.w(b, "━━ 🗑️ أحذف «" + e.title + "» من " + groups.size() + " محادثة");
            try {
                Intent i = b.getPackageManager().getLaunchIntentForPackage(Data.waPkg(b));
                if (i != null) b.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) {}
            b.delNext(false);
        });
    }

    private void delNext(boolean back) {
        if (dQueue.isEmpty()) { delDone(); return; }
        dStage = D_OPEN; dTries = 0; dScrolls = 0; dTyped = 0; dWord = -1; dOpened = false; dLastSeen = "";
        dExact = false; dDumped = false; dTapFails = 0; dTapped = ""; dRejected.clear();
        dUntil = System.currentTimeMillis() + 70_000;
        paintBubble();
        if (back) performGlobalAction(GLOBAL_ACTION_BACK);
        String key = dQueue.get(0);
        if (key.startsWith("p:")) {
            // a person: straight into the chat by number, no searching
            h.postDelayed(() -> {
                if (dStage == D_OFF || dQueue.isEmpty() || !dQueue.get(0).equals(key)) return; // stopped meanwhile
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://api.whatsapp.com/send?phone=" + key.substring(2)))
                            .setPackage(Data.waPkg(this)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ex) { Journal.w(this, "❌ ما انفتحت محادثة " + label(key)); }
                dStage = D_FIND;
            }, back ? 900 : 0);
            h.removeCallbacks(del);
            h.postDelayed(del, 3000);
            return;
        }
        h.removeCallbacks(del);
        h.postDelayed(del, 1500);
    }

    private void delMiss(String why) {
        String g = dQueue.remove(0);
        dMissed.add(g);
        Journal.w(this, "❌ «" + label(g) + "» " + why);
        delNext(true);
    }

    /** For the log: the first few chat names the search shows right now. */
    private String resultsSeen(AccessibilityNodeInfo r) {
        ArrayList<AccessibilityNodeInfo> rows = resultRows(r);
        if (rows.isEmpty()) return "ما طلع شي";
        ArrayList<String> names = new ArrayList<>();
        for (int i = 0; i < rows.size() && i < 4; i++) names.add(rowTitle(rows.get(i)));
        return "شفت: " + String.join(" | ", names);
    }

    /** The WhatsApp window that shows an open chat (its message box), or null. */
    private AccessibilityNodeInfo chatRoot() {
        for (AccessibilityNodeInfo w : waRoots()) if (inChat(w)) return w;
        return null;
    }

    /**
     * The row to tap for this group. First one that carries exactly its name (in the chat list or the search results).
     * WhatsApp's own search can write a row differently, so once a few letters are typed: the top row whose words
     * hold the name (or are the name cut short), else the only chat row left. A row found this loose way is checked
     * by the chat's title after it opens, and one that opened a wrong chat is not tried again.
     */
    private AccessibilityNodeInfo groupRow(String g, int typedLen) {
        for (AccessibilityNodeInfo w : waRoots()) {
            AccessibilityNodeInfo n = findRow(w, g);
            if (n != null) { dExact = true; dTapped = g; return n; }
        }
        dExact = false;
        String want = loose(g);
        if (want.length() < 3 || typedLen < Math.min(4, typeable(g).length())) return null;
        ArrayList<AccessibilityNodeInfo> hits = new ArrayList<>();
        for (AccessibilityNodeInfo w : waRoots()) {
            ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
            stack.add(w);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
                if (n == null || n.isEditable()) continue;
                if (n.isVisibleToUser() && fits(n, want)) { hits.add(n); continue; } // its children are the same row
                for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
            }
        }
        if (hits.isEmpty()) {
            for (AccessibilityNodeInfo w : waRoots()) {
                ArrayList<AccessibilityNodeInfo> rows = new ArrayList<>();
                for (AccessibilityNodeInfo one : resultRows(w)) if (rowTexts(one).size() >= 2) rows.add(one);
                if (rows.size() == 1) hits.add(rows.get(0));
            }
        }
        java.util.Collections.sort(hits, (x, y) -> top(x) - top(y));
        for (AccessibilityNodeInfo n : hits) {
            String sig = sig(n);
            if (dRejected.contains(sig)) continue;
            dTapped = sig;
            return n;
        }
        return null;
    }

    /** Does this node's text or description hold the name, or is it the name cut short? */
    private static boolean fits(AccessibilityNodeInfo n, String want) {
        for (CharSequence t : new CharSequence[]{n.getText(), n.getContentDescription()}) {
            if (t == null || t.length() == 0) continue;
            String l = loose(t.toString());
            if (l.contains(want)) return true;
            if (l.length() >= 6 && l.length() >= want.length() * 0.7 && want.startsWith(l)) return true;
        }
        return false;
    }

    private static int top(AccessibilityNodeInfo n) {
        android.graphics.Rect b = new android.graphics.Rect();
        n.getBoundsInScreen(b);
        return b.top;
    }

    /** A short name for a result row: for the log, and for not trying a wrong one twice. */
    private static String sig(AccessibilityNodeInfo n) {
        ArrayList<String> ts = rowTexts(n);
        return ts.isEmpty() ? "" : clip(ts.get(0), 40);
    }

    private static String clip(String t, int n) { return t.length() > n ? t.substring(0, n) + "…" : t; }

    /** For the log when a search isn't recognised: what the screen's words really are (text ¦ description ¦ id), top first. */
    private String dump() { return dumpOf(waRoots()); }

    private String dumpOf(ArrayList<AccessibilityNodeInfo> roots) {
        ArrayList<String> out = new ArrayList<>();
        int wins = 0;
        for (AccessibilityNodeInfo w : roots) {
            wins++;
            if (w.getPackageName() != null && !w.getPackageName().toString().startsWith("com.whatsapp")) out.add("{" + w.getPackageName() + "}");
            ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
            stack.add(w);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 1500 && out.size() < 24) {
                AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
                if (n == null) continue;
                for (int i = n.getChildCount() - 1; i >= 0; i--) stack.add(n.getChild(i));
                if (n.isEditable() || !n.isVisibleToUser()) continue;
                String t = n.getText() == null ? "" : n.getText().toString().trim();
                String d = n.getContentDescription() == null ? "" : n.getContentDescription().toString().trim();
                if (t.isEmpty() && d.isEmpty()) continue;
                String id = n.getViewIdResourceName();
                id = id == null ? "" : id.substring(id.lastIndexOf('/') + 1);
                out.add("[" + clip(t, 28) + "¦" + clip(d, 28) + "¦" + id + "]");
            }
        }
        return wins + " نافذة " + String.join(" ", out);
    }

    /** Tapping the red 🗑️ bubble: stop now, say what was done so far. */
    private void delStop() {
        for (String k : dQueue) dMissed.add(k);
        dQueue.clear();
        Journal.w(this, "⏹ وقفت الحذف بطلبك");
        delDone();
    }

    private void delDone() {
        dStage = D_OFF;
        h.removeCallbacks(del);
        paintBubble();
        ArrayList<String> missed = new ArrayList<>();
        for (String k : dMissed) missed.add(label(k));
        String msg = "🗑️ انحذف من " + dOk + (dMissed.isEmpty() ? "" : "، وما قدرت في " + dMissed.size() + ": " + String.join("، ", missed));
        Journal.w(this, "🏁 " + msg);
        toast(msg);
    }

    /** Every text in a message row, loosened (the caption may be split over several views). */
    private static String rowText(AccessibilityNodeInfo row) {
        StringBuilder sb = new StringBuilder();
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(row);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 400) {
            AccessibilityNodeInfo c = stack.remove(stack.size() - 1);
            if (c == null) continue;
            if (c.getText() != null) sb.append(c.getText()).append(' ');
            for (int i = 0; i < c.getChildCount(); i++) stack.add(c.getChild(i));
        }
        return loose(sb.toString());
    }

    private AccessibilityNodeInfo byWords(String... words) {
        for (AccessibilityNodeInfo r : waRoots()) for (String w : words) {
            List<AccessibilityNodeInfo> f = r.findAccessibilityNodeInfosByText(w);
            if (f == null) continue;
            for (AccessibilityNodeInfo n : f) {
                CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                if (t != null && t.toString().trim().equalsIgnoreCase(w) && n.isVisibleToUser() && !n.isEditable()) return n;
            }
        }
        return null;
    }

    private final Runnable del = new Runnable() {
        @Override public void run() {
            if (dStage == D_OFF || dQueue.isEmpty()) return;
            String g = dQueue.get(0);
            if (System.currentTimeMillis() > dUntil) { delMiss("ما خلص الحذف في وقته"); return; }
            AccessibilityNodeInfo r = waRoot();
            if (r == null || r.getPackageName() == null || !r.getPackageName().toString().startsWith("com.whatsapp")) {
                // we left WhatsApp (one back too many): open it again, never touch another app
                if (dTries++ % 3 == 0) {
                    try {
                        Intent i = getPackageManager().getLaunchIntentForPackage(Data.waPkg(ShopBubble.this));
                        if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception ignored) {}
                }
                h.postDelayed(this, 1500);
                return;
            }

            if (dStage == D_OPEN) {
                if (chatRoot() != null) {
                    String title = chatTitle();
                    boolean same = !title.isEmpty() && sameName(title, norm(g));
                    if (same || (dOpened && dExact && title.isEmpty())) {
                        Journal.w(ShopBubble.this, "📂 دخلت «" + g + "»");
                        dStage = D_FIND; dTries = 0; dScrolls = 0;
                        h.postDelayed(this, 1200);
                    } else if (dOpened) {
                        // the row we tapped opened another chat, or one whose name can't be read: nothing is deleted there
                        Journal.w(ShopBubble.this, title.isEmpty() ? "↩️ دخلت محادثة وما قدرت أقرأ اسمها — أرجع"
                                : "↩️ دخلت «" + title + "» وهي مو المطلوبة — أرجع");
                        dRejected.add(dTapped);
                        dOpened = false; dTries = 0;
                        if (dRejected.size() >= 3) { delMiss("ما لقيت محادثته الصح"); return; }
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        h.postDelayed(this, 1300);
                    } else {
                        if (dTries++ == 0) Journal.w(ShopBubble.this, "↩️ كنت في «" + title + "» — أرجع للقائمة");
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        h.postDelayed(this, 1000);
                    }
                    return;
                }
                if (dOpened) { // tapped the row, waiting for its chat to open
                    ++dTries;
                    if (dTries == 3) { // the click was taken but nothing opened: a real touch on the row
                        AccessibilityNodeInfo again = groupRow(g, 99);
                        if (again != null) { Journal.w(ShopBubble.this, "👆 ما انفتح — ألمسه لمسة"); tapOn(again); }
                    }
                    if (dTries > 7) {
                        dOpened = false; dTries = 0;
                        if (++dTapFails >= 2) { delMiss("طلع قدامي بس ما انفتح لما ضغطته"); return; }
                    }
                    h.postDelayed(this, 800);
                    return;
                }
                AccessibilityNodeInfo field = searchField(r);
                CharSequence cur = field == null ? null : field.getText();
                // is the group on the screen already (the chat list, or the results of what's typed so far)?
                AccessibilityNodeInfo row = groupRow(g, cur == null ? 0 : cur.length());
                if (row != null) {
                    Journal.w(ShopBubble.this, (dExact ? "✅ «" + g + "» قدامي" : "🔎 أقرب نتيجة لـ«" + g + "»: «" + dTapped + "»")
                            + (cur == null || cur.length() == 0 ? " في القائمة" : " بعد ما كتبت «" + cur + "»") + " — أدخله");
                    tap(row);
                    dOpened = true; dTries = 0;
                    h.postDelayed(this, 1500);
                    return;
                }
                if (field == null) {
                    AccessibilityNodeInfo icon = searchIcon(r);
                    if (icon != null) { if (dTries == 0) Journal.w(ShopBubble.this, "🔍 أفتح البحث"); tap(icon); }
                    else if (dTries % 4 == 3) performGlobalAction(GLOBAL_ACTION_BACK);
                    dTries++;
                    h.postDelayed(this, 1000);
                    return;
                }
                // type more: letter by letter, then word by word
                String want = typeable(g);
                String next = null;
                if (dTyped < want.length()) {
                    dTyped = dTyped == 0 ? Math.min(2, want.length()) : dTyped + 1;
                    next = want.substring(0, dTyped);
                } else {
                    if (!dDumped) {
                        dDumped = true;
                        Journal.w(ShopBubble.this, "⌨️ كتبت «" + want + "» كامل وما تعرّفت عليه — على الشاشة: " + dump());
                    }
                    String[] words = want.split("\\s+");
                    java.util.Arrays.sort(words, (a, b) -> b.length() - a.length());
                    if (++dWord < words.length && words[dWord].length() >= 2) {
                        next = words[dWord];
                        Journal.w(ShopBubble.this, "⌨️ أجرب كلمة «" + next + "»");
                    }
                }
                if (next == null) { delMiss("ما طلع في البحث"); return; }
                Bundle b = new Bundle();
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next);
                field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                h.postDelayed(this, dWord >= 0 ? 1500 : 700);
                return;
            }

            if (dStage == D_FIND) {
                if (!inChat(r)) { h.postDelayed(this, 900); return; }
                AccessibilityNodeInfo list = messageList(r);
                if (list == null) { h.postDelayed(this, 900); return; }
                for (int i = list.getChildCount() - 1; i >= 0; i--) {
                    AccessibilityNodeInfo row = list.getChild(i);
                    if (row == null || byIdSuffix(row, ":id/status") == null) continue; // mine only
                    if (!rowText(row).contains(dFp)) continue;
                    Journal.w(ShopBubble.this, "☝️ لقيت العرض — أحدده");
                    longPress(row);
                    dStage = D_DEL; dTries = 0;
                    h.postDelayed(this, 1200);
                    return;
                }
                if (dScrolls++ < 8) { list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD); h.postDelayed(this, 1100); return; }
                delMiss("ما لقيت العرض في الجروب");
                return;
            }

            if (dStage == D_DEL) {
                AccessibilityNodeInfo d = null;
                for (AccessibilityNodeInfo w : waRoots()) {
                    List<AccessibilityNodeInfo> l = w.findAccessibilityNodeInfosByViewId(waPkg + ":id/menuitem_delete");
                    if (l != null) for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser()) { d = n; break; }
                    if (d != null) break;
                }
                if (d == null) d = byWords("Delete", "حذف");
                if (d == null) {
                    if (++dTries > 6) { delMiss("ما لقيت زر الحذف"); return; }
                    h.postDelayed(this, 800);
                    return;
                }
                tap(d);
                dStage = D_CONFIRM; dTries = 0;
                h.postDelayed(this, 1200);
                return;
            }

            if (dStage == D_CONFIRM) {
                AccessibilityNodeInfo all = byWords("Delete for everyone", "حذف لدى الجميع", "الحذف لدى الجميع", "حذف للجميع", "حذف من عند الجميع");
                if (all != null) {
                    tap(all);
                    dOk++;
                    Data.Entry e = null;
                    for (Data.Entry x : Data.load(ShopBubble.this, Data.POSTS)) if (x.id.equals(dPost)) e = x;
                    if (e != null) { e.doneGroups.remove(g); Data.put(ShopBubble.this, Data.POSTS, e); }
                    Journal.w(ShopBubble.this, "✅ انحذف من «" + label(g) + "»");
                    Stats.add(ShopBubble.this, Stats.DELETED, 1);
                    dQueue.remove(0);
                    h.postDelayed(() -> delNext(true), 1500);
                    return;
                }
                if (byWords("Delete for me", "حذف لدي", "حذف لديّ", "الحذف لدي") != null && ++dTries > 3) {
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    delMiss("فات وقت «حذف لدى الجميع»");
                    return;
                }
                if (++dTries > 6) { delMiss("ما طلع «حذف لدى الجميع»"); return; }
                h.postDelayed(this, 800);
            }
        }
    };

    // ------------------------------------------------------------------ collecting groups one tap at a time

    /** While on, every chat the user opens in WhatsApp is added to the groups list. */
    private boolean collecting;
    private int collected;
    private String lastCollected = "";

    private void startCollecting() {
        collecting = true; collected = 0; lastCollected = "";
        paintBubble();
        toast("👆 افتح الجروبات وحدة وحدة، وكل جروب تفتحه ينضاف لقائمتك.\nإذا خلصت اضغط الفقاعة ← وقّف");
    }

    private void stopCollecting() {
        collecting = false;
        h.removeCallbacks(collect);
        paintBubble();
        toast(collected == 0 ? "ما انضاف شي" : "✅ انضاف " + collected + " جروب لقائمتك");
    }

    private final Runnable collect = new Runnable() {
        @Override public void run() {
            if (!collecting) return;
            String name = chatTitle().replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "").trim();
            if (name.isEmpty() || name.equals(lastCollected)) return;
            lastCollected = name;
            if (name.matches("^[+0-9 ()\\-]+$")) { toast("هذا رقم مو جروب — ما أضفته"); return; }
            if (addGroup(name)) { collected++; paintBubble(); toast("➕ " + name); }
            else toast("✓ موجود من قبل: " + name);
        }
    };

    /** Adds one name to the groups list; false when it's already there. */
    private boolean addGroup(String name) {
        for (String g : Data.groups(this)) if (norm(g).equals(norm(name))) return false;
        String cur = Data.prefs(this).getString("groups", "").trim();
        Data.prefs(this).edit().putString("groups", cur.isEmpty() ? name : cur + "\n" + name).apply();
        return true;
    }

    // ------------------------------------------------------------------ reading group names from the chat list

    private final java.util.LinkedHashSet<String> readNames = new java.util.LinkedHashSet<>();
    private int readScrolls, readSame;
    private boolean reading;

    private void startReading() {
        AccessibilityNodeInfo r = waRoot();
        if (r == null) { toast("افتح الواتساب أول"); return; }
        readNames.clear();
        readScrolls = 0; readSame = 0;
        reading = true;
        AccessibilityNodeInfo list = chatList(r);
        if (list != null) for (int i = 0; i < 40; i++) if (!list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) break;
        toast("أقرأ الأسماء… لا تلمس الشاشة");
        h.postDelayed(read, 900);
    }

    /** The list that actually holds the chat rows (not the tab pager around it). */
    private AccessibilityNodeInfo chatList(AccessibilityNodeInfo r) {
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + ":id/conversations_row_contact_name");
        AccessibilityNodeInfo start = l != null && !l.isEmpty() ? l.get(0) : null;
        if (start == null) {
            ArrayList<AccessibilityNodeInfo> rows = resultRows(r);
            if (!rows.isEmpty()) start = rows.get(0);
        }
        for (AccessibilityNodeInfo c = start; c != null; c = c.getParent()) if (c.isScrollable()) return c;
        return biggestScrollable(r);
    }

    /** Scroll a list down one page: the list's own scroll, or a finger swipe over it. */
    private boolean scrollDown(AccessibilityNodeInfo list) {
        if (list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        android.graphics.Rect b = new android.graphics.Rect(0, (int) (dm.heightPixels * 0.25), dm.widthPixels, (int) (dm.heightPixels * 0.8));
        if (list != null) list.getBoundsInScreen(b);
        float x = b.exactCenterX();
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(x, b.top + b.height() * 0.85f);
        p.lineTo(x, b.top + b.height() * 0.2f);
        return dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, 400)).build(), null, null);
    }

    /** Chat names visible in WhatsApp's list right now. */
    private ArrayList<String> visibleNames(AccessibilityNodeInfo r) {
        ArrayList<String> out = new ArrayList<>();
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + ":id/conversations_row_contact_name");
        if (l != null && !l.isEmpty()) {
            for (AccessibilityNodeInfo n : l) if (n.getText() != null) out.add(n.getText().toString());
        } else {
            for (AccessibilityNodeInfo row : resultRows(r)) out.add(firstText(row, 0));
        }
        ArrayList<String> clean = new ArrayList<>();
        for (String t : out) {
            String c = t.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "").trim();
            if (!c.isEmpty() && !c.matches("^[+0-9 ()\\-]+$")) clean.add(c);
        }
        return clean;
    }

    private final Runnable read = new Runnable() {
        @Override public void run() {
            if (!reading) return;
            AccessibilityNodeInfo r = waRoot();
            if (r == null) { reading = false; toast("طلعت من الواتساب، وقفت القراءة"); return; }
            int before = readNames.size();
            readNames.addAll(visibleNames(r));
            if (bubble != null) bubble.setText("📋\n" + readNames.size());
            readSame = readNames.size() == before ? readSame + 1 : 0;
            boolean moved = scrollDown(chatList(r));
            if (!moved || readSame >= 3 || ++readScrolls > 80) {
                reading = false;
                paintBubble();
                showFound();
                return;
            }
            h.postDelayed(this, 900);
        }
    };

    /** Every name it found; the ones already in your list say "✓ موجود". Add the ticked ones, or make them your new list. */
    private void showFound() {
        if (readNames.isEmpty()) {
            toast("ما لقيت أسماء. افتح قائمة المحادثات (فلتر Groups) وجرب مرة ثانية");
            return;
        }
        ArrayList<String> have = Data.groups(this);
        java.util.HashSet<String> haveNorm = new java.util.HashSet<>();
        for (String g : have) haveNorm.add(norm(g));
        ArrayList<String> names = new ArrayList<>(readNames);
        int fresh = 0;
        for (String n : names) if (!haveNorm.contains(norm(n))) fresh++;

        DisplayMetrics dm = getResources().getDisplayMetrics();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 18));
        box.setElevation(px(12));
        box.setPadding(px(14), px(12), px(14), px(12));
        box.addView(tv(this, "📋 لقيت " + names.size() + " جروب  •  " + fresh + " جديد", 17, INK, true));
        box.addView(tv(this, "شيل الصح عن اللي مو جروب بيع (العايلة، الأشخاص…)", 13, MUTED, false));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ArrayList<CheckBox> boxes = new ArrayList<>();
        for (String n : names) {
            boolean exists = haveNorm.contains(norm(n));
            CheckBox cb = new CheckBox(this);
            cb.setText(n + (exists ? "   ✓ موجود" : ""));
            cb.setTextSize(15);
            cb.setTextColor(exists ? MUTED : INK);
            cb.setChecked(true);
            list.addView(cb);
            boxes.add(cb);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, px(8), 0, 0);
        row.addView(button(this, "➕ أضف المختار", GOLD, INK, v -> {
            StringBuilder sb = new StringBuilder(Data.prefs(this).getString("groups", "").trim());
            int added = 0;
            for (int i = 0; i < boxes.size(); i++) {
                if (!boxes.get(i).isChecked() || haveNorm.contains(norm(names.get(i)))) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(names.get(i));
                added++;
            }
            Data.prefs(this).edit().putString("groups", sb.toString()).apply();
            hidePanel();
            toast("انضاف " + added + " جروب لقائمتك ✅");
        }), new LinearLayout.LayoutParams(0, px(46), 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, px(46), 1.2f);
        sp.setMarginStart(px(6));
        row.addView(button(this, "🔁 خلّها قائمتي الجديدة", OK, WHITE, v -> {
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (int i = 0; i < boxes.size(); i++) {
                if (!boxes.get(i).isChecked()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(names.get(i));
                n++;
            }
            Data.prefs(this).edit().putString("groups", sb.toString()).apply();
            hidePanel();
            toast("صارت قائمتك " + n + " جروب ✅");
        }), sp);
        box.addView(row);
        box.addView(button(this, "إلغاء", GREEN2, 0xFFF3E9D2, v -> hidePanel()), full(this, 40, 6));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.92), (int) (dm.heightPixels * 0.75),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        hidePanel();
        panel = box;
        try { wm.addView(panel, p); } catch (Exception ex) { panel = null; }
    }

    // ------------------------------------------------------------------ picking groups in WhatsApp's "send to"

    private static String clean(CharSequence c) {
        return c == null ? "" : c.toString().replaceAll("[\\u200E\\u200F\\u202A-\\u202E]", "").trim();
    }

    /** Compare names the way people read them: no emoji, no tatweel (ـــ), no diacritics, أ=ا, ة=ه, ى=ي. */
    static String norm(CharSequence c) {
        if (c == null) return "";
        // NFKC turns decorated Arabic letters (presentation forms ﻋﻮﺩ) and odd tatweel forms back into plain letters.
        String t = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFKC)
                .replaceAll("[\\p{So}\\p{Sk}\\p{Cs}\\p{Co}\\x{FE0F}\\x{200D}\\x{20E3}\\x{1F1E6}-\\x{1F1FF}\\x{1F3FB}-\\x{1F3FF}]", "")
                .replaceAll("[\\u0640\\u064B-\\u0652\\u0670\\u200B-\\u200F\\u202A-\\u202E]", "")
                .replaceAll("[أإآٱ]", "ا").replace('ة', 'ه').replace('ى', 'ي')
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim().toLowerCase();
        return t;
    }

    private int query, scrolls;
    private String lastSeen = "";

    /** The name as WhatsApp spells it, minus emoji and tatweel (WhatsApp's search doesn't treat ة as ه). */
    static String plain(String c) {
        return java.text.Normalizer.normalize(c, java.text.Normalizer.Form.NFKC).replaceAll("[\\p{So}\\p{Sk}\\p{Cs}\\p{Co}\\x{FE0F}\\x{200D}\\x{20E3}\\x{1F1E6}-\\x{1F1FF}\\x{1F3FB}-\\x{1F3FF}]", "")
                .replaceAll("[\\u0640\\u064B-\\u0652\\u0670\\u200B-\\u200F\\u202A-\\u202E]", "")
                .replaceAll("\\s+", " ").trim();
    }

    /** What to type in WhatsApp's search for this name: the whole name, then each word (longest first). */
    private static ArrayList<String> queries(String name) {
        ArrayList<String> q = new ArrayList<>();
        String n = plain(name);
        String pre = typedPrefix(name);
        if (!pre.isEmpty() && !pre.equals(n)) q.add(pre);
        q.add(n);
        ArrayList<String> words = new ArrayList<>();
        // WhatsApp matches the name as written: a word stretched with «ـ» (العــــود) never matches «العود», so skip those
        for (String w : rawWords(name)) if (w.length() >= 3) words.add(w);
        words.sort((a, b) -> b.length() - a.length());
        for (String w : words) if (!q.contains(w)) q.add(w);
        return q;
    }

    /** The name's words as written, emoji and marks gone, dropping any word stretched with «ـ». */
    private static ArrayList<String> rawWords(String name) {
        ArrayList<String> out = new ArrayList<>();
        String n = name.replaceAll("[\\p{So}\\p{Sk}\\p{Cs}\\p{Co}\\x{FE0F}\\x{200D}\\x{20E3}]", " ")
                .replaceAll("[\\u064B-\\u0652\\u0670\\u200B-\\u200F\\u202A-\\u202E]", "")
                .replaceAll("[^\\p{L}\\p{N}\\p{M}\\u0640 ]+", " ");
        for (String w : n.trim().split("\\s+")) if (!w.isEmpty() && w.indexOf('\u0640') < 0) out.add(w);
        return out;
    }

    /** What WhatsApp's search can match: the start of the name as written, up to the first «ـ» (رواد العــــود → «رواد الع»). */
    static String typedPrefix(String name) {
        String n = name.replaceAll("[\\p{So}\\p{Sk}\\p{Cs}\\p{Co}\\x{FE0F}\\x{200D}\\x{20E3}]", " ")
                .replaceAll("[\\u064B-\\u0652\\u0670\\u200B-\\u200F\\u202A-\\u202E]", "")
                .replaceAll("[^\\p{L}\\p{N}\\p{M}\\u0640 ]+", " ").replaceAll("\\s+", " ").trim();
        int k = n.indexOf('\u0640');
        if (k >= 0) n = n.substring(0, k).trim();
        return n;
    }

    /** Only letters, digits and single spaces: commas, emoji and symbols in a group name spoil WhatsApp's search. */
    static String typeable(String name) {
        return plain(name).replaceAll("[^\\p{L}\\p{N}\\p{M} ]+", " ").replaceAll("\\s+", " ").trim();
    }

    /** How many letters of the name are in the search box now (−1 = not started). */
    private int typed = -1;

    /** Where the row we're about to tap was last time; a tap only goes when it hasn't moved (the list is done filtering). */
    private String settleSig = "";

    /** True when this row sat in the same place on the last look too; otherwise remember it and look again shortly. */
    private boolean settled(AccessibilityNodeInfo row) {
        android.graphics.Rect b = new android.graphics.Rect();
        clickable(row).getBoundsInScreen(b);
        String sig = b.toShortString() + "|" + rowTitle(row);
        if (sig.equals(settleSig)) { settleSig = ""; return true; }
        settleSig = sig;
        return false;
    }

    /** Names (loose) of every group in your list that WhatsApp shows as chosen — outside the chat list (the bar / chips). */
    private java.util.HashSet<String> chosenOnScreen(AccessibilityNodeInfo r, boolean[] cut) {
        java.util.HashSet<String> out = new java.util.HashSet<>();
        AccessibilityNodeInfo list = chatList(r);
        if (list == null) return out;
        java.util.HashMap<String, String> known = new java.util.HashMap<>();
        for (String g : Publish.targets(this)) known.put(loose(g), g);
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(r);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
            if (n == null || n.equals(list)) continue; // skip the chat list itself and all its rows
            for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
            if (n.isEditable()) continue;
            for (CharSequence t : new CharSequence[]{n.getText(), n.getContentDescription()}) {
                if (t == null || t.length() == 0) continue;
                boolean hit = false;
                // A name can have its own comma ("السيد للعود ، بيع وشراء"), so try each run of 1–4 pieces joined back together.
                String[] pieces = t.toString().split("[,،\\n]");
                for (int i = 0; i < pieces.length; i++) {
                    StringBuilder run = new StringBuilder();
                    for (int j = i; j < pieces.length && j < i + 4; j++) {
                        run.append(pieces[j]);
                        String k = loose(run.toString());
                        if (known.containsKey(k)) { out.add(k); hit = true; }
                    }
                }
                if (hit && (t.toString().contains("…") || t.toString().matches(".*\\+\\s*[0-9٠-٩]+.*"))) cut[0] = true;
            }
        }
        return out;
    }

    /**
     * Before sending: compare what WhatsApp really has ticked with what this round meant to send.
     * A group that didn't get ticked goes back to the list (so it isn't skipped);
     * a group that got ticked by mistake is marked sent (so it doesn't get the offer twice).
     */
    private void reconcile(AccessibilityNodeInfo r) {
        Data.Entry e = Publish.post(this);
        if (e == null || r == null || Publish.round.isEmpty()) return;
        boolean[] cut = {false};
        java.util.HashSet<String> on = chosenOnScreen(r, cut);
        boolean anyOfRound = false;
        for (String g : Publish.round) if (on.contains(loose(g))) anyOfRound = true;
        if (on.isEmpty() || !anyOfRound) { Journal.w(this, "ℹ️ ما قدرت أتأكد من المختار على الشاشة"); return; }
        boolean changed = false;
        ArrayList<String> roundLoose = new ArrayList<>();
        for (String g : Publish.round) roundLoose.add(loose(g));
        for (String g : Publish.targets(this)) {
            String k = loose(g);
            if (on.contains(k) && !roundLoose.contains(k) && !e.doneGroups.contains(g)) {
                e.doneGroups.add(g); changed = true;
                Journal.w(this, "⚠️ «" + g + "» انختار بالغلط — بيوصله الحين، وعلّمته عشان ما يتكرر");
            }
        }
        if (!cut[0]) for (String g : Publish.round) {
            if (on.contains(loose(g))) continue;
            int n = Publish.misses.merge(g, 1, Integer::sum);
            if (n <= 2) {
                e.doneGroups.remove(g); changed = true;
                Journal.w(this, "⚠️ «" + g + "» ما انختار — بيرجع للدفعة الجاية");
            } else Journal.w(this, "❌ «" + g + "» ما انختار " + n + " مرات — تركته");
        }
        if (changed) Data.put(this, Data.POSTS, e);
        Journal.w(this, "☑️ المختار على الشاشة: " + on.size());
    }

    private void nextName(AccessibilityNodeInfo r) {
        settleSig = "";
        Publish.batch.remove(0);
        query = 0; tries = 0; scrolls = 0; typed = -1;
        Publish.deadline = System.currentTimeMillis() + 25_000; // each group gets its own time
        clearSearch(r);
    }

    private void picked(AccessibilityNodeInfo r, AccessibilityNodeInfo row, String name, String how) {
        Journal.w(this, "✅ اخترت «" + name + "» — " + how + "  [في القائمة: " + rowTitle(row) + "]");
        if (!clickable(row).performAction(AccessibilityNodeInfo.ACTION_CLICK)) tapOn(row);
        nextName(r);
    }

    private final Runnable pick = new Runnable() {
        @Override public void run() {
            if (!Publish.selecting) return;
            if (System.currentTimeMillis() > Publish.deadline && Publish.batch.size() > 0 && waRoot() != null) {
                AccessibilityNodeInfo r0 = waRoot();
                Journal.w(ShopBubble.this, "⏭ ما لقيت «" + Publish.batch.get(0) + "» في وقته — أكمل اللي بعده");
                nextName(r0);
                h.postDelayed(this, 700);
                return;
            }
            if (System.currentTimeMillis() > Publish.deadline) {
                Publish.selecting = false;
                if (!Publish.batch.isEmpty()) {
                    Journal.w(ShopBubble.this, "⏱ انتهى الوقت وما اخترت: " + String.join("، ", Publish.batch));
                    toast("ما قدرت أختار: " + String.join("، ", Publish.batch) + " — اخترها بنفسك");
                }
                return;
            }
            AccessibilityNodeInfo r = waRoot();
            if (r == null) { Journal.w(ShopBubble.this, "… أنتظر شاشة الواتساب"); h.postDelayed(this, 700); return; }
            if (Publish.batch.isEmpty()) {
                Publish.selecting = false;
                clearSearch(r);
                reconcile(r);
                Journal.w(ShopBubble.this, "✔ خلصت اختيار الدفعة");
                if (Publish.auto(ShopBubble.this)) {
                    Publish.sending = true;
                    presses = 0; sendTries = 0;
                    h.postDelayed(send, 700);
                } else toast("✅ اخترت الجروبات — اضغط إرسال");
                return;
            }
            String name = Publish.batch.get(0);
            String letters = typedPrefix(name);
            if (letters.length() < 2) letters = typeable(name);
            if (typed < 0) {
                Journal.w(ShopBubble.this, "🔎 أدوّر على «" + name + "»" + (letters.equals(plain(name)) ? "" : "  (أكتب: «" + letters + "»)"));
                typed = 0;
            }

            // 1) Already on screen?
            AccessibilityNodeInfo row = findRow(r, name);
            if (row != null) {
                if (!settled(row)) { h.postDelayed(this, 450); return; }
                picked(r, row, name, query > 0 ? "بالبحث بكلمة أو بالتنزيل" : typed == 0 ? "كان ظاهر" : "بعد " + typed + " حرف");
                h.postDelayed(this, 750);
                return;
            }

            // 1b) After 3+ letters: if only one chat in the results starts with what's typed, that's the group.
            if (query == 0 && typed >= 3) {
                String pre = loose(letters.substring(0, typed));
                AccessibilityNodeInfo only = null;
                int count = 0;
                for (AccessibilityNodeInfo rw : resultRows(r)) {
                    for (String t : titleTexts(rw)) if (loose(t).startsWith(pre)) { only = rw; count++; break; }
                }
                if (count == 1) {
                    if (!settled(only)) { h.postDelayed(this, 450); return; }
                    picked(r, only, name, "الوحيد اللي يبدأ بـ«" + letters.substring(0, typed) + "»");
                    h.postDelayed(this, 750);
                    return;
                }
            }

            // 2) Type the name letter by letter; after each letter look again, and take it as soon as it shows.
            if (query == 0 && typed < letters.length()) {
                AccessibilityNodeInfo edit = searchField(r);
                if (edit == null) {
                    AccessibilityNodeInfo icon = searchIcon(r);
                    if (icon != null) icon.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    Journal.w(ShopBubble.this, icon != null ? "أفتح البحث" : "ما لقيت خانة البحث");
                    if (++tries > 3) { typed = letters.length(); query = Integer.MAX_VALUE; }
                    h.postDelayed(this, 800);
                    return;
                }
                tries = 0;
                typed++;
                while (typed < letters.length() && letters.charAt(typed - 1) == ' ') typed++; // a space goes with the next letter
                String q = letters.substring(0, typed);
                typeInto(edit, q);
                h.postDelayed(this, typed == letters.length() ? 800 : 300);
                return;
            }
            if (query == 0) {
                // The whole name is typed: if WhatsApp shows exactly one chat, that's the group.
                ArrayList<AccessibilityNodeInfo> rows = resultRows(r);
                if (rows.size() == 1) {
                    if (!settled(rows.get(0))) { h.postDelayed(this, 450); return; }
                    picked(r, rows.get(0), name, "النتيجة الوحيدة بعد كتابة الاسم كامل");
                    h.postDelayed(this, 750);
                    return;
                }
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < rows.size() && k < 4; k++)
                    sb.append(k > 0 ? " | " : "").append(rowTitle(rows.get(k))).append(" {").append(loose(rowTitle(rows.get(k)))).append("}");
                Journal.w(ShopBubble.this, "كتبت الاسم كامل وما طلع — أبي {" + loose(name) + "} وشفت " + rows.size() + ": "
                        + (sb.length() == 0 ? "ولا شي" : sb) + " — أجرب كلمة كلمة");
                query = 1;
            }

            // 3) Search single words (longest first).
            ArrayList<String> qs = queries(name);
            if (query < qs.size()) {
                AccessibilityNodeInfo edit = searchField(r);
                if (edit == null) {
                    AccessibilityNodeInfo icon = searchIcon(r);
                    if (icon != null) icon.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    if (++tries > 3) query = qs.size(); // no search box here: go to scrolling
                    h.postDelayed(this, 800);
                    return;
                }
                String q = qs.get(query);
                if (tries == 0) Journal.w(ShopBubble.this, "أبحث بكلمة: «" + q + "»");
                if (!norm(q).equals(norm(edit.getText()))) typeInto(edit, q);
                if (++tries >= 3) { query++; tries = 0; }
                h.postDelayed(this, 900);
                return;
            }

            // 4) Last try: clear the search and scroll down the whole list looking for it.
            if (scrolls == 0) { lastSeen = seen(r); clearSearch(r); Journal.w(ShopBubble.this, "ما نفع البحث — أنزل في القائمة"); }
            AccessibilityNodeInfo list = chatList(r);
            if (scrolls < 8 && scrollDown(list)) {
                scrolls++;
                h.postDelayed(this, 700);
                return;
            }
            Journal.w(ShopBubble.this, "❌ ما لقيت «" + name + "» — آخر اللي شفته: " + lastSeen);
            toast("ما لقيت جروب: " + name + "\nشفت: " + lastSeen);
            if (list != null) for (int i = 0; i < 30; i++) if (!list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) break;
            nextName(r);
            h.postDelayed(this, 700);
        }
    };

    // ------------------------------------------------------------------ automatic send

    private int presses, sendTries;
    private final java.util.Random rnd = new java.util.Random();

    /** Presses WhatsApp's green send button (the picker's, then the photo preview's if there is one). */
    private final Runnable send = new Runnable() {
        @Override public void run() {
            if (!Publish.sending) return;
            AccessibilityNodeInfo r = waRoot();
            AccessibilityNodeInfo btn = r == null ? null : sendButton(r);
            if (btn != null && presses < 3) {
                Journal.w(ShopBubble.this, "📤 ضغطت إرسال (" + (presses + 1) + ")");
                if (!clickable(btn).performAction(AccessibilityNodeInfo.ACTION_CLICK)) tapOn(btn);
                presses++;
                sendTries = 0;
                h.postDelayed(this, 1300);
                return;
            }
            if (presses > 0 && (btn == null || presses >= 3) && ++sendTries >= 2) {
                Publish.sending = false;
                Journal.w(ShopBubble.this, "✔ انرسلت الدفعة");
                nextAutoRound();
                return;
            }
            if (presses == 0 && ++sendTries > 10) {
                Publish.sending = false;
                Publish.stop(ShopBubble.this);
                paintBubble();
                Journal.w(ShopBubble.this, "❌ ما لقيت زر الإرسال — وقفت");
                toast("ما لقيت زر الإرسال — وقفت. اضغطه بنفسك");
                return;
            }
            h.postDelayed(this, 800);
        }
    };

    private AccessibilityNodeInfo sendButton(AccessibilityNodeInfo r) {
        for (String id : new String[]{":id/send", ":id/send_media_btn", ":id/send_btn"}) {
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + id);
            if (l != null) for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser()) return n;
        }
        for (String w : new String[]{"Send", "إرسال", "ارسال"}) {
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByText(w);
            if (l == null) continue;
            for (AccessibilityNodeInfo n : l) {
                CharSequence d = n.getContentDescription();
                if (d != null && d.toString().trim().equalsIgnoreCase(w) && n.isVisibleToUser() && !n.isEditable()) return n;
            }
        }
        return null;
    }

    /** After a short random rest (3–5 s), opens the next round by itself. */
    private void nextAutoRound() {
        paintBubble();
        if (!Publish.active(this)) { Publish.finish(this); Journal.w(this, "🏁 خلص النشر"); toast("✅ خلص النشر في كل الجروبات"); return; }
        h.postDelayed(() -> {
            if (!Publish.active(this) || !Publish.auto(this)) return;
            try {
                ArrayList<String> now = Publish.next(this);
                if (now != null && !now.isEmpty()) toast("🤖 " + (Publish.people(this) ? "التالي: " : "الدفعة الجاية: ") + String.join("، ", now));
            } catch (IllegalStateException ex) {
                Journal.w(this, "⏹ " + ex.getMessage());
                limitOr(ex);
                paintBubble();
            } catch (Exception ex) {
                Journal.w(this, "❌ خطأ: " + ex);
                toast("افتح متجري عشان أكمّل");
            }
        }, Publish.people(this) ? 20_000 + rnd.nextInt(40_000) : 15_000 + rnd.nextInt(25_000));
    }

    /** A list row whose text is the group name (compared without emoji / tatweel), not the search box. */
    private AccessibilityNodeInfo findRow(AccessibilityNodeInfo r, String name) {
        String want = norm(name);
        if (want.isEmpty()) return null;
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(r);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
            if (n == null) continue;
            for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
            if (n.isEditable()) continue;
            for (CharSequence t : new CharSequence[]{n.getText(), n.getContentDescription()}) {
                if (t == null || t.length() == 0) continue;
                if (sameName(t.toString(), want)) return n;
            }
        }
        return null;
    }

    /** True when the text is the group name — alone, or as the first part of "Name, last message…". */
    private static boolean sameName(String text, String want) {
        String w = loose(want);
        if (w.isEmpty()) return false;
        if (loose(text).equals(w)) return true;
        // "Name, last message…": try the text up to each comma, so a comma inside the name itself ("السيد للعود ، بيع وشراء") is fine.
        String t = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[,،\\n|·:]").matcher(t);
        while (m.find()) {
            String p = loose(t.substring(0, m.start()));
            if (p.equals(w)) return true;
            if (p.length() > w.length()) break;
        }
        return false;
    }

    /** Every text and description inside a result row (the name may sit in either). */
    private static ArrayList<String> rowTexts(AccessibilityNodeInfo n) {
        ArrayList<String> out = new ArrayList<>();
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(n);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 200) {
            AccessibilityNodeInfo c = stack.remove(stack.size() - 1);
            if (c == null) continue;
            for (CharSequence t : new CharSequence[]{c.getText(), c.getContentDescription()})
                if (t != null && t.toString().trim().length() > 0) out.add(t.toString().trim());
            for (int i = c.getChildCount() - 1; i >= 0; i--) stack.add(c.getChild(i));
        }
        return out;
    }

    /** For comparing names: no spaces, tatweel, emoji or symbols, and ٠١٢ = 012 ("مركز اهل" = "مركزاهل"). */
    static String loose(String c) {
        String t = norm(c).replace(" ", "");
        StringBuilder sb = new StringBuilder(t.length());
        for (char ch : t.toCharArray()) sb.append(ch >= '٠' && ch <= '٩' ? (char) ('0' + (ch - '٠')) : ch >= '۰' && ch <= '۹' ? (char) ('0' + (ch - '۰')) : ch);
        return sb.toString();
    }

    /** The chat name of a result row (its first text, before any ", last message"). */
    /** Where a row's chat name can be: the row's description, or its first text (not the last-message line). */
    private static ArrayList<String> titleTexts(AccessibilityNodeInfo row) {
        ArrayList<String> out = new ArrayList<>();
        if (row.getContentDescription() != null && row.getContentDescription().length() > 0) out.add(row.getContentDescription().toString());
        String f = firstText(row, 0);
        if (!f.isEmpty()) out.add(f);
        ArrayList<String> all = rowTexts(row);
        if (!all.isEmpty()) out.add(all.get(0));
        return out;
    }

    private static String rowTitle(AccessibilityNodeInfo row) {
        ArrayList<String> ts = rowTexts(row);
        String t = ts.isEmpty() ? "" : ts.get(0);
        return t.length() > 60 ? t.substring(0, 60) + "…" : t;
    }

    /** Rows of the result list (clickable things that carry some text). */
    private ArrayList<AccessibilityNodeInfo> resultRows(AccessibilityNodeInfo r) {
        ArrayList<AccessibilityNodeInfo> rows = new ArrayList<>();
        AccessibilityNodeInfo list = biggestScrollable(r);
        if (list == null) return rows;
        for (int i = 0; i < list.getChildCount(); i++) {
            AccessibilityNodeInfo c = list.getChild(i);
            if (c == null || !c.isVisibleToUser()) continue;
            if (!firstText(c, 0).isEmpty() && (c.isClickable() || c.getChildCount() > 0)) rows.add(c);
        }
        return rows;
    }

    private static String firstText(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 8) return "";
        if (n.getText() != null && n.getText().length() > 0) return n.getText().toString();
        for (int i = 0; i < n.getChildCount(); i++) {
            String t = firstText(n.getChild(i), depth + 1);
            if (!t.isEmpty()) return t;
        }
        return "";
    }

    /** What the bubble saw, so a failed search can be explained. */
    private String seen(AccessibilityNodeInfo r) {
        ArrayList<String> out = new ArrayList<>();
        for (AccessibilityNodeInfo row : resultRows(r)) {
            String t = firstText(row, 0).trim();
            if (!t.isEmpty()) out.add(t.length() > 30 ? t.substring(0, 30) : t);
            if (out.size() >= 3) break;
        }
        return out.isEmpty() ? "ولا شي" : String.join(" | ", out);
    }

    /** The row around the name that takes a tap (WhatsApp nests the name deep inside the row). */
    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo c = n;
        for (int k = 0; k < 10 && c != null; k++) {
            if (c.isClickable() || c.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) return c;
            c = c.getParent();
        }
        return n;
    }

    /** Touch the name on screen, like a finger, when nothing reports itself as clickable. */
    private void tapOn(AccessibilityNodeInfo n) {
        android.graphics.Rect b = new android.graphics.Rect();
        n.getBoundsInScreen(b);
        if (b.isEmpty()) return;
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(b.exactCenterX(), b.exactCenterY());
        dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    private AccessibilityNodeInfo biggestScrollable(AccessibilityNodeInfo r) {
        AccessibilityNodeInfo best = null;
        int area = 0;
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(r);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
            if (n == null) continue;
            if (n.isScrollable()) {
                android.graphics.Rect b = new android.graphics.Rect();
                n.getBoundsInScreen(b);
                if (b.width() * b.height() > area) { area = b.width() * b.height(); best = n; }
            }
            for (int i = 0; i < n.getChildCount(); i++) stack.add(n.getChild(i));
        }
        return best;
    }

    /**
     * WhatsApp's search box in the "Send to" screen — never the caption / message box at the bottom.
     * A box counts as search when its id or hint says search, or when it sits in the top part of the screen.
     */
    private AccessibilityNodeInfo searchField(AccessibilityNodeInfo r) {
        ArrayList<AccessibilityNodeInfo> all = new ArrayList<>();
        allEditable(r, 0, all);
        int top = (int) (getResources().getDisplayMetrics().heightPixels * 0.4);
        AccessibilityNodeInfo byPlace = null;
        for (AccessibilityNodeInfo e : all) {
            String id = e.getViewIdResourceName() == null ? "" : e.getViewIdResourceName().toLowerCase();
            if (id.endsWith(":id/entry") || id.contains("caption") || id.contains("message")) continue; // the message box
            CharSequence h = e.getHintText();
            String hint = h == null ? "" : h.toString().toLowerCase();
            if (id.contains("search") || hint.contains("search") || hint.contains("بحث")) return e;
            android.graphics.Rect b = new android.graphics.Rect();
            e.getBoundsInScreen(b);
            if (byPlace == null && b.bottom > 0 && b.top < top) byPlace = e;
        }
        return byPlace;
    }

    private boolean pasteWarned;

    /** Puts {@code q} in the search box; when WhatsApp ignores that, focuses the box and pastes it instead. */
    private void typeInto(AccessibilityNodeInfo edit, String q) {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, q);
        edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        edit.refresh();
        if (norm(q).equals(norm(edit.getText()))) return;
        if (!pasteWarned) { pasteWarned = true; Journal.w(this, "⌨️ خانة البحث ما قبلت الكتابة — ألصق بدالها"); }
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("search", q));
            edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            edit.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Bundle sel = new Bundle();
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, edit.getText() == null ? 0 : edit.getText().length());
            edit.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
            edit.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        } catch (Exception ignored) {}
    }

    private void allEditable(AccessibilityNodeInfo n, int depth, ArrayList<AccessibilityNodeInfo> out) {
        if (n == null || depth > 40) return;
        if (n.isEditable()) out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) allEditable(n.getChild(i), depth + 1, out);
    }

    private AccessibilityNodeInfo searchIcon(AccessibilityNodeInfo r) {
        for (String w : new String[]{"بحث", "Search", "البحث"}) {
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByText(w);
            if (l != null) for (AccessibilityNodeInfo n : l) {
                AccessibilityNodeInfo c = n;
                for (int k = 0; k < 2 && c != null && !c.isClickable(); k++) c = c.getParent();
                if (c != null && c.isClickable() && !n.isEditable()) return c;
            }
        }
        List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + ":id/menuitem_search");
        return l != null && !l.isEmpty() ? l.get(0) : null;
    }

    private void clearSearch(AccessibilityNodeInfo r) {
        AccessibilityNodeInfo e = searchField(r);
        if (e == null) return;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "");
        e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    /** Gold 🛍️ normally; green with what's left while an offer is being posted to groups. */
    private void paintBubble() {
        if (bubble == null) return;
        boolean pub = Publish.active(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(pub ? OK : GOLD);
        g.setStroke(px(3), GREEN);
        bubble.setBackground(g);
        if (dStage != D_OFF) {
            g.setColor(0xFFC0392B);
            bubble.setBackground(g);
            bubble.setText("🗑️\n" + dQueue.size());
            bubble.setTextSize(13);
            bubble.setTextColor(WHITE);
        } else if (cStage != C_OFF) {
            g.setColor(cManual ? 0xFFE67E22 : 0xFF7C3AED);
            bubble.setBackground(g);
            bubble.setText(cManual ? "📷\n" + cPhotos : "🛒\n" + cQueue.size());
            bubble.setTextSize(13);
            bubble.setTextColor(WHITE);
        } else if (collecting && !pub) {
            g.setColor(0xFF3B82F6);
            bubble.setBackground(g);
            bubble.setText("👆\n" + collected);
            bubble.setTextSize(13);
            bubble.setTextColor(WHITE);
        } else if (pub) {
            int left = Publish.remaining(this, Publish.post(this)).size();
            bubble.setText((Publish.auto(this) ? "🤖\n" : "📣\n") + left);
            bubble.setTextSize(13);
            bubble.setTextColor(WHITE);
        } else {
            bubble.setText("🛍️");
            bubble.setTextSize(24);
        }
    }

    private int px(float v) { return dp(this, v); }

    // ------------------------------------------------------------------ bubble

    private void showBubble() {
        if (bubble != null || wm == null) return;
        bubble = new TextView(this);
        bubble.setText("🛍️");
        bubble.setTextSize(24);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(GOLD);
        g.setStroke(px(3), GREEN);
        bubble.setBackground(g);
        lp = new WindowManager.LayoutParams(px(56), px(56), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Data.prefs(this).getInt("bx", px(10));
        lp.y = Data.prefs(this).getInt("by", px(180));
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
                    if (moved[0]) Data.prefs(this).edit().putInt("bx", lp.x).putInt("by", lp.y).apply();
                    return moved[0];
                default:
                    return moved[0];
            }
        });
        bubble.setOnClickListener(v -> {
            if (!License.usable(this)) { if (panel == null) trialPanel(License.TRIAL_OVER); else hidePanel(); return; }
            if (Publish.active(this) && Publish.auto(this)) {
                Publish.stop(this);
                h.removeCallbacks(send);
                h.removeCallbacks(pick);
                paintBubble();
                toast("⏹ وقفت الإرسال التلقائي");
                return;
            }
            if (Publish.active(this) && panel == null) {
                try {
                    java.util.ArrayList<String> now = Publish.next(this);
                    if (now != null) toast("أختار: " + String.join("، ", now));
                } catch (License.Limit ex) { trialPanel(ex.getMessage()); }
                catch (Exception ex) { toast("افتح متجري وكمّل من هناك"); }
                paintBubble();
                return;
            }
            if (panel == null) showPanel(); else hidePanel();
        });
        bubble.setOnLongClickListener(v -> {
            if (!Publish.active(this)) { if (panel == null) showPanel(); return true; }
            Publish.stop(this);
            paintBubble();
            toast("وقفت النشر");
            return true;
        });
        try { wm.addView(bubble, lp); } catch (Exception ex) { bubble = null; }
        paintBubble();
    }

    private void hideAll() {
        hidePanel();
        if (bubble != null) { try { wm.removeView(bubble); } catch (Exception ignored) {} bubble = null; }
    }

    // ------------------------------------------------------------------ panel

    private void hidePanel() {
        if (panel != null) { try { wm.removeView(panel); } catch (Exception ignored) {} panel = null; }
    }

    private void showPanel() {
        if (collecting) { stopCollecting(); return; }
        if (dStage != D_OFF) { delStop(); return; }
        if (cStage != C_OFF) { catStop(); return; }
        if (mStage != 0) { membersStop(null); membersDone(); return; }
        // the ads, as متجري shows them: pinned first, then its order; the archive stays out
        ArrayList<Data.Entry> ads = Ads.view(Data.load(this, Data.POSTS), "", "", Data.prefs(this).getInt("adsSort", Ads.SORT_NEW));
        DisplayMetrics dm = getResources().getDisplayMetrics();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 18));
        box.setElevation(px(12));
        box.setPadding(px(14), px(12), px(14), px(12));
        box.addView(tv(this, "🛍️ متجري — اختر وش ترسل", 17, INK, true));
        String chat = chatTitle();
        if (!chat.isEmpty()) box.addView(tv(this, "المحادثة: " + chat, 13, MUTED, false));

        java.util.LinkedHashSet<String> picked = new java.util.LinkedHashSet<>();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ArrayList<String> secs = Ads.sections(ads);
        if (!secs.contains(pSection)) pSection = "";
        Runnable[] fill = new Runnable[1];
        if (!secs.isEmpty()) {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(this);
            chips.setPadding(0, px(6), 0, px(2));
            ArrayList<String> keys = new ArrayList<>();
            keys.add("");
            keys.addAll(secs);
            ArrayList<TextView> chipViews = new ArrayList<>();
            for (String key : keys) {
                TextView b = button(this, key.isEmpty() ? "الكل" : key, key.equals(pSection) ? GOLD : PALE, INK, null);
                b.setTextSize(13);
                b.setOnClickListener(v -> {
                    pSection = key;
                    for (int k = 0; k < chipViews.size(); k++) chipViews.get(k).setBackground(round(this, keys.get(k).equals(key) ? GOLD : PALE, 12));
                    fill[0].run();
                });
                chipViews.add(b);
                LinearLayout.LayoutParams cpp = new LinearLayout.LayoutParams(-2, px(36));
                cpp.setMarginEnd(px(6));
                chips.addView(b, cpp);
            }
            hs.addView(chips);
            box.addView(hs);
        }
        fill[0] = () -> {
            list.removeAllViews();
            if (ads.isEmpty()) { list.addView(tv(this, "\nما فيه إعلانات للحين. افتح متجري وأضف إعلاناتك.", 14, MUTED, false)); return; }
            for (Data.Entry e : ads) if (pSection.isEmpty() || pSection.equals(e.section.trim())) list.addView(adRow(e, picked));
        };
        fill[0].run();
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, px(8), 0, 0);
        row.addView(button(this, "✍️ اكتب الكلام", PALE, INK, v -> {
            List<Data.Entry> sel = pickedIn(ads, picked);
            if (sel.isEmpty()) { toast("اختر إعلان"); return; }
            writeText(Data.joinText(sel));
            hidePanel();
        }), new LinearLayout.LayoutParams(0, px(46), 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, px(46), 1.2f);
        sp.setMarginStart(px(6));
        row.addView(button(this, "🖼️ مع الصور", OK, WHITE, v -> {
            List<Data.Entry> sel = pickedIn(ads, picked);
            if (sel.isEmpty()) { toast("اختر إعلان"); return; }
            sendWithPhotos(sel);
            hidePanel();
        }), sp);
        box.addView(row);
        LinearLayout row2 = new LinearLayout(this);
        row2.setPadding(0, px(6), 0, 0);
        row2.addView(button(this, "📋 اقرأ أسماء الجروبات", GOLD, INK, v -> { hidePanel(); startReading(); }),
                new LinearLayout.LayoutParams(0, px(42), 1.4f));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, px(42), 1);
        cp.setMarginStart(px(6));
        row2.addView(button(this, "إغلاق", GREEN2, 0xFFF3E9D2, v -> hidePanel()), cp);
        box.addView(row2);
        LinearLayout rowC = new LinearLayout(this);
        rowC.setPadding(0, px(6), 0, 0);
        rowC.addView(button(this, "👆 جمّع الجروبات بالضغط", PALE, INK, v -> { hidePanel(); startCollecting(); }),
                new LinearLayout.LayoutParams(0, px(42), 1.4f));
        if (!chat.isEmpty()) {
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, px(42), 1);
            ap.setMarginStart(px(6));
            rowC.addView(button(this, "➕ أضف هذا", PALE, INK, v -> {
                hidePanel();
                toast(addGroup(chat) ? "➕ انضاف: " + chat : "✓ موجود من قبل: " + chat);
            }), ap);
        }
        box.addView(rowC);
        if (!chat.isEmpty() && isGroupChat(chat)) {
            box.addView(button(this, "📇 احفظ أرقام أعضاء الجروب", PALE, INK, v -> { hidePanel(); startMembers(chat); }), full(this, 42, 6));
        }
        if (!chat.isEmpty() && !isGroupChat(chat)) {
            LinearLayout rowA = new LinearLayout(this);
            rowA.setPadding(0, px(6), 0, 0);
            rowA.addView(button(this, "💬 اقترح رد", OK, WHITE, v -> { hidePanel(); suggestReply(chat); }),
                    new LinearLayout.LayoutParams(0, px(42), 1.4f));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(42), 1);
            bp.setMarginStart(px(6));
            rowA.addView(button(this, "🚫 لا ترسل له", PALE, RED, v -> {
                hidePanel();
                String who = chatNumber(chat);
                toast(Publish.block(this, who) ? "🚫 ما عاد يوصله شي: " + chat : "✓ موجود من قبل في «لا ترسل له»");
                Journal.w(this, "🚫 لا ترسل له: " + chat + (who.equals(chat) ? "" : " (" + who + ")"));
            }), bp);
            box.addView(rowA);
        }
        LinearLayout row3 = new LinearLayout(this);
        row3.setPadding(0, px(6), 0, 0);
        row3.addView(button(this, "🙈 إخفاء لين أطلع", PALE, INK, v -> {
            hiddenForNow = true;
            hideAll();
            toast("ترجع المرة الجاية اللي تفتح فيها الواتساب");
        }), new LinearLayout.LayoutParams(0, px(40), 1));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, px(40), 1);
        hp.setMarginStart(px(6));
        row3.addView(button(this, "🚫 إخفاء دايماً", PALE, RED, v -> {
            Data.prefs(this).edit().putBoolean("bubbleShow", false).apply();
            hideAll();
            toast("انخفت. ترجعها من متجري ← الإعداد");
        }), hp);
        box.addView(row3);

        WindowManager.LayoutParams p = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.9), (int) (dm.heightPixels * 0.62),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        panel = box;
        try { wm.addView(panel, p); } catch (Exception ex) { panel = null; }
    }

    // ------------------------------------------------------------------ the WhatsApp Business catalog
    //
    // For each ad: its files are saved again as the newest on the phone (a cover cut from the video, the video, then the
    // photos), WhatsApp Business opens at its home, and the bubble goes Tools / ⋮ → Business tools → Catalog → Add new item,
    // picks the newest files in the picker (or asks you to, when it can't tell the picker apart), writes the name, price
    // and description, and saves. Every step is logged, and every screen it doesn't know is written in the log.

    private static final int C_OFF = 0, C_NAV = 1, C_PICK = 2, C_FORM = 3, C_SAVE = 4;
    private int cStage, cTries, cPhotos, cPicked, cDone, cFillTries, cSaveTries, cOk, cSame, cAddTries, cOkTaps;
    private long cUntil;
    private boolean cImages, cMenuTried, cCatTapped, cGalleryTapped, cManual, cFresh, cLeftForm;
    private int cFolder, cFolderTries;
    private int[] cOrder = new int[0];
    private String cLast = "";
    private final ArrayList<String> cQueue = new ArrayList<>(), cMissed = new ArrayList<>();

    private static final String[] W_ADD_ITEM = {"Add new item", "Add item", "Add new product", "Add product", "Add new",
            "إضافة عنصر جديد", "إضافة منتج جديد", "إضافة سلعة جديدة", "إضافة عنصر", "إضافة منتج", "أضف عنصرًا جديدًا", "أضف منتجًا جديدًا", "إضافة جديد"};
    private static final String[] W_CATALOG = {"Catalog", "Catalogue", "الكتالوج", "كتالوج", "الكتالوج الخاص بك"};
    private static final String[] W_TOOLS = {"Business tools", "Tools", "أدوات الأعمال", "أدوات النشاط التجاري", "أدوات الأعمال التجارية", "الأدوات", "أدوات"};
    private static final String[] W_SETTINGS = {"Settings", "الإعدادات"};
    private static final String[] W_ADD_IMAGES = {"Add images", "Add image", "Add photos", "Add photos and videos", "Add photo", "Add media",
            "إضافة صور", "إضافة صورة", "إضافة صور ومقاطع فيديو", "إضافة صور وفيديوهات", "إضافة صور أو فيديوهات", "إضافة وسائط", "أضف صور", "أضف صورًا"};
    private static final String[] W_GALLERY = {"Gallery", "Choose from gallery", "Photos", "المعرض", "الاستوديو", "معرض الصور", "اختيار من المعرض", "الصور"};
    /** The picker's «all the newest» folder, when it opens on a list of folders. */
    private static final String[] W_RECENT = {"Recent", "Recents", "All media", "All photos", "All", "Camera roll",
            "الأحدث", "الحديثة", "حديثة", "الأخيرة", "كل الوسائط", "جميع الوسائط", "كل الصور", "جميع الصور", "الكل"};
    private static final String[] W_DONE = {"Confirm selection", "تأكيد التحديد", "تأكيد الاختيار", "Done", "OK", "Next", "Add", "Select", "Send", "Confirm", "تم", "موافق", "التالي", "إضافة", "تحديد", "إرسال", "تأكيد"};
    private static final String[] W_SAVE = {"Save", "حفظ", "احفظ"};
    private static final String[] W_OK = {"OK", "Got it", "Done", "حسنًا", "حسناً", "موافق", "فهمت", "تم"};

    static boolean catBusy() { ShopBubble b = instance; return b != null && b.cStage != C_OFF; }

    /** From متجري: add these ads to WhatsApp Business's catalog, one after the other. */
    static void catStart(android.content.Context c, ArrayList<String> ids) {
        ShopBubble b = instance;
        if (b == null) return;
        b.h.post(() -> {
            if (b.cStage != C_OFF || b.dStage != D_OFF || b.mStage != 0 || b.collecting || b.fStage != F_OFF || Publish.active(b)) {
                b.toast("الفقاعة مشغولة الحين — خلّها تخلص أول");
                return;
            }
            b.cQueue.clear();
            b.cQueue.addAll(ids);
            b.cMissed.clear();
            b.cOk = 0;
            b.cFresh = true;
            Journal.w(b, "━━ 🛒 أضيف " + ids.size() + " إعلان لكتالوج واتساب الأعمال");
            b.catNext();
        });
    }

    private void catLater(long ms) { h.removeCallbacks(cat); h.postDelayed(cat, ms); }

    private void catNext() {
        h.removeCallbacks(cat);
        if (cQueue.isEmpty()) { catDone(); return; }
        if (License.catalogLeft(this) <= 0) {
            Journal.w(this, "🎁 وصل حد التجربة للكتالوج");
            cQueue.clear();
            catDone();
            trialPanel(License.trialStop("تضيف " + License.TRIAL_CATALOG + " إعلانات بس للكتالوج"));
            return;
        }
        Data.Entry e = Data.find(this, Data.POSTS, cQueue.get(0));
        if (e == null) { cQueue.remove(0); catNext(); return; }
        cStage = C_NAV;
        cTries = 0; cPicked = 0; cDone = 0; cFillTries = 0; cSaveTries = 0; cSame = 0; cAddTries = 0; cOkTaps = 0; cPhotos = 0;
        cImages = false; cMenuTried = false; cCatTapped = false; cGalleryTapped = false; cFolder = 0; cFolderTries = 0; cOrder = new int[0]; cManual = false; cLeftForm = false; cLast = "";
        cUntil = System.currentTimeMillis() + 150_000;
        paintBubble();
        Journal.w(this, "🛒 «" + e.title + "»");
        android.content.Context app = getApplicationContext();
        toast("🛒 أجهّز صور «" + e.title + "»…");
        new Thread(() -> {
            Album.Result res = Album.put(app, e);
            h.post(() -> {
                if (cStage == C_OFF) return;
                for (String note : res.notes) Journal.w(this, "⚠️ " + note);
                int n = res.files;
                if (n <= 0) { catMiss("ما فيه صورة — الكتالوج يحتاج صورة وحدة على الأقل"); return; }
                cPhotos = n;
                cUntil = System.currentTimeMillis() + 150_000; // saving took its time
                Journal.w(this, "📷 حفظت " + n + " ملف في المعرض كأحدث ملفات (" + (e.videos.isEmpty() ? "الصور" : "الغلاف، بعدين الفيديو، بعدين الصور") + ")");
                if (cFresh || catWord(W_ADD_ITEM, false) == null) { cFresh = false; openWab(); }
                catLater(2000);
            });
        }).start();
    }

    /** WhatsApp Business at its home screen (whatever was open in it is closed). */
    private void openWab() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(Data.WAB);
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        } catch (Exception ex) { Journal.w(this, "❌ ما انفتح واتساب الأعمال: " + ex); }
    }

    private final Runnable cat = new Runnable() {
        @Override public void run() {
            if (cStage == C_OFF || cQueue.isEmpty()) return;
            if (System.currentTimeMillis() > cUntil) { catMiss("ما خلص في وقته — على الشاشة: " + dumpOf(otherRoots())); return; }
            Data.Entry e = Data.find(ShopBubble.this, Data.POSTS, cQueue.get(0));
            if (e == null) { cQueue.remove(0); catNext(); return; }
            if (cStage == C_NAV) catNav();
            else if (cStage == C_PICK) catPick();
            else if (cStage == C_FORM) catForm(e);
            else if (cStage == C_SAVE) catSaved(e);
        }
    };

    /** Home → (Tools | ⋮ → Settings) → Business tools → Catalog → Add new item. */
    private void catNav() {
        if (field(0) != null) { cStage = C_FORM; Journal.w(this, "📝 انفتحت صفحة المنتج"); catLater(900); return; }
        if (!pickCells().isEmpty() || catWord(W_GALLERY, true) != null) { // some versions open the photos first
            cStage = C_PICK; cTries = 0;
            Journal.w(this, "📷 انفتح اختيار الصور على طول");
            catLater(500);
            return;
        }
        AccessibilityNodeInfo n;
        if (cCatTapped && (n = catWord(W_ADD_ITEM, false)) == null) { // in the catalog: «Add new item» comes when it has loaded
            if (++cTries > 7) { catMiss("فتحت الكتالوج وما طلع «Add new item» — على الشاشة: " + dump()); return; }
            if (cTries == 4) {
                AccessibilityNodeInfo sc = null;
                for (AccessibilityNodeInfo r : waRoots()) { sc = biggestScrollable(r); if (sc != null) break; }
                if (sc != null) sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            }
            catLater(1200);
            return;
        }
        if ((n = catWord(W_ADD_ITEM, false)) == null && (n = catWord(W_CATALOG, false)) == null && (n = catWord(W_TOOLS, false)) == null
                && (!cMenuTried || (n = catWord(W_SETTINGS, false)) == null)) {
            n = null;
            if (!cMenuTried) { n = moreButton(); cMenuTried = true; }
        }
        if (n == null) {
            if (++cTries > 6) { catMiss("ما لقيت طريق الكتالوج — على الشاشة: " + dump()); return; }
            catLater(1300);
            return;
        }
        String label = labelOf(n);
        cSame = label.equals(cLast) ? cSame + 1 : 0;
        cLast = label;
        if (cSame >= 3) { catMiss("ضغطت «" + label + "» 3 مرات وما تغيّر شي — على الشاشة: " + dump()); return; }
        Journal.w(this, "👆 أضغط «" + label + "»");
        for (String w : W_CATALOG) if (w.equalsIgnoreCase(label)) { cCatTapped = true; cTries = 0; }
        tap(n);
        catLater(1700);
    }

    /** On the product page: photos first (the page may be rebuilt after the picker), then the words, then Save. */
    private void catForm(Data.Entry e) {
        AccessibilityNodeInfo name = field(0);
        if (name == null) {
            if (!pickCells().isEmpty()) { cStage = C_PICK; catLater(300); return; }
            if (++cTries > 5) { catMiss("صفحة المنتج اختفت — على الشاشة: " + dump()); return; }
            catLater(1000);
            return;
        }
        cTries = 0;
        if (!cImages) {
            AccessibilityNodeInfo add = catWord(W_ADD_IMAGES, false);
            if (add == null) add = imageSlot();
            if (add == null || cAddTries >= 2) {
                if (++cFillTries > 3 || cAddTries >= 2) {
                    Journal.w(this, "⚠️ ما قدرت أفتح إضافة الصور — على الشاشة: " + dump());
                    cStage = C_PICK;
                    manualPick(true);
                    return;
                }
                catLater(1000);
                return;
            }
            cAddTries++;
            Journal.w(this, "📷 أضغط «" + labelOf(add) + "»");
            tap(add);
            cStage = C_PICK; cTries = 0; cFillTries = 0; cLeftForm = false;
            catLater(1800);
            return;
        }
        String title = e.title.trim(), price = Ads.priceNumber(e.price), desc = Ads.catalogDescription(e);
        if (title.length() > 150) title = title.substring(0, 150);
        AccessibilityNodeInfo pf = field(1), df = field(2);
        if ((!price.isEmpty() && pf == null || !desc.isEmpty() && df == null) && cFillTries < 3) {
            cFillTries++;
            AccessibilityNodeInfo s = null;
            for (AccessibilityNodeInfo r : waRoots()) { s = biggestScrollable(r); if (s != null) break; }
            if (s != null) s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); // the boxes further down
            catLater(900);
            return;
        }
        boolean nOk = sameText(name, title) || setText(name, title);
        boolean pOk = price.isEmpty() || pf != null && (sameText(pf, price) || setText(pf, price));
        boolean dOk = desc.isEmpty() || df != null && (sameText(df, desc) || setText(df, desc));
        Journal.w(this, "✍️ الاسم " + (nOk ? "✓" : "✗") + (price.isEmpty() ? "" : " • السعر " + price + " " + (pOk ? "✓" : "✗"))
                + (desc.isEmpty() ? "" : " • الوصف " + (dOk ? "✓" : "✗")));
        if (!nOk) { catMiss("ما قدرت أكتب الاسم — على الشاشة: " + dump()); return; }
        AccessibilityNodeInfo save = catWord(W_SAVE, false);
        if (save == null) {
            if (++cSaveTries > 4) { catMiss("ما لقيت زر الحفظ — على الشاشة: " + dump()); return; }
            catLater(1000);
            return;
        }
        Journal.w(this, "💾 أضغط «" + labelOf(save) + "»");
        tap(save);
        cStage = C_SAVE; cTries = 0;
        catLater(2500);
    }

    /** After Save: the product page closes. A note on top («OK») is closed first. */
    private void catSaved(Data.Entry e) {
        AccessibilityNodeInfo ok = cOkTaps < 2 ? catWord(W_OK, false) : null;
        if (ok != null && field(0) != null) { cOkTaps++; Journal.w(this, "👆 أضغط «" + labelOf(ok) + "»"); tap(ok); catLater(1500); return; }
        if (field(0) == null) {
            Data.Entry f = Data.find(this, Data.POSTS, e.id);
            if (f != null) { f.inCatalog = System.currentTimeMillis(); Data.put(this, Data.POSTS, f); }
            License.addCatalog(this);
            cOk++;
            Journal.w(this, "✅ انضاف «" + e.title + "» للكتالوج");
            cQueue.remove(0);
            cStage = C_NAV;
            paintBubble();
            h.removeCallbacks(cat);
            h.postDelayed(this::catNext, 2500 + rnd.nextInt(2500));
            return;
        }
        if (++cTries > 4) { catMiss("ما انحفظ (يمكن خانة ناقصة) — على الشاشة: " + dump()); return; }
        if (cTries == 2) { AccessibilityNodeInfo s = catWord(W_SAVE, false); if (s != null) tap(s); }
        catLater(1500);
    }

    /** The gallery picker: its newest files (the ad's, in order: cover, video, photos), then Done. */
    private void catPick() {
        boolean form = field(0) != null;
        if (!form) cLeftForm = true;
        if (form && cLeftForm && (cPicked > 0 || cManual)) { // back on the product page with the photos
            cImages = true;
            cStage = C_FORM; cTries = 0; cFillTries = 0;
            if (cManual) { cManual = false; paintBubble(); }
            Journal.w(this, "📷 رجعت لصفحة المنتج بالصور");
            catLater(1200);
            return;
        }
        if (cManual) { catLater(1500); return; } // you're picking; cUntil bounds the wait
        AccessibilityNodeInfo n;
        if (cPicked == 0) {
            if (!cGalleryTapped && (n = catWord(W_GALLERY, true)) != null) {
                cGalleryTapped = true;
                Journal.w(this, "👆 أضغط «" + labelOf(n) + "»");
                tap(n);
                catLater(1600);
                return;
            }
            // only the folder «متجري» is used: it holds this ad's files and nothing else
            if (cFolder == 0) {
                AccessibilityNodeInfo title = byIdAny("title");
                if (title != null && title.getText() != null && Album.NAME.equals(title.getText().toString().trim())) { cFolder = 2; catLater(300); return; }
                AccessibilityNodeInfo sp = byIdAny("gallery_spinner");
                if (sp == null) sp = catWord(new String[]{"Select folder", "اختيار مجلد", "اختر مجلدًا", "تحديد مجلد"}, true);
                if (sp == null) sp = title;
                if (sp == null) {
                    if (form && ++cTries > 3) { cStage = C_FORM; cTries = 0; catLater(500); return; } // the picker didn't open: try the button again
                    if (++cTries > 6) { Journal.w(this, "⚠️ ما لقيت زر المجلدات — " + dumpOf(otherRoots())); manualPick(false); return; }
                    catLater(1200);
                    return;
                }
                Journal.w(this, "📂 أفتح قائمة المجلدات");
                tap(sp);
                cFolder = 1; cTries = 0;
                catLater(1400);
                return;
            }
            if (cFolder == 1) {
                n = catWord(new String[]{Album.NAME}, true);
                if (n == null) {
                    if (++cFolderTries > 4) { Journal.w(this, "⚠️ ما لقيت مجلد «" + Album.NAME + "» — " + dumpOf(otherRoots())); manualPick(false); return; }
                    if (cFolderTries == 2) { // the list may need scrolling
                        for (AccessibilityNodeInfo r : otherRoots()) { AccessibilityNodeInfo sc = biggestScrollable(r); if (sc != null) { sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); break; } }
                    }
                    catLater(1200);
                    return;
                }
                Journal.w(this, "📂 أفتح مجلد «" + Album.NAME + "»");
                tap(n);
                cFolder = 2; cTries = 0;
                catLater(1600);
                return;
            }
            ArrayList<AccessibilityNodeInfo> cells = mediaCells();
            if (cells.size() != cPhotos) {
                if (++cTries > 3) {
                    Journal.w(this, "⚠️ في مجلد «" + Album.NAME + "» " + cells.size() + " ملف، وأنا حافظ " + cPhotos + " — ما أختار شي لحالي");
                    manualPick(false);
                    return;
                }
                catLater(1200);
                return;
            }
            // the cover (a photo) first, then the video, then the other photos
            ArrayList<Integer> ph = new ArrayList<>(), vd = new ArrayList<>();
            for (int i = 0; i < cells.size(); i++) (isVideoCell(cells.get(i)) ? vd : ph).add(i);
            ArrayList<Integer> order = new ArrayList<>();
            if (!ph.isEmpty()) order.add(ph.remove(0));
            order.addAll(vd);
            order.addAll(ph);
            cOrder = new int[order.size()];
            for (int i = 0; i < cOrder.length; i++) cOrder[i] = order.get(i);
            AccessibilityNodeInfo first = cells.get(cOrder[0]);
            boolean wa = first.getPackageName() != null && first.getPackageName().toString().startsWith("com.whatsapp");
            Journal.w(this, "📷 في مجلد «" + Album.NAME + "» " + cells.size() + " ملف (" + (cells.size() - vd.size()) + " صورة، " + vd.size() + " فيديو) — أختارهم بالترتيب");
            if (wa && cPhotos > 1) longPress(first); else tap(first);
            cPicked = 1; cTries = 0;
            catLater(1400);
            return;
        }
        if (cPicked < cPhotos) {
            if (!picked()) {
                if (++cTries > 2) { Journal.w(this, "⚠️ ما بان إن الملف انختار — " + dumpOf(otherRoots())); manualPick(false); return; }
                catLater(1000);
                return;
            }
            ArrayList<AccessibilityNodeInfo> cells = mediaCells();
            if (cells.size() != cPhotos) { Journal.w(this, "⚠️ تغيّرت الملفات في المجلد"); manualPick(false); return; }
            Journal.w(this, "📷 أختار " + (isVideoCell(cells.get(cOrder[cPicked])) ? "الفيديو" : "صورة") + " (" + (cPicked + 1) + " من " + cPhotos + ")");
            tap(cells.get(cOrder[cPicked]));
            cPicked++;
            cTries = 0;
            catLater(900 + rnd.nextInt(400));
            return;
        }
        if (cDone < 3 && ((n = byIdAny("gallery_done_btn")) != null || (n = catWord(W_DONE, true)) != null)) {
            cDone++;
            Journal.w(this, "✔️ أضغط «" + labelOf(n) + "»");
            tap(n);
            catLater(1600);
            return;
        }
        if (++cTries > 6) { Journal.w(this, "⚠️ ما رجعت لصفحة المنتج — " + dumpOf(otherRoots())); manualPick(false); return; }
        catLater(1200);
    }

    /** A visible view by its id (the part after «:id/»), in any window but متجري's. */
    private AccessibilityNodeInfo byIdAny(String id) {
        for (AccessibilityNodeInfo r : otherRoots()) {
            if (r.getPackageName() == null) continue;
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(r.getPackageName() + ":id/" + id);
            if (l != null) for (AccessibilityNodeInfo x : l) if (x.isVisibleToUser()) return x;
        }
        return null;
    }

    /** The picker's files on screen, in its order: WhatsApp's own cells by id, else any square cells. */
    private ArrayList<AccessibilityNodeInfo> mediaCells() {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        for (AccessibilityNodeInfo r : otherRoots()) {
            if (r.getPackageName() == null) continue;
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(r.getPackageName() + ":id/media_item_view");
            if (l != null) for (AccessibilityNodeInfo x : l) if (x.isVisibleToUser()) out.add(x);
            if (!out.isEmpty()) return out;
        }
        return pickCells();
    }

    private static boolean isVideoCell(AccessibilityNodeInfo cell) {
        ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
        st.add(cell);
        int guard = 0;
        while (!st.isEmpty() && guard++ < 60) {
            AccessibilityNodeInfo x = st.remove(st.size() - 1);
            if (x == null) continue;
            for (int i = 0; i < x.getChildCount(); i++) st.add(x.getChild(i));
            CharSequence d = x.getContentDescription(), t = x.getText();
            String all = ((d == null ? "" : d) + " " + (t == null ? "" : t)).toLowerCase();
            if (all.contains("video") || all.contains("فيديو") || all.matches("(?s).*\\b\\d{1,2}:\\d{2}\\b.*")) return true;
        }
        return false;
    }

    /** When the picker can't be read: you pick the photos, the bubble waits and goes on. */
    private void manualPick(boolean openIt) {
        cManual = true;
        Journal.w(this, "🙋 طلبت منك تختار الصور");
        toast((openIt ? "📷 اضغط إضافة الصور، و" : "📷 ") + "افتح مجلد «" + Album.NAME + "» واختر الغلاف، بعدين الفيديو، بعدين الصور ("
                + cPhotos + (cPhotos == 1 ? " ملف" : " ملفات") + ") واضغط ✓ — وأنا أكمل");
        cUntil = Math.max(cUntil, System.currentTimeMillis() + 120_000);
        paintBubble();
        catLater(1500);
    }

    private void catMiss(String why) {
        h.removeCallbacks(cat);
        String id = cQueue.isEmpty() ? "" : cQueue.remove(0);
        Data.Entry e = id.isEmpty() ? null : Data.find(this, Data.POSTS, id);
        cMissed.add(e == null ? "؟" : e.title);
        Journal.w(this, "❌ " + (e == null ? "" : "«" + e.title + "»: ") + why);
        cFresh = true; // the next one starts from WhatsApp's home
        if (cQueue.isEmpty()) { catDone(); return; }
        cStage = C_NAV;
        h.postDelayed(this::catNext, 2000);
    }

    /** Tapping the 🛒 bubble: stop now. */
    private void catStop() {
        Journal.w(this, "⏹ وقفت الإضافة للكتالوج بطلبك");
        cQueue.clear();
        catDone();
    }

    private void catDone() {
        cStage = C_OFF;
        cManual = false;
        h.removeCallbacks(cat);
        paintBubble();
        String msg = "🛒 انضاف للكتالوج " + cOk + (cMissed.isEmpty() ? "" : "، وما قدرت في " + cMissed.size() + ": " + String.join("، ", cMissed));
        Journal.w(this, "🏁 " + msg);
        toast(msg + (cOk > 0 ? "\nواتساب يراجعها قبل ما تطلع للعملاء" : ""));
        // the saved copies go once WhatsApp has had time to upload them (not if another run started meanwhile)
        android.content.Context app = getApplicationContext();
        h.postDelayed(() -> { if (cStage == C_OFF) new Thread(() -> Album.clear(app)).start(); }, 10 * 60_000L);
    }

    /** A visible word in a window (text or description, the whole label): WhatsApp's windows, or every app's. */
    private AccessibilityNodeInfo catWord(String[] words, boolean anyApp) {
        for (AccessibilityNodeInfo r : anyApp ? otherRoots() : waRoots()) for (String w : words) {
            List<AccessibilityNodeInfo> f = r.findAccessibilityNodeInfosByText(w);
            if (f == null) continue;
            for (AccessibilityNodeInfo n : f) {
                if (!n.isVisibleToUser() || n.isEditable()) continue;
                CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                if (t != null && t.toString().trim().equalsIgnoreCase(w)) return n;
            }
        }
        return null;
    }

    /** Every window on screen but متجري's own and the keyboard: WhatsApp, and the phone's photo picker. */
    private ArrayList<AccessibilityNodeInfo> otherRoots() {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null) continue;
                String p = r.getPackageName().toString();
                if (p.equals(getPackageName()) || p.equals("com.android.systemui")) continue;
                out.add(r);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String labelOf(AccessibilityNodeInfo n) {
        CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
        if (t == null) { String id = n.getViewIdResourceName(); return id == null ? "؟" : id.substring(id.lastIndexOf('/') + 1); }
        return clip(t.toString().trim(), 30);
    }

    /**
     * The product page's boxes, told apart by hint, label or id: 0 = name, 1 = price, 2 = description.
     * The page has several boxes, so a lone box (a search, a chat) never counts.
     */
    private AccessibilityNodeInfo field(int which) {
        ArrayList<AccessibilityNodeInfo> eds = new ArrayList<>();
        for (AccessibilityNodeInfo r : waRoots()) allEditable(r, 0, eds);
        if (eds.size() < 2) return null;
        for (AccessibilityNodeInfo e : eds) {
            String l = fieldLabel(e);
            if (which == 0 && (l.contains("name") || l.contains("title") || l.contains("اسم")) && !l.contains("search") && !l.contains("بحث")) return e;
            if (which == 1 && (l.contains("price") || l.contains("سعر")) && !l.matches("(?s).*(sale|تخفيض|خصم|البيع|العرض).*")) return e;
            if (which == 2 && (l.contains("descr") || l.contains("وصف"))) return e;
        }
        return null;
    }

    private static String fieldLabel(AccessibilityNodeInfo e) {
        StringBuilder sb = new StringBuilder();
        CharSequence hint = e.getHintText();
        if (hint != null) sb.append(hint).append(' ');
        CharSequence d = e.getContentDescription();
        if (d != null) sb.append(d).append(' ');
        String id = e.getViewIdResourceName();
        if (id != null) sb.append(id.substring(id.lastIndexOf('/') + 1)).append(' ');
        if (sb.length() == 0) { // a label written beside the box
            AccessibilityNodeInfo p = e.getParent();
            if (p != null) for (int i = 0; i < p.getChildCount(); i++) {
                AccessibilityNodeInfo ch = p.getChild(i);
                if (ch != null && !ch.isEditable() && ch.getText() != null) sb.append(ch.getText()).append(' ');
            }
        }
        return sb.toString().toLowerCase();
    }

    private static boolean sameText(AccessibilityNodeInfo n, String v) {
        n.refresh();
        CharSequence t = n.getText();
        return t != null && t.toString().trim().equals(v.trim());
    }

    private static boolean setText(AccessibilityNodeInfo n, String v) {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, v);
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    /** The photo slot on the product page, when it has no words: something to tap whose description speaks of photos. */
    private AccessibilityNodeInfo imageSlot() {
        for (AccessibilityNodeInfo r : waRoots()) {
            ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
            st.add(r);
            int guard = 0;
            while (!st.isEmpty() && guard++ < 2000) {
                AccessibilityNodeInfo n = st.remove(st.size() - 1);
                if (n == null) continue;
                for (int i = n.getChildCount() - 1; i >= 0; i--) st.add(n.getChild(i));
                if (!n.isVisibleToUser() || n.isEditable() || !n.isClickable()) continue;
                CharSequence t = n.getContentDescription() != null ? n.getContentDescription() : n.getText();
                if (t == null) continue;
                String s = t.toString().toLowerCase();
                for (String w : new String[]{"photo", "image", "media", "صور", "صورة", "وسائط"}) if (s.contains(w)) return n;
            }
        }
        return null;
    }

    /** The photos in a picker on screen, in the picker's own order (the newest first): square cells without words. */
    private ArrayList<AccessibilityNodeInfo> pickCells() {
        ArrayList<AccessibilityNodeInfo> out = new ArrayList<>();
        for (AccessibilityNodeInfo r : otherRoots()) {
            AccessibilityNodeInfo grid = biggestScrollable(r);
            if (grid == null) continue;
            android.graphics.Rect gb = new android.graphics.Rect();
            grid.getBoundsInScreen(gb);
            for (int i = 0; i < grid.getChildCount(); i++) {
                AccessibilityNodeInfo ch = grid.getChild(i);
                if (ch == null || !ch.isVisibleToUser()) continue;
                android.graphics.Rect b = new android.graphics.Rect();
                ch.getBoundsInScreen(b);
                if (b.width() < gb.width() / 8 || b.width() > gb.width() * 0.6) continue; // a cell, not a whole row
                if (Math.abs(b.width() - b.height()) > b.width() / 3) continue;            // about square
                if (hasWords(ch)) continue;                                                // an album shows its name
                out.add(ch);
            }
            if (!out.isEmpty()) return out;
        }
        return out;
    }

    private static boolean hasWords(AccessibilityNodeInfo cell) {
        ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
        st.add(cell);
        int guard = 0;
        while (!st.isEmpty() && guard++ < 60) {
            AccessibilityNodeInfo n = st.remove(st.size() - 1);
            if (n == null) continue;
            for (int i = 0; i < n.getChildCount(); i++) st.add(n.getChild(i));
            CharSequence t = n.getText();
            if (t != null && !t.toString().trim().isEmpty() && !t.toString().trim().matches("[0-9٠-٩:]+")) return true; // a video's length is fine
        }
        return false;
    }

    /** Does the picker show that a photo is chosen (a tick on a cell, or «1 selected»)? */
    private boolean picked() {
        for (AccessibilityNodeInfo cell : pickCells()) {
            ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
            st.add(cell);
            int guard = 0;
            while (!st.isEmpty() && guard++ < 60) {
                AccessibilityNodeInfo n = st.remove(st.size() - 1);
                if (n == null) continue;
                if (n.isChecked() || n.isSelected()) return true;
                for (int i = 0; i < n.getChildCount(); i++) st.add(n.getChild(i));
            }
        }
        for (AccessibilityNodeInfo r : otherRoots()) {
            ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
            st.add(r);
            int guard = 0;
            while (!st.isEmpty() && guard++ < 1500) {
                AccessibilityNodeInfo n = st.remove(st.size() - 1);
                if (n == null) continue;
                for (int i = 0; i < n.getChildCount(); i++) st.add(n.getChild(i));
                CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                if (t == null || !n.isVisibleToUser()) continue;
                String s = t.toString().toLowerCase();
                if (s.matches("(?s).*\\d+\\s*(selected|محدد|محددة|مختار).*") || s.contains("تم تحديد") || s.matches("(?s).*\\(\\s*\\d+\\s*\\).*")) return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ saving a group's members to the phone's contacts
    //
    // From the open group: tap its name (group info), tap «View all» if there, scroll the members to the end and keep
    // every number shown (saved contacts show a name, so only unsaved numbers come). Then the owner confirms, and they
    // are saved as «<group> 1», «<group> 2»… — skipping any number already in the contacts and your own.

    private static final java.util.regex.Pattern PHONE = java.util.regex.Pattern.compile("^\\s*\\u202A?\\+?[0-9٠-٩][0-9٠-٩ \\-\\u00A0()]{7,}[0-9٠-٩]\\u202C?\\s*$");
    private int mStage, mTries, mStill, mScrolls, mSame, mLimit = Integer.MAX_VALUE;
    private String mSig = "";

    /** A real finger drag up the list: about half its height (or {@code reach} of it), a little different each time,
     *  and never over the bubble. */
    private boolean fingerSwipe(AccessibilityNodeInfo list) { return fingerSwipe(list, 0.40f); }

    private boolean fingerSwipe(AccessibilityNodeInfo list, float reach) {
        android.graphics.Rect b = new android.graphics.Rect();
        list.getBoundsInScreen(b);
        if (b.height() < 200 || b.width() < 100) return false;
        float x = b.exactCenterX() + (rnd.nextFloat() - 0.5f) * b.width() * 0.3f;
        if (bubble != null && bubble.isShown()) { // keep the finger off the bubble
            int[] at = new int[2];
            bubble.getLocationOnScreen(at);
            float bl = at[0] - px(20), br = at[0] + bubble.getWidth() + px(20);
            if (x >= bl && x <= br) x = (at[0] + bubble.getWidth() / 2f) > b.exactCenterX() ? b.left + b.width() * 0.3f : b.right - b.width() * 0.3f;
        }
        float y0 = b.bottom - b.height() * (0.12f + rnd.nextFloat() * 0.08f);
        float len = Math.min(b.height() * (reach + rnd.nextFloat() * 0.12f), y0 - b.top - 10);
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(x, y0);
        p.quadTo(x + (rnd.nextFloat() - 0.5f) * 30, y0 - len / 2, x + (rnd.nextFloat() - 0.5f) * 40, y0 - len);
        long dur = 650 + rnd.nextInt(350);
        try {
            return dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                    .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, dur)).build(), null, null);
        } catch (Exception e) { return false; }
    }

    /** «View all», «Read more», «عرض المزيد»… — the buttons that show more of the members. */
    private static final String[] MORE_WORDS = {"View all", "See all", "Read more", "See more", "Show more", "Load more", "more",
            "عرض الكل", "عرض جميع", "مشاهدة الكل", "اقرأ المزيد", "قراءة المزيد", "عرض المزيد", "إظهار المزيد", "المزيد", "اقرأ زيادة"};
    private static final java.util.regex.Pattern MORE_TEXT = java.util.regex.Pattern.compile(
            "(?i)^\\s*(view all|see all|read more|see more|show more|load more|عرض الكل|عرض جميع|مشاهدة الكل|اقرأ المزيد|قراءة المزيد|عرض المزيد|إظهار المزيد|المزيد|اقرأ زيادة)(?!\\p{L}).{0,20}$"
            + "|(?i)^\\s*\\(?[0-9٠-٩]+\\)?\\s*(more|آخرين|أخرى|المزيد)\\s*$");
    private final java.util.HashMap<String, Integer> mMoreTaps = new java.util.HashMap<>();

    /** Taps one «more» button on screen (each one at most twice), true if it did. */
    private boolean tapMore() {
        if (mMoreTaps.size() > 30) return false;
        for (AccessibilityNodeInfo w : waRoots()) for (String word : MORE_WORDS) {
            List<AccessibilityNodeInfo> l = w.findAccessibilityNodeInfosByText(word);
            if (l == null) continue;
            for (AccessibilityNodeInfo n : l) {
                if (!n.isVisibleToUser() || n.isEditable()) continue;
                CharSequence ct = n.getText() != null ? n.getText() : n.getContentDescription();
                if (ct == null) continue;
                String t = ct.toString().replaceAll("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]", "").trim();
                if (t.length() > 40 || !MORE_TEXT.matcher(t).find()) continue;
                android.graphics.Rect r = new android.graphics.Rect();
                n.getBoundsInScreen(r);
                String key = t + "@" + (r.top / 40);
                int k = mMoreTaps.getOrDefault(key, 0);
                if (k >= 2) continue;
                mMoreTaps.put(key, k + 1);
                Journal.w(this, "📋 ضغطت «" + t + "»");
                tap(n);
                return true;
            }
        }
        return false;
    }

    /** What the members list shows right now (all its texts): unchanged after a scroll = the end. */
    private static String screenSig(AccessibilityNodeInfo list) {
        if (list == null) return "";
        StringBuilder sb = new StringBuilder();
        ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
        st.add(list);
        int guard = 0;
        while (!st.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = st.remove(st.size() - 1);
            if (n == null) continue;
            for (int i = n.getChildCount() - 1; i >= 0; i--) st.add(n.getChild(i));
            if (n.getText() != null && n.isVisibleToUser()) sb.append(n.getText()).append('|');
        }
        return sb.toString();
    }
    private String mGroup = "";
    /** number -> the name they wrote for themselves in WhatsApp («~ …»), or "" */
    private final java.util.LinkedHashMap<String, String> mNums = new java.util.LinkedHashMap<>();

    /** The contact name from the owner's pattern: {جروب} {رقم} {اسمه}. */
    static String contactName(android.content.Context c, String group, int n, String own) {
        return contactName(c, group, n, own, Data.prefs(c).getString("cnPattern", "{جروب} {رقم} {اسمه}"));
    }

    static String contactName(android.content.Context c, String group, int n, String own, String pat) {
        if (pat.trim().isEmpty()) pat = "{جروب} {رقم} {اسمه}";
        String s = pat.replace("{جروب}", group).replace("{رقم}", String.valueOf(n)).replace("{اسمه}", own == null ? "" : own);
        s = s.replaceAll("\\s+", " ").replaceAll("^[\\s\\-–|•]+|[\\s\\-–|•]+$", "").trim();
        return s.isEmpty() ? group + " " + n : s;
    }

    /** The «~ name» written next to a member's number in the same row. */
    private static String ownName(AccessibilityNodeInfo numNode) {
        AccessibilityNodeInfo row = numNode.getParent();
        for (int up = 0; up < 3 && row != null; up++) {
            ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
            st.add(row);
            int guard = 0;
            while (!st.isEmpty() && guard++ < 60) {
                AccessibilityNodeInfo n = st.remove(st.size() - 1);
                if (n == null) continue;
                for (int i = 0; i < n.getChildCount(); i++) st.add(n.getChild(i));
                if (n.getText() == null) continue;
                String t = n.getText().toString().trim();
                if (t.startsWith("~")) {
                    t = t.replaceFirst("^~\\s*", "").replaceAll("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]", "").trim();
                    return t.length() > 40 ? t.substring(0, 40) : t;
                }
            }
            row = row.getParent();
        }
        return "";
    }

    private void startMembers(String group) {
        Journal.w(this, "📇 ضغطت «احفظ أرقام أعضاء الجروب» في «" + group + "»");
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            Journal.w(this, "📇 ناقصة صلاحية جهات الاتصال — أفتح متجري يطلبها");
            toast("اسمح لمتجري بجهات الاتصال، وارجع اضغط 📇 مرة ثانية");
            try {
                startActivity(new Intent(this, MainActivity.class).putExtra("askContacts", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            } catch (Exception ignored) {}
            return;
        }
        mGroup = group.replaceAll("[\\p{So}\\p{Cn}\\u200d\\ufe0f]", "").replaceAll("\\s+", " ").trim();
        if (mGroup.isEmpty()) mGroup = "جروب";
        if (!License.usable(this)) { trialPanel(License.TRIAL_OVER); return; }
        mLimit = License.numsLeft(this, mGroup);
        if (mLimit <= 0) { trialPanel(License.trialStop("تحفظ " + License.TRIAL_NUMS + " أرقام بس من كل جروب، وخلصتها في هذا الجروب")); return; }
        mNums.clear(); mStage = 1; mTries = 0; mStill = 0; mScrolls = 0; mSame = 0; mSig = ""; mMoreTaps.clear();
        Journal.w(this, "━━ 📇 أجمع أرقام «" + group + "»");
        toast("📇 أفتح معلومات الجروب… لا تلمس الشاشة");
        h.removeCallbacks(members);
        h.postDelayed(members, 300);
    }

    private void membersStop(String why) {
        mStage = 0;
        h.removeCallbacks(members);
        paintBubble();
        if (why != null) { Journal.w(this, "❌ " + why); toast(why); }
    }

    /** Every phone number written on screen right now. */
    private int grabNumbers() {
        int before = mNums.size();
        String me = Publish.myNum(this);
        for (AccessibilityNodeInfo w : waRoots()) {
            ArrayList<AccessibilityNodeInfo> st = new ArrayList<>();
            st.add(w);
            int guard = 0;
            while (!st.isEmpty() && guard++ < 4000) {
                AccessibilityNodeInfo n = st.remove(st.size() - 1);
                if (n == null) continue;
                for (int i = 0; i < n.getChildCount(); i++) st.add(n.getChild(i));
                if (n.getText() == null || n.isEditable()) continue;
                String t = n.getText().toString();
                if (!PHONE.matcher(t).matches()) continue;
                String num = Num.canon(t.replaceAll("[^0-9٠-٩+]", ""));
                if (num.replace("+", "").length() < 9) continue;
                if (!me.isEmpty() && num.replace("+", "").endsWith(me.length() > 9 ? me.substring(me.length() - 9) : me)) continue;
                String own = ownName(n);
                if (!mNums.containsKey(num) || (mNums.get(num).isEmpty() && !own.isEmpty())) mNums.put(num, own);
            }
        }
        return mNums.size() - before;
    }

    private final Runnable members = new Runnable() {
        @Override public void run() {
            if (mStage == 0) return;
            if (bubble != null) { bubble.setText("📇\n" + mNums.size()); bubble.setTextSize(13); }
            if (mStage == 1) { // open group info by tapping the chat's title
                AccessibilityNodeInfo chat = chatRoot();
                if (chat == null) { mStage = 2; h.postDelayed(this, 1200); return; }
                AccessibilityNodeInfo t = null;
                for (AccessibilityNodeInfo w : waRoots()) {
                    List<AccessibilityNodeInfo> l = w.findAccessibilityNodeInfosByViewId(waPkg + ":id/conversation_contact_name");
                    if (l != null && !l.isEmpty()) { t = l.get(0); break; }
                }
                if (t != null) tap(t);
                else if (++mTries > 4) { membersStop("ما قدرت أفتح معلومات الجروب — افتحها بنفسك وضغط الفقاعة ← 📇 مرة ثانية"); return; }
                h.postDelayed(this, 1600);
                return;
            }
            // mStage 2: on the info / members screen
            if (chatRoot() != null) { if (++mTries > 8) { membersStop("ما انفتحت معلومات الجروب"); return; } h.postDelayed(this, 900); return; }
            int got = grabNumbers();
            if (mNums.size() >= mLimit) { Journal.w(ShopBubble.this, "🎁 جمعت " + mNums.size() + " — حد التجربة"); membersDone(); return; }
            if (tapMore()) { mSame = 0; mSig = ""; h.postDelayed(this, 1800); return; }
            AccessibilityNodeInfo list = null;
            for (AccessibilityNodeInfo w : waRoots()) { list = biggestScrollable(w); if (list != null) break; }
            // the end is when the list itself stops changing — not when a page has no new numbers (saved members show names)
            String sig = screenSig(list);
            mSame = sig.equals(mSig) ? mSame + 1 : 0;
            mSig = sig;
            Journal.w(ShopBubble.this, "📇 نزلة " + mScrolls + ": +" + got + " رقم (المجموع " + mNums.size() + ")" + (mSame > 0 ? " — الشاشة ما تغيّرت" : ""));
            // unchanged: don't stop yet — a longer drag, then the list's own scroll, then a long drag with more wait
            if (mSame >= 4 || list == null && ++mStill >= 3 || ++mScrolls > 600) { membersDone(); return; }
            if (list != null) {
                boolean ok;
                if (mSame == 2) ok = list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) || fingerSwipe(list, 0.60f);
                else ok = fingerSwipe(list, mSame == 0 ? 0.40f : 0.62f);
                if (!ok) list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                if (mSame > 0) Journal.w(ShopBubble.this, "↕ أجرب " + (mSame == 2 ? "تمرير القائمة نفسها" : "سحبة أطول"));
            }
            h.postDelayed(this, (mSame >= 3 ? 2600 : 1200) + rnd.nextInt(900)); // about a hand's pace, never the same twice
        }
    };

    private void membersDone() {
        mStage = 0;
        paintBubble();
        ArrayList<String> found = new ArrayList<>(mNums.keySet());
        java.util.HashMap<String, String> owns = new java.util.HashMap<>(mNums);
        boolean trial = !License.licensed(this);
        ArrayList<String> nums = trial && found.size() > mLimit ? new ArrayList<>(found.subList(0, mLimit)) : found;
        Journal.w(this, "📇 لقيت " + nums.size() + " رقم غير محفوظ في «" + mGroup + "»");
        if (nums.isEmpty()) { toast("ما لقيت أرقام غير محفوظة — كلهم عندك"); return; }
        int start = Data.prefs(this).getInt("cn:" + mGroup, 0) + 1;
        String sampleOwn = "";
        for (String n : nums) { String o = owns.get(n); if (o != null && !o.isEmpty()) { sampleOwn = o; break; } }
        String own = sampleOwn;
        int withName = 0;
        for (String n : nums) { String o = owns.get(n); if (o != null && !o.isEmpty()) withName++; }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 18));
        box.setElevation(px(12));
        box.setPadding(px(14), px(12), px(14), px(12));
        box.addView(tv(this, "📇 لقيت " + nums.size() + " رقم غير محفوظ", 17, INK, true));
        if (trial) box.addView(tv(this, "🎁 في التجربة المجانية تحفظ " + License.TRIAL_NUMS + " أرقام بس من كل جروب", 13, RED, true));
        box.addView(tv(this, withName + " منهم كاتبين اسم لأنفسهم. اكتب طريقة الاسم:", 13, MUTED, false));

        android.widget.EditText pat = new android.widget.EditText(this);
        pat.setText(Data.prefs(this).getString("cnPattern", "{جروب} {رقم} {اسمه}"));
        pat.setTextSize(16);
        pat.setSingleLine(true);
        pat.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        pat.setBackground(round(this, WHITE, 12));
        pat.setPadding(px(12), px(10), px(12), px(10));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = px(8);
        box.addView(pat, pp);

        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, px(6), 0, 0);
        for (String[] ch : new String[][]{{"+ جروب", "{جروب}"}, {"+ رقم", "{رقم}"}, {"+ اسمه", "{اسمه}"}, {"مسح", ""}}) {
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, px(38), 1);
            if (chips.getChildCount() > 0) cp.setMarginStart(px(5));
            chips.addView(button(this, ch[0], PALE, ch[1].isEmpty() ? RED : INK, v -> {
                if (ch[1].isEmpty()) { pat.setText(""); return; }
                int at = Math.max(0, pat.getSelectionStart());
                String t = pat.getText().toString();
                String ins = (at > 0 && t.charAt(at - 1) != ' ' ? " " : "") + ch[1] + " ";
                pat.getText().insert(at, ins);
            }), cp);
        }
        box.addView(chips);

        TextView prev = tv(this, "", 14, GREEN, true);
        prev.setPadding(0, px(8), 0, 0);
        box.addView(prev);
        Runnable upd = () -> prev.setText("مثال: «" + contactName(this, mGroup, start, own, pat.getText().toString()) + "»");
        upd.run();
        pat.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { upd.run(); }
        });

        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, px(10), 0, 0);
        String group = mGroup;
        r.addView(button(this, "💾 احفظهم", OK, WHITE, v -> {
            String pt = pat.getText().toString().trim();
            Data.prefs(this).edit().putString("cnPattern", pt.isEmpty() ? "{جروب} {رقم} {اسمه}" : pt).apply();
            hidePanel();
            saveContacts(nums, owns, group);
        }), new LinearLayout.LayoutParams(0, px(46), 1.4f));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, px(46), 1);
        cp.setMarginStart(px(6));
        r.addView(button(this, "إلغاء", GREEN2, 0xFFF3E9D2, v -> hidePanel()), cp);
        box.addView(r);

        // focusable, so the keyboard can type in the pattern box; sits high so the keyboard doesn't cover it
        WindowManager.LayoutParams p = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.92), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = px(70);
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        hidePanel();
        panel = box;
        try { wm.addView(panel, p); } catch (Exception ex) { panel = null; }
    }

    private void limitOr(IllegalStateException ex) {
        if (ex instanceof License.Limit) trialPanel(ex.getMessage()); else toast(ex.getMessage());
    }

    /** A trial limit (or the end of the trial): the message and «اطلب التفعيل». */
    private void trialPanel(String msg) {
        Journal.w(this, "🎁 " + msg.replace("\n", " "));
        hidePanel();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 18));
        box.setElevation(px(12));
        box.setPadding(px(16), px(14), px(16), px(14));
        box.addView(tv(this, "🎁 التجربة المجانية", 18, INK, true));
        TextView m = tv(this, msg, 15, INK, false);
        m.setPadding(0, px(6), 0, 0);
        box.addView(m);
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, px(12), 0, 0);
        r.addView(button(this, "💬 اطلب التفعيل", OK, WHITE, v -> {
            hidePanel();
            try { startActivity(new Intent(this, LicenseActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
        }), new LinearLayout.LayoutParams(0, px(46), 1.4f));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, px(46), 1);
        cp.setMarginStart(px(6));
        r.addView(button(this, "حسناً", GREEN2, 0xFFF3E9D2, v -> hidePanel()), cp);
        box.addView(r);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.9), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        panel = box;
        try { wm.addView(panel, p); } catch (Exception ex) { panel = null; toast(msg); }
    }

    private boolean inContacts(String num) {
        try (Cursor c = getContentResolver().query(android.net.Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(num)),
                new String[]{ContactsContract.PhoneLookup._ID}, null, null, null)) {
            return c != null && c.moveToFirst();
        } catch (Exception e) { return false; }
    }

    private void saveContacts(ArrayList<String> nums, java.util.Map<String, String> owns, String group) {
        toast("💾 أحفظ…");
        new Thread(() -> {
            int saved = 0, had = 0;
            String err = null;
            // continue numbering after what's already saved under this name
            int next = Data.prefs(this).getInt("cn:" + group, 0) + 1;
            try {
                ArrayList<android.content.ContentProviderOperation> ops = new ArrayList<>();
                for (String n : nums) {
                    String num = n.startsWith("+") ? n : "+" + n;
                    if (inContacts(num)) { had++; continue; }
                    int back = ops.size();
                    ops.add(android.content.ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build());
                    ops.add(android.content.ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, back)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contactName(this, group, next, owns.get(n))).build());
                    ops.add(android.content.ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, back)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, num)
                            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build());
                    next++; saved++;
                    if (ops.size() >= 300) { getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops); ops.clear(); }
                }
                if (!ops.isEmpty()) getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
                Data.prefs(this).edit().putInt("cn:" + group, next - 1).apply();
                License.addNums(this, group, saved);
            } catch (Exception ex) { err = ex.getMessage() == null ? ex.toString() : ex.getMessage(); }
            int s = saved, hd = had;
            String e = err;
            h.post(() -> {
                String msg = e != null ? "❌ ما انحفظوا كلهم (" + s + " انحفظ): " + e
                        : "✅ انحفظ " + s + " رقم باسم «" + group + "»" + (hd > 0 ? " — و" + hd + " موجودين من قبل" : "");
                Journal.w(this, "📇 " + msg);
                toast(msg);
                if (e == null && !License.licensed(this) && License.numsLeft(this, group) <= 0)
                    h.postDelayed(() -> trialPanel("✅ انحفظ " + s + " رقم.\n" + License.trialStop("تحفظ " + License.TRIAL_NUMS
                            + " أرقام بس من كل جروب، ما نقدر نكمل في هذا الجروب")), 1800);
            });
        }).start();
    }

    // ------------------------------------------------------------------ smart reply in private chats

    /** A group of yours, or a chat whose messages carry the sender's name (a group). */
    private boolean isGroupChat(String title) {
        for (String g : Data.groups(this)) if (sameName(title, norm(g))) return true;
        AccessibilityNodeInfo chat = chatRoot();
        if (chat == null) return false;
        List<AccessibilityNodeInfo> l = chat.findAccessibilityNodeInfosByViewId(waPkg + ":id/name_in_group");
        return l != null && !l.isEmpty();
    }

    /** The open chat's number when it can be known (title is a number, a person in your lists, or a saved contact), else its title. */
    private String chatNumber(String title) {
        String d = title.replaceAll("[^0-9٠-٩+]", "");
        if (d.length() >= 9) return Num.canon(d);
        for (Data.Person pp : Data.persons(this)) if (!pp.name.isEmpty() && pp.name.trim().equals(title.trim())) return pp.num;
        try { String n = numberByName(title); if (n != null && !n.isEmpty()) return Num.canon(n); } catch (Exception ignored) {}
        return title;
    }

    /** The messages on screen in the open chat, oldest first: {"me"|"them", text}. */
    private ArrayList<String[]> readChat() {
        ArrayList<String[]> out = new ArrayList<>();
        AccessibilityNodeInfo chat = chatRoot();
        if (chat == null) return out;
        AccessibilityNodeInfo list = messageList(chat);
        if (list == null) return out;
        for (int i = 0; i < list.getChildCount(); i++) {
            AccessibilityNodeInfo row = list.getChild(i);
            if (row == null) continue;
            boolean mine = byIdSuffix(row, ":id/status") != null;
            StringBuilder sb = new StringBuilder();
            ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
            stack.add(row);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 300) {
                AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
                if (n == null) continue;
                for (int k = n.getChildCount() - 1; k >= 0; k--) stack.add(n.getChild(k));
                String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
                if (n.getText() == null || id.endsWith(":id/date") || id.endsWith(":id/status")) continue;
                if (id.endsWith("message_text") || id.endsWith("caption") || id.endsWith(":id/text")) sb.append(n.getText()).append(' ');
            }
            String t = sb.toString().trim();
            if (t.isEmpty()) {
                CharSequence d = row.getContentDescription();
                if (d != null) t = d.toString().trim();
            }
            if (t.isEmpty() || t.length() > 1200) continue;
            out.add(new String[]{mine ? "me" : "them", t});
        }
        while (out.size() > 14) out.remove(0);
        return out;
    }

    private void suggestReply(String customer) {
        ArrayList<String[]> msgs = readChat();
        boolean any = false;
        for (String[] m : msgs) if ("them".equals(m[0])) any = true;
        if (!any) { toast("ما لقيت رسالة من العميل على الشاشة — انزل لآخر المحادثة"); return; }
        if (Ai.key(this).isEmpty()) { toast("حط مفتاح Claude في متجري ← الإعداد ← 💬 الرد الذكي"); return; }
        showReply(customer, msgs, null, null);
        new Thread(() -> {
            String txt = null, err = null;
            try { txt = Ai.suggest(this, msgs, customer); } catch (Exception ex) { err = ex.getMessage() == null ? ex.toString() : ex.getMessage(); }
            String ft = txt, fe = err;
            h.post(() -> { if (replyBox != null) showReply(customer, msgs, ft, fe); });
        }).start();
    }

    private View replyBox;

    /** The suggestion window: nothing goes out until the owner presses Send in WhatsApp. */
    private void showReply(String customer, ArrayList<String[]> msgs, String text, String err) {
        hidePanel();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(round(this, CREAM, 18));
        box.setElevation(px(12));
        box.setPadding(px(14), px(12), px(14), px(12));
        box.addView(tv(this, "💬 رد مقترح" + (customer.isEmpty() ? "" : " لـ" + customer), 17, INK, true));
        String body = text != null ? text : err != null ? "⚠️ " + err : "⏳ أقرأ المحادثة وأكتب رد…";
        TextView t = tv(this, body, 16, err != null ? RED : INK, false);
        t.setTextIsSelectable(false);
        t.setPadding(px(10), px(10), px(10), px(10));
        t.setBackground(round(this, WHITE, 12));
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        LinearLayout.LayoutParams svp = new LinearLayout.LayoutParams(-1, -2);
        svp.topMargin = px(8);
        box.addView(sv, svp);
        if (text != null) {
            LinearLayout r1 = new LinearLayout(this);
            r1.setPadding(0, px(10), 0, 0);
            r1.addView(button(this, "✍️ حطه في الرسالة", OK, WHITE, v -> {
                hidePanel();
                setEntry(text);
                Journal.w(this, "💬 حطيت رد مقترح لـ" + customer);
            }), new LinearLayout.LayoutParams(0, px(46), 1.4f));
            LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, px(46), 1);
            p2.setMarginStart(px(6));
            r1.addView(button(this, "📋 انسخ", PALE, INK, v -> {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("متجري", text));
                hidePanel();
                toast("نسخته");
            }), p2);
            box.addView(r1);
        }
        LinearLayout r2 = new LinearLayout(this);
        r2.setPadding(0, px(6), 0, 0);
        if (text != null || err != null) {
            r2.addView(button(this, "🔄 اقتراح ثاني", PALE, INK, v -> { hidePanel(); suggestReply(customer); }),
                    new LinearLayout.LayoutParams(0, px(42), 1));
        }
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, px(42), 1);
        p3.setMarginStart(px(6));
        r2.addView(button(this, "إغلاق", GREEN2, 0xFFF3E9D2, v -> { hidePanel(); replyBox = null; }), p3);
        box.addView(r2);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.9), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        panel = box;
        replyBox = box;
        try { wm.addView(panel, p); } catch (Exception ex) { panel = null; replyBox = null; }
    }

    /** Puts text in WhatsApp's message box in place of what's there; the owner edits it and presses Send. */
    private void setEntry(String text) {
        AccessibilityNodeInfo chat = chatRoot();
        AccessibilityNodeInfo entry = null;
        if (chat != null) {
            List<AccessibilityNodeInfo> l = chat.findAccessibilityNodeInfosByViewId(waPkg + ":id/entry");
            if (l != null && !l.isEmpty()) entry = l.get(0);
        }
        if (entry != null) {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            if (entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) { toast("✅ انكتب — عدّله إذا تبي واضغط إرسال"); return; }
        }
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("متجري", text));
        toast("نسخته — الصقه في الرسالة");
    }

    private static String photosLabel(Data.Entry e) { return e.images.isEmpty() ? "" : "📷 " + e.images.size(); }

    private TextView head(String t) {
        TextView h = tv(this, t, 13, 0xFF8A7A50, true);
        h.setPadding(0, px(10), 0, px(2));
        return h;
    }

    private String pSection = "";
    private static final java.util.concurrent.ExecutorService COV = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** One ad in the panel: a tick, its name (and price), and its picture. Tapping the row ticks it. */
    private View adRow(Data.Entry e, java.util.Set<String> picked) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, px(3), 0, px(3));
        CheckBox cb = new CheckBox(this);
        String sub = (e.price.trim().isEmpty() ? "" : "💰 " + e.price.trim() + "  ") + Data.mediaLabel(e);
        cb.setText((e.pinned ? "⭐ " : "") + e.title + (sub.isEmpty() ? "" : "\n" + sub));
        cb.setTextSize(15);
        cb.setTextColor(INK);
        cb.setTypeface(Typeface.DEFAULT);
        cb.setPadding(px(4), px(4), px(4), px(4));
        cb.setChecked(picked.contains(e.id));
        cb.setOnCheckedChangeListener((v, on) -> { if (on) picked.add(e.id); else picked.remove(e.id); });
        r.addView(cb, new LinearLayout.LayoutParams(0, -2, 1));
        int s = px(48);
        String key = Data.coverKey(e, s);
        if (key != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setBackground(round(this, PALE, 10));
            android.graphics.Bitmap b = Data.coverCached(key);
            if (b != null) iv.setImageBitmap(b);
            else {
                iv.setTag(key);
                android.content.Context app = getApplicationContext();
                COV.execute(() -> {
                    android.graphics.Bitmap bm = Data.cover(app, e, s);
                    if (bm != null) h.post(() -> { if (key.equals(iv.getTag())) iv.setImageBitmap(bm); });
                });
            }
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(s, s);
            ip.setMarginStart(px(6));
            r.addView(iv, ip);
        }
        r.setOnClickListener(v -> cb.toggle());
        return r;
    }

    /** The ticked ads, in the order they're shown. */
    private static List<Data.Entry> pickedIn(List<Data.Entry> ads, java.util.Set<String> picked) {
        ArrayList<Data.Entry> out = new ArrayList<>();
        for (Data.Entry e : ads) if (picked.contains(e.id)) out.add(e);
        return out;
    }

    // ------------------------------------------------------------------ WhatsApp

    private AccessibilityNodeInfo waRoot() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && r.getPackageName().toString().startsWith("com.whatsapp")) return r;
            }
        } catch (Exception ignored) {}
        return getRootInActiveWindow();
    }

    private String chatTitle() {
        for (AccessibilityNodeInfo w : waRoots()) {
            List<AccessibilityNodeInfo> l = w.findAccessibilityNodeInfosByViewId(waPkg + ":id/conversation_contact_name");
            if (l != null && !l.isEmpty() && l.get(0).getText() != null) return l.get(0).getText().toString().trim();
        }
        // this WhatsApp names the title differently: the topmost words in the open chat's top bar
        AccessibilityNodeInfo chat = chatRoot();
        if (chat == null) return "";
        int limit = (int) (getResources().getDisplayMetrics().heightPixels * 0.115);
        String best = "";
        int bestTop = Integer.MAX_VALUE;
        ArrayList<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(chat);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 800) {
            AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
            if (n == null) continue;
            for (int i = n.getChildCount() - 1; i >= 0; i--) stack.add(n.getChild(i));
            if (n.getText() == null || n.getText().toString().trim().isEmpty() || n.isEditable() || !n.isVisibleToUser()) continue;
            android.graphics.Rect b = new android.graphics.Rect();
            n.getBoundsInScreen(b);
            if (b.bottom > 0 && b.bottom <= limit && b.top < bestTop) { bestTop = b.top; best = n.getText().toString().trim(); }
        }
        return best;
    }

    /** Puts the words into WhatsApp's message box (after anything already typed). */
    private void writeText(String text) {
        AccessibilityNodeInfo r = waRoot();
        AccessibilityNodeInfo entry = null;
        if (r != null) {
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId(waPkg + ":id/entry");
            if (l != null && !l.isEmpty()) entry = l.get(0);
            if (entry == null) entry = findEditable(r, 0);
        }
        if (entry != null) {
            CharSequence old = entry.getText();
            String hint = entry.getHintText() == null ? "" : entry.getHintText().toString();
            String before = old == null || old.toString().equals(hint) ? "" : old.toString();
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, before.isEmpty() ? text : before + "\n" + text);
            if (entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) { toast("انكتب ✅ — اضغط إرسال"); return; }
        }
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("متجري", text));
        toast("نسخته — الصقه في الرسالة");
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 40) return null;
        if (n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findEditable(n.getChild(i), depth + 1);
            if (f != null) return f;
        }
        return null;
    }

    /** Photos + words: straight into this chat when we know its number, else WhatsApp asks which chat. */
    private void sendWithPhotos(List<Data.Entry> sel) {
        String jid = "";
        String chat = chatTitle();
        String num = chat.replaceAll("[^0-9+]", "");
        if (num.replace("+", "").length() >= 9) num = Num.canon(num);
        else num = numberByName(chat);
        if (!num.isEmpty()) jid = num + "@s.whatsapp.net";
        try {
            Intent i = Data.share(this, sel, jid);
            i.setPackage(waPkg.isEmpty() ? Data.waPkg(this) : waPkg);
            startActivity(i);
            if (jid.isEmpty()) toast("اختر المحادثة (أول وحدة فوق غالباً) واضغط إرسال");
        } catch (Exception e) {
            toast("ما قدرت أرسل: " + e.getMessage());
        }
    }

    private String numberByName(String name) {
        if (name.isEmpty() || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return "";
        Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + "=?", new String[]{name}, null);
        if (c == null) return "";
        try {
            while (c.moveToNext()) {
                String cn = Num.canon(c.getString(0));
                if (cn.length() >= 10) return cn;
            }
        } finally { c.close(); }
        return "";
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
