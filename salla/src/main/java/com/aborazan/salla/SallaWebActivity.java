package com.aborazan.salla;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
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
    private TextView status, log;
    private final StringBuilder lines = new StringBuilder();

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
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
        row.addView(small("🔄", v -> web.loadUrl(HOME)));
        row.addView(small("🧪 طلب جديد", v -> testNewOrder()));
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
        web.addJavascriptInterface(new Bridge(), "Pilot");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView v, String url, Bitmap f) { showStatus(url, false); }
            @Override public void onPageFinished(WebView v, String url) { showStatus(url, true); CookieManager.getInstance().flush(); }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        web.loadUrl(HOME);
    }

    private View small(String text, View.OnClickListener l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        View b = button(this, text, PALE, INK, l);
        b.setLayoutParams(p);
        return b;
    }

    /** Logged in or not, from where Salla sent the page. */
    private void showStatus(String url, boolean done) {
        if (url == null) return;
        boolean login = url.contains("accounts.salla.sa") || url.contains("/login") || url.contains("/auth");
        if (login) status.setText("🔴 سجّل دخولك في سلة هنا (مرة وحدة، وتنحفظ)");
        else if (url.contains("salla.sa")) status.setText(done ? "🟢 مسجّل في سلة" : "⏳ يفتح…");
        else status.setText(done ? "🌐 " + url : "⏳ يفتح…");
    }

    private void note(String s) {
        lines.append(s).append('\n');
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
        @JavascriptInterface public void page(String s) { runOnUiThread(() -> copy("شكل الصفحة", s)); }
    }

    /** The page's buttons, fields and ids (and whether they are on screen), for building the steps. */
    private void dumpPage() {
        web.evaluateJavascript(
            "(function(){var o=['URL '+location.href];var seen=0;" +
            "document.querySelectorAll('button,a,input,textarea,select,[role=button],[role=radio],[role=tab],[id],label,h1,h2,h3').forEach(function(e){" +
            " if(seen>900)return;var r=e.getBoundingClientRect();var t=(e.innerText||e.value||e.getAttribute('aria-label')||e.placeholder||'').replace(/\\s+/g,' ').trim().slice(0,70);" +
            " var id=e.id?'#'+e.id:'';if(!t&&!id&&e.tagName!='INPUT')return;" +
            " var vis=(r.width>0&&r.height>0)?(r.top<innerHeight&&r.bottom>0?'👁':'↕'):'∅';" +
            " o.push(vis+' '+e.tagName.toLowerCase()+id+(e.type?'['+e.type+']':'')+(e.getAttribute('role')?'{'+e.getAttribute('role')+'}':'')+' @'+Math.round(r.top)+' «'+t+'»');seen++;});" +
            " Pilot.page(o.join('\\n'));})()", null);
    }

    /** Light test: «طلب جديد» → type the default product → pick it → wait for the draft. Times each part. */
    private void testNewOrder() {
        String product = Store.product(this);
        if (product.isEmpty()) { Toast.makeText(this, "حدد المنتج الافتراضي في الإعدادات أول", Toast.LENGTH_LONG).show(); return; }
        lines.setLength(0);
        note("🧪 طلب جديد + «" + product + "»");
        String p = product.replace("\\", "\\\\").replace("'", "\\'");
        web.evaluateJavascript(
            "(async function(){var T0=Date.now();function L(s){Pilot.log(((Date.now()-T0)/1000).toFixed(1)+'s '+s);}" +
            "function sleep(ms){return new Promise(function(r){setTimeout(r,ms)});}" +
            "function vis(e){var r=e.getBoundingClientRect();return r.width>0&&r.height>0;}" +
            "async function until(f,ms,what){var t=Date.now();while(Date.now()-t<ms){var x=f();if(x)return x;await sleep(150);}L('⛔ ما طلع: '+what);return null;}" +
            "function byText(w){var best=null;document.querySelectorAll('button,a,div,span,li,p').forEach(function(e){if(!vis(e))return;var t=(e.innerText||'').trim();if(t==w&&(!best||best.contains(e)))best=e;});return best;}" +
            "function setVal(el,v){var d=Object.getOwnPropertyDescriptor(el.tagName=='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype,'value');el.focus();d.set.call(el,v);el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}" +
            "try{" +
            " if(location.href.indexOf('/orders')<0){L('افتح صفحة الطلبات أول (🔄)');return;}" +
            " var add=await until(function(){var b=document.querySelector('#add-new button')||document.querySelector('#add-new');return b&&vis(b)?b:null;},8000,'زر طلب جديد');if(!add)return;" +
            " var before=[].slice.call(document.querySelectorAll('input')).filter(vis);" +
            " add.click();L('ضغط طلب جديد');" +
            " var box=await until(function(){var a=[].slice.call(document.querySelectorAll('input[type=text],input[type=search],input:not([type])')).filter(function(e){return vis(e)&&e.id!='resource-search'&&before.indexOf(e)<0;});return a[0];},10000,'خانة بحث المنتج');if(!box)return;" +
            " L('خانة البحث ظهرت');setVal(box,'" + p + "');L('كتب المنتج');" +
            " var item=await until(function(){return byText('" + p + "');},10000,'المنتج في النتائج');if(!item)return;" +
            " (item.closest('button,[role=button],a,li')||item).click();L('اختار المنتج');" +
            " var draft=await until(function(){return byText('مسح المسودة')&&byText('تعديل المنتجات')===null?byText('مسح المسودة'):(document.body.innerText.indexOf('تفاصيل الطلب')>=0&&byText('مسح المسودة'));},15000,'المسودة');" +
            " if(draft)L('✅ المسودة مفتوحة — المجموع '+((Date.now()-T0)/1000).toFixed(1)+' ثانية (ما انحفظ شي، امسحها لو تبي)');" +
            "}catch(e){L('⛔ '+e);}})()", null);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }
}
