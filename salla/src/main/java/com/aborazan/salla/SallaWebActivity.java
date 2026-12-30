package com.aborazan.salla;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/**
 * «🌐 سلة (متصفح)»: Salla's merchant dashboard inside the app, driven with JavaScript.
 * First stage: log in once (the session is kept), copy the page's buttons/fields for study,
 * and a light test — «طلب جديد» + the default product, stopping at the draft.
 * The screen-tapping order maker (Pilot) is not touched.
 */
public class SallaWebActivity extends Activity {
    static final String HOME = "https://s.salla.sa/orders";

    private WebView web;
    private LinearLayout root;
    private TextView status, log;
    private final StringBuilder lines = new StringBuilder();

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.allowed(this)) { License.lock(this); finish(); return; }
        live = this;
        getWindow().setStatusBarColor(TEAL);
        WebView.enableSlowWholeDocumentDraw();
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        status = new TextView(this);
        status.setTextSize(15);
        status.setTextColor(INK);
        status.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 4));
        status.setText("⏳ يفتح سلة…");
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 4));
        row.addView(small("📱 التطبيق", v -> startActivity(new android.content.Intent(this, MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | android.content.Intent.FLAG_ACTIVITY_NEW_TASK))));
        row.addView(small("🚀 طلب كامل", v -> fullOrder()));
        row.addView(small("🔄 تحديث", v -> refresh()));
        row.addView(small("🏠 الرئيسية", v -> { note("🏠 الرئيسية"); web.loadUrl("https://s.salla.sa/"); }));
        row.addView(small("📄 انسخ الصفحة", v -> dumpPage()));
        row.addView(small("📋 انسخ السجل", v -> copy("سجل المتصفح", lines.toString())));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        root.addView(hs);

        log = new TextView(this);
        log.setTextSize(12);
        log.setTextColor(MUTED);
        log.setMaxLines(4);
        log.setPadding(dp(this, 12), 0, dp(this, 12), dp(this, 4));
        root.addView(log);

        java.io.File tp = new java.io.File(getFilesDir(), "test-pages");
        testPages = tp.isDirectory() ? tp : null;
        web = new WebView(this);
        Stores.attach(this, web); // 🏪 the active store's login
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        CookieManager cm = Stores.cookies(SallaWebActivity.this);
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "Pilot");
        // keep the Salla page at full priority even when he switches to another app during an order
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        web.setWebChromeClient(new WebChromeClient() {
            // a link or window.open to a new window (the shipping label): load it in a throwaway view just to learn its address
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean user, android.os.Message msg) {
                WebView w = new WebView(SallaWebActivity.this);
                Stores.attach(SallaWebActivity.this, w);
                w.setWebViewClient(new WebViewClient() {
                    boolean got;
                    @Override public boolean shouldOverrideUrlLoading(WebView x, android.webkit.WebResourceRequest r) { take(r.getUrl().toString()); return true; }
                    @Override public void onPageStarted(WebView x, String url, Bitmap f) { take(url); }
                    void take(String url) {
                        if (got || url == null || url.equals("about:blank")) return;
                        got = true;
                        fileUrl(url);
                        w.post(w::destroy);
                    }
                });
                w.setDownloadListener((url, ua, cd, mime, len) -> fileUrl(url));
                ((WebView.WebViewTransport) msg.obj).setWebView(w);
                msg.sendToTarget();
                return true;
            }
        });
        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url.startsWith("blob:") || url.startsWith("data:")) web.evaluateJavascript("(function(){var a=document.createElement('a');a.href=" + org.json.JSONObject.quote(url) + ";a.download='x';a.click();})()", null);
            else fileUrl(url);
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, android.webkit.WebResourceRequest r) { return testPages == null ? null : testPage(r.getUrl()); }
            @Override public void onPageStarted(WebView v, String url, Bitmap f) { showStatus(url, false); }
            @Override public void onPageFinished(WebView v, String url) {
                showStatus(url, true); Stores.cookies(SallaWebActivity.this).flush();
                if (url != null && url.contains("s.salla.sa")) run("0"); // the window.open / download catcher, also for his own taps
                maybeRunPending(url);
                maybeRunCarts(url);
                maybeRunProducts(url);
                maybeRunCoupons(url);
                maybeRunExplore(url);
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        web.loadUrl(HOME);
        // Android brought this screen back by itself (after an update, from the recent apps): its old order is not run again
        boolean restored = b != null || (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        if (restored && getIntent().getExtras() != null && !getIntent().getExtras().isEmpty()) note("↩️ رجعت صفحة سلة — ما أعيد الأمر القديم اللي كان فيها");
        else takeOrder(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i); setIntent(i);
        live = this;    // (Android may keep an older screen of this kind alive: the one that takes the job is the one ⏹ and «busy» mean)
        takeOrder(i);
    }


    /** 🔄: really reloads the page (the dashboard keeps its state otherwise). */
    private void refresh() {
        String u = web.getUrl();
        note("🔄 تحديث");
        if (u != null && u.contains("s.salla.sa/orders")) web.reload(); else web.loadUrl(HOME);
    }

    // ------------------------------------------------------------------ an order copied from WhatsApp

    private long orderId;          // the order being made from a copied message
    private String pending;        // its SP.full(...) call, waiting for the page
    private String lastCall;       // the call that ran (for one retry if the orders page wasn't up)
    private boolean pageRetried, aborted;
    private static SallaWebActivity live;

    /** 🏪 Another store chosen: this screen (on the old store's login) closes. */
    static void closeForSwitch() { if (live != null) live.finish(); }
    private boolean intlBatch;     // «طلب دولي»: the papers go to his own number, one order after another
    private String intlStaff = "";

    @Override protected void onDestroy() {
        if (live == this) live = null;
        if (root != null) root.removeCallbacks(syncTask);
        if (LogSync.on(this)) syncLog();
        super.onDestroy();
    }

    /** ⏹ on the progress chip: the order stops where it is; no invoice, nothing sent. */
    static void cancelRun() {
        SallaWebActivity a = live;
        if (a == null) return;
        a.runOnUiThread(() -> {
            a.aborted = true;
            a.pending = null;
            a.trackJob = null;
            a.orderId = 0;
            a.invDone = true;
            a.labelArmedNo = null;
            a.run("window.__abort=1");
            a.note("⏹ أوقفت التنفيذ من الشريط");
            a.endRun();
            // 🗑 a delete job: its report anyway (the page answers when it stops; if it doesn't, in 4 s)
            if (a.prodTargets != null) a.root.postDelayed(() -> a.prodReport(null, -1, "⏹ أوقفته قبل ما يخلص"), 4000);
            if (a.cpTargets != null) a.root.postDelayed(() -> a.cpReport(null, -1, "⏹ أوقفته قبل ما يخلص"), 4000);
            if (a.rvNos != null) a.root.postDelayed(() -> a.rvEnd("⏹ أوقفته قبل ما يخلص"), 1500);
            if (a.cpNew != null && !a.cpNewDry) a.root.postDelayed(() -> { if (a.cpNewPressed && !a.cpNewVerifying && !a.cpNewTok.isEmpty()) a.cpNewDone(a.cpNewTok, "{\"pressed\":true}"); else if (!a.cpNewVerifying) a.cpNewEnd(null, false, "⏹ أوقفته قبل الحفظ — ما انضاف شي"); }, 4000);
            a.pendingCoupons = null;
        });
    }

    /** Is the page the orders list / an order (not the home page, products, …)? */
    private static boolean ordersPage(String u) {
        return u != null && u.matches("https://s\\.salla\\.sa/orders(/[0-9]+)?/?([?#].*)?");
    }

    /** A fresh orders page for the order, whatever page the in-app browser was left on. */
    private void freshOrders() {
        String u = web.getUrl();
        if (u != null && ordersPage(u) && web.getProgress() < 100) return; // already on its way
        web.loadUrl(HOME);
    }

    private void takeOrder(Intent i) {
        // 🧰 from the tools screen: the result opens laid out for WhatsApp when it's done
        boolean tl = i != null && i.getBooleanExtra("tools", false);
        if (i != null) i.removeExtra("tools");
        String ex = i == null ? null : i.getStringExtra("explore");
        if (ex != null) {
            // 🔭 from the Claude chat: a page of Salla's dashboard opened and read (nothing that changes the store is pressed)
            i.removeExtra("explore");
            String steps = i.getStringExtra("exploreSteps"); i.removeExtra("exploreSteps");
            exploreId = i.getStringExtra("exploreId"); i.removeExtra("exploreId");
            boolean edit = i.getBooleanExtra("exploreEdit", false) && License.owner(this); i.removeExtra("exploreEdit");
            toolsRun = false; orderId = 0; pending = null;
            explorePath = ex;
            pendingExplore = "SP.explore(" + (steps == null || steps.isEmpty() ? "[]" : steps) + (edit ? ",true)" : ")");
            startRun();
            newRunLog();
            note((edit ? "✏️ تعديل «" : "🔭 استكشاف «") + ex + "» — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            web.loadUrl("https://s.salla.sa/" + ex);
            root.removeCallbacks(exploreTimeout);
            root.postDelayed(exploreTimeout, 150_000L);
            return;
        }
        String pd = i == null ? null : i.getStringExtra("prodDelete");
        if (pd != null) {
            // 🗑 the products he chose on the delete screen (after a whole read), each one deleted by its own menu
            i.removeExtra("prodDelete");
            String st = i.getStringExtra("prodStore"); i.removeExtra("prodStore");
            boolean bg = i.getBooleanExtra("bg", false); i.removeExtra("bg");
            toolsRun = tl; orderId = 0; pending = null;
            newRunLog();
            org.json.JSONArray t;
            try { t = new org.json.JSONArray(pd); } catch (Exception e) { t = new org.json.JSONArray(); }
            String no = t.length() == 0 ? "ما فيه منتجات محددة" : st == null || !st.equals(Stores.active(this)) ? "المتجر المفتوح تغيّر — ما حذفت شي" : null;
            if (no != null) {
                note("⛔ حذف المنتجات: " + no);
                if (toolsRun) { toolsRun = false; ResultActivity.show(this, "🗑 حذف المنتجات", "⛔ " + no); }
                return;
            }
            prodTargets = t; prodOkIds.clear(); prodOut = null; prodVerifying = false; prodWhys.clear(); prodRetried = false;
            prodTok = String.valueOf(System.currentTimeMillis());
            startRun();
            note("🗑 حذف " + t.length() + " منتج — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (bg) goBack();
            startProducts("SP.prodDelete(" + t + "," + org.json.JSONObject.quote(prodTok) + ")");
            return;
        }
        if (i != null && i.getBooleanExtra("products", false)) {
            i.removeExtra("products");
            productsQuiet = i.getBooleanExtra("quiet", false); i.removeExtra("quiet");
            productsId = i.getStringExtra("remoteId"); i.removeExtra("remoteId");
            productsForDelete = "delete".equals(i.getStringExtra("prodPurpose")); i.removeExtra("prodPurpose");
            toolsRun = tl;
            orderId = 0; pending = null;
            prodTargets = null; prodVerifying = false;
            startRun();
            newRunLog();
            note("📦 يقرأ المنتجات — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            startProducts("SP.readProducts(5000)");
            return;
        }
        String cd = i == null ? null : i.getStringExtra("couponDelete");
        if (cd != null) {
            // 🗑 the coupons he chose on the coupons screen (after a whole read), each one deleted by its own menu
            i.removeExtra("couponDelete");
            String st = i.getStringExtra("couponStore"); i.removeExtra("couponStore");
            boolean bg = i.getBooleanExtra("bg", false); i.removeExtra("bg");
            toolsRun = tl; orderId = 0; pending = null;
            newRunLog();
            org.json.JSONArray t;
            try { t = new org.json.JSONArray(cd); } catch (Exception e) { t = new org.json.JSONArray(); }
            String no = t.length() == 0 ? "ما فيه كوبونات محددة" : st == null || !st.equals(Stores.active(this)) ? "المتجر المفتوح تغيّر — ما حذفت شي" : null;
            if (no != null) {
                note("⛔ حذف الكوبونات: " + no);
                toolsRun = false;
                ResultActivity.show(this, "🗑 حذف الكوبونات", "⛔ " + no);
                return;
            }
            cpTargets = t; cpOk.clear(); cpWhys.clear(); cpVerifying = false; cpRetried = false;
            couponsQuiet = false; couponsScreen = false;
            cpTok = String.valueOf(System.currentTimeMillis());
            startRun();
            note("🗑 حذف " + t.length() + " كوبون — 🏪 " + Stores.activeName(this));
            Coupons.old(this);     // from here the kept list is not Salla's any more: the read after the job makes a fresh one
            aborted = false; pageRetried = false;
            if (bg) goBack();
            startCoupons("SP.cpDelete(" + t + "," + org.json.JSONObject.quote(cpTok) + ")");
            return;
        }
        String cn = i == null ? null : i.getStringExtra("couponNew");
        if (cn != null) {
            // ➕ a new coupon, as he saw it in the summary (or, from the chat, a trial that is never saved)
            i.removeExtra("couponNew");
            String st = i.getStringExtra("couponStore"); i.removeExtra("couponStore");
            boolean dry = i.getBooleanExtra("dry", false); i.removeExtra("dry");
            cpNewRemote = i.getStringExtra("remoteId"); i.removeExtra("remoteId");
            boolean bg = i.getBooleanExtra("bg", false); i.removeExtra("bg");
            toolsRun = tl; orderId = 0; pending = null;
            newRunLog();
            org.json.JSONObject sp;
            try { sp = new org.json.JSONObject(cn); } catch (Exception e) { sp = new org.json.JSONObject(); }
            String no = sp.optString("c").isEmpty() ? "بيانات الكوبون ناقصة" : !dry && (st == null || !st.equals(Stores.active(this))) ? "المتجر المفتوح تغيّر — ما سويت شي" : null;
            if (no != null) {
                note("⛔ كوبون جديد: " + no);
                toolsRun = false;
                if (!dry) ResultActivity.show(this, "➕ كوبون جديد", "⛔ " + no);
                return;
            }
            cpTargets = null; cpVerifying = false; couponsQuiet = false; couponsScreen = false;
            cpNew = sp; cpNewDry = dry; cpNewPressed = false; cpNewVerifying = false; cpNewSaid = ""; cpNewCode = sp.optString("c");
            cpNewRefused = false; cpNewClear = false;
            // a list read whole a short while ago that has no such code: finding the code after the save then means it is the new one
            cpNewWasAbsent = Coupons.complete(this) && !Coupons.isOld(this) && System.currentTimeMillis() - Coupons.at(this) < 30 * 60_000L && Coupons.find(Coupons.all(this), cpNewCode) == null;
            cpNewTok = String.valueOf(System.currentTimeMillis());
            startRun();
            note((dry ? "🧪 تجربة نموذج كوبون (بدون حفظ)" : "➕ كوبون جديد " + Coupons.mask(cpNewCode)) + " — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (bg) goBack();
            // only what Salla's form takes goes to the page (never his customer's name, number or message)
            org.json.JSONObject js = new org.json.JSONObject();
            try { for (String k : new String[]{"c", "n", "t", "a", "exp", "lim", "per", "min", "max"}) js.put(k, sp.opt(k)); if (dry) js.put("n", "تجربة"); } catch (Exception ignored) {}
            startCoupons(COUPON_NEW, "SP.cpCreate(" + js + "," + org.json.JSONObject.quote(cpNewTok) + "," + dry + ")");
            return;
        }
        if (i != null && i.getBooleanExtra("coupons", false)) {
            // 🎁 the store's coupons read whole from Salla's coupons page (nothing touched)
            i.removeExtra("coupons");
            couponsQuiet = i.getBooleanExtra("quiet", false); i.removeExtra("quiet");
            couponsId = i.getStringExtra("remoteId"); i.removeExtra("remoteId");
            couponsScreen = i.getBooleanExtra("couponsScreen", false); i.removeExtra("couponsScreen");
            toolsRun = tl;
            orderId = 0; pending = null;
            cpTargets = null; cpVerifying = false; cpNew = null; cpNewVerifying = false;
            startRun();
            newRunLog();
            note("🎁 يقرأ الكوبونات — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            startCoupons("SP.readCoupons(5000)");
            return;
        }
        if (i != null && i.getBooleanExtra("couriers", false)) {
            i.removeExtra("couriers");
            toolsRun = tl;
            orderId = 0;
            pending = "SP.couriers()";
            startRun();
            newRunLog();
            note("🚚 يقرأ شركات الشحن — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            freshOrders();
            return;
        }
        String fk = i == null ? null : i.getStringExtra("follow");
        if (fk != null && !fk.isEmpty()) { startFollow(i, fk); return; }
        String mids = i == null ? null : i.getStringExtra("multiIds");
        if (mids != null && !mids.isEmpty()) {
            i.removeExtra("multiIds");
            multiLabel = i.getBooleanExtra("multiLabel", false); i.removeExtra("multiLabel");
            multi = true; mQueue.clear(); mAll.clear(); mRes.clear(); mCur = 0; mRetried = false; mChecked.clear();
            try { org.json.JSONArray a = new org.json.JSONArray(mids); for (int k = 0; k < a.length(); k++) { mQueue.add(a.getLong(k)); mAll.add(a.getLong(k)); } } catch (Exception ignored) {}
            note("🧾 عدة طلبات: " + mQueue.size());
            nextMulti();
            return;
        }
        String rnos = i == null ? null : i.getStringExtra("readNos");
        if (rnos != null && !rnos.isEmpty()) {
            i.removeExtra("readNos");
            String rc = i.getStringExtra("readCourier"); i.removeExtra("readCourier");
            orderId = 0;
            pending = "SP.readBatch(" + rnos + "," + org.json.JSONObject.quote(rc == null ? "ارامكس" : rc) + ")";
            startRun();
            newRunLog();
            note("📖 بيانات طلبات: " + rnos);
            aborted = false; pageRetried = false;
            freshOrders();
            return;
        }
        String tnos = i == null ? null : i.getStringExtra("trackNos");
        if (tnos != null && !tnos.isEmpty()) {
            i.removeExtra("trackNos");
            quietRun = i.getBooleanExtra("quiet", false); i.removeExtra("quiet");
            toolsRun = tl; trackNames.clear();
            orderId = 0;
            try { beginTrack(new org.json.JSONArray(tnos)); } catch (Exception e) { pending = "SP.trackBatch(" + tnos + ")"; }
            startRun();
            newRunLog();
            note("🔎 تتبع بوليصات: " + tnos + " — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            freshOrders();
            return;
        }
        String lst = i == null ? null : i.getStringExtra("listStatus");
        if (lst != null && !lst.isEmpty()) {
            // 📋 from the Claude chat: one status tab read whole (nothing touched)
            i.removeExtra("listStatus");
            toolsRun = tl;
            listThenTrack = i.getBooleanExtra("listThenTrack", false); i.removeExtra("listThenTrack");
            String page = i.getStringExtra("listPage"); i.removeExtra("listPage");
            int lim = i.getIntExtra("listLimit", 0); i.removeExtra("listLimit");
            boolean labels = i.getBooleanExtra("listLabels", false); i.removeExtra("listLabels");
            String st0 = i.getStringExtra("listStats"); i.removeExtra("listStats");
            statsSpec = st0;
            int maxAge = i.getIntExtra("listMaxAge", -1); i.removeExtra("listMaxAge");
            trackMinAge = i.getIntExtra("trackMinAge", -1); i.removeExtra("trackMinAge");
            if (maxAge >= 0 && lim <= 0) lim = 300;
            orderId = 0;
            String crName = page != null && page.startsWith("name:") ? page.substring(5) : "";
            if (!crName.isEmpty()) page = null; // picked by name in Salla's own filter
            pending = "SP.listStatus(" + org.json.JSONObject.quote(lst) + "," + lim + "," + labels + "," + org.json.JSONObject.quote(crName) + "," + maxAge + ")";
            startRun();
            newRunLog();
            note("📋 قائمة «" + lst + "»" + (lim > 0 ? " — " + lim : "") + (labels ? " (اللي لها بوليصة)" : "") + " — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            // a filtered orders page (e.g. orders?shipping_company_id[]=…), straight from its link
            listPageUsed = page;
            if (page != null && page.matches("orders\\?[\\w\\[\\]=&%.,-]+")) { note("🔎 " + page); web.loadUrl("https://s.salla.sa/" + page); }
            else freshOrders();
            return;
        }
        String dnos = i == null ? null : i.getStringExtra("deleteNos");
        if (dnos != null && !dnos.isEmpty()) {
            // 🗑 from the Claude chat (he said yes there): each order deleted, checked again after
            i.removeExtra("deleteNos");
            toolsRun = tl;
            orderId = 0;
            pending = "SP.deleteBatch(" + dnos + ")";
            startRun();
            newRunLog();
            note("🗑 حذف طلبات: " + dnos + " — 🏪 " + Stores.activeName(this));
            aborted = false; pageRetried = false;
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            freshOrders();
            return;
        }
        String cnos = i == null ? null : i.getStringExtra("cancelNos");
        if (cnos != null && !cnos.isEmpty()) {
            i.removeExtra("cancelNos");
            orderId = 0;
            pending = "SP.cancelBatch(" + cnos + ")";
            startRun();
            newRunLog();
            note("🚫 إلغاء بوليصات: " + cnos);
            aborted = false; pageRetried = false;
            freshOrders();
            return;
        }
        String lnos = i == null ? null : i.getStringExtra("labelsNos");
        if (lnos != null && !lnos.isEmpty()) {
            i.removeExtra("labelsNos");
            labelsBatch = true; batchFiles.clear();
            resetLabel(true);
            orderId = 0;
            pending = "SP.labelsBatch(" + lnos + ")";
            startRun();
            newRunLog();
            note("🖨️ بوليصات: " + lnos);
            aborted = false; pageRetried = false;
            freshOrders();
            return;
        }
        String inos = i == null ? null : i.getStringExtra("intlNos");
        if (inos != null && !inos.isEmpty()) {
            i.removeExtra("intlNos");
            String staff = Store.staffPhone(this);
            if (staff.isEmpty()) { NoticeActivity.show(this, "🌍 الطلبات الدولية", "اكتب «رقم الواتساب اللي توصله الأوراق» في ⚙️ إعدادات متجري أول."); return; }
            intlBatch = true; intlStaff = staff;
            boolean print = i.getBooleanExtra("intlPrint", false); i.removeExtra("intlPrint");
            String courier = i.getStringExtra("intlCourier"); i.removeExtra("intlCourier");
            String perNo = i.getStringExtra("intlCouriers"); i.removeExtra("intlCouriers");
            String cities = i.getStringExtra("intlCities"); i.removeExtra("intlCities");
            resetLabel(true);
            orderId = 0;
            String cfg;
            try { cfg = new org.json.JSONObject().put("product", Store.intlProduct(this)).put("types", Store.intlTypes(this)).put("postal", Store.intlPostal(this)).put("maxFee", Store.intlMaxFee(this)).put("print", print).put("courier", courier == null ? "" : courier)
                    .put("couriers", perNo == null || perNo.isEmpty() ? new org.json.JSONObject() : new org.json.JSONObject(perNo))
                    .put("cities", cities == null || cities.isEmpty() ? new org.json.JSONObject() : new org.json.JSONObject(cities)).toString(); }
            catch (Exception e) { cfg = "{}"; }
            pending = "SP.intlBatch(" + inos + "," + cfg + ")";
            i.removeExtra("bg"); startRun(); // he watches it: Salla's screen stays in front
            newRunLog();
            note("🌍 طلبات دولية: " + inos);
            aborted = false; pageRetried = false;
            freshOrders();
            return;
        }
        String rvj = i == null ? null : i.getStringExtra("reviewJob");
        if (rvj != null) {
            // 👀 the «بإنتظار المراجعة» orders he ticked: labels issued (and sent, or kept for printing), or printed with their invoices
            i.removeExtra("reviewJob");
            boolean bg = i.getBooleanExtra("bg", false); i.removeExtra("bg");
            try {
                org.json.JSONObject j = new org.json.JSONObject(rvj);
                org.json.JSONArray a = j.optJSONArray("nos");
                rvNos = new java.util.ArrayList<>();
                for (int k = 0; a != null && k < a.length(); k++) rvNos.add(a.optString(k));
                rvMode = j.optInt("mode");
            } catch (Exception e) { rvNos = null; }
            if (rvNos == null || rvNos.isEmpty()) { rvNos = null; return; }
            rvIdx = 0; rvFiles.clear(); rvInvs.clear(); rvOk.clear(); rvBad.clear(); rvRetry.clear(); rvTok++;
            orderId = 0; pending = null; multi = false; intlBatch = false; labelsBatch = false;
            newRunLog();
            startRun();
            note(RV_NAMES[rvMode] + " — " + rvNos.size() + " طلب: #" + String.join(" #", rvNos));
            aborted = false; pageRetried = false;
            if (bg) goBack();
            rvGo();
            return;
        }
        String lno = i == null ? null : i.getStringExtra("labelNo");
        if (lno != null && !lno.isEmpty()) {
            i.removeExtra("labelNo");
            resetLabel(true);
            orderId = 0;
            pending = "SP.labelOnly(" + org.json.JSONObject.quote(lno) + ")";
            if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
            newRunLog();
            note("📦 بوليصة لطلب سابق #" + lno);
            aborted = false; pageRetried = false;
            freshOrders();
            return;
        }
        long id = i == null ? 0 : i.getLongExtra("orderId", 0);
        if (id == 0) return;
        i.removeExtra("orderId");
        boolean withLabel = i.getBooleanExtra("label", false);
        i.removeExtra("label");
        if (i.getBooleanExtra("bg", false)) { i.removeExtra("bg"); goBack(); }
        Order oo = Order.get(this, id);
        if (withLabel && oo != null && !oo.paid() && !oo.cod()) { withLabel = false; Toast.makeText(this, "📦 الطلب غير مدفوع — ما تنصدر بوليصة قبل الدفع", Toast.LENGTH_LONG).show(); }
        boolean intlLabel = withLabel && oo != null && oo.intl(); // international: the label comes by the «طلب دولي» way after it
        if (intlLabel) withLabel = false;
        resetLabel(withLabel);
        Order o = Order.get(this, id);
        if (o == null) { note("⛔ ما لقيت الطلب"); return; }
        if (o.done && !o.sallaNo.isEmpty()) { note("⚠️ «" + o.title() + "» انعمل من قبل #" + o.sallaNo + " — ما أعيده"); return; }
        // a paid international order: once the customer has his messages, its label + papers (the «طلب دولي» way)
        chainCourier = intlLabel && o.paid() ? o.courierFor(this) : null;
        try {
            orderId = id;
            org.json.JSONObject oj = orderJson(this, o, o.paid() ? receiptB64(o) : "");
            if (withLabel) oj.put("label", true);
            pending = "SP.full(" + oj.toString() + ")";
            newRunLog();
            note("🚀 طلب من الواتساب: " + o.title() + (withLabel || intlLabel ? " + 📦 بوليصة" : ""));
            aborted = false; pageRetried = false;
            freshOrders(); // a fresh orders page first, whatever page he left it on
        } catch (Exception e) { note("⛔ " + e); }
    }

    private void maybeRunPending(String url) {
        if (pending == null || !ordersPage(url)) return;
        String call = pending;
        pending = null;
        lastCall = call;
        startRun();
        if (call.startsWith("SP.trackBatch(") && trackJob != null) trackLiveAt = System.currentTimeMillis() + 1500;
        web.postDelayed(() -> run(call), 1500);
    }

    /** Can the in-app browser make this order yet? null = yes, else why not. */
    static String unsupported(Order o) {
        if (!o.payKnown()) return "ما عرفت الطلب مدفوع ولا غير مدفوع — اكتب «مدفوع» أو «غير مدفوع» في الرسالة";
        return null;
    }

    /** The order as SP.full() takes it: products (matched in «منتجاتي», else the default product), amount, phone, address. */
    static org.json.JSONObject orderJson(Context c, Order o, String receipt) throws org.json.JSONException {
        org.json.JSONArray lines = new org.json.JSONArray();
        boolean bad = false;
        if (!o.items.isEmpty()) {
            for (Catalog.Match m : Catalog.matchAll(c, o.items)) {
                if (m.product == null) {
                    // not in «منتجاتي»: looked for in Salla by the name as written (stops there if Salla hasn't it)
                    float lt = Catalog.parse(m.item.price);
                    String up = lt >= 0 ? String.valueOf(Math.round(lt / Math.max(1, m.item.qty) * 100) / 100f).replaceAll("\\.0$", "") : "";
                    lines.put(new org.json.JSONObject().put("name", m.item.query).put("qty", m.item.qty).put("price", up));
                    continue;
                }
                String up = m.unitPrice();
                lines.put(new org.json.JSONObject().put("name", m.product.name).put("qty", m.item.qty).put("price", up == null ? "" : up));
            }
        }
        if (o.items.isEmpty() || bad || lines.length() == 0) {
            lines = new org.json.JSONArray();
            lines.put(new org.json.JSONObject().put("name", Store.product(c)).put("qty", 1).put("price", ""));
        }
        float amt = Catalog.parse(o.amount);
        org.json.JSONObject j = new org.json.JSONObject();
        j.put("lines", lines);
        j.put("amount", amt >= 0 ? (amt == Math.rint(amt) ? String.valueOf((int) amt) : String.valueOf(amt)) : "");
        j.put("phone", o.phone9());
        j.put("name", o.name == null ? "" : o.name.trim());
        j.put("code", o.needsShipping() && o.hasShort() ? o.shortAddr.trim().toUpperCase() : "");
        j.put("ship", "");
        j.put("receipt", o.paid() ? receipt : "");
        j.put("paid", o.paid());
        j.put("cod", o.cod());
        j.put("methods", Store.payValues(c));
        j.put("courier", o.courierFor(c)); // as Salla names it: the message's, else the store's default (never a guess)
        if (o.intl()) {
            j.put("intl", true).put("country", o.country).put("dial", o.dial).put("addr", o.district == null ? "" : o.district).put("city", o.city == null ? "" : o.city)
                    .put("postal", Store.intlPostal(c));
            j.put("phone", o.phone);
        }
        return j;
    }

    private View small(String text, View.OnClickListener l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        View b = button(this, text, PALE, INK, l);
        b.setLayoutParams(p);
        return b;
    }

    // 🧪 Tests only (the emulator's pictures): a folder that only adb can make in the app's own files holds stand-in pages for Salla's.
    // No phone has it; with it, nothing of Salla's is asked from the internet at all.
    private java.io.File testPages;
    private android.webkit.WebResourceResponse testPage(android.net.Uri u) {
        String host = u.getHost();
        if (host == null || !(host.endsWith("salla.sa") || host.endsWith("salla.dev"))) return null;
        String name = String.valueOf(u.getPath()).replaceAll("^/+|/+$", "").replace('/', '_');
        java.io.File f = new java.io.File(testPages, (name.isEmpty() ? "index" : name) + ".html");
        try { if (f.isFile()) return new android.webkit.WebResourceResponse("text/html", "utf-8", new java.io.FileInputStream(f)); } catch (Exception e) {}
        return new android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new java.util.HashMap<String, String>(), new java.io.ByteArrayInputStream(new byte[0]));
    }

    /** Logged in or not, from where Salla sent the page. */
    private void showStatus(String url, boolean done) {
        if (url == null) return;
        boolean login = url.contains("accounts.salla.sa") || url.contains("/login") || url.contains("/auth");
        if (login) status.setText("🔴 سجّل دخولك في سلة هنا (مرة وحدة، وتنحفظ)");
        else if (testPages != null) status.setText("🧪 صفحات تجربة — مو سلة");
        else if (url.contains("salla.sa")) status.setText(done ? "🟢 مسجّل في سلة" : "⏳ يفتح…");
        else status.setText(done ? "🌐 " + url : "⏳ يفتح…");
    }

    // 📤 by itself: each run's log goes to GitHub 25 s after its last line (the owner's phones only)
    private long runStamp; private boolean runHasPage; private String synced = "";
    private final Runnable syncTask = this::syncLog;
    private long lastSyncAt;
    private void syncLog() {
        lastSyncAt = System.currentTimeMillis();
        String t = lines.toString();
        if (t.trim().isEmpty() || (!runHasPage && t.equals(synced))) return;
        synced = t;
        String body = runHasPage ? NoticeActivity.readReport(this)
                : "مساعد الطلبات " + verName() + " — جهاز " + License.code(this) + " — " + Stores.activeName(this) + "\n\n===== السجل =====\n" + t;
        String first = t.split("\n")[0].replaceAll("^[^\\p{L}]+", "");
        int c1 = first.indexOf(':'); if (c1 >= 0 && c1 < first.length() - 1) first = first.substring(c1 + 1);
        boolean stop = runHasPage || t.contains("⛔ وقف") || (t.contains("⛔") && !t.contains("🏁"));
        LogSync.put(this, LogSync.path(this, runStamp, stop ? "وقف" : "تم", first), body);
    }

    /** a new run: what is left of the last one goes first */
    private void newRunLog() {
        if (root != null) root.removeCallbacks(syncTask);
        if (LogSync.on(this)) syncLog();
        lines.setLength(0);
    }

    private void note(String s) {
        lastSign = System.currentTimeMillis();
        if (lines.length() == 0) { runStamp = System.currentTimeMillis(); runHasPage = false; synced = ""; lastSyncAt = runStamp; }
        lines.append(s).append('\n');
        if (root != null && LogSync.on(this)) {
            root.removeCallbacks(syncTask);
            // a run that keeps talking still reaches the chat once a minute
            if (lastSyncAt > 0 && System.currentTimeMillis() - lastSyncAt > 60_000L) root.post(syncTask); else root.postDelayed(syncTask, 25000);
        }
        String all = lines.toString();
        int cut = Math.max(0, all.length() - 600);
        log.setText(all.substring(cut));
    }

    private void copy(String label, String text) {
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, "✅ نسخت " + label, Toast.LENGTH_SHORT).show();
    }

    /** JavaScript → app. */
    private class Bridge {
        @JavascriptInterface public void log(String s) { runOnUiThread(() -> note(s)); }
        @JavascriptInterface public void page(String s) { runOnUiThread(() -> {
            if (reportPage) { reportPage = false; NoticeActivity.writeReport(SallaWebActivity.this, "\n\n===== الصفحة =====\n" + s, true); runHasPage = true; note("📄 الصفحة انحفظت مع السجل"); }
            else { copy("شكل الصفحة", s); LogSync.put(SallaWebActivity.this, LogSync.path(SallaWebActivity.this, System.currentTimeMillis(), "صفحة", ""), s); }
        }); }
        @JavascriptInterface public void invoice(String no, String id, String info) { runOnUiThread(() -> { invInfo = info; markDone(no); makeInvoice(no, id); }); }
        /** The phone's clipboard text (Android lets the app read it only while it's on screen). */
        @JavascriptInterface public String clip() {
            java.util.concurrent.FutureTask<String> t = new java.util.concurrent.FutureTask<>(() -> {
                try {
                    ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData d = cb.getPrimaryClip();
                    return d != null && d.getItemCount() > 0 ? String.valueOf(d.getItemAt(0).coerceToText(SallaWebActivity.this)) : "";
                } catch (Exception e) { return ""; }
            });
            runOnUiThread(t);
            try { return t.get(2, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public void progress(int pct, String next) { lastSign = System.currentTimeMillis(); Bubble.progress(pct, next); }
        @JavascriptInterface public void fileUrl(String url) { runOnUiThread(() -> SallaWebActivity.this.fileUrl(url)); }
        @JavascriptInterface public void fileData(String b64, String mime) { runOnUiThread(() -> SallaWebActivity.this.fileData(b64, mime)); }
        @JavascriptInterface public void labelArm(String no) { runOnUiThread(() -> { if (labelsBatch) { if (!no.equals(lastLabelNo)) labelRetries = 0; labelDone = false; labelWanted = true; } labelArmedNo = no; lastLabelNo = no; labelArmedAt = System.currentTimeMillis(); note("📦 ينتظر ملف البوليصة…"); root.postDelayed(() -> { if (labelArmedNo != null && System.currentTimeMillis() - labelArmedAt >= 29000) fileFailed("ملف البوليصة ما وصل خلال 30 ثانية"); }, 30000); }); }
        @JavascriptInterface public void intlStart(String no, int i, int n) { runOnUiThread(() -> {
            resetLabel(true); note("🌍 " + i + "/" + n + " — #" + no);
            // a long list: the run (and the page above the other apps) kept alive, 5 minutes from each order
            root.removeCallbacks(endRunLater); root.removeCallbacks(unfloatLater);
            if (!running) startRun(); else root.postDelayed(endRunLater, 5 * 60_000L);
        }); }
        /** An order already changed but not finished: a WhatsApp line to the staff number, then the list goes on. */
        @JavascriptInterface public void intlWarn(String text) { runOnUiThread(() -> {
            note(text);
            boolean ok = Bubble.sendToStaff(intlStaff, text, null, () -> runOnUiThread(() -> backToSalla(() -> run("window.__warnDone=1"))));
            if (!ok) run("window.__warnDone=1");
        }); }
        /** One international order couldn't be done (its reason): told on WhatsApp, and the batch goes on. */
        @JavascriptInterface public void intlSkip(String no, String why) { runOnUiThread(() -> { note("⛔ #" + no + ": " + why); Report.stopped(SallaWebActivity.this, "دولي #" + no, why); }); }
        @JavascriptInterface public void recentFound(String no) { runOnUiThread(() -> recentChecked(no)); }
        @JavascriptInterface public void readEnd(String json, String err) { runOnUiThread(() -> readDone(json, err)); }
        @JavascriptInterface public void trackList(String tok, String json, String err) { runOnUiThread(() -> trackEnded(tok, json, err)); }
        @JavascriptInterface public void trackItem(String tok, String json) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> trackGot(tok, json)); }
        @JavascriptInterface public void trackStuck(String tok) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> { if (trackJob != null && trackTok.equals(tok)) healClose(); }); }
        @JavascriptInterface public void productsEnd(String json) { runOnUiThread(() -> productsDone(json)); }
        @JavascriptInterface public void prodDeleted(String tok, String id, String how) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> { if (prodTargets != null && prodTok.equals(tok)) prodOkIds.add(id); }); }
        @JavascriptInterface public void prodDeleteEnd(String tok, String json) { runOnUiThread(() -> prodDeleteDone(tok, json)); }
        @JavascriptInterface public void couponsEnd(String json) { runOnUiThread(() -> couponsDone(json)); }
        @JavascriptInterface public void couponDeleted(String tok, String code, String how) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> { if (cpTargets != null && cpTok.equals(tok)) cpOk.add(code); }); }
        @JavascriptInterface public void couponDeleteEnd(String tok, String json) { runOnUiThread(() -> cpDeleteDone(tok, json)); }
        @JavascriptInterface public void couponNewPressed(String tok, String code) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> { if (cpNew != null && cpNewTok.equals(tok)) { cpNewPressed = true; if (code != null && !code.isEmpty()) cpNewCode = code; Coupons.old(SallaWebActivity.this); } }); }
        @JavascriptInterface public void couponNewEnd(String tok, String json) { runOnUiThread(() -> cpNewDone(tok, json)); }
        @JavascriptInterface public void exploreEnd(String text) { runOnUiThread(() -> exploreDone(text)); }
        @JavascriptInterface public void healDone(String step, String sel, String result) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> healed(step, sel, result)); }
        @JavascriptInterface public void trackAt(String tok, String no) { lastSign = System.currentTimeMillis(); runOnUiThread(() -> trackOpening(tok, no)); }
        @JavascriptInterface public void cancelEnd(String json) { runOnUiThread(() -> cancelDone(json)); }
        @JavascriptInterface public void deleteEnd(String json) { runOnUiThread(() -> deleteDone(json)); }
        @JavascriptInterface public void listEnd(String json) { runOnUiThread(() -> listDone(json)); }
        @JavascriptInterface public void couriersEnd(String json) { runOnUiThread(() -> couriersDone(json)); }
        @JavascriptInterface public void labelsEnd(String ok, String none, String bad) { runOnUiThread(() -> labelsDone(ok, none, bad)); }
        @JavascriptInterface public void intlEnd(String summary) {
            runOnUiThread(() -> {
                note(summary);
                intlBatch = false;
                endRun();
                Bubble.progress(100, "الطلبات الدولية");
                Bubble.sendToStaff(intlStaff, summary, null, null);
            });
        }
        // 📋 المتابعة
        @JavascriptInterface public void followList(String kind, String json, String err) { runOnUiThread(() -> followListed(kind, json, err)); }
        @JavascriptInterface public void followSend(String kind, String info) { runOnUiThread(() -> sendFollow(kind, info)); }
        @JavascriptInterface public void followEnd(String kind, int ok, String bad) { runOnUiThread(() -> followDone(kind, ok, bad)); }
        @JavascriptInterface public void cartList(String json, String err) { runOnUiThread(() -> followListed(Follow.CARTS, json, err)); }
        @JavascriptInterface public void cartPhone(String name, String phone, String err) { runOnUiThread(() -> cartFound(name, phone, err)); }
        @JavascriptInterface public void rvSkip(String no, String why) { runOnUiThread(() -> { if (rvNos != null) { rvBad.add("#" + no + " — " + why); note("— #" + no + ": " + why); rvNext(); } }); }
        @JavascriptInterface public void rvNoLabel(String no) { runOnUiThread(() -> { if (rvNos != null) { labelWanted = false; rvNoLbl = true; } }); }
        @JavascriptInterface public void labelFailed(String why) { runOnUiThread(() -> SallaWebActivity.this.labelFailed(why)); }
        @JavascriptInterface public void stopped(String where) {
            if (aborted) return; // ⏹ pressed: the chip already says so
            if ("صفحة الطلبات".equals(where) && !pageRetried && lastCall != null) {
                // the orders page wasn't up: load it once more and run again
                runOnUiThread(() -> { pageRetried = true; pending = lastCall; note("🔄 صفحة الطلبات ما كانت جاهزة — أفتحها وأعيد"); web.loadUrl(HOME); });
                return;
            }
            if (multi) { runOnUiThread(() -> { endRun(); if (mCur != 0) mRes.put(mCur, "⛔ " + where); orderId = 0; mTok++; note("⛔ وقف: " + where + " — للطلب اللي بعده"); root.postDelayed(SallaWebActivity.this::nextMulti, 2500); }); return; }
            Bubble.progress(-1, where);
            runOnUiThread(() -> { endRun(); if (orderId != 0) {
                Voice.stopped(SallaWebActivity.this, orderId);
                Order so = Order.get(SallaWebActivity.this, orderId); Report.stopped(SallaWebActivity.this, so == null ? "" : so.title(), where); String hint = where != null && where.contains("ما لقيته في سلة") && Stores.count(SallaWebActivity.this) > 1
                        ? "\n\n🏪 أنت الحين على «" + Stores.activeName(SallaWebActivity.this) + "». لو الطلب لمتجر ثاني، بدّل المتجر من فوق في الرئيسية وانسخ الرسالة مرة ثانية." : "";
                NoticeActivity.writeReport(SallaWebActivity.this, "⛔ وقف عند «" + where + "» — نسخة " + verName() + "\n\n===== السجل =====\n" + lines, false);
                reportPage = true; run("SP.dump()"); // the page as it is now, saved beside the log for «📤 أرسل لكلود»
                NoticeActivity.show(SallaWebActivity.this, "⛔ الطلب وقف", "وقف عند «" + where + "» وما انعمل الطلب." + hint + "\n\nشوف السجل في سلة داخل التطبيق.", true); orderId = 0; } });
        }
    }

    private String verName() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "؟"; } }
    private boolean reportPage; // the next page dump goes to the report file (after a stop), not the clipboard

    /** The page's buttons, fields and ids (and whether they are on screen), for building the steps. */
    private void dumpPage() {
        note("📄 يقرأ الصفحة…");
        run("SP.dump()");
    }

    private String asset(String name) {
        try (java.io.InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) { note("⛔ " + e); return null; }
    }

    /** assets/salla.js (the helpers), then the call. */
    private String helpers;
    private void run(String call) {
        if (helpers == null) {
            try (java.io.InputStream in = getAssets().open("salla.js")) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                helpers = out.toString("UTF-8");
            } catch (Exception e) { note("⛔ " + e); return; }
        }
        web.evaluateJavascript(helpers + "\n;window.__learn=" + Brain.learnedJson(this) + ";" + call, null);
    }

    // ------------------------------------------------------------------ 📋 المتابعة

    static final String CARTS_URL = "https://s.salla.sa/marketing/carts";
    private String pendingCarts;   // SP.carts() / SP.cartPhone(...), waiting for the carts page
    private String followKind;

    /** From «📋 المتابعة»: read a list, send to a list of orders, or find one cart's customer. */
    private void startFollow(Intent i, String kind) {
        String nos = i.getStringExtra("followNos");
        int idx = i.getIntExtra("cartIdx", 0);
        String cname = i.getStringExtra("cartName");
        i.removeExtra("follow"); i.removeExtra("followNos"); i.removeExtra("cartIdx"); i.removeExtra("cartName");
        newRunLog();
        aborted = false; pageRetried = false; orderId = 0; pending = null;
        followKind = kind;
        if (Follow.CARTS.equals(kind)) Follow.clearList(this, kind); // a fresh read: the old list goes
        if (Follow.CARTS.equals(kind) || "cart".equals(kind)) {
            pendingCarts = Follow.CARTS.equals(kind) ? "SP.carts()" : "SP.cartPhone(" + idx + "," + org.json.JSONObject.quote(cname == null ? "" : cname) + ")";
            note(Follow.CARTS.equals(kind) ? "🛒 يقرأ السلات المتروكة" : "🛒 يدور جوال " + cname);
            web.loadUrl(CARTS_URL);
            return;
        }
        if (nos != null && !nos.isEmpty()) {
            note("📋 " + (Follow.PAY.equals(kind) ? "تذكير الدفع" : Follow.REVIEW.equals(kind) ? "رسالة المراجعة" : "أرقام التتبع") + ": " + nos);
            Bubble.halt = false;
            pending = "SP.followBatch(" + org.json.JSONObject.quote(kind) + "," + nos + ")";
        } else {
            if (!Follow.REVIEW_OPEN.equals(kind)) Follow.clearList(this, kind); // a fresh read: the old list goes
            note("📋 يقرأ «" + Follow.status(kind) + "»");
            int days = Follow.REVIEW_OPEN.equals(kind) ? 0 : Follow.days(this, kind);
            pending = "SP.followList(" + org.json.JSONObject.quote(kind) + "," + org.json.JSONObject.quote(Follow.status(kind)) + "," + days + ")";
        }
        web.loadUrl(HOME); // a fresh orders list (no filter left from before)
    }

    private void maybeRunCarts(String url) {
        if (pendingCarts == null || url == null || !url.contains("/marketing/carts")) return;
        String call = pendingCarts;
        pendingCarts = null;
        web.postDelayed(() -> run(call), 1500);
    }

    /** A list read: kept, and «📋 المتابعة» back in front («افتحها في سلة» stays here: he wanted to see them in Salla). */
    private void followListed(String kind, String json, String err) {
        endRun();
        boolean stay = Follow.REVIEW_OPEN.equals(kind);
        if (stay) {
            // only the count: the rows read before are kept
            try { org.json.JSONObject old = Follow.list(this, Follow.REVIEW); if (json != null && !json.isEmpty()) { old.put("count", new org.json.JSONObject(json).optInt("count", -1)); Follow.saveList(this, Follow.REVIEW, old.toString(), err); } }
            catch (Exception ignored) {}
        } else Follow.saveList(this, kind, json, err);
        note(err == null || err.isEmpty() ? "✅ قريت القائمة" : "⛔ " + err);
        if (stay) return;
        startActivity(new Intent(this, FollowActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /** One order's customer, link or tracking number → its WhatsApp message (the bubble presses send) → the next. */
    private void sendFollow(String kind, String infoJson) {
        try {
            org.json.JSONObject j = new org.json.JSONObject(infoJson);
            String text = Follow.message(this, kind, j);
            String no = j.optString("no");
            if (Follow.sentToday(this) >= Follow.cap(this)) {
                note("🔢 وصلت حد اليوم (" + Follow.cap(this) + " رسالة) — الباقي بكرة");
                run("window.__fWhy='وصلت حد اليوم';window.__fDone=3");
                return;
            }
            root.removeCallbacks(endRunLater);
            root.postDelayed(endRunLater, 5 * 60_000L);
            note("📤 #" + no + " → " + j.optString("phone") + (Follow.PAY.equals(kind) && j.optString("link").isEmpty() ? " (بدون رابط الدفع)" : ""));
            boolean ok = Bubble.sendToStaff(j.optString("phone"), text, null, () -> runOnUiThread(() -> {
                org.json.JSONArray all = j.optJSONArray("nos");
                if (all == null || all.length() == 0) Follow.markSent(this, kind, no);
                else for (int k = 0; k < all.length(); k++) Follow.markSent(this, kind, all.optString(k));
                Follow.countSent(this);
                toFront(() -> run("window.__fDone=1"));
            }));
            if (!ok) run("window.__fWhy='خدمة الفقاعة مطفية';window.__fDone=2");
        } catch (Exception e) {
            run("window.__fWhy=" + org.json.JSONObject.quote(String.valueOf(e)) + ";window.__fDone=2");
        }
    }

    private void followDone(String kind, int ok, String bad) {
        endRun();
        Bubble.progress(100, "المتابعة");
        String title = Follow.PAY.equals(kind) ? "🔔 تذكير الدفع" : Follow.REVIEW.equals(kind) ? "👀 رسالة المراجعة" : "📦 أرقام التتبع";
        String msg = "✅ انرسل: " + ok + (bad == null || bad.isEmpty() ? "" : "\n\n⛔ ما انرسل:\n" + bad);
        note(title + " — " + msg.replace("\n", " "));
        NoticeActivity.show(this, title, msg);
    }

    /** A cart's customer: WhatsApp opens on their chat with the message written; without a phone, the cart stays open here. */
    private void cartFound(String name, String phone, String err) {
        if (phone == null || phone.isEmpty()) {
            note("🛒 " + (err == null ? "" : err));
            NoticeActivity.show(this, "🛒 " + name, "ما بان جوال العميل في صفحة السلة.\nالسلة مفتوحة قدامك في سلة — تقدر تشوفها وتتواصل منها.");
            return;
        }
        org.json.JSONObject j = new org.json.JSONObject();
        try { j.put("name", name).put("amount", Follow.p(this).getString("cartAmount", "")); } catch (Exception ignored) {}
        if (Follow.openChat(this, phone, Follow.message(this, Follow.CARTS, j))) { askCart = name; askCartAt = System.currentTimeMillis(); }
        else NoticeActivity.show(this, "🛒 " + name, "ما قدرت أفتح الواتساب. الجوال: " + phone);
    }

    private String askCart;
    private long askCartAt;

    /** Back from WhatsApp after a cart's chat: did he send it? Only a «yes» marks it sent. */
    private void askCartSent() {
        if (askCart == null || System.currentTimeMillis() - askCartAt < 1500) return;
        final String name = askCart;
        askCart = null;
        new android.app.AlertDialog.Builder(this)
                .setTitle("🛒 " + name)
                .setMessage("أرسلت له الرسالة؟")
                .setPositiveButton("✅ أرسلت", (d, w) -> { Follow.markSent(this, Follow.CARTS, name); backToFollow(); })
                .setNegativeButton("❌ لا", (d, w) -> backToFollow())
                .setCancelable(false)
                .show();
    }

    private void backToFollow() {
        startActivity(new Intent(this, FollowActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /** After WhatsApp: Salla's screen back in front, then «then». */
    private void toFront(Runnable then) {
        try {
            startActivity(new Intent(this, SallaWebActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK));
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) am.moveTaskToFront(getTaskId(), 0);
        } catch (Exception e) { note("↩️ ما قدرت أرجع لشاشة سلة: " + e); }
        root.postDelayed(then, 1500);
    }

    /** Which of «منتجاتي» to try with (remembered). */
    private void pickProduct() {
        java.util.List<Catalog.Product> all = Catalog.all(this);
        if (all.isEmpty()) { Toast.makeText(this, "اسحب منتجاتك من سلة أول («📦 منتجاتي»)", Toast.LENGTH_LONG).show(); return; }
        String last = getSharedPreferences("web", MODE_PRIVATE).getString("testProduct", "");
        String[] names = new String[all.size()];
        int sel = -1;
        for (int i = 0; i < names.length; i++) { names[i] = all.get(i).name; if (names[i].equals(last)) sel = i; }
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 جرّب بأي منتج؟")
                .setSingleChoiceItems(names, sel, (d, i) -> {
                    d.dismiss();
                    getSharedPreferences("web", MODE_PRIVATE).edit().putString("testProduct", names[i]).apply();
                    testNewOrder(names[i]);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** Test 3 on the open draft: paid in full, bank transfer, the first account, a receipt picture, save. */
    private void testPayment() {
        newRunLog();
        note("🧪 الدفع: مدفوع كاملًا + تحويل بنكي + الحساب الأول + إيصال");
        run("SP.payment(" + org.json.JSONObject.quote(receiptB64()) + ")");
    }

    /** 🚀 One press, start to end: a new order from the fields below, created, its invoice sent on WhatsApp. */
    private void fullOrder() {
        android.content.SharedPreferences sp = getSharedPreferences("web", MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        android.widget.EditText p1 = field(box, "المنتج الأول (×2)", sp.getString("testProduct", ""), false);
        android.widget.EditText p2 = field(box, "المنتج الثاني", sp.getString("test2", ""), false);
        android.widget.EditText pr = field(box, "سعر المنتج الثاني", "22", true);
        android.widget.EditText ph = field(box, "رقم العميل", sp.getString("testPhone", "599776340"), true);
        android.widget.EditText cd = field(box, "الرمز المختصر (فاضي = لا يتطلب شحن)", sp.getString("testCode", "MERA6363"), false);
        android.widget.EditText sh = field(box, "سعر الشحن", sp.getString("testShip", "27"), true);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new android.app.AlertDialog.Builder(this)
                .setTitle("🚀 طلب كامل — ينشئ طلب حقيقي ويرسل للعميل")
                .setView(sv)
                .setPositiveButton("ابدأ", (d, w) -> {
                    String a = p1.getText().toString().trim(), b = p2.getText().toString().trim();
                    if (a.isEmpty() || b.isEmpty()) { Toast.makeText(this, "اكتب المنتجين", Toast.LENGTH_LONG).show(); return; }
                    sp.edit().putString("testProduct", a).putString("test2", b).putString("testPhone", ph.getText().toString().trim())
                            .putString("testCode", cd.getText().toString().trim()).putString("testShip", sh.getText().toString().trim()).apply();
                    try {
                        org.json.JSONObject o = new org.json.JSONObject();
                        org.json.JSONArray ls = new org.json.JSONArray();
                        ls.put(new org.json.JSONObject().put("name", a).put("qty", 2).put("price", ""));
                        ls.put(new org.json.JSONObject().put("name", b).put("qty", 1).put("price", pr.getText().toString().trim()));
                        o.put("lines", ls); o.put("amount", "");
                        o.put("phone", ph.getText().toString().trim());
                        o.put("code", cd.getText().toString().trim()); o.put("ship", sh.getText().toString().trim());
                        o.put("receipt", receiptB64());
                        newRunLog();
                        note("🚀 طلب كامل");
                        run("SP.full(" + o.toString() + ")");
                    } catch (Exception e) { note("⛔ " + e); }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private android.widget.EditText field(LinearLayout box, String hint, String value, boolean number) {
        TextView l = new TextView(this);
        l.setText(hint);
        l.setTextSize(12);
        l.setTextColor(MUTED);
        box.addView(l);
        android.widget.EditText e = new android.widget.EditText(this);
        e.setText(value);
        if (number) e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(e);
        return e;
    }

    /** Test 6: create the open draft as an order (a real one — asks first), then its invoice as a PDF. */
    private void testCreate() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 إنشاء الطلب + الفاتورة")
                .setMessage("بينشئ طلب حقيقي من المسودة المفتوحة، ويطلع فاتورته PDF.\nلو الطلب منشأ من قبل: يطلع الفاتورة بس.")
                .setPositiveButton("جرّب", (d, w) -> {
                    newRunLog();
                    note("🧪 إنشاء + فاتورة");
                    run("SP.create()");
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** The copied order now has its Salla number (so the same message isn't added twice). */
    private void markDone(String no) {
        if (multi && orderId != 0 && orderId == mCur) mRes.put(mCur, "#" + no);
        if (orderId == 0) return;
        Order o = Order.get(this, orderId);
        orderId = 0;
        if (o == null) return;
        Report.created(this, o, no);
        o.sallaNo = no;
        o.done = true;
        o.save(this);
        Voice.made(this, o.id, no);
    }

    private WebView invWeb;
    private String invInfo;
    private String chainCourier; // a new international order (paid): after the customer's messages → «طلب دولي» on it

    /** The new international order's number → its label, English invoice and «جهّزوا» to his number. */
    private Runnable intlChain(String no) {
        final String c = chainCourier;
        chainCourier = null;
        if (c == null || no == null || no.isEmpty()) return null;
        return () -> runOnUiThread(() -> {
            note("🌍 يكمل الطلب الدولي #" + no + " — بوليصة " + c + " والأوراق لرقمك");
            Intent in = new Intent().putExtra("intlNos", new org.json.JSONArray(java.util.Collections.singletonList(no)).toString()).putExtra("intlCourier", c);
            root.postDelayed(() -> takeOrder(in), 3000);
        });
    }
    private String invStage;
    private boolean invDone;
    private int invSeq;

    /** Opens the order's invoice page in a hidden browser (same login) and prints it straight to a PDF. */
    private void makeInvoice(String no, String id) {
        if (aborted) return;
        if (!intlBatch) Bubble.progress(92, "الفاتورة والإرسال");
        final long t0 = System.currentTimeMillis();
        if (invWeb != null) { root.removeView(invWeb); invWeb.destroy(); }
        invDone = false;
        stage("يفتح الفاتورة في الخلفية…", t0);
        invWeb = new WebView(this);
        Stores.attach(this, invWeb);
        invWeb.getSettings().setJavaScriptEnabled(true);
        invWeb.getSettings().setDomStorageEnabled(true);
        Stores.cookies(SallaWebActivity.this).setAcceptThirdPartyCookies(invWeb, true);
        root.addView(invWeb, new LinearLayout.LayoutParams(1, 1)); // on screen as one dot: some phones only print a shown page
        final boolean[] loaded = {false};
        invWeb.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                if (loaded[0]) return;
                loaded[0] = true;
                if (url.contains("accounts.salla.sa") || url.contains("/login")) { invDone = true; note("⛔ الفاتورة طلبت تسجيل دخول"); return; }
                stage("الصفحة فتحت", t0);
                // the amount as the invoice states it («المبلغ: 87 SAR»), if the order page didn't give it
                v.postDelayed(() -> v.evaluateJavascript("document.body.innerText", txt -> {
                    try {
                        String t = new org.json.JSONArray("[" + txt + "]").getString(0);
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("المبلغ[^0-9]{0,8}([0-9][0-9.,]*)").matcher(t);
                        org.json.JSONObject j = new org.json.JSONObject(invInfo == null ? "{}" : invInfo);
                        if (m.find() && j.optString("total").isEmpty()) { j.put("total", m.group(1)); invInfo = j.toString(); note("المبلغ من الفاتورة: " + m.group(1)); }
                    } catch (Exception ignored) {}
                    if (!intlBatch) { writeInvoice(v, no, t0); return; }
                    // international: the invoice in English, then printed
                    String js = asset("invoice_en.js");
                    if (js == null) { writeInvoice(v, no, t0); return; }
                    stage("يترجم الفاتورة للإنجليزي", t0);
                    v.evaluateJavascript("window.__storeEn=" + org.json.JSONObject.quote(Store.storeEn(SallaWebActivity.this)) + ";window.__storeAddrEn=" + org.json.JSONObject.quote(Store.storeAddrEn(SallaWebActivity.this)) + ";" + js, res -> {
                        try {
                            org.json.JSONObject r = new org.json.JSONObject(new org.json.JSONArray("[" + res + "]").getString(0));
                            org.json.JSONArray left = r.optJSONArray("left");
                            if (left != null && left.length() > 0) {
                                StringBuilder b = new StringBuilder();
                                for (int k = 0; k < left.length(); k++) b.append(k > 0 ? " | " : "").append(left.optString(k));
                                note("🌐 باقي بالعربي في الفاتورة: " + b);
                            } else note("🌐 الفاتورة كلها إنجليزي");
                        } catch (Exception e) { note("🌐 ترجمت الفاتورة"); }
                        v.postDelayed(() -> writeInvoice(v, no, t0), 700);
                    });
                }), 1500);
            }
        });
        invWeb.loadUrl("https://s.salla.sa/orders/print-invoices?lng=" + (intlBatch ? "en" : "ar") + "&order_id=" + id);
        final int mine = ++invSeq;
        final WebView myWeb = invWeb;
        root.postDelayed(() -> {
            // this invoice's own timer only (a later order's invoice is left alone)
            if (invDone || mine != invSeq || myWeb != invWeb) return;
            note("⛔ علّق 25 ثانية عند: " + invStage + " — يجرب الطريقة الثانية");
            String js = intlBatch ? asset("invoice_en.js") : null;
            if (js == null) { drawInvoice(myWeb, no, t0); return; }
            myWeb.evaluateJavascript("window.__storeEn=" + org.json.JSONObject.quote(Store.storeEn(SallaWebActivity.this)) + ";window.__storeAddrEn=" + org.json.JSONObject.quote(Store.storeAddrEn(SallaWebActivity.this)) + ";" + js,
                    r -> myWeb.postDelayed(() -> { if (mine == invSeq) drawInvoice(myWeb, no, t0); }, 700));
        }, 25000);
    }

    private void stage(String s, long t0) {
        invStage = s;
        note(String.format(java.util.Locale.ROOT, "%.1f", (System.currentTimeMillis() - t0) / 1000.0) + "s " + s);
    }

    private void writeInvoice(WebView v, String no, long t0) {
        if (invDone) return;
        java.io.File out = new java.io.File(Waybill.dir(this), "inv-" + no + ".pdf");
        android.print.PrintAttributes a = new android.print.PrintAttributes.Builder()
                .setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4)
                .setResolution(new android.print.PrintAttributes.Resolution("pdf", "pdf", 600, 600))
                .setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS)
                .build();
        try {
            android.print.PdfPrint.write(v.createPrintDocumentAdapter("inv-" + no), a, out, new android.print.PdfPrint.Done() {
                @Override public void stage(String s) { runOnUiThread(() -> SallaWebActivity.this.stage(s, t0)); }
                @Override public void ok(java.io.File f) { runOnUiThread(() -> { if (!invDone) invoiceReady(f, t0, ""); }); }
                @Override public void fail(String why) {
                    runOnUiThread(() -> { note("⛔ الطباعة فشلت: " + why + " — يجرب الطريقة الثانية"); drawInvoice(v, no, t0); });
                }
            });
        } catch (Throwable e) {
            note("⛔ الطباعة فشلت: " + e + " — يجرب الطريقة الثانية");
            drawInvoice(v, no, t0);
        }
    }

    /** Way 2: lay the page out at A4 width and draw it, page by page, into a PDF. */
    private void drawInvoice(WebView v, String no, long t0) {
        if (invDone || v == null) return;
        invDone = true;
        stage("يرسم الفاتورة", t0);
        try {
            int w = 1240;
            float dens = getResources().getDisplayMetrics().density;
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int h = Math.max(v.getMeasuredHeight(), (int) (v.getContentHeight() * dens));
            if (h <= 0) h = w * 297 / 210;
            v.layout(0, 0, w, h);
            int pageH = w * 297 / 210;
            android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
            int pages = Math.max(1, (h + pageH - 1) / pageH);
            for (int i = 0; i < pages; i++) {
                android.graphics.pdf.PdfDocument.Page pg = doc.startPage(new android.graphics.pdf.PdfDocument.PageInfo.Builder(w, pageH, i + 1).create());
                android.graphics.Canvas c = pg.getCanvas();
                c.drawColor(0xFFFFFFFF);
                c.translate(0, -i * pageH);
                v.draw(c);
                doc.finishPage(pg);
            }
            java.io.File out = new java.io.File(Waybill.dir(this), "inv-" + no + ".pdf");
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) { doc.writeTo(fo); }
            doc.close();
            invoiceReady(out, t0, " (رسم، " + pages + " صفحة)");
        } catch (Throwable e) { note("⛔ الرسم فشل: " + e); }
    }

    private void invoiceReady(java.io.File f, long t0, String how) {
        invDone = true;
        note("✅ الفاتورة PDF جاهزة" + how + " (" + (f.length() / 1024) + " ك.ب) — " + String.format(java.util.Locale.ROOT, "%.1f", (System.currentTimeMillis() - t0) / 1000.0) + " ثانية");
        if (labelWanted && !labelDone) {
            heldInvoice = f;
            note("⏳ الفاتورة تنتظر البوليصة عشان يرسلهم مع بعض…");
            final java.io.File held = f;
            root.postDelayed(() -> { if (heldInvoice == held && !labelDone) labelFailed("البوليصة تأخرت أكثر من 90 ثانية"); }, 90000);
            return;
        }
        sendInvoice(f);
    }

    // ------------------------------------------------------------------ the shipping label (بوليصة)

    private boolean labelWanted, labelDone;
    private java.io.File labelFile, heldInvoice;
    private String labelArmedNo;
    private long labelArmedAt;

    private String lastLabelNo;
    private int labelRetries;

    private void resetLabel(boolean wanted) {
        labelWanted = wanted; labelDone = false; labelFile = null; heldInvoice = null; labelArmedNo = null; labelRetries = 0;
    }

    /** The label was issued but its file didn't come: print once more before giving up. */
    private void fileFailed(String why) {
        if (labelWanted && !labelDone && labelRetries == 0 && lastLabelNo != null) {
            labelRetries++;
            labelArmedNo = null;
            note("⚠️ " + why + " — يضغط الطباعة مرة ثانية بعد 3 ثواني");
            final String no = lastLabelNo;
            root.postDelayed(() -> run("SP.reprint(" + org.json.JSONObject.quote(no) + ")"), 3000);
            return;
        }
        labelFailed(why);
    }

    private void labelFailed(String why) {
        if (labelsBatch) { labelArmedNo = null; labelDone = true; note("⛔ " + why); run("window.__lblWhy=" + org.json.JSONObject.quote(why) + ";window.__lblDone=2"); return; }
        if (labelDone && labelFile != null) return;
        labelArmedNo = null;
        if (rvNos != null) {
            labelDone = true; labelWanted = false;
            String no = rvIdx > 0 ? rvNos.get(rvIdx - 1) : "?";
            note("⛔ #" + no + ": " + why);
            java.io.File held = heldInvoice; heldInvoice = null;
            // the order didn't open (or wasn't found): once more at the end, on a fresh page — nothing was done to it yet
            if (held == null && (why.contains("ما فتحت") || why.contains("ما لقيت الطلب") || why.contains("خانة البحث")) && rvRetry.add(no)) {
                note("🔁 #" + no + " — أرجع له في الأخير");
                rvNos.add(no);
                rvNext();
                return;
            }
            if (held != null && rvMode == RV_PRINT_INV) { rvInvs.add(held); rvBad.add("#" + no + " — الفاتورة بس: " + why); rvNext(); return; }
            if (held != null && rvMode == RV_SEND) { rvBad.add("#" + no + " — البوليصة ما انعملت: " + why + " (الفاتورة انرسلت)"); labelFile = null; rvInvoice(held); return; }
            rvBad.add("#" + no + " — " + why);
            rvNext();
            return;
        }
        if (intlBatch) {
            // one order of the batch: its reason is in the summary; the next one goes on
            labelDone = true; heldInvoice = null;
            note("⛔ البوليصة: " + why);
            run("window.__intlWhy=" + org.json.JSONObject.quote(why) + ";window.__intlDone=2");
            return;
        }
        if (!labelWanted) { note("⛔ " + why); endRun(); Bubble.progress(-1, "البوليصة"); return; }
        labelDone = true;
        note("⛔ البوليصة: " + why);
        NoticeActivity.show(this, "📦 البوليصة ما انعملت", why + "\n\nالطلب نفسه سليم" + (heldInvoice != null ? "، والفاتورة بترسل للعميل بدون البوليصة." : "."));
        if (heldInvoice != null) { java.io.File f = heldInvoice; heldInvoice = null; sendInvoice(f); }
    }

    // ---- 👀 «بإنتظار المراجعة» (17.84): the ticked orders one after another
    static final int RV_SEND = 0, RV_ISSUE = 1, RV_PRINT = 2, RV_PRINT_INV = 3;
    static final String[] RV_NAMES = {"🏷 بوليصات + إرسال للعميل", "🏷 إصدار بوليصات (بدون إرسال)", "🖨️ طباعة البوليصات", "🖨️ الفواتير + البوليصات"};
    private java.util.List<String> rvNos;
    private int rvIdx, rvMode, rvTok;
    private boolean rvNoLbl;
    private final java.util.List<java.io.File> rvFiles = new java.util.ArrayList<>(), rvInvs = new java.util.ArrayList<>();
    private final java.util.List<String> rvOk = new java.util.ArrayList<>(), rvBad = new java.util.ArrayList<>();
    private final java.util.Set<String> rvRetry = new java.util.HashSet<>();

    private void rvGo() {
        if (rvNos == null) return;
        if (aborted) { rvEnd("⏹ أوقفته قبل ما يخلص"); return; }
        if (rvIdx >= rvNos.size()) { rvEnd(""); return; }
        String no = rvNos.get(rvIdx++);
        resetLabel(true); rvNoLbl = false; invInfo = null; invDone = false;
        orderId = 0;
        boolean print = rvMode == RV_PRINT || rvMode == RV_PRINT_INV, inv = rvMode == RV_SEND || rvMode == RV_PRINT_INV;
        try { Bubble.progress(Math.round((rvIdx - 1) * 100f / rvNos.size()), "#" + no + " (" + rvIdx + "/" + rvNos.size() + ")"); } catch (Exception ignored) {}
        note("— " + rvIdx + " من " + rvNos.size() + ": #" + no);
        pending = "SP.labelOnly(" + org.json.JSONObject.quote(no) + ",{noIssue:" + print + ",inv:" + inv + "})";
        lastSign = System.currentTimeMillis();
        web.loadUrl(HOME);
    }

    private void rvNext() {
        if (rvNos == null) return;
        final int tok = ++rvTok;
        root.postDelayed(() -> { if (rvNos != null && tok == rvTok) rvGo(); }, 1500);
    }

    /** The order's invoice is ready (its label with it, unless it has none). */
    private void rvInvoice(java.io.File f) {
        java.io.File label = labelFile;
        labelFile = null; labelWanted = false;
        String name = "", phone = "", total = "", no = rvIdx > 0 ? rvNos.get(rvIdx - 1) : "", link = "";
        boolean paid = true, cod = false;
        try {
            org.json.JSONObject j = new org.json.JSONObject(invInfo == null ? "{}" : invInfo);
            name = j.optString("name"); phone = j.optString("phone").replaceAll("\\D", ""); total = j.optString("total"); if (!j.optString("no").isEmpty()) no = j.optString("no");
            paid = j.optBoolean("paid", true); link = j.optString("link"); cod = j.optBoolean("cod");
        } catch (Exception ignored) {}
        if (rvMode == RV_PRINT_INV) {
            rvInvs.add(f);                       // the invoices in one file, the labels in another (two printers' worth)
            if (label != null) rvFiles.add(label);
            if (label != null) rvOk.add("#" + no); else if (!rvNoLbl) rvBad.add("#" + no + " — الفاتورة بس");
            else rvBad.add("#" + no + " — الفاتورة بس (البوليصة ما هي صادرة)");
            note("✅ #" + no + " — الفاتورة" + (label != null ? " + البوليصة" : ""));
            rvNext();
            return;
        }
        // RV_SEND: as a new order's — his settings decide what goes; the next order once it is sent
        if (label != null) { Report.label(this, no); rvOk.add("#" + no + (name.isEmpty() ? "" : " " + name)); }
        final int tok = rvTok;
        if (!Bubble.sendsAnything(this) && (label == null || !Bubble.sendsLabel(this))) { note("📨 #" + no + " الإرسال للعميل مطفي في إعداداتك"); rvNext(); return; }
        Runnable next = () -> runOnUiThread(() -> { if (rvNos != null && tok == rvTok) rvNext(); });
        if (phone.length() < 8 || total.isEmpty() || !Bubble.sendOrderToCustomer(name, phone, no, total, paid, f, label, link, cod, next)) {
            rvBad.add("#" + no + " — ما انرسل للعميل" + (phone.length() < 8 ? " (ما لقيت جواله)" : ""));
            note("⚠️ #" + no + " ما انرسل للعميل — للطلب اللي بعده");
            rvNext();
            return;
        }
        note("📤 #" + no + " يرسل للعميل +" + phone + (label != null && Bubble.sendsLabel(this) ? " (مع البوليصة)" : ""));
    }

    private void rvEnd(String why) {
        if (rvNos == null) return;
        int n = new java.util.LinkedHashSet<>(rvNos).size(), mode = rvMode;
        rvNos = null; rvTok++; pending = null;
        resetLabel(false);
        endRun();
        StringBuilder t = new StringBuilder(RV_NAMES[mode]).append(" — ").append(Stores.activeName(this)).append('\n');
        if (!why.isEmpty()) t.append(why).append('\n');
        t.append("\n✅ ").append(rvOk.size()).append(" من ").append(n);
        for (String x : rvOk) t.append("\n• ").append(x);
        if (!rvBad.isEmpty()) { t.append("\n\n⚠️ ").append(rvBad.size()); for (String x : rvBad) t.append("\n• ").append(x); }
        final String sum = t.toString();
        note(sum.replace('\n', ' '));
        Bubble.progress(rvBad.isEmpty() && why.isEmpty() ? 100 : -1, RV_NAMES[mode]);
        final java.util.List<java.io.File> fs = new java.util.ArrayList<>(rvFiles), is = new java.util.ArrayList<>(rvInvs);
        rvFiles.clear(); rvInvs.clear();
        if (fs.isEmpty() && is.isEmpty()) { ResultActivity.show(this, RV_NAMES[mode], sum); return; }
        String stamp = new java.text.SimpleDateFormat("MM-dd-HHmm", java.util.Locale.US).format(new java.util.Date());
        final java.io.File outL = new java.io.File(Waybill.dir(this), "labels-" + stamp + ".pdf"), outI = new java.io.File(Waybill.dir(this), "invoices-" + stamp + ".pdf");
        note("📄 يجمع " + (is.isEmpty() ? "" : is.size() + " فاتورة في ملف، و") + fs.size() + " بوليصة في ملف…");
        new Thread(() -> {
            String err = null;
            try { if (!is.isEmpty()) mergePdfs(is, outI); if (!fs.isEmpty()) mergePdfs(fs, outL); } catch (Throwable e) { err = String.valueOf(e.getMessage()); }
            final String e2 = err;
            runOnUiThread(() -> {
                if (e2 != null) { ResultActivity.show(this, RV_NAMES[mode], sum + "\n\n⛔ ما قدرت أجمعها في ملف: " + e2); return; }
                // two files, each for its own printing: the invoices, then the labels
                java.util.List<java.io.File> outs = new java.util.ArrayList<>();
                if (!is.isEmpty()) outs.add(outI);
                if (!fs.isEmpty()) outs.add(outL);
                note("✅ " + (outs.size() == 2 ? "الملفين جاهزين" : "الملف جاهز"));
                String staff = Store.staffPhone(this);
                boolean sent = !staff.isEmpty() && Bubble.sendToStaff(staff, sum, outs, null);
                if (!sent) viewPdf(outs.get(0));
                String files = outs.size() == 2 ? "ملفين: الفواتير لحال، والبوليصات لحال" : !is.isEmpty() ? "ملف الفواتير" : "ملف البوليصات";
                ResultActivity.show(this, RV_NAMES[mode], sum + (sent ? "\n\n📤 راح لرقم الأوراق في الواتساب — " + files
                        : "\n\n📄 فتحت لك " + (outs.size() == 2 ? "ملف الفواتير (والبوليصات في ملف ثاني: " + outL.getName() + ")" : files) + (staff.isEmpty() ? "\n(حط رقم الشباب في «إعدادات متجري» ← رقم الأوراق، ويروح لهم بنفسه)" : "")));
            });
        }).start();
    }

    /** An international order done: its label + invoice (+ what was really ordered) to his own number, then the next order. */
    private void sendIntl(java.io.File inv) {
        java.io.File label = labelFile;
        labelFile = null; labelWanted = false;
        StringBuilder t = new StringBuilder();
        try {
            org.json.JSONObject j = new org.json.JSONObject(invInfo == null ? "{}" : invInfo);
            t.append(j.optBoolean("print") ? "🖨️ إعادة طباعة — طلب دولي #" : "🌍 طلب دولي #").append(j.optString("no")).append("\n");
            String cr = j.optString("courier").isEmpty() ? "شركة الشحن" : j.optString("courier");
            Report.intl(this, j.optString("no"), cr, j.optBoolean("print"));
            t.append("👤 ").append(j.optString("name")).append(" ").append(j.optString("phone")).append("\n");
            if (!j.optString("addr").isEmpty()) t.append("📍 ").append(j.optString("addr")).append("\n");
            if (!j.optString("track").isEmpty()) t.append("📦 ").append(cr).append(": ").append(j.optString("track")).append("\n");
            org.json.JSONArray it = j.optJSONArray("items");
            if (it != null && it.length() > 0) {
                t.append("\n🧺 جهّزوا:\n");
                for (int k = 0; k < it.length(); k++) {
                    org.json.JSONObject x = it.optJSONObject(k);
                    t.append("☐ ").append(x.optString("name")).append(" × ").append(x.optInt("qty", 1));
                    if (!x.optString("opts").isEmpty()) t.append(" — ").append(x.optString("opts"));
                    t.append("\n");
                }
            }
        } catch (Exception ignored) {}
        java.util.List<java.io.File> fs = new java.util.ArrayList<>();
        if (label != null) fs.add(label);
        if (inv != null) fs.add(inv);
        note("📤 يرسل أوراق الطلب لرقمك +" + intlStaff);
        boolean ok = Bubble.sendToStaff(intlStaff, t.toString().trim(), fs, () -> runOnUiThread(() -> backToSalla(() -> run("window.__intlDone=1"))));
        if (!ok) { note("⚠️ خدمة الفقاعة مطفية — ما انرسلت الأوراق"); run("window.__intlWhy='خدمة الفقاعة مطفية';window.__intlDone=2"); }
    }

    // ---- «بوليصات» + numbers: the labels already out, in one PDF
    private boolean labelsBatch;
    private final java.util.List<java.io.File> batchFiles = new java.util.ArrayList<>();

    private static String joinNos(String json) {
        try { org.json.JSONArray a = new org.json.JSONArray(json); StringBuilder b = new StringBuilder();
            for (int k = 0; k < a.length(); k++) b.append(k > 0 ? "، " : "").append(a.optString(k)); return b.toString(); }
        catch (Exception e) { return ""; }
    }
    private static int count(String json) { try { return new org.json.JSONArray(json).length(); } catch (Exception e) { return 0; } }

    // ---- «تتبع بوليصات»: each tracking number read on its courier's own page (in a hidden browser)
    private WebView trackWeb;
    private org.json.JSONArray trackItems;
    private int trackIdx, trackToken;
    private final java.util.List<String[]> trackRes = new java.util.ArrayList<>(); // {no, cat, line, courier, trk}

    static String trackReadUrl(String courier, String no) {
        String c = courier == null ? "" : courier;
        if (c.contains("DHL")) return "https://www.dhl.com/sa-en/home/tracking/tracking-express.html?submit=1&tracking-id=" + no;
        if (c.contains("رامكس")) return "https://www.aramex.com/sa/en/track/results?ShipmentNumber=" + no;
        if (c.contains("سمسا")) return "https://www.smsaexpress.com/en/gb/track-shipment?track=" + no;
        return "";
    }

    private static final java.util.regex.Pattern
            T_RET = java.util.regex.Pattern.compile("(?i)return(ed)?\\s+to\\s+(shipper|origin|sender)|being returned|returned|return to origin|\\bRTO\\b|مرتجع|إرجاع|ارجاع|إعادة للمرسل"),
            T_DEL = java.util.regex.Pattern.compile("(?i)\\bdelivered\\b|تم التسليم|تم توصيل|تم التوصيل"),
            T_CUS = java.util.regex.Pattern.compile("(?i)customs|clearance|on hold|\\bheld\\b|جمارك|الجمرك|تخليص"),
            T_TRN = java.util.regex.Pattern.compile("(?i)in transit|with delivery courier|departed|arrived|processed|picked up|shipment information received|في الطريق|قيد الشحن|تم الاستلام"),
            T_NF = java.util.regex.Pattern.compile("(?i)no result|not found|could not be found|cannot be found|invalid|لم يتم العثور|لا توجد نتائج"),
            T_BLOCK = java.util.regex.Pattern.compile("(?i)access denied|captcha|are you a robot|request blocked|forbidden");

    /** {category, the line it came from} — "" while the page isn't there yet. */
    static String[] classify(String text) {
        if (text == null) text = "";
        java.util.regex.Pattern[] ps = {T_RET, T_DEL, T_CUS, T_TRN, T_NF, T_BLOCK};
        String[] cats = {"ret", "del", "cus", "trn", "nf", "block"};
        for (int k = 0; k < ps.length; k++) {
            for (String line : text.split("\n")) {
                String l = line.trim();
                if (l.length() > 3 && l.length() < 200 && ps[k].matcher(l).find()) return new String[]{cats[k], l.length() > 120 ? l.substring(0, 120) + "…" : l};
            }
        }
        return new String[]{"", ""};
    }

    // ------------------------------------------------------------------ 🔎 tracking that survives Salla reloading its page (17.63)
    private org.json.JSONArray trackJob;            // all the order numbers of this tracking run (null = none)
    private final java.util.LinkedHashMap<String, org.json.JSONObject> trackHave = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Integer> trackTries = new java.util.HashMap<>();
    private String trackTok = "", trackCur;
    private int trackRestarts;
    private long trackLiveAt;                        // when the JS run started (0 = not yet)

    private void beginTrack(org.json.JSONArray nos) {
        trackJob = nos; trackHave.clear(); trackTries.clear(); trackRestarts = 0; trackReloads = 0; trackCur = null;
        launchTrack(nos);
    }

    private void launchTrack(org.json.JSONArray nos) {
        trackTok = String.valueOf(System.currentTimeMillis());
        trackLiveAt = 0;
        pending = "SP.trackBatch(" + nos + "," + org.json.JSONObject.quote(trackTok) + ")";
    }

    private void trackGot(String tok, String json) {
        if (trackJob == null || !trackTok.equals(tok)) return;
        try { org.json.JSONObject o = new org.json.JSONObject(json); trackHave.put(o.optString("no"), o); } catch (Exception ignored) {}
    }

    private void trackOpening(String tok, String no) {
        if (trackJob == null || !trackTok.equals(tok)) return;
        trackCur = no;
        Integer n = trackTries.get(no);
        trackTries.put(no, n == null ? 1 : n + 1);
    }

    /** The run's end from the page: what it sent along the way plus its list, in the job's order. */
    private void trackEnded(String tok, String json, String err) {
        if (trackJob == null) { trackListed(json, err); return; }
        if (!trackTok.equals(tok)) return; // an old run that was replaced
        try {
            org.json.JSONArray a = new org.json.JSONArray(json);
            for (int k = 0; k < a.length(); k++) { org.json.JSONObject o = a.optJSONObject(k); if (o != null && !o.optString("no").isEmpty()) trackHave.put(o.optString("no"), o); }
        } catch (Exception ignored) {}
        if (!err.isEmpty() && trackHave.isEmpty()) { trackJob = null; trackListed("[]", err); return; }
        trackFinish();
    }

    private void trackFinish() {
        org.json.JSONArray all = new org.json.JSONArray();
        for (int k = 0; k < trackJob.length(); k++) { org.json.JSONObject o = trackHave.get(trackJob.optString(k)); if (o != null) all.put(o); }
        trackJob = null; trackLiveAt = 0;
        trackListed(all.toString(), "");
    }

    /** Every 15 s while tracking: is the page's run still there, and still talking? */
    private void trackCheck() {
        long now = System.currentTimeMillis();
        if (trackLiveAt == 0) {
            // reopening Salla: it never came up → the numbers already read go on to the courier
            if (now - lastSign > 60_000L) { note("⛔ سلة ما انفتحت دقيقة — أكمل باللي جمعته (" + trackHave.size() + ")"); trackFinish(); }
            return;
        }
        if (now < trackLiveAt + 5000) return;
        // silent: reopened by force — a frozen page never answers, so its answer isn't waited for
        if (now - lastSign > 75_000L) { run("window.__abort=1"); trackResume("🔄 الصفحة سكتت", false); return; }
        final String tok = trackTok;
        web.evaluateJavascript("String(window.__trkRun||'')", v -> {
            if (trackJob == null || !tok.equals(trackTok)) return;
            if (v == null || !v.replace("\"", "").equals(tok)) trackResume("🔄 سلة أعادت تحميل الصفحة", false);
        });
    }

    private int trackReloads;
    private void trackResume(String why, boolean stuck) {
        org.json.JSONArray rest = new org.json.JSONArray();
        for (int k = 0; k < trackJob.length(); k++) {
            String no = trackJob.optString(k);
            if (trackHave.containsKey(no)) continue;
            Integer t = trackTries.get(no);
            if (t != null && t >= 2) {
                try { trackHave.put(no, new org.json.JSONObject().put("no", no).put("why", "⏭ تخطيته — ما انفتح مرتين")); } catch (Exception ignored) {}
                note("⏭ تخطيت #" + no + " — ما انفتح مرتين");
                continue;
            }
            rest.put(no);
        }
        if (rest.length() == 0) { note(why + " — وكل الأرقام عندي، أكمل"); trackFinish(); return; }
        if (stuck ? ++trackReloads > trackJob.length() + 2 : ++trackRestarts > 4) { note(why + " — كثرت الإعادة، أكمل باللي جمعته (" + trackHave.size() + ")"); trackFinish(); return; }
        note(why + " — أكمل من #" + rest.optString(0) + " (باقي " + rest.length() + "، معي " + trackHave.size() + ")");
        launchTrack(rest);
        lastSign = System.currentTimeMillis();
        try { web.stopLoading(); } catch (Exception ignored) {}
        web.loadUrl(HOME);
    }

    private void trackListed(String json, String err) {
        endRun();
        trackRes.clear(); trackIdx = 0;
        try { trackItems = new org.json.JSONArray(json); } catch (Exception e) { trackItems = new org.json.JSONArray(); }
        if (!err.isEmpty() || trackItems.length() == 0) {
            String m = err.isEmpty() ? "ما فيه أرقام" : "⛔ " + err;
            note("🔎 تتبع البوليصات: " + m);
            if (toolsRun) { toolsRun = false; ResultActivity.show(this, "🔎 التتبع", m); }
            else if (quietRun) quietRun = false; else NoticeActivity.show(this, "🔎 تتبع البوليصات", m);
            return;
        }
        note("🔎 يقرأ صفحات التتبع: " + trackItems.length());
        // one courier page for many numbers (10 a time); whatever it can't tell goes one by one after
        java.util.Map<String, java.util.List<org.json.JSONObject>> by = new java.util.LinkedHashMap<>();
        trackSingles = new org.json.JSONArray();
        for (int k = 0; k < trackItems.length(); k++) {
            org.json.JSONObject it = trackItems.optJSONObject(k);
            if (it == null) continue;
            String cr = it.optString("courier");
            if (!it.optString("why").isEmpty() || trackReadUrl(cr, "x").isEmpty()) { trackSingles.put(it); continue; }
            java.util.List<org.json.JSONObject> l = by.get(cr);
            if (l == null) by.put(cr, l = new java.util.ArrayList<>());
            l.add(it);
        }
        trackBatches = new java.util.ArrayList<>();
        for (java.util.List<org.json.JSONObject> l : by.values())
            for (int k = 0, step = smsa(l.get(0).optString("courier")) ? 20 : 10; k < l.size(); k += step) trackBatches.add(l.subList(k, Math.min(l.size(), k + step)));
        batchIdx = 0;
        nextBatch();
    }

    private static boolean smsa(String cr) { return cr != null && cr.contains("سمسا"); }
    // SMSA takes many numbers only in its box (space between them), then «TRACK NOW»
    private static final String SMSA_FORM = "https://www.smsaexpress.com/"; // its home page holds the «TRACK AND TRACE» box
    private static String smsaFill(String nos) {
        return "(function(){var t=[].slice.call(document.querySelectorAll('textarea,input[type=text],input:not([type])')).filter(function(e){return e.offsetParent&&/track/i.test((e.placeholder||'')+(e.name||'')+(e.id||''))})[0]"
                + "||[].slice.call(document.querySelectorAll('textarea')).filter(function(e){return e.offsetParent})[0];if(!t)return 'no box';"
                + "var p=Object.getPrototypeOf(t),d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(t," + org.json.JSONObject.quote(nos) + ");else t.value=" + org.json.JSONObject.quote(nos) + ";"
                + "t.dispatchEvent(new Event('input',{bubbles:true}));t.dispatchEvent(new Event('change',{bubbles:true}));"
                + "var b=[].slice.call(document.querySelectorAll('button,a,input[type=submit]')).filter(function(e){return e.offsetParent&&/track\\s*now|تتبع/i.test(e.innerText||e.value||'')})[0];"
                + "if(!b)return 'no button';b.click();return 'ok'})()";
    }

    private java.util.List<java.util.List<org.json.JSONObject>> trackBatches;
    private org.json.JSONArray trackSingles;
    private int batchIdx;

    private void ensureTrackWeb() {
        if (trackWeb != null) return;
        trackWeb = new WebView(this);
        trackWeb.getSettings().setJavaScriptEnabled(true);
        trackWeb.getSettings().setDomStorageEnabled(true);
        trackWeb.getSettings().setUseWideViewPort(true);
        trackWeb.getSettings().setLoadWithOverviewMode(true);
        root.addView(trackWeb, new LinearLayout.LayoutParams(1, 1));
    }

    /** one page, many numbers: each number's own part of the page (up to the next number) is read */
    private void nextBatch() {
        if (batchIdx >= trackBatches.size()) {
            trackItems = trackSingles; trackIdx = 0;
            if (trackItems.length() > 0) note("🔎 واحد واحد: " + trackItems.length());
            nextTrack();
            return;
        }
        final java.util.List<org.json.JSONObject> b = trackBatches.get(batchIdx++);
        final String cr = b.get(0).optString("courier");
        final String[] trks = new String[b.size()];
        for (int k = 0; k < trks.length; k++) trks[k] = b.get(k).optString("trk");
        final boolean form = smsa(cr);
        final String url = form ? SMSA_FORM : trackReadUrl(cr, android.text.TextUtils.join(",", trks));
        final boolean[] sent = {!form};
        note("🔎 " + cr + ": " + trks.length + " رقم في صفحة وحدة");
        Bubble.progress(60 + 30 * batchIdx / Math.max(1, trackBatches.size()), "تتبع " + cr + " (" + trks.length + ")");
        ensureTrackWeb();
        final int tok = ++trackToken;
        final long t0 = System.currentTimeMillis();
        final String[][] got = new String[trks.length][];
        trackWeb.setWebViewClient(new WebViewClient());
        trackWeb.loadUrl(url);
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (tok != trackToken) return;
            if (!sent[0]) { // the box first: the numbers typed, «TRACK NOW» pressed
                trackWeb.evaluateJavascript(smsaFill(android.text.TextUtils.join(" ", trks)), r -> {
                    if (tok != trackToken) return;
                    if (r != null && r.contains("ok")) { sent[0] = true; note("🔎 سمسا: لصقت " + trks.length + " رقم وضغطت TRACK NOW"); }
                    else if (System.currentTimeMillis() - t0 > 20000) {
                        // no box: its tracking link with the numbers, a space between them
                        sent[0] = true;
                        note("⚠️ سمسا: " + r + " — أجرب رابط التتبع بالأرقام");
                        trackWeb.loadUrl(trackReadUrl(cr, android.text.TextUtils.join("%20", trks)));
                    }
                    root.postDelayed(poll[0], 2500);
                });
                return;
            }
            trackWeb.evaluateJavascript("(function(){return document.body?document.body.innerText.slice(0,120000):''})()", v -> {
                if (tok != trackToken) return;
                String text = "";
                try { text = new org.json.JSONArray("[" + v + "]").getString(0); } catch (Exception ignored) {}
                int left = 0;
                for (int k = 0; k < trks.length; k++) {
                    if (got[k] != null && !got[k][0].equals("trn")) continue;
                    // every place the number shows; its part ends where another number starts
                    for (int at = text.indexOf(trks[k]); at >= 0; at = text.indexOf(trks[k], at + 1)) {
                        int end = Math.min(text.length(), at + 4000);
                        for (String o : trks) { if (o.equals(trks[k])) continue; int e = text.indexOf(o, at + 1); if (e > at && e < end) end = e; }
                        String seg = text.substring(at, end);
                        String[] c = classify(seg);
                        // SMSA's own «Status» line says it best
                        java.util.regex.Matcher st = java.util.regex.Pattern.compile("(?is)Status\\s*\\n?\\s*(.+?)\\s*\\n\\s*To\\b").matcher(seg);
                        if (!c[0].isEmpty() && st.find()) c = new String[]{c[0], st.group(1).replaceAll("\\s+", " ").trim()};
                        if (!c[0].isEmpty() && !c[0].equals("nf") && !c[0].equals("block")) { got[k] = c; if (!c[0].equals("trn")) break; }
                    }
                    if (got[k] == null) left++;

                }
                long el = System.currentTimeMillis() - t0;
                boolean done = (left == 0 && el > 8000) || el > (form ? 60000 : 45000);
                if (!done) { root.postDelayed(poll[0], 2500); return; }
                trackToken++;
                int n = 0;
                for (int k = 0; k < trks.length; k++) {
                    org.json.JSONObject it = b.get(k);
                    if (got[k] == null) {
                        if (form) trackRes.add(new String[]{it.optString("no"), "x", "ما طلع في صفحة سمسا", cr, trks[k]}); // all at once, never one by one
                        else trackSingles.put(it);
                        continue;
                    }
                    n++;
                    trackRes.add(new String[]{it.optString("no"), got[k][0], got[k][1], cr, trks[k]});
                    note("#" + it.optString("no") + " → " + got[k][0] + " " + got[k][1]);
                }
                note("🔎 " + cr + ": انقرأ " + n + " من " + trks.length + " في " + (el / 1000) + " ث" + (n < trks.length && !form ? " — الباقي واحد واحد" : ""));
                if (n == 0) note("🔎 الصفحة: " + text.replaceAll("\\s+", " ").substring(0, Math.min(600, text.replaceAll("\\s+", " ").length())));
                root.postDelayed(this::nextBatch, 800);
            });
        };
        root.postDelayed(poll[0], 5000);
    }

    private void nextTrack() {
        if (trackIdx >= trackItems.length()) { trackSummary(); return; }
        org.json.JSONObject it = trackItems.optJSONObject(trackIdx++);
        final String no = it.optString("no"), cr = it.optString("courier"), trk = it.optString("trk");
        Bubble.progress(60 + 40 * trackIdx / trackItems.length(), "تتبع #" + no);
        if (!it.optString("why").isEmpty()) { trackRes.add(new String[]{no, "x", it.optString("why"), cr, trk}); nextTrack(); return; }
        String url = trackReadUrl(cr, trk);
        if (url.isEmpty()) { trackRes.add(new String[]{no, "x", "ما عرفت شركة الشحن", cr, trk}); nextTrack(); return; }
        note("🔎 #" + no + " — " + cr + " " + trk);
        ensureTrackWeb();
        final int tok = ++trackToken;
        final long t0 = System.currentTimeMillis();
        final String[] last = {""};
        trackWeb.setWebViewClient(new WebViewClient());
        trackWeb.loadUrl(url);
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (tok != trackToken) return;
            trackWeb.evaluateJavascript("(function(){return document.body?document.body.innerText.slice(0,30000):''})()", v -> {
                if (tok != trackToken) return;
                String text = "";
                try { text = new org.json.JSONArray("[" + v + "]").getString(0); } catch (Exception ignored) {}
                last[0] = text;
                // only what comes after the tracking number (the page's own help text below can say «returned» too)
                int at = text.indexOf(trk);
                String[] c = at >= 0 ? classify(text.substring(at, Math.min(text.length(), at + 4000))) : new String[]{"", ""};
                if (c[0].isEmpty() && System.currentTimeMillis() - t0 > 15000) {
                    if (T_BLOCK.matcher(text).find()) c = new String[]{"block", "صفحة " + cr + " حجبت القراءة الآلية"};
                    else if (T_NF.matcher(text).find()) c = new String[]{"nf", "صفحة " + cr + " تقول ما لقت الرقم"};
                }
                boolean done = !c[0].isEmpty() && (!c[0].equals("trn") || System.currentTimeMillis() - t0 > 8000); // a later event can still come in
                if (done || System.currentTimeMillis() - t0 > 35000) {
                    trackToken++;
                    trackRes.add(new String[]{no, c[0].isEmpty() ? "x" : c[0], c[0].isEmpty() ? "ما قدر يقرأ صفحة " + cr : c[1], cr, trk});
                    note("#" + no + " → " + (c[0].isEmpty() ? "؟" : c[0]) + " " + c[1]);
                    root.postDelayed(this::nextTrack, 800);
                } else root.postDelayed(poll[0], 2500);
            });
        };
        root.postDelayed(poll[0], 4000);
    }

    /** started from the Claude chat: the result goes to the log (the chat reads it), nothing pops up */
    private boolean quietRun;

    private void trackSummary() {
        if (trackWeb != null) { root.removeView(trackWeb); trackWeb.destroy(); trackWeb = null; }
        Bubble.progress(100, "التتبع");
        String[][] groups = {{"ret", "🔙 راجعة للمرسل"}, {"cus", "🛃 في الجمارك / موقوفة"}, {"trn", "✅ انقبلت وماشية"}, {"del", "📦 وصلت"}, {"nf", "❓ الرقم ما طلع في صفحة الشركة"}, {"block", "❓ الشركة حجبت القراءة"}, {"x", "❓ ما قدر يقرأ"}};
        StringBuilder t = new StringBuilder("🔎 تتبع البوليصات — 🏪 ").append(Stores.activeName(this));
        for (String[] g : groups) {
            StringBuilder b = new StringBuilder(); int n = 0;
            for (String[] r : trackRes) if (r[1].equals(g[0])) {
                n++;
                b.append("\n• #").append(r[0]);
                if (!r[4].isEmpty() && !r[4].equals(r[0])) b.append(" (").append(r[3]).append(" ").append(r[4]).append(")");
                if (!r[2].isEmpty()) b.append("\n   ").append(r[2]);
            }
            if (n > 0) t.append("\n\n").append(g[1]).append(" — ").append(n).append(b);
        }
        String sum = t.toString();
        note(sum);
        if (toolsRun) { toolsRun = false; quietRun = false; ResultActivity.show(this, "🔎 التتبع", Fmt.track(Stores.activeName(this), trackRes, trackNames)); return; }
        if (quietRun) { quietRun = false; return; }
        String staff = Store.staffPhone(this);
        boolean sent = !staff.isEmpty() && Bubble.sendToStaff(staff, sum, null, null);
        NoticeActivity.show(this, "🔎 تتبع البوليصات", sum + (sent ? "" : "\n\n(ما انرسل الملخص على الواتساب)"));
    }

    /** The orders read: one WhatsApp message each to his number (ready to copy), then a short summary. */
    private void readDone(String json, String err) {
        endRun();
        Bubble.progress(100, "البيانات");
        final java.util.List<String> msgs = new java.util.ArrayList<>();
        StringBuilder bad = new StringBuilder();
        try {
            org.json.JSONArray a = new org.json.JSONArray(json);
            for (int k = 0; k < a.length(); k++) {
                org.json.JSONObject o = a.optJSONObject(k);
                if (!o.optString("msg").isEmpty()) msgs.add(o.optString("msg"));
                else bad.append("\n⛔ #").append(o.optString("no")).append(": ").append(o.optString("why"));
            }
        } catch (Exception e) { bad.append("\n").append(e.getMessage()); }
        final String sum = "📖 بيانات الطلبات: ✅ " + msgs.size() + " رسالة جاهزة" + bad + (err.isEmpty() ? "" : "\n⛔ " + err)
                + (msgs.isEmpty() ? "" : "\n\nانسخ كل رسالة واضغط الفقاعة ← 📦");
        String staff = Store.staffPhone(this);
        if (staff.isEmpty() || msgs.isEmpty()) {
            StringBuilder all = new StringBuilder(sum);
            for (String m : msgs) all.append("\n\n———\n").append(m);
            NoticeActivity.show(this, "📖 بيانات الطلبات", all.toString() + (staff.isEmpty() && !msgs.isEmpty() ? "\n\n(ما فيه رقم للأوراق في الإعدادات)" : ""));
            return;
        }
        sendChain(staff, msgs, 0, sum);
    }
    private void sendChain(String staff, java.util.List<String> msgs, int k, String sum) {
        if (k >= msgs.size()) { Bubble.sendToStaff(staff, sum, null, null); return; }
        note("📤 رسالة " + (k + 1) + " من " + msgs.size());
        boolean ok = Bubble.sendToStaff(staff, msgs.get(k), null, () -> runOnUiThread(() -> root.postDelayed(() -> sendChain(staff, msgs, k + 1, sum), 1500)));
        if (!ok) {
            StringBuilder all = new StringBuilder(sum);
            for (int j = k; j < msgs.size(); j++) all.append("\n\n———\n").append(msgs.get(j));
            NoticeActivity.show(this, "📖 بيانات الطلبات", all + "\n\n(خدمة الفقاعة مطفية — ما انرسلت)");
        }
    }

    // ---- «عدة طلبات»: one order after another
    private boolean multi, multiLabel;
    private final java.util.List<Long> mQueue = new java.util.ArrayList<>(), mAll = new java.util.ArrayList<>();
    private final java.util.Map<Long, String> mRes = new java.util.HashMap<>();
    private long mCur;
    private int mTok;

    private Runnable multiNext() {
        final int tok = mTok;
        return () -> runOnUiThread(() -> { if (multi && tok == mTok) { mTok++; root.postDelayed(this::nextMulti, 2000); } });
    }

    private void nextMulti() {
        if (!multi) return;
        if (aborted) { mQueue.clear(); }
        if (mCur != 0 && !mRes.containsKey(mCur)) mRes.put(mCur, "⛔ ما كمل");
        if (mQueue.isEmpty()) { finishMulti(); return; }
        // the second round (the ones that stumbled): first make sure it wasn't made after all
        if (mRetried && !mChecked.contains(mQueue.get(0))) {
            final long cid = mQueue.get(0);
            mChecked.add(cid);
            mCur = 0;
            Order co = Order.get(this, cid);
            final int ctok = ++mTok;
            note("🔁 أعيد «" + (co == null ? "؟" : co.title()) + "» — أشيك أول إنه ما انشأ");
            try { pending = "SP.findRecent(" + org.json.JSONObject.quote(co == null ? "" : co.phone) + "," + org.json.JSONObject.quote(co == null ? "" : co.name) + ")"; } catch (Exception e) { pending = null; }
            freshOrders();
            root.postDelayed(() -> { if (multi && ctok == mTok) { mTok++; mRes.put(cid, "⛔ ما قدرت أتأكد إنه ما انشأ — شيّك عليه"); mQueue.remove(Long.valueOf(cid)); nextMulti(); } }, 90_000L);
            return;
        }
        final long id = mQueue.remove(0);
        mRes.remove(id);
        mCur = id;
        final int tok = ++mTok;
        Order o = Order.get(this, id);
        int done = mAll.size() - mQueue.size();
        Bubble.progress(Math.round((done - 1) * 100f / mAll.size()), "طلب " + done + " من " + mAll.size());
        Intent in = new Intent().putExtra("orderId", id).putExtra("label", multiLabel && o != null && !o.intl() && (o.paid() || o.cod()));
        root.postDelayed(() -> { if (multi && tok == mTok) takeOrder(in); }, 1500);
        // a run that never ends (the invoice stuck…): on to the next after 6 minutes
        root.postDelayed(() -> { if (multi && tok == mTok) { note("⏱️ الطلب طوّل — للطلب اللي بعده"); if (!mRes.containsKey(id)) mRes.put(id, "⛔ طوّل ووقفته"); mTok++; endRun(); nextMulti(); } }, 6 * 60_000L);
    }

    private boolean mRetried;
    private final java.util.Set<Long> mChecked = new java.util.HashSet<>();

    /** findRecent's answer: made already (its number kept) or not (made now). */
    private void recentChecked(String no) {
        if (!multi || mQueue.isEmpty()) return;
        endRun();
        long cid = mQueue.get(0);
        mTok++;
        if (no != null && !no.isEmpty()) { mQueue.remove(0); mRes.put(cid, "#" + no + " (كان منشأ)"); }
        root.postDelayed(this::nextMulti, 1500);
    }

    private void finishMulti() {
        // one more round for the ones that stumbled (each checked first, so nothing is made twice)
        if (!mRetried) {
            for (Long id : mAll) { String r = mRes.get(id); if (r == null || !r.startsWith("#")) mQueue.add(id); }
            if (!mQueue.isEmpty()) { mRetried = true; note("🔁 أعيد المتعثرة: " + mQueue.size()); mCur = 0; nextMulti(); return; }
        }
        multi = false; mTok++;
        endRun();
        Bubble.progress(100, "عدة طلبات");
        int okN = 0;
        StringBuilder t = new StringBuilder(), lst = new StringBuilder();
        java.util.List<String> intl = new java.util.ArrayList<>();
        org.json.JSONObject per = new org.json.JSONObject();
        StringBuilder intlMsg = new StringBuilder();
        for (Long id : mAll) {
            Order o = Order.get(this, id);
            String r = mRes.containsKey(id) ? mRes.get(id) : "⛔ ما بدأ";
            if (r.startsWith("#")) okN++;
            lst.append("\n• ").append(o == null ? "؟" : o.title()).append(" ← ").append(r);
            if (o != null && r.startsWith("#") && o.intl() && o.paid()) {
                String no = r.replaceAll("^#(\\d+).*$", "$1"), c = o.courierFor(this);
                intl.add(no);
                try { if (!c.isEmpty()) per.put(no, c); } catch (Exception ignored) {}
                intlMsg.append("\n").append(no).append(c.isEmpty() ? "" : " " + c);
            }
        }
        t.append("🧾 عدة طلبات — 🏪 ").append(Stores.activeName(this)).append("\n✅ ").append(okN).append(" من ").append(mAll.size()).append(lst);
        String sum = t.toString();
        String staff = Store.staffPhone(this);
        note(sum);
        boolean sent = !staff.isEmpty() && Bubble.sendToStaff(staff, sum, null, null);
        String intlText = intl.isEmpty() ? "" : "طلب دولي" + intlMsg;
        if (!intl.isEmpty() && !multiLabel && !staff.isEmpty()) {
            final String it = intlText;
            root.postDelayed(() -> Bubble.sendToStaff(staff, it, null, null), 8000); // ready for when the labels can be issued
        }
        NoticeActivity.show(this, "🧾 عدة طلبات", sum + (intlText.isEmpty() || multiLabel ? "" : "\n\nلما تبي البوليصات انسخ:\n" + intlText) + (sent ? "" : "\n\n(ما انرسل الملخص على الواتساب)"));
        if (multiLabel && !intl.isEmpty()) {
            Intent in = new Intent().putExtra("intlNos", new org.json.JSONArray(intl).toString()).putExtra("intlCourier", "").putExtra("intlCouriers", per.toString());
            root.postDelayed(() -> takeOrder(in), 12000);
        }
    }

    private void cancelDone(String json) {
        endRun();
        Bubble.progress(100, "إلغاء البوليصات");
        StringBuilder t = new StringBuilder("🚫 إلغاء البوليصات — 🏪 ").append(Stores.activeName(this));
        try {
            org.json.JSONObject j = new org.json.JSONObject(json);
            org.json.JSONArray ok = j.optJSONArray("ok"), none = j.optJSONArray("none"), bad = j.optJSONArray("bad"), uns = j.optJSONArray("unsure");
            t.append("\n✅ انلغت وتأكدت: ").append(ok == null ? 0 : ok.length());
            if (ok != null && ok.length() > 0) t.append("\n").append(joinNos(ok.toString()));
            if (bad != null) for (int k = 0; k < bad.length(); k++) t.append("\n⛔ ").append(bad.optString(k));
            if (uns != null) for (int k = 0; k < uns.length(); k++) t.append("\n⚠️ ما تأكدت — ").append(uns.optString(k));
            if (none != null && none.length() > 0) t.append("\n— ما لها بوليصة: ").append(joinNos(none.toString()));
        } catch (Exception e) { t.append("\n").append(json); }
        String sum = t.toString();
        note(sum);
        String staff = Store.staffPhone(this);
        boolean sent = !staff.isEmpty() && Bubble.sendToStaff(staff, sum, null, null);
        NoticeActivity.show(this, "🚫 إلغاء البوليصات", sum + (sent ? "" : "\n\n(ما انرسل الملخص على الواتساب)"));
    }

    /** 📋 the orders of one status, one line each, into the log (it reaches the chat by itself) */
    private boolean toolsRun, listThenTrack;
    private String listPageUsed;
    private final java.util.Map<String, String> trackNames = new java.util.HashMap<>();

    private String statsSpec;
    private int trackMinAge = -1;
    private void listDone(String json) {
        endRun();
        Bubble.progress(100, "القائمة");
        StringBuilder t = new StringBuilder();
        try {
            org.json.JSONObject j = new org.json.JSONObject(json);
            org.json.JSONArray rows = j.optJSONArray("rows");
            java.util.List<String> rl = new java.util.ArrayList<>();
            if (rows != null) for (int k = 0; k < rows.length(); k++) rl.add(rows.optString(k));
            // 🚚 a courier's page that worked: its id kept under the name Salla showed
            String flt = j.optString("filter");
            java.util.regex.Matcher pm = java.util.regex.Pattern.compile("shipping_company_id\\[\\]=(\\d+)$").matcher(listPageUsed == null ? "" : listPageUsed);
            if (pm.find() && flt.startsWith("شركة الشحن:")) ToolsActivity.learnCourier(this, flt.substring("شركة الشحن:".length()).trim(), pm.group(1));
            listPageUsed = null;
            if (listThenTrack) {
                // 🧰 «تتبع آخر N»: the list's numbers straight into tracking
                listThenTrack = false;
                trackNames.clear();
                org.json.JSONArray nos = new org.json.JSONArray();
                for (String r : rl) {
                    String[] f = Fmt.row(r);
                    if (f[0].isEmpty()) continue;
                    // 🚚 «شحنات متعطلة»: only «جاري التوصيل» older than trackMinAge days
                    if (trackMinAge >= 0 && (!f[3].contains("جاري التوصيل") || Stats.ageDays(f[4].isEmpty() ? r : f[4]) <= trackMinAge || nos.length() >= 40)) continue;
                    nos.put(f[0]); trackNames.put(f[0], f[1]);
                }
                trackMinAge = -1;
                note("📋 " + nos.length() + " طلب لها بوليصة — أتتبعها");
                if (nos.length() == 0) {
                    if (toolsRun) { toolsRun = false; ResultActivity.show(this, "🔎 التتبع", "ما لقيت طلبات لها بوليصة" + (j.optString("err").isEmpty() ? "" : "\n⛔ " + j.optString("err"))); }
                    return;
                }
                orderId = 0;
                beginTrack(nos);
                startRun();
                aborted = false; pageRetried = false;
                web.loadUrl(HOME);
                return;
            }
            if (statsSpec != null) {
                // 📊 numbers from the list, not the list itself
                String res;
                try { res = Stats.make(Stores.activeName(this), new org.json.JSONObject(statsSpec), rl); } catch (Exception e) { res = "⛔ " + e; }
                statsSpec = null;
                if (!j.optString("err").isEmpty()) res += "\n\n⛔ " + j.optString("err");
                note(res);
                if (toolsRun) { toolsRun = false; ResultActivity.show(this, "📊 الأرقام", res); }
                return;
            }
            if (toolsRun) {
                toolsRun = false;
                String res = Fmt.list(Stores.activeName(this), j.optString("status"), j.optString("filter"), rl);
                if (!j.optString("err").isEmpty()) res += "\n\n⛔ " + j.optString("err");
                ResultActivity.show(this, "📋 القائمة", res);
            }
            t.append("📋 «").append(j.optString("status")).append("» — 🏪 ").append(Stores.activeName(this))
                    .append(j.optString("filter").isEmpty() ? "" : " — " + j.optString("filter"))
                    .append(" — العدد في سلة ").append(j.optString("count", "؟")).append(" — قريت ").append(rows == null ? 0 : rows.length());
            if (!j.optString("err").isEmpty()) t.append("\n⛔ ").append(j.optString("err"));
            if (rows != null) for (int k = 0; k < rows.length(); k++) t.append("\n").append(rows.optString(k));
        } catch (Exception e) { t.append(json); }
        note(t.toString());
    }

    /** 🗑 the deleted orders: the summary in the log (it reaches the chat by itself) — nothing pops up */
    private void deleteDone(String json) {
        endRun();
        Bubble.progress(100, "الحذف");
        StringBuilder t = new StringBuilder("🗑 حذف الطلبات — 🏪 ").append(Stores.activeName(this));
        try {
            org.json.JSONObject j = new org.json.JSONObject(json);
            org.json.JSONArray ok = j.optJSONArray("ok"), bad = j.optJSONArray("bad"), uns = j.optJSONArray("unsure");
            t.append("\n✅ انحذفت: ").append(ok == null ? 0 : ok.length());
            if (ok != null && ok.length() > 0) t.append("\n").append(joinNos(ok.toString()));
            if (bad != null) for (int k = 0; k < bad.length(); k++) t.append("\n⛔ ").append(bad.optString(k));
            if (uns != null) for (int k = 0; k < uns.length(); k++) t.append("\n⚠️ ما تأكدت — ").append(uns.optString(k));
        } catch (Exception e) { t.append("\n").append(json); }
        note(t.toString());
        if (toolsRun) { toolsRun = false; ResultActivity.show(this, "🗑 الحذف", t.toString()); }
    }

    /** 🚚 this store's couriers from Salla's filter, kept for the tools screen */
    // ------------------------------------------------------------------ 📦 منتجاتي: Salla's products page read whole (17.75)
    static final String PRODUCTS = "https://s.salla.sa/products";
    private String pendingProducts, productsCall, productsId;
    private boolean productsQuiet, productsForDelete, productsSwitched;

    /** A products job: the page as it opens; Salla's old products page → its new one (the one being kept), once. */
    private void startProducts(String call) {
        productsCall = call; pendingProducts = call;
        productsSwitched = false;
        web.loadUrl(PRODUCTS);
    }

    private void maybeRunProducts(String url) {
        if (pendingProducts == null || url == null || !url.contains("s.salla.sa/products")) return;
        String call = pendingProducts;
        pendingProducts = null;
        startRun();
        web.postDelayed(() -> run(call), 2000);
    }

    /** The page was Salla's old products page (it says it will stop soon): the new one from now on. false = tried already. */
    private boolean switchToNew() {
        if (productsSwitched) return false;
        productsSwitched = true;
        note("↪️ هذي صفحة المنتجات القديمة — أفتح الجديدة (وتبقى عليها)");
        pendingProducts = productsCall;
        web.loadUrl(PRODUCTS + "?legacy=0");
        return true;
    }

    private void productsDone(String json) {
        org.json.JSONObject j;
        try { j = new org.json.JSONObject(json); } catch (Exception e) { j = new org.json.JSONObject(); }
        String err = j.optString("err");
        if ("legacy".equals(j.optString("kind"))) {
            if (switchToNew()) return;
            err = "سلة ما فتحت صفحة المنتجات الجديدة";
        }
        org.json.JSONArray rows = j.optJSONArray("rows");
        if (rows == null) rows = new org.json.JSONArray();
        boolean read = "new".equals(j.optString("kind")) && !err.startsWith("النت");   // the list itself was reached
        boolean complete = read && j.optBoolean("complete") && err.isEmpty();
        int total = j.isNull("total") ? -1 : j.optInt("total", -1);
        org.json.JSONArray urls = j.optJSONArray("urls");
        if (urls != null && urls.length() > 0) note("🔗 " + urls);
        if (prodVerifying) { prodVerified(read ? rows : null, err); return; }
        if (read) Products.save(this, rows, complete, total);
        productsShow(rows, read, complete, total, err);
    }

    private void productsShow(org.json.JSONArray rows, boolean read, boolean complete, int total, String err) {
        endRun();
        int n = rows.length();
        boolean ok = read && (n > 0 || err.isEmpty());
        Bubble.progress(ok ? 100 : -1, ok ? "📦 " + n + " منتج" : "المنتجات");
        StringBuilder t = new StringBuilder();
        if (ok) {
            t.append(complete ? "✅ قريت كل المنتجات: " : "⚠️ قراءة ناقصة: ").append(n).append(" منتج — 🏪 ").append(Stores.activeName(this));
            if (total >= 0) t.append(" — سلة تقول ").append(total);
            if (!err.isEmpty()) t.append("\n⚠️ ").append(err);
            t.append("\n\n");
            for (int k = 0; k < n; k++) { org.json.JSONObject p = rows.optJSONObject(k); if (p != null) t.append("• ").append(Products.line(p)).append('\n'); }
        } else t.append("⛔ ").append(err.isEmpty() ? "ما قريت المنتجات" : err);
        note(ok ? "📦 انحفظ " + n + " منتج" + (complete ? " (كاملة)" : " (ناقصة)") + (total >= 0 ? " — سلة تقول " + total : "") : "⛔ المنتجات: " + err);
        boolean del = productsForDelete;
        productsForDelete = false;
        if (productsQuiet) {
            productsQuiet = false; toolsRun = false;
            LogSync.put(this, LogSync.path(this, System.currentTimeMillis(), "منتجات", productsId == null ? "" : productsId),
                    "📦 منتجات — أمر " + productsId + " — نسخة " + verName() + " — 🏪 " + Stores.activeName(this) + "\n\n" + t + "\n===== السجل =====\n" + lines);
        }
        else if (del) { toolsRun = false; ProductsDeleteActivity.open(this, ok && complete ? "" : ok ? "القراءة ناقصة" + (err.isEmpty() ? "" : ": " + err) : t.toString()); }
        else if (toolsRun) { toolsRun = false; ResultActivity.show(this, "📦 منتجاتي", t.toString()); }
        else NoticeActivity.show(this, "📦 منتجاتي", t.toString(), !ok);
    }

    // ------------------------------------------------------------------ 🗑 حذف المنتجات (17.75)
    private org.json.JSONArray prodTargets;      // [{id,n}]: chosen by him on the delete screen, from a whole read
    private final java.util.Set<String> prodOkIds = new java.util.LinkedHashSet<>();   // what the page said it deleted, as it went
    private org.json.JSONObject prodOut;
    private final java.util.Map<String, String> prodWhys = new java.util.HashMap<>();
    private boolean prodRetried;
    private boolean prodVerifying;
    private String prodTok = "";

    private void prodDeleteDone(String tok, String json) {
        if (prodTargets == null || !prodTok.equals(tok)) return;
        org.json.JSONObject j;
        try { j = new org.json.JSONObject(json); } catch (Exception e) { j = new org.json.JSONObject(); }
        if ("legacy".equals(j.optString("kind"))) {
            if (switchToNew()) return;
            try { j.put("err", "سلة ما فتحت صفحة المنتجات الجديدة — ما حذفت شي"); } catch (Exception ignored) {}
        }
        prodOut = j;
        org.json.JSONArray ok = j.optJSONArray("ok");
        for (int k = 0; ok != null && k < ok.length(); k++) { prodOkIds.add(ok.optString(k)); prodWhys.remove(ok.optString(k)); }
        org.json.JSONArray missing = new org.json.JSONArray();
        for (String key : new String[]{"bad", "unsure"}) {
            org.json.JSONArray a = j.optJSONArray(key);
            for (int k = 0; a != null && k < a.length(); k++) {
                org.json.JSONObject o = a.optJSONObject(k); if (o == null) continue;
                prodWhys.put(o.optString("id"), o.optString("why"));
                if (o.optString("why").startsWith("ما لقيته")) { try { missing.put(new org.json.JSONObject().put("id", o.optString("id")).put("n", o.optString("n"))); } catch (Exception ignored) {} }
            }
        }
        String err = j.optString("err");
        if (aborted || err.contains("أوقفته")) { prodReport(null, -1, "⏹ أوقفته قبل ما يخلص"); return; }
        // not found in the list (Salla stops loading the rest after deletes): the page opened afresh, those looked for once more
        if (missing.length() > 0 && !prodRetried && err.isEmpty()) {
            prodRetried = true;
            note("🔄 ما لقيت " + missing.length() + " — أفتح صفحة المنتجات من جديد وأدوّر عليهم");
            prodTok = String.valueOf(System.currentTimeMillis());
            startProducts("SP.prodDelete(" + missing + "," + org.json.JSONObject.quote(prodTok) + ")");
            return;
        }
        if (!err.isEmpty() && prodOkIds.isEmpty()) { prodReport(null, -1, "⛔ " + err); return; }
        // the truth: the list read again from the top
        note("🔎 خلص الحذف — أقرأ القائمة من جديد عشان أتأكد");
        Bubble.progress(96, "يتأكد من القائمة");
        prodVerifying = true;
        productsCall = "SP.readProducts(5000)";
        pendingProducts = productsCall;
        productsSwitched = false;
        web.loadUrl(PRODUCTS);
    }

    /** rows = the list after the deleting (null: it couldn't be read). */
    private void prodVerified(org.json.JSONArray rows, String err) {
        prodVerifying = false;
        if (rows == null) { prodReport(null, -1, "⚠️ ما قدرت أقرأ القائمة بعد الحذف" + (err.isEmpty() ? "" : " (" + err + ")")); return; }
        java.util.Set<String> still = new java.util.HashSet<>();
        for (int k = 0; k < rows.length(); k++) { org.json.JSONObject p = rows.optJSONObject(k); if (p != null) still.add(p.optString("id")); }
        Products.save(this, rows, err.isEmpty(), -1);
        prodReport(still, rows.length(), err.isEmpty() ? "" : "⚠️ " + err);
    }

    /** still = the ids in Salla after the job (null = not checked: then what the page said as it went). */
    private void prodReport(java.util.Set<String> still, int left, String why) {
        if (prodTargets == null) return;
        org.json.JSONArray targets = prodTargets;
        prodTargets = null; prodVerifying = false; pendingProducts = null;
        endRun();
        java.util.Map<String, String> whys = new java.util.HashMap<>(prodWhys);
        java.util.List<String> gone = new java.util.ArrayList<>(), stay = new java.util.ArrayList<>();
        for (int k = 0; k < targets.length(); k++) {
            org.json.JSONObject t = targets.optJSONObject(k);
            if (t == null) continue;
            String id = t.optString("id"), name = t.optString("n").isEmpty() ? "(بدون اسم)" : t.optString("n");
            boolean deleted = still != null ? !still.contains(id) : prodOkIds.contains(id);
            if (deleted) gone.add(name);
            else stay.add(name + " — " + (whys.containsKey(id) ? whys.get(id) : still != null && prodOkIds.contains(id) ? "سلة قالت انحذف بس هو باقي في القائمة" : "ما وصله الدور"));
        }
        StringBuilder t = new StringBuilder("🗑 *حذف المنتجات — " + Stores.activeName(this) + "*\n");
        if (!why.isEmpty()) t.append(why).append('\n');
        t.append("\n✅ انحذف: ").append(gone.size()).append(" من ").append(targets.length());
        if (!stay.isEmpty()) {
            t.append("\n⛔ ما انحذف: ").append(stay.size());
            for (int k = 0; k < stay.size() && k < 40; k++) t.append("\n• ").append(stay.get(k));
            if (stay.size() > 40) t.append("\n… و").append(stay.size() - 40).append(" غيرها");
        }
        if (left >= 0) t.append("\n\n📦 الباقي في المتجر الحين: ").append(left).append(" منتج");
        else t.append("\n\n(الأرقام حسب اللي قالته سلة وقت الحذف — اضغط «جيب منتجاتي» للتأكد)");
        if (!gone.isEmpty()) {
            t.append("\n\nاللي انحذف:");
            for (int k = 0; k < gone.size() && k < 60; k++) t.append("\n• ").append(gone.get(k));
            if (gone.size() > 60) t.append("\n… و").append(gone.size() - 60).append(" غيرها");
        }
        note(t.toString());
        Bubble.progress(stay.isEmpty() && why.isEmpty() ? 100 : -1, "حذف المنتجات: " + gone.size() + "/" + targets.length());
        if (toolsRun) { toolsRun = false; ResultActivity.show(this, "🗑 حذف المنتجات", t.toString()); }
        else NoticeActivity.show(this, "🗑 حذف المنتجات", t.toString(), !stay.isEmpty());
    }

    // ------------------------------------------------------------------ 🎁 الكوبونات: Salla's coupons page read whole, coupons deleted from it (17.78)
    static final String COUPONS = "https://s.salla.sa/marketing/coupons";
    private String pendingCoupons, couponsId;
    private boolean couponsQuiet, couponsScreen;

    /** A coupons job: run on the coupons page once it is up (if it never comes — logged out, no internet — it ends in half a minute). */
    private void startCoupons(String call) { startCoupons(COUPONS, call); }
    private void startCoupons(String page, String call) {
        pendingCoupons = call;
        web.loadUrl(page);
        root.removeCallbacks(couponsLate);
        root.postDelayed(couponsLate, 35_000L);
    }

    private final Runnable couponsLate = this::couponsNeverCame;
    private void couponsNeverCame() {
        if (pendingCoupons == null) return;
        pendingCoupons = null;
        String u = web.getUrl();
        String why = "ما انفتحت صفحة الكوبونات" + (u != null && u.contains("login") ? " — سجّل دخولك في سلة من التطبيق أول" : "");
        note("⛔ " + why);
        if (cpNew != null) { if (cpNewVerifying) cpNewVerified(null, false, why); else cpNewEnd(null, false, "⛔ " + why + " — ما انضاف شي"); }
        else if (cpTargets != null) { if (cpVerifying) cpVerified(null, false, -1, why); else cpReport(null, -1, "⛔ " + why + (cpOk.isEmpty() ? " — ما حذفت شي" : "")); }
        else couponsShow(new org.json.JSONArray(), false, false, -1, why);
    }

    private void maybeRunCoupons(String url) {
        // a new coupon's save was pressed and Salla opened a whole new page: the form's page is gone before it could say how it ended
        if (pendingCoupons == null && cpNew != null && cpNewPressed && !cpNewVerifying && !cpNewTok.isEmpty() && url != null && url.contains("s.salla.sa/") && !url.contains("/coupons/new")) {
            note("↪️ سلة فتحت صفحة جديدة بعد الحفظ");
            cpNewDone(cpNewTok, "{\"ok\":true,\"pressed\":true,\"left\":true,\"page\":true}");
            return;
        }
        if (pendingCoupons == null || url == null || !url.contains("s.salla.sa/marketing/coupons")) return;
        String call = pendingCoupons;
        pendingCoupons = null;
        root.removeCallbacks(couponsLate);
        startRun();
        web.postDelayed(() -> run(call), 2000);
    }

    private void couponsDone(String json) {
        org.json.JSONObject j;
        try { j = new org.json.JSONObject(json); } catch (Exception e) { j = new org.json.JSONObject(); }
        String err = j.optString("err");
        org.json.JSONArray rows = j.optJSONArray("rows");
        if (rows == null) rows = new org.json.JSONArray();
        boolean read = j.optBoolean("page") && !err.startsWith("النت") && (rows.length() > 0 || err.isEmpty());   // the list itself was read
        boolean complete = read && j.optBoolean("complete") && err.isEmpty();
        int total = j.isNull("total") ? -1 : j.optInt("total", -1);
        org.json.JSONArray urls = j.optJSONArray("urls");
        if (urls != null && urls.length() > 0) note("🔗 " + urls);
        if (cpNewVerifying) { if (read) Coupons.save(this, rows, complete, total); cpNewVerified(read ? rows : null, complete, err); return; }
        if (cpVerifying) { cpVerified(read ? rows : null, complete, total, err); return; }
        if (read) Coupons.save(this, rows, complete, total);
        couponsShow(rows, read, complete, total, err);
    }

    private void couponsShow(org.json.JSONArray rows, boolean read, boolean complete, int total, String err) {
        endRun();
        int n = rows.length();
        Bubble.progress(read ? 100 : -1, read ? "🎁 " + n + " كوبون" : "الكوبونات");
        String head = read ? (complete ? "✅ قريت كل الكوبونات: " : "⚠️ قراءة ناقصة: ") + n + " كوبون" + (total >= 0 ? " — سلة تقول " + total : "") + (err.isEmpty() ? "" : "\n⚠️ " + err)
                : "⛔ " + (err.isEmpty() ? "ما قريت الكوبونات" : err);
        note(read ? "🎁 انحفظ " + n + " كوبون" + (complete ? " (كاملة)" : " (ناقصة)") + (total >= 0 ? " — سلة تقول " + total : "") + (n > 0 ? " — " + Coupons.statesLine(rows) : "") : "⛔ الكوبونات: " + err);
        boolean screen = couponsScreen;
        couponsScreen = false;
        if (couponsQuiet) {
            // for the chat: counts, and each coupon without its whole code
            couponsQuiet = false; toolsRun = false;
            StringBuilder t = new StringBuilder(head).append("\n").append(Coupons.statesLine(rows)).append("\n\n");
            for (int k = 0; k < n; k++) {
                org.json.JSONObject p = rows.optJSONObject(k);
                if (p == null) continue;
                t.append("• ").append(Coupons.mask(p.optString("c"))).append(" #").append(p.optString("id")).append(" | ").append(p.optString("a")).append(" | ").append(Coupons.state(p))
                        .append(" | ").append(p.optString("s")).append(" → ").append(p.optString("e")).append(p.optString("d").isEmpty() ? "" : " | وصف").append('\n');
            }
            LogSync.put(this, LogSync.path(this, System.currentTimeMillis(), "كوبونات", couponsId == null ? "" : couponsId),
                    "🎁 كوبونات — أمر " + couponsId + " — نسخة " + verName() + " — 🏪 " + Stores.activeName(this) + "\n\n" + t + "\n===== السجل =====\n" + lines);
            return;
        }
        toolsRun = false;
        if (screen || read) CouponsActivity.open(this, read && complete ? "" : read ? "القراءة ناقصة" + (err.isEmpty() ? "" : ": " + err) : head);
        else NoticeActivity.show(this, "🎁 الكوبونات", head, true);
    }

    // ---- 🗑 the coupons he chose on the coupons screen (after a whole read), each deleted by its own menu
    private org.json.JSONArray cpTargets;        // [{c,id}]
    private final java.util.Set<String> cpOk = new java.util.LinkedHashSet<>();     // the codes the page said it deleted, as it went
    private final java.util.Map<String, String> cpWhys = new java.util.HashMap<>();
    private boolean cpRetried, cpVerifying;
    private String cpTok = "";

    private void cpDeleteDone(String tok, String json) {
        if (cpTargets == null || !cpTok.equals(tok)) return;
        org.json.JSONObject j;
        try { j = new org.json.JSONObject(json); } catch (Exception e) { j = new org.json.JSONObject(); }
        org.json.JSONArray ok = j.optJSONArray("ok");
        for (int k = 0; ok != null && k < ok.length(); k++) { cpOk.add(ok.optString(k)); cpWhys.remove(ok.optString(k)); }
        org.json.JSONArray missing = new org.json.JSONArray();
        for (String key : new String[]{"bad", "unsure"}) {
            org.json.JSONArray a = j.optJSONArray(key);
            for (int k = 0; a != null && k < a.length(); k++) {
                org.json.JSONObject o = a.optJSONObject(k); if (o == null) continue;
                cpWhys.put(o.optString("c"), o.optString("why"));
                if (o.optString("why").startsWith("ما لقيته")) {
                    for (int q = 0; q < cpTargets.length(); q++) { org.json.JSONObject t = cpTargets.optJSONObject(q); if (t != null && t.optString("c").equals(o.optString("c"))) missing.put(t); }
                }
            }
        }
        String err = j.optString("err");
        if (aborted || err.contains("أوقفته")) { cpReport(null, -1, "⏹ أوقفته قبل ما يخلص"); return; }
        // not found in the list: the page opened afresh and those looked for once more
        if (missing.length() > 0 && !cpRetried && err.isEmpty()) {
            cpRetried = true;
            note("🔄 ما لقيت " + missing.length() + " — أفتح صفحة الكوبونات من جديد وأدوّر عليهم");
            cpTok = String.valueOf(System.currentTimeMillis());
            startCoupons("SP.cpDelete(" + missing + "," + org.json.JSONObject.quote(cpTok) + ")");
            return;
        }
        if (!err.isEmpty() && cpOk.isEmpty() && cpWhys.isEmpty()) { cpReport(null, -1, "⛔ " + err); return; }
        // the truth: the list read again from the top
        note("🔎 خلص الحذف — أقرأ القائمة من جديد عشان أتأكد");
        Bubble.progress(96, "يتأكد من القائمة");
        cpVerifying = true;
        startCoupons("SP.readCoupons(5000)");
    }

    /** rows = the list after the deleting (null: it couldn't be read). */
    private void cpVerified(org.json.JSONArray rows, boolean complete, int total, String err) {
        cpVerifying = false;
        if (rows == null) { cpReport(null, -1, "⚠️ ما قدرت أقرأ القائمة بعد الحذف" + (err.isEmpty() ? "" : " (" + err + ")")); return; }
        Coupons.save(this, rows, complete, total);
        // a read that is not whole proves nothing about a coupon it did not show: left is not told then, and only what Salla said it deleted counts
        cpReport(rows, complete ? rows.length() : -1, complete ? "" : "⚠️ القراءة بعد الحذف ناقصة" + (err.isEmpty() ? "" : ": " + err));
    }

    /** after = Salla's list after the job (null = not read: then what the page said as it went). */
    private void cpReport(org.json.JSONArray after, int left, String why) {
        if (cpTargets == null) return;
        org.json.JSONArray targets = cpTargets;
        cpTargets = null; cpVerifying = false; pendingCoupons = null;
        root.removeCallbacks(couponsLate);
        endRun();
        java.util.List<String> gone = new java.util.ArrayList<>(), stay = new java.util.ArrayList<>();
        for (int k = 0; k < targets.length(); k++) {
            org.json.JSONObject t = targets.optJSONObject(k);
            if (t == null) continue;
            String code = t.optString("c");
            boolean deleted = after != null ? !Coupons.has(after, code, t.optString("id")) && (left >= 0 || cpOk.contains(code)) : cpOk.contains(code);
            if (deleted) gone.add(code);
            else stay.add(code + " — " + (cpWhys.containsKey(code) ? cpWhys.get(code) : after != null && cpOk.contains(code) ? "سلة قالت انحذف بس هو باقي في القائمة" : after != null && left < 0 ? "ما تأكدت منه" : "ما وصله الدور"));
        }
        StringBuilder t = new StringBuilder("🗑 *حذف الكوبونات — " + Stores.activeName(this) + "*\n");
        if (!why.isEmpty()) t.append(why).append('\n');
        t.append("\n✅ انحذف: ").append(gone.size()).append(" من ").append(targets.length());
        if (!stay.isEmpty()) {
            t.append("\n⛔ ما انحذف: ").append(stay.size());
            for (int k = 0; k < stay.size() && k < 40; k++) t.append("\n").append(Coupons.RTL).append("• ").append(stay.get(k));
            if (stay.size() > 40) t.append("\n… و").append(stay.size() - 40).append(" غيرها");
        }
        if (left >= 0) t.append("\n\n🎁 الباقي في المتجر الحين: ").append(left).append(" كوبون").append(after != null && after.length() > 0 ? " (" + Coupons.statesLine(after) + ")" : "");
        else t.append("\n\n(الأرقام حسب اللي قالته سلة وقت الحذف — افتح «الكوبونات» واقرأها من جديد للتأكد)");
        if (!gone.isEmpty()) {
            t.append("\n\nاللي انحذف:");
            for (int k = 0; k < gone.size() && k < 80; k++) t.append("\n").append(Coupons.RTL).append("• ").append(gone.get(k));
            if (gone.size() > 80) t.append("\n… و").append(gone.size() - 80).append(" غيرها");
        }
        // (the log gets the counts only: the codes stay on the phone)
        note("🗑 حذف الكوبونات: انحذف " + gone.size() + " من " + targets.length() + (stay.isEmpty() ? "" : " — ما انحذف " + stay.size()) + (left >= 0 ? " — الباقي " + left : "") + (why.isEmpty() ? "" : " — " + why));
        Bubble.progress(stay.isEmpty() && why.isEmpty() ? 100 : -1, "حذف الكوبونات: " + gone.size() + "/" + targets.length());
        cpOk.clear(); cpWhys.clear();
        toolsRun = false;
        ResultActivity.show(this, "🗑 حذف الكوبونات", t.toString());
    }

    // ---- ➕ a new coupon (17.79): Salla's «كوبون مخصص» form filled by the page, saved only when it holds what he saw; then the list read for the truth
    static final String COUPON_NEW = "https://s.salla.sa/marketing/coupons/new?template_id=custom_coupon";
    private org.json.JSONObject cpNew;          // the coupon he saw in the summary (+ who / phone / msg for a customer's)
    private String cpNewTok = "", cpNewCode = "", cpNewSaid = "", cpNewRemote;
    private boolean cpNewPressed, cpNewVerifying, cpNewDry, cpNewRefused, cpNewClear, cpNewWasAbsent;

    private void cpNewDone(String tok, String json) {
        if (cpNew == null || tok == null || tok.isEmpty() || !cpNewTok.equals(tok)) return;
        cpNewTok = "";                          // once: the page and the page's own loading may both tell of the same end
        root.removeCallbacks(couponsLate); pendingCoupons = null;
        org.json.JSONObject j;
        try { j = new org.json.JSONObject(json); } catch (Exception e) { j = new org.json.JSONObject(); }
        String err = j.optString("err"), said = j.optString("said");
        boolean pressed = j.optBoolean("pressed") || cpNewPressed;
        if (!j.optString("code").isEmpty()) cpNewCode = j.optString("code");
        if (cpNewDry) {
            // the trial from the chat: what the form held, the code masked; nothing was saved
            endRun(); toolsRun = false;
            org.json.JSONObject seen = j.optJSONObject("seen");
            String head = (j.optBoolean("ok") ? "✅ النموذج انعبّى مطابق — ما انحفظ شي" : "⛔ " + (err.isEmpty() ? "ما كمل" : err)) + (pressed ? "\n⚠️ انضغط حفظ!" : "");
            note(head.replace('\n', ' '));
            LogSync.put(this, LogSync.path(this, System.currentTimeMillis(), "كوبون", cpNewRemote == null ? "" : cpNewRemote),
                    "🧪 تجربة نموذج كوبون — أمر " + cpNewRemote + " — نسخة " + verName() + " — 🏪 " + Stores.activeName(this) + "\n\n" + head + "\n" + (seen == null ? "" : seen.toString()) + "\n\n===== السجل =====\n" + lines);
            Bubble.progress(j.optBoolean("ok") ? 100 : -1, "تجربة كوبون");
            cpNew = null;
            return;
        }
        if (!pressed) { cpNewEnd(null, false, aborted || err.contains("أوقفته") ? "⏹ أوقفته قبل الحفظ — ما انضاف شي" : "⛔ " + (err.isEmpty() ? "ما كمل — ما انضاف شي" : err)); return; }
        // save was pressed: whatever the page said, Salla's own list tells whether the coupon is there
        cpNewSaid = !err.isEmpty() ? err : said;
        cpNewRefused = err.startsWith("سلة ما قبلت");
        cpNewClear = j.optBoolean("ok") && err.isEmpty();     // it left the form, or said a word of success
        note("🔎 أقرأ قائمة الكوبونات عشان أتأكد إنه انضاف");
        Bubble.progress(80, "يتأكد من الكوبون");
        cpNewVerifying = true;
        startCoupons("SP.readCoupons(5000)");
    }

    /** rows = Salla's list after the save (null: it couldn't be read). */
    private void cpNewVerified(org.json.JSONArray rows, boolean complete, String err) {
        cpNewVerifying = false;
        org.json.JSONObject found = rows == null ? null : Coupons.find(rows, cpNewCode);
        // a coupon with this code in the list is the new one only if Salla did not refuse the save, and (it said so, or the code
        // was known not to be there before, or it holds the discount asked for) — an old coupon may have had the same code
        String want = cpNew == null ? "" : cpNew.optString("a") + ("fixed".equals(cpNew.optString("t")) ? "" : "%");
        boolean same = found != null && found.optString("a").replaceAll("\\s", "").equals(want);
        if (found != null && cpNewRefused) cpNewEnd(null, false, "⛔ ما انضاف — وفيه كوبون بنفس الرمز موجود في المتجر من قبل");
        else if (found != null && (cpNewClear || cpNewWasAbsent || same)) cpNewEnd(found, true, "");
        else if (found != null) cpNewEnd(null, false, "⚠️ ضغطت «حفظ» وفيه كوبون بهذا الرمز في سلة، بس خصمه غير اللي طلبته — راجعه في سلة قبل ما ترسله لأحد");
        else if (rows == null || !complete) cpNewEnd(null, false, "⚠️ ضغطت «حفظ» بس ما قدرت أتأكد من قائمة سلة" + (err.isEmpty() ? "" : " (" + err + ")") + " — افتح «الكوبونات» واقرأها قبل ما تعيد المحاولة");
        else cpNewEnd(null, false, "⛔ الكوبون مو موجود في قائمة سلة — ما انضاف");
    }

    /** found = the coupon as Salla's list shows it now (null: not there, or not known). */
    private void cpNewEnd(org.json.JSONObject found, boolean ok, String why) {
        if (cpNew == null) return;
        org.json.JSONObject sp = cpNew;
        cpNew = null; cpNewVerifying = false; cpNewTok = ""; pendingCoupons = null;
        root.removeCallbacks(couponsLate);
        endRun();
        String code = found != null ? found.optString("c") : cpNewCode, phone = sp.optString("phone"), msg = sp.optString("msg");
        StringBuilder t = new StringBuilder((ok ? "✅ *انضاف الكوبون — " : "➕ *كوبون جديد — ") + Stores.activeName(this) + "*\n");
        if (!why.isEmpty()) t.append(why).append('\n');
        if (!cpNewSaid.isEmpty() && !why.contains(cpNewSaid)) t.append(ok ? "(سلة قالت: " : "").append(cpNewSaid).append(ok ? ")" : "").append('\n');
        if (ok) {
            t.append("\nالرمز: ").append(code);
            t.append("\nالخصم: ").append(Coupons.amount(found));
            t.append("\nالحالة: ").append(Coupons.state(found));
            String e = found.optString("e").trim();
            t.append("\nينتهي: ").append(e.isEmpty() || e.equals("-") ? "—" : e);
            if (sp.optInt("lim") > 0) t.append("\nمرات الاستخدام: ").append(sp.optInt("lim"));
            if (sp.optInt("per") > 0) t.append("\nللعميل الواحد: ").append(sp.optInt("per"));
            if (sp.optInt("min") > 0) t.append("\nأقل طلب: ").append(sp.optInt("min")).append(" ر.س");
            if (sp.optInt("max") > 0) t.append("\nأقصى خصم: ").append(sp.optInt("max")).append(" ر.س");
        }
        boolean chat = ok && !phone.isEmpty() && !msg.isEmpty();
        if (chat) {
            if (!code.equals(sp.optString("c"))) msg = msg.replace(sp.optString("c"), code);      // (Salla may write the code in its own letters)
            t.append("\n\n👤 ").append(sp.optString("who")).append(" — ").append(phone).append("\n📲 فتحت لك محادثته والرسالة مكتوبة — اضغط إرسال.\n\n").append(msg);
        }
        // (the log gets no code, no name, no number: they stay on the phone)
        note((ok ? "✅ انضاف الكوبون " : "⛔ الكوبون ما انضاف ") + Coupons.mask(code) + (why.isEmpty() ? "" : " — " + why.replace(code, Coupons.mask(code))) + (chat ? " — محادثة العميل" : ""));
        Bubble.progress(ok ? 100 : -1, ok ? "انضاف الكوبون" : "الكوبون ما انضاف");
        cpNewSaid = "";
        toolsRun = false;
        ResultActivity.show(this, "➕ كوبون جديد", t.toString());
        if (chat) { final String m = msg; root.postDelayed(() -> { if (!Follow.openChat(this, phone, m)) note("⚠️ ما قدرت أفتح الواتساب"); }, 900); }
    }

    // ------------------------------------------------------------------ 🔭 a page explored from the chat (17.74)
    private String pendingExplore, explorePath, exploreId;

    private void maybeRunExplore(String url) {
        if (pendingExplore == null || url == null || !url.contains("s.salla.sa")) return;
        String want = explorePath == null ? "" : explorePath.replaceAll("[?#].*$", "");
        if (!want.isEmpty() && !url.contains("/" + want)) {
            // another page finished first (the one this screen opens with, or a redirect): a little patience, then whatever is up is read
            final String call0 = pendingExplore;
            root.postDelayed(() -> { if (call0.equals(pendingExplore)) fireExplore(web.getUrl()); }, 9000);
            return;
        }
        fireExplore(url);
    }

    private void fireExplore(String url) {
        if (pendingExplore == null) return;
        String call = pendingExplore;
        pendingExplore = null;
        startRun();
        note("🔭 الصفحة: " + url);
        web.postDelayed(() -> run(call), 2500);
    }

    private final Runnable exploreTimeout = new Runnable() {
        @Override public void run() {
            if (explorePath == null) return;
            // still talking (each step says so): more time
            if (System.currentTimeMillis() - lastSign < 120_000L) { root.postDelayed(this, 30_000L); return; }
            exploreDone("⛔ الصفحة ما ردّت خلال دقيقتين (يمكن انتقلت لصفحة ثانية أو ما فتحت) — آخر رابط: " + (web == null ? "" : web.getUrl()));
        }
    };

    private void exploreDone(String text) {
        if (explorePath == null) return;
        root.removeCallbacks(exploreTimeout);
        String head = "🔭 استكشاف «" + explorePath + "» — أمر " + exploreId + " — نسخة " + verName() + " — 🏪 " + Stores.activeName(this) + "\n\n";
        LogSync.put(this, LogSync.path(this, System.currentTimeMillis(), "استكشاف", exploreId == null ? explorePath : exploreId), head + text);
        note("🔭 خلص الاستكشاف (" + text.length() + " حرف)" + (text.startsWith("⛔") ? " — " + text : ""));
        explorePath = null; pendingExplore = null;
        Bubble.progress(text.startsWith("⛔") ? -1 : 100, "استكشاف");
        endRun();
    }

    // ------------------------------------------------------------------ 🧠 the order page won't close: learn its ✕ once, then go on
    private boolean closeHealing;
    private long closeHealAskedAt;

    private void healClose() {
        boolean tried = System.currentTimeMillis() - closeHealAskedAt < 30 * 60_000L; // once in half an hour, not every order
        if (!Brain.ready(this) || tried || closeHealing) { trackResume("🔄 صفحة الطلب ما تسكّرت", true); return; }
        closeHealing = true; closeHealAskedAt = System.currentTimeMillis();
        note("🧠 صفحة الطلب ما تسكّرت — أسأل الذكاء وين زر الإغلاق");
        root.postDelayed(healTimeout, 30000);
        web.evaluateJavascript("SP.outlineDialog()", v -> {
            String list;
            try { list = String.valueOf(new org.json.JSONTokener(v).nextValue()); } catch (Exception e) { list = "[]"; }
            final String outline = list;
            if (outline.length() < 5) { healOver("ما قريت أزرار الصفحة"); return; }
            new Thread(() -> {
                String[] err = new String[1];
                String r = Brain.ask(this, "An order-details dialog is open on the Salla merchant dashboard (Arabic, RTL) and must be CLOSED without changing anything. Below are its clickable elements: i, sel, text, label (aria-label/title), html (start of inner HTML), x, y, w (position/size in px). Pick the element that only closes/dismisses the dialog (usually a small X icon with no text near the top corner). NEVER pick anything that deletes, cancels, pays, prints, issues, edits or confirms. Reply JSON only: {\"i\": number or -1, \"why\": \"short Arabic\"}.", outline, 150, err);
                org.json.JSONObject a = Brain.json(r);
                runOnUiThread(() -> {
                    if (!closeHealing) return;
                    int k = a == null ? -1 : a.optInt("i", -1);
                    String sel = null;
                    try { org.json.JSONArray o = new org.json.JSONArray(outline); for (int x = 0; x < o.length(); x++) if (o.getJSONObject(x).optInt("i") == k) sel = o.getJSONObject(x).optString("sel"); } catch (Exception ignored) {}
                    if (sel == null || sel.isEmpty()) { healOver("الذكاء ما عرف" + (err[0] == null ? "" : " (" + err[0] + ")")); return; }
                    note("🧠 الذكاء يقول: " + (a.optString("why").isEmpty() ? sel : a.optString("why")) + " — أجربه");
                    run("SP.tryCloseRun(" + org.json.JSONObject.quote(sel) + ")");
                });
            }).start();
        });
    }

    private final Runnable healTimeout = () -> { if (closeHealing) healOver("أخذ وقت طويل"); };

    private void healed(String step, String sel, String result) {
        if (!"close".equals(step) || !closeHealing) return;
        if ("closed".equals(result)) { Brain.learn(this, "close", sel); note("🧠 تعلمت زر إغلاق صفحة الطلب — المرة الجاية أستخدمه على طول"); healOver(null); }
        else healOver("ضغطته وما تسكّرت (" + result + ")");
    }

    private void healOver(String fail) {
        closeHealing = false;
        root.removeCallbacks(healTimeout);
        if (fail != null) note("🧠 " + fail);
        if (trackJob != null) trackResume("🔄 صفحة الطلب ما تسكّرت", true);
    }

    private void couriersDone(String json) {
        endRun();
        Bubble.progress(100, "شركات الشحن");
        String msg;
        try {
            org.json.JSONObject j = new org.json.JSONObject(json);
            org.json.JSONArray a = j.optJSONArray("list"), keep = new org.json.JSONArray();
            StringBuilder n = new StringBuilder();
            if (a != null) for (int k = 0; k < a.length(); k++) {
                org.json.JSONObject o = a.optJSONObject(k);
                if (o == null || o.optString("name").isEmpty()) continue;
                // a refresh without ids doesn't lose an id learned before
                if (o.optString("id").isEmpty()) {
                    org.json.JSONArray old = ToolsActivity.couriers(this);
                    for (int m = 0; m < old.length(); m++) {
                        org.json.JSONObject x = old.optJSONObject(m);
                        if (x != null && !x.optString("id").isEmpty() && ToolsActivity.looseName(x.optString("name")).equals(ToolsActivity.looseName(o.optString("name")))) { o.put("id", x.optString("id")); break; }
                    }
                }
                keep.put(o); n.append("\n• ").append(o.optString("name")).append(o.optString("id").isEmpty() ? " (بالاسم)" : "");
            }
            if (keep.length() > 0) {
                Order.prefs(this).edit().putString("couriers", keep.toString()).apply();
                msg = "🚚 *شركات الشحن — " + Stores.activeName(this) + "*" + n;
            } else msg = "⛔ " + (j.optString("err").isEmpty() ? "ما قدرت أقرأ أرقام الشركات" : j.optString("err"));
        } catch (Exception e) { msg = "⛔ " + e.getMessage(); }
        note(msg);
        if (toolsRun) { toolsRun = false; ResultActivity.show(this, "🚚 شركات الشحن", msg); }
    }

    private void labelsDone(String ok, String none, String bad) {
        labelsBatch = false; labelWanted = false;
        endRun();
        Bubble.progress(100, "البوليصات");
        StringBuilder t = new StringBuilder("🖨️ البوليصات: ✅ ").append(count(ok)).append(" في الملف");
        if (count(ok) > 0) t.append("\n✅ ").append(joinNos(ok));
        if (count(none) > 0) t.append("\n⛔ ما هي صادرة: ").append(joinNos(none));
        try { org.json.JSONArray b = new org.json.JSONArray(bad); for (int k = 0; k < b.length(); k++) t.append("\n⚠️ ").append(b.optString(k)); } catch (Exception ignored) {}
        final String sum = t.toString();
        note(sum);
        final java.util.List<java.io.File> fs = new java.util.ArrayList<>(batchFiles);
        batchFiles.clear();
        if (fs.isEmpty()) { NoticeActivity.show(this, "🖨️ البوليصات", sum); return; }
        note("📄 يجمع " + fs.size() + " بوليصة في ملف واحد…");
        final java.io.File out = new java.io.File(Waybill.dir(this), "labels-" + new java.text.SimpleDateFormat("MM-dd-HHmm", java.util.Locale.US).format(new java.util.Date()) + ".pdf");
        new Thread(() -> {
            String err = null;
            try { mergePdfs(fs, out); } catch (Throwable e) { err = String.valueOf(e.getMessage()); }
            final String e2 = err;
            runOnUiThread(() -> {
                if (e2 != null) { NoticeActivity.show(this, "🖨️ البوليصات", sum + "\n\n⛔ ما قدرت أجمعها في ملف: " + e2); return; }
                note("✅ الملف جاهز (" + (out.length() / 1024) + " ك.ب)");
                String staff = Store.staffPhone(this);
                boolean sent = !staff.isEmpty() && Bubble.sendToStaff(staff, sum, java.util.Collections.singletonList(out), null);
                if (!sent) { viewPdf(out); NoticeActivity.show(this, "🖨️ البوليصات", sum + (staff.isEmpty() ? "\n\n(ما فيه رقم للأوراق في ⚙️ إعدادات متجري — فتحت الملف هنا)" : "")); }
            });
        }).start();
    }

    /** Several PDFs → one (each page drawn at print quality). */
    static void mergePdfs(java.util.List<java.io.File> in, java.io.File out) throws Exception {
        android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
        int pn = 0;
        try {
            for (java.io.File f : in) {
                android.os.ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
                android.graphics.pdf.PdfRenderer r = new android.graphics.pdf.PdfRenderer(pfd);
                try {
                    for (int k = 0; k < r.getPageCount(); k++) {
                        android.graphics.pdf.PdfRenderer.Page p = r.openPage(k);
                        try {
                            int w = p.getWidth(), h = p.getHeight();
                            float sc = 3f;
                            Bitmap bm = Bitmap.createBitmap(Math.round(w * sc), Math.round(h * sc), Bitmap.Config.ARGB_8888);
                            bm.eraseColor(android.graphics.Color.WHITE);
                            p.render(bm, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                            android.graphics.pdf.PdfDocument.Page np = doc.startPage(new android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, ++pn).create());
                            np.getCanvas().drawBitmap(bm, null, new android.graphics.Rect(0, 0, w, h), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                            doc.finishPage(np);
                            bm.recycle();
                        } finally { p.close(); }
                    }
                } finally { r.close(); pfd.close(); }
            }
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(out)) { doc.writeTo(o); }
        } finally { doc.close(); }
    }

    private void labelReady(java.io.File f) {
        labelArmedNo = null;
        note("✅ البوليصة PDF جاهزة (" + (f.length() / 1024) + " ك.ب)");
        if (labelsBatch) { labelDone = true; batchFiles.add(f); run("window.__lblDone=1"); return; }
        if (rvNos != null && (rvMode == RV_ISSUE || rvMode == RV_PRINT)) {
            // no invoice in this job: the label file is the order's whole part
            labelDone = true; labelFile = null; labelWanted = false;
            String no = rvNos.get(rvIdx - 1);
            rvFiles.add(f); rvOk.add("#" + no); note("✅ #" + no + " — البوليصة");
            if (rvMode == RV_ISSUE) Report.label(this, no);
            rvNext();
            return;
        }
        if (!labelWanted) { viewPdf(f); return; } // he pressed «طباعة» himself: just open it
        labelFile = f;
        labelDone = true;
        if (heldInvoice != null) { java.io.File inv = heldInvoice; heldInvoice = null; sendInvoice(inv); }
    }

    private String fileName() {
        String no = labelArmedNo != null && !labelArmedNo.isEmpty() ? labelArmedNo : String.valueOf(System.currentTimeMillis() / 1000);
        return "label-" + no + ".pdf";
    }

    /** A file Salla opened (new window / download): fetched with his login; a PDF is kept, a page is printed to PDF. */
    private void fileUrl(String url) {
        if (url == null || url.isEmpty()) return;
        note("📥 فتح ملف: " + (url.length() > 90 ? url.substring(0, 90) + "…" : url));
        if (url.startsWith("blob:") || url.startsWith("data:")) return; // the page's own catcher reads those
        final java.io.File out = new java.io.File(Waybill.dir(this), fileName());
        final String cookies = Stores.cookies(SallaWebActivity.this).getCookie(url);
        final String ua = web.getSettings().getUserAgentString();
        new Thread(() -> {
            try {
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                h.setInstanceFollowRedirects(true);
                h.setConnectTimeout(20000); h.setReadTimeout(40000);
                if (cookies != null) h.setRequestProperty("Cookie", cookies);
                h.setRequestProperty("User-Agent", ua);
                int code = h.getResponseCode();
                String type = String.valueOf(h.getContentType());
                byte[] b;
                try (java.io.InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream()) {
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192]; int n;
                    while (in != null && (n = in.read(buf)) > 0) o.write(buf, 0, n);
                    b = o.toByteArray();
                }
                boolean pdf = b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F';
                if (pdf) {
                    try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) { fo.write(b); }
                    runOnUiThread(() -> labelReady(out));
                } else if (code < 400 && type.contains("html")) {
                    runOnUiThread(() -> pageToPdf(url, out));
                } else runOnUiThread(() -> fileFailed("الملف ما هو PDF (" + code + " " + type + ")"));
            } catch (Exception e) { runOnUiThread(() -> fileFailed("ما قدر يحمّل الملف: " + e.getMessage())); }
        }).start();
    }

    private void fileData(String b64, String mime) {
        try {
            byte[] b = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            boolean pdf = b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F';
            if (!pdf) { fileFailed("الملف ما هو PDF (" + mime + ")"); return; }
            java.io.File out = new java.io.File(Waybill.dir(this), fileName());
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) { fo.write(b); }
            labelReady(out);
        } catch (Exception e) { labelFailed("ما قدر يحفظ الملف: " + e.getMessage()); }
    }

    private WebView labelWeb;
    /** The label as a web page: printed to a PDF like the invoice. */
    private void pageToPdf(String url, java.io.File out) {
        note("📄 البوليصة صفحة — أطبعها PDF…");
        if (labelWeb != null) { root.removeView(labelWeb); labelWeb.destroy(); }
        labelWeb = new WebView(this);
        Stores.attach(this, labelWeb);
        labelWeb.getSettings().setJavaScriptEnabled(true);
        labelWeb.getSettings().setDomStorageEnabled(true);
        Stores.cookies(SallaWebActivity.this).setAcceptThirdPartyCookies(labelWeb, true);
        root.addView(labelWeb, new LinearLayout.LayoutParams(1, 1));
        final boolean[] once = {false};
        labelWeb.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String u) {
                if (once[0]) return;
                once[0] = true;
                v.postDelayed(() -> {
                    android.print.PrintAttributes a = new android.print.PrintAttributes.Builder()
                            .setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4)
                            .setResolution(new android.print.PrintAttributes.Resolution("pdf", "pdf", 600, 600))
                            .setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS).build();
                    try {
                        android.print.PdfPrint.write(v.createPrintDocumentAdapter("label"), a, out, new android.print.PdfPrint.Done() {
                            @Override public void stage(String st) {}
                            @Override public void ok(java.io.File f) { runOnUiThread(() -> labelReady(f)); }
                            @Override public void fail(String why) { runOnUiThread(() -> fileFailed("طباعة البوليصة فشلت: " + why)); }
                        });
                    } catch (Throwable e) { fileFailed("طباعة البوليصة فشلت: " + e); }
                }, 2000);
            }
        });
        labelWeb.loadUrl(url);
    }

    /** «تم إضافة طلبك…» then the invoice PDF to the customer, sent on their own (WhatsApp's send pressed by the bubble service). */
    // ------------------------------------------------------------------ a run keeps going outside the app

    /** Started from the bubble with «keep going outside»: back to WhatsApp at once, the page runs in the see-through window. */
    private void goBack() {
        running = true;
        Bubble.halt = false;
        Bubble.progress(0, "يفتح سلة");
        root.postDelayed(() -> { try { moveTaskToBack(true); } catch (Exception ignored) {} }, 350);
    }

    // 🐕 the page went silent mid-run (Salla reloaded it, or it hangs): stopped by itself after 2.5 minutes, not forever
    private volatile long lastSign;
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (trackJob != null) { trackCheck(); root.postDelayed(this, 15000); return; }
            if (System.currentTimeMillis() - lastSign > 150_000L) {
                aborted = true; pending = null; orderId = 0; invDone = true; labelArmedNo = null;
                SallaWebActivity.this.run("window.__abort=1");
                note("⛔ الصفحة سكتت دقيقتين ونص — وقّفت الشغل بنفسي (اللي قبلها في السجل)");
                Bubble.progress(-1, "وقف: الصفحة سكتت");
                endRun();
                if (prodTargets != null) prodReport(null, -1, "⛔ صفحة سلة سكتت — وقّفت");
                if (rvNos != null) rvEnd("⛔ صفحة سلة سكتت — وقّفت");
                if (cpTargets != null) cpReport(null, -1, "⛔ صفحة سلة سكتت — وقّفت");
                else if (cpNew != null) { if (cpNewDry) { cpNewDone(cpNewTok, "{\"err\":\"صفحة سلة سكتت\"}"); cpNew = null; } else cpNewEnd(null, false, cpNewPressed ? "⚠️ ضغطت «حفظ» وصفحة سلة سكتت — افتح «الكوبونات» واقرأها قبل ما تعيد المحاولة" : "⛔ صفحة سلة سكتت — ما انضاف شي"); }
                else if (couponsScreen || couponsQuiet) couponsShow(new org.json.JSONArray(), false, false, -1, "صفحة سلة سكتت — وقّفت");
                return;
            }
            root.postDelayed(this, 15000);
        }
    };

    private long runEndedAt;
    private void startRun() {
        // one clock for the whole job (list → tracking → courier): a new one only after a real pause
        if (!running && (runEndedAt == 0 || System.currentTimeMillis() - runEndedAt > 20_000L)) Bubble.clockAt = System.currentTimeMillis();
        running = true;
        lastSign = System.currentTimeMillis();
        root.removeCallbacks(watch); root.postDelayed(watch, 15000);
        Bubble.halt = false;
        RunService.start(this, "يكمل حتى لو طلعت من التطبيق — لا تقفله");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 9);
        root.removeCallbacks(endRunLater);
        root.postDelayed(endRunLater, 5 * 60_000L);
    }
    private final Runnable endRunLater = this::endRun;
    private boolean running, floating;
    /** an order (or any run) going on right now */
    static boolean busy() { SallaWebActivity a = live; return a != null && a.running; }
    private void endRun() {
        if (running) runEndedAt = System.currentTimeMillis();
        running = false;
        RunService.stop(this);
        // the page stays up a minute more (the invoice and label are still being made), then back to its screen
        if (floating) { root.removeCallbacks(unfloatLater); root.postDelayed(unfloatLater, 60_000L); }
    }
    private final Runnable unfloatLater = () -> unfloat();

    /** He left the app mid-order: the whole page moves into an invisible window above the other apps, so it keeps going. */
    private void floatOut() {
        if (floating || !running || !Order.prefs(this).getBoolean("floatOn", true)) return;
        android.view.ViewGroup parent = (android.view.ViewGroup) root.getParent();
        if (parent == null) return;
        parent.removeView(root);
        if (Bubble.hold(root)) { floating = true; note("🪟 طلعت من التطبيق — سلة تكمل في الخلفية"); }
        else { setContentView(root); note("⚠️ الفقاعة مطفية — ما أقدر أكمل وأنت برا التطبيق بسرعة"); }
    }

    private void unfloat() {
        if (!floating) return;
        floating = false;
        Bubble.release(root);
        try { setContentView(root); } catch (Exception ignored) {}
    }

    /** International list: after WhatsApp, Salla's screen back in front (he watches the next order), then «then». */
    private void backToSalla(Runnable then) {
        if (!intlBatch) { then.run(); return; }
        try {
            startActivity(new Intent(this, SallaWebActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK));
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) am.moveTaskToFront(getTaskId(), 0);
            note("↩️ رجعت لشاشة سلة");
        } catch (Exception e) { note("↩️ ما قدرت أرجع لشاشة سلة: " + e); }
        root.postDelayed(then, 1500);
    }

    @Override protected void onStop() { super.onStop(); floatOut(); }
    @Override protected void onStart() { super.onStart(); root.removeCallbacks(unfloatLater); unfloat(); root.postDelayed(this::askCartSent, 600); }

    private void sendInvoice(java.io.File f) {
        if (intlBatch) { sendIntl(f); return; }
        if (rvNos != null) { rvInvoice(f); return; }
        endRun();
        if (aborted) { note("⏹ موقوف — ما أرسلت شيء"); return; }
        try { Bubble.progress(100, "#" + new org.json.JSONObject(invInfo == null ? "{}" : invInfo).optString("no")); } catch (Exception e) { Bubble.progress(100, ""); }
        String name = "", phone = "", total = "", no = "", link = "";
        boolean paid = true, cod = false;
        try {
            org.json.JSONObject j = new org.json.JSONObject(invInfo == null ? "{}" : invInfo);
            name = j.optString("name"); phone = j.optString("phone").replaceAll("\\D", ""); total = j.optString("total"); no = j.optString("no"); paid = j.optBoolean("paid", true); link = j.optString("link"); cod = j.optBoolean("cod");
        } catch (Exception ignored) {}
        java.io.File label = labelFile;
        labelFile = null; labelWanted = false;
        Report.total(this, no, total);
        if (label != null) Report.label(this, no);
        Runnable chain = intlChain(no);
        if (multi) {
            // one of «عدة طلبات»: the customer's messages as set, then the next order
            final Runnable next = multiNext();
            if (!Bubble.sendsAnything(this) && (label == null || !Bubble.sendsLabel(this))) { note("📨 الإرسال للعميل مطفي — للطلب اللي بعده"); next.run(); return; }
            if (phone.length() < 8 || total.isEmpty() || !Bubble.sendOrderToCustomer(name, phone, no, total, paid, f, label, link, cod, next)) { note("⚠️ ما انرسل للعميل — للطلب اللي بعده"); next.run(); }
            return;
        }
        if (!Bubble.sendsAnything(this) && (label == null || !Bubble.sendsLabel(this))) { note("📨 الإرسال للعميل كله مطفي — الطلب انشأ والفاتورة محفوظة في الجوال"); if (chain != null) chain.run(); return; }
        if (phone.length() < 8) { note("⛔ ما لقيت رقم العميل في الطلب — أفتح الفاتورة بس"); viewPdf(f); return; }
        if (total.isEmpty()) { note("⛔ ما انقرأ المبلغ — ما أرسلت شي للعميل (أفتح الفاتورة بس)"); viewPdf(f); return; }
        if (Bubble.sendOrderToCustomer(name, phone, no, total, paid, f, label, link, cod, chain)) {
            note("📤 يرسل للعميل +" + phone + (label != null && Bubble.sendsLabel(this) ? " (مع البوليصة)" : "") + " (يضغط إرسال بنفسه)");
            return;
        }
        if (!Order.prefs(this).getBoolean("sendInvoice", true)) { note("⚠️ خدمة الفقاعة مطفية — ما انرسل شي للعميل"); return; }
        // the bubble service is off: open WhatsApp with the PDF, he presses send
        note("⚠️ خدمة الفقاعة مطفية، فما أقدر أضغط إرسال — أفتح الواتساب والفاتورة جاهزة، اضغط إرسال بيدك");
        String pkg = Order.prefs(this).getString("waPkg", Bubble.WA);
        android.net.Uri u = Waybill.uri(f);
        Intent i = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("فاتورة", u));
        i.putExtra("jid", phone + "@s.whatsapp.net");
        i.setPackage(pkg);
        try { startActivity(i); }
        catch (Exception e) {
            try { i.setPackage(pkg.equals(Bubble.WA) ? Bubble.WAB : Bubble.WA); startActivity(i); }
            catch (Exception e2) { note("⛔ ما قدرت أفتح الواتساب — أفتح الملف بدلها"); viewPdf(f); }
        }
    }

    private void viewPdf(java.io.File f) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Waybill.uri(f), "application/pdf");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) { Toast.makeText(this, "ما فيه تطبيق يفتح PDF", Toast.LENGTH_LONG).show(); }
    }

    /** Test 5 on the open draft: no shipping, or a Saudi short address with SMSA and a shipping price. */
    private void testAddress() {
        String[] modes = {"لا يتطلب شحن", "شحن داخل المملكة (رمز مختصر + سمسا)"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 العنوان")
                .setItems(modes, (d, i) -> {
                    if (i == 0) {
                        newRunLog();
                        note("🧪 العنوان: لا يتطلب شحن");
                        run("SP.address('none','','')");
                        return;
                    }
                    android.content.SharedPreferences sp = getSharedPreferences("web", MODE_PRIVATE);
                    LinearLayout box = new LinearLayout(this);
                    box.setOrientation(LinearLayout.VERTICAL);
                    box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
                    android.widget.EditText code = new android.widget.EditText(this);
                    code.setHint("الرمز المختصر");
                    code.setText(sp.getString("testCode", "MERA6363"));
                    android.widget.EditText price = new android.widget.EditText(this);
                    price.setHint("سعر الشحن");
                    price.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    price.setText(sp.getString("testShip", "27"));
                    box.addView(code);
                    box.addView(price);
                    new android.app.AlertDialog.Builder(this)
                            .setTitle("الرمز المختصر وسعر الشحن")
                            .setView(box)
                            .setPositiveButton("جرّب", (d2, w) -> {
                                String c = code.getText().toString().trim(), pr = price.getText().toString().trim();
                                sp.edit().putString("testCode", c).putString("testShip", pr).apply();
                                newRunLog();
                                note("🧪 العنوان: " + c + " — شحن " + pr);
                                run("SP.address('ksa'," + org.json.JSONObject.quote(c) + "," + org.json.JSONObject.quote(pr) + ")");
                            })
                            .setNegativeButton("إلغاء", null)
                            .show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** Test 4 on the open draft: find the customer by phone, take them, save. */
    private void testCustomer() {
        android.widget.EditText num = new android.widget.EditText(this);
        num.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        num.setText(getSharedPreferences("web", MODE_PRIVATE).getString("testPhone", "599776340"));
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 رقم العميل")
                .setView(num)
                .setPositiveButton("جرّب", (d, w) -> {
                    String n = num.getText().toString().trim();
                    getSharedPreferences("web", MODE_PRIVATE).edit().putString("testPhone", n).apply();
                    newRunLog();
                    note("🧪 العميل: " + n);
                    run("SP.customer(" + org.json.JSONObject.quote(n) + ")");
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** The order's receipt picture (name, amount, phone), as base64 JPEG. */
    private String receiptB64(Order o) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(600, 400, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(b);
        cv.scale(600f / 900f, 400f / 600f); // drawn at 900×600, kept small for a quick upload
        cv.drawColor(0xFFFFFFFF);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(android.graphics.Paint.Align.RIGHT);
        p.setColor(0xFF004D5A);
        p.setTextSize(64);
        cv.drawText("إيصال تحويل بنكي", 860, 120, p);
        p.setColor(0xFF1B1B1B);
        p.setTextSize(48);
        cv.drawText(o.title(), 860, 230, p);
        cv.drawText(o.amount.isEmpty() ? "" : o.amount + " ريال", 860, 320, p);
        cv.drawText(o.phone, 860, 410, p);
        p.setTextSize(36);
        p.setColor(0xFF6E6A60);
        cv.drawText(new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date()), 860, 520, p);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, out);
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP);
    }

    /** A small test receipt picture, as base64 JPEG (nothing saved to the gallery). */
    private String receiptB64() {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(600, 400, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(b);
        cv.scale(600f / 900f, 400f / 600f); // drawn at 900×600, kept small for a quick upload
        cv.drawColor(0xFFFFFFFF);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(android.graphics.Paint.Align.RIGHT);
        p.setColor(0xFF004D5A);
        p.setTextSize(64);
        cv.drawText("إيصال تحويل بنكي", 860, 140, p);
        p.setColor(0xFF6E6A60);
        p.setTextSize(40);
        cv.drawText("تجربة المتصفح — " + new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date()), 860, 260, p);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, out);
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP);
    }

    /** Test 2 on the open draft: first product ×2, a second product at a price, save. */
    private void pickSecond() {
        java.util.List<Catalog.Product> all = Catalog.all(this);
        if (all.isEmpty()) { Toast.makeText(this, "اسحب منتجاتك من سلة أول («📦 منتجاتي»)", Toast.LENGTH_LONG).show(); return; }
        String last = getSharedPreferences("web", MODE_PRIVATE).getString("test2", "");
        String[] names = new String[all.size()];
        int sel = -1;
        for (int i = 0; i < names.length; i++) { names[i] = all.get(i).name; if (names[i].equals(last)) sel = i; }
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 المنتج الثاني؟")
                .setSingleChoiceItems(names, sel, (d, i) -> {
                    d.dismiss();
                    getSharedPreferences("web", MODE_PRIVATE).edit().putString("test2", names[i]).apply();
                    android.widget.EditText price = new android.widget.EditText(this);
                    price.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    price.setText("22");
                    new android.app.AlertDialog.Builder(this)
                            .setTitle("سعر «" + names[i] + "»")
                            .setView(price)
                            .setPositiveButton("جرّب", (d2, w) -> {
                                newRunLog();
                                note("🧪 المنتجات: الأول ×2 + «" + names[i] + "» بـ " + price.getText());
                                run("SP.products(" + org.json.JSONObject.quote(names[i]) + "," + org.json.JSONObject.quote(price.getText().toString().trim()) + ")");
                            })
                            .setNegativeButton("إلغاء", null)
                            .show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** Light test: «طلب جديد» → the product's button in Salla's list (made visible first) → wait for the draft. Times each part. */
    private void testNewOrder(String product) {
        newRunLog();
        note("🧪 طلب جديد + «" + product + "»");
        run("SP.test(" + org.json.JSONObject.quote(product) + ")");
    }

    @Override
    public void onBackPressed() {
        // a delete going on: Back never cuts it (a page back would stop it in the middle, with no report). With the bubble the screen
        // goes behind and the job carries on (⏹ stops it); without it the screen stays, as a page out of sight may stall
        if (running && (cpTargets != null || prodTargets != null)) {
            boolean behind = Bubble.on() && Order.prefs(this).getBoolean("floatOn", true);
            Toast.makeText(this, behind ? "الحذف مكمّل في الخلفية — ⏹ يوقفه" : "الحذف شغّال — انتظره يخلص", Toast.LENGTH_SHORT).show();
            if (behind) { try { moveTaskToBack(true); } catch (Exception ignored) {} }
            return;
        }
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Stores.cookies(SallaWebActivity.this).flush();
    }
}
