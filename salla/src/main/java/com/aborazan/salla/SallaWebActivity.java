package com.aborazan.salla;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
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
        row.addView(small("🧪 طلب جديد", v -> pickProduct()));
        row.addView(small("🧪 المنتجات", v -> pickSecond()));
        row.addView(small("🧪 الدفع", v -> testPayment()));
        row.addView(small("🧪 العميل", v -> testCustomer()));
        row.addView(small("🧪 العنوان", v -> testAddress()));
        row.addView(small("🧪 إنشاء + فاتورة", v -> testCreate()));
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
        @JavascriptInterface public void invoice(String no, String id) { runOnUiThread(() -> makeInvoice(no, id)); }
    }

    /** The page's buttons, fields and ids (and whether they are on screen), for building the steps. */
    private void dumpPage() {
        note("📄 يقرأ الصفحة…");
        run("SP.dump()");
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
        web.evaluateJavascript(helpers + "\n;" + call, null);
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
        lines.setLength(0);
        note("🧪 الدفع: مدفوع كاملًا + تحويل بنكي + الحساب الأول + إيصال");
        run("SP.payment(" + org.json.JSONObject.quote(receiptB64()) + ")");
    }

    /** Test 6: create the open draft as an order (a real one — asks first), then its invoice as a PDF. */
    private void testCreate() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 إنشاء الطلب + الفاتورة")
                .setMessage("بينشئ طلب حقيقي من المسودة المفتوحة، ويطلع فاتورته PDF.\nلو الطلب منشأ من قبل: يطلع الفاتورة بس.")
                .setPositiveButton("جرّب", (d, w) -> {
                    lines.setLength(0);
                    note("🧪 إنشاء + فاتورة");
                    run("SP.create()");
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private WebView invWeb;

    /** Opens the order's invoice page in a hidden browser (same login) and prints it straight to a PDF. */
    private void makeInvoice(String no, String id) {
        final long t0 = System.currentTimeMillis();
        note("📄 يفتح الفاتورة في الخلفية…");
        if (invWeb != null) invWeb.destroy();
        invWeb = new WebView(this);
        invWeb.getSettings().setJavaScriptEnabled(true);
        invWeb.getSettings().setDomStorageEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(invWeb, true);
        final boolean[] done = {false};
        invWeb.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                if (done[0]) return;
                if (url.contains("accounts.salla.sa") || url.contains("/login")) { done[0] = true; note("⛔ الفاتورة طلبت تسجيل دخول"); return; }
                done[0] = true;
                v.postDelayed(() -> writeInvoice(v, no, t0), 1500);
            }
        });
        invWeb.loadUrl("https://s.salla.sa/orders/print-invoices?lng=ar&order_id=" + id);
    }

    private void writeInvoice(WebView v, String no, long t0) {
        java.io.File out = new java.io.File(Waybill.dir(this), "inv-" + no + ".pdf");
        android.print.PrintAttributes a = new android.print.PrintAttributes.Builder()
                .setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4)
                .setResolution(new android.print.PrintAttributes.Resolution("pdf", "pdf", 600, 600))
                .setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS)
                .build();
        android.print.PdfPrint.write(v.createPrintDocumentAdapter("inv-" + no), a, out, new android.print.PdfPrint.Done() {
            @Override public void ok(java.io.File f) {
                runOnUiThread(() -> {
                    note("✅ الفاتورة PDF جاهزة (" + (f.length() / 1024) + " ك.ب) — " + String.format(java.util.Locale.ROOT, "%.1f", (System.currentTimeMillis() - t0) / 1000.0) + " ثانية");
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(Waybill.uri(f), "application/pdf");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(i);
                    } catch (Exception e) { Toast.makeText(SallaWebActivity.this, "ما فيه تطبيق يفتح PDF", Toast.LENGTH_LONG).show(); }
                });
            }
            @Override public void fail(String why) { runOnUiThread(() -> note("⛔ الفاتورة ما انكتبت: " + why)); }
        });
    }

    /** Test 5 on the open draft: no shipping, or a Saudi short address with SMSA and a shipping price. */
    private void testAddress() {
        String[] modes = {"لا يتطلب شحن", "شحن داخل المملكة (رمز مختصر + سمسا)"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧪 العنوان")
                .setItems(modes, (d, i) -> {
                    if (i == 0) {
                        lines.setLength(0);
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
                                lines.setLength(0);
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
                    lines.setLength(0);
                    note("🧪 العميل: " + n);
                    run("SP.customer(" + org.json.JSONObject.quote(n) + ")");
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** A small test receipt picture, as base64 JPEG (nothing saved to the gallery). */
    private String receiptB64() {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(900, 600, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(b);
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
        b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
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
                                lines.setLength(0);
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
        lines.setLength(0);
        note("🧪 طلب جديد + «" + product + "»");
        run("SP.test(" + org.json.JSONObject.quote(product) + ")");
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
