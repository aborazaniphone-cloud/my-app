package com.aborazan.salla;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 🧠 Claude for the app's own steps (owners only, his key from «🤖 المساعد» settings, kept on this phone):
 * tidying a messy order message, and finding a control when Salla changed its page. Blocking: call off the UI thread.
 */
final class Brain {
    private Brain() {}
    private static final String API = "https://api.anthropic.com/v1/messages";
    private static final String DEF_MODEL = "claude-haiku-5-5", OLD_MODEL = "claude-haiku-4-5";

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("assist", Context.MODE_PRIVATE); }
    static boolean ready(Context c) { return License.owner(c) && !p(c).getString("key", "").isEmpty(); }

    /** The reply's text, or null (and why in err[0]). */
    static String ask(Context c, String system, String user, int maxTokens, String[] err) {
        String key = p(c).getString("key", "");
        if (key.isEmpty()) { if (err != null) err[0] = "ما فيه مفتاح"; return null; }
        String model = p(c).getString("model", DEF_MODEL);
        String[] r = call(key, model, system, user, maxTokens);
        if ("404".equals(r[0]) && DEF_MODEL.equals(model)) {
            r = call(key, OLD_MODEL, system, user, maxTokens);
            if ("200".equals(r[0])) p(c).edit().putString("model", OLD_MODEL).apply();
        }
        if (!"200".equals(r[0])) { if (err != null) err[0] = "خطأ " + r[0]; return null; }
        try {
            JSONArray content = new JSONObject(r[1]).optJSONArray("content");
            StringBuilder tx = new StringBuilder();
            if (content != null) for (int i = 0; i < content.length(); i++) { JSONObject o = content.optJSONObject(i); if (o != null && "text".equals(o.optString("type"))) tx.append(o.optString("text")); }
            return tx.toString();
        } catch (Exception e) { if (err != null) err[0] = "رد غريب"; return null; }
    }

    /** The first {...} in a reply. */
    static JSONObject json(String s) {
        if (s == null) return null;
        int a = s.indexOf('{'), z = s.lastIndexOf('}');
        if (a < 0 || z <= a) return null;
        try { return new JSONObject(s.substring(a, z + 1)); } catch (Exception e) { return null; }
    }

    // ---------- 🧠 what it learned about Salla's pages, per phone (a CSS selector per step)
    private static SharedPreferences learnP(Context c) { return c.getSharedPreferences("learn", Context.MODE_PRIVATE); }
    static String learned(Context c, String step) { return learnP(c).getString(step, ""); }
    static void learn(Context c, String step, String sel) { learnP(c).edit().putString(step, sel).apply(); }
    static void forget(Context c, String step) { learnP(c).edit().remove(step).apply(); }
    /** All of it, for the page: window.__learn = {...} */
    static String learnedJson(Context c) {
        JSONObject o = new JSONObject();
        try { for (java.util.Map.Entry<String, ?> e : learnP(c).getAll().entrySet()) o.put(e.getKey(), String.valueOf(e.getValue())); } catch (Exception ignored) {}
        return o.toString();
    }

    private static String[] call(String key, String model, String sys, String q, int maxTokens) {
        try {
            JSONObject body = new JSONObject()
                    .put("model", model).put("max_tokens", maxTokens).put("system", sys)
                    .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", q)));
            HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
            h.setRequestMethod("POST");
            h.setConnectTimeout(15000); h.setReadTimeout(45000);
            h.setDoOutput(true);
            h.setRequestProperty("content-type", "application/json");
            h.setRequestProperty("x-api-key", key);
            h.setRequestProperty("anthropic-version", "2023-06-01");
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
            int code = h.getResponseCode();
            InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) b.write(buf, 0, n); in.close(); }
            return new String[]{String.valueOf(code), b.toString("UTF-8")};
        } catch (Exception e) {
            return new String[]{"0", String.valueOf(e.getMessage())};
        }
    }
}
