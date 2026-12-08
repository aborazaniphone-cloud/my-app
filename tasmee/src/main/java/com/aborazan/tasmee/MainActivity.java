package com.aborazan.tasmee;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

/**
 * تسميع: the Quran recitation page (assets/web) in a WebView, served from
 * https://tasmee.local/ so fetch() works, plus the phone's own Arabic speech
 * recognition through the TasmeeNative bridge.
 */
public class MainActivity extends Activity {
    private static final String HOST = "tasmee.local";
    private static final int REQ_MIC = 1;

    private WebView web;
    private SpeechRecognizer sr;
    private boolean want = false;
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.parseColor("#0F4C5C"));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String p = u.getPath();
                if (p == null || p.equals("/") || p.isEmpty()) p = "/index.html";
                String mime = mime(p);
                try {
                    InputStream in = getAssets().open("web" + p);
                    return new WebResourceResponse(mime, mime.startsWith("font") ? null : "utf-8", in);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "TasmeeNative");
        setContentView(web);
        if (saved != null) web.restoreState(saved);
        else web.loadUrl("https://" + HOST + "/index.html");
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    /** Called from the page: window.TasmeeNative.start() / stop() */
    private class Bridge {
        @JavascriptInterface public void start() { h.post(MainActivity.this::begin); }
        @JavascriptInterface public void stop() { h.post(MainActivity.this::end); }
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
        listen();
        emit("state", "listening");
    }

    private void end() {
        want = false;
        h.removeCallbacksAndMessages(null);
        if (sr != null) sr.stopListening();
        emit("state", "idle");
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
        // recitation has long pauses (madd, breath): wait longer before ending a phrase
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        try {
            sr.startListening(i);
        } catch (Exception e) {
            fresh();
            h.postDelayed(this::listen, 400);
        }
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onPartialResults(Bundle b) { emit("partial", first(b)); }

        @Override public void onResults(Bundle b) {
            emit("final", first(b));
            if (want) h.postDelayed(MainActivity.this::listen, 80);
        }

        @Override public void onError(int err) {
            if (!want) return;
            if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                want = false;
                emit("error", "لم يُسمح باستخدام الميكروفون.");
                emit("state", "idle");
                return;
            }
            if (err == SpeechRecognizer.ERROR_NETWORK || err == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    || err == SpeechRecognizer.ERROR_SERVER) {
                emit("error", "التعرّف على الصوت يحتاج اتصال إنترنت، أو نزّل اللغة العربية للتعرّف دون اتصال.");
            }
            if (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || err == SpeechRecognizer.ERROR_CLIENT) fresh();
            // silence or no match: just keep listening
            h.postDelayed(MainActivity.this::listen, 300);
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

    /** Sends a voice event to the page: window.__voice(type, text) */
    private void emit(String type, String text) {
        if (web == null) return;
        String js = "window.__voice&&window.__voice(" + JSONObject.quote(type) + "," + JSONObject.quote(text) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_MIC) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) begin();
        else {
            emit("error", "لم يُسمح باستخدام الميكروفون. تقدر تسمح له من إعدادات التطبيق.");
            emit("state", "idle");
        }
    }

    @Override protected void onPause() { super.onPause(); if (want) end(); }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

    @Override protected void onDestroy() {
        if (sr != null) sr.destroy();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
