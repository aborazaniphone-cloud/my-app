package com.aborazan.salla;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

/**
 * The spoken «your order is in». With his four recorded pieces: his voice for the words, the phone's voice for the
 * name, the order number and the amount, joined into one .wav. Without them: all in the phone's voice.
 */
final class Voice {
    interface Done { void ok(File f); void fail(String why); }

    static final int RATE = 24000; // his pieces are recorded at this rate; the phone's parts are brought to it
    static final String[] PIECES = {"قبل الاسم", "قبل رقم الطلب", "قبل المبلغ", "الختام"};
    static final String[] EXAMPLES = {
            "«يا هلا ويا مرحبا بـ…»",
            "«…وصلنا طلبك الحمد لله، ورقمه…»",
            "«…والمبلغ…»",
            "«…ريال. الله يحييك، ونتشرف بخدمتك دايم.»"};

    static File clip(Context c, int i) {
        File d = new File(c.getFilesDir(), "voice");
        if (!d.exists()) d.mkdirs();
        return new File(d, "clip" + (i + 1) + ".pcm");
    }

    static boolean clipsReady(Context c) {
        for (int i = 0; i < 4; i++) if (clip(c, i).length() < RATE / 5) return false;
        return true;
    }

    static String digitsSpaced(String s) {
        StringBuilder no = new StringBuilder();
        for (char ch : (s == null ? "" : s).toCharArray()) if (Character.isDigit(ch)) no.append(ch).append(' ');
        return no.toString().trim();
    }

    static final String OLD_TPL = "السلام عليكم {الاسم}. تم إضافة طلبك في نظامنا برقم {رقم_الطلب}. المبلغ {المبلغ} ريال. شاكرين لك ثقتك.";
    static final String DEFAULT_TPL = "هلا والله {الاسم}، وصلنا طلبك رقم {رقم_الطلب} بمبلغ {المبلغ} ريال، وأبشر بسعدك. شاكرين لك ثقتك.";

    static final String DEFAULT_TPL_UNPAID = "هلا والله {الاسم}، تم إنشاء طلبك رقم {رقم_الطلب} بمبلغ {المبلغ} ريال، وهو بانتظار الدفع. أرسلت لك رابط الدفع في الرسالة، وأول ما تدفع نشحن لك طلبك. شاكرين لك ثقتك.";

    /** The text for this order: paid or waiting for payment. */
    static String tpl(Context c, Order o) {
        if (o != null && !o.paid()) { String t = Order.prefs(c).getString("voiceTplUnpaid", DEFAULT_TPL_UNPAID); return t.trim().isEmpty() ? DEFAULT_TPL_UNPAID : t; }
        return tpl(c);
    }

    /** His text; the old stiff default is moved to the new one (his own text is never touched). */
    static String tpl(Context c) {
        String t = Order.prefs(c).getString("voiceTpl", DEFAULT_TPL);
        return OLD_TPL.equals(t) ? DEFAULT_TPL : t;
    }

    /** All in the phone's voice: his text from «🎙️ الرسالة الصوتية», with the name, number and amount filled in. */
    static String text(Context c, Order o) {
        return fill(tpl(c, o), o.name == null ? "" : o.name.trim(), o.sallaNo, o.total);
    }

    /** For ElevenLabs: the number digit by digit, a light pause between each («3، 0، 2…»). */
    static String textNatural(Context c, Order o) {
        return fillNatural(tpl(c, o), o.name == null ? "" : o.name.trim(), o.sallaNo, o.total);
    }

    static String fillNatural(String tpl, String name, String no, String total) {
        return tpl.replace("{الاسم}", name == null ? "" : name)
                .replace("{رقم_الطلب}", digitsSpaced(no).replace(" ", "، "))
                .replace("{المبلغ}", total == null ? "" : total.trim())
                .replaceAll("[ \\t]{2,}", " ").trim();
    }

    static String fill(String tpl, String name, String no, String total) {
        return tpl.replaceAll("\\[[A-Za-z _-]{1,30}\\]", " ") // ElevenLabs' [warm]-style tags mean nothing to the phone
                .replace("{الاسم}", name == null ? "" : name)
                .replace("{رقم_الطلب}", digitsSpaced(no))
                .replace("{المبلغ}", total == null ? "" : total.trim())
                .replaceAll("\\s+([،,.])", "$1").replaceAll("[ \\t]{2,}", " ").trim();
    }

    // ------------------------------------------------------------------ ElevenLabs (his cloned voice)

    static final String EL_VOICE_DEFAULT = "VLV6oM2S5mh4LWTD0MHt";
    static final String[] EL_MODELS = {"eleven_v4", "eleven_multilingual_v2"};

    /** Keys and voice ids are plain [A-Za-z0-9_-]: a paste can bring hidden marks (RTL, new line) that Android refuses in a header. */
    static String clean(String s) { return s == null ? "" : s.replaceAll("[^A-Za-z0-9_\\-]", ""); }
    static String elKey(Context c) { return clean(Order.prefs(c).getString("elKey", "")); }
    static String elVoice(Context c) { return clean(Order.prefs(c).getString("elVoice", EL_VOICE_DEFAULT)); }
    /** Which voice speaks: "eleven", "nabrah" or "phone" (old setups: ElevenLabs unless he turned it off). */
    static String provider(Context c) {
        String p = Order.prefs(c).getString("voiceProvider", "");
        if (!p.isEmpty()) return p;
        return Order.prefs(c).getBoolean("elOn", true) ? "eleven" : "phone";
    }
    static boolean elevenOn(Context c) {
        return "eleven".equals(provider(c)) && !elKey(c).isEmpty() && !elVoice(c).isEmpty();
    }

    /** One line in his own voice from ElevenLabs, to a .wav (24 kHz) with a second of silence at the end. */
    static void eleven(Context c, String text, File out, Done d) {
        final String key = elKey(c), voice = elVoice(c);
        new Thread(() -> {
            String why = "";
            float stab = Order.prefs(c).getFloat("elStab", 0.35f);
            String[] models = {EL_MODELS[0], EL_MODELS[0], EL_MODELS[1]};
            boolean[] withSettings = {true, false, true};
            for (int a = 0; a < models.length; a++) {
                String model = models[a];
                java.net.HttpURLConnection h = null;
                try {
                    java.net.URL u = new java.net.URL("https://api.elevenlabs.io/v1/text-to-speech/"
                            + java.net.URLEncoder.encode(voice, "UTF-8") + "?output_format=pcm_24000");
                    h = (java.net.HttpURLConnection) u.openConnection();
                    h.setConnectTimeout(15000);
                    h.setReadTimeout(45000);
                    h.setRequestMethod("POST");
                    h.setDoOutput(true);
                    h.setRequestProperty("xi-api-key", key);
                    h.setRequestProperty("Content-Type", "application/json");
                    h.setRequestProperty("Accept", "audio/pcm");
                    org.json.JSONObject body = new org.json.JSONObject();
                    body.put("text", text);
                    body.put("model_id", model);
                    if (withSettings[a]) {
                        org.json.JSONObject vs = new org.json.JSONObject();
                        vs.put("stability", (double) stab);
                        vs.put("similarity_boost", 0.8);
                        body.put("voice_settings", vs);
                    }
                    try (java.io.OutputStream w = h.getOutputStream()) { w.write(body.toString().getBytes("UTF-8")); }
                    int code = h.getResponseCode();
                    if (code == 200) {
                        byte[] pcm;
                        try (InputStream in = h.getInputStream()) { pcm = readStream(in); }
                        if (pcm.length < RATE / 2) { why = "رجع صوت فاضي"; continue; }
                        ByteArrayOutputStream all = new ByteArrayOutputStream();
                        all.write(pcm, 0, pcm.length - (pcm.length & 1));
                        all.write(new byte[RATE * 2], 0, RATE * 2); // + 1 s of silence at the end
                        writeWav(out, all.toByteArray(), RATE);
                        d.ok(out);
                        return;
                    }
                    String err = "";
                    try (InputStream in = h.getErrorStream()) { if (in != null) err = new String(readStream(in), "UTF-8"); } catch (Exception ignored) {}
                    if (code == 401) { d.fail("ElevenLabs: المفتاح غلط أو ما له صلاحية Text to Speech"); return; }
                    if (err.contains("quota") || err.contains("credits")) { d.fail("ElevenLabs: خلص الرصيد"); return; }
                    if (err.contains("voice_not_found")) { d.fail("ElevenLabs: الـ Voice ID غلط"); return; }
                    why = "ElevenLabs " + code + ": " + (err.length() > 160 ? err.substring(0, 160) : err);
                    if (withSettings[a] && a == 0 && !err.contains("stability") && !err.contains("voice_settings")) a++; // the settings weren't the problem: next model
                    // anything else (e.g. this model isn't open to him): try the next model
                } catch (IllegalArgumentException e) {
                    d.fail("ElevenLabs: المفتاح فيه حروف غريبة — الصقه من جديد");
                    return;
                } catch (Exception e) {
                    why = "ElevenLabs: ما فيه اتصال (" + e.getClass().getSimpleName() + ")";
                } finally { if (h != null) h.disconnect(); }
            }
            d.fail(why);
        }).start();
    }

    private static byte[] readStream(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        return o.toByteArray();
    }

    // ------------------------------------------------------------------ Nabrah (Saudi voices, his clones too)

    static final String NB_API = "https://api.nabrah.ai/api/ext";
    static String nbKey(Context c) { return clean(Order.prefs(c).getString("nbKey", "")); }
    static String nbVoice(Context c) { return Order.prefs(c).getString("nbVoice", "").trim(); }
    static String nbModel(Context c) { return Order.prefs(c).getString("nbModel", "nabrah_tts_v2"); }
    static boolean nabrahOn(Context c) { return "nabrah".equals(provider(c)) && !nbKey(c).isEmpty() && !nbVoice(c).isEmpty(); }

    interface Voices { void ok(java.util.List<String[]> v); void fail(String why); }

    /** His Nabrah voices (his clones first): {id, name, ready, public}. */
    static void nabrahVoices(Context c, Voices cb) {
        final String key = nbKey(c);
        new Thread(() -> {
            java.net.HttpURLConnection h = null;
            try {
                h = (java.net.HttpURLConnection) new java.net.URL(NB_API + "/tts/voices").openConnection();
                h.setConnectTimeout(15000); h.setReadTimeout(30000);
                h.setRequestProperty("X-API-Key", key);
                int code = h.getResponseCode();
                if (code == 401 || code == 403) { cb.fail("نبرة: المفتاح غلط"); return; }
                String body;
                try (InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream()) { body = new String(readStream(in), "UTF-8"); }
                if (code >= 400) { cb.fail("نبرة " + code + ": " + (body.length() > 160 ? body.substring(0, 160) : body)); return; }
                org.json.JSONArray a = new org.json.JSONObject(body).optJSONArray("voices");
                java.util.List<String[]> mine = new java.util.ArrayList<>(), pub = new java.util.ArrayList<>();
                for (int i = 0; a != null && i < a.length(); i++) {
                    org.json.JSONObject v = a.getJSONObject(i);
                    String[] r = {v.optString("id"), v.optString("name"), String.valueOf(v.optBoolean("is_ready", true)), String.valueOf(v.optBoolean("is_public"))};
                    (v.optBoolean("is_public") ? pub : mine).add(r);
                }
                mine.addAll(pub);
                cb.ok(mine);
            } catch (IllegalArgumentException e) { cb.fail("نبرة: المفتاح فيه حروف غريبة — الصقه من جديد"); }
            catch (Exception e) { cb.fail("نبرة: ما فيه اتصال (" + e.getClass().getSimpleName() + ")"); }
            finally { if (h != null) h.disconnect(); }
        }).start();
    }

    /** One line in the chosen Nabrah voice, to a .wav with a second of silence at the end. */
    static void nabrah(Context c, String text, File out, Done d) {
        final String key = nbKey(c), voice = nbVoice(c), first = nbModel(c);
        final String[] models = first.equals("nabrah_tts_v1") ? new String[]{"nabrah_tts_v1"} : new String[]{first, "nabrah_tts_v1"};
        new Thread(() -> {
            String why = "";
            for (String model : models) {
                java.net.HttpURLConnection h = null;
                try {
                    h = (java.net.HttpURLConnection) new java.net.URL(NB_API + "/tts/generations").openConnection();
                    h.setConnectTimeout(15000); h.setReadTimeout(60000);
                    h.setRequestMethod("POST"); h.setDoOutput(true);
                    h.setRequestProperty("X-API-Key", key);
                    h.setRequestProperty("Content-Type", "application/json");
                    org.json.JSONObject body = new org.json.JSONObject();
                    body.put("model", model).put("voice", voice).put("input", text).put("response_format", "wav");
                    try (java.io.OutputStream w = h.getOutputStream()) { w.write(body.toString().getBytes("UTF-8")); }
                    int code = h.getResponseCode();
                    if (code == 200) {
                        byte[] b;
                        try (InputStream in = h.getInputStream()) { b = readStream(in); }
                        File tmp = new File(out.getParentFile(), "nb-" + out.getName());
                        try (FileOutputStream fo = new FileOutputStream(tmp)) { fo.write(b); }
                        short[] s = readWav(tmp);
                        tmp.delete();
                        if (s.length < 1000) { why = "نبرة: رجع صوت فاضي"; continue; }
                        int rate = lastRate;
                        short[] p = new short[s.length + rate]; // + 1 s of silence at the end
                        System.arraycopy(s, 0, p, 0, s.length);
                        writeWav(out, bytes(p), rate);
                        d.ok(out);
                        return;
                    }
                    String err = "";
                    try (InputStream in = h.getErrorStream()) { if (in != null) err = new String(readStream(in), "UTF-8"); } catch (Exception ignored) {}
                    if (code == 401 || code == 403) { d.fail("نبرة: المفتاح غلط أو ما له صلاحية"); return; }
                    if (code == 402 || err.contains("credit") || err.contains("رصيد")) { d.fail("نبرة: خلص الرصيد"); return; }
                    why = "نبرة " + code + ": " + (err.length() > 160 ? err.substring(0, 160) : err);
                } catch (IllegalArgumentException e) { d.fail("نبرة: المفتاح فيه حروف غريبة — الصقه من جديد"); return; }
                catch (Exception e) { why = "نبرة: ما فيه اتصال (" + e.getClass().getSimpleName() + ")"; }
                finally { if (h != null) h.disconnect(); }
            }
            d.fail(why);
        }).start();
    }

    /** The message for this order in the chosen voice (ElevenLabs / Nabrah); else his pieces + the phone; else the phone's voice. */
    static void build(Context c, Order o, File out, Done d) {
        if (nabrahOn(c)) {
            nabrah(c, textNatural(c, o), out, new Done() {
                @Override public void ok(File f) { Pilot.note("🔊 نبرة ✓"); d.ok(f); }
                @Override public void fail(String why) { Pilot.note("🔊 " + why + " → صوت الجوال"); buildLocal(c, o, out, d); }
            });
            return;
        }
        if (!elevenOn(c)) { buildLocal(c, o, out, d); return; }
        eleven(c, textNatural(c, o), out, new Done() {
            @Override public void ok(File f) { Pilot.note("🔊 ElevenLabs ✓"); d.ok(f); }
            @Override public void fail(String why) {
                Pilot.note("🔊 " + why + " → صوت الجوال");
                buildLocal(c, o, out, d);
            }
        });
    }

    static void buildLocal(Context c, Order o, File out, Done d) {
        if (!clipsReady(c) || !o.paid()) { make(c, text(c, o), out, d); return; }
        String name = o.name == null || o.name.trim().isEmpty() ? "" : o.name.trim();
        String[] parts = {name, digitsSpaced(o.sallaNo), o.total == null ? "" : o.total.trim()};
        File[] files = new File[3];
        for (int i = 0; i < 3; i++) files[i] = new File(out.getParentFile(), "tts" + i + "-" + out.getName());
        speakAll(c, parts, files, new Runnable() {
            @Override public void run() {
                try {
                    ByteArrayOutputStream pcm = new ByteArrayOutputStream();
                    short[] gap = new short[RATE * 12 / 100];
                    for (int i = 0; i < 4; i++) {
                        put(pcm, readPcm(clip(c, i)));
                        if (i < 3 && files[i].length() > 0) {
                            put(pcm, gap);
                            put(pcm, trim(resample(readWav(files[i])), 150));
                            put(pcm, gap);
                        }
                    }
                    put(pcm, new short[RATE]); // + 1 s of silence at the end
                    writeWav(out, pcm.toByteArray());
                    for (File f : files) f.delete();
                    d.ok(out);
                } catch (Exception e) { d.fail("ما قدر يركّب الصوت: " + e.getMessage()); }
            }
        }, d);
    }

    /** One phone-voice line to a .wav. */
    static void make(Context c, String text, File out, Done d) {
        speakAll(c, new String[]{text}, new File[]{out}, () -> {
            try {
                short[] s = readWav(out);
                int rate = lastRate;
                short[] p = new short[s.length + rate]; // + 1 s of silence at the end
                System.arraycopy(s, 0, p, 0, s.length);
                writeWav(out, bytes(p), rate);
            } catch (Exception ignored) {}
            d.ok(out);
        }, d);
    }

    private static void speakAll(Context c, String[] texts, File[] outs, Runnable then, Done d) {
        final TextToSpeech[] t = new TextToSpeech[1];
        t[0] = new TextToSpeech(c.getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS) { d.fail("محرك الصوت ما اشتغل"); return; }
            int r = t[0].setLanguage(new Locale("ar"));
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                t[0].shutdown();
                d.fail("ما فيه صوت عربي في الجوال (الإعدادات ← تحويل النص إلى كلام)");
                return;
            }
            t[0].setSpeechRate(0.95f);
            android.speech.tts.Voice v = pick(c, t[0]);
            if (v != null) t[0].setVoice(v);
            final int[] left = {0};
            for (String s : texts) if (s != null && !s.isEmpty()) left[0]++;
            if (left[0] == 0) { t[0].shutdown(); then.run(); return; }
            final boolean[] failed = {false};
            t[0].setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) {
                    synchronized (left) { if (--left[0] == 0 && !failed[0]) { t[0].shutdown(); then.run(); } }
                }
                @Override public void onError(String id) {
                    synchronized (left) { if (!failed[0]) { failed[0] = true; t[0].shutdown(); d.fail("ما قدر يسجّل الصوت"); } }
                }
            });
            for (int i = 0; i < texts.length; i++) {
                if (texts[i] == null || texts[i].isEmpty()) continue;
                if (t[0].synthesizeToFile(texts[i], new Bundle(), outs[i], "p" + i) != TextToSpeech.SUCCESS) {
                    synchronized (left) { if (!failed[0]) { failed[0] = true; t[0].shutdown(); d.fail("ما قدر يسجّل الصوت"); } }
                    return;
                }
            }
        });
    }

    /** Arabic voices on this phone, best first (Saudi first, then quality). */
    static java.util.List<android.speech.tts.Voice> arabic(TextToSpeech t) {
        java.util.List<android.speech.tts.Voice> l = new java.util.ArrayList<>();
        try {
            for (android.speech.tts.Voice v : t.getVoices())
                if (v.getLocale() != null && "ar".equals(v.getLocale().getLanguage())
                        && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) l.add(v);
        } catch (Exception ignored) {}
        java.util.Collections.sort(l, (a, b) -> {
            int sa = "SA".equals(a.getLocale().getCountry()) ? 1 : 0, sb = "SA".equals(b.getLocale().getCountry()) ? 1 : 0;
            if (sa != sb) return sb - sa;
            if (a.getQuality() != b.getQuality()) return b.getQuality() - a.getQuality();
            return a.getName().compareTo(b.getName());
        });
        return l;
    }

    /** The voice he chose in «🎙️ الرسالة الصوتية», else the best Arabic one. */
    static android.speech.tts.Voice pick(Context c, TextToSpeech t) {
        java.util.List<android.speech.tts.Voice> l = arabic(t);
        String want = Order.prefs(c).getString("ttsVoice", "");
        for (android.speech.tts.Voice v : l) if (v.getName().equals(want)) return v;
        return l.isEmpty() ? null : l.get(0);
    }

    // ------------------------------------------------------------------ sound files

    /** A recorded piece: 16-bit mono little-endian at RATE. */
    static short[] readPcm(File f) throws Exception {
        byte[] b = readAll(f);
        short[] s = new short[b.length / 2];
        for (int i = 0; i < s.length; i++) s[i] = (short) ((b[2 * i] & 0xFF) | (b[2 * i + 1] << 8));
        return s;
    }

    static void writePcm(File f, short[] s) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(bytes(s)); }
    }

    private static int lastRate = RATE;

    /** A .wav from the phone's voice, as mono samples (its rate kept in lastRate). */
    static short[] readWav(File f) throws Exception {
        byte[] b = readAll(f);
        int rate = RATE, ch = 1, bits = 16, p = 12, dataAt = -1, dataLen = 0;
        while (p + 8 <= b.length) {
            String id = new String(b, p, 4, "US-ASCII");
            int len = le32(b, p + 4);
            if (id.equals("fmt ")) { ch = le16(b, p + 10); rate = le32(b, p + 12); bits = le16(b, p + 22); }
            else if (id.equals("data")) { dataAt = p + 8; dataLen = Math.min(len < 0 ? b.length : len, b.length - dataAt); break; }
            p += 8 + len + (len & 1);
        }
        if (dataAt < 0 || bits != 16) throw new Exception("ملف صوت غير معروف");
        int n = dataLen / 2 / ch;
        short[] s = new short[n];
        for (int i = 0; i < n; i++) {
            int sum = 0;
            for (int k = 0; k < ch; k++) { int o = dataAt + 2 * (i * ch + k); sum += (short) ((b[o] & 0xFF) | (b[o + 1] << 8)); }
            s[i] = (short) (sum / ch);
        }
        lastRate = rate;
        return s;
    }

    /** The last read .wav brought to RATE. */
    static short[] resample(short[] s) {
        if (lastRate == RATE || s.length == 0) return s;
        int n = (int) ((long) s.length * RATE / lastRate);
        short[] r = new short[n];
        for (int i = 0; i < n; i++) {
            double x = (double) i * lastRate / RATE;
            int a = (int) x;
            int b = Math.min(a + 1, s.length - 1);
            double f = x - a;
            r[i] = (short) Math.round(s[a] * (1 - f) + s[b] * f);
        }
        return r;
    }

    /** Cuts the silence at both ends, keeping 80 ms. */
    static short[] trim(short[] s, int threshold) {
        int a = 0, b = s.length - 1;
        while (a < s.length && Math.abs(s[a]) < threshold) a++;
        while (b > a && Math.abs(s[b]) < threshold) b--;
        if (a >= b) return s;
        a = Math.max(0, a - RATE * 8 / 100);
        b = Math.min(s.length - 1, b + RATE * 30 / 100); // keep the soft end of the last word
        short[] r = new short[b - a + 1];
        System.arraycopy(s, a, r, 0, r.length);
        return r;
    }

    static void writeWav(File f, byte[] pcm) throws Exception { writeWav(f, pcm, RATE); }

    static void writeWav(File f, byte[] pcm, int rate) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(new byte[]{'R', 'I', 'F', 'F'}); o.write(i32(36 + pcm.length));
            o.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}); o.write(i32(16));
            o.write(i16(1)); o.write(i16(1)); o.write(i32(rate)); o.write(i32(rate * 2)); o.write(i16(2)); o.write(i16(16));
            o.write(new byte[]{'d', 'a', 't', 'a'}); o.write(i32(pcm.length));
            o.write(pcm);
        }
    }

    private static void put(ByteArrayOutputStream o, short[] s) { byte[] b = bytes(s); o.write(b, 0, b.length); }
    static byte[] bytes(short[] s) {
        byte[] b = new byte[s.length * 2];
        for (int i = 0; i < s.length; i++) { b[2 * i] = (byte) s[i]; b[2 * i + 1] = (byte) (s[i] >> 8); }
        return b;
    }
    private static byte[] readAll(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }
    private static int le16(byte[] b, int p) { return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8); }
    private static int le32(byte[] b, int p) { return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8) | ((b[p + 2] & 0xFF) << 16) | ((b[p + 3] & 0xFF) << 24); }
    private static byte[] i16(int v) { return new byte[]{(byte) v, (byte) (v >> 8)}; }
    private static byte[] i32(int v) { return new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)}; }
}
