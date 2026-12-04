package com.aborazan.salla;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * التفعيل: each phone has a fixed code; the app opens only when that code is in devices.txt
 * (salla/devices.txt in my-app, copied to the fixed link), with a date (trial till that day), «دائم» or «مالك».
 * Owners see «إدارة الأجهزة» and save the file with their own GitHub key, kept on their phone only.
 * Offline: the last answer holds for one day.
 */
final class License {
    private License() {}

    // the list lives in my-app (salla/devices.txt); a build copies it next to the APK on the fixed link
    static final String READ = Store.PAGES_BASE + "devices.txt";
    static final String API = "https://api.github.com/repos/aborazaniphone-cloud/my-app/contents/salla/devices.txt";
    static final String OWNER = "مالك", FOREVER = "دائم";
    static final long DAY = 24L * 3600 * 1000;
    static final TimeZone KSA = TimeZone.getTimeZone("Asia/Riyadh");

    static SharedPreferences p(Context c) { return c.getSharedPreferences("license", Context.MODE_PRIVATE); }

    // ---------- the device code
    private static final String ABC = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

    static String code(Context c) {
        String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (id == null || id.isEmpty()) {
            id = p(c).getString("fallbackId", "");
            if (id.isEmpty()) { id = java.util.UUID.randomUUID().toString(); p(c).edit().putString("fallbackId", id).apply(); }
        }
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("salla-device:" + id).getBytes(StandardCharsets.UTF_8));
            StringBuilder s = new StringBuilder();
            long bits = 0; int n = 0, i = 0;
            while (s.length() < 8) {
                bits = (bits << 8) | (h[i++] & 0xFF); n += 8;
                while (n >= 5 && s.length() < 8) { n -= 5; s.append(ABC.charAt((int) ((bits >> n) & 31))); }
            }
            return s.substring(0, 4) + "-" + s.substring(4);
        } catch (Exception e) { return "0000-0000"; }
    }

    static String norm(String code) {
        return code == null ? "" : code.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", "");
    }

    // ---------- one line of devices.txt
    static final class Entry {
        String code, status, name;
        Entry(String code, String status, String name) { this.code = code; this.status = status; this.name = name; }
        boolean owner() { return OWNER.equals(status); }
        boolean forever() { return FOREVER.equals(status) || owner(); }
        /** the end of the trial day (Riyadh), 0 = no date */
        long until() { return endOf(status); }
        String line() { return code + "  " + status + (name.isEmpty() ? "" : "  " + name); }
    }

    static String digits(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch >= '٠' && ch <= '٩') b.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') b.append((char) ('0' + ch - '۰'));
            else b.append(ch);
        }
        return b.toString();
    }

    static long endOf(String date) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            f.setTimeZone(KSA); f.setLenient(false);
            Date d = f.parse(digits(date).trim().replace('/', '-'));
            return d == null ? 0 : d.getTime() + DAY - 1;
        } catch (Exception e) { return 0; }
    }

    static String dayOf(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        f.setTimeZone(KSA);
        return f.format(new Date(t));
    }

    static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.split("\n")) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] t = l.split("\\s+");
            if (t.length < 2 || norm(t[0]).length() != 8) continue;
            String status = t[1];
            StringBuilder name = new StringBuilder();
            boolean owner = false;
            for (int i = 2; i < t.length; i++) {
                if (OWNER.equals(t[i])) { owner = true; continue; }
                if (name.length() > 0) name.append(' ');
                name.append(t[i]);
            }
            if (owner) status = OWNER;
            String n = norm(t[0]);
            out.add(new Entry(n.substring(0, 4) + "-" + n.substring(4), status, name.toString()));
        }
        return out;
    }

    static String write(List<Entry> list) {
        StringBuilder s = new StringBuilder("# مساعد الطلبات — الأجهزة المفعّلة\n# الكود  الحالة (تاريخ آخر يوم / دائم / مالك)  الاسم\n");
        for (Entry e : list) s.append(e.line()).append('\n');
        return s.toString();
    }

    static Entry find(List<Entry> list, String code) {
        String n = norm(code);
        for (Entry e : list) if (norm(e.code).equals(n)) return e;
        return null;
    }

    // ---------- HTTP
    static final class Resp { int code; String body = ""; long date; }

    static Resp http(String method, String url, String token, String accept, String body) throws Exception {
        HttpURLConnection k = (HttpURLConnection) new URL(url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis()).openConnection();
        k.setConnectTimeout(10000);
        k.setReadTimeout(15000);
        k.setUseCaches(false);
        k.setRequestMethod(method);
        k.setRequestProperty("User-Agent", "salla-app");
        k.setRequestProperty("Cache-Control", "no-cache");
        if (accept != null) k.setRequestProperty("Accept", accept);
        if (token != null && !token.isEmpty()) k.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (body != null) {
                k.setDoOutput(true);
                k.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = k.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            Resp r = new Resp();
            r.code = k.getResponseCode();
            r.date = k.getHeaderFieldDate("Date", 0);
            InputStream in = r.code < 400 ? k.getInputStream() : k.getErrorStream();
            if (in != null) try (InputStream i = in) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
                r.body = b.toString("UTF-8");
            }
            return r;
        } finally { k.disconnect(); }
    }

    /** The list as GitHub has it now; null = could not reach it. now[0] gets the server's time. */
    static List<Entry> fetch(Context c, long[] now) {
        for (int i = 0; i < 2; i++) try {
            Resp r = http("GET", READ, null, null, null);
            if (r.date > 0) now[0] = r.date;
            if (r.code == 200) return parse(r.body);
            if (r.code == 404) return new ArrayList<>();
        } catch (Exception ignored) {}
        return null;
    }

    // ---------- the state on this phone
    static final String OK = "ok", EXPIRED = "expired", NONE = "none";

    static String token(Context c) { return p(c).getString("token", ""); }
    static boolean owner(Context c) { return allowed(c) && p(c).getBoolean("owner", false); }

    static boolean allowed(Context c) {
        SharedPreferences s = p(c);
        if (!OK.equals(s.getString("state", NONE))) return false;
        long now = System.currentTimeMillis(), at = s.getLong("checkedAt", 0);
        if (now - at > DAY || at - now > 3600_000L) return false; // a day offline, or the clock moved back
        long until = s.getLong("until", 0);
        long serverNow = s.getLong("serverAt", at) + (now - at);
        return until == 0 || serverNow <= until;
    }

    /** checks GitHub and saves the answer; returns the state (OK / EXPIRED / NONE), or null when offline */
    static String check(Context c) {
        long[] now = {System.currentTimeMillis()};
        // just saved from this phone: the link still has the old list for a few minutes, trust what was saved
        if (System.currentTimeMillis() - p(c).getLong("savedAt", 0) < 10 * 60_000L) return p(c).getString("state", NONE);
        List<Entry> list = fetch(c, now);
        if (list == null) return null;
        save(c, find(list, code(c)), now[0]);
        return p(c).getString("state", NONE);
    }

    static void save(Context c, Entry e, long serverNow) {
        SharedPreferences.Editor ed = p(c).edit()
                .putLong("checkedAt", System.currentTimeMillis()).putLong("serverAt", serverNow);
        if (e == null) {
            ed.putString("state", NONE).putBoolean("owner", false).putLong("until", 0).putString("name", "");
        } else {
            long until = e.forever() ? 0 : e.until();
            boolean ok = e.forever() || (until > 0 && serverNow <= until);
            ed.putString("state", ok ? OK : EXPIRED).putBoolean("owner", e.owner()).putLong("until", until).putString("name", e.name);
        }
        ed.apply();
    }

    private static long lastBg;

    /**
     * At the top of each screen that starts work. Allowed → true (and a quiet re-check in the background,
     * which closes the screen if he was stopped). Not allowed → the code screen, and false.
     */
    static boolean gate(Activity a) {
        if (!allowed(a)) { lock(a); a.finish(); return false; }
        long t = System.currentTimeMillis();
        if (t - lastBg > 120_000L) {
            lastBg = t;
            Context app = a.getApplicationContext();
            new Thread(() -> {
                String s = check(app);
                if (s != null && !OK.equals(s)) a.runOnUiThread(() -> {
                    if (!a.isFinishing()) { lock(a); a.finish(); }
                });
            }).start();
        }
        return true;
    }

    static void lock(Context c) {
        c.startActivity(new Intent(c, LicenseActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    // ---------- owner: saving the file
    /** reads the file with its sha (for saving), with the owner's key; throws a message he can read */
    static final class Doc { List<Entry> list = new ArrayList<>(); String sha; long now; boolean readOnly; }

    static Doc load(Context c) throws Exception {
        String tok = token(c);
        if (tok.isEmpty()) { // no key: show the list as the app sees it, no saving
            long[] now = {System.currentTimeMillis()};
            List<Entry> l = fetch(c, now);
            if (l == null) throw new Exception("ما قدرت أجيب القائمة، تأكد من النت");
            Doc d = new Doc(); d.list = l; d.now = now[0]; d.readOnly = true;
            return d;
        }
        Resp r = http("GET", API, tok, "application/vnd.github+json", null);
        Doc d = new Doc();
        d.now = r.date > 0 ? r.date : System.currentTimeMillis();
        if (r.code == 404) return d;
        if (r.code != 200) throw new Exception(why(r.code));
        JSONObject j = new JSONObject(r.body);
        d.sha = j.optString("sha", null);
        String b64 = j.optString("content", "").replaceAll("\\s", "");
        d.list = parse(new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8));
        return d;
    }

    interface Change { void on(Doc d); }

    /** load → change → save, once more if someone saved in between. Returns the saved list. */
    static Doc edit(Context c, String message, Change ch) throws Exception {
        for (int round = 0; ; round++) {
            Doc d = load(c);
            if (d.readOnly) throw new Exception("للحفظ من الجوال تحتاج مفتاح GitHub");
            ch.on(d);
            JSONObject b = new JSONObject();
            b.put("message", message);
            b.put("content", Base64.encodeToString(write(d.list).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            if (d.sha != null) b.put("sha", d.sha);
            Resp r = http("PUT", API, token(c), "application/vnd.github+json", b.toString());
            if (r.code == 200 || r.code == 201) {
                Entry me = find(d.list, code(c));
                save(c, me, d.now);
                p(c).edit().putLong("savedAt", System.currentTimeMillis()).apply();
                return d;
            }
            if ((r.code == 409 || r.code == 422) && round == 0) continue;
            throw new Exception(why(r.code));
        }
    }

    static String why(int code) {
        if (code == 401) return "المفتاح غلط أو منتهي";
        if (code == 403 || code == 404) return "المفتاح ما له صلاحية كتابة على my-app";
        if (code == 409 || code == 422) return "أحد حفظ بنفس الوقت، جرّب مرة ثانية";
        return "GitHub رد بخطأ " + code;
    }

    /** the trial's last day: 7 days after today, or after its current end if that is later */
    static String plus7(String status, long now) {
        long base = Math.max(now, endOf(status));
        Calendar k = Calendar.getInstance(KSA);
        k.setTimeInMillis(base);
        k.add(Calendar.DAY_OF_MONTH, 7);
        return dayOf(k.getTimeInMillis());
    }
}
