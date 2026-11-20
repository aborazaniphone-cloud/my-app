package com.aborazan.orudi;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Works Ninja like a finger: opens the search in the groceries (مقاضي) part, types each word,
 * scrolls the results and reads every product. Never adds anything to the cart.
 */
final class Runner {
    static final class Stop extends RuntimeException {}

    private final AccessibilityService svc;
    private final String app;
    private final boolean keeta;
    private final AtomicBoolean stop;
    private final Consumer<String> say;
    private final int w, h;
    private final Map<String, Item> found = new LinkedHashMap<>();
    private boolean tabChecked, dumped;
    private int misses;

    Runner(AccessibilityService svc, String app, AtomicBoolean stop, Consumer<String> say) {
        this.svc = svc;
        this.app = app;
        this.keeta = "keeta".equals(app);
        this.stop = stop;
        this.say = say;
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) svc.getSystemService(AccessibilityService.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        w = dm.widthPixels;
        h = dm.heightPixels;
    }

    private void log(String s) { Journal.add(svc, s); }

    private void check() { if (stop.get() || Thread.currentThread().isInterrupted()) throw new Stop(); }

    private void sleep(long ms) {
        check();
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new Stop(); }
        check();
    }

    // ------------------------------------------------------------------ the run

    /** @return how many products were read */
    int runAll() {
        log("===== بداية التشغيل: " + Prefs.appName(app) + " =====");
        List<String[]> jobs = new ArrayList<>();
        for (int i = 0; i < Prefs.SECTIONS.length; i++) {
            if (!Prefs.sectionOn(svc, Prefs.SECTIONS[i])) continue;
            for (String word : Prefs.words(svc, i)) jobs.add(new String[]{Prefs.SECTIONS[i], word});
        }
        int n = 0;
        try {
            for (String[] j : jobs) {
                n++;
                say.accept(Prefs.appName(app) + " 🔎 " + j[1] + "  (" + n + "/" + jobs.size() + ")");
                searchOne(j[0], j[1]);
                if (misses >= 3) {
                    log("وقفت: ما قدرت أوصل للبحث ثلاث مرات ورا بعض");
                    say.accept("ما لقيت البحث، شوف السجل");
                    break;
                }
            }
        } finally {
            if (!found.isEmpty()) {
                Store.save(svc, app, new ArrayList<>(found.values()));
                log("📦 حفظت " + found.size() + " منتج");
            }
            log("===== انتهى =====");
        }
        return found.size();
    }

    private void searchOne(String section, String word) {
        AccessibilityNodeInfo field = openSearch();
        if (field == null) { misses++; log("ما لقيت خانة البحث لـ " + word); return; }
        if (!type(field, word)) { misses++; log("ما قدرت أكتب " + word + " في البحث"); return; }
        misses = 0;
        sleep(2200);
        hideKeyboard();
        if (!tabChecked && !keeta) { pickGroceriesTab(); tabChecked = true; }

        int pages = Prefs.pages(svc);
        int got = 0, offers = 0;
        Set<String> last = new HashSet<>();
        for (int page = 0; page <= pages; page++) {
            List<Item> its = readScreen();
            if (its.isEmpty() && page == 0) {
                sleep(1800); // results still loading
                its = readScreen();
                if (its.isEmpty() && submit(word)) its = readScreen();
            }
            if (page == 0 && (its.isEmpty() || !dumped)) {
                AccessibilityNodeInfo r = root();
                if (r != null) log("👁 نتائج " + word + ":" + Reader.dump(Reader.tokens(r, w, h), w, h));
                dumped = true;
            }
            Set<String> keys = new HashSet<>();
            for (Item it : its) {
                String k = it.key();
                keys.add(k);
                if (found.containsKey(k)) continue;
                it.section = section;
                it.word = word;
                it.app = app;
                found.put(k, it);
                got++;
                if (it.isOffer()) offers++;
            }
            if (page > 0 && last.containsAll(keys)) break; // reached the end
            last = keys;
            if (page < pages) { swipeUp(); sleep(1300); }
        }
        log("🔎 " + word + ": " + got + " منتج جديد، " + offers + " عليها عرض");
    }

    private List<Item> readScreen() {
        AccessibilityNodeInfo r = root();
        if (r == null) return new ArrayList<>();
        dismissPopups(r);
        return Reader.items(Reader.tokens(r, w, h), w, h);
    }

    // ------------------------------------------------------------------ getting to the search box

    private AccessibilityNodeInfo openSearch() {
        int backs = 0;
        for (int a = 0; a < 8; a++) {
            AccessibilityNodeInfo r = root();
            if (r == null) {
                sleep(1200);
                r = root();
                if (r == null) { log("ما أشوف " + Prefs.appName(app) + " قدامي"); throw new Stop(); }
            }
            dismissPopups(r);
            r = root();
            if (r == null) { sleep(1000); continue; }
            List<Reader.Tok> toks = Reader.tokens(r, w, h);
            if (toks.size() < 3) { sleep(1200); continue; } // still loading: wait, never press back on an empty screen
            AccessibilityNodeInfo ed = findEditable(r, true);
            if (ed != null) return ed;
            if (keeta) {
                // groceries live in كيمارت; the search at the top of Keeta's home is for restaurants
                AccessibilityNodeInfo go = findExact(r, "GO", 0, h / 2);
                if (go != null) {
                    Rect gr = new Rect();
                    go.getBoundsInScreen(gr);
                    log("👆 بحث كيمارت");
                    tap((int) (w * 0.62f), gr.centerY());
                    sleep(1800);
                    continue;
                }
                AccessibilityNodeInfo km = findExact(r, "كيمارت", 0, h * 3 / 4);
                if (km == null) km = findContains(r, new String[]{"keemart", "Keemart"}, 0, h * 3 / 4);
                if (km != null && a < 5) {
                    log("👆 كيمارت");
                    click(km);
                    sleep(2500);
                    continue;
                }
            }
            AccessibilityNodeInfo fake = findEditable(r, false);
            AccessibilityNodeInfo bar = fake != null ? fake : findContains(r, new String[]{"ناقصك", "ابحث", "بحث عن"}, 0, h / 2);
            if (bar != null) {
                log("👆 شريط البحث (يفتح صفحة البحث)");
                Rect br = new Rect();
                bar.getBoundsInScreen(br);
                tap(br.centerX(), br.centerY());
                sleep(1800);
                continue;
            }
            AccessibilityNodeInfo tab = findExact(r, "مقاضي", h * 3 / 4, h);
            if (tab != null && a < 4) {
                log("👆 تبويب مقاضي تحت");
                click(tab);
                sleep(1500);
                continue;
            }
            if (backs >= 2) { log("ما لقيت البحث بعد رجوعين:" + Reader.dump(toks, w, h)); return null; }
            log("↩ رجوع (ما لقيت البحث):" + Reader.dump(toks, w, h));
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            backs++;
            sleep(1500);
        }
        return null;
    }

    private boolean type(AccessibilityNodeInfo field, String word) {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, word);
        for (int a = 0; a < 3; a++) {
            AccessibilityNodeInfo r = root();
            AccessibilityNodeInfo f = r == null ? null : findEditable(r, true);
            if (f == null) f = field;
            f.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            f.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            sleep(400);
            boolean ok = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            if (!ok) {
                // paste it instead
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) svc.getSystemService(AccessibilityService.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("orudi", word));
                    Bundle sel = new Bundle();
                    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
                    sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, f.getText() == null ? 0 : f.getText().length());
                    f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
                    ok = f.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                    if (ok) log("📋 لصقت " + word);
                } catch (Exception ignored) {}
            }
            if (ok) {
                sleep(300);
                // the app searches while typing; "enter" too in case it waits for it
                try { f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId()); } catch (Exception ignored) {}
                return true;
            }
            log("ما انكتب في الخانة (" + f.getClassName() + " editable=" + f.isEditable() + ") أضغطها وأجرب مرة ثانية");
            Rect fr = new Rect();
            f.getBoundsInScreen(fr);
            tap(fr.centerX(), fr.centerY());
            sleep(1800);
        }
        return false;
    }

    /** Keeta waits for "search": tap the «بحث "word"» line under the suggestions. */
    private boolean submit(String word) {
        AccessibilityNodeInfo r = root();
        if (r == null) return false;
        AccessibilityNodeInfo s = findSubmit(r, word);
        if (s == null) return false;
        log("👆 بحث \"" + word + "\"");
        click(s);
        sleep(2500);
        hideKeyboard();
        return true;
    }

    private AccessibilityNodeInfo findSubmit(AccessibilityNodeInfo n, String word) {
        if (n == null || !n.isVisibleToUser()) return null;
        String t = text(n);
        if (!n.isEditable() && t.contains("بحث") && t.contains(word) && t.length() < word.length() + 14) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findSubmit(n.getChild(i), word);
            if (f != null) return f;
        }
        return null;
    }

    /** The search page has tabs مقاضي / المطاعم / جمال / صيدلية at the top: stay in مقاضي. */
    private void pickGroceriesTab() {
        AccessibilityNodeInfo r = root();
        if (r == null) return;
        AccessibilityNodeInfo t = findExact(r, "مقاضي", 0, h / 3);
        if (t != null) {
            log("👆 تبويب مقاضي في البحث");
            click(t);
            sleep(1500);
        }
    }

    private void hideKeyboard() {
        try {
            for (AccessibilityWindowInfo win : svc.getWindows()) {
                if (win.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    sleep(700);
                    return;
                }
            }
        } catch (Stop s) { throw s; } catch (Exception ignored) {}
    }

    /** "rate your order" and other windows that cover the screen. */
    private void dismissPopups(AccessibilityNodeInfo r) {
        AccessibilityNodeInfo later = findExactAny(r, new String[]{"لاحقاً", "لاحقا", "ليس الآن", "ليس الان", "تخطي", "تخطى", "إغلاق", "اغلاق"});
        if (later != null) { log("✖ سكّرت نافذة"); click(later); sleep(900); return; }
        if (findContains(r, new String[]{"قيّم تجربتك", "قيم تجربتك", "قيّم طلبك", "قيم طلبك", "هدية رجعتك", "لف الآن", "لف الان"}, 0, h) != null) {
            log("✖ سكّرت نافذة التقييم");
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            sleep(1000);
        }
    }

    // ------------------------------------------------------------------ the Ninja window

    private AccessibilityNodeInfo root() {
        try {
            for (AccessibilityWindowInfo win : svc.getWindows()) {
                if (win.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = win.getRoot();
                if (r != null && r.getPackageName() != null && app.equals(Prefs.appOf(svc, r.getPackageName().toString()))) return r;
            }
        } catch (Exception ignored) {}
        AccessibilityNodeInfo r = svc.getRootInActiveWindow();
        if (r != null && r.getPackageName() != null && app.equals(Prefs.appOf(svc, r.getPackageName().toString()))) return r;
        return null;
    }

    /** strict: a box that really takes typing; otherwise anything that looks like a text box. */
    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, boolean strict) {
        if (n == null) return null;
        boolean looks = n.getClassName() != null && n.getClassName().toString().contains("EditText");
        if (n.isVisibleToUser() && (strict ? n.isEditable() && n.isEnabled() : (n.isEditable() || looks))) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findEditable(n.getChild(i), strict);
            if (f != null) return f;
        }
        return null;
    }

    private static String text(AccessibilityNodeInfo n) {
        CharSequence t = n.getText(), d = n.getContentDescription();
        String s = (t == null ? "" : t.toString()) + (d == null ? "" : "\n" + d);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            CharSequence hint = n.getHintText();
            if (hint != null) s += "\n" + hint;
        }
        return s.trim();
    }

    private AccessibilityNodeInfo findContains(AccessibilityNodeInfo n, String[] parts, int top, int bottom) {
        if (n == null || !n.isVisibleToUser()) return null;
        String s = text(n);
        if (!s.isEmpty()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerY() >= top && r.centerY() <= bottom) for (String p : parts) if (s.contains(p)) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findContains(n.getChild(i), parts, top, bottom);
            if (f != null) return f;
        }
        return null;
    }

    private AccessibilityNodeInfo findExact(AccessibilityNodeInfo n, String word, int top, int bottom) {
        if (n == null || !n.isVisibleToUser()) return null;
        for (String line : text(n).split("\\n")) {
            if (line.trim().equals(word)) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.centerY() >= top && r.centerY() <= bottom) return n;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findExact(n.getChild(i), word, top, bottom);
            if (f != null) return f;
        }
        return null;
    }

    private AccessibilityNodeInfo findExactAny(AccessibilityNodeInfo r, String[] words) {
        for (String wd : words) {
            AccessibilityNodeInfo f = findExact(r, wd, 0, h);
            if (f != null) return f;
        }
        return null;
    }

    // ------------------------------------------------------------------ the finger

    /** Taps the thing itself, or the button around it; if the app doesn't answer, taps its place on the screen. */
    private void click(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        AccessibilityNodeInfo c = n;
        for (int i = 0; i < 5 && c != null; i++) {
            if (c.isClickable()) {
                if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
                break;
            }
            c = c.getParent();
        }
        tap(r.centerX(), r.centerY());
    }

    private void tap(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        gesture(new GestureDescription.StrokeDescription(p, 0, 60));
    }

    private void swipeUp() {
        Path p = new Path();
        p.moveTo(w / 2f, h * 0.78f);
        p.lineTo(w / 2f, h * 0.33f);
        gesture(new GestureDescription.StrokeDescription(p, 0, 450));
    }

    private void gesture(GestureDescription.StrokeDescription s) {
        CountDownLatch done = new CountDownLatch(1);
        boolean sent = svc.dispatchGesture(new GestureDescription.Builder().addStroke(s).build(),
                new AccessibilityService.GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription g) { done.countDown(); }
                    @Override public void onCancelled(GestureDescription g) { done.countDown(); }
                }, null);
        if (!sent) return;
        try { done.await(3, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new Stop(); }
    }
}
