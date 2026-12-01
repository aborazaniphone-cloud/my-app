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
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static com.aborazan.salla.Ui.*;

/**
 * «🧭 افهم سلة» v2: walks Salla's merchant dashboard (the phone layout, as the app uses it) and writes down
 * everything — each screen's element tree, text, fields, what can be pressed, and the API calls behind it.
 * It moves around by opening links and pressing «safe» elements (menus, tabs, rows, «عرض»…). It never presses
 * anything that sounds like a change (حفظ، حذف، إرسال، جديد، تأكيد…), and every request that could change
 * something on Salla's side (POST/PUT/PATCH/DELETE) is blocked — in the page and again here — and logged.
 * The log is shared as a file; Claude's API (his own key) is an optional extra.
 */
public class ExploreActivity extends Activity {
    static final String START = "https://s.salla.sa/";
    static final String API = "https://api.anthropic.com/v1/messages";
    static final String DEFAULT_MODEL = "claude-sonnet-5-5";
    static final int SETTLE_MAX_MS = 12000, TASK_TIMEOUT_MS = 45000, MAX_CLICKS_PER_PAGE = 15;

    /** Links never opened: they could change something or end the session. */
    static final Pattern UNSAFE = Pattern.compile(
            "(?i)(logout|log-out|signout|sign-out|delete|remove|destroy|trash|cancel|archive|restore|duplicate|clone|"
            + "export|download|print|pdf|install|uninstall|subscribe|unsubscribe|upgrade|checkout|/pay(/|\\?|$)|"
            + "activate|deactivate|enable|disable|toggle|approve|reject|refund|send|impersonate|switch|reset|"
            + "confirm|verify|accept|decline|/create|/new(/|\\?|$)|\\.(zip|csv|xlsx?|pdf|png|jpe?g|mp4)(\\?|$))");
    static final Pattern STATIC = Pattern.compile("(?i)\\.(js|mjs|css|png|jpe?g|gif|webp|svg|ico|woff2?|ttf|otf|eot|map|mp4|webm)(\\?|$)");

    private WebView web;
    private ScrollView resultBox;
    private TextView status, log, result;
    private final StringBuilder lines = new StringBuilder();

    // ------------------------------------------------------------------ the walk's state
    private static final class Task {
        final boolean click; final String url, key, label; final boolean nav;
        Task(boolean click, String url, String key, String label, boolean nav) { this.click = click; this.url = url; this.key = key; this.label = label; this.nav = nav; }
    }
    private final ArrayDeque<Task> queue = new ArrayDeque<>();
    private final Set<String> seenPat = new HashSet<>(), queuedPat = new HashSet<>(), tried = new HashSet<>();
    private final Map<String, String> pageSig = new HashMap<>();
    private final List<JSONObject> screens = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private final Map<String, JSONObject> netAll = new LinkedHashMap<>();
    private final Set<String> blockedAll = new LinkedHashSet<>();
    private final Map<String, String> skipped = new LinkedHashMap<>();
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>()); // seen by the WebView itself
    private volatile boolean walking;
    private int maxSteps = 60, steps, token;
    private String helpers;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        status = tv(this, "🧭 افهم سلة — يتنقل في لوحة سلة ويكتب كل شي يشوفه، وما يغيّر شي", 15, INK, true);
        status.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 4));
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 4));
        row.addView(small("▶️ ابدأ", v -> askStart()));
        row.addView(small("⏹ وقف", v -> stopWalk("⏹ وقفته")));
        row.addView(small("📤 شارك السجل", v -> shareLog()));
        row.addView(small("📋 انسخ السجل", v -> copyLog()));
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
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); // the login made in «🌐 سلة»
        web.setDownloadListener((url, ua, cd, mime, len) -> runOnUiThread(() -> note("⛔ تجاهلت ملف تحميل")));
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!walking) return false;
                String u = r.getUrl().toString();
                if (login(u)) return false;
                if (!u.startsWith(START)) { note("⛔ ما طلعت لموقع ثاني: " + u); return true; }
                if (!safe(u)) { note("⛔ ما فتحت: " + shortUrl(u)); blockedAll.add("رابط: " + u); return true; }
                return false;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (!walking) return null;
                String m = r.getMethod() == null ? "GET" : r.getMethod().toUpperCase(java.util.Locale.ROOT);
                String u = r.getUrl().toString();
                if (!m.equals("GET") && !m.equals("HEAD") && !m.equals("OPTIONS")) {
                    // second guard: nothing that writes reaches any server while exploring
                    requests.add("⛔ " + m + " " + u);
                    Map<String, String> h = new HashMap<>();
                    h.put("Access-Control-Allow-Origin", "*");
                    return new WebResourceResponse("application/json", "utf-8", 403, "Blocked", h,
                            new java.io.ByteArrayInputStream("{\"blocked\":true}".getBytes()));
                }
                if (!STATIC.matcher(u).find() && !u.startsWith("data:")) requests.add(m + " " + u);
                return null;
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap f) {
                if (walking && login(url)) stopWalk("🔴 سلة طلبت تسجيل دخول — افتح «🌐 سلة (متصفح)» وسجّل دخولك، وبعدها ارجع هنا");
            }
        });

        result = tv(this, "", 13, INK, false);
        result.setTextIsSelectable(true);
        result.setPadding(dp(this, 14), dp(this, 10), dp(this, 14), dp(this, 40));
        resultBox = new ScrollView(this);
        resultBox.setBackgroundColor(WHITE);
        resultBox.addView(result);
        resultBox.setVisibility(View.GONE);

        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(resultBox, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        JSONObject saved = savedMap();
        if (saved != null) note("📁 عندك سجل محفوظ (" + saved.optJSONArray("screens").length() + " شاشة) — «📤 شارك السجل»");
        web.loadUrl(START);
    }

    // ------------------------------------------------------------------ the walk

    private void askStart() {
        if (walking) { Toast.makeText(this, "شغّال", Toast.LENGTH_SHORT).show(); return; }
        String[] sizes = {"سريع — 30 خطوة (جرّبه أول)", "عادي — 80 خطوة", "شامل — 200 خطوة"};
        int[] n = {30, 80, 200};
        new android.app.AlertDialog.Builder(this)
                .setTitle("🧭 كم خطوة؟ (كل خطوة: يفتح رابط أو يضغط شي)")
                .setItems(sizes, (d, i) -> startWalk(n[i]))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void startWalk(int max) {
        maxSteps = max; steps = 0;
        queue.clear(); seenPat.clear(); queuedPat.clear(); tried.clear(); pageSig.clear();
        screens.clear(); notes.clear(); netAll.clear(); blockedAll.clear(); skipped.clear(); requests.clear();
        lines.setLength(0);
        walking = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showWeb();
        note("▶️ بدأ — يتنقل ويقرأ، وأي طلب تعديل لسلة ينمنع");
        queuedPat.add(pattern(START));
        queue.add(new Task(false, START, null, "الرئيسية", true));
        next();
    }

    private void next() {
        if (!walking) return;
        if (steps >= maxSteps || queue.isEmpty()) { finishWalk(); return; }
        final Task t = queue.poll();
        steps++;
        final int my = ++token;
        status.setText("🧭 " + steps + "/" + maxSteps + " — " + (t.click ? "يضغط «" + t.label + "»" : "يفتح " + shortUrl(t.url)));
        web.postDelayed(() -> { if (walking && my == token) { note("⏱ علّق: " + t.label); next(); } }, TASK_TIMEOUT_MS);
        web.loadUrl(t.url); // a click starts from a fresh copy of its page
        web.postDelayed(() -> {
            if (!walking || my != token) return;
            if (!t.click) { settle(my, () -> probe(my, t)); return; }
            settle(my, () -> js("__ex.click(" + JSONObject.quote(t.key) + ")", r -> {
                if (!walking || my != token) return;
                String res = str(r);
                if ("ok".equals(res)) web.postDelayed(() -> settle(my, () -> probe(my, t)), 800);
                else { notes.add("«" + t.label + "» في " + shortUrl(t.url) + ": " + res); next(); }
            }));
        }, 1500);
    }

    /** Waits until the page stops changing (Salla builds its screens after loading), at most 12 seconds. */
    private void settle(int my, Runnable then) { settleLoop(my, then, System.currentTimeMillis(), null); }

    private void settleLoop(int my, Runnable then, long t0, String last) {
        web.postDelayed(() -> {
            if (!walking || my != token) return;
            js("__ex.sig()", r -> {
                if (!walking || my != token) return;
                long el = System.currentTimeMillis() - t0;
                boolean empty = r == null || r.startsWith("\"0") || "null".equals(r);
                if ((!empty && r.equals(last) && el >= 2000) || el >= SETTLE_MAX_MS) then.run();
                else settleLoop(my, then, t0, r);
            });
        }, 1000);
    }

    private void probe(int my, Task t) {
        js("__ex.probe()", r -> {
            if (!walking || my != token) return;
            try { take(t, new JSONObject(str(r))); }
            catch (Exception e) { notes.add("⚠️ ما انقرت الشاشة بعد «" + t.label + "»: " + e.getMessage()); }
            next();
        });
    }

    /** One screen read: kept if it's new, and what can be pressed on it joins the walk. */
    private void take(Task t, JSONObject p) throws Exception {
        String url = p.optString("url"), pat = pattern(url), fromPat = pattern(t.url);
        p.put("requests", drainRequests());
        merge(p);
        if (!t.click) {
            if (seenPat.add(pat)) {
                keep(p, "فتحت الرابط" + (t.label.isEmpty() ? "" : " («" + t.label + "»)"));
                pageSig.put(pat, p.optString("sig"));
                expand(p, url, false);
            } else notes.add("الرابط " + shortUrl(t.url) + " ودّى لصفحة شفتها: " + shortUrl(url));
        } else if (!pat.equals(fromPat)) {
            if (seenPat.add(pat)) {
                keep(p, "ضغطت «" + t.label + "» في " + shortUrl(t.url));
                pageSig.put(pat, p.optString("sig"));
                expand(p, url, false);
            } else notes.add("«" + t.label + "» في " + shortUrl(t.url) + " ← يودّي إلى " + shortUrl(url) + extras(p));
        } else {
            String before = pageSig.get(pat);
            if (before != null && before.equals(p.optString("sig")) && (p.optJSONArray("dialogs") == null || p.optJSONArray("dialogs").length() == 0))
                notes.add("«" + t.label + "» في " + shortUrl(t.url) + ": ما تغيّر شي" + extras(p));
            else { keep(p, "بعد الضغط على «" + t.label + "» في " + shortUrl(t.url) + " (نفس الرابط)"); expand(p, url, true); }
        }
        if (screens.size() % 5 == 0) save();
    }

    private static String extras(JSONObject p) {
        StringBuilder b = new StringBuilder();
        JSONArray bl = p.optJSONArray("blocked"), dl = p.optJSONArray("dialogs");
        if (bl != null && bl.length() > 0) b.append(" — ⛔ منعت: ").append(join(bl, " | "));
        if (dl != null && dl.length() > 0) b.append(" — 💬 ").append(join(dl, " | "));
        return b.toString();
    }

    private void keep(JSONObject p, String how) throws Exception {
        p.put("n", screens.size() + 1);
        p.put("how", how);
        screens.add(p);
        note("✅ [" + screens.size() + "] " + (p.optString("title").isEmpty() ? shortUrl(p.optString("url")) : p.optString("title")));
    }

    /** Links not seen yet → opened later; safe elements → pressed later (menus first). */
    private void expand(JSONObject p, String pageUrl, boolean linksOnly) {
        JSONArray cs = p.optJSONArray("cands");
        if (cs == null) return;
        String pat = pattern(pageUrl);
        int clicks = 0;
        for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            if (c == null || !c.optString("why").isEmpty()) continue;
            String href = c.optString("href"), lab = c.optString("lab");
            boolean nav = c.optBoolean("nav");
            boolean samePage = href.isEmpty() || norm(href).equals(norm(pageUrl));
            if (!samePage) {
                if (!href.startsWith(START) || login(href)) continue;
                if (!safe(href)) { if (skipped.size() < 300) skipped.put(shortUrl(href), lab); continue; }
                String hp = pattern(href);
                if (!seenPat.contains(hp) && queuedPat.add(hp)) {
                    Task t = new Task(false, norm(href), null, lab, nav);
                    if (nav) queue.addFirst(t); else queue.add(t);
                }
                continue;
            }
            if (linksOnly) continue;
            String key = nav ? c.optString("k") : c.optString("k") + "@" + pat;
            if (!nav && clicks >= MAX_CLICKS_PER_PAGE) continue;
            if (tried.add(key)) {
                queue.add(new Task(true, pageUrl, c.optString("k"), lab, nav));
                if (!nav) clicks++;
            }
        }
    }

    private void merge(JSONObject p) {
        JSONArray net = p.optJSONArray("net");
        for (int i = 0; net != null && i < net.length(); i++) {
            JSONObject n = net.optJSONObject(i);
            if (n == null) continue;
            String k = n.optString("m") + " " + pattern(n.optString("u"));
            if (!netAll.containsKey(k)) netAll.put(k, n);
        }
        JSONArray bl = p.optJSONArray("blocked");
        for (int i = 0; bl != null && i < bl.length(); i++) blockedAll.add(bl.optString(i));
        JSONArray rq = p.optJSONArray("requests");
        for (int i = 0; rq != null && i < rq.length(); i++) if (rq.optString(i).startsWith("⛔")) blockedAll.add(rq.optString(i).substring(2));
    }

    private JSONArray drainRequests() {
        JSONArray a = new JSONArray();
        Set<String> u = new LinkedHashSet<>();
        synchronized (requests) { u.addAll(requests); requests.clear(); }
        int n = 0;
        for (String s : u) { if (n++ >= 80) break; a.put(s); }
        return a;
    }

    private void finishWalk() {
        walking = false;
        token++;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        save();
        status.setText("✅ خلص — " + screens.size() + " شاشة في " + steps + " خطوة. اضغط «📤 شارك السجل» وأرسله");
        note("💾 حفظت السجل");
        showLog();
    }

    private void stopWalk(String why) {
        boolean was = walking;
        walking = false;
        token++;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        note(why);
        status.setText(why);
        if (was && !screens.isEmpty()) save();
    }

    private void save() {
        try {
            JSONObject all = new JSONObject();
            all.put("v", 2);
            all.put("at", System.currentTimeMillis());
            all.put("steps", steps);
            JSONArray sc = new JSONArray(); for (JSONObject s : screens) sc.put(s); all.put("screens", sc);
            JSONArray nt = new JSONArray(); for (String s : notes) nt.put(s); all.put("notes", nt);
            JSONArray ne = new JSONArray(); for (JSONObject s : netAll.values()) ne.put(s); all.put("net", ne);
            JSONArray bl = new JSONArray(); for (String s : blockedAll) bl.put(s); all.put("blocked", bl);
            JSONObject sk = new JSONObject(); for (Map.Entry<String, String> e : skipped.entrySet()) sk.put(e.getKey(), e.getValue()); all.put("skipped", sk);
            writeFile("salla-map.json", all.toString());
        } catch (Exception e) { note("⛔ " + e); }
    }

    private void js(String call, android.webkit.ValueCallback<String> cb) {
        if (helpers == null) helpers = asset("explore.js");
        if (helpers == null) { stopWalk("⛔ ملف القراءة ناقص"); return; }
        web.evaluateJavascript(helpers + "\n;" + call, cb);
    }

    private static String str(String jsResult) {
        if (jsResult == null || "null".equals(jsResult)) return "";
        try { return new JSONArray("[" + jsResult + "]").getString(0); } catch (Exception e) { return jsResult; }
    }

    static boolean safe(String u) { return u != null && u.startsWith(START) && !UNSAFE.matcher(u).find(); }
    static boolean login(String u) { return u != null && (u.contains("accounts.salla.sa") || u.contains("/login") || u.contains("/auth")); }

    static String norm(String u) {
        int h = u.indexOf('#');
        if (h >= 0) u = u.substring(0, h);
        if (u.endsWith("/") && u.length() > START.length()) u = u.substring(0, u.length() - 1);
        return u;
    }

    /** orders/123 and orders/456 are one kind of page; so are ?page=1 and ?page=2. */
    static String pattern(String u) {
        if (u == null) return "";
        return norm(u).replaceAll("[0-9]{2,}", "N").replaceAll("=[^&]*", "=");
    }

    static String shortUrl(String u) {
        if (u == null) return "";
        String s = u.replace("https://s.salla.sa", "");
        return s.isEmpty() ? "/" : (s.length() > 90 ? s.substring(0, 90) + "…" : s);
    }

    // ------------------------------------------------------------------ the log

    private JSONObject savedMap() {
        String m = readFile("salla-map.json");
        if (m == null) return null;
        try { JSONObject j = new JSONObject(m); return j.optInt("v") == 2 && j.optJSONArray("screens") != null ? j : null; } catch (Exception e) { return null; }
    }

    /** Everything as text: API calls, blocked requests, presses that went nowhere, then screen by screen. */
    private String fullLog() {
        JSONObject j = savedMap();
        if (j == null) return null;
        StringBuilder sb = new StringBuilder();
        JSONArray sc = j.optJSONArray("screens");
        sb.append("🧭 سجل «افهم سلة» v2 — مساعد الطلبات ").append(version()).append(" — ")
                .append(new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date(j.optLong("at"))))
                .append(" — ").append(sc.length()).append(" شاشة في ").append(j.optInt("steps")).append(" خطوة\n")
                .append("القواعد: يتنقل بالروابط والضغط على عناصر التنقل بس، وأي طلب تعديل (POST/PUT/PATCH/DELETE) ينمنع ويتسجل.\n\n");

        JSONArray net = j.optJSONArray("net");
        sb.append("# طلبات الـ API اللي شافها (").append(net == null ? 0 : net.length()).append(")\n");
        for (int i = 0; net != null && i < net.length(); i++) {
            JSONObject n = net.optJSONObject(i);
            sb.append("- ").append(n.optString("m")).append(' ').append(n.optInt("s")).append(' ').append(n.optString("u"))
                    .append(n.optString("ct").isEmpty() ? "" : " [" + n.optString("ct") + "]").append('\n');
            if (!n.optString("b").isEmpty()) sb.append("  رد: ").append(n.optString("b")).append('\n');
        }
        JSONArray bl = j.optJSONArray("blocked");
        sb.append("\n# طلبات تعديل انمنعت (").append(bl == null ? 0 : bl.length()).append(")\n");
        for (int i = 0; bl != null && i < bl.length(); i++) sb.append("- ").append(bl.optString(i)).append('\n');
        JSONArray nt = j.optJSONArray("notes");
        sb.append("\n# ضغطات ما فتحت شاشة جديدة (").append(nt == null ? 0 : nt.length()).append(")\n");
        for (int i = 0; nt != null && i < nt.length(); i++) sb.append("- ").append(nt.optString(i)).append('\n');

        sb.append("\n# الشاشات\n");
        for (int i = 0; i < sc.length(); i++) {
            JSONObject p = sc.optJSONObject(i);
            sb.append("\n## [").append(p.optInt("n")).append("] ").append(p.optString("title")).append(" — ").append(shortUrl(p.optString("url"))).append('\n');
            sb.append("وصلت لها: ").append(p.optString("how")).append('\n');
            if (!p.optString("error").isEmpty()) sb.append("⚠️ ").append(p.optString("error")).append('\n');
            JSONArray cs = p.optJSONArray("cands");
            if (cs != null && cs.length() > 0) {
                sb.append("### اللي ينضغط\n");
                for (int k = 0; k < cs.length(); k++) {
                    JSONObject c = cs.optJSONObject(k);
                    sb.append(c.optString("why").isEmpty() ? "- " : "- ⛔ ").append(c.optString("lab").isEmpty() ? "(بدون اسم)" : c.optString("lab"));
                    if (!c.optString("href").isEmpty()) sb.append(" → ").append(shortUrl(c.optString("href")));
                    if (c.optBoolean("nav")) sb.append(" [قائمة]");
                    if (!c.optString("why").isEmpty()) sb.append(" (").append(c.optString("why")).append(")");
                    sb.append(" {").append(c.optString("k")).append("}\n");
                }
            }
            JSONArray fs = p.optJSONArray("fields");
            if (fs != null && fs.length() > 0) {
                sb.append("### الخانات\n");
                for (int k = 0; k < fs.length(); k++) {
                    JSONObject f = fs.optJSONObject(k);
                    sb.append("- ").append(f.optString("label")).append(" | ").append(f.optString("tag")).append('/').append(f.optString("type"))
                            .append(" name=").append(f.optString("name")).append(" id=").append(f.optString("id"))
                            .append(" placeholder=").append(f.optString("ph")).append(" value=").append(f.optString("value"));
                    JSONArray o = f.optJSONArray("opts");
                    if (o != null && o.length() > 0) sb.append(" [").append(join(o, "، ")).append("]");
                    sb.append('\n');
                }
            }
            listSection(sb, "### طلبات انمنعت هنا", p.optJSONArray("blocked"));
            listSection(sb, "### نوافذ (confirm/alert)", p.optJSONArray("dialogs"));
            listSection(sb, "### طلبات الشبكة في هالشاشة", p.optJSONArray("requests"));
            if (!p.optString("text").isEmpty()) sb.append("### النص\n").append(p.optString("text")).append('\n');
            if (!p.optString("tree").isEmpty()) sb.append("### شجرة الصفحة\n").append(p.optString("tree")).append('\n');
        }
        JSONObject sk = j.optJSONObject("skipped");
        if (sk != null && sk.length() > 0) {
            sb.append("\n# روابط شافها وما فتحها (ممكن تغيّر شي)\n");
            java.util.Iterator<String> it = sk.keys();
            while (it.hasNext()) { String k = it.next(); sb.append("- ").append(sk.optString(k)).append(" → ").append(k).append('\n'); }
        }
        return sb.toString();
    }

    private static void listSection(StringBuilder sb, String title, JSONArray a) {
        if (a == null || a.length() == 0) return;
        sb.append(title).append('\n');
        for (int i = 0; i < a.length(); i++) sb.append("- ").append(a.optString(i)).append('\n');
    }

    private static String join(JSONArray a, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) { String s = a.optString(i); if (s.isEmpty()) continue; if (b.length() > 0) b.append(sep); b.append(s); }
        return b.toString();
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private void showLog() {
        String t = fullLog();
        if (t == null) { Toast.makeText(this, "اضغط «▶️ ابدأ» أول", Toast.LENGTH_LONG).show(); return; }
        result.setText(t.length() > 60_000 ? t.substring(0, 60_000) + "\n\n… (الباقي في الملف — «📤 شارك السجل»)" : t);
        web.setVisibility(View.GONE);
        resultBox.setVisibility(View.VISIBLE);
        resultBox.scrollTo(0, 0);
    }

    private void copyLog() {
        String t = fullLog();
        if (t == null) { Toast.makeText(this, "اضغط «▶️ ابدأ» أول", Toast.LENGTH_LONG).show(); return; }
        if (t.length() > 120_000) { Toast.makeText(this, "السجل كبير على النسخ — أرسله ملف", Toast.LENGTH_LONG).show(); shareLog(); return; }
        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("سجل افهم سلة", t));
        Toast.makeText(this, "✅ نسخت السجل (" + (t.length() / 1000) + " ألف حرف)", Toast.LENGTH_SHORT).show();
    }

    private void shareLog() {
        String t = fullLog();
        if (t == null) { Toast.makeText(this, "اضغط «▶️ ابدأ» أول", Toast.LENGTH_LONG).show(); return; }
        share("salla-log.txt", t);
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
            startActivity(Intent.createChooser(i, "شارك السجل"));
        } catch (Exception e) {
            Toast.makeText(this, "⛔ ما قدرت أشارك: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ optional: Claude reads the log (his API key)

    static final String SYSTEM = "أنت تساعد تاجر سعودي عنده تطبيق أندرويد اسمه «مساعد الطلبات» يحوّل رسائل الطلب في الواتساب إلى طلبات في سلة، "
            + "ويعبّي لوحة تاجر سلة (s.salla.sa) تلقائياً داخل متصفح في التطبيق (شكل الجوال). "
            + "بيعطيك سجل قراه التطبيق وهو يتنقل في اللوحة: طلبات الـ API، وكل شاشة بعناصرها وخاناتها ونصها وشجرتها. اكتب بالعربي وبعناوين:\n"
            + "1) خريطة اللوحة: القوائم وتحتها الشاشات وروابطها.\n2) كل شاشة مهمة: وش فيها وكيف توصل لها.\n"
            + "3) الطلبات بالتفصيل: إنشاء طلب جديد، الخانات، الحالات، الشحن والدفع.\n4) طلبات الـ API المفيدة للأتمتة وشكل ردودها.\n"
            + "5) أفكار عملية للتطبيق.\n6) اللي ما وضح من السجل.\nلا تخترع شي مو موجود في السجل.";

    private void understand() {
        if (walking) { Toast.makeText(this, "انتظر يخلص أو اضغط ⏹", Toast.LENGTH_LONG).show(); return; }
        String text = fullLog();
        if (text == null) { Toast.makeText(this, "اضغط «▶️ ابدأ» أول", Toast.LENGTH_LONG).show(); return; }
        String key = prefs().getString("key", "");
        if (key.isEmpty()) { keyDialog(this::understand); return; }
        final String body = text.length() > 200_000 ? text.substring(0, 200_000) : text;
        final String model = prefs().getString("model", DEFAULT_MODEL);
        status.setText("🤖 Claude يقرأ السجل… (دقيقة أو دقيقتين)");
        new Thread(() -> {
            try {
                String answer = ask(key, model, SYSTEM, body);
                writeFile("salla-understanding.md", answer);
                runOnUiThread(() -> {
                    status.setText("✅ Claude فهم اللوحة");
                    result.setText(answer);
                    web.setVisibility(View.GONE);
                    resultBox.setVisibility(View.VISIBLE);
                    resultBox.scrollTo(0, 0);
                });
            } catch (Exception e) {
                runOnUiThread(() -> { status.setText("⛔ ما ضبط"); NoticeActivity.show(this, "🤖 ما ضبط الطلب من Claude", String.valueOf(e.getMessage())); });
            }
        }).start();
    }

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
                    : code == 400 && msg.toLowerCase(java.util.Locale.ROOT).contains("credit") ? "\nالرصيد خلص — شيّك على console.anthropic.com."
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

    private void keyDialog(Runnable then) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        box.addView(tv(this, "مفتاح Claude API من console.anthropic.com ← API Keys. الاستهلاك من رصيد الـ API حقك.", 13, MUTED, false));
        EditText key = input(this, prefs().getString("key", ""), "sk-ant-…", false);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(key, full(this, 48, 10));
        box.addView(tv(this, "الموديل", 12, MUTED, false));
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

    // ------------------------------------------------------------------ small things

    private void showWeb() {
        resultBox.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
    }

    private SharedPreferences prefs() { return getSharedPreferences("ai", MODE_PRIVATE); }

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
