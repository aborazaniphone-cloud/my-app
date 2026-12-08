package com.aborazan.salla;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 💬 orders from the Claude chat: Claude puts a message in inbox/<this phone's code>/<yyyyMMdd-HHmmss>.txt
 * on the branch salla-logs; the owner's phone looks every 30 s (app on screen or bubble on), claims it by
 * creating inbox-done/<code>/<same>.txt (only one taker), then runs it like a WhatsApp message.
 * Its log reaches GitHub by itself (LogSync). Older than 6 hours: not run.
 */
final class Inbox {
    private Inbox() {}

    static final String BASE = LogSync.API, REF = "?ref=" + LogSync.BRANCH;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Context app;
    private static boolean started, inFlight;
    static boolean mainVisible;

    static void start(Context c) {
        app = c.getApplicationContext();
        if (started) return;
        started = true;
        H.postDelayed(tick, 5000);
    }

    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            try { look(); } catch (Exception ignored) {}
            H.postDelayed(this, 30000);
        }
    };

    // a command ran on another store: back to his own once the work is over (idle for 90 s, and at least 2 minutes after)
    private static String backTo; private static long backAt; private static int idle;
    static void returnTo(Context c, String storeId) { backTo = storeId; backAt = System.currentTimeMillis(); idle = 0; }

    private static void look() {
        if (app == null) return;
        if (backTo != null) {
            if (SallaWebActivity.busy()) idle = 0;
            else if (++idle >= 3 && System.currentTimeMillis() - backAt > 120_000L) {
                if (!backTo.equals(Stores.active(app))) Stores.switchTo(app, backTo);
                backTo = null;
            }
        }
        if (inFlight || !LogSync.on(app) || !License.allowed(app)) return;
        if (!(mainVisible || Bubble.on())) return;
        if (SallaWebActivity.busy() || backTo != null) return; // one thing at a time (and his store back first)
        inFlight = true;
        new Thread(() -> {
            try { take(); } catch (Exception ignored) {} finally { inFlight = false; }
        }).start();
    }

    private static List<String> names(String dir) throws Exception {
        List<String> out = new ArrayList<>();
        License.Resp r = License.http("GET", BASE + dir + REF, License.token(app), "application/vnd.github+json", null);
        if (r.code != 200) return out;
        JSONArray a = new JSONArray(r.body);
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); if ("file".equals(o.optString("type"))) out.add(o.optString("name")); }
        return out;
    }

    private static void take() throws Exception {
        String code = License.code(app);
        List<String> in = names("inbox/" + code);
        if (in.isEmpty()) return;
        Set<String> done = new HashSet<>(names("inbox-done/" + code));
        Collections.sort(in);
        for (String n : in) {
            if (!n.endsWith(".txt") || done.contains(n)) continue;
            String id = n.substring(0, n.length() - 4);
            boolean old = tooOld(id);
            // claim it: creating the done file works only once (GitHub refuses a second create without its sha)
            JSONObject b = new JSONObject();
            b.put("message", "inbox: " + n);
            b.put("branch", LogSync.BRANCH);
            String first = old ? "⏰ ما نفذته: أقدم من 6 ساعات" : "⏳ استلمه الجهاز " + code;
            b.put("content", Base64.encodeToString(first.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            License.Resp c = License.http("PUT", BASE + "inbox-done/" + code + "/" + n, License.token(app), "application/vnd.github+json", b.toString());
            if (c.code != 201) continue; // someone else, or no network
            if (old) continue;
            License.Resp t = License.http("GET", BASE + "inbox/" + code + "/" + n + REF, License.token(app), "application/vnd.github.raw", null);
            if (t.code != 200) { reply(id, "⛔ ما قدرت أقرأ الرسالة (" + t.code + ")"); continue; }
            String text = t.body;
            // state / settings / a store switch: in the background, nothing opens; only real work needs Salla's screen
            if (!RemoteActivity.needsScreen(text)) H.post(() -> RemoteActivity.quiet(app, id, text));
            else H.post(() -> app.startActivity(new Intent(app, RemoteActivity.class).putExtra("id", id).putExtra("text", text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            return; // one per look
        }
    }

    private static boolean tooOld(String id) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
            f.setTimeZone(License.KSA);
            return System.currentTimeMillis() - f.parse(id.substring(0, 15)).getTime() > 6 * 3600_000L;
        } catch (Exception e) { return false; }
    }

    /** the result of one message, next to it (Claude reads it) */
    static void reply(String id, String text) {
        if (app == null) return;
        LogSync.put(app, "inbox-done/" + License.code(app) + "/" + id + ".txt", text);
    }
}
