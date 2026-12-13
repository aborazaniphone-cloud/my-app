package com.aborazan.salla;

import android.content.Context;
import android.util.Base64;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/**
 * 📤 the log to Claude by itself: on the owner's phones (the ones with the GitHub key), each run's log
 * (and the page, after a stop) goes to the branch salla-logs of my-app:
 * logs/<device code>/<day>/<time> <تم|وقف> <who>.txt. No internet: kept in a queue and sent later.
 */
final class LogSync {
    private LogSync() {}

    static final String BRANCH = "salla-logs";
    static final String API = "https://api.github.com/repos/aborazaniphone-cloud/my-app/contents/";

    static boolean on(Context c) { return !License.token(c).isEmpty(); }

    private static File dir(Context c) { File d = new File(c.getFilesDir(), "logq"); d.mkdirs(); return d; }

    static String path(Context c, long when, String result, String who) {
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT), time = new SimpleDateFormat("HH-mm-ss", Locale.ROOT);
        day.setTimeZone(License.KSA); time.setTimeZone(License.KSA);
        String w = (who == null ? "" : who).replaceAll("[\\\\/:*?\"<>|#%\\n\\r\\t]", " ").replaceAll("\\s+", " ").trim();
        if (w.length() > 40) w = w.substring(0, 40).trim();
        return "logs/" + License.code(c) + "/" + day.format(new Date(when)) + "/" + time.format(new Date(when)) + " " + result + (w.isEmpty() ? "" : " " + w) + ".txt";
    }

    /** queue one file (a later one with the same path replaces it), then send what is waiting */
    static void put(Context c, String path, String body) {
        if (!on(c)) return;
        Context app = c.getApplicationContext();
        String key = Integer.toHexString(path.hashCode());
        try (FileOutputStream o = new FileOutputStream(new File(dir(app), key + ".q"))) {
            o.write((path + "\n" + body).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
        flush(app);
    }

    private static boolean busy;

    /** send the queue (oldest first); stops at the first network error and tries again next time */
    static void flush(Context c) {
        if (!on(c)) return;
        Context app = c.getApplicationContext();
        synchronized (LogSync.class) { if (busy) return; busy = true; }
        new Thread(() -> {
            try {
                // again while files keep coming (one queued during a send would wait for the next put otherwise)
                for (int pass = 0; pass < 6; pass++) {
                    File[] fs = dir(app).listFiles((d, n) -> n.endsWith(".q"));
                    if (fs == null || fs.length == 0) return;
                    Arrays.sort(fs, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                    for (File f : fs) {
                        long stamp = f.lastModified(), size = f.length();
                        String all = read(f);
                        int nl = all.indexOf('\n');
                        if (nl <= 0) { f.delete(); continue; }
                        int r = send(app, all.substring(0, nl), all.substring(nl + 1));
                        if (r == 0) return;          // offline: later
                        // sent, or refused for good — unless a newer text for the same path was queued meanwhile (it goes next pass)
                        if ((r > 0 || r == -2) && f.lastModified() == stamp && f.length() == size) f.delete();
                    }
                }
            } finally { synchronized (LogSync.class) { busy = false; } }
        }).start();
    }

    /** 1 sent, 0 offline / try later, -2 refused */
    private static int send(Context c, String path, String body) {
        try {
            StringBuilder u = new StringBuilder(API);
            for (String seg : path.split("/")) { if (u.charAt(u.length() - 1) != '/') u.append('/'); u.append(URLEncoder.encode(seg, "UTF-8").replace("+", "%20")); }
            String url = u.toString();
            String tok = License.token(c);
            String sha = null;
            License.Resp g = License.http("GET", url + "?ref=" + BRANCH, tok, "application/vnd.github+json", null);
            if (g.code == 200) sha = new JSONObject(g.body).optString("sha", null);
            else if (g.code != 404) return g.code >= 500 ? 0 : -2;
            JSONObject b = new JSONObject();
            b.put("message", "log: " + path.substring(path.lastIndexOf('/') + 1));
            b.put("branch", BRANCH);
            b.put("content", Base64.encodeToString(body.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            if (sha != null) b.put("sha", sha);
            License.Resp r = License.http("PUT", url, tok, "application/vnd.github+json", b.toString());
            if (r.code == 200 || r.code == 201) return 1;
            return r.code >= 500 || r.code == 409 ? 0 : -2;
        } catch (Exception e) { return 0; }
    }

    private static String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }
}
