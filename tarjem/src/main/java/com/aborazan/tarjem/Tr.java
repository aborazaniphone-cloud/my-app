package com.aborazan.tarjem;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Chinese → Arabic / English.
 * First Google Translate over the internet (best quality, many lines in one request),
 * and if there is no internet, the offline model on the phone (if it was downloaded).
 * Every translation is kept in memory, so the same words are never asked twice.
 */
final class Tr {
    private Tr() {}

    private static final int MAX_CACHE = 6000;
    private static final Map<String, String> cache = new LinkedHashMap<String, String>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > MAX_CACHE; }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(4);
    /** Set when the last run had to use the offline model or failed — shown to the user. */
    static volatile String lastProblem = null;

    static boolean hasChinese(CharSequence s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0x3400 && ch <= 0x4DBF) || (ch >= 0xF900 && ch <= 0xFAFF)) return true;
        }
        return false;
    }

    private static String clean(String s) { return s.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim(); }

    /** Translates all the texts (blocking — call it off the main thread). Missing ones are left out of the map. */
    static Map<String, String> run(List<String> texts, String lang) {
        lastProblem = null;
        HashMap<String, String> out = new HashMap<>();
        LinkedHashSet<String> todo = new LinkedHashSet<>();
        synchronized (cache) {
            for (String t : texts) {
                String c = clean(t);
                if (c.isEmpty()) continue;
                String hit = cache.get(lang + "|" + c);
                if (hit != null) out.put(t, hit); else todo.add(c);
            }
        }
        if (!todo.isEmpty()) {
            // chunks of up to ~1500 characters / 40 lines, sent in parallel
            List<List<String>> chunks = new ArrayList<>();
            List<String> cur = new ArrayList<>();
            int len = 0;
            for (String s : todo) {
                if (!cur.isEmpty() && (len + s.length() > 1500 || cur.size() >= 40)) { chunks.add(cur); cur = new ArrayList<>(); len = 0; }
                cur.add(s);
                len += s.length() + 1;
            }
            if (!cur.isEmpty()) chunks.add(cur);

            List<Future<Map<String, String>>> fs = new ArrayList<>();
            for (List<String> ch : chunks) fs.add(pool.submit(() -> chunk(ch, lang)));
            HashMap<String, String> got = new HashMap<>();
            for (Future<Map<String, String>> f : fs) {
                try { got.putAll(f.get(20, TimeUnit.SECONDS)); } catch (Exception ignored) {}
            }
            synchronized (cache) { for (Map.Entry<String, String> e : got.entrySet()) cache.put(lang + "|" + e.getKey(), e.getValue()); }
            for (String t : texts) {
                if (out.containsKey(t)) continue;
                String v = got.get(clean(t));
                if (v != null) out.put(t, v);
            }
        }
        return out;
    }

    /** One text, for the share / test box. */
    static String one(String text, String lang) {
        List<String> l = new ArrayList<>();
        for (String line : text.split("\n")) if (!line.trim().isEmpty()) l.add(line);
        Map<String, String> m = run(l, lang);
        StringBuilder sb = new StringBuilder();
        for (String line : l) {
            if (sb.length() > 0) sb.append('\n');
            String v = m.get(line);
            sb.append(v != null ? v : line);
        }
        return sb.toString();
    }

    private static Map<String, String> chunk(List<String> src, String lang) {
        HashMap<String, String> m = new HashMap<>();
        try {
            List<String> res = online(String.join("\n", src), lang);
            if (res.size() == src.size()) {
                for (int i = 0; i < src.size(); i++) if (!res.get(i).isEmpty()) m.put(src.get(i), res.get(i));
                return m;
            }
            // lines got merged by the translator: ask one by one
            for (String s : src) {
                List<String> r = online(s, lang);
                String v = String.join(" ", r).trim();
                if (!v.isEmpty()) m.put(s, v);
            }
            return m;
        } catch (Exception e) {
            // no internet → offline model
            for (String s : src) {
                if (m.containsKey(s)) continue;
                String v = offline(s, lang);
                if (v == null) { lastProblem = "ما فيه نت، ونموذج الترجمة بدون نت مو منزّل"; break; }
                m.put(s, v);
                lastProblem = "ترجمة بدون نت (أقل دقة)";
            }
            return m;
        }
    }

    private static List<String> online(String q, String lang) throws Exception {
        URL u = new URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=zh-CN&tl=" + lang + "&dt=t&ie=UTF-8&oe=UTF-8");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(10000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
        byte[] body = ("q=" + URLEncoder.encode(q, "UTF-8")).getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = c.getOutputStream()) { os.write(body); }
        if (c.getResponseCode() != 200) throw new Exception("http " + c.getResponseCode());
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream is = c.getInputStream()) {
            byte[] b = new byte[8192];
            int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
        }
        JSONArray segs = new JSONArray(bo.toString("UTF-8")).getJSONArray(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segs.length(); i++) {
            JSONArray seg = segs.optJSONArray(i);
            if (seg == null || seg.isNull(0)) continue;
            sb.append(seg.getString(0));
        }
        List<String> out = new ArrayList<>();
        for (String line : sb.toString().split("\n", -1)) out.add(line.trim());
        // the translator sometimes drops a trailing empty line
        while (out.size() > 1 && out.get(out.size() - 1).isEmpty() && !q.endsWith("\n")) out.remove(out.size() - 1);
        return out;
    }

    // ------------------------------------------------------------------ offline

    private static final Map<String, Translator> offline = new HashMap<>();

    static Translator translator(String lang) {
        synchronized (offline) {
            Translator t = offline.get(lang);
            if (t == null) {
                t = Translation.getClient(new TranslatorOptions.Builder()
                        .setSourceLanguage(TranslateLanguage.CHINESE)
                        .setTargetLanguage("en".equals(lang) ? TranslateLanguage.ENGLISH : TranslateLanguage.ARABIC)
                        .build());
                offline.put(lang, t);
            }
            return t;
        }
    }

    private static String offline(String s, String lang) {
        try { return Tasks.await(translator(lang).translate(s), 8, TimeUnit.SECONDS); }
        catch (Exception e) { return null; }
    }
}
