package com.aborazan.nasher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 🛰️ «وضع Claude» (temporary): a GitHub issue in his private repo is the line between this phone and Claude.
 * Nasher writes what it sees as comments starting «📱»; Claude writes commands as comments starting «🛰️».
 * The key is his (pasted in ⚙️), stays on the phone, and is used for this issue only. Network calls: never on the UI thread.
 */
final class Remote {
    private Remote() {}

    static final String REPO = "aborazaniphone-cloud/my-app";
    static final String TITLE = "🛰️ ناشر ↔ Claude";

    /** One GitHub API call: the answer's text, or an exception with GitHub's words. */
    static String call(String token, String method, String path, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com" + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("Authorization", "Bearer " + token.trim());
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("User-Agent", "Nasher");
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) b.write(buf, 0, n); in.close(); }
        String text = b.toString("UTF-8");
        if (code >= 400) {
            String msg = text;
            try { msg = new JSONObject(text).optString("message", text); } catch (Exception ignored) {}
            throw new Exception("GitHub " + code + ": " + msg);
        }
        return text;
    }

    /** The open line's issue number: the one already there, else a new one. */
    static int issue(String token) throws Exception {
        JSONArray l = new JSONArray(call(token, "GET", "/repos/" + REPO + "/issues?state=open&per_page=50", null));
        for (int i = 0; i < l.length(); i++) {
            JSONObject x = l.getJSONObject(i);
            if (TITLE.equals(x.optString("title")) && !x.has("pull_request")) return x.getInt("number");
        }
        JSONObject made = new JSONObject(call(token, "POST", "/repos/" + REPO + "/issues", new JSONObject()
                .put("title", TITLE)
                .put("body", "خط مؤقت بين «ناشر» في الجوال وClaude.\n📱 = اللي يشوفه ناشر، 🛰️ = أوامر Claude.\nاقفله واحذفه بعد التجربة.")));
        return made.getInt("number");
    }

    static void say(String token, int issue, String text) throws Exception {
        if (text.length() > 60_000) text = text.substring(0, 60_000) + "\n…(انقص)";
        call(token, "POST", "/repos/" + REPO + "/issues/" + issue + "/comments", new JSONObject().put("body", text));
    }

    /** The comments after «afterId» (oldest first). */
    static JSONArray since(String token, int issue, long afterId) throws Exception {
        JSONArray out = new JSONArray();
        for (int page = 1; page <= 10; page++) {
            JSONArray l = new JSONArray(call(token, "GET", "/repos/" + REPO + "/issues/" + issue + "/comments?per_page=100&page=" + page, null));
            for (int i = 0; i < l.length(); i++) if (l.getJSONObject(i).getLong("id") > afterId) out.put(l.getJSONObject(i));
            if (l.length() < 100) break;
        }
        return out;
    }
}
