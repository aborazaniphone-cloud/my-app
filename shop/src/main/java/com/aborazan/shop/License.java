package com.aborazan.shop;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/**
 * التجربة والتفعيل.
 * Trial: 7 days from accepting the welcome screen, with limits (10 numbers saved per group,
 * 3 groups and 5 people per offer). After 7 days the app shows only the activation screen.
 * Activation: each phone has a fixed code; when the code is in shop/devices.txt (my-app, copied to the
 * fixed link by the «Shop devices» workflow) the app is full: «سنوي حتى:YYYY-MM-DD» until that day (99 riyals a
 * year), «دائم» for life (only the owner gives it, free), «مالك» for the owner's own phones.
 * Owners add and remove codes from «إدارة الأجهزة» with their own GitHub key, kept on their phone only.
 * The counters live on this phone (not in the backup), so a restore doesn't reset them.
 */
final class License {
    private License() {}

    static final String READ = "https://aborazaniphone-cloud.github.io/salla-releases/shop-devices.txt";
    static final String API = "https://api.github.com/repos/aborazaniphone-cloud/my-app/contents/shop/devices.txt";
    static final String OWNER = "مالك", FOREVER = "دائم", YEARLY = "سنوي", UNTIL = "حتى:";
    static final String SELLER = "966599776340", FULL_PRICE = "199", LAUNCH_PRICE = "99", LAUNCH = "إطلاق";
    /** the first 50 paying phones get the launch price, and keep it on every renewal */
    static final int LAUNCH_SLOTS = 50;
    /** days before the end of a year when the app starts reminding to renew */
    static final int WARN_DAYS = 7;
    static final long DAY = 24L * 3600 * 1000;
    static final int TRIAL_DAYS = 7, TRIAL_NUMS = 10, TRIAL_GROUPS = 3, TRIAL_PEOPLE = 5, TRIAL_CATALOG = 3;
    /** a licensed phone that has been offline this long checks again before it trusts the last answer */
    static final long OFFLINE_OK = 3 * DAY;

    static SharedPreferences p(Context c) { return c.getSharedPreferences("license", Context.MODE_PRIVATE); }

    // ---------- the device code (the same as the other apps on this phone: same signing key, same ANDROID_ID)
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
        /** the last day of a yearly subscription (yyyy-MM-dd), "" for none */
        String until = "";
        /** one of the first {@link #LAUNCH_SLOTS}: pays the launch price, renewals too */
        boolean launch;
        Entry(String code, String status, String name) { this.code = code; this.status = status; this.name = name; }
        boolean owner() { return OWNER.equals(status); }
        boolean forever() { return FOREVER.equals(status) || owner(); }
        boolean yearly() { return YEARLY.equals(status) && endMs() > 0; }
        /** the moment it ends: the end of its last day, Saudi time; 0 when it has no date */
        long endMs() { return dayEnd(until); }
        boolean activeNow() { return forever() || yearly() && System.currentTimeMillis() < endMs(); }
        String line() { return code + "  " + status + (until.isEmpty() ? "" : "  " + UNTIL + until) + (launch ? "  " + LAUNCH : "") + (name.isEmpty() ? "" : "  " + name); }
    }

    private static final java.util.TimeZone KSA = java.util.TimeZone.getTimeZone("Asia/Riyadh");

    static long dayEnd(String ymd) {
        if (ymd == null || !ymd.matches("\\d{4}-\\d{2}-\\d{2}")) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            f.setTimeZone(KSA);
            f.setLenient(false);
            return f.parse(ymd).getTime() + DAY;
        } catch (Exception e) { return 0; }
    }

    static String ymd(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        f.setTimeZone(KSA);
        return f.format(new java.util.Date(ms));
    }

    /** One year on: from the old end when it is still running (renewed early keeps its days), else from today. */
    static String plusYear(String until) {
        long base = Math.max(dayEnd(until) - DAY, System.currentTimeMillis());
        java.util.Calendar c = java.util.Calendar.getInstance(KSA, Locale.ROOT);
        c.setTimeInMillis(base);
        c.add(java.util.Calendar.YEAR, 1);
        return ymd(c.getTimeInMillis());
    }

    /** «2027-12-26» → «26/12/2027» for showing. */
    static String show(String ymd) {
        String[] t = ymd == null ? new String[0] : ymd.split("-");
        return t.length == 3 ? t[2] + "/" + t[1] + "/" + t[0] : "";
    }

    static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.split("\n")) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] t = l.split("\\s+");
            if (t.length < 2 || norm(t[0]).length() != 8) continue;
            String status = t[1], until = "";
            boolean launch = false;
            StringBuilder name = new StringBuilder();
            for (int i = 2; i < t.length; i++) {
                if (OWNER.equals(t[i])) { status = OWNER; continue; }
                if (t[i].startsWith(UNTIL)) { until = t[i].substring(UNTIL.length()); continue; }
                if (LAUNCH.equals(t[i])) { launch = true; continue; }
                if (name.length() > 0) name.append(' ');
                name.append(t[i]);
            }
            String n = norm(t[0]);
            Entry e = new Entry(n.substring(0, 4) + "-" + n.substring(4), status, name.toString());
            e.until = until;
            e.launch = launch;
            out.add(e);
        }
        return out;
    }

    static String write(List<Entry> list) {
        StringBuilder s = new StringBuilder("# متجري — الأجهزة المفعّلة\n# الكود  الحالة (سنوي حتى:السنة-الشهر-اليوم / دائم / مالك)  الاسم\n");
        for (Entry e : list) s.append(e.line()).append('\n');
        return s.toString();
    }

    /** How many launch places are taken (paying phones marked «إطلاق»). */
    static int launchTaken(List<Entry> list) {
        int n = 0;
        for (Entry e : list) if (e.launch) n++;
        return n;
    }

    static Entry find(List<Entry> list, String code) {
        String n = norm(code);
        for (Entry e : list) if (norm(e.code).equals(n)) return e;
        return null;
    }

    // ---------- HTTP
    static final class Resp { int code; String body = ""; }

    static Resp http(String method, String url, String token, String body) throws Exception {
        HttpURLConnection k = (HttpURLConnection) new URL(url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis()).openConnection();
        k.setConnectTimeout(10000);
        k.setReadTimeout(15000);
        k.setUseCaches(false);
        k.setRequestMethod(method);
        k.setRequestProperty("User-Agent", "shop-app");
        k.setRequestProperty("Cache-Control", "no-cache");
        if (token != null && !token.isEmpty()) {
            k.setRequestProperty("Authorization", "Bearer " + token);
            k.setRequestProperty("Accept", "application/vnd.github+json");
        }
        try {
            if (body != null) {
                k.setDoOutput(true);
                k.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = k.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            Resp r = new Resp();
            r.code = k.getResponseCode();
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

    /** The list as the fixed link has it now; null = could not reach it. */
    static List<Entry> fetch() {
        for (int i = 0; i < 2; i++) try {
            Resp r = http("GET", READ, null, null);
            if (r.code == 200) return parse(r.body);
            if (r.code == 404) return new ArrayList<>();
        } catch (Exception ignored) {}
        return null;
    }

    // ---------- the state on this phone
    static String token(Context c) { return p(c).getString("token", ""); }

    /** In the list (a running year / دائم / مالك), checked online in the last 3 days. */
    static boolean licensed(Context c) {
        SharedPreferences s = p(c);
        if (!s.getBoolean("licensed", false)) return false;
        long now = System.currentTimeMillis(), at = s.getLong("checkedAt", 0), end = s.getLong("endMs", 0);
        if (end > 0 && now >= end) return false;
        return now - at <= OFFLINE_OK && at - now <= 3600_000L;
    }

    /** The yearly subscription's end (0 = for life or none). */
    static long endMs(Context c) { return p(c).getLong("endMs", 0); }

    /** A year that has run out. */
    static boolean expired(Context c) {
        long end = endMs(c);
        return p(c).getBoolean("licensed", false) && end > 0 && System.currentTimeMillis() >= end;
    }

    /** Whole days left in the year (at least 1 while it runs), −1 when for life or none. */
    static int yearDaysLeft(Context c) {
        long end = endMs(c);
        if (end <= 0 || !licensed(c)) return -1;
        long left = end - System.currentTimeMillis();
        return (int) Math.max(1, (left + DAY - 1) / DAY);
    }

    /** Time to remind about renewing. */
    static boolean renewSoon(Context c) { int d = yearDaysLeft(c); return d > 0 && d <= WARN_DAYS; }

    /** What the active licence is, for showing: «مفعّل لين 26/12/2027» or «مفعّل مدى الحياة». */
    static String state(Context c) {
        long end = endMs(c);
        return end > 0 ? "مفعّل لين " + show(ymd(end - DAY)) + " (باقي " + yearDaysLeft(c) + " يوم)" : "مفعّل مدى الحياة";
    }

    /** Licensed once, but too long without the net to be sure. */
    static boolean needsNet(Context c) { return p(c).getBoolean("licensed", false) && !licensed(c) && !expired(c); }

    static boolean owner(Context c) { return licensed(c) && p(c).getBoolean("owner", false); }

    static boolean accepted(Context c) { return p(c).getLong("termsAt", 0) > 0; }

    /** «يلا نبدأ» on the welcome screen: the terms are accepted and the trial starts (once). */
    static void accept(Context c) {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = p(c).edit().putLong("termsAt", now);
        if (p(c).getLong("trialStart", 0) == 0) e.putLong("trialStart", now);
        e.apply();
    }

    static long trialEnd(Context c) {
        long st = p(c).getLong("trialStart", 0);
        return st == 0 ? 0 : st + TRIAL_DAYS * DAY;
    }

    static boolean inTrial(Context c) {
        if (licensed(c)) return false;
        long st = p(c).getLong("trialStart", 0), now = System.currentTimeMillis();
        return st > 0 && now >= st - 3600_000L && now < trialEnd(c);   // a clock moved back ends it too
    }

    /** Whole days left in the trial (at least 1 while it runs). */
    static int daysLeft(Context c) {
        long left = trialEnd(c) - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) Math.max(1, (left + DAY - 1) / DAY);
    }

    /** May the app be used at all now? */
    static boolean usable(Context c) { return licensed(c) || inTrial(c); }

    /** checks the list and saves the answer; true = licensed, false = not, null = offline */
    static Boolean check(Context c) {
        // just saved from this phone: the link has the old list for a few minutes
        if (System.currentTimeMillis() - p(c).getLong("savedAt", 0) < 10 * 60_000L) return licensed(c);
        List<Entry> list = fetch();
        if (list == null) return null;
        p(c).edit().putInt("launchTaken", launchTaken(list)).apply();
        save(c, find(list, code(c)));
        return licensed(c);
    }

    static void save(Context c, Entry e) {
        boolean ok = e != null && (e.forever() || e.yearly());   // a run-out year stays «licensed» with its end, so it reads «انتهى اشتراكك»
        long end = ok && !e.forever() ? e.endMs() : 0;
        p(c).edit().putLong("checkedAt", System.currentTimeMillis()).putBoolean("licensed", ok).putLong("endMs", end)
                .putBoolean("launch", e != null && e.launch)
                .putBoolean("owner", ok && e.owner()).putString("name", e == null ? "" : e.name).apply();
    }

    // ---------- trial counters (only counted while not licensed)
    private static String key(String s) { return s == null ? "" : s.replaceAll("\\s+", " ").trim(); }

    /** Numbers this group may still save in the trial; MAX_VALUE when licensed. */
    static int numsLeft(Context c, String group) {
        if (licensed(c)) return Integer.MAX_VALUE;
        return Math.max(0, TRIAL_NUMS - p(c).getInt("tN:" + key(group), 0));
    }

    static void addNums(Context c, String group, int n) {
        if (licensed(c) || n <= 0) return;
        String k = "tN:" + key(group);
        p(c).edit().putInt(k, p(c).getInt(k, 0) + n).apply();
    }

    /** Groups (or people) this offer may still reach in the trial; MAX_VALUE when licensed. */
    static int sendsLeft(Context c, String postId, boolean people) {
        if (licensed(c)) return Integer.MAX_VALUE;
        return Math.max(0, (people ? TRIAL_PEOPLE : TRIAL_GROUPS) - p(c).getInt((people ? "tP:" : "tG:") + postId, 0));
    }

    static void addSends(Context c, String postId, boolean people, int n) {
        if (licensed(c) || n <= 0) return;
        String k = (people ? "tP:" : "tG:") + postId;
        p(c).edit().putInt(k, p(c).getInt(k, 0) + n).apply();
    }

    /** Ads the trial may still add to WhatsApp Business's catalog; MAX_VALUE when licensed. */
    static int catalogLeft(Context c) {
        if (licensed(c)) return Integer.MAX_VALUE;
        return Math.max(0, TRIAL_CATALOG - p(c).getInt("tC", 0));
    }

    static void addCatalog(Context c) {
        if (licensed(c)) return;
        p(c).edit().putInt("tC", p(c).getInt("tC", 0) + 1).apply();
    }

    static String trialStop(String what) {
        return "أنت في التجربة المجانية، " + what + ".\nاشترك عشان تكمل بدون حدود.";
    }

    /** A trial limit was reached: the message is for the user, with «اطلب التفعيل» beside it. */
    static final class Limit extends IllegalStateException {
        Limit(String msg) { super(msg); }
    }

    static final String TRIAL_OVER = "انتهت التجربة المجانية (" + TRIAL_DAYS + " أيام).\nاشترك عشان تكمل.";
    static final String YEAR_OVER = "انتهى اشتراكك السنوي.\nجدّد الاشتراك عشان تكمل.";

    /** Launch places still open (as of the last check). */
    static int launchLeft(Context c) { return Math.max(0, LAUNCH_SLOTS - p(c).getInt("launchTaken", 0)); }

    /** This phone pays the launch price: it is a launch customer already, or places are still open. */
    static boolean launchPrice(Context c) { return p(c).getBoolean("launch", false) || launchLeft(c) > 0; }

    /** What this phone pays a year now. */
    static String price(Context c) { return launchPrice(c) ? LAUNCH_PRICE : FULL_PRICE; }

    /** Why the app is locked now. */
    static String over(Context c) { return expired(c) ? YEAR_OVER : TRIAL_OVER; }

    /** The message to the seller on WhatsApp, with this phone's code. */
    static Intent askIntent(Context c) {
        String msg = (expired(c) || renewSoon(c) ? "السلام عليكم، أبغى أجدّد اشتراك متجري" : "السلام عليكم، أبغى أشترك في تطبيق متجري")
                + " (" + price(c) + " ريال سنوياً" + (launchPrice(c) ? " — عرض الإطلاق" : "") + ")\nكود جهازي: " + code(c);
        return new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + SELLER + "?text=" + Uri.encode(msg)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    // ---------- owner: saving the list
    static final class Doc { List<Entry> list = new ArrayList<>(); String sha; boolean readOnly; }

    static Doc load(Context c) throws Exception {
        String tok = token(c);
        if (tok.isEmpty()) {
            List<Entry> l = fetch();
            if (l == null) throw new Exception("ما قدرت أجيب القائمة، تأكد من النت");
            Doc d = new Doc(); d.list = l; d.readOnly = true;
            return d;
        }
        Resp r = http("GET", API, tok, null);
        Doc d = new Doc();
        if (r.code == 404) return d;
        if (r.code != 200) throw new Exception(why(r.code));
        JSONObject j = new JSONObject(r.body);
        d.sha = j.optString("sha", null);
        String b64 = j.optString("content", "").replaceAll("\\s", "");
        d.list = parse(new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8));
        return d;
    }

    interface Change { void on(Doc d); }

    /** load → change → save, once more if someone saved in between. */
    static Doc edit(Context c, String message, Change ch) throws Exception {
        for (int round = 0; ; round++) {
            Doc d = load(c);
            if (d.readOnly) throw new Exception("للحفظ من الجوال تحتاج مفتاح GitHub");
            ch.on(d);
            JSONObject b = new JSONObject();
            b.put("message", message);
            b.put("content", Base64.encodeToString(write(d.list).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            if (d.sha != null) b.put("sha", d.sha);
            Resp r = http("PUT", API, token(c), b.toString());
            if (r.code == 200 || r.code == 201) {
                p(c).edit().putInt("launchTaken", launchTaken(d.list)).apply();
                save(c, find(d.list, code(c)));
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
}
