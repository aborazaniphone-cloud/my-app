package com.aborazan.tasmee;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * تسميع: the Quran recitation page (assets/web) in a WebView, served from
 * https://tasmee.local/ so fetch(), modules, WASM and the microphone work (a secure origin).
 *
 * Voice: the page runs the tilawa engine (a model trained on Quran recitation) on the
 * microphone through getUserMedia; this class grants that. If tilawa can't load, the page
 * falls back to the phone's Google speech recognizer through the TasmeeNative bridge.
 */
public class MainActivity extends Activity {
    private static final String HOST = "tasmee.local";
    private static final int REQ_MIC = 1;
    private static final int REQ_WEB_MIC = 2;
    private static final int REQ_MIC_ONCE = 3;
    // not STREAM_MUSIC: the spoken alerts and the reciter play there
    private static final int[] BEEP_STREAMS = { AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM };

    private WebView web;
    private SpeechRecognizer sr;
    private boolean want = false;
    private boolean muted = false;
    private ArrayList<String> bias = new ArrayList<>();
    private PermissionRequest pendingWebMic;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private MediaPlayer mp;
    private String mpId;
    private boolean ttsOk = false, ttsWarned = false;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.parseColor("#0F4C5C"));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String p = u.getPath();
                if (p == null || p.equals("/") || p.isEmpty()) p = "/index.html";
                String mime = mime(p);
                boolean text = mime.startsWith("text") || mime.endsWith("json");
                WebResourceResponse r;
                try {
                    InputStream in = getAssets().open("web" + p);
                    r = new WebResourceResponse(mime, text ? "utf-8" : null, in);
                } catch (IOException e) {
                    r = new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                            null, new ByteArrayInputStream(new byte[0]));
                }
                Map<String, String> hd = new HashMap<>();
                hd.put("Access-Control-Allow-Origin", "*");
                hd.put("Cache-Control", "no-cache");
                // cross-origin isolation lets the recitation engine use several CPU cores
                hd.put("Cross-Origin-Opener-Policy", "same-origin");
                hd.put("Cross-Origin-Embedder-Policy", "require-corp");
                hd.put("Cross-Origin-Resource-Policy", "same-origin");
                r.setResponseHeaders(hd);
                return r;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });
        // getUserMedia from the page (tilawa): grant the microphone once Android allows it
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                runOnUiThread(() -> {
                    boolean audio = false;
                    for (String res : r.getResources())
                        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)) audio = true;
                    if (!audio || !HOST.equals(r.getOrigin().getHost())) { r.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        r.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    } else {
                        pendingWebMic = r;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_WEB_MIC);
                    }
                });
            }
        });
        web.addJavascriptInterface(new Bridge(), "TasmeeNative");
        // the phone's own Arabic voice, for short spoken alerts
        tts = new TextToSpeech(this, st -> {
            if (st != TextToSpeech.SUCCESS) return;
            int r = tts.setLanguage(new Locale("ar", "SA"));
            if (r < 0) r = tts.setLanguage(new Locale("ar"));
            ttsOk = r >= 0;
        });
        setContentView(web);
        if (saved != null) web.restoreState(saved);
        else web.loadUrl("https://" + HOST + "/index.html");
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".js") || p.endsWith(".mjs")) return "text/javascript";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".onnx")) return "application/octet-stream";
        return "application/octet-stream";
    }

    /* ---------- fallback: the phone's speech recognizer (Google) ---------- */

    /** Called from the page: TasmeeNative.start(jsonArrayOfUpcomingAyat) / stop() */
    private class Bridge {
        @JavascriptInterface public void start(String hints) {
            ArrayList<String> b = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(hints);
                for (int i = 0; i < a.length(); i++) b.add(a.getString(i));
            } catch (Exception ignored) { }
            h.post(() -> { bias = b; begin(); });
        }
        @JavascriptInterface public void stop() { h.post(MainActivity.this::end); }
        @JavascriptInterface public String version() { return Updater.myName(MainActivity.this); }

        /** A short alert in the phone's Arabic voice. */
        @JavascriptInterface public void speak(String text) {
            h.post(() -> {
                if (ttsOk) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tsm");
                else if (!ttsWarned) {
                    ttsWarned = true;
                    emit("error", "ما فيه صوت عربي في جوالك للتنبيهات. نزّله من إعدادات الجوال: تحويل النص إلى كلام.");
                }
            });
        }

        /** The reciter timings from Quran.com, fetched here (no CORS); only that API. Answer: window.__fetched(id, ok, text) */
        @JavascriptInterface public void fetchText(String url, String id) {
            if (url == null || !(url.startsWith("https://api.qurancdn.com/") || url.startsWith("https://api.quran.com/"))) { answer(id, false, "blocked"); return; }
            new Thread(() -> {
                try {
                    java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    k.setConnectTimeout(15000);
                    k.setReadTimeout(30000);
                    k.setRequestProperty("Accept", "application/json");
                    try (java.io.InputStream in = k.getInputStream(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        answer(id, true, out.toString("UTF-8"));
                    } finally { k.disconnect(); }
                } catch (Exception e) {
                    answer(id, false, String.valueOf(e.getMessage()));
                }
            }).start();
        }

        /** «لقّني»: plays [fromMs, toMs] of a reciter's surah file. Answers window.__audio(id, start|end|error, msg). */
        @JavascriptInterface public void playAudio(String url, int fromMs, int toMs, String id) {
            h.post(() -> play(url, fromMs, toMs, id));
        }
        @JavascriptInterface public void stopAudio() { h.post(() -> stopPlayer(null)); }

        /** «انتقل إلى آية» by voice: one phrase from the phone's recognizer. Answer: window.__heard(id, ok, text) */
        @JavascriptInterface public void listenOnce(String id) { h.post(() -> once(id)); }

        /** while listening: the screen must not go off (it would stop the microphone mid-recitation) */
        @JavascriptInterface public void keepAwake(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        /** a reciter's surah file kept on the phone, for talqeen without internet */
        @JavascriptInterface public boolean audioSaved(String url) { return url != null && audioFile(url).isFile(); }
        @JavascriptInterface public void audioDownload(String url, String id) { downloadAudio(url, id); }
        @JavascriptInterface public void audioRemove(String url) { if (url != null) { java.io.File f = audioFile(url); f.delete(); new java.io.File(f.getPath() + ".idx").delete(); } }

        /* ElevenLabs: the key and the voice stay on the phone (never in the page or the APK) */
        @JavascriptInterface public String elState() {
            android.content.SharedPreferences p = el();
            try {
                return new JSONObject().put("ready", !p.getString("key", "").isEmpty() && !p.getString("voice", "").isEmpty())
                        .put("key", !p.getString("key", "").isEmpty()).put("voice", p.getString("voice", ""))
                        .put("name", p.getString("name", "")).put("model", p.getString("model", EL_MODEL)).toString();
            } catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public void elSetKey(String k) { el().edit().putString("key", k == null ? "" : k.trim()).apply(); }
        @JavascriptInterface public void elSetVoice(String id, String name) { el().edit().putString("voice", id == null ? "" : id).putString("name", name == null ? "" : name).apply(); }
        /** the voices of the user's account: window.__el(cb, "voices", json) or "error" */
        @JavascriptInterface public void elVoices(String cb) {
            new Thread(() -> {
                try { elEvent(cb, "voices", elGet("https://api.elevenlabs.io/v1/voices")); }
                catch (Exception e) { elEvent(cb, "error", String.valueOf(e.getMessage())); }
            }).start();
        }
        /** say these phrases in order (each generated once, then from the phone): "start", then "end" or "error" */
        @JavascriptInterface public void elSay(String partsJson, String cb) { elSpeak(partsJson, cb); }
        /** generate and keep these phrases without playing them: "progress" n/total, then "done" or "error" */
        @JavascriptInterface public void elPrepare(String partsJson, String cb) { elMake(partsJson, cb); }
        @JavascriptInterface public void elStop() { h.post(() -> elHalt()); }

        /** «نسخ السجل» */
        @JavascriptInterface public void copy(String text) {
            h.post(() -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("سجل تسميع", text));
                android.widget.Toast.makeText(MainActivity.this, "نُسخ السجل", android.widget.Toast.LENGTH_SHORT).show();
            });
        }
        /** manual: the button (says "you have the latest"); otherwise the quiet check at launch */
        @JavascriptInterface public void checkUpdate(boolean manual) { h.post(() -> checkUpdate_(manual)); }
    }

    /* ---------- «تحديث التطبيق»: the newest Tasmee.apk from the public update repo ---------- */

    private boolean offered = false;

    private void checkUpdate_(boolean manual) {
        Updater.check(this, (code, name) -> {
            web.evaluateJavascript("window.__updDone&&window.__updDone()", null);
            if (code > Updater.myCode(this)) {
                if (!manual && offered) return;
                offered = true;
                new android.app.AlertDialog.Builder(this)
                        .setTitle("نسخة جديدة" + (name.isEmpty() ? "" : " " + name))
                        .setMessage("نسختك " + Updater.myName(this) + ". أنزّل الجديدة وأفتح لك التثبيت؟\n\nسجل أخطائك واختياراتك تبقى زي ما هي.")
                        .setPositiveButton("حدّث", (d, w) -> Updater.install(this))
                        .setNegativeButton("لاحقًا", null)
                        .show();
            } else if (manual) {
                android.widget.Toast.makeText(this, code == 0
                        ? "ما قدرت أتأكد من التحديث، تأكد من النت وجرب بعد شوي"
                        : "عندك آخر نسخة (" + Updater.myName(this) + ")", android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    private void begin() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            emit("error", "خدمة التعرّف على الصوت غير موجودة في جوالك. ثبّت تطبيق Google أو حدّثه ثم حاول مرة ثانية.");
            emit("state", "idle");
            return;
        }
        want = true;
        mute(true);
        listen();
        emit("state", "listening");
    }

    private void end() {
        want = false;
        h.removeCallbacksAndMessages(null);
        if (sr != null) { try { sr.cancel(); } catch (Exception ignored) { } }
        // unmute after the recognizer's closing beep has passed
        h.postDelayed(() -> mute(false), 600);
        emit("state", "idle");
    }

    /** The start/stop beep: its extras are ignored by many recognizers, so the streams are muted while listening. */
    private void mute(boolean on) {
        if (muted == on) return;
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        for (int st : BEEP_STREAMS) {
            try { am.adjustStreamVolume(st, on ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0); }
            catch (Exception ignored) { } // Do Not Disturb can refuse some streams
        }
        muted = on;
    }

    private void fresh() {
        if (sr != null) sr.destroy();
        sr = SpeechRecognizer.createSpeechRecognizer(this);
        sr.setRecognitionListener(listener);
    }

    private void listen() {
        if (!want) return;
        if (sr == null) fresh();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        // recitation has long pauses (madd, breath); many recognizers ignore these, but they cost nothing
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        // Android 13+: lean the recognizer toward the verses being recited
        if (Build.VERSION.SDK_INT >= 33 && !bias.isEmpty())
            i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, bias);
        try {
            sr.cancel(); // starting while a previous request is open gives ERROR_RECOGNIZER_BUSY
            sr.startListening(i);
        } catch (Exception e) {
            fresh();
            h.postDelayed(this::listen, 500);
        }
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onPartialResults(Bundle b) { emit("partial", first(b)); }

        @Override public void onResults(Bundle b) {
            emit("final", first(b));
            if (want) h.postDelayed(MainActivity.this::listen, 100);
        }

        @Override public void onError(int err) {
            if (!want) return;
            if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                want = false;
                mute(false);
                emit("error", "لم يُسمح باستخدام الميكروفون.");
                emit("state", "idle");
                return;
            }
            if (err == SpeechRecognizer.ERROR_NETWORK || err == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    || err == SpeechRecognizer.ERROR_SERVER) {
                emit("error", "التعرّف على الصوت يحتاج اتصال إنترنت، أو نزّل اللغة العربية للتعرّف دون اتصال.");
            }
            if (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || err == SpeechRecognizer.ERROR_CLIENT) fresh();
            // a restart inside onError is refused on many devices: wait a moment (300–800 ms)
            h.postDelayed(MainActivity.this::listen, 500);
        }

        @Override public void onReadyForSpeech(Bundle p) { }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float v) { }
        @Override public void onBufferReceived(byte[] b) { }
        @Override public void onEndOfSpeech() { }
        @Override public void onEvent(int t, Bundle p) { }
    };

    private static String first(Bundle b) {
        if (b == null) return "";
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (r == null || r.isEmpty() || r.get(0) == null) ? "" : r.get(0);
    }

    /* ---------- a reciter's surah file on the phone ---------- */

    private static boolean audioHost(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        String host = Uri.parse(url).getHost();
        return host != null && (host.endsWith("quranicaudio.com") || host.equals("everyayah.com"));
    }

    java.io.File audioFile(String url) {
        String name;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest(url.getBytes("UTF-8"))) hex.append(String.format("%02x", b));
            name = hex.toString();
        } catch (Exception e) { name = String.valueOf(url.hashCode()); }
        return new java.io.File(new java.io.File(getFilesDir(), "audio"), name + ".mp3");
    }

    private void downloadAudio(String url, String id) {
        if (!audioHost(url)) { dl(id, "err", "blocked"); return; }
        new Thread(() -> {
            java.io.File out = audioFile(url), tmp = new java.io.File(out.getPath() + ".part");
            try {
                out.getParentFile().mkdirs();
                java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                k.setConnectTimeout(20000);
                k.setReadTimeout(30000);
                if (k.getResponseCode() != 200) throw new Exception("http " + k.getResponseCode());
                long total = k.getContentLengthLong(), done = 0;
                int last = -1;
                try (java.io.InputStream in = k.getInputStream(); java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        o.write(buf, 0, n);
                        done += n;
                        int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != last && pct % 2 == 0) { last = pct; dl(id, "progress", String.valueOf(pct)); }
                    }
                } finally { k.disconnect(); }
                if (total > 0 && done != total) throw new Exception("incomplete");
                if (!tmp.renameTo(out)) throw new Exception("move");
                dl(id, "done", String.valueOf(done));
            } catch (Exception e) {
                tmp.delete();
                dl(id, "err", String.valueOf(e.getMessage()));
            }
        }).start();
    }

    private void dl(String id, String st, String v) {
        String js = "window.__dl&&window.__dl(" + JSONObject.quote(id) + "," + JSONObject.quote(st) + "," + JSONObject.quote(v) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    /* ---------- ElevenLabs: every spoken word and alert in the user's chosen voice ---------- */

    static final String EL_MODEL = "eleven_v3";
    android.content.SharedPreferences el() { return getSharedPreferences("elevenlabs", MODE_PRIVATE); }

    private String elGet(String url) throws Exception {
        java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        k.setConnectTimeout(15000); k.setReadTimeout(30000);
        k.setRequestProperty("xi-api-key", el().getString("key", ""));
        int code = k.getResponseCode();
        String body = readAll(code < 400 ? k.getInputStream() : k.getErrorStream());
        k.disconnect();
        if (code != 200) throw new Exception(elError(code, body));
        return body;
    }

    private static String readAll(java.io.InputStream in) throws java.io.IOException {
        if (in == null) return "";
        try (java.io.InputStream i = in; java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream()) {
            byte[] b = new byte[16384]; int n;
            while ((n = i.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }

    /** a short reason a person can act on */
    private static String elError(int code, String body) {
        String b = body == null ? "" : body;
        if (code == 401 && b.contains("quota")) return "انتهى رصيد ElevenLabs";
        if (code == 401) return "مفتاح ElevenLabs غير صحيح";
        if (code == 402 || b.contains("quota")) return "انتهى رصيد ElevenLabs";
        if (code == 404) return "الصوت المختار غير موجود في حسابك";
        if (code == 429) return "طلبات كثيرة، جرّب بعد قليل";
        return "ElevenLabs " + code + " " + (b.length() > 120 ? b.substring(0, 120) : b);
    }

    java.io.File elFile(String text) {
        android.content.SharedPreferences p = el();
        String key = p.getString("voice", "") + "|" + p.getString("model", EL_MODEL) + "|" + text;
        String name;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest(key.getBytes("UTF-8"))) hex.append(String.format("%02x", b));
            name = hex.toString();
        } catch (Exception e) { name = String.valueOf(key.hashCode()); }
        return new java.io.File(new java.io.File(getFilesDir(), "el"), name + ".mp3");
    }

    /** the phrase's file, generated now if needed (on a background thread) */
    private java.io.File elEnsure(String text) throws Exception {
        java.io.File f = elFile(text);
        if (f.isFile() && f.length() > 0) return f;
        android.content.SharedPreferences p = el();
        String voice = p.getString("voice", ""), key = p.getString("key", "");
        if (key.isEmpty() || voice.isEmpty()) throw new Exception("ElevenLabs غير مضبوط");
        String model = p.getString("model", EL_MODEL);
        for (int attempt = 0; attempt < 2; attempt++) {
            java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(
                    "https://api.elevenlabs.io/v1/text-to-speech/" + Uri.encode(voice) + "?output_format=mp3_44100_128").openConnection();
            k.setConnectTimeout(15000); k.setReadTimeout(30000);
            k.setRequestMethod("POST"); k.setDoOutput(true);
            k.setRequestProperty("xi-api-key", key);
            k.setRequestProperty("Content-Type", "application/json");
            k.setRequestProperty("Accept", "audio/mpeg");
            byte[] body = new JSONObject().put("text", text).put("model_id", model).toString().getBytes("UTF-8");
            try (java.io.OutputStream o = k.getOutputStream()) { o.write(body); }
            int code = k.getResponseCode();
            if (code == 200) {
                f.getParentFile().mkdirs();
                java.io.File tmp = new java.io.File(f.getPath() + ".part");
                try (java.io.InputStream in = k.getInputStream(); java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) {
                    byte[] b = new byte[16384]; int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                } finally { k.disconnect(); }
                if (!tmp.renameTo(f)) throw new Exception("move");
                return f;
            }
            String err = readAll(k.getErrorStream());
            k.disconnect();
            // an account without the newest model: fall back to multilingual v2 once, and keep that choice
            if (attempt == 0 && (code == 400 || code == 422) && err.contains("model") && !"eleven_multilingual_v2".equals(model)) {
                model = "eleven_multilingual_v2";
                p.edit().putString("model", model).apply();
                f = elFile(text);
                if (f.isFile() && f.length() > 0) return f;
                continue;
            }
            throw new Exception(elError(code, err));
        }
        throw new Exception("ElevenLabs");
    }

    private static java.util.List<String> parts(String json) {
        java.util.List<String> l = new java.util.ArrayList<>();
        try { org.json.JSONArray a = new org.json.JSONArray(json); for (int i = 0; i < a.length(); i++) { String t = a.getString(i).trim(); if (!t.isEmpty()) l.add(t); } }
        catch (Exception ignored) { }
        return l;
    }

    private MediaPlayer elMp;
    private String elCb;
    private java.util.List<java.io.File> elQueue;

    private void elSpeak(String partsJson, String cb) {
        java.util.List<String> list = parts(partsJson);
        new Thread(() -> {
            java.util.List<java.io.File> files = new java.util.ArrayList<>();
            try { for (String t : list) files.add(elEnsure(t)); }
            catch (Exception e) { elEvent(cb, "error", String.valueOf(e.getMessage())); return; }
            h.post(() -> {
                elHalt();               // a newer phrase replaces the one playing (its caller hears "end")
                elCb = cb; elQueue = files;
                elEvent(cb, "start", null);
                elNext();
            });
        }).start();
    }

    private void elNext() {
        if (elQueue == null || elQueue.isEmpty()) { String c = elCb; elCb = null; elRelease(); elEvent(c, "end", null); return; }
        java.io.File f = elQueue.remove(0);
        elRelease();
        MediaPlayer p = new MediaPlayer();
        elMp = p;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            p.setDataSource(f.getAbsolutePath());
            p.setOnCompletionListener(x -> { if (elMp == x) elNext(); });
            p.setOnErrorListener((x, w, e) -> { if (elMp == x) { f.delete(); String c = elCb; elCb = null; elQueue = null; elRelease(); elEvent(c, "error", "player " + w); } return true; });
            p.setOnPreparedListener(MediaPlayer::start);
            p.prepareAsync();
        } catch (Exception e) {
            String c = elCb; elCb = null; elQueue = null; elRelease(); elEvent(c, "error", String.valueOf(e.getMessage()));
        }
    }

    private void elRelease() { MediaPlayer p = elMp; elMp = null; if (p != null) { try { p.stop(); } catch (Exception ignored) { } p.release(); } }

    private void elHalt() {
        String c = elCb; elCb = null; elQueue = null;
        elRelease();
        if (c != null) elEvent(c, "end", null);
    }

    private void elMake(String partsJson, String cb) {
        java.util.List<String> list = parts(partsJson);
        new Thread(() -> {
            int i = 0;
            try { for (String t : list) { elEnsure(t); elEvent(cb, "progress", (++i) + "/" + list.size()); } elEvent(cb, "done", null); }
            catch (Exception e) { elEvent(cb, "error", String.valueOf(e.getMessage())); }
        }).start();
    }

    private void elEvent(String cb, String st, String msg) {
        if (cb == null) return;
        String js = "window.__el&&window.__el(" + JSONObject.quote(cb) + "," + JSONObject.quote(st) + "," + (msg == null ? "null" : JSONObject.quote(msg)) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    /* ---------- one phrase (the verse number for «انتقل إلى آية») ---------- */

    private SpeechRecognizer onceSr;

    private void once(String id) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC_ONCE);
            heard(id, false, "اسمح بالميكروفون ثم جرّب مرة ثانية");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { heard(id, false, "unavailable"); return; }
        if (onceSr != null) onceSr.destroy();
        SpeechRecognizer r = SpeechRecognizer.createSpeechRecognizer(this);
        onceSr = r;
        final boolean[] done = {false};
        r.setRecognitionListener(new RecognitionListener() {
            private void finish(boolean ok, String t) {
                if (done[0]) return;
                done[0] = true;
                heard(id, ok, t);
                h.post(() -> { if (onceSr == r) { r.destroy(); onceSr = null; } });
            }
            @Override public void onResults(Bundle b) { finish(true, first(b)); }
            @Override public void onError(int e) { finish(false, "error " + e); }
            @Override public void onPartialResults(Bundle b) { }
            @Override public void onReadyForSpeech(Bundle p) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float v) { }
            @Override public void onBufferReceived(byte[] b) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onEvent(int t, Bundle p) { }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        r.startListening(i);
    }

    private void heard(String id, boolean ok, String text) {
        String js = "window.__heard&&window.__heard(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(text) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    /* ---------- the reciter's voice: Android's MediaPlayer (seeks inside a large remote MP3) ---------- */

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (mp == null) return;
            try {
                // end at the clip's end time; a brief buffering pause is not the end
                if (mp.getCurrentPosition() + mpBase >= mpEnd || android.os.SystemClock.uptimeMillis() > mpDeadline) { stopPlayer("end"); return; }
            } catch (Exception e) { stopPlayer("end"); return; }
            h.postDelayed(this, 40);
        }
    };
    private int mpEnd;
    private int mpBase; // when playing from a frame of a saved file: that frame's time in the surah
    private long mpDeadline;

    private void play(String url, int fromMs, int toMs, String id) {
        stopPlayer(null);
        if (!audioHost(url)) {
            audioEvent(id, "error", "blocked url");
            return;
        }
        mpId = id;
        mpEnd = toMs;
        java.io.File saved = audioFile(url);
        if (!saved.isFile()) { startPlayer(url, null, 0, 0, fromMs, id); return; }
        // a saved file: start at the exact byte of the frame holding fromMs (variable bit rate files seek only roughly)
        new Thread(() -> {
            Mp3Index m = Mp3Index.of(saved);
            h.post(() -> {
                if (!id.equals(mpId)) return; // stopped or replaced meanwhile
                if (m == null) { startPlayer(url, null, 0, 0, fromMs, id); return; }
                int k = m.frameAt(fromMs);
                startPlayer(null, saved, m.offsets[k], Math.round(k * m.frameMs), 0, id);
            });
        }).start();
    }

    private void startPlayer(String url, java.io.File file, long offset, int base, int seekMs, String id) {
        MediaPlayer p = new MediaPlayer();
        mp = p;
        mpBase = base;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            if (file != null) {
                try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                    p.setDataSource(in.getFD(), offset, file.length() - offset);
                }
                audioEvent(id, "source", "saved file from byte " + offset + " (" + base + " ms)");
            } else p.setDataSource(url);
            p.setOnPreparedListener(x -> {
                if (mp != x) return;
                audioEvent(id, "prepared", null);
                if (seekMs > 0) {
                    if (Build.VERSION.SDK_INT >= 26) x.seekTo(seekMs, MediaPlayer.SEEK_CLOSEST);
                    else x.seekTo(seekMs);
                } else go(x, id);
            });
            p.setOnSeekCompleteListener(x -> { if (mp == x && !x.isPlaying()) go(x, id); });
            p.setOnCompletionListener(x -> { if (mp == x) stopPlayer("end"); });
            p.setOnErrorListener((x, what, extra) -> {
                if (mp == x) { mp = null; String i = mpId; mpId = null; x.release(); audioEvent(i, "error", "player " + what + "/" + extra); }
                return true;
            });
            p.prepareAsync();
        } catch (Exception e) {
            mp = null; mpId = null; p.release();
            audioEvent(id, "error", String.valueOf(e.getMessage()));
        }
    }

    private void go(MediaPlayer x, String id) {
        x.start();
        mpDeadline = android.os.SystemClock.uptimeMillis() + Math.max(0, mpEnd - mpBase - x.getCurrentPosition()) + 20000;
        audioEvent(id, "start", "at " + x.getCurrentPosition());
        h.removeCallbacks(watch);
        h.postDelayed(watch, 40);
    }

    /** why: "end" tells the page the clip finished; null stops quietly */
    private void stopPlayer(String why) {
        h.removeCallbacks(watch);
        MediaPlayer p = mp;
        String id = mpId;
        mp = null; mpId = null;
        if (p != null) {
            try { if (p.isPlaying()) p.stop(); } catch (Exception ignored) { }
            p.release();
        }
        if (why != null && id != null) audioEvent(id, why, null);
    }

    private void audioEvent(String id, String st, String msg) {
        if (id == null) return;
        String js = "window.__audio&&window.__audio(" + JSONObject.quote(id) + "," + JSONObject.quote(st) + ","
                + (msg == null ? "null" : JSONObject.quote(msg)) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    private void answer(String id, boolean ok, String text) {
        String js = "window.__fetched&&window.__fetched(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(text) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    /** Sends a voice event to the page: window.__voice(type, text) */
    private void emit(String type, String text) {
        if (web == null) return;
        String js = "window.__voice&&window.__voice(" + JSONObject.quote(type) + "," + JSONObject.quote(text) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_WEB_MIC) {
            PermissionRequest r = pendingWebMic;
            pendingWebMic = null;
            if (r == null) return;
            if (ok) r.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else r.deny();
            return;
        }
        if (code != REQ_MIC) return;
        if (ok) begin();
        else {
            emit("error", "لم يُسمح باستخدام الميكروفون. تقدر تسمح له من إعدادات التطبيق.");
            emit("state", "idle");
        }
    }

    @Override protected void onPause() { super.onPause(); if (want) end(); }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

    @Override protected void onDestroy() {
        mute(false);
        stopPlayer(null);
        elRelease();
        if (onceSr != null) onceSr.destroy();
        if (tts != null) tts.shutdown();
        if (sr != null) sr.destroy();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
