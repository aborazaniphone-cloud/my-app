package com.aborazan.salla;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static com.aborazan.salla.Ui.*;

/**
 * «🧭 افهم سلة»: walks Salla's merchant dashboard page by page — read only: it opens links, it never
 * clicks a button, types or submits — and keeps what each page has (menus, buttons, fields, tables).
 * Then Claude (his own API key, his own balance) reads that map and explains the site in Arabic.
 */
public class ExploreActivity extends Activity {
    static final String START = "https://s.salla.sa/";
    static final String API = "https://api.anthropic.com/v1/messages";
    static final String DEFAULT_MODEL = "claude-sonnet-5-5";
    static final int MAX_DEPTH = 3, PER_PATTERN = 2, PAGE_WAIT_MS = 3000, PAGE_TIMEOUT_MS = 25000, DIGEST_MAX = 250_000;

    /** Links never opened, even read-only: they could change something or end the session. */
    static final Pattern UNSAFE = Pattern.compile(
            "(?i)(logout|log-out|signout|sign-out|delete|remove|destroy|trash|cancel|archive|restore|duplicate|clone|"
            + "export|download|print|pdf|install|uninstall|subscribe|unsubscribe|upgrade|checkout|/pay(/|\\?|$)|"
            + "activate|deactivate|enable|disable|toggle|approve|reject|refund|send|impersonate|switch|reset|"
            + "confirm|verify|accept|decline|ajax|/api/|\\.(zip|csv|xlsx?|pdf|png|jpe?g|mp4)(\\?|$))");

    private WebView web;
    private ScrollView resultBox;
    private TextView status, log, result;
    private final StringBuilder lines = new StringBuilder();

    // the walk
    private final ArrayDeque<String[]> queue = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();
    private final Map<String, Integer> patterns = new HashMap<>();
    private final List<JSONObject> pages = new ArrayList<>();
    private final Map<String, String> skipped = new LinkedHashMap<>(); // links seen but not opened (could change something)
    private boolean walking;
    private int maxPages = 60, token;
    private String current;
    private int currentDepth;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        status = tv(this, "🧭 افهم سلة — يتصفح لوحة سلة ويقرأها بدون ما يضغط أي زر", 15, INK, true);
        status.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 4));
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 4));
        row.addView(small("▶️ ابدأ التصفح", v -> askStart()));
        row.addView(small("⏹ وقف", v -> stopWalk("⏹ وقفته")));
        row.addView(small("📋 انسخ السجل", v -> copyLog()));
        row.addView(small("📤 شارك السجل", v -> shareLog()));
        row.addView(small("📖 السجل", v -> showLog()));
        row.addView(small("🌐 الصفحة", v -> showWeb()));
        row.addView(small("🤖 افهم بالذكاء", v -> understand()));
        row.addView(small("🔑 المفتاح", v -> keyDialog(null)));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        root.addView(hs);

        log = tv(this, "", 12, MUTED, false);
        log.setMaxLines(4);
        log.setPadding(dp(this, 12), 0, dp(this, 12), dp(this, 4));
        root.addView(log);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportMultipleWindows(false);           // no new windows
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); // the login made in «🌐 سلة»
        web.setDownloadListener((url, ua, cd, mime, len) -> note("⛔ تجاهلت ملف تحميل"));
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!walking) return false;
                String u = r.getUrl().toString();
                if (login(u)) return false;
                if (!safe(u)) { note("⛔ ما فتحت: " + shortUrl(u)); return true; }
                return false;
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap f) {
                if (walking && login(url)) stopWalk("🔴 سلة طلبت تسجيل دخول — افتح «🌐 سلة (متصفح)» وسجّل دخولك، وبعدها ارجع هنا");
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (!walking || login(url)) return;
                final int my = token;
                web.postDelayed(() -> { if (walking && my == token) read(my); }, PAGE_WAIT_MS);
            }
        });

        result = tv(this, "", 15, INK, false);
        result.setTextIsSelectable(true);
        result.setPadding(dp(this, 14), dp(this, 10), dp(this, 14), dp(this, 40));
        resultBox = new ScrollView(this);
        resultBox.setBackgroundColor(WHITE);
        resultBox.addView(result);
        resultBox.setVisibility(View.GONE);

        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(resultBox, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        String map = readFile("salla-map.json");
        if (map != null) note("📁 عندك سجل محفوظ من قبل (" + count(map) + " صفحة) — «📋 انسخ السجل» أو «📤 شارك السجل»");
        web.loadUrl(START);
    }

    // ------------------------------------------------------------------ the walk (read only)

    private void askStart() {
        if (walking) { Toast.makeText(this, "شغّال", Toast.LENGTH_SHORT).show(); return; }
        String[] sizes = {"سريع — 30 صفحة", "عادي — 60 صفحة", "شامل — 120 صفحة"};
        int[] n = {30, 60, 120};
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧭 كم صفحة يقرأ؟")
                .setItems(sizes, (d, i) -> startWalk(n[i]))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void startWalk(int max) {
        maxPages = max;
        queue.clear(); seen.clear(); patterns.clear(); pages.clear(); skipped.clear();
        lines.setLength(0);
        walking = true;
        showWeb();
        note("▶️ بدأ — يقرأ بس، ما يضغط أي زر ولا يعبّي شي");
        queue.add(new String[]{START, "0"});
        seen.add(norm(START));
        next();
    }

    private void next() {
        if (!walking) return;
        if (pages.size() >= maxPages || queue.isEmpty()) { finishWalk(); return; }
        String[] q = queue.poll();
        current = q[0];
        currentDepth = Integer.parseInt(q[1]);
        final int my = ++token;
        status.setText("🧭 " + (pages.size() + 1) + "/" + maxPages + " — " + shortUrl(current));
        web.loadUrl(current);
        web.postDelayed(() -> {
            if (walking && my == token) { note("⏱ ما خلصت: " + shortUrl(current)); next(); }
        }, PAGE_TIMEOUT_MS);
    }

    private void read(int my) {
        String js = asset("explore.js");
        if (js == null) { stopWalk("⛔ ملف القراءة ناقص"); return; }
        token++; // this page is being read: its timeout and any late onPageFinished are void
        web.evaluateJavascript(js, res -> {
            try {
                JSONObject p = new JSONObject(new JSONArray("[" + res + "]").getString(0));
                p.put("depth", currentDepth);
                pages.add(p);
                note("✅ " + p.optString("title", shortUrl(p.optString("url"))));
                if (currentDepth < MAX_DEPTH) {
                    JSONArray ls = p.optJSONArray("links");
                    for (int i = 0; ls != null && i < ls.length(); i++) {
                        JSONObject l = ls.optJSONObject(i);
                        if (l != null) offer(l.optString("u"), l.optString("t"), currentDepth + 1, l.optInt("n") == 1);
                    }
                }
            } catch (Exception e) { note("⚠️ ما انقرت: " + shortUrl(current)); }
            next();
        });
    }

    /** A link joins the walk if it's Salla's dashboard, safe, new, and not the 3rd of its kind (orders/123, orders/456, …). */
    private void offer(String u, String text, int depth, boolean menu) {
        if (u == null || !u.startsWith(START) || login(u)) return;
        String n = norm(u);
        if (!safe(u)) { if (skipped.size() < 200) skipped.put(shortUrl(n), text); return; } // kept in the log, never opened
        if (!seen.add(n)) return;
        String pat = n.replaceAll("[0-9]{2,}", "N").replaceAll("=[^&]*", "=");
        int c = patterns.containsKey(pat) ? patterns.get(pat) : 0;
        if (c >= PER_PATTERN) return;
        patterns.put(pat, c + 1);
        if (menu) queue.addFirst(new String[]{n, String.valueOf(depth)}); // the menus first
        else queue.add(new String[]{n, String.valueOf(depth)});
    }

    private void finishWalk() {
        walking = false;
        token++;
        try {
            JSONArray all = new JSONArray();
            for (JSONObject p : pages) all.put(p);
            writeFile("salla-map.json", all.toString());
            JSONObject sk = new JSONObject();
            for (Map.Entry<String, String> e : skipped.entrySet()) sk.put(e.getKey(), e.getValue());
            writeFile("salla-skipped.json", sk.toString());
        } catch (Exception e) { note("⛔ " + e); }
        status.setText("✅ خلص — قرا " + pages.size() + " صفحة. اضغط «📤 شارك السجل» وأرسله");
        note("💾 حفظت السجل (" + pages.size() + " صفحة، و" + skipped.size() + " رابط ما فتحته للأمان)");
        showLog();
    }

    /** Everything read, as text: the pages, then the links left unopened. */
    private String fullLog() {
        String map = readFile("salla-map.json");
        if (map == null) return null;
        StringBuilder sb = new StringBuilder();
        sb.append("🧭 سجل «افهم سلة» — مساعد الطلبات ").append(version())
                .append(" — ").append(new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date(new File(getFilesDir(), "salla-map.json").lastModified())))
                .append(" — ").append(count(map)).append(" صفحة\n\n");
        try { sb.append(digest(map)); } catch (Exception e) { sb.append("⛔ ").append(e).append('\n'); }
        String sk = readFile("salla-skipped.json");
        if (sk != null) {
            try {
                JSONObject j = new JSONObject(sk);
                if (j.length() > 0) {
                    sb.append("# روابط شافها وما فتحها (ممكن تغيّر شي)\n");
                    java.util.Iterator<String> it = j.keys();
                    while (it.hasNext()) { String k = it.next(); sb.append("- ").append(j.optString(k)).append(" → ").append(k).append('\n'); }
                }
            } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private void showLog() {
        String t = fullLog();
        if (t == null) { Toast.makeText(this, "اضغط «▶️ ابدأ التصفح» أول", Toast.LENGTH_LONG).show(); return; }
        result.setText(t.length() > 60_000 ? t.substring(0, 60_000) + "\n\n… (الباقي في الملف — «📤 شارك السجل»)" : t);
        web.setVisibility(View.GONE);
        resultBox.setVisibility(View.VISIBLE);
        resultBox.scrollTo(0, 0);
    }

    private void copyLog() {
        String t = fullLog();
        if (t == null) { Toast.makeText(this, "اضغط «▶️ ابدأ التصفح» أول", Toast.LENGTH_LONG).show(); return; }
        if (t.length() > 120_000) { Toast.makeText(this, "السجل كبير على النسخ — أرسله ملف بـ «📤 شارك السجل»", Toast.LENGTH_LONG).show(); shareLog(); return; }
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("سجل افهم سلة", t));
        Toast.makeText(this, "✅ نسخت السجل (" + (t.length() / 1000) + " ألف حرف)", Toast.LENGTH_SHORT).show();
    }

    private void shareLog() {
        String t = fullLog();
        if (t == null) { Toast.makeText(this, "اضغط «▶️ ابدأ التصفح» أول", Toast.LENGTH_LONG).show(); return; }
        share("salla-log.txt", t);
    }

    private void stopWalk(String why) {
        boolean was = walking;
        walking = false;
        token++;
        note(why);
        status.setText(why);
        if (was && !pages.isEmpty()) finishWalk();
    }

    static boolean safe(String u) { return u != null && u.startsWith(START) && !UNSAFE.matcher(u).find(); }
    static boolean login(String u) { return u != null && (u.contains("accounts.salla.sa") || u.contains("/login") || u.contains("/auth")); }

    static String norm(String u) {
        int h = u.indexOf('#');
        if (h >= 0) u = u.substring(0, h);
        if (u.endsWith("/") && u.length() > START.length()) u = u.substring(0, u.length() - 1);
        return u;
    }

    static String shortUrl(String u) {
        if (u == null) return "";
        String s = u.replace("https://s.salla.sa", "");
        return s.isEmpty() ? "/" : (s.length() > 60 ? s.substring(0, 60) + "…" : s);
    }

    // ------------------------------------------------------------------ the map → Claude

    /** The saved map as short text: the menu once, then each page with what's on it. */
    static String digest(String mapJson) throws Exception {
        JSONArray all = new JSONArray(mapJson);
        StringBuilder sb = new StringBuilder();
        Map<String, String> menu = new LinkedHashMap<>();
        for (int i = 0; i < all.length(); i++) {
            JSONArray ls = all.getJSONObject(i).optJSONArray("links");
            for (int k = 0; ls != null && k < ls.length(); k++) {
                JSONObject l = ls.getJSONObject(k);
                if (l.optInt("n") == 1 && l.optString("u").startsWith(START) && !l.optString("t").isEmpty())
                    if (!menu.containsKey(norm(l.optString("u")))) menu.put(norm(l.optString("u")), l.optString("t"));
            }
        }
        sb.append("# القوائم (الروابط اللي في القائمة الجانبية/العلوية)\n");
        for (Map.Entry<String, String> e : menu.entrySet()) sb.append("- ").append(e.getValue()).append(" → ").append(shortUrl(e.getKey())).append('\n');
        sb.append('\n');
        for (int i = 0; i < all.length() && sb.length() < DIGEST_MAX; i++) {
            JSONObject p = all.getJSONObject(i);
            sb.append("## ").append(p.optString("title")).append(" — ").append(shortUrl(p.optString("url"))).append('\n');
            list(sb, "العناوين", p.optJSONArray("h"));
            list(sb, "التبويبات", p.optJSONArray("tabs"));
            list(sb, "الأزرار", p.optJSONArray("buttons"));
            JSONArray fs = p.optJSONArray("fields");
            if (fs != null && fs.length() > 0) {
                sb.append("الخانات: ");
                for (int k = 0; k < fs.length(); k++) {
                    JSONObject f = fs.getJSONObject(k);
                    String name = !f.optString("label").isEmpty() ? f.optString("label") : !f.optString("ph").isEmpty() ? f.optString("ph") : f.optString("name");
                    sb.append(k > 0 ? " | " : "").append(name).append(" (").append(f.optString("tag")).append(f.optString("type").isEmpty() ? "" : "/" + f.optString("type")).append(")");
                    JSONArray o = f.optJSONArray("opts");
                    if (o != null && o.length() > 0) sb.append(" [").append(join(o, "، ")).append("]");
                }
                sb.append('\n');
            }
            JSONArray tb = p.optJSONArray("tables");
            for (int k = 0; tb != null && k < tb.length(); k++) sb.append("جدول: ").append(join(tb.getJSONArray(k), " | ")).append('\n');
            JSONArray ls = p.optJSONArray("links");
            if (ls != null) {
                StringBuilder in = new StringBuilder();
                int n = 0;
                for (int k = 0; k < ls.length() && n < 30; k++) {
                    JSONObject l = ls.getJSONObject(k);
                    if (l.optInt("n") == 1 || l.optString("t").isEmpty() || !l.optString("u").startsWith(START)) continue;
                    in.append(n++ > 0 ? " | " : "").append(l.optString("t")).append(" → ").append(shortUrl(l.optString("u")));
                }
                if (n > 0) sb.append("روابط داخل الصفحة: ").append(in).append('\n');
            }
            if (!p.optString("text").isEmpty()) sb.append("نص: ").append(p.optString("text")).append('\n');
            sb.append('\n');
        }
        return sb.toString();
    }

    private static void list(StringBuilder sb, String label, JSONArray a) {
        if (a != null && a.length() > 0) sb.append(label).append(": ").append(join(a, " | ")).append('\n');
    }

    private static String join(JSONArray a, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) { String s = a.optString(i); if (s.isEmpty()) continue; if (b.length() > 0) b.append(sep); b.append(s); }
        return b.toString();
    }

    static final String SYSTEM = "أنت تساعد تاجر سعودي عنده تطبيق أندرويد اسمه «مساعد الطلبات» يحوّل رسائل الطلب في الواتساب إلى طلبات في سلة، "
            + "ويعبّي لوحة تاجر سلة (s.salla.sa) تلقائياً داخل متصفح في التطبيق. "
            + "بيعطيك خريطة قراها التطبيق من لوحة سلة صفحة صفحة (بدون ما يضغط شي): القوائم، وفي كل صفحة عناوينها وأزرارها وخاناتها وجداولها. "
            + "الأرقام الطويلة والإيميلات مخفية. اكتب بالعربي وبوضوح وبعناوين:\n"
            + "1) خريطة الموقع: كل قائمة وتحتها صفحاتها، ورابط كل صفحة ووش الغرض منها.\n"
            + "2) لكل صفحة مهمة: وش فيها من أزرار وخانات وجداول ووش تسوي.\n"
            + "3) الطلبات بالتفصيل: كيف ينسوّى طلب جديد خطوة خطوة، والخانات اللي يحتاجها، وحالات الطلب، والشحن والدفع.\n"
            + "4) أفكار عملية للتطبيق: وش الأشياء اللي يقدر يسويها تلقائياً من هالصفحات وتوفر وقت التاجر.\n"
            + "5) الأشياء اللي ما وضحت من الخريطة.\n"
            + "لا تخترع صفحات أو أزرار مو موجودة في الخريطة.";

    private void understand() {
        if (walking) { Toast.makeText(this, "انتظر يخلص التصفح أو اضغط ⏹", Toast.LENGTH_LONG).show(); return; }
        String map = readFile("salla-map.json");
        if (map == null) { Toast.makeText(this, "اضغط «▶️ ابدأ التصفح» أول", Toast.LENGTH_LONG).show(); return; }
        String key = prefs().getString("key", "");
        if (key.isEmpty()) { keyDialog(this::understand); return; }
        final String text;
        try { text = digest(map); } catch (Exception e) { note("⛔ " + e); return; }
        final String model = prefs().getString("model", DEFAULT_MODEL);
        status.setText("🤖 Claude يقرأ " + count(map) + " صفحة… (دقيقة أو دقيقتين)");
        note("🤖 أرسلت الخريطة (" + (text.length() / 1000) + " ألف حرف) لـ " + model);
        new Thread(() -> {
            try {
                String answer = ask(key, model, SYSTEM, "هذي خريطة لوحة سلة:\n\n" + text);
                writeFile("salla-understanding.md", answer);
                runOnUiThread(() -> { status.setText("✅ Claude فهم الموقع"); result.setText(answer); showResult(); note("💾 حفظت الفهم"); });
            } catch (Exception e) {
                runOnUiThread(() -> { status.setText("⛔ ما ضبط"); note("⛔ " + e.getMessage()); NoticeActivity.show(this, "🤖 ما ضبط الطلب من Claude", String.valueOf(e.getMessage())); });
            }
        }).start();
    }

    /** One message to Claude's API; its text back. */
    static String ask(String key, String model, String system, String user) throws Exception {
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("max_tokens", 8000)
                .put("system", system)
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)));
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(API).openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setConnectTimeout(20000);
        h.setReadTimeout(300000);
        h.setRequestProperty("content-type", "application/json");
        h.setRequestProperty("x-api-key", key);
        h.setRequestProperty("anthropic-version", "2023-06-01");
        try (java.io.OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
        int code = h.getResponseCode();
        String resp;
        try (java.io.InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream()) { resp = readAll(in); }
        if (code >= 400) {
            String msg = resp;
            try { msg = new JSONObject(resp).getJSONObject("error").optString("message", resp); } catch (Exception ignored) {}
            String hint = code == 401 ? "\nالمفتاح غلط — شيّك عليه في «🔑 المفتاح»."
                    : code == 400 && msg.toLowerCase().contains("credit") ? "\nالرصيد خلص — اشحن من console.anthropic.com."
                    : code == 404 ? "\nاسم الموديل غلط — غيّره في «🔑 المفتاح»."
                    : code == 429 || code == 529 ? "\nالخدمة مشغولة — جرّب بعد شوي." : "";
            throw new Exception("(" + code + ") " + msg + hint);
        }
        JSONObject j = new JSONObject(resp);
        JSONArray c = j.getJSONArray("content");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < c.length(); i++) if ("text".equals(c.getJSONObject(i).optString("type"))) out.append(c.getJSONObject(i).optString("text"));
        JSONObject u = j.optJSONObject("usage");
        if (u != null) out.append("\n\n— استهلك ").append(u.optInt("input_tokens")).append(" توكن دخول و").append(u.optInt("output_tokens")).append(" توكن خروج.");
        return out.toString();
    }

    // ------------------------------------------------------------------ key, sharing, files

    private void keyDialog(Runnable then) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        TextView help = tv(this, "مفتاح Claude API من console.anthropic.com ← API Keys. الاستهلاك ينخصم من رصيدك هناك (منفصل عن اشتراك Claude).", 13, MUTED, false);
        box.addView(help);
        EditText key = input(this, prefs().getString("key", ""), "sk-ant-…", false);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(key, full(this, 48, 10));
        TextView ml = tv(this, "الموديل", 12, MUTED, false);
        box.addView(ml);
        EditText model = input(this, prefs().getString("model", DEFAULT_MODEL), DEFAULT_MODEL, false);
        box.addView(model, full(this, 48, 4));
        new android.app.AlertDialog.Builder(this)
                .setTitle("🔑 مفتاح Claude")
                .setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    String k = key.getText().toString().trim(), m = model.getText().toString().trim();
                    prefs().edit().putString("key", k).putString("model", m.isEmpty() ? DEFAULT_MODEL : m).apply();
                    if (then != null && !k.isEmpty()) then.run();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void share(String name, String text) {
        try {
            File f = new File(Waybill.dir(this), name);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(text.getBytes("UTF-8")); }
            android.net.Uri u = Waybill.uri(f);
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_STREAM, u)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri(name, u));
            startActivity(Intent.createChooser(i, "شارك"));
        } catch (Exception e) {
            ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cb.setPrimaryClip(ClipData.newPlainText(name, text));
            Toast.makeText(this, "✅ نسخته", Toast.LENGTH_SHORT).show();
        }
    }

    private void showResult() {
        if (result.getText().length() == 0) { Toast.makeText(this, "ما فيه نتيجة للحين — تصفح بعدين «🤖 افهم بالذكاء»", Toast.LENGTH_LONG).show(); return; }
        web.setVisibility(View.GONE);
        resultBox.setVisibility(View.VISIBLE);
    }

    private void showWeb() {
        resultBox.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
    }

    private SharedPreferences prefs() { return getSharedPreferences("ai", MODE_PRIVATE); }

    private static int count(String mapJson) {
        try { return new JSONArray(mapJson).length(); } catch (Exception e) { return 0; }
    }

    private void writeFile(String name, String text) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new File(getFilesDir(), name))) { o.write(text.getBytes("UTF-8")); }
        catch (Exception e) { note("⛔ " + e); }
    }

    private String readFile(String name) {
        File f = new File(getFilesDir(), name);
        if (!f.exists()) return null;
        try (java.io.InputStream in = new java.io.FileInputStream(f)) { return readAll(in); } catch (Exception e) { return null; }
    }

    private String asset(String name) {
        try (java.io.InputStream in = getAssets().open(name)) { return readAll(in); } catch (Exception e) { note("⛔ " + e); return null; }
    }

    static String readAll(java.io.InputStream in) throws java.io.IOException {
        if (in == null) return "";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    private View small(String text, View.OnClickListener l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        View b = button(this, text, PALE, INK, l);
        b.setLayoutParams(p);
        return b;
    }

    private void note(String s) {
        lines.append(s).append('\n');
        String all = lines.toString();
        log.setText(all.substring(Math.max(0, all.length() - 500)));
    }

    @Override public void onBackPressed() {
        if (resultBox.getVisibility() == View.VISIBLE) { showWeb(); return; }
        if (walking) { stopWalk("⏹ وقفته"); return; }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        walking = false;
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
