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
            EXTRA_MARKET = "market", EXTRA_AD = "ad";

    private WebView web;
    private TextView status, log;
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        status = tv(this, "⏳ يفتح حراج…", 15, INK, true);
        status.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 4));
        root.addView(status);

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
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); take(i); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    @Override protected void onDestroy() {
        stopRun();
        web.destroy();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ what was asked

    private void take(Intent i) {
        if (i == null) { buildChips(); return; }
        long pub = i.getLongExtra(EXTRA_PUBLISH, 0), sold = i.getLongExtra(EXTRA_SOLD, 0);
        String q = i.getStringExtra(EXTRA_MARKET);
        boolean all = i.getBooleanExtra(EXTRA_REFRESH_ALL, false);
        i.removeExtra(EXTRA_PUBLISH); i.removeExtra(EXTRA_SOLD); i.removeExtra(EXTRA_MARKET); i.removeExtra(EXTRA_REFRESH_ALL);
        if (pub != 0) startPublish(pub);
        else if (sold != 0) startSold(sold);
        else if (q != null) startMarket(i.getLongExtra(EXTRA_AD, 0), q);
        else if (all) web.postDelayed(this::startRefreshAll, 1200);
        buildChips();
    }

    private void buildChips() {
        chips.removeAllViews();
        Ad a = adId == 0 ? null : Ad.get(this, adId);
        if (a != null && "publish".equals(job)) {
            chips.addView(chip("🤖 عبّي الإعلان", GOLD, v -> fill()));
            if (!a.title.isEmpty()) chips.addView(chip("📝 العنوان", PALE, v -> put(a.title)));
            if (!a.body.isEmpty()) chips.addView(chip("📄 الوصف", PALE, v -> put(a.body)));
            if (!a.price.isEmpty()) chips.addView(chip("💰 السعر", PALE, v -> put(a.price)));
            if (!a.photos.isEmpty()) chips.addView(chip("🖼 الصور (" + a.photos.size() + ")", PALE, v -> {
                photoArmed = true;
                Toast.makeText(this, "اضغط زر إضافة الصور في حراج، والصور تنحط لحالها", Toast.LENGTH_LONG).show();
            }));
            chips.addView(chip("🔗 هذا رابط إعلاني", PALE, v -> saveLink(web.getUrl(), true)));
        }
        if (running) chips.addView(chip("⏹ وقّف", RED, v -> { stopRun(); note("⏹ وقّفت"); buildChips(); }));
        else chips.addView(chip("🔄 حدّث الكل (" + Ad.live(this).size() + ")", PALE, v -> startRefreshAll()));
        chips.addView(chip("💰 اقرأ الأسعار هنا", PALE, v -> { job = "market"; run("NS.market()"); }));
        chips.addView(chip("📥 خذ إعلاناتي من الصفحة", PALE, v -> run("NS.myAds()")));
        chips.addView(chip("🏠 حراج", PALE, v -> web.loadUrl(HOME)));
        chips.addView(chip("📄 انسخ الصفحة", PALE, v -> run("NS.dump()")));
        chips.addView(chip("📋 انسخ السجل", PALE, v -> copy("سجل ناشر", lines.toString())));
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
        adId = id; job = "publish"; filledOnce = false; photoArmed = false;
        lines.setLength(0);
        note("🚀 نشر: " + a.title);
        note("١) يفتح «أضف إعلان»  ٢) اختر القسم إذا سألك  ٣) اضغط «🤖 عبّي الإعلان»");
        pendingAdd = true;
        if (web.getProgress() == 100) web.loadUrl(HOME);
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
        if ("publish".equals(job) && filledOnce && Ad.isAdUrl(url) && !Ad.known(this, url)) {
            web.postDelayed(() -> saveLink(url, false), 1500);
        }
    }

    private void saveLink(String url, boolean asked) {
        Ad a = Ad.get(this, adId);
        if (a == null) return;
        if (!Ad.isAdUrl(url)) { Toast.makeText(this, "افتح صفحة الإعلان نفسه في حراج أول", Toast.LENGTH_LONG).show(); return; }
        if (!asked && Ad.key(url).equals(Ad.key(a.harajUrl))) return;
        new AlertDialog.Builder(this)
                .setTitle("🔗 هذا إعلانك في حراج؟")
                .setMessage("«" + a.title + "»\n\n" + url + "\n\nأحفظ الرابط عشان «حدّث الكل» و«انباع» يشتغلون عليه.")
                .setPositiveButton("احفظ", (d, w) -> {
                    a.harajUrl = url.split("\\?")[0];
                    a.status = Ad.POSTED;
                    if (a.postedAt == 0) a.postedAt = System.currentTimeMillis();
                    a.save(this);
                    note("✅ انحفظ رابط الإعلان");
                    job = ""; adId = 0;
                    buildChips();
                })
                .setNegativeButton("لا", null)
                .show();
    }

    // ------------------------------------------------------------------ photos: the page's file picker

    private boolean photoArmed;
    private int photoNext;

    private boolean chooseFiles(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p) {
        Ad a = adId == 0 ? null : Ad.get(this, adId);
        if (a != null && "publish".equals(job) && !a.photos.isEmpty() && (photoArmed || filledOnce)) {
            boolean many = p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
            List<Uri> out = new ArrayList<>();
            if (many) { for (String f : a.photos) out.add(Uri.fromFile(new File(f))); photoNext = a.photos.size(); }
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

    private void startRefreshAll() {
        if (running) return;
        queue.clear();
        queue.addAll(Ad.live(this));
        if (queue.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("🔄 حدّث الكل")
                    .setMessage("ما عندك إعلانات منشورة بروابطها.\n\nانشر إعلان من «ناشر»، أو افتح صفحتك في حراج واضغط «📥 خذ إعلاناتي من الصفحة».")
                    .setPositiveButton("تمام", null).show();
            return;
        }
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
        Ad a = queue.get(qi);
        status.setText("🔄 " + (qi + 1) + " من " + queue.size() + ": " + a.title);
        armTimeout(45_000, () -> refreshResult("error", "الصفحة ما فتحت خلال 45 ثانية"));
        expectAd = true;
        web.loadUrl(a.harajUrl);
    }

    private boolean expectAd;

    private void refreshResult(String kind, String msg) {
        if (!running || qi >= queue.size()) return;
        cancelTimeout();
        Ad a = queue.get(qi);
        String mark;
        switch (kind) {
            case "ok": case "pressed": okN++; mark = "✅"; a.refreshedAt = System.currentTimeMillis(); a.save(this); break;
            case "wait": waitN++; mark = "⏳"; break;
            default: failN++; mark = "⛔";
        }
        String line = mark + " " + a.title + " — " + msg;
        report.append(line).append('\n');
        note(line);
        qi++;
        if (qi < queue.size()) {
            int gap = Prefs.gap(this);
            int jitter = (int) (Math.random() * 6);
            status.setText("⏸ ينتظر " + (gap + jitter) + " ثانية قبل الإعلان الجاي…");
            web.postDelayed(nextRun, (gap + jitter) * 1000L);
        } else finishRefresh();
    }

    private void finishRefresh() {
        stopRun();
        Prefs.lastRefreshAll(this, System.currentTimeMillis());
        status.setText("🔄 خلص التحديث");
        new AlertDialog.Builder(this)
                .setTitle("🔄 خلص: ✅ " + okN + "  ⏳ " + waitN + "  ⛔ " + failN)
                .setMessage(report.toString().trim() + (waitN > 0 ? "\n\n⏳ = حراج ما سمح بالتحديث الحين، جرّبه بعدين." : ""))
                .setPositiveButton("تمام", null)
                .setNeutralButton("انسخ", (d, w) -> copy("نتيجة التحديث", report.toString()))
                .show();
        buildChips();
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
                            x.status = Ad.POSTED;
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

    // ------------------------------------------------------------------ page events

    private void pageReady(String url) {
        if (url == null) return;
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
        if (login) status.setText("🔴 سجّل دخولك في حراج هنا (مرة وحدة، وتنحفظ)");
        else status.setText(done ? "🟢 حراج" + ("publish".equals(job) ? " — نشر إعلان" : "") : "⏳ يفتح…");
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
        @JavascriptInterface public void toast(String s) { runOnUiThread(() -> Toast.makeText(HarajActivity.this, s, Toast.LENGTH_SHORT).show()); }
        @JavascriptInterface public void page(String s) { runOnUiThread(() -> { copy("شكل الصفحة", s); note("📄 نسخت شكل الصفحة — الصقه في المحادثة"); }); }
        @JavascriptInterface public void filled(int n, String msg) {
            runOnUiThread(() -> { status.setText(n > 0 ? "✅ عبّيت — كمّل أنت واضغط نشر" : "⚠️ ما لقيت الخانات"); });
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
        @JavascriptInterface public void market(String json) { runOnUiThread(() -> showMarket(json)); }
        @JavascriptInterface public void myAds(String json) { runOnUiThread(() -> takeMyAds(json)); }
        @JavascriptInterface public int photoCount() {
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
