package com.aborazan.salla;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;

import static com.aborazan.salla.Ui.*;

/** Salla's merchant dashboard inside the app (you log in once), with the order's values one tap away. */
public class SallaActivity extends Activity {
    static final String HOME = "https://s.salla.sa/", ORDERS = "https://s.salla.sa/orders";
    private static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    private WebView web;
    private ProgressBar bar;
    private LinearLayout panel, chips;
    private TextView title;
    private Order order;
    private String mobileUa;
    private boolean wantNew;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(this, 4)));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        mobileUa = s.getUserAgentString();
        if (Order.prefs(this).getBoolean("desktop", false)) s.setUserAgentString(DESKTOP_UA);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); bar.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE); }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sc = u.getScheme() == null ? "" : u.getScheme();
                if (sc.equals("http") || sc.equals("https")) return false;
                return true; // ignore app links (intent://, market://) — stay in the dashboard
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                CookieManager.getInstance().flush();
                v.evaluateJavascript(JS_TRACK, null);
                if (wantNew && url != null && url.contains("/orders")) {
                    wantNew = false;
                    v.postDelayed(() -> clickNewOrder(false), 1500);
                }
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panel.setBackgroundColor(WHITE);
        panel.setElevation(dp(this, 8));
        panel.setPadding(dp(this, 8), dp(this, 6), dp(this, 8), dp(this, 8));
        root.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        long id = getIntent().getLongExtra("id", 0);
        order = id != 0 ? Order.get(this, id) : Order.current(this);
        wantNew = getIntent().getBooleanExtra("new", false);
        buildPanel();
        if (b != null) web.restoreState(b);
        else web.loadUrl(wantNew ? ORDERS : HOME);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        long id = i.getLongExtra("id", 0);
        if (id != 0) { order = Order.get(this, id); buildPanel(); }
        if (i.getBooleanExtra("new", false)) { wantNew = true; web.loadUrl(ORDERS); }
    }

    @Override
    protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }

    @Override
    public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    @Override
    protected void onPause() { super.onPause(); CookieManager.getInstance().flush(); }

    // ------------------------------------------------------------------ the bottom panel

    private void buildPanel() {
        panel.removeAllViews();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        title = tv(this, order == null ? "ما فيه طلب مختار" : "🧾 " + order.title(), 14, INK, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(act("➕ طلب جديد", TEAL, WHITE, v -> clickNewOrder(true)));
        top.addView(act("⚡ عبّي", GOLD, INK, v -> autoFill()));
        top.addView(act("⋮", PALE, INK, v -> more()));
        panel.addView(top);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        hs.addView(chips);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(this, 6);
        panel.addView(hs, hp);
        if (order != null)
            for (String[] c : order.chips(this)) {
                LinearLayout chip = new LinearLayout(this);
                chip.setOrientation(LinearLayout.VERTICAL);
                chip.setBackground(round(this, CREAM, 12));
                chip.setPadding(dp(this, 10), dp(this, 4), dp(this, 10), dp(this, 6));
                chip.addView(tv(this, c[0], 11, TEAL2, true));
                TextView val = tv(this, c[1].length() > 28 ? c[1].substring(0, 28) + "…" : c[1], 14, INK, false);
                val.setSingleLine(true);
                chip.addView(val);
                chip.setOnClickListener(v -> fillFocused(c[1]));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
                p.setMarginEnd(dp(this, 6));
                chips.addView(chip, p);
            }
        else chips.addView(tv(this, "شارك رسالة طلب من الواتساب عشان تطلع بياناته هنا.", 13, MUTED, false));
    }

    private TextView act(String s, int bg, int fg, View.OnClickListener l) {
        TextView t = tv(this, s, 13, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(this, bg, 10));
        t.setPadding(dp(this, 10), 0, dp(this, 10), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 36));
        p.setMarginStart(dp(this, 5));
        t.setLayoutParams(p);
        t.setOnClickListener(l);
        return t;
    }

    private void more() {
        boolean desk = Order.prefs(this).getBoolean("desktop", false);
        ArrayList<String> items = new ArrayList<>();
        items.add("📥 صفحة الطلبات");
        items.add("🏠 الرئيسية");
        items.add(order != null && order.done ? "↩️ الطلب غير مضاف" : "✅ تم إضافة الطلب");
        items.add("🔁 اختر طلب ثاني");
        items.add(desk ? "📱 عرض الجوال" : "🖥️ عرض الكمبيوتر");
        items.add("📄 أرسل نسخة الصفحة (للتطوير)");
        items.add("🔄 تحديث");
        new AlertDialog.Builder(this).setItems(items.toArray(new String[0]), (d, w) -> {
            switch (w) {
                case 0: web.loadUrl(ORDERS); break;
                case 1: web.loadUrl(HOME); break;
                case 2:
                    if (order != null) { order.done = !order.done; order.save(this); toast(order.done ? "✅ انحفظ إنه مضاف" : "رجع غير مضاف"); }
                    break;
                case 3: pickOrder(); break;
                case 4:
                    Order.prefs(this).edit().putBoolean("desktop", !desk).apply();
                    web.getSettings().setUserAgentString(!desk ? DESKTOP_UA : mobileUa);
                    web.reload();
                    break;
                case 5: dumpPage(); break;
                default: web.reload();
            }
        }).show();
    }

    private void pickOrder() {
        ArrayList<Order> all = Order.all(this);
        if (all.isEmpty()) { toast("ما فيه طلبات"); return; }
        String[] names = new String[all.size()];
        for (int i = 0; i < all.size(); i++) names[i] = (all.get(i).done ? "✅ " : "🕓 ") + all.get(i).title();
        new AlertDialog.Builder(this).setItems(names, (d, w) -> {
            order = all.get(w);
            Order.setCurrent(this, order.id);
            buildPanel();
        }).show();
    }

    // ------------------------------------------------------------------ talking to the page

    /** Remembers the last box you touched, so tapping a chip (which takes the focus away) still knows where to type. */
    private static final String JS_TRACK =
            "(function(){if(window.__tq)return;window.__tq=1;document.addEventListener('focusin',function(e){var t=e.target;"
            + "if(t&&(t.tagName=='INPUT'||t.tagName=='TEXTAREA'||t.isContentEditable))window.__last=t;},true);})();";

    /** Sets a value the way a person typing would, so Vue/React forms notice it. */
    private static final String JS_SET =
            "function __set(e,v){try{e.focus();}catch(x){}"
            + "if(e.isContentEditable){e.textContent=v;e.dispatchEvent(new Event('input',{bubbles:true}));return true;}"
            + "var pr=e.tagName=='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;"
            + "var d=Object.getOwnPropertyDescriptor(pr,'value');if(d&&d.set)d.set.call(e,v);else e.value=v;"
            + "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));"
            + "e.dispatchEvent(new KeyboardEvent('keyup',{bubbles:true}));return true;}";

    private void fillFocused(String value) {
        String js = "(function(){" + JS_SET
                + "var a=document.activeElement;var e=(a&&(a.tagName=='INPUT'||a.tagName=='TEXTAREA'||a.isContentEditable))?a:window.__last;"
                + "if(!e||!document.contains(e))return 'none';__set(e," + JSONObject.quote(value) + ");return 'ok';})()";
        web.evaluateJavascript(js, r -> {
            if (r != null && r.contains("ok")) toast("✓ " + value);
            else { copy(value); toast("اضغط الخانة في الصفحة أول، بعدين القيمة. (نسختها لك)"); }
        });
    }

    /** Fills every empty box whose label/placeholder says what it is. */
    private void autoFill() {
        if (order == null) { toast("ما فيه طلب"); return; }
        android.content.SharedPreferences p = Order.prefs(this);
        JSONObject v = new JSONObject();
        try {
            v.put("first", order.firstName()).put("last", order.lastName()).put("name", order.name)
                    .put("mobile", order.phone9()).put("city", order.city).put("district", order.district)
                    .put("short", order.shortAddr).put("street", order.district).put("notes", order.notes)
                    .put("product", p.getString("pName", "تيست")).put("price", p.getString("pPrice", "0"))
                    .put("weight", p.getString("pWeight", "1")).put("cost", p.getString("pCost", "0")).put("qty", "1");
        } catch (Exception ignored) {}
        String js = "(function(V){" + JS_SET
                + "function lab(e){var s=[e.name,e.id,e.placeholder,e.getAttribute('aria-label'),e.getAttribute('data-name')].join(' ');"
                + "if(e.id){var l=document.querySelector('label[for=\"'+e.id+'\"]');if(l)s+=' '+l.innerText;}"
                + "var p=e.closest('label');if(p)s+=' '+p.innerText;"
                + "var c=e.parentElement;for(var i=0;i<3&&c;i++,c=c.parentElement){var L=c.querySelector('label');if(L){s+=' '+L.innerText;break;}}"
                + "return s.toLowerCase();}"
                + "var R=[['short',/short|national|المختصر|الوطني/],['first',/first|الاسم الأول|الاسم الاول/],['last',/last|family|العائلة|العائله|الأخير/],"
                + "['mobile',/mobile|phone|جوال|الجوال|هاتف/],['city',/city|مدينة|المدينة/],['district',/district|الحي|حي /],"
                + "['street',/street|address|شارع|عنوان/],['weight',/weight|وزن/],['cost',/cost|تكلفة|التكلفة/],"
                + "['price',/price|سعر|السعر/],['qty',/qty|quantity|كمية|الكمية/],['product',/product|منتج|المنتج/],"
                + "['notes',/note|ملاحظ/],['name',/name|الاسم|اسم/]];"
                + "var n=0,F=document.querySelectorAll('input,textarea');"
                + "for(var i=0;i<F.length;i++){var e=F[i];var t=(e.type||'').toLowerCase();"
                + "if(['hidden','checkbox','radio','file','submit','button','password','date','search'].indexOf(t)>=0)continue;"
                + "if(e.offsetParent===null||e.disabled||e.readOnly||e.value)continue;var s=lab(e);"
                + "for(var j=0;j<R.length;j++){if(R[j][1].test(s)&&V[R[j][0]]){__set(e,V[R[j][0]]);n++;break;}}}"
                + "return n;})(" + v + ")";
        web.evaluateJavascript(js, r -> {
            int n = 0;
            try { n = Integer.parseInt(r.replace("\"", "").trim()); } catch (Exception ignored) {}
            toast(n > 0 ? "⚡ عبّيت " + n + " خانة، راجعها" : "ما لقيت خانات فاضية أعرفها. استخدم الأزرار تحت");
        });
    }

    /** Presses Salla's "add order" button, whatever page it's on. */
    private void clickNewOrder(boolean userAsked) {
        String js = "(function(){var W=['إضافة طلب','اضافة طلب','طلب جديد','إنشاء طلب','انشاء طلب','Add Order','New Order','Create Order'];"
                + "var E=document.querySelectorAll('a,button,[role=button]');"
                + "for(var i=0;i<E.length;i++){var t=(E[i].innerText||E[i].getAttribute('aria-label')||'').trim();"
                + "for(var j=0;j<W.length;j++)if(t.indexOf(W[j])>=0&&t.length<40){E[i].click();return 'ok';}}return 'none';})()";
        web.evaluateJavascript(js, r -> {
            if (r != null && r.contains("ok")) return;
            String url = web.getUrl() == null ? "" : web.getUrl();
            if (!url.contains("/orders")) { wantNew = true; web.loadUrl(ORDERS); }
            else if (userAsked) toast("ما لقيت زر إضافة طلب. إذا طالبك تسجيل الدخول سجّل، أو اضغطه بنفسك");
        });
    }

    /** The page's boxes and buttons as text — send it to Claude to make the auto-fill exact. */
    private void dumpPage() {
        String js = "(function(){var o=['URL: '+location.href,'TITLE: '+document.title,'--- FIELDS'];"
                + "var F=document.querySelectorAll('input,textarea,select');for(var i=0;i<F.length&&i<150;i++){var e=F[i];"
                + "var l='';if(e.id){var L=document.querySelector('label[for=\"'+e.id+'\"]');if(L)l=L.innerText;}"
                + "if(!l){var c=e.parentElement;for(var k=0;k<3&&c&&!l;k++,c=c.parentElement){var q=c.querySelector('label');if(q)l=q.innerText;}}"
                + "o.push([e.tagName,e.type||'',e.name||'','#'+(e.id||''),'ph='+(e.placeholder||''),'label='+l.replace(/\\s+/g,' ').slice(0,60),"
                + "'cls='+String(e.className).slice(0,60),e.offsetParent===null?'HIDDEN':'VISIBLE'].join(' | '));}"
                + "o.push('--- BUTTONS');var B=document.querySelectorAll('a,button,[role=button]');"
                + "for(var j=0;j<B.length&&j<200;j++){var t=(B[j].innerText||B[j].getAttribute('aria-label')||'').replace(/\\s+/g,' ').trim();"
                + "if(t)o.push(B[j].tagName+' | '+t.slice(0,60)+' | '+(B[j].getAttribute('href')||''));}"
                + "return o.join('\\n');})()";
        web.evaluateJavascript(js, r -> {
            String s;
            try { s = new org.json.JSONTokener(r).nextValue().toString(); } catch (Exception e) { s = String.valueOf(r); }
            copy(s);
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s);
            startActivity(Intent.createChooser(send, "أرسل نسخة الصفحة"));
        });
    }

    private void copy(String s) {
        try {
            ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(android.content.ClipData.newPlainText("salla", s));
        } catch (Exception ignored) {}
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
