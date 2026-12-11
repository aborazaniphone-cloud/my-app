package com.aborazan.nasher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * 🔑 «الدخول»: is he signed in on each site? Each site's home opens in a hidden browser (same sign-ins as
 * Nasher's browser) and its words tell: «تسجيل الخروج / حسابي / إعلاناتي» = in, only «تسجيل الدخول» = out,
 * neither or both = can't tell (❔). A guess from the page's words, so it says ❔ rather than guess wrong.
 */
final class Logins {
    private Logins() {}

    static String mark(int v) { return v == 1 ? "🟢" : v == 0 ? "🔴" : "❔"; }

    static String line(Activity c) {
        StringBuilder b = new StringBuilder("🔑 الدخول: ");
        for (int i = 0; i < Sites.ALL.length; i++)
            b.append(i == 0 ? "" : " · ").append(mark(Prefs.login(c, Sites.ALL[i].key))).append(' ').append(Sites.ALL[i].name);
        return b.toString();
    }

    private static final String JS = "(function(){try{var t=(document.body&&document.body.innerText)||'';"
            + "var all=(document.body&&document.body.textContent)||'';"
            // signed in only on hard proof: a «sign out» somewhere in the page (menus included, even hidden)
            + "var i=/تسجيل الخروج|تسجيل خروج|\\bLog ?out\\b|\\bSign ?out\\b/i.test(all);"
            + "var o=/تسجيل الدخول|تسجيل دخول|سجل دخول|سجّل دخول|دخول\\s*\\/\\s*تسجيل|تسجيل\\s*\\/\\s*دخول|\\bLog ?in\\b|\\bSign ?in\\b/i.test(t);"
            + "return i?'in':o?'out':'?';}catch(e){return '?';}})()";

    private static boolean busy;

    /** Check every site, one after the other; «each» runs after each answer (to redraw), «done» at the end. */
    @SuppressLint("SetJavaScriptEnabled")
    static void check(Activity a, ViewGroup host, Runnable each, Runnable done) {
        if (busy) return;
        busy = true;
        WebView w = new WebView(a);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        host.addView(w, new ViewGroup.LayoutParams(1, 1));
        Handler h = new Handler(Looper.getMainLooper());
        final int[] idx = {0};
        final boolean[] answered = {false};
        final Runnable[] next = new Runnable[1];
        next[0] = () -> {
            if (idx[0] >= Sites.ALL.length) {
                busy = false;
                Prefs.loginAt(a, System.currentTimeMillis());
                try { host.removeView(w); w.destroy(); } catch (Exception ignored) {}
                if (done != null) done.run();
                return;
            }
            Sites.Site site = Sites.ALL[idx[0]];
            answered[0] = false;
            final int mine = idx[0];
            w.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView v, String url) {
                    h.postDelayed(() -> {
                        if (answered[0] || idx[0] != mine) return;
                        v.evaluateJavascript(JS, r -> {
                            if (answered[0] || idx[0] != mine) return;
                            answered[0] = true;
                            String x = r == null ? "" : r.replace("\"", "");
                            // a sure answer replaces his own; «can't tell» keeps what he said
                            if ("in".equals(x) || "out".equals(x)) Prefs.login(a, site.key, "in".equals(x) ? 1 : 0);
                            if (each != null) each.run();
                            idx[0]++;
                            h.post(next[0]);
                        });
                    }, 3500);
                }
            });
            h.postDelayed(() -> { // a site that doesn't answer in 20 s: can't tell
                if (answered[0] || idx[0] != mine) return;
                answered[0] = true;
                if (each != null) each.run();
                idx[0]++;
                h.post(next[0]);
            }, 20_000);
            w.loadUrl(site.home);
        };
        h.post(next[0]);
    }
}
