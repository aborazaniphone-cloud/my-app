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
    private static final java.util.regex.Pattern QPC_PATH = java.util.regex.Pattern.compile("/qpc/p(\\d{1,3})\\.woff2");
    private static final String QPC_URL = "https://verses.quran.foundation/fonts/quran/hafs/v2/woff2/p%d.woff2";
    private volatile boolean qpcRunning;

    private java.io.File qpcFile(int page) {
        java.io.File d = new java.io.File(getFilesDir(), "qpc");
        d.mkdirs();
        return new java.io.File(d, "p" + page + ".woff2");
    }

    /** one page font: from the phone, or fetched once and kept */
    private synchronized java.io.File qpcFetch(int page) throws IOException {
        if (page < 1 || page > 604) throw new IOException("page");
        java.io.File f = qpcFile(page);
        if (f.length() > 1000) return f;
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(String.format(java.util.Locale.ROOT, QPC_URL, page)).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            java.io.File tmp = new java.io.File(f.getPath() + ".part");
            try (InputStream in = c.getInputStream(); java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                byte[] b = new byte[16384]; int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
            if (tmp.length() < 1000 || !tmp.renameTo(f)) { tmp.delete(); throw new IOException("short"); }
        } finally { c.disconnect(); }
        return f;
    }
    private InputStream qpcStream(int page) throws IOException { return new java.io.FileInputStream(qpcFetch(page)); }
    private int qpcSaved() {
        String[] l = new java.io.File(getFilesDir(), "qpc").list();
        int n = 0;
        if (l != null) for (String x : l) if (x.endsWith(".woff2")) n++;
        return n;
    }
    private static final int REQ_MIC = 1;
    private static final int REQ_WEB_MIC = 2;
    private static final int REQ_MIC_ONCE = 3;
    private static final int REQ_BACKUP_SAVE = 10;
    private static final int REQ_BACKUP_OPEN = 11;
    private String backupPending;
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
    private boolean rendererGone = false;
    /* ---------- الاستماع وأنت خارج التطبيق (٤٫٥) ---------- */
    private static java.lang.ref.WeakReference<MainActivity> live = new java.lang.ref.WeakReference<>(null);
    private boolean listening = false;
    /** a button on the bubble or the notification: «more», «skip», «stop» → the page */
    static void key(String k) {
        MainActivity a = live.get();
        if (a != null && k != null) a.js("window.__bkey&&__bkey(" + JSONObject.quote(k) + ")");
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // the system bars and the first frame take the app's own background (light or dark), so nothing flashes
        boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int bg = getColor(R.color.app_bg);
        applyBars(bg, bg, !night, !night);

        live = new java.lang.ref.WeakReference<>(this);
        web = new WebView(this);
        web.setBackgroundColor(bg);
        // out of sight (the bubble), the page keeps its full priority: the engine keeps up with you
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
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
                    // printed-mushaf page fonts: kept on the phone after the first fetch
                    java.util.regex.Matcher qm = QPC_PATH.matcher(p);
                    InputStream in = qm.matches() ? qpcStream(Integer.parseInt(qm.group(1))) : getAssets().open("web" + p);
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

            /** The page's process was killed (usually for memory while the model loads): rebuild the page, don't crash. */
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                rendererGone = true;
                recreate();
                return true;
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
            // «أنا أسوق»: the page waits until an announcement ends before the reciter starts
            tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { if (id.startsWith("w")) js("window.__spoke&&__spoke(" + JSONObject.quote(id) + ")"); }
                @Override public void onError(String id) { onDone(id); }
            });
        });
        web.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        setContentView(web);
        if (saved == null || web.restoreState(saved) == null) web.loadUrl("https://" + HOST + "/index.html");
    }

    /** Status and navigation bar colours, and whether their icons are dark (for light backgrounds). */
    @SuppressWarnings("deprecation")
    private void applyBars(int top, int bottom, boolean darkTopIcons, boolean darkBottomIcons) {
        android.view.Window w = getWindow();
        w.setStatusBarColor(top);
        w.setNavigationBarColor(bottom);
        android.view.View d = w.getDecorView();
        int f = d.getSystemUiVisibility();
        f = darkTopIcons ? f | android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : f & ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        f = darkBottomIcons ? f | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : f & ~android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        d.setSystemUiVisibility(f);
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

        /** listening started (true) or ended: keeps listening when you leave the app, with the bubble */
        @JavascriptInterface public void listen(boolean on) { h.post(() -> listenState(on)); }
        @JavascriptInterface public void listenLabel(String t) { if (t != null) ListenService.label = t; }
        @JavascriptInterface public void level(float v) { ListenService.level = v; }
        @JavascriptInterface public boolean overlayOk() { return android.provider.Settings.canDrawOverlays(MainActivity.this); }
        /** settings: ask for the bubble's permission (and the battery exemption) now */
        @JavascriptInterface public void askBubble() { h.post(() -> askBubbleNow(true)); }

        /** An announcement that the page waits for: window.__spoke(id) when it ends ("w…" ids). */
        @JavascriptInterface public boolean speakWait(String text, String id) {
            if (!ttsOk) return false;
            h.post(() -> tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "w" + id));
            return true;
        }
        /** «أنا أسوق»: the car's (or headset's) play, next and previous buttons go to the page: window.__key(k) */
        @JavascriptInterface public void drive(boolean on) { h.post(() -> driveKeys(on)); }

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
                // a reciter's word timings for a surah: kept on the phone, so the reciter answers without internet
                java.io.File keep = timFile(url);
                if (keep != null && keep.isFile()) {
                    try { answer(id, true, readUtf8(keep)); return; } catch (Exception e) { keep.delete(); }
                }
                try {
                    java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    k.setConnectTimeout(15000);
                    k.setReadTimeout(30000);
                    k.setRequestProperty("Accept", "application/json");
                    try (java.io.InputStream in = k.getInputStream(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        String body = out.toString("UTF-8");
                        if (keep != null && k.getResponseCode() == 200 && body.contains("\"audio_url\"")) saveUtf8(keep, body);
                        answer(id, true, body);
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

        /** the page's colours for the system bars: the home screen's sky reaches the top of the screen */
        @JavascriptInterface public void bars(String top, String bottom, boolean darkTopIcons, boolean darkBottomIcons) {
            final int t, b;
            try { t = Color.parseColor(top); b = Color.parseColor(bottom); } catch (Exception e) { return; }
            runOnUiThread(() -> applyBars(t, b, darkTopIcons, darkBottomIcons));
        }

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

        /** printed mushaf: how many page fonts are on the phone, and fetch all of them */
        @JavascriptInterface public int qpcCount() { return qpcSaved(); }
        @JavascriptInterface public void qpcAll() {
            if (qpcRunning) return;
            qpcRunning = true;
            new Thread(() -> {
                int ok = 0, fail = 0;
                for (int p = 1; p <= 604; p++) {
                    try { qpcFetch(p); ok++; } catch (Exception e) { fail++; }
                    if (p % 8 == 0 || p == 604) js("window.__qpc&&window.__qpc(" + ok + "," + fail + ")");
                }
                qpcRunning = false;
            }).start();
        }
        /** «نزّل كل السور»: every surah of one reciter, one after another; answers window.__all(st, json) */
        @JavascriptInterface public void audioAll(int rid) { allStart(rid); }
        @JavascriptInterface public void audioAllStop() { allStop = true; }
        @JavascriptInterface public void audioAllStatus(int rid) { new Thread(() -> allStatus(rid)).start(); }
        @JavascriptInterface public void audioAllDelete(int rid) { new Thread(() -> { allDelete(rid); allStatus(rid); }).start(); }
        @JavascriptInterface public long freeMB() { return getFilesDir().getUsableSpace() / 1048576; }

        @JavascriptInterface public void audioRemove(String url) { if (url != null) { java.io.File f = audioFile(url); f.delete(); new java.io.File(f.getPath() + ".idx").delete(); } }

        /** share a summary as text (WhatsApp, Telegram…) */
        @JavascriptInterface public void share(String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
                try { startActivity(Intent.createChooser(i, "مشاركة")); } catch (Exception ignored) { }
            });
        }

        /** «نسخة احتياطية»: the system's file picker saves / opens it (no storage permission needed) */
        @JavascriptInterface public void backupSave(String name, String json) {
            runOnUiThread(() -> {
                backupPending = json;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, name);
                try { startActivityForResult(i, REQ_BACKUP_SAVE); }
                catch (Exception e) { backupPending = null; js("window.__backupSaved&&window.__backupSaved(false," + JSONObject.quote(String.valueOf(e.getMessage())) + ")"); }
            });
        }
        @JavascriptInterface public void backupOpen() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
                try { startActivityForResult(i, REQ_BACKUP_OPEN); } catch (Exception ignored) { }
            });
        }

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

    private static String sha1(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest(s.getBytes("UTF-8"))) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) { return String.valueOf(s.hashCode()); }
    }

    java.io.File audioFile(String url) {
        return new java.io.File(new java.io.File(getFilesDir(), "audio"), sha1(url) + ".mp3");
    }

    /** where a surah's word timings (Quran.com, one reciter) are kept; null for any other request */
    private java.io.File timFile(String url) {
        if (!url.startsWith("https://api.qurancdn.com/api/qdc/audio/reciters/") || !url.contains("segments=true")) return null;
        return new java.io.File(new java.io.File(getFilesDir(), "tim"), sha1(url) + ".json");
    }

    private static String readUtf8(java.io.File f) throws IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void saveUtf8(java.io.File f, String text) {
        java.io.File tmp = new java.io.File(f.getPath() + ".part");
        try {
            f.getParentFile().mkdirs();
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) { o.write(text.getBytes("UTF-8")); }
            if (!tmp.renameTo(f)) tmp.delete();
        } catch (Exception e) { tmp.delete(); }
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
                Mp3Index.of(out); // indexed now, so the reciter's first answer from it starts at once
                dl(id, "done", String.valueOf(done));
            } catch (Exception e) {
                tmp.delete();
                dl(id, "err", String.valueOf(e.getMessage()));
            }
        }).start();
    }

    /* ---------- all the surahs of one reciter ---------- */

    private volatile boolean allRunning = false, allStop = false;

    private static String timUrl(int rid, int s) {
        return "https://api.qurancdn.com/api/qdc/audio/reciters/" + rid + "/audio_files?chapter=" + s + "&segments=true";
    }

    /** the surah file's address, from the kept word timings (fetched and kept when missing and fetch is true) */
    private String surahUrl(int rid, int s, boolean fetch) throws Exception {
        String url = timUrl(rid, s);
        java.io.File keep = timFile(url);
        String body = null;
        if (keep.isFile()) body = readUtf8(keep);
        else if (fetch) {
            java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            k.setConnectTimeout(15000);
            k.setReadTimeout(30000);
            k.setRequestProperty("Accept", "application/json");
            try (java.io.InputStream in = k.getInputStream()) { body = readAll(in); } finally { k.disconnect(); }
            if (body.contains("\"audio_url\"")) saveUtf8(keep, body);
        }
        if (body == null) return null;
        return new JSONObject(body).getJSONArray("audio_files").getJSONObject(0).getString("audio_url");
    }

    private void allEvent(String st, JSONObject o) { js("window.__all&&window.__all(" + JSONObject.quote(st) + "," + o + ")"); }

    private void allStatus(int rid) {
        int n = 0; long bytes = 0;
        for (int s = 1; s <= 114; s++) {
            try { String u = surahUrl(rid, s, false); if (u != null) { java.io.File f = audioFile(u); if (f.isFile()) { n++; bytes += f.length(); } } } catch (Exception ignored) { }
        }
        try { allEvent("status", new JSONObject().put("rid", rid).put("n", n).put("mb", bytes / 1048576).put("running", allRunning)); } catch (Exception ignored) { }
    }

    private void allDelete(int rid) {
        for (int s = 1; s <= 114; s++) {
            try { String u = surahUrl(rid, s, false); if (u != null) { java.io.File f = audioFile(u); f.delete(); new java.io.File(f.getPath() + ".idx").delete(); } } catch (Exception ignored) { }
        }
    }

    private void allStart(int rid) {
        if (allRunning) return;
        allRunning = true; allStop = false;
        new Thread(() -> {
            long got = 0; int done = 0, fail = 0;
            String err = null;
            for (int s = 1; s <= 114 && !allStop; s++) {
                try {
                    String u = surahUrl(rid, s, true);
                    if (u == null || !audioHost(u)) throw new Exception("no address");
                    java.io.File out = audioFile(u);
                    if (!out.isFile()) {
                        final int ss = s; final long base = got;
                        got += fetchFile(u, out, b -> {
                            try { allEvent("progress", new JSONObject().put("s", ss).put("got", (base + b) / 1048576)); } catch (Exception ignored) { }
                        });
                        Mp3Index.of(out);
                    }
                    done++;
                    allEvent("surah", new JSONObject().put("s", s).put("done", done).put("got", got / 1048576));
                } catch (Exception e) { fail++; err = String.valueOf(e.getMessage()); if (allStop) break; }
            }
            allRunning = false;
            try { allEvent(allStop ? "stopped" : "end", new JSONObject().put("done", done).put("fail", fail).put("err", err == null ? "" : err).put("got", got / 1048576)); } catch (Exception ignored) { }
        }).start();
    }

    interface Progress { void at(long bytes); }

    /** downloads url into out (through a .part file); returns its size. Stops early when «stop» is pressed. */
    private long fetchFile(String url, java.io.File out, Progress p) throws Exception {
        java.io.File tmp = new java.io.File(out.getPath() + ".part");
        out.getParentFile().mkdirs();
        java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        k.setConnectTimeout(20000);
        k.setReadTimeout(30000);
        try {
            if (k.getResponseCode() != 200) throw new Exception("http " + k.getResponseCode());
            long total = k.getContentLengthLong(), done = 0, last = 0;
            try (java.io.InputStream in = k.getInputStream(); java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (allStop) throw new Exception("stopped");
                    o.write(buf, 0, n);
                    done += n;
                    if (done - last > 1048576) { last = done; p.at(done); }
                }
            }
            if (total > 0 && done != total) throw new Exception("incomplete");
            if (!tmp.renameTo(out)) throw new Exception("move");
            return done;
        } catch (Exception e) { tmp.delete(); throw e; } finally { k.disconnect(); }
    }

    private void dl(String id, String st, String v) {
        String js = "window.__dl&&window.__dl(" + JSONObject.quote(id) + "," + JSONObject.quote(st) + "," + JSONObject.quote(v) + ")";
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

    private void js(String code) { web.post(() -> web.evaluateJavascript(code, null)); }

    // the page restarts the microphone between steps: the service stays through those gaps (Android forbids
    // starting it again while the app is out of sight), and ends only when listening has stopped for 5 s
    private final Runnable listenEnd = () -> { if (!listening) ListenService.stop(this); };

    private void listenState(boolean on) {
        listening = on;
        h.removeCallbacks(listenEnd);
        if (!on) { h.postDelayed(listenEnd, 5000); return; }
        if (ListenService.on != null) return;
        {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    && !getPreferences(MODE_PRIVATE).getBoolean("askedNote", false)) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("askedNote", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 21);
            }
            ListenService.start(this);
            if (!getPreferences(MODE_PRIVATE).getBoolean("askedBubble", false)) askBubbleNow(false);
        }
    }

    /** once (or from settings): the bubble needs «الظهور فوق التطبيقات», and some phones stop apps in the background */
    private void askBubbleNow(boolean fromSettings) {
        getPreferences(MODE_PRIVATE).edit().putBoolean("askedBubble", true).apply();
        boolean overlay = android.provider.Settings.canDrawOverlays(this);
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        boolean battery = pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
        if (overlay && battery) {
            if (fromSettings) js("window.__bubbleOk&&__bubbleOk(true)");
            return;
        }
        if (!overlay) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("الفقاعة")
                    .setMessage("إذا طلعت من التطبيق وهو يسمعك (مثلًا للخرائط)، يكمل يسمعك وتطلع فقاعة صغيرة فوق التطبيقات. يحتاج إذن «الظهور فوق التطبيقات»: فعّله لـ«تسميع» وارجع.")
                    .setPositiveButton("فعّلها", (d, w) -> {
                        try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
                    })
                    .setNegativeButton("لاحقًا", null)
                    .setOnDismissListener(d -> { if (!battery) h.postDelayed(this::askBattery, 400); })
                    .show();
        } else askBattery();
    }

    @android.annotation.SuppressLint("BatteryLife")
    private void askBattery() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) { }
    }

    @Override protected void onStart() { super.onStart(); ListenService.away(this, false); }
    @Override protected void onStop() { super.onStop(); ListenService.away(this, true); }
    @Override protected void onResume() { super.onResume(); js("window.__bubbleOk&&__bubbleOk(" + android.provider.Settings.canDrawOverlays(this) + ")"); }

    /* ---------- «أنا أسوق»: the steering-wheel buttons ---------- */
    private android.media.session.MediaSession keys;

    private void driveKeys(boolean on) {
        if (!on) { if (keys != null) { keys.setActive(false); keys.release(); keys = null; } return; }
        if (keys != null) return;
        keys = new android.media.session.MediaSession(this, "tasmee-drive");
        keys.setCallback(new android.media.session.MediaSession.Callback() {
            private void k(String x) { js("window.__key&&__key(" + JSONObject.quote(x) + ")"); }
            @Override public void onPlay() { k("play"); }
            @Override public void onPause() { k("play"); }
            @Override public void onStop() { k("play"); }
            @Override public void onSkipToNext() { k("next"); }
            @Override public void onSkipToPrevious() { k("prev"); }
            @Override public void onFastForward() { k("next"); }
            @Override public void onRewind() { k("prev"); }
        });
        keys.setPlaybackState(new android.media.session.PlaybackState.Builder()
                .setActions(android.media.session.PlaybackState.ACTION_PLAY | android.media.session.PlaybackState.ACTION_PAUSE
                        | android.media.session.PlaybackState.ACTION_PLAY_PAUSE | android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT
                        | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS | android.media.session.PlaybackState.ACTION_STOP)
                .setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 1f).build());
        keys.setMetadata(new android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "تسميع — الحفظ وأنا أسوق").build());
        keys.setActive(true);
    }

    private static String readAll(java.io.InputStream in) throws java.io.IOException {
        if (in == null) return "";
        try (java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream()) {
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        Uri u = data == null ? null : data.getData();
        if (code == REQ_BACKUP_SAVE) {
            String json = backupPending;
            backupPending = null;
            if (result != RESULT_OK || u == null || json == null) { js("window.__backupSaved&&window.__backupSaved(false,null)"); return; }
            new Thread(() -> {
                try (java.io.OutputStream o = getContentResolver().openOutputStream(u, "wt")) {
                    o.write(json.getBytes("UTF-8"));
                    js("window.__backupSaved&&window.__backupSaved(true,null)");
                } catch (Exception e) {
                    js("window.__backupSaved&&window.__backupSaved(false," + JSONObject.quote(String.valueOf(e.getMessage())) + ")");
                }
            }).start();
        } else if (code == REQ_BACKUP_OPEN) {
            if (result != RESULT_OK || u == null) return;
            new Thread(() -> {
                try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                    String text = readAll(in);
                    if (text.length() > 20_000_000) throw new Exception("too large");
                    js("window.__restore&&window.__restore(" + JSONObject.quote(text) + ")");
                } catch (Exception ignored) { }
            }).start();
        }
    }

    @Override protected void onPause() { super.onPause(); if (want) end(); }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); if (!rendererGone) web.saveState(out); }

    @Override protected void onDestroy() {
        if (isFinishing()) ListenService.stop(this);
        driveKeys(false);
        mute(false);
        stopPlayer(null);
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
