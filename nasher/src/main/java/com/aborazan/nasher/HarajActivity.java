package com.aborazan.nasher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

import static com.aborazan.nasher.Ui.*;

/**
 * The Haraj website inside the app, driven with JavaScript (assets/haraj.js).
 * He logs in here once (the session is kept). From here: fill the add-ad page from one of his ads,
 * refresh all his ads one by one, delete a sold one, read the prices on a search page, take his ads' links.
 * It never presses Haraj's final publish button: that one is his.
 */
public class HarajActivity extends Activity {
    static final String HOME = "https://haraj.com.sa/";
    static final String EXTRA_PUBLISH = "publish", EXTRA_REFRESH_ALL = "refreshAll", EXTRA_SOLD = "sold",
            EXTRA_MARKET = "market", EXTRA_AD = "ad", EXTRA_TEACH = "teach",
            EXTRA_ROUND = "round", EXTRA_AUTO = "auto", EXTRA_VIDEO = "video",
            EXTRA_BUY = "buy", EXTRA_BUY_COUNT = "buyCount", EXTRA_OPEN = "open",
            EXTRA_EDIT = "edit", EXTRA_NEW_PRICE = "newPrice", EXTRA_SITE = "site",
            EXTRA_CHAIN = "chain", EXTRA_CHAIN_SITES = "chainSites";

    private WebView web;
    private LinearLayout root;
    private TextView status, log, progressLine;
    private LinearLayout chips;
    private final StringBuilder lines = new StringBuilder();

    /** The ad being published / priced / sold (0 = none). */
    private long adId;
    private String job = "";          // "publish", "refresh", "sold", "market", ""
    private boolean filledOnce;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        status = tv(this, "⏳ يفتح حراج…", 15, INK, true);
        status.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 4));
        root.addView(status);
        progressLine = tv(this, "", 13, GREEN, true);
        progressLine.setPadding(dp(this, 12), 0, dp(this, 12), dp(this, 4));
        progressLine.setVisibility(View.GONE);
        root.addView(progressLine);

        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 4));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(chips);
        root.addView(hs);

        log = tv(this, "", 12, MUTED, false);
        log.setMaxLines(4);
        log.setPadding(dp(this, 12), 0, dp(this, 12), dp(this, 4));
        root.addView(log);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "Nasher");
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                return chooseFiles(cb, p);
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView v, String url, Bitmap f) { showStatus(url, false); }
            @Override public void onPageFinished(WebView v, String url) {
                showStatus(url, true);
                CookieManager.getInstance().flush();
                pageReady(url);
                rcPageLoaded();
                Sites.Site st = Sites.of(url);
                if (st != chipSite) { chipSite = st; buildChips(); } // «🔗 اربطه بإعلان» on the other sites
            }
            // Haraj moves between pages without reloading: this still sees the new address
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { watchUrl(url); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.startsWith("http")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) {}
                return true; // whatsapp:, tel: … go to their own apps
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        web.loadUrl(HOME);
        take(getIntent());
        web.post(progressTick);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); take(i); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    // ------------------------------------------------------------------ 🫧 working behind his other apps

    private boolean inBack;
    private TextView bubble;
    private WindowManager.LayoutParams webLp;
    private final Runnable ticker = this::tick;

    private boolean busy() { return "buy".equals(job) || running || playing || "video".equals(job) || chain != null; }

    @Override protected void onStop() {
        super.onStop();
        if (busy() && !isFinishing() && !isChangingConfigurations() && !inBack) toBackground();
    }

    @Override protected void onStart() {
        super.onStart();
        if (inBack) fromBackground();
    }

    private static int overlayType() {
        return android.os.Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
    }

    /** He left «ناشر» mid-work: Haraj moves to a see-through window on top (alive, untouchable) and a bubble shows the progress. */
    private void toBackground() {
        if (android.os.Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
            Reminder.notice(this, 7, "⏸ ناشر وقف لما طلعت منه", "اسمح له بـ«الظهور فوق التطبيقات» عشان يكمل في الخلفية — اضغط هنا وارجع له",
                    new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        WindowManager wm = getWindowManager();
        try {
            int w = web.getWidth(), h = web.getHeight();
            root.removeView(web);
            webLp = new WindowManager.LayoutParams(w > 0 ? w : -1, h > 0 ? h : -1, overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT);
            webLp.alpha = 0.01f; // there for Android, invisible to him; his taps go through to the app below
            webLp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            wm.addView(web, webLp);

            bubble = tv(this, "🫧", 13, WHITE, true);
            bubble.setGravity(android.view.Gravity.CENTER);
            bubble.setBackground(round(this, GREEN, 26));
            bubble.setPadding(dp(this, 14), dp(this, 10), dp(this, 14), dp(this, 10));
            bubble.setElevation(dp(this, 6));
            WindowManager.LayoutParams bl = new WindowManager.LayoutParams(-2, -2, overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, android.graphics.PixelFormat.TRANSLUCENT);
            bl.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
            bl.x = dp(this, 8);
            bl.y = dp(this, 140);
            bubble.setOnTouchListener(new View.OnTouchListener() {
                float sx, sy; int ox, oy; boolean moved, longDone;
                final Runnable longPress = () -> { longDone = true; stopEverything(); };
                @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            sx = e.getRawX(); sy = e.getRawY(); ox = bl.x; oy = bl.y; moved = false; longDone = false;
                            v.postDelayed(longPress, 800);
                            return true;
                        case android.view.MotionEvent.ACTION_MOVE:
                            float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                            if (Math.abs(dx) + Math.abs(dy) > dp(HarajActivity.this, 8)) { moved = true; v.removeCallbacks(longPress); }
                            if (moved) { bl.x = ox - (int) dx; bl.y = oy + (int) dy; try { getWindowManager().updateViewLayout(v, bl); } catch (Exception ignored) {} }
                            return true;
                        case android.view.MotionEvent.ACTION_UP:
                            v.removeCallbacks(longPress);
                            if (!moved && !longDone) bringBack();
                            return true;
                        default:
                            v.removeCallbacks(longPress);
                            return true;
                    }
                }
            });
            wm.addView(bubble, bl);
            inBack = true;
            Worker.start(this, shortStatus());
            tick();
        } catch (Exception e) {
            note("⛔ ما قدرت أكمل في الخلفية: " + e);
            try { if (web.getParent() == null) root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1)); } catch (Exception ignored) {}
        }
    }

    /** Back in «ناشر»: Haraj returns to the page, the bubble goes. */
    private void fromBackground() {
        web.removeCallbacks(ticker);
        WindowManager wm = getWindowManager();
        try { wm.removeView(web); } catch (Exception ignored) {}
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) {}
        bubble = null;
        if (web.getParent() == null) root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        inBack = false;
        Worker.stop(this);
        Reminder.cancelNotice(this, 7);
        Reminder.cancelNotice(this, 8);
    }

    private void bringBack() {
        try { startActivity(new Intent(this, HarajActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); }
        catch (Exception ignored) {}
    }

    /** Long press on the bubble: stop whatever runs. */
    private void stopEverything() {
        if ("buy".equals(job)) finishBuy("وقّفته من الفقاعة");
        if (running) { stopRun(); note("⏹ وقّفت التحديث"); }
        if (playing) { stopPlay(); note("⏹ وقّفت النشر"); }
        if ("video".equals(job)) { cancelTimeout(); job = ""; note("⏹ وقّفت الفيديو"); }
        Toast.makeText(this, "⏹ وقّف ناشر", Toast.LENGTH_SHORT).show();
        buildChips();
    }

    private String shortStatus() {
        String t = String.valueOf(status.getText());
        int k = t.indexOf(':');
        if (k > 0 && k < 24) t = t.substring(0, k);
        return t.length() > 26 ? t.substring(0, 26) + "…" : t;
    }

    /** Every 1.5 s while behind: the bubble and the fixed notice follow the progress; the end is announced. */
    // ------------------------------------------------------------------ 📊 the progress: % under «حراج», on the bubble, in the notice

    private final Runnable progressTick = this::progressTick;
    private String lastMark = "";
    private long lastMove;
    private boolean stallTold;

    /** 0–100 for what is running now, or -1. */
    private int percent() {
        if ("buy".equals(job)) {
            if ("search".equals(buyStage)) return Math.min(10, 10 * buyLinks.size() / Math.max(1, buyCount));
            if ("read".equals(buyStage)) return 10 + 90 * buyIdx / Math.max(1, buyLinks.size());
            return 0;
        }
        if (running) return 100 * qi / Math.max(1, queue.size());
        if (playing && playSteps != null) return Math.min(99, 100 * playNext / Math.max(1, playSteps.length()));
        if ("video".equals(job)) return videoGiven ? 70 : 30;
        return -1;
    }

    private String progressLabel() {
        if ("buy".equals(job)) return "search".equals(buyStage) ? "يجمع الإعلانات " + buyLinks.size() + " من " + buyCount : "قرأ " + buyIdx + " من " + buyLinks.size() + " إعلان";
        if (running) return "حدّث " + qi + " من " + queue.size() + " إعلان";
        if (playing && playSteps != null) return "خطوة " + Math.min(playNext + 1, playSteps.length()) + " من " + playSteps.length();
        if ("video".equals(job)) return "يرفع الفيديو";
        return "";
    }

    private static String bar(int p) {
        int n = Math.max(0, Math.min(10, Math.round(p / 10f)));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 10; i++) b.append(i < n ? '▓' : '░');
        return b.toString();
    }

    /** He is needed (a question waits, or Haraj shows something only he can do). */
    private boolean waitingForHim() { return String.valueOf(status.getText()).contains("✋"); }

    /** No progress for a minute (and not a planned wait): stuck. */
    private boolean stalled() {
        if (!busy() || waitingForHim() || recording) return false; // teaching: his own pace
        String st = String.valueOf(status.getText());
        if (st.contains("⏳") || st.contains("⏸")) return false; // waiting on purpose (a person's pace, a 24-hour clock)
        return System.currentTimeMillis() - lastMove > 60_000;
    }

    private void progressTick() {
        int p = percent();
        String mark = job + "|" + p + "|" + status.getText() + "|" + lines.length();
        if (!mark.equals(lastMark)) { lastMark = mark; lastMove = System.currentTimeMillis(); stallTold = false; }
        if (p >= 0) {
            progressLine.setVisibility(View.VISIBLE);
            progressLine.setText(bar(p) + "  " + p + "٪ · " + progressLabel() + (stalled() ? "  ⚠️ واقف" : ""));
        } else progressLine.setVisibility(View.GONE);
        web.postDelayed(progressTick, 1000);
    }

    private void tick() {
        if (!inBack || bubble == null) return;
        if (busy()) {
            int p = Math.max(0, percent());
            String text, note;
            int color;
            if (waitingForHim()) { text = "✋ يبيك — ارجع"; color = GOLD; note = "ناشر ينتظرك: " + status.getText(); }
            else if (stalled()) { text = "🟠 واقف — ارجع"; color = 0xFFD98A1E; note = "ناشر واقف من دقيقة — ارجع شوف وش صار"; }
            else { text = "🟢 شغال " + p + "٪"; color = GREEN; note = "🟢 شغال " + p + "٪ · " + progressLabel(); }
            bubble.setText(text);
            bubble.setBackground(round(this, color, 26));
            Worker.update(this, note);
            if ((stalled() || waitingForHim()) && !stallTold) {
                stallTold = true;
                Reminder.notice(this, 8, waitingForHim() ? "✋ ناشر ينتظرك" : "🟠 ناشر واقف", "اضغط هنا وارجع له",
                        new Intent(this, HarajActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            }
            web.postDelayed(ticker, 1500);
            return;
        }
        bubble.setText("✅ خلص 100٪ — اضغط");
        bubble.setBackground(round(this, OK, 26));
        Worker.stop(this);
        try { webLp.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON; getWindowManager().updateViewLayout(web, webLp); } catch (Exception ignored) {}
        Reminder.notice(this, 7, "✅ ناشر خلص", String.valueOf(status.getText()),
                new Intent(this, HarajActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    @Override protected void onDestroy() {
        if (rcOn) rcStop("📱 ⏹ ناشر انقفل");
        web.removeCallbacks(progressTick);
        if (inBack) {
            web.removeCallbacks(ticker);
            try { getWindowManager().removeView(web); } catch (Exception ignored) {}
            try { if (bubble != null) getWindowManager().removeView(bubble); } catch (Exception ignored) {}
            inBack = false;
        }
        Worker.stop(this);
        stopRun();
        web.destroy();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ what was asked

    private void take(Intent i) {
        if (i == null) { buildChips(); return; }
        long pub = i.getLongExtra(EXTRA_PUBLISH, 0), sold = i.getLongExtra(EXTRA_SOLD, 0), teach = i.getLongExtra(EXTRA_TEACH, 0);
        String q = i.getStringExtra(EXTRA_MARKET);
        boolean all = i.getBooleanExtra(EXTRA_REFRESH_ALL, false);
        int round = i.getIntExtra(EXTRA_ROUND, -1);
        long vid = i.getLongExtra(EXTRA_VIDEO, 0);
        String buy = i.getStringExtra(EXTRA_BUY), openUrl = i.getStringExtra(EXTRA_OPEN);
        int buyCount = i.getIntExtra(EXTRA_BUY_COUNT, 30);
        i.removeExtra(EXTRA_VIDEO); i.removeExtra(EXTRA_BUY); i.removeExtra(EXTRA_OPEN);
        long edit = i.getLongExtra(EXTRA_EDIT, 0);
        String newPrice = i.getStringExtra(EXTRA_NEW_PRICE);
        i.removeExtra(EXTRA_EDIT); i.removeExtra(EXTRA_NEW_PRICE);
        boolean clock = i.getBooleanExtra(EXTRA_AUTO, false);
        long chainId = i.getLongExtra(EXTRA_CHAIN, 0);
        String chainKeys = i.getStringExtra(EXTRA_CHAIN_SITES);
        i.removeExtra(EXTRA_CHAIN); i.removeExtra(EXTRA_CHAIN_SITES);
        if (pub != 0 || teach != 0) { Sites.Site ps = Sites.get(String.valueOf(i.getStringExtra(EXTRA_SITE))); pubSite = ps == null ? Sites.HARAJ : ps; }
        i.removeExtra(EXTRA_SITE);
        i.removeExtra(EXTRA_PUBLISH); i.removeExtra(EXTRA_SOLD); i.removeExtra(EXTRA_TEACH); i.removeExtra(EXTRA_MARKET);
        i.removeExtra(EXTRA_REFRESH_ALL); i.removeExtra(EXTRA_ROUND); i.removeExtra(EXTRA_AUTO);
        if (clock) wake();
        if (edit != 0) startEdit(edit, newPrice);
        else if (chainId != 0) { if (clock) { autoMode = true; Reminder.cancelNotice(this, 4); } startChain(chainId, chainKeys); }
        else if (round >= 0) { Reminder.cancelNotice(this, 4); web.postDelayed(() -> startRound(round), 2500); }
        else if (buy != null) web.postDelayed(() -> startBuy(buy, buyCount), 800);
        else if (openUrl != null && openUrl.startsWith("http")) web.loadUrl(openUrl);
        else if (vid != 0) web.postDelayed(() -> startVideo(vid, false), 1500);
        else if (teach != 0) startPublish(teach); // 3.8: no teaching — 🧠 publishes it
        else if (pub != 0) { if (clock) { autoMode = true; Reminder.cancelNotice(this, 4); } startPublish(pub); }
        else if (sold != 0) startSold(sold);
        else if (q != null) startMarket(i.getLongExtra(EXTRA_AD, 0), q);
        else if (all) web.postDelayed(this::startRefreshAll, 1200);
        buildChips();
    }

    /** Opened by the schedule: light the screen (also over the lock screen) while it works. */
    private boolean startedByClock;
    private void wake() {
        startedByClock = true;
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void buildChips() {
        chips.removeAllViews();
        chips.addView(chip("⬅️ رجوع لناشر", GOLD, v -> backToApp()));
        if (!Prefs.ghToken(this).isEmpty()) chips.addView(chip(rcOn ? "⏹ وقّف وضع Claude" : "🛰️ شغّل وضع Claude", rcOn ? GOLD : PALE, v -> rcToggle()));
        Sites.Site here = Sites.of(web.getUrl());
        if (here != null && here != Sites.HARAJ && !busy() && !recording) {
            // another site: its own buttons, not Haraj's
            chips.addView(chip("🔗 اربطه بإعلان", PALE, v -> linkHere(here)));
            chips.addView(chip("📋 انسخ لـClaude", PALE, v -> run("NS.dump()")));
            chips.addView(chip("🌐 المواقع", PALE, v -> pickSite()));
            return;
        }
        Ad a = adId == 0 ? null : Ad.get(this, adId);
        if (recording) {
            chips.addView(chip("⏹ خلصت — احفظ الخطوات (" + recSteps.size() + ")", GOLD, v -> finishTeach(null)));
            chips.addView(chip("✕ إلغاء التعليم", PALE, v -> { recording = false; job = ""; note("✕ ألغيت التعليم"); buildChips(); }));
        }
        if ("buy".equals(job)) chips.addView(chip("⏹ وقّف واعرض اللي جمعته", RED, v -> finishBuy("وقّفته أنت")));
        if (playing) chips.addView(chip("⏹ وقّف النشر", RED, v -> { stopPlay(); note("⏹ وقّفت النشر — كمّل أنت"); buildChips(); }));
        if (a != null && ("publish".equals(job) || "teach".equals(job))) {
            chips.addView(chip("🔗 هذا رابط إعلاني", PALE, v -> saveLink(web.getUrl(), true)));
        }
        if (running) chips.addView(chip("⏹ وقّف", RED, v -> { stopRun(); note("⏹ وقّفت"); buildChips(); }));
        else {
            int dueN = 0;
            for (Ad x : Ad.live(this)) if (x.dueNow()) dueN++;
            chips.addView(chip("🔄 حدّث المستحق (" + dueN + ")", PALE, v -> startRefreshAll()));
        }
        chips.addView(chip("💰 اقرأ الأسعار هنا", PALE, v -> { job = "market"; run("NS.market()"); }));
        chips.addView(chip("📥 خذ إعلاناتي من الصفحة", PALE, v -> run("NS.myAds()")));
        chips.addView(chip("🏠 حراج", PALE, v -> web.loadUrl(HOME)));
        if (Sites.many()) chips.addView(chip("🌐 المواقع", PALE, v -> pickSite()));
        chips.addView(chip("📋 انسخ لـClaude", PALE, v -> run("NS.dump()")));
    }

    private Sites.Site chipSite = Sites.HARAJ;

    private void pickSite() {
        new AlertDialog.Builder(this).setTitle("🌐 افتح موقع")
                .setItems(Sites.names(), (d, w) -> web.loadUrl(Sites.ALL[w].home)).show();
    }

    /** «⬅️ رجوع لناشر»: back to the app's screen. While it works (refresh, publishing, search) it keeps going behind. */
    private void backToApp() {
        if (busy() || recording) {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            Toast.makeText(this, "ناشر يكمّل شغله ورا — ارجع له من «🌐 افتح المواقع»", Toast.LENGTH_LONG).show();
            return;
        }
        if (isTaskRoot()) startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    // ------------------------------------------------------------------ 🛰️ «وضع Claude» (temporary): Claude drives this browser through a GitHub issue

    private boolean rcOn;
    private int rcIssue;
    private long rcLast;
    private String rcWaiting;          // the command being done
    private String rcAfterLoad;        // after a click/open/back: report the page once it has loaded
    private final java.util.ArrayDeque<JSONObject> rcQueue = new java.util.ArrayDeque<>();
    private final java.util.concurrent.ExecutorService rcNet = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.regex.Pattern RC_RISKY = java.util.regex.Pattern.compile(
            "نشر|أنشر|انشر|حذف|احذف|إرسال|ارسال|أرسل|ارسل|إرسل|دفع|ادفع|حفظ|احفظ|تأكيد|أكد|اكد|موافق|تحديث|إلغاء|الغاء|تسجيل خروج|تسجيل الخروج|submit|publish|post|delete|remove|pay|send|save|confirm|update|logout",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private final Runnable rcPoll = new Runnable() { @Override public void run() { rcFetch(); } };

    private void rcToggle() {
        if (rcOn) { rcStop("📱 ⏹ وقّفت وضع Claude من الجوال"); return; }
        String token = Prefs.ghToken(this);
        if (token.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("🛰️ وضع Claude").setMessage("الصق مفتاح GitHub أول في «⚙️ الإعدادات ← 🛰️ وضع Claude».")
                    .setPositiveButton("تمام", null).show();
            return;
        }
        status.setText("🛰️ يتصل بـGitHub…");
        rcNet.execute(() -> {
            try {
                int n = Remote.issue(token);
                long last = 0;
                org.json.JSONArray old = Remote.since(token, n, 0);
                for (int i = 0; i < old.length(); i++) last = Math.max(last, old.getJSONObject(i).getLong("id"));
                final long fl = last;
                runOnUiThread(() -> {
                    rcIssue = n; rcLast = fl; rcOn = true;
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    note("🛰️ وضع Claude شغّال — Issue #" + n + ". Claude يتحكم بالمتصفح، وأي ضغطة تغيّر شي تسألك أول.");
                    status.setText("🛰️ Claude متصل");
                    buildChips();
                    rcOutline(o -> rcSend("📱 🟢 متصل — الصفحة الحين:\n```\n" + o + "\n```"));
                    web.postDelayed(rcPoll, 3000);
                });
            } catch (Exception e) {
                runOnUiThread(() -> { status.setText("⛔ " + e.getMessage()); note("⛔ 🛰️ " + e.getMessage()); });
            }
        });
    }

    private void rcStop(String why) {
        rcOn = false;
        web.removeCallbacks(rcPoll);
        rcQueue.clear(); rcWaiting = null; rcAfterLoad = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        rcSend(why);
        note("🛰️ وقف وضع Claude");
        try { buildChips(); } catch (Exception ignored) {}
    }

    private void rcSend(String text) {
        String token = Prefs.ghToken(this);
        int n = rcIssue;
        if (token.isEmpty() || n == 0) return;
        rcNet.execute(() -> { try { Remote.say(token, n, text); } catch (Exception e) { runOnUiThread(() -> note("⛔ 🛰️ " + e.getMessage())); } });
    }

    /** Every few seconds: Claude's new commands. */
    private void rcFetch() {
        if (!rcOn) return;
        String token = Prefs.ghToken(this);
        int n = rcIssue;
        long after = rcLast;
        rcNet.execute(() -> {
            try {
                org.json.JSONArray l = Remote.since(token, n, after);
                runOnUiThread(() -> {
                    for (int i = 0; i < l.length(); i++) {
                        JSONObject c = l.optJSONObject(i);
                        if (c == null) continue;
                        rcLast = Math.max(rcLast, c.optLong("id"));
                        String b = c.optString("body").trim();
                        if (!b.startsWith("🛰️")) continue;
                        int a = b.indexOf('{'), z = b.lastIndexOf('}');
                        try { rcQueue.add(new JSONObject(b.substring(a, z + 1))); }
                        catch (Exception e) { rcSend("📱 ⛔ ما فهمت الأمر: " + e.getMessage()); }
                    }
                    rcNext();
                    if (rcOn) web.postDelayed(rcPoll, 5000);
                });
            } catch (Exception e) {
                runOnUiThread(() -> { note("⛔ 🛰️ " + e.getMessage()); if (rcOn) web.postDelayed(rcPoll, 15000); });
            }
        });
    }

    private void rcNext() {
        if (!rcOn || rcWaiting != null || rcAfterLoad != null || rcQueue.isEmpty()) return;
        JSONObject c = rcQueue.poll();
        String id = c.optString("id", String.valueOf(System.currentTimeMillis() % 100000));
        String what = c.optString("do");
        rcWaiting = id;
        status.setText("🛰️ Claude: " + what);
        String cj = JSONObject.quote(c.toString());
        switch (what) {
            case "dump": rcOutline(o -> rcFinish(id, "```\n" + o + "\n```", false)); break;
            case "text":
                web.evaluateJavascript("(function(){return (document.body&&document.body.innerText||'').slice(0,50000)})()",
                        v -> rcFinish(id, "```\n" + rcStr(v) + "\n```", false));
                break;
            case "log": rcFinish(id, "```\n" + lines.toString().trim() + "\n```", false); break;
            case "open": {
                String url = c.optString("url");
                if (!url.startsWith("http")) { rcFinish(id, "⛔ رابط غلط", false); break; }
                rcWaiting = null; rcAfterLoad = id;
                web.loadUrl(url);
                web.postDelayed(() -> rcLoadedLate(id), 25_000);
                break;
            }
            case "back":
                rcWaiting = null; rcAfterLoad = id;
                if (web.canGoBack()) web.goBack(); else { rcAfterLoad = null; rcFinish(id, "ما فيه صفحة قبلها", false); break; }
                web.postDelayed(() -> rcLoadedLate(id), 15_000);
                break;
            case "scroll":
                web.evaluateJavascript("window.scrollBy(0," + c.optInt("y", 600) + ")", v -> web.postDelayed(() -> rcOutline(o -> rcFinish(id, "نزلت\n```\n" + o + "\n```", false)), 800));
                break;
            case "fill":
                web.evaluateJavascript(withNs("NS.rcFill(JSON.parse(" + cj + ")).then(function(r){Nasher.rcDone(" + JSONObject.quote(id) + ",r)})"), null);
                break;
            case "click":
                web.evaluateJavascript(withNs("NS.rcPeek(JSON.parse(" + cj + "))"), v -> {
                    try {
                        JSONObject pk = new JSONObject(rcStr(v));
                        if (!pk.optBoolean("ok")) { rcFinish(id, "⛔ " + pk.optString("why"), false); return; }
                        String lb = pk.optString("label");
                        Runnable go = () -> {
                            rcWaiting = null; rcAfterLoad = id;
                            web.evaluateJavascript(withNs("NS.rcClick(JSON.parse(" + cj + ")).then(function(r){setTimeout(function(){Nasher.rcDone(" + JSONObject.quote(id) + ",r)},2500)})"), null);
                            web.postDelayed(() -> rcLoadedLate(id), 20_000);
                        };
                        if (RC_RISKY.matcher(lb).find()) rcAsk("يبي يضغط «" + lb + "»", go, id); else go.run();
                    } catch (Exception e) { rcFinish(id, "⛔ " + e, false); }
                });
                break;
            case "js": {
                String code = c.optString("code");
                Runnable go = () -> web.evaluateJavascript(withNs(code), v -> web.postDelayed(() -> rcFinish(id, "```\n" + rcStr(v) + "\n```", false), 300));
                if (java.util.regex.Pattern.compile("click|submit|dispatchEvent|\\.value\\s*=|fetch\\(|XMLHttpRequest|location|\\.remove\\(|innerHTML\\s*=").matcher(code).find())
                    rcAsk("يبي يشغّل كود يغيّر في الصفحة:\n" + (code.length() > 300 ? code.substring(0, 300) + "…" : code), go, id);
                else go.run();
                break;
            }
            default: rcFinish(id, "⛔ ما أعرف «" + what + "». أعرف: dump, text, log, open, back, scroll, click, fill, js", false);
        }
    }

    /** Something that changes his account: he says yes on the phone first (3 minutes, else no). */
    private void rcAsk(String what, Runnable go, String id) {
        if (Prefs.rcTrust(this)) { note("🛰️ " + what.split("\n")[0] + " — موافق (من الإعدادات)"); go.run(); return; }
        final boolean[] done = {false};
        AlertDialog d = new AlertDialog.Builder(this).setTitle("🛰️ Claude " + what.split("\n")[0])
                .setMessage(what + "\n\nهذا ممكن يغيّر شي في حسابك. أسمح له؟")
                .setCancelable(false)
                .setPositiveButton("✅ اسمح", (x, w) -> { done[0] = true; go.run(); })
                .setNegativeButton("❌ لا", (x, w) -> { done[0] = true; rcFinish(id, "❌ صاحب الجوال ما سمح", false); })
                .show();
        status.setText("✋ Claude ينتظر موافقتك");
        web.postDelayed(() -> { if (!done[0]) { done[0] = true; try { d.dismiss(); } catch (Exception ignored) {} rcFinish(id, "❌ ما رد خلال ٣ دقايق — ما سويته", false); } }, 180_000);
    }

    /** A command's answer; after one that changes the page, with the page. */
    private void rcFinish(String id, String text, boolean fromPage) {
        if (!rcOn) return;
        if (id.equals(rcAfterLoad)) {
            // a click: report once the page is still or loaded again
            rcAfterLoad = null;
            String head = text;
            rcOutline(o -> { rcSend("📱 ✅ " + id + "\n" + head + "\n```\n" + o + "\n```"); rcWaiting = null; status.setText("🛰️ Claude متصل"); rcNext(); });
            return;
        }
        if (!id.equals(rcWaiting)) return;
        rcSend("📱 ✅ " + id + "\n" + text);
        rcWaiting = null;
        status.setText("🛰️ Claude متصل");
        rcNext();
    }

    private void rcPageLoaded() {
        if (!rcOn || rcAfterLoad == null) return;
        String id = rcAfterLoad;
        web.postDelayed(() -> { if (id.equals(rcAfterLoad)) rcFinish(id, "انفتحت صفحة: " + web.getUrl(), true); }, 2500);
    }

    private void rcLoadedLate(String id) { if (id.equals(rcAfterLoad)) rcFinish(id, "⚠️ ما خلص التحميل — هذا اللي فيها الحين", true); }

    private void rcOutline(java.util.function.Consumer<String> then) {
        web.evaluateJavascript(withNs("(function(){try{return NS.outline()}catch(e){return 'URL '+location.href+'\\n(NS ما جهز: '+e+')'}})()"), v -> then.accept(rcStr(v)));
    }

    /** evaluateJavascript's answer (JSON) as plain text. */
    private static String rcStr(String v) {
        if (v == null || "null".equals(v)) return "";
        try { return new org.json.JSONArray("[" + v + "]").get(0).toString(); } catch (Exception e) { return v; }
    }

    /** 🔗 this page is one of his ads on another site: which ad? */
    private void linkHere(Sites.Site st) {
        String url = web.getUrl();
        java.util.List<Ad> mine = new java.util.ArrayList<>();
        for (Ad x : Ad.all(this)) if (!x.sold()) mine.add(x);
        if (mine.isEmpty()) { Toast.makeText(this, "ما عندك إعلانات في ناشر", Toast.LENGTH_LONG).show(); return; }
        String[] n = new String[mine.size()];
        for (int i = 0; i < n.length; i++) n[i] = (mine.get(i).siteUrl(st.key).startsWith("http") ? "🟢 " : "⚪ ") + mine.get(i).title;
        new AlertDialog.Builder(this).setTitle("🔗 هذي الصفحة إعلان في " + st.name + " — أي إعلان؟")
                .setItems(n, (d, w) -> {
                    Ad x = mine.get(w);
                    x.siteUrl(st.key, url);
                    x.save(this);
                    note("🔗 «" + x.title + "» صار منشور في " + st.name);
                    Toast.makeText(this, "✅ ربطته: «" + x.title + "» في " + st.name, Toast.LENGTH_SHORT).show();
                }).show();
    }

    private View chip(String text, int bg, View.OnClickListener l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        View b = button(this, text, bg, bg == RED ? WHITE : INK, l);
        b.setLayoutParams(p);
        return b;
    }

    // ------------------------------------------------------------------ publish: fill the add page

    private void startPublish(long id) {
        Ad a = Ad.get(this, id);
        if (a == null) return;
        adId = id; job = "publish"; filledOnce = false; photoArmed = false; photoNext = 0; videoGiven = false;
        lines.setLength(0);
        // 3.8: Haraj is always 🧠 (he asked: no teaching, no old steps)
        if (pubSite == Sites.HARAJ) { startSmart(a); return; }
        String rn = a.stepsFor(pubSite.key);
        JSONArray steps = Recipes.get(this, rn);
        if (steps != null && steps.length() > 0) {
            playSteps = steps; playNext = 0; playing = true; photosGiven = false; published = false;
            note("🚀 نشر تلقائي في " + pubSite.name + ": " + a.title + " — بخطوات «" + rn + "» (" + steps.length() + " خطوة)");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            armTimeout(60_000, () -> playStopped(playNext, pubSite.name + " ما فتح خلال دقيقة"));
            web.loadUrl(pubSite.home);
            return;
        }
        // 3.4: no learnt steps — 🧠 fill Haraj's own form (the same for every type) by itself
        if (pubSite == Sites.HARAJ) { startSmart(a); return; }
        startTeach(id);
    }

    // ------------------------------------------------------------------ 🧠 publish with no learnt steps

    private boolean smart, smartStarted;

    private void startSmart(Ad a) {
        java.util.List<String> path = Sections.of(this, a);
        int type = Sections.type(path);
        if (type == 0) { // real estate: his own (license + map)
            if (chain != null) { siteDone(false, "العقار تنشره بنفسك (ترخيص الهيئة والخريطة)"); return; }
            if (autoMode) { endAuto("🏠 «" + a.title + "» عقار — تنشره بنفسك", true); return; }
            status.setText("🏠 العقار تنشره بنفسك"); web.loadUrl(HOME + "post"); return;
        }
        smart = true; smartStarted = false;
        playSteps = new JSONArray();
        try { playSteps.put(new JSONObject().put("kind", "click").put("text", "🧠 تعبئة نموذج حراج")); } catch (Exception ignored) {}
        playNext = 0; playing = true; published = false; photosGiven = false;
        note("🧠 أنشر «" + a.title + "» بدون خطوات — القسم: " + Sections.text(path));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        armTimeout(150_000, () -> playStopped(0, "النموذج ما خلص خلال دقيقتين ونص"));
        buildChips();
        web.loadUrl(HOME + "post");
    }

    private void smartGo() {
        Ad a = Ad.get(this, adId);
        if (a == null || !playing || !smart) return;
        java.util.List<String> path = Sections.of(this, a);
        JSONArray p = new JSONArray();
        for (String x : path) p.put(x);
        run("NS.smartPost(" + adJson(a) + "," + Sections.type(path) + "," + p + ")");
    }

    private void onSmartReady(boolean ok, String msg) {
        if (!playing || !smart) return;
        note((ok ? "🧠 " : "⚠️ ") + msg);
        if (!ok) { playStopped(0, msg); return; }
        cancelTimeout();
        Runnable go = () -> {
            published = true;
            Ad p = Ad.get(this, adId);
            if (p != null && p.queued()) { p.status = Ad.POSTED; p.save(this); }
            Prefs.lastPublish(this, System.currentTimeMillis());
            armTimeout(40_000, () -> { if (playing) { stopPlay(); smart = false; note("⚠️ انشر بس ما شفت صفحة الإعلان — احفظ رابطه بـ«🔗»"); if (chain != null) siteDone(true, "انشر — بس رابطه ما انحفظ"); else if (autoMode) endAuto("📣 نشرت «" + (p == null ? "" : p.title) + "» (رابطه ما انحفظ)", true); buildChips(); } });
            run("NS.smartSubmit()");
        };
        if (Prefs.autoPublish(this) || autoMode || chain != null) { go.run(); return; }
        status.setText("✋ جاهز للنشر");
        new AlertDialog.Builder(this).setTitle("🚀 جاهز، أنشر؟")
                .setMessage(msg + "\n\nراجع الإعلان في الصفحة لو تبي، وبعدها «انشر».")
                .setCancelable(false)
                .setPositiveButton("انشر", (d, w) -> go.run())
                .setNegativeButton("أراجع وأنشر بنفسي", (d, w) -> { stopPlay(); smart = false; filledOnce = true; note("✋ وقفت قبل النشر — اضغط «إنشاء الإعلان» بنفسك"); buildChips(); })
                .show();
    }

    /** The ad as the page script needs it. */
    private JSONObject adJson(Ad a) {
        JSONObject j = new JSONObject();
        try {
            j.put("title", a.title).put("body", a.body).put("price", a.price).put("city", a.city).put("hasVideo", a.hasVideo());
        } catch (Exception ignored) {}
        return j;
    }

    private boolean pendingAdd;

    private void fill() {
        Ad a = Ad.get(this, adId);
        if (a == null) return;
        filledOnce = true;
        try {
            JSONObject j = new JSONObject().put("title", a.title).put("body", a.body).put("price", a.price);
            run("NS.fill(" + j + ")");
        } catch (Exception e) { note("⛔ " + e); }
    }

    private void put(String text) { run("NS.put(" + JSONObject.quote(text) + ")"); }

    /** A new address: after publishing, the ad's own page → offer to save its link. */
    private String lastUrl = "";
    private void watchUrl(String url) {
        if (url == null || url.equals(lastUrl)) return;
        lastUrl = url;
        if (recording && isPubAd(url) && !Ad.knownOn(this, pubSite, url) && published) {
            web.postDelayed(() -> finishTeach(url), 1500);
            return;
        }
        if ("publish".equals(job) && published && isPubAd(url) && !Ad.knownOn(this, pubSite, url)) {
            web.postDelayed(() -> keepLink(url), 1200);
            return;
        }
        if ("publish".equals(job) && filledOnce && isPubAd(url) && !Ad.knownOn(this, pubSite, url)) {
            web.postDelayed(() -> saveLink(url, false), 1500);
        }
    }

    private void saveLink(String url, boolean asked) {
        Ad a = Ad.get(this, adId);
        if (a == null) return;
        if (pubSite == Sites.HARAJ && !Ad.isAdUrl(url)) { Toast.makeText(this, "افتح صفحة الإعلان نفسه في حراج أول", Toast.LENGTH_LONG).show(); return; }
        if (pubSite != Sites.HARAJ && Sites.of(url) != pubSite) { Toast.makeText(this, "افتح صفحة الإعلان نفسه في " + pubSite.name + " أول", Toast.LENGTH_LONG).show(); return; }
        if (!asked && pubSite == Sites.HARAJ && Ad.key(url).equals(Ad.key(a.harajUrl))) return;
        new AlertDialog.Builder(this)
                .setTitle("🔗 هذا إعلانك في " + pubSite.name + "؟")
                .setMessage("«" + a.title + "»\n\n" + url + "\n\nأحفظ الرابط عشان أتابعه، و«انباع» يذكّرك فيه.")
                .setPositiveButton("احفظ", (d, w) -> {
                    boolean fresh = pubSite == Sites.HARAJ && a.postedAt == 0;
                    storeLink(a, url);
                    if (fresh) Prefs.lastPublish(this, System.currentTimeMillis());
                    note("✅ انحفظ رابط الإعلان");
                    job = ""; adId = 0;
                    buildChips();
                    // a new ad he finished by hand: its video goes up too, the same as when Nasher presses «إنشاء»
                    if (fresh && pubSite == Sites.HARAJ && a.hasVideo() && !videoGiven) { long vid = a.id; web.postDelayed(() -> startVideo(vid, false), 2500); }
                })
                .setNegativeButton("لا", null)
                .show();
    }

    // ------------------------------------------------------------------ photos: the page's file picker

    private boolean photoArmed;
    private int photoNext;

    private boolean chooseFiles(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p) {
        Ad a = adId == 0 ? null : Ad.get(this, adId);
        boolean ours = a != null && ("publish".equals(job) || "teach".equals(job) || "video".equals(job));
        boolean wantsVideo = false, wantsImage = false;
        for (String t : p.getAcceptTypes() == null ? new String[0] : p.getAcceptTypes()) {
            String x = t == null ? "" : t.toLowerCase();
            if (x.contains("video") || x.contains("mp4") || x.contains("mov")) wantsVideo = true;
            if (x.contains("image") || x.contains("jpg") || x.contains("jpeg") || x.contains("png")) wantsImage = true;
        }
        boolean generic = !wantsVideo && !wantsImage;
        // his ad's video: when Haraj asks for a video (or the video button was just tapped)
        if (ours && a.hasVideo() && ((wantsVideo && !wantsImage) || ("video".equals(job) && (wantsVideo || generic)) || (videoArmed && (wantsVideo || generic)))) {
            videoGiven = true;
            videoArmed = false;
            cb.onReceiveValue(new Uri[]{Uri.parse(a.video)});
            note("🎬 أعطى حراج الفيديو");
            return true;
        }
        // publishing one of his ads: Haraj gets that ad's own photos (⭐ first), never the phone's gallery
        if (ours && !a.photos.isEmpty() && !(wantsVideo && !wantsImage)) {
            photosGiven = true;
            boolean many = p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
            List<Uri> out = new ArrayList<>();
            if (many) {
                for (String f : a.photos) out.add(Uri.fromFile(new File(f)));
                photoNext = a.photos.size();
                // a box that takes photos and videos together: his video goes in with them
                if (wantsVideo && a.hasVideo() && !videoGiven) { out.add(Uri.parse(a.video)); videoGiven = true; note("🎬 الفيديو مع الصور"); }
            }
            else {
                if (photoNext >= a.photos.size()) photoNext = 0;
                out.add(Uri.fromFile(new File(a.photos.get(photoNext++))));
            }
            cb.onReceiveValue(out.toArray(new Uri[0]));
            note("🖼 أعطى حراج " + out.size() + " صورة" + (many ? "" : " (" + photoNext + " من " + a.photos.size() + ")"));
            return true;
        }
        // otherwise: the phone's own picker
        pickCb = cb;
        try {
            startActivityForResult(p.createIntent(), 7);
        } catch (Exception e) { pickCb = null; cb.onReceiveValue(null); return false; }
        return true;
    }

    private ValueCallback<Uri[]> pickCb;
    private boolean videoArmed, videoGiven;

    // ------------------------------------------------------------------ 🎬 the video, on the ad's own page in Haraj

    private boolean videoChained; // straight after publishing (a scheduled run ends after it)

    private void startVideo(long id, boolean chained) {
        Ad a = Ad.get(this, id);
        if (a == null || !a.hasUrl() || !a.hasVideo()) { if (chained && chain != null) { siteDone(true, ""); return; } if (chained && autoMode) endAuto("✅ نشرت «" + (a == null ? "" : a.title) + "»", true); return; }
        adId = id; job = "video"; videoChained = chained; videoGiven = false; videoArmed = false;
        note("🎬 يرفع الفيديو لإعلان «" + a.title + "»");
        expectAd = true;
        armTimeout(120_000, () -> videoDone(false, "ما خلص رفع الفيديو خلال دقيقتين"));
        web.loadUrl(a.harajUrl);
    }

    private void videoDone(boolean ok, String msg) {
        if (!"video".equals(job)) return;
        cancelTimeout();
        Ad a = Ad.get(this, adId);
        String t = a == null ? "" : a.title;
        note((ok ? "🎬 " : "⛔ ") + msg);
        job = ""; adId = 0;
        buildChips();
        if (videoChained && chain != null) { siteDone(true, ok ? "مع الفيديو" : "⚠️ الفيديو: " + msg); return; }
        if (videoChained && autoMode) { endAuto((ok ? "✅ نشرت «" + t + "» مع الفيديو" : "✅ نشرت «" + t + "» — ⚠️ الفيديو: " + msg), true); return; }
        new AlertDialog.Builder(this).setTitle(ok ? "🎬 الفيديو" : "⛔ الفيديو ما انرفع")
                .setMessage(msg + (ok ? "" : "\n\nارفعه بنفسك من صفحة الإعلان، أو أرسل لي «📋 انسخ لـClaude» عشان أضبطه."))
                .setPositiveButton("تمام", null).show();
    }

    /** A real finger tap at a spot of the page (CSS pixels): file pickers open only for real taps. */
    private void tapAt(float cssX, float cssY, float innerWidth) {
        float k = innerWidth > 0 ? web.getWidth() / innerWidth : getResources().getDisplayMetrics().density;
        float x = cssX * k, y = cssY * k;
        long t = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(down);
        down.recycle();
        web.postDelayed(() -> {
            long u = android.os.SystemClock.uptimeMillis();
            android.view.MotionEvent up = android.view.MotionEvent.obtain(t, u, android.view.MotionEvent.ACTION_UP, x, y, 0);
            up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            web.dispatchTouchEvent(up);
            up.recycle();
        }, 70);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 7 && pickCb != null) { pickCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data)); pickCb = null; }
    }

    // ------------------------------------------------------------------ refresh all, one by one

    private boolean running;
    private final List<Ad> queue = new ArrayList<>();
    private int qi, okN, waitN, failN;
    private final StringBuilder report = new StringBuilder();
    private Runnable timeout;
    private final Runnable nextRun = this::openNext;

    /** «🔄 حدّث الكل» by hand: the ads Haraj will take now (24 h since their last refresh). */
    private void startRefreshAll() {
        if (running) return;
        List<Ad> live = Ad.live(this), due = new ArrayList<>();
        for (Ad a : live) if (a.dueNow()) due.add(a);
        if (live.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("🔄 حدّث الكل")
                    .setMessage("ما عندك إعلانات منشورة بروابطها.\n\nانشر إعلان من «ناشر»، أو افتح صفحتك في حراج واضغط «📥 خذ إعلاناتي من الصفحة».")
                    .setPositiveButton("تمام", null).show();
            return;
        }
        if (due.isEmpty()) {
            Ad next = live.get(0);
            for (Ad a : live) if (a.due() < next.due()) next = a;
            new AlertDialog.Builder(this).setTitle("🔄 ما فيه إعلان مستحق الحين")
                    .setMessage("حراج يقبل تحديث واحد لكل إعلان كل 24 ساعة.\n\nأقرب واحد: «" + next.title + "»\n" + next.dueText()
                            + "\n\nلو حدّثتها الحين حراج غالبًا بيرفض.")
                    .setPositiveButton("تمام", null)
                    .setNeutralButton("حدّثها كلها غصب", (d, w) -> runRefresh(live, false))
                    .show();
            return;
        }
        runRefresh(due, false);
    }

    /** One round of the day (from the schedule): its ads that are due now or within half an hour. */
    private void startRound(int round) {
        if (running) return;
        List<Ad> mine = new ArrayList<>();
        long soon = System.currentTimeMillis() + 30 * 60_000L;
        for (Ad a : Ad.live(this)) {
            if (a.slot < 0) { a.assignSlot(this); a.save(this); }
            if (a.slotIn(this) == round && a.due() <= soon) mine.add(a);
        }
        // ads whose own round passed while they weren't due yet: they ride along with this one
        for (Ad a : Ad.live(this)) if (a.slotIn(this) != round && a.dueNow() && a.due() > 0 && overdue(a)) mine.add(a);
        if (mine.isEmpty()) { note("🔄 الدورة " + (round + 1) + ": ما فيه إعلان مستحق"); endAuto("ما فيه إعلان مستحق في هذي الدورة", false); return; }
        runRefresh(mine, true);
    }

    /** Due for more than 6 hours: its round was missed (phone off, Haraj said wait…). */
    private boolean overdue(Ad a) { return System.currentTimeMillis() - a.due() > 6 * Prefs.HOUR; }

    private void runRefresh(List<Ad> list, boolean auto) {
        queue.clear();
        queue.addAll(list);
        queue.sort((x, y) -> Long.compare(x.due(), y.due()));
        autoMode = auto;
        running = true; job = "refresh";
        qi = 0; okN = 0; waitN = 0; failN = 0;
        report.setLength(0);
        lines.setLength(0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        note("🔄 يحدّث " + queue.size() + " إعلان، بفاصل " + Prefs.gap(this) + " ثانية بين كل إعلان");
        buildChips();
        openNext();
    }

    private void openNext() {
        if (!running) return;
        if (qi >= queue.size()) { finishRefresh(); return; }
        Ad a = Ad.get(this, queue.get(qi).id);
        if (a == null || !a.hasUrl()) { qi++; openNext(); return; }
        queue.set(qi, a);
        long wait = a.due() - System.currentTimeMillis();
        if (wait > 0 && wait <= 35 * 60_000L && autoMode) {
            // a few minutes short of its 24 h: wait for it rather than lose a day
            status.setText("⏳ «" + a.title + "» يصير مستحق بعد " + ((wait + 59_999) / 60_000) + " دقيقة — أنتظره");
            web.postDelayed(nextRun, wait + 20_000);
            return;
        }
        status.setText("🔄 " + (qi + 1) + " من " + queue.size() + ": " + a.title);
        armTimeout(45_000, () -> refreshResult("error", "الصفحة ما فتحت خلال 45 ثانية"));
        expectAd = true;
        web.loadUrl(a.harajUrl);
    }

    private boolean expectAd;
    /** Started by the schedule (not by his hand): no dialogs, a notice at the end, then close. */
    private boolean autoMode;

    private void refreshResult(String kind, String msg) {
        if (!running || qi >= queue.size()) return;
        cancelTimeout();
        Ad a = queue.get(qi);
        String mark;
        long now = System.currentTimeMillis();
        switch (kind) {
            case "ok": case "pressed":
                okN++; mark = "✅"; a.refreshedAt = now; a.nextAt = 0; break;
            case "wait":
                waitN++; mark = "⏳"; a.nextAt = now + waitFrom(msg); break;
            default:
                failN++; mark = "⛔";
        }
        noneRow = "none".equals(kind) ? noneRow + 1 : 0;
        a.save(this);
        String line = mark + " " + a.title + " — " + msg;
        report.append(line).append('\n');
        note(line);
        qi++;
        if (noneRow >= 2 && qi < queue.size()) { pageChanged(); return; }
        if (qi < queue.size()) {
            int gap = Prefs.gap(this);
            int jitter = (int) (Math.random() * 6);
            status.setText("⏸ ينتظر " + (gap + jitter) + " ثانية قبل الإعلان الجاي…");
            web.postDelayed(nextRun, (gap + jitter) * 1000L);
        } else finishRefresh();
    }

    private int noneRow; // «ما لقيت زر تحديث» in a row

    /** Two ads in a row without Haraj's «تحديث» button: Haraj changed the page (or he's signed out). Stop, don't go on blind. */
    private void pageChanged() {
        run("NS.dump()"); // the page's shape, copied for Claude
        int left = queue.size() - qi;
        String why = "⛔ وقفت التحديث: إعلانين ورا بعض ما لقيت فيهم زر «تحديث».\n"
                + "يا إنك طالع من حسابك في حراج، يا إن حراج غيّر شكل الصفحة.\n"
                + "باقي " + left + " إعلان ما لمستها.\n\n"
                + "📋 نسخت لك الصفحة والسجل: الصقها لـClaude عشان يصلّحه.";
        report.append(why).append('\n');
        noneRow = 0;
        stopRun();
        buildChips();
        if (autoMode) { endAuto("⛔ التحديث وقف: حراج غيّر الصفحة أو أنت طالع من حسابك\n" + report.toString().trim(), true); return; }
        new AlertDialog.Builder(this).setTitle("⛔ وقفت التحديث")
                .setMessage(report.toString().trim())
                .setPositiveButton("تمام", null).show();
    }

    // ------------------------------------------------------------------ 💸 a new price he approved: Haraj's edit page, filled in

    private boolean editPending;

    private void startEdit(long id, String newPrice) {
        Ad a = Ad.get(this, id);
        if (a == null || !a.hasUrl()) { Toast.makeText(this, "ما عندي رابط هذا الإعلان في حراج", Toast.LENGTH_LONG).show(); return; }
        if (busy()) { Toast.makeText(this, "ناشر مشغول الحين — اضغط ✅ وافق من التنبيه بعد ما يخلص", Toast.LENGTH_LONG).show(); return; }
        Reminder.cancelNotice(this, Drops.noticeId(a));
        if (newPrice != null && !newPrice.isEmpty()) {
            String old = a.price;
            Drops.apply(a, newPrice);
            a.save(this);
            note("💸 السعر في ناشر: " + old + " ← " + newPrice + ". أفتح الإعلان في حراج وأعبّي السعر الجديد…");
        }
        adId = id; job = "edit";
        lines.setLength(0);
        expectAd = true; editPending = true;
        status.setText("💸 يفتح الإعلان ويضغط «تعديل»…");
        armTimeout(60_000, () -> { if (editPending) { editPending = false; status.setText("⚠️ صفحة التعديل ما فتحت — اضغط «تعديل» بنفسك، وبعدها «🤖 عبّي الإعلان»"); } });
        // Haraj's edit page has its own address: …/<number>/edit
        String k = Ad.key(a.harajUrl);
        if (k.matches("\\d{6,}")) { expectAd = false; web.loadUrl(HOME + k + "/edit"); }
        else web.loadUrl(a.harajUrl);
    }

    // ------------------------------------------------------------------ what an ad's page shows: comments, section, Haraj's notifications

    /** 📊 the ad's numbers, read right after its refresh. */
    private void onStats(String json) {
        try {
            Ad a = "refresh".equals(job) && running && qi < queue.size() ? queue.get(qi) : Ad.get(this, adId);
            if (a == null) return;
            a.stats = new JSONObject(json);
            a.statsAt = System.currentTimeMillis();
            a.save(this);
            note("📊 " + a.statsLine());
        } catch (Exception e) { note("⛔ 📊 " + e); }
    }

    // ------------------------------------------------------------------ 💬 after a refresh round: unread chats in /chat

    private Runnable afterChat;

    private void checkChat(Runnable then) {
        afterChat = then;
        job = "chat";
        status.setText("💬 يشيك على الرسائل…");
        armTimeout(25_000, () -> onUnread("[]", "صفحة الرسائل ما فتحت"));
        web.loadUrl(HOME + "chat");
    }

    private void onUnread(String json, String err) {
        if (!"chat".equals(job)) return;
        cancelTimeout();
        job = "";
        try {
            JSONArray who = new JSONArray(json);
            if (!err.isEmpty()) note("⚠️ 💬 " + err);
            else if (who.length() == 0) { note("💬 ما فيه رسائل جديدة"); Prefs.lastUnread(this, ""); }
            else {
                StringBuilder n = new StringBuilder();
                for (int i = 0; i < who.length(); i++) n.append(i == 0 ? "" : "، ").append(who.optString(i));
                note("💬 رسائل ما قريتها من: " + n);
                if (!n.toString().equals(Prefs.lastUnread(this))) {
                    Reminder.notice(this, 960, "💬 عندك " + who.length() + (who.length() == 1 ? " محادثة" : " محادثات") + " ما قريتها في حراج",
                            "من: " + n + "\nرد عليهم من داخل حراج: حراج يحظر اللي ما يرد على العملاء.",
                            new Intent(this, HarajActivity.class).putExtra(EXTRA_OPEN, HOME + "chat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    Prefs.lastUnread(this, n.toString());
                }
            }
        } catch (Exception e) { note("⛔ 💬 " + e); }
        Runnable t = afterChat;
        afterChat = null;
        if (t != null) t.run();
    }

    private void onFacts(String json) {
        try {
            JSONObject f = new JSONObject(json);
            Ad a = "refresh".equals(job) && running && qi < queue.size() ? queue.get(qi) : Ad.get(this, adId);
            if (a == null) return;
            // 💬 a new comment on this ad
            int cm = f.optInt("comments", -1);
            if (cm >= 0) {
                if (a.comments >= 0 && cm > a.comments) {
                    int n = cm - a.comments;
                    Reminder.notice(this, 800 + (int) (a.id % 1000), "💬 " + (n == 1 ? "تعليق جديد" : n + " تعليقات جديدة") + " على «" + a.title + "»",
                            "اضغط وأفتح لك الإعلان في حراج، ورد عليه بسرعة: حراج يعتبر ضعف التواصل مخالفة.",
                            new Intent(this, HarajActivity.class).putExtra(EXTRA_OPEN, a.harajUrl).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    note("💬 " + n + " تعليق جديد على «" + a.title + "»");
                }
                a.comments = cm;
            }
            // ✅ the section it actually went up in
            JSONArray cr = f.optJSONArray("crumbs");
            if (cr != null && cr.length() > 0) {
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < cr.length(); i++) {
                    String t = cr.optString(i).trim();
                    if (t.isEmpty() || t.equals("كل الحراج")) continue;
                    if (b.length() > 0) b.append(" ← ");
                    b.append(t);
                }
                String sec = b.toString();
                if (!sec.isEmpty() && !sec.equals(a.section)) {
                    a.section = sec;
                    if (a.category.isEmpty()) a.category = sec;
                    String looks = Checker.section(Checker.norm(a.title + " " + a.body)), says = Checker.section(Checker.norm(sec));
                    if (looks != null && says != null && !looks.equals(says)) {
                        Reminder.notice(this, 900 + (int) (a.id % 1000), "⚠️ «" + a.title + "» نازل في قسم غلط",
                                "حراج حاطه في «" + sec + "»، والإعلان شكله " + looks + ". العرض في قسم خطأ مخالفة: افتحه وعدّل القسم.",
                                new Intent(this, HarajActivity.class).putExtra(EXTRA_OPEN, a.harajUrl).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        note("⚠️ «" + a.title + "» في «" + sec + "» — شكله " + looks);
                    } else note("✅ القسم: " + sec);
                }
            }
            a.save(this);
            // 📍 the city Haraj shows it in, against the one its description says
            String hc = f.optString("city").trim();
            if (!hc.isEmpty() && !hc.equals(a.hcity)) {
                a.hcity = hc;
                java.util.regex.Matcher mc = java.util.regex.Pattern.compile("المدينة\\s*[:：]\\s*([^\\n•]+)").matcher(a.body);
                if (mc.find()) {
                    String said = Checker.norm(mc.group(1)), real = Checker.norm(hc);
                    if (!said.isEmpty() && !said.contains(real) && !real.contains(said)) {
                        Reminder.notice(this, 950 + (int) (a.id % 1000), "📍 «" + a.title + "»: المدينة مختلفة",
                                "حراج حاطه في «" + hc + "» والوصف يقول «" + mc.group(1).trim() + "». حراج يعتبرها معلومة خطأ — عدّل واحد منهم.",
                                new Intent(this, HarajActivity.class).putExtra(EXTRA_OPEN, a.harajUrl).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        note("📍 «" + a.title + "»: حراج «" + hc + "» والوصف «" + mc.group(1).trim() + "»");
                    }
                }
                a.save(this);
            }
            String fu = f.optString("feeUrl");
            if (fu.startsWith("http") && !fu.equals(a.feeUrl)) { a.feeUrl = fu; a.save(this); }
            // 🔔 Haraj's notifications (comments, messages, …) went up since last time
            int nt = f.optInt("notes", -1), last = Prefs.notes(this);
            if (nt >= 0) {
                if (last >= 0 && nt > last) {
                    String url = f.optString("notesUrl");
                    Reminder.notice(this, 9, "🔔 عندك " + nt + " إشعار في حراج",
                            "جاك " + (nt - last) + " جديد من آخر مرة. اضغط وأفتحها لك.",
                            new Intent(this, HarajActivity.class).putExtra(EXTRA_OPEN, url.startsWith("http") ? url : HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                Prefs.notes(this, nt);
            }
        } catch (Exception e) { note("⛔ " + e); }
    }

    /** «بعد 5 ساعات و 20 دقيقة» → that long; nothing readable → 2 hours. */
    static long waitFrom(String msg) {
        String t = msg == null ? "" : msg;
        StringBuilder d = new StringBuilder();
        for (char ch : t.toCharArray()) d.append(ch >= '\u0660' && ch <= '\u0669' ? (char) ('0' + ch - '\u0660') : ch);
        t = d.toString();
        long ms = 0;
        java.util.regex.Matcher h = java.util.regex.Pattern.compile("(\\d+)\\s*(ساعة|ساعات|س\\b)").matcher(t);
        if (h.find()) ms += Long.parseLong(h.group(1)) * Prefs.HOUR;
        else if (t.contains("ساعتين")) ms += 2 * Prefs.HOUR;
        else if (t.contains("ساعة")) ms += Prefs.HOUR;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*(دقيقة|دقائق|د\\b)").matcher(t);
        if (m.find()) ms += Long.parseLong(m.group(1)) * 60_000L;
        return ms > 0 ? ms + 2 * 60_000L : 2 * Prefs.HOUR;
    }

    private void finishRefresh() {
        stopRun();
        Prefs.lastRefreshAll(this, System.currentTimeMillis());
        Drops.check(this);
        checkChat(this::refreshSummary);
    }

    private void refreshSummary() {
        status.setText("🔄 خلص التحديث");
        String title = "🔄 خلص: ✅ " + okN + "  ⏳ " + waitN + "  ⛔ " + failN;
        buildChips();
        if (autoMode) { endAuto(title + "\n" + report.toString().trim(), true); return; }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(report.toString().trim() + (waitN > 0 ? "\n\n⏳ = حراج ما سمح بالتحديث الحين، وحفظت متى يسمح." : ""))
                .setPositiveButton("تمام", null)
                .setNeutralButton("انسخ", (d, w) -> copy("نتيجة التحديث", report.toString()))
                .show();
    }

    /** A scheduled run is over: tell him in a notice, then close the page after a moment. */
    private void endAuto(String text, boolean notify) {
        autoMode = false;
        if (notify) Reminder.notice(this, 5, text.split("\n")[0], text);
        Reminder.schedule(this);
        if (startedByClock) web.postDelayed(this::finish, 4000);
    }

    private void stopRun() {
        running = false;
        expectAd = false;
        cancelTimeout();
        web.removeCallbacks(nextRun);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if ("refresh".equals(job)) job = "";
    }

    private void armTimeout(long ms, Runnable r) {
        cancelTimeout();
        timeout = r;
        web.postDelayed(r, ms);
    }

    private void cancelTimeout() { if (timeout != null) { web.removeCallbacks(timeout); timeout = null; } }

    // ------------------------------------------------------------------ sold: delete from Haraj

    private void startSold(long id) {
        Ad a = Ad.get(this, id);
        if (a == null || !a.hasUrl()) return;
        adId = id; job = "sold";
        lines.setLength(0);
        note("✅ انباع: يفتح الإعلان ويحذفه من حراج");
        expectAd = true;
        armTimeout(45_000, () -> { expectAd = false; note("⛔ صفحة الإعلان ما فتحت"); });
        web.loadUrl(a.harajUrl);
    }

    // ------------------------------------------------------------------ market price: a search page

    private void startMarket(long id, String q) {
        adId = id; job = "market";
        lines.setLength(0);
        note("💰 يبحث في حراج عن: " + q);
        marketPending = true;
        try { web.loadUrl(HOME + "search/" + Uri.encode(q.trim())); } catch (Exception e) { note("⛔ " + e); }
    }

    private boolean marketPending;

    private void showMarket(String json) {
        try {
            JSONObject j = new JSONObject(json);
            JSONArray p = j.getJSONArray("prices");
            List<Double> v = new ArrayList<>();
            for (int i = 0; i < p.length(); i++) v.add(p.getDouble(i));
            v.sort(Double::compare);
            int ads = j.optInt("ads");
            if (v.isEmpty()) {
                new AlertDialog.Builder(this).setTitle("💰 سعر السوق")
                        .setMessage("لقيت " + ads + " إعلان في الصفحة، بس ما فيها أسعار مكتوبة.\n\nكثير في حراج يكتبون «السوم على الخاص». افتح كم إعلان بنفسك، وبعدها «💰 اقرأ الأسعار هنا».")
                        .setPositiveButton("تمام", null).show();
                return;
            }
            // drop the far ends (typos, «1 ريال») when there are enough prices
            List<Double> core = v;
            if (v.size() >= 6) core = v.subList(v.size() / 10, v.size() - v.size() / 10);
            double min = core.get(0), max = core.get(core.size() - 1);
            double med = core.size() % 2 == 1 ? core.get(core.size() / 2) : (core.get(core.size() / 2 - 1) + core.get(core.size() / 2)) / 2;
            String msg = "من " + v.size() + " سعر مكتوب في " + ads + " إعلان:\n\n"
                    + "• أقل سعر: " + money(min) + "\n• أعلى سعر: " + money(max) + "\n• المتوسط (الوسط): " + money(med)
                    + "\n\n⚠️ هذي أسعار مكتوبة في الإعلانات، وما تعني إنها انباعت فيها. تأكد إن الإعلانات لنفس سلعتك.";
            note("💰 أقل " + money(min) + " · أعلى " + money(max) + " · المتوسط " + money(med));
            AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("💰 سعر السوق").setMessage(msg)
                    .setNegativeButton("تمام", null);
            Ad a = adId == 0 ? null : Ad.get(this, adId);
            if (a != null) {
                final long m = Math.round(med);
                d.setPositiveButton("خله سعر إعلاني (" + m + ")", (x, w) -> {
                    a.price = String.valueOf(m);
                    a.save(this);
                    Toast.makeText(this, "✅ السعر صار " + m + " ريال", Toast.LENGTH_LONG).show();
                });
            }
            d.show();
        } catch (Exception e) { note("⛔ " + e); }
    }

    private static String money(double x) { return String.format(java.util.Locale.US, "%,d ريال", Math.round(x)); }

    // ------------------------------------------------------------------ his ads from his Haraj page

    private void takeMyAds(String json) {
        try {
            JSONArray a = new JSONArray(json);
            List<JSONObject> fresh = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (!Ad.known(this, o.getString("url"))) fresh.add(o);
            }
            if (fresh.isEmpty()) {
                Toast.makeText(this, a.length() == 0 ? "ما لقيت روابط إعلانات في هذي الصفحة — افتح صفحتك في حراج" : "كل الإعلانات اللي هنا محفوظة عندك", Toast.LENGTH_LONG).show();
                return;
            }
            String[] names = new String[fresh.size()];
            boolean[] on = new boolean[fresh.size()];
            for (int i = 0; i < names.length; i++) { String t = fresh.get(i).optString("title"); names[i] = t.isEmpty() ? fresh.get(i).getString("url") : t; }
            new AlertDialog.Builder(this)
                    .setTitle("📥 أي إعلانات هي لك؟")
                    .setMultiChoiceItems(names, on, (d, i, c) -> on[i] = c)
                    .setPositiveButton("أضفها", (d, w) -> {
                        int n = 0;
                        for (int i = 0; i < on.length; i++) {
                            if (!on[i]) continue;
                            Ad x = new Ad();
                            x.id = System.currentTimeMillis() + i;
                            x.title = names[i];
                            x.harajUrl = fresh.get(i).optString("url");
                            x.becamePosted(this);
                            x.postedAt = 1; // its last refresh is unknown: due now
                            x.save(this);
                            n++;
                        }
                        note("📥 انضاف " + n + " إعلان");
                        buildChips();
                    })
                    .setNegativeButton("إلغاء", null)
                    .show();
        } catch (Exception e) { note("⛔ " + e); }
    }

    // ------------------------------------------------------------------ 🎓 learn the steps once

    private boolean recording, published;
    private final List<JSONObject> recSteps = new ArrayList<>();

    // ------------------------------------------------------------------ 🚀 «انشر في كل المواقع»: one site after the other

    private java.util.List<Sites.Site> chain;
    private int chainIdx;
    private long chainAd;
    private final StringBuilder chainReport = new StringBuilder();

    private void startChain(long id, String keys) {
        Ad a = Ad.get(this, id);
        if (a == null) return;
        if (busy()) { Toast.makeText(this, "ناشر مشغول الحين — جرّب بعد ما يخلص", Toast.LENGTH_LONG).show(); return; }
        chain = new java.util.ArrayList<>();
        for (String k : (keys == null || keys.isEmpty() ? "haraj" : keys).split(",")) { Sites.Site st = Sites.get(k.trim()); if (st != null) chain.add(st); }
        chainIdx = 0; chainAd = id; chainReport.setLength(0);
        note("🚀 أنشر «" + a.title + "» في " + chain.size() + " مواقع");
        chainNext();
    }

    /** One site finished (or was skipped): note it, then the next one. */
    private void siteDone(boolean ok, String msg) {
        if (chain == null || chainIdx >= chain.size()) return;
        Sites.Site st = chain.get(chainIdx);
        String line = (ok ? "✅ " : "⛔ ") + st.name + (msg == null || msg.isEmpty() ? "" : ": " + msg);
        chainReport.append(line).append('\n');
        note(line);
        stopPlay(); recording = false; job = ""; adId = 0;
        chainIdx++;
        web.postDelayed(this::chainNext, 2500);
    }

    private void chainNext() {
        if (chain == null) return;
        Ad a = Ad.get(this, chainAd);
        while (a != null && chainIdx < chain.size()) {
            Sites.Site st = chain.get(chainIdx);
            boolean up = st == Sites.HARAJ ? a.posted() && a.hasUrl() : a.siteUrl(st.key).startsWith("http");
            String skip = up ? "منشور فيه من قبل" : Prefs.login(this, st.key) == 0 ? "مو داخل حسابك فيه — سجّل دخولك وانشره" : null;
            if (skip == null) break;
            String line = (up ? "✅ " : "⏭ ") + st.name + ": " + skip;
            chainReport.append(line).append('\n');
            note(line);
            chainIdx++;
        }
        if (a == null || chainIdx >= chain.size()) { chainEnd(a); return; }
        Sites.Site st = chain.get(chainIdx);
        pubSite = st;
        // its learnt steps on this site: its own, or the ones with its Haraj steps' / section's name, or the only ones
        if (Recipes.get(this, a.stepsFor(st.key)) == null) {
            java.util.List<String> names = Recipes.namesFor(this, st);
            String pick = null;
            for (String n : names) {
                String bare = n.substring(Sites.prefix(st).length());
                if ((!a.recipe.isEmpty() && bare.equals(a.recipe)) || (!a.category.isEmpty() && bare.equals(a.category))) pick = n;
            }
            if (pick == null && names.size() == 1) pick = names.get(0);
            if (pick != null) { a.stepsFor(st.key, pick); a.save(this); }
            else if (names.isEmpty()) {
                if (autoMode) { siteDone(false, "ما تعلّمت خطواته — انشر فيه مرة وأنت موجود"); return; }
                status.setText("✋ " + st.name + ": أول مرة — علّمني");
                startTeach(a.id);
                return;
            } else {
                if (autoMode) { siteDone(false, "له أكثر من خطوات — اختر وحدة للإعلان"); return; }
                java.util.List<String> opts = new java.util.ArrayList<>(names);
                opts.add("🎓 علّمني خطوات جديدة");
                final Ad fa = a;
                new AlertDialog.Builder(this).setTitle("🧭 أي خطوات في " + st.name + "؟").setCancelable(false)
                        .setItems(opts.toArray(new String[0]), (d, w) -> {
                            if (w < names.size()) { fa.stepsFor(st.key, names.get(w)); fa.save(this); startPublish(fa.id); }
                            else startTeach(fa.id);
                        })
                        .setNegativeButton("تخطّه", (d, w) -> siteDone(false, "تخطيته"))
                        .show();
                return;
            }
        }
        status.setText("🚀 " + (chainIdx + 1) + "/" + chain.size() + " — " + st.name);
        startPublish(a.id);
    }

    private void chainEnd(Ad a) {
        String t = a == null ? "" : a.title;
        String rep = chainReport.toString().trim();
        chain = null;
        // from the queue: never published twice, also when Haraj wasn't one of the sites
        if (a != null && a.queued()) { a.status = a.hasUrl() ? Ad.POSTED : Ad.DRAFT; a.queuedAt = 0; a.save(this); }
        status.setText("📣 خلصت");
        buildChips();
        if (autoMode) { endAuto("📣 نشرت «" + t + "»\n" + rep, true); return; }
        new AlertDialog.Builder(this).setTitle("📣 «" + t + "»")
                .setMessage(rep.isEmpty() ? "ما فيه مواقع" : rep)
                .setPositiveButton("تمام", null).show();
    }

    /** The site this publishing (or teaching) is on. */
    private Sites.Site pubSite = Sites.HARAJ;

    private boolean isPubAd(String url) { return Sites.isAdUrl(pubSite, url); }

    /** Steps learnt on another site get its name in front, once. */
    private static boolean x0(String n, Sites.Site s) { return s != Sites.HARAJ && !n.startsWith(Sites.prefix(s)); }

    /** Its link on the site it was just published on: Haraj also marks it published (status, refresh). */
    private void storeLink(Ad a, String url) {
        String u = url.split("\\?")[0];
        if (pubSite == Sites.HARAJ) { a.harajUrl = u; a.becamePosted(this); }
        else a.siteUrl(pubSite.key, u);
        a.save(this);
    }

    private void startTeach(long id) {
        Ad a = Ad.get(this, id);
        if (a == null) return;
        adId = id; job = "teach"; recording = true; published = false; filledOnce = false; photoArmed = false; photoNext = 0;
        recSteps.clear();
        lines.setLength(0);
        note("🎓 أول مرة في " + pubSite.name + ": اختر أنت القسم والمدينة، والباقي أعبّيه لحالي. أسجّل كل زر تضغطه.");
        new AlertDialog.Builder(this).setTitle("🎓 علّمني الخطوات في " + pubSite.name)
                .setMessage("هذا أول إعلان في " + pubSite.name + "، فأتعلم منك الخطوات مرة وحدة:\n\n١) اضغط «أضف إعلان»\n٢) اختر القسم والمدينة وكل اللي يطلبه " + pubSite.name + "\n٣) العنوان والوصف والسعر والصور أعبّيها لحالي أول ما تطلع صفحتها\n٤) اضغط زر النشر\n\nإذا خلصت وما وقفت لحالي، اضغط «⏹ خلصت — احفظ الخطوات» فوق.\n\nأسجّل كل خطوة، ومن الإعلان الجاي أسويها كلها بدالك.")
                .setPositiveButton("ابدأ", null).show();
        web.loadUrl(pubSite.home);
    }

    private void addRecStep(String json) {
        if (!recording) return;
        try {
            JSONObject s = new JSONObject(json);
            if ("click".equals(s.optString("kind"))) {
                String t = s.optString("text");
                // the app's own chips are not on the page, so every tap here is his
                if (t.matches("^(نشر|انشر|أنشر|نشر الإعلان|نشر الاعلان|إرسال|ارسال|إضافة الإعلان|أضف الإعلان|تأكيد النشر)$")) published = true;
            }
            recSteps.add(s);
            String k = s.optString("kind");
            note("🎓 " + (recSteps.size()) + ") " + ("click".equals(k) ? "👆 «" + s.optString("text") + "»" : "field".equals(k) ? "✍️ خانة" : "select".equals(k) ? "📋 «" + s.optString("text") + "»" : "🖼 صور"));
            buildChips();
        } catch (Exception ignored) {}
    }

    /** Learning done (he pressed ⏹, or his ad's page opened after «نشر»): show the steps, name them, keep them. */
    private void finishTeach(String adUrl) {
        if (!recording) return;
        recording = false;
        Ad a = Ad.get(this, adId);
        if (a == null) { job = ""; buildChips(); return; }
        if (adUrl != null) {
            storeLink(a, adUrl);
            if (pubSite == Sites.HARAJ) Prefs.lastPublish(this, System.currentTimeMillis());
            note("✅ انحفظ رابط الإعلان");
        }
        JSONArray steps = Recipes.tidy(recSteps, a);
        if (steps.length() == 0) { note("⚠️ ما سجّلت أي خطوة"); job = ""; buildChips(); if (chain != null) siteDone(adUrl != null, "ما سجّلت أي خطوة"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        final Sites.Site ts = pubSite;
        android.widget.EditText name = input(this, a.category.isEmpty() ? "قسم " + (Recipes.namesFor(this, ts).size() + 1) : a.category, "اسم الخطوات، مثل: قسم العود", false);
        box.addView(name);
        TextView list = tv(this, "\n" + Recipes.describe(steps) + (Recipes.hasPublish(steps) ? "" : "\n\n⚠️ ما عرفت زر النشر — بيوقف في الآخر وتضغطه أنت."), 13, INK, false);
        box.addView(list);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("🎓 سجّلت " + steps.length() + " خطوة" + (adUrl != null ? " وانحفظ إعلانك" : ""))
                .setView(sv)
                .setCancelable(false)
                .setPositiveButton("احفظ الخطوات", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) n = "قسم " + (Recipes.namesFor(this, ts).size() + 1);
                    if (x0(n, ts)) n = Sites.prefix(ts) + n; // «مستعمل: قسم العود»
                    Recipes.put(this, n, steps);
                    Ad x = Ad.get(this, adId);
                    if (x != null) { x.stepsFor(ts.key, n); if (x.category.isEmpty() && ts == Sites.HARAJ) x.category = n; x.save(this); }
                    note("✅ حفظت «" + n + "» — المرة الجاية «🚀 انشر» يسويها كلها");
                    boolean hadVideo = false;
                    for (int k = 0; k < steps.length(); k++) if ("video".equals(steps.optJSONObject(k).optString("kind"))) hadVideo = true;
                    if (adUrl != null && x != null && x.hasVideo() && !hadVideo && ts == Sites.HARAJ) { long vid = x.id; web.postDelayed(() -> startVideo(vid, false), 1500); }
                    job = ""; adId = 0;
                    buildChips();
                    if (chain != null) siteDone(adUrl != null, adUrl != null ? "وتعلّمت خطواته" : "حفظت الخطوات بس رابطه ما انحفظ");
                })
                .setNegativeButton("لا تحفظ", (d, w) -> { job = ""; buildChips(); if (chain != null) siteDone(adUrl != null, adUrl != null ? "" : "ما انحفظ رابطه"); })
                .show();
        buildChips();
    }

    // ------------------------------------------------------------------ ▶ replay the steps

    private JSONArray playSteps;
    private int playNext;
    private boolean playing, photosGiven;

    private void playFrom() {
        if (!playing || playSteps == null) return;
        Ad a = Ad.get(this, adId);
        if (a == null) { stopPlay(); return; }
        if (playNext >= playSteps.length()) { playEnded(); return; }
        try {
            JSONObject ad = adJson(a);
            run("NS.play(" + playSteps + "," + ad + "," + playNext + ",false)");
        } catch (Exception e) { playStopped(playNext, String.valueOf(e)); }
    }

    private void askPublish(int i) {
        if (!playing) return;
        cancelTimeout();
        Runnable go = () -> {
            playNext = i + 1; // a page change after the tap must not tap «نشر» again
            published = true;
            // from here it counts as published (even if its link isn't caught): never twice from the queue
            Ad p = Ad.get(this, adId);
            if (p != null && p.queued()) { p.status = Ad.POSTED; p.save(this); }
            Prefs.lastPublish(this, System.currentTimeMillis());
            try {
                Ad a = Ad.get(this, adId);
                JSONObject ad = adJson(a);
                run("NS.play(" + playSteps + "," + ad + "," + i + ",true)");
            } catch (Exception e) { playStopped(i, String.valueOf(e)); }
        };
        if (Prefs.autoPublish(this) || autoMode || chain != null) { go.run(); return; }
        status.setText("✋ جاهز للنشر");
        new AlertDialog.Builder(this).setTitle("🚀 جاهز، أنشر؟")
                .setMessage("عبّيت كل شيء. راجع الإعلان في الصفحة لو تبي، وبعدها «انشر».")
                .setCancelable(false)
                .setPositiveButton("انشر", (d, w) -> go.run())
                .setNegativeButton("أراجع وأنشر بنفسي", (d, w) -> { stopPlay(); filledOnce = true; note("✋ وقفت قبل النشر — اضغط زر النشر بنفسك"); buildChips(); })
                .show();
    }

    private void playStopped(int i, String why) {
        if (!playing) return;
        stopPlay();
        String step = "";
        try { step = Recipes.describe(new JSONArray().put(playSteps.getJSONObject(Math.min(i, playSteps.length() - 1)))).replaceFirst("^1\\) ", ""); } catch (Exception ignored) {}
        note("⛔ وقف عند " + step + ": " + why);
        if (chain != null) { siteDone(false, "وقف عند الخطوة " + (i + 1) + " (" + step + "): " + why); return; }
        if (autoMode) {
            Ad a = Ad.get(this, adId);
            endAuto("⛔ النشر التلقائي وقف\n«" + (a == null ? "" : a.title) + "» وقف عند الخطوة " + (i + 1) + ": " + step + " — " + why
                    + "\nالإعلان باقي في الطابور. افتحه وانشره بنفسك، أو أرسل «📋 انسخ لـClaude».", true);
            return;
        }
        new AlertDialog.Builder(this).setTitle("⛔ النشر وقف")
                .setMessage(why + "\n\nكمّل أنت من الصفحة، وأنا أحفظ رابط الإعلان وأرفع الفيديو بعد ما تنشر. وإذا تكرر، أرسل «📋 انسخ لـClaude».")
                .setPositiveButton("أكمل أنا", (d, w) -> { filledOnce = true; buildChips(); })
                .show();
        buildChips();
    }

    private void playEnded() {
        if (!playing) return;
        stopPlay();
        if (chain != null) {
            if (!published) { siteDone(false, "خلصت الخطوات وما لقيت زر النشر"); return; }
            final int at = chainIdx;
            web.postDelayed(() -> { if (chain != null && chainIdx == at) siteDone(true, "انشر — بس رابطه ما انحفظ"); }, 25_000);
            return;
        }
        if (autoMode) {
            if (!published) { endAuto("⚠️ خلصت الخطوات وما لقيت زر النشر\nالإعلان باقي في الطابور — علّمني الخطوات من جديد.", true); return; }
            // published: its page should open and keepLink() reports; if the link never comes, still report
            web.postDelayed(() -> { if (autoMode) endAuto("✅ نشرت الإعلان من الطابور (رابطه ما انحفظ — الصقه في الإعلان)", true); }, 25_000);
        }
        note("✅ خلصت الخطوات");
        if (!published) { filledOnce = true; note("👆 اضغط زر النشر في حراج"); }
        buildChips();
    }

    private void stopPlay() {
        playing = false;
        smart = false;
        cancelTimeout();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** After a replayed «نشر»: the ad's page opened — keep its link without asking. */
    private void keepLink(String url) {
        Ad a = Ad.get(this, adId);
        if (a == null) return;
        storeLink(a, url);
        if (pubSite == Sites.HARAJ) Prefs.lastPublish(this, System.currentTimeMillis());
        stopPlay();
        status.setText("✅ انشر الإعلان في " + pubSite.name + " وانحفظ رابطه");
        note("✅ انشر «" + a.title + "» في " + pubSite.name + " وانحفظ رابطه");
        Toast.makeText(this, "✅ انشر الإعلان", Toast.LENGTH_LONG).show();
        job = ""; adId = 0; published = false;
        buildChips();
        if (chain != null) {
            if (a.hasVideo() && !videoGiven && pubSite == Sites.HARAJ) { long vid = a.id; web.postDelayed(() -> startVideo(vid, true), 2500); return; }
            siteDone(true, "");
            return;
        }
        if (a.hasVideo() && !videoGiven && pubSite == Sites.HARAJ) { long vid = a.id; web.postDelayed(() -> startVideo(vid, true), 2500); return; }
        if (autoMode) endAuto("✅ نشرت «" + a.title + "» من الطابور\n" + Ad.queue(this).size() + " إعلان باقي في الطابور", true);
    }

    // ------------------------------------------------------------------ 🛒 find sellers (to buy)

    private String buyQuery = "", buyStage = "";
    private int buyCount, buyIdx, noGrowth;
    private boolean searchBoxTried, expectBuyAd;
    private final List<JSONObject> buyLinks = new ArrayList<>();
    private final java.util.Set<String> buySeen = new java.util.HashSet<>();
    private JSONArray buyResults = new JSONArray();
    private final Runnable buyNext = this::readNext;

    private void startBuy(String q, int count) {
        stopRun(); stopPlay(); recording = false;
        job = "buy"; buyQuery = q; buyCount = Math.max(1, count); buyStage = "search";
        buyLinks.clear(); buySeen.clear(); buyResults = new JSONArray();
        buyIdx = 0; noGrowth = 0; searchBoxTried = false;
        lines.setLength(0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        note("🛒 أدوّر على «" + q + "» — أبي " + buyCount + " إعلان");
        status.setText("🔍 يبحث في حراج…");
        buildChips();
        armTimeout(45_000, () -> { if ("search".equals(buyStage)) { if (buyLinks.isEmpty()) trySearchBox(); else beginRead(); } });
        web.loadUrl(HOME + "search/" + Uri.encode(q));
    }

    private void trySearchBox() {
        if (searchBoxTried) { finishBuy("ما لقيت إعلانات لـ«" + buyQuery + "»"); return; }
        searchBoxTried = true;
        note("🔍 رابط البحث ما جاب شيء، أجرب خانة البحث في حراج");
        run("NS.searchBox(" + JSONObject.quote(buyQuery) + ")");
    }

    private void onAdsFound(String json) {
        if (!"buy".equals(job) || !"search".equals(buyStage)) return;
        int before = buyLinks.size();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length() && buyLinks.size() < buyCount; i++) {
                JSONObject o = a.getJSONObject(i);
                if (buySeen.add(o.optString("id"))) buyLinks.add(o);
            }
        } catch (Exception ignored) {}
        int got = buyLinks.size() - before;
        status.setText("🔍 لقيت " + buyLinks.size() + " من " + buyCount + " إعلان…");
        if (buyLinks.size() >= buyCount) { beginRead(); return; }
        if (buyLinks.isEmpty() && !searchBoxTried) { trySearchBox(); return; }
        noGrowth = got == 0 ? noGrowth + 1 : 0;
        if (noGrowth >= 3) {
            if (buyLinks.isEmpty()) { finishBuy("ما لقيت إعلانات لـ«" + buyQuery + "»"); return; }
            note("ℹ️ حراج ما عنده أكثر من " + buyLinks.size() + " إعلان لهذا البحث");
            beginRead();
            return;
        }
        armTimeout(45_000, () -> { if ("search".equals(buyStage)) beginRead(); });
        web.postDelayed(() -> { if ("search".equals(buyStage)) run("NS.moreAds()"); }, 1200);
    }

    private void beginRead() {
        if (!"buy".equals(job) || "read".equals(buyStage)) return;
        cancelTimeout();
        if (buyLinks.isEmpty()) { finishBuy("ما لقيت إعلانات"); return; }
        buyStage = "read";
        buyIdx = 0;
        note("📖 أقرأ " + buyLinks.size() + " إعلان واحد واحد");
        readNext();
    }

    private void readNext() {
        if (!"buy".equals(job) || !"read".equals(buyStage)) return;
        if (buyIdx >= buyLinks.size()) { finishBuy(null); return; }
        JSONObject o = buyLinks.get(buyIdx);
        status.setText("📖 " + (buyIdx + 1) + " من " + buyLinks.size() + ": " + o.optString("title"));
        expectBuyAd = true;
        basics = null;
        armTimeout(45_000, () -> onAdRead("{\"error\":\"الصفحة ما فتحت\"}"));
        web.loadUrl(o.optString("url"));
    }

    /** What was read before «تواصل» (price, city, description…), kept in case the rest never comes. */
    private JSONObject basics;

    private void readStarted(String url) {
        if (!"buy".equals(job) || !"read".equals(buyStage)) return;
        // the page is in: a full minute from now for reading and «تواصل»
        armTimeout(60_000, () -> onAdRead("{\"error\":\"القراءة طوّلت أكثر من دقيقة\"}"));
    }

    private void onAdBasics(String json) {
        try { basics = new JSONObject(json); } catch (Exception ignored) {}
    }

    private JSONObject rowFrom(JSONObject link, JSONObject r) throws Exception {
        return new JSONObject()
                .put("id", link.optString("id"))
                .put("url", link.optString("url"))
                .put("title", r.optString("title").isEmpty() ? link.optString("title") : r.optString("title"))
                .put("price", r.optString("price"))
                .put("priceText", r.optString("priceText"))
                .put("details", r.optJSONArray("details") == null ? new JSONArray() : r.optJSONArray("details"))
                .put("desc", r.optString("desc"))
                .put("city", r.optString("city"))
                .put("seller", r.optString("seller"))
                .put("time", r.optString("time"))
                .put("phones", r.optJSONArray("phones") == null ? new JSONArray() : r.optJSONArray("phones"));
    }

    private void onAdRead(String json) {
        if (!"buy".equals(job) || !"read".equals(buyStage)) return;
        JSONObject r;
        try { r = new JSONObject(json); } catch (Exception e) { r = new JSONObject(); }
        String key = Ad.key(r.optString("url"));
        // a late answer for an ad already passed: put it on that ad's row, don't move on again
        if (!key.isEmpty() && (buyIdx >= buyLinks.size() || !key.equals(Ad.key(buyLinks.get(buyIdx).optString("url"))))) {
            for (int i = 0; i < buyResults.length(); i++) {
                JSONObject old = buyResults.optJSONObject(i);
                if (old != null && key.equals(Ad.key(old.optString("url"))) && !r.has("error")) {
                    try {
                        JSONObject fixed = rowFrom(old, r);
                        buyResults.put(i, fixed);
                        Buy.results(this, buyResults);
                        note("↩️ وصلت بيانات «" + fixed.optString("title") + "» متأخرة وانحفظت");
                    } catch (Exception ignored) {}
                }
            }
            return;
        }
        if (buyIdx >= buyLinks.size()) return;
        cancelTimeout();
        expectBuyAd = false;
        JSONObject link = buyLinks.get(buyIdx);
        // the page never answered in full: keep what was read before «تواصل»
        if (r.has("error") && basics != null && Ad.key(basics.optString("url")).equals(Ad.key(link.optString("url")))) {
            String err = r.optString("error");
            r = basics;
            try { r.put("how", "timeout"); } catch (Exception ignored) {}
            note("⚠️ " + err + " — حفظت اللي انقرأ قبل «تواصل»");
        }
        basics = null;
        try {
            JSONObject row = rowFrom(link, r);
            if (r.has("error")) note("⛔ " + (buyIdx + 1) + ") ما انقرأ: " + r.optString("error"));
            buyResults.put(row);
            Buy.results(this, buyResults); // in memory as it goes: stopping halfway loses nothing (nothing is written to the phone)
            JSONArray ph = row.optJSONArray("phones");
            String how = r.optString("how");
            String phoneNote = ph.length() > 0 ? "📞 " + ph.optString(0)
                    : "private".equals(how) ? "✉️ رسائل خاصة بس"
                    : "nowindow".equals(how) ? "⚠️ نافذة تواصل ما طلعت"
                    : "nobutton".equals(how) ? "ما فيه زر تواصل"
                    : "nonumber".equals(how) ? "⚠️ ما طلع رقم" : "";
            note((buyIdx + 1) + ") " + row.optString("title")
                    + " · " + (row.optString("price").isEmpty() ? "بدون سعر" : row.optString("price") + " ريال")
                    + (row.optString("city").isEmpty() ? "" : " · " + row.optString("city"))
                    + (phoneNote.isEmpty() ? "" : " · " + phoneNote));
        } catch (Exception e) { note("⛔ " + e); }
        buyIdx++;
        if (buyIdx >= buyLinks.size()) { finishBuy(null); return; }
        long wait = 4000 + (long) (Math.random() * 3000);
        web.postDelayed(buyNext, wait);
    }

    private void finishBuy(String why) {
        if (!"buy".equals(job)) return;
        cancelTimeout();
        web.removeCallbacks(buyNext);
        job = ""; buyStage = "";
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Buy.results(this, buyResults);
        buildChips();
        int n = buyResults.length(), phones = 0;
        for (int i = 0; i < n; i++) { JSONArray p = buyResults.optJSONObject(i).optJSONArray("phones"); if (p != null && p.length() > 0) phones++; }
        status.setText("🛒 خلص: " + n + " إعلان");
        new AlertDialog.Builder(this)
                .setTitle(n > 0 ? "🛒 قرأت " + n + " إعلان" : "🛒 ما لقيت شيء")
                .setMessage((why == null ? "" : why + "\n\n") + (n > 0 ? "📞 " + phones + " منها فيها رقم، والباقي تراسلهم من محادثة حراج." : "جرّب كلمة ثانية، أو أرسل لي «📋 انسخ لـClaude» من صفحة البحث."))
                .setPositiveButton(n > 0 ? "اعرض القائمة" : "تمام", (d, w) -> { if (n > 0) { startActivity(new Intent(this, BuyActivity.class)); finish(); } })
                .show();
    }

    // ------------------------------------------------------------------ page events

    private void pageReady(String url) {
        if (url == null) return;
        if (recording) {
            Ad ra = Ad.get(this, adId);
            web.postDelayed(() -> run("NS.rec(" + (ra == null ? "null" : adJson(ra).toString()) + ")"), 700);
            return;
        }
        if ("buy".equals(job)) {
            if ("search".equals(buyStage)) web.postDelayed(() -> { if ("search".equals(buyStage)) run("NS.collectAds()"); }, 2500);
            else if ("read".equals(buyStage) && expectBuyAd && Ad.isAdUrl(url)) { expectBuyAd = false; web.postDelayed(() -> run("NS.readAd()"), 2000); }
            return;
        }
        if ("video".equals(job) && expectAd && Ad.isAdUrl(url)) {
            expectAd = false;
            web.postDelayed(() -> run("NS.addVideo()"), 2500);
            return;
        }
        if (playing && smart) {
            if (!smartStarted && url.contains("/post")) { smartStarted = true; web.postDelayed(this::smartGo, 2500); }
            return;
        }
        if (playing) { web.postDelayed(this::playFrom, 1500); return; }
        if (pendingAdd && "publish".equals(job)) {
            pendingAdd = false;
            web.postDelayed(() -> run("NS.startAdd()"), 1500);
            return;
        }
        if (marketPending && "market".equals(job)) {
            marketPending = false;
            web.postDelayed(() -> run("NS.market()"), 2500);
            return;
        }
        if ("chat".equals(job)) {
            if (url.contains("/chat")) web.postDelayed(() -> { if ("chat".equals(job)) run("NS.unread()"); }, 2500);
            return;
        }
        if ("edit".equals(job)) {
            Ad ea = Ad.get(this, adId);
            if (ea == null) return;
            if (expectAd && Ad.isAdUrl(url)) { expectAd = false; web.postDelayed(() -> run("NS.edit(" + adJson(ea) + ")"), 2500); }
            else if (editPending && (!Ad.isAdUrl(url) || url.contains("/edit"))) web.postDelayed(() -> { if (editPending) run("NS.fill(" + adJson(ea) + ")"); }, 2500);
            return;
        }
        if (expectAd && Ad.isAdUrl(url)) {
            expectAd = false;
            if ("refresh".equals(job) && running) {
                armTimeout(30_000, () -> refreshResult("error", "ما جاني رد من صفحة الإعلان"));
                web.postDelayed(() -> run("NS.refresh()"), 2500);
            } else if ("sold".equals(job)) {
                cancelTimeout();
                web.postDelayed(() -> run("NS.remove()"), 2500);
            }
        }
    }

    private void showStatus(String url, boolean done) {
        if (url == null || running) return;
        boolean login = url.contains("/login") || url.contains("/signin") || url.contains("/auth") || url.contains("/register");
        Sites.Site st = Sites.of(url);
        String name = st == null ? "موقع ثاني" : st.name;
        if (login) status.setText("🔴 سجّل دخولك في " + name + " هنا (مرة وحدة، وتنحفظ)");
        else status.setText(done ? "🟢 " + name + ("publish".equals(job) ? " — نشر إعلان" : "") : "⏳ يفتح " + name + "…");
    }

    private void note(String s) {
        lines.append(s).append('\n');
        String all = lines.toString();
        log.setText(all.substring(Math.max(0, all.length() - 500)));
    }

    private void copy(String label, String text) {
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, "✅ نسخت " + label, Toast.LENGTH_SHORT).show();
    }

    private String helpers;
    /** The page script, then a call: what evaluateJavascript gets (NS is only there after it). */
    private String withNs(String call) {
        if (helpers == null) {
            try (java.io.InputStream in = getAssets().open("haraj.js")) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                helpers = out.toString("UTF-8");
            } catch (Exception e) { note("⛔ " + e); return call; }
        }
        // once a page: put the script in only when that page doesn't have it yet (it made the screen lag)
        return "if(!window.NS||!window.NS.rcPeek){" + helpers + "\n}\n;" + call;
    }

    private void run(String call) {
        if (helpers == null) {
            try (java.io.InputStream in = getAssets().open("haraj.js")) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                helpers = out.toString("UTF-8");
            } catch (Exception e) { note("⛔ " + e); return; }
        }
        web.evaluateJavascript(helpers + "\n;" + call, null);
    }

    /** JavaScript → app. */
    private class Bridge {
        @JavascriptInterface public void log(String s) { runOnUiThread(() -> note(s)); }
        @JavascriptInterface public void rcDone(String id, String text) { runOnUiThread(() -> rcFinish(id, text, true)); }
        @JavascriptInterface public void toast(String s) { runOnUiThread(() -> Toast.makeText(HarajActivity.this, s, Toast.LENGTH_SHORT).show()); }
        @JavascriptInterface public void page(String s) {
            runOnUiThread(() -> {
                String log = lines.toString().trim();
                copy("لـClaude", "📄 الصفحة\n" + s + "\n\n📋 سجل ناشر\n" + (log.isEmpty() ? "(فاضي)" : log));
                note("📋 نسخت الصفحة والسجل — الصقها لـClaude في المحادثة");
            });
        }
        @JavascriptInterface public void filled(int n, String msg) {
            runOnUiThread(() -> {
                if ("edit".equals(job)) {
                    editPending = false;
                    cancelTimeout();
                    status.setText(n > 0 ? "✅ عبّيت السعر الجديد — راجعه واضغط حفظ في حراج" : "⚠️ ما لقيت خانة السعر — عدّله بنفسك");
                    note(n > 0 ? "💸 راجع السعر واضغط زر الحفظ في حراج بنفسك" : "⚠️ " + msg);
                    job = "";
                    return;
                }
                status.setText(n > 0 ? "✅ عبّيت — كمّل أنت واضغط نشر" : "⚠️ ما لقيت الخانات");
            });
        }
        @JavascriptInterface public void facts(String json) { runOnUiThread(() -> onFacts(json)); }
        @JavascriptInterface public void smartReady(boolean ok, String msg) { runOnUiThread(() -> onSmartReady(ok, msg)); }
        @JavascriptInterface public void smartWait(String msg) {
            runOnUiThread(() -> {
                if (!playing || !smart) return;
                status.setText("✋ " + msg);
                note("✋ " + msg);
                armTimeout(240_000, () -> playStopped(0, "ما اخترت القسم خلال ٣ دقايق"));
            });
        }
        @JavascriptInterface public boolean pledgeOk() { return Prefs.pledgeOk(HarajActivity.this); }
        @JavascriptInterface public void stats(String json) { runOnUiThread(() -> onStats(json)); }
        @JavascriptInterface public void unread(String json, String err) { runOnUiThread(() -> onUnread(json, err)); }
        @JavascriptInterface public void editOpened(boolean ok, String msg) {
            runOnUiThread(() -> {
                note((ok ? "✏️ " : "⚠️ ") + msg);
                if (!ok) { editPending = false; cancelTimeout(); status.setText("⚠️ " + msg); }
            });
        }
        @JavascriptInterface public void addOpened(boolean ok) { runOnUiThread(() -> { if (ok) note("➡️ إذا طلب منك القسم اختره، وبعدها «🤖 عبّي الإعلان»"); }); }
        @JavascriptInterface public void refreshed(String kind, String msg) { runOnUiThread(() -> refreshResult(kind, msg)); }
        @JavascriptInterface public void removed(boolean ok, String msg) {
            runOnUiThread(() -> {
                note((ok ? "✅ " : "⛔ ") + msg);
                Ad a = Ad.get(HarajActivity.this, adId);
                if (ok && a != null) { a.status = Ad.SOLD; a.save(HarajActivity.this); }
                new AlertDialog.Builder(HarajActivity.this).setTitle(ok ? "✅ انباع" : "⛔ ما انحذف")
                        .setMessage(msg + (ok ? "\n\nعلّمته «مباع» في ناشر." : "\n\nاحذفه بنفسك من الصفحة، وبعدها علّمه «مباع» في ناشر."))
                        .setPositiveButton("تمام", null).show();
                job = ""; adId = 0;
            });
        }
        @JavascriptInterface public void recStep(String json) { runOnUiThread(() -> addRecStep(json)); }
        @JavascriptInterface public void stepStart(int i) { runOnUiThread(() -> { playNext = i + 1; armTimeout(40_000, () -> playStopped(i, "وقفت الصفحة عند هذي الخطوة")); status.setText("▶ خطوة " + (i + 1) + " من " + (playSteps == null ? 0 : playSteps.length())); }); }
        @JavascriptInterface public void askPublish(int i) { runOnUiThread(() -> HarajActivity.this.askPublish(i)); }
        @JavascriptInterface public void playStopped(int i, String why) { runOnUiThread(() -> HarajActivity.this.playStopped(i, why)); }
        @JavascriptInterface public void playEnded() { runOnUiThread(() -> HarajActivity.this.playEnded()); }
        @JavascriptInterface public boolean photosGiven() { return photosGiven; }
        @JavascriptInterface public void adsFound(String json) { runOnUiThread(() -> onAdsFound(json)); }
        @JavascriptInterface public void searchFailed(String msg) { runOnUiThread(() -> { if (buyLinks.isEmpty()) finishBuy(msg); else beginRead(); }); }
        @JavascriptInterface public void adRead(String json) { runOnUiThread(() -> onAdRead(json)); }
        @JavascriptInterface public void readStarted(String url) { runOnUiThread(() -> HarajActivity.this.readStarted(url)); }
        @JavascriptInterface public void adBasics(String json) { runOnUiThread(() -> onAdBasics(json)); }
        @JavascriptInterface public void tap(float x, float y, float w) { runOnUiThread(() -> tapAt(x, y, w)); }
        @JavascriptInterface public void videoArm() { runOnUiThread(() -> { videoArmed = true; videoGiven = false; }); }
        @JavascriptInterface public boolean videoGiven() { return videoGiven; }
        @JavascriptInterface public void videoDone(boolean ok, String msg) { runOnUiThread(() -> HarajActivity.this.videoDone(ok, msg)); }
        @JavascriptInterface public void market(String json) { runOnUiThread(() -> showMarket(json)); }
        @JavascriptInterface public void myAds(String json) { runOnUiThread(() -> takeMyAds(json)); }
        @JavascriptInterface public int photoCount() {
            if ("edit".equals(job)) return 0; // editing a price: its photos are already there
            Ad a = adId == 0 ? null : Ad.get(HarajActivity.this, adId);
            return a == null ? 0 : a.photos.size();
        }
        @JavascriptInterface public String photo(int i) {
            Ad a = adId == 0 ? null : Ad.get(HarajActivity.this, adId);
            if (a == null || i < 0 || i >= a.photos.size()) return "";
            File f = new File(a.photos.get(i));
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                return Base64.encodeToString(b, Base64.NO_WRAP);
            } catch (Exception e) { return ""; }
        }
    }
}
