package com.aborazan.shop;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Suggests a reply to a customer's private chat with Claude (the owner's own API key). Nothing is sent: the owner reads it and decides. */
final class Ai {
    private Ai() {}
    static final String MODEL = "claude-haiku-5-5";

    static String key(Context c) { return Data.prefs(c).getString("aiKey", "").trim(); }
    static String about(Context c) { return Data.prefs(c).getString("aiAbout", "").trim(); }

    /** What the shop sells (its ads, not the archived ones, pinned and newest first), so prices in replies are real ones. */
    private static String catalogue(Context c) {
        StringBuilder sb = new StringBuilder();
        int k = 0;
        for (Data.Entry e : Ads.view(Data.load(c, Data.POSTS), "", "", Ads.SORT_NEW)) {
            if (k++ >= 60) break;
            String t = e.desc.trim().replace('\n', ' ');
            if (t.length() > 300) t = t.substring(0, 300) + "…";
            sb.append("- ").append(e.title.trim());
            if (!e.price.trim().isEmpty()) sb.append(" — السعر: ").append(e.price.trim());
            if (!t.isEmpty()) sb.append(" — ").append(t);
            sb.append('\n');
        }
        return sb.length() == 0 ? "(ما فيه إعلانات مسجلة)" : sb.toString();
    }

    /**
     * chat: the visible messages, oldest first, each {"me"|"them", text}. Runs on a background thread.
     * Returns the suggested reply text, or throws with a message the owner can read.
     */
    static String suggest(Context c, List<String[]> chat, String customer) throws Exception {
        String k = key(c);
        if (k.isEmpty()) throw new IllegalStateException("حط مفتاح Claude في متجري ← الإعداد ← 💬 الرد الذكي");
        String system = "أنت تساعد صاحب متجر سعودي يرد على عملائه في الواتساب الخاص. اكتب رداً واحداً جاهزاً يرسله صاحب المتجر باسمه، "
                + "باللهجة السعودية، قصير ومهذب وودود (سطر إلى ثلاثة أسطر)، بدون مقدمات ولا شرح ولا علامات تنصيص. "
                + "استخدم الأسعار والأصناف المكتوبة تحت فقط؛ لا تخترع سعراً ولا صنفاً ولا وعداً بتوصيل أو خصم. "
                + "إذا سأل عن شيء ما تعرفه، قل إنك بتتأكد وترد عليه. إذا طلب العميل ألا يُراسل، اعتذر بلطف واختم.\n\n"
                + "إعلانات المتجر (أصنافه وعروضه):\n" + catalogue(c)
                + (about(c).isEmpty() ? "" : "\nمعلومات المتجر وأسلوب صاحبه:\n" + about(c));
        StringBuilder convo = new StringBuilder();
        for (String[] m : chat) convo.append("me".equals(m[0]) ? "أنا (المتجر): " : "العميل: ").append(m[1]).append('\n');
        String user = "المحادثة مع العميل" + (customer.isEmpty() ? "" : " «" + customer + "»") + " (آخر رسائل ظاهرة، الأقدم أول):\n\n"
                + convo + "\nاكتب الرد المقترح على آخر رسالة من العميل.";
        JSONObject body = new JSONObject()
                .put("model", MODEL)
                .put("max_tokens", 400)
                .put("system", system)
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)));
        HttpURLConnection h = (HttpURLConnection) new URL("https://api.anthropic.com/v1/messages").openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(45000);
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setRequestProperty("content-type", "application/json");
        h.setRequestProperty("x-api-key", k);
        h.setRequestProperty("anthropic-version", "2023-06-01");
        try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = h.getResponseCode();
        String txt;
        try (InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream()) {
            txt = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (code == 401) throw new IllegalStateException("المفتاح غلط — تأكد منه في الإعداد");
        if (code == 402 || txt.contains("credit balance")) throw new IllegalStateException("ما فيه رصيد في حساب Claude");
        if (code == 429) throw new IllegalStateException("طلبات كثيرة — جرّب بعد شوي");
        if (code >= 400) {
            String msg = txt;
            try { msg = new JSONObject(txt).getJSONObject("error").optString("message", txt); } catch (Exception ignored) {}
            throw new IllegalStateException("خطأ من Claude (" + code + "): " + msg);
        }
        JSONArray parts = new JSONObject(txt).getJSONArray("content");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.getJSONObject(i);
            if ("text".equals(p.optString("type"))) out.append(p.optString("text"));
        }
        String s = out.toString().trim();
        if (s.isEmpty()) throw new IllegalStateException("ما جا رد — جرّب مرة ثانية");
        return s;
    }
}
