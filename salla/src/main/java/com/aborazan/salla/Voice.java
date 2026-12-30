package com.aborazan.salla;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 🔊 The app's spoken words (owners only): his own ElevenLabs voice, with the key kept on this phone; the fixed sentences
 * are kept as files, so each is paid for once. No key, or it didn't answer: the phone's own Arabic voice. Main thread.
 */
final class Voice {
    private Voice() {}
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static MediaPlayer mp;
    private static TextToSpeech tts;
    private static int seq;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("assist", Context.MODE_PRIVATE); }

    /** The voice's settings used to sit among a store's own: moved to the assistant's, out of what a «#حالة» can read. */
    private static void move(Context c) {
        JSONArray a = Stores.all(c);
        for (int i = -1; i < a.length(); i++) {
            JSONObject s = i < 0 ? null : a.optJSONObject(i);
            String id = s == null ? "" : s.optString("id");
            SharedPreferences o = c.getSharedPreferences("salla" + (id.isEmpty() ? "" : "_" + id), Context.MODE_PRIVATE);
            for (String k : new String[]{"elKey", "elVoice", "elStab"}) {
                Object v = o.getAll().get(k);
                if (v == null) continue;
                p(c).edit().putString(k, String.valueOf(v).trim()).commit();
                o.edit().remove(k).commit();
            }
        }
    }

    static void stop() {
        seq++;
        MediaPlayer m = mp; mp = null;
        if (m != null) try { m.release(); } catch (Exception ignored) {}
        if (tts != null) try { tts.stop(); } catch (Exception ignored) {}
    }

    /** Says it, then done (also when it couldn't be said at all). keep: a fixed sentence, its sound kept. */
    static void say(Context ctx, String text, boolean keep, Runnable done) {
        stop();
        final Context c = ctx.getApplicationContext();
        final int my = seq;
        final Runnable end = () -> { if (my == seq && done != null) done.run(); };
        new Thread(() -> {
            File f = null;
            try { move(c); f = sound(c, text, keep); } catch (Exception ignored) {}
            final File ff = f;
            H.post(() -> { if (my != seq) return; if (ff == null || !play(c, ff, end)) phone(c, text, end); });
        }).start();
    }

    private static File sound(Context c, String text, boolean keep) throws Exception {
        String key = p(c).getString("elKey", ""), voice = p(c).getString("elVoice", "").replaceAll("[^\\w]", "");
        if (key.isEmpty() || voice.isEmpty()) return null;
        float stab = 0.4f;
        try { stab = Math.max(0f, Math.min(1f, Float.parseFloat(p(c).getString("elStab", "0.4")))); } catch (Exception ignored) {}
        File dir = new File(keep ? c.getFilesDir() : c.getCacheDir(), "voice");
        dir.mkdirs();
        StringBuilder n = new StringBuilder();
        for (byte b : MessageDigest.getInstance("MD5").digest((voice + stab + text).getBytes("UTF-8"))) n.append(String.format(Locale.US, "%02x", b));
        File f = new File(dir, keep ? n + ".mp3" : "now.mp3");
        if (keep && f.length() > 500) return f;
        HttpURLConnection h = (HttpURLConnection) new URL("https://api.elevenlabs.io/v1/text-to-speech/" + voice + "?output_format=mp3_44100_128").openConnection();
        try {
            h.setRequestMethod("POST");
            h.setConnectTimeout(7000); h.setReadTimeout(15000);
            h.setDoOutput(true);
            h.setRequestProperty("content-type", "application/json");
            h.setRequestProperty("xi-api-key", key);
            JSONObject body = new JSONObject().put("text", text).put("model_id", "eleven_multilingual_v2")
                    .put("voice_settings", new JSONObject().put("stability", stab).put("similarity_boost", 0.8));
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
            if (h.getResponseCode() != 200) return null;
            File t = new File(dir, "part");
            try (InputStream in = h.getInputStream(); OutputStream o = new FileOutputStream(t)) {
                byte[] buf = new byte[8192]; int k;
                while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
            }
            return t.length() > 500 && t.renameTo(f) ? f : null;
        } finally { h.disconnect(); }
    }

    private static boolean play(Context c, File f, Runnable end) {
        try {
            MediaPlayer m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            m.setDataSource(f.getPath());
            m.setOnCompletionListener(x -> { if (mp == x) mp = null; x.release(); end.run(); });
            m.setOnErrorListener((x, a, b) -> { if (mp == x) mp = null; x.release(); end.run(); return true; });
            m.prepare();
            m.start();
            mp = m;
            return true;
        } catch (Exception e) { f.delete(); return false; }
    }

    private static void phone(Context c, String text, Runnable end) {
        final int my = seq;
        final Runnable go = () -> {
            if (my != seq) return;
            int l = tts.setLanguage(new Locale("ar"));
            if (l == TextToSpeech.LANG_MISSING_DATA || l == TextToSpeech.LANG_NOT_SUPPORTED) { end.run(); return; }
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { H.post(end); }
                @Override public void onError(String id) { H.post(end); }
            });
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "s" + my) != TextToSpeech.SUCCESS) end.run();
        };
        if (tts != null) { go.run(); return; }
        tts = new TextToSpeech(c, st -> H.post(() -> { if (st == TextToSpeech.SUCCESS) go.run(); else { tts = null; end.run(); } }));
    }

    // ---------- an order asked for by voice: its end is said too
    static void expect(Context c, long orderId) { p(c).edit().putLong("vOrder", orderId).putLong("vAt", System.currentTimeMillis()).apply(); }
    private static boolean mine(Context c, long orderId) {
        boolean y = orderId != 0 && p(c).getLong("vOrder", 0) == orderId && System.currentTimeMillis() - p(c).getLong("vAt", 0) < 20 * 60_000L;
        if (y) p(c).edit().remove("vOrder").apply();
        return y;
    }
    static void made(Context c, long orderId, String no) {
        if (mine(c, orderId)) say(c, "أبشر، تم الطلب. ورقمه " + (no == null ? "" : no.replaceAll("\\D", "").replaceAll("(\\d)(?=\\d)", "$1 ")), false, null);
    }
    static void stopped(Context c, long orderId) {
        if (mine(c, orderId)) say(c, "الطلب وقف وما اكتمل. شوف السبب على الشاشة.", true, null);
    }
}
