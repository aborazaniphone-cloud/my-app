package com.aborazan.asmaai;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;

/**
 * One message to a whole label, one chat at a time: the app opens each WhatsApp chat with the
 * message already written, the user only presses Send. Progress is remembered per label.
 */
final class SendQueue {
    private SendQueue() {}

    static final String WAB = "com.whatsapp.w4b", WA = "com.whatsapp";
    static final int DAILY_SAFE = 40;

    static final String DEFAULT_MSG =
            "Halo {nama}, selamat siang.\n"
            + "Saya sedang mencari gaharu siap jual (kayu/potongan gaharu yang sudah jadi, bukan pohon).\n"
            + "Kalau ada stok, mohon kirim foto, berat dan harga.\n"
            + "Terima kasih banyak 🙏";

    static final class Person {
        final long rawId; final String name, number;
        Person(long rawId, String name, String number) { this.rawId = rawId; this.name = name; this.number = number; }
    }

    static long labelId = -1;
    static String title = "", message = "", pkg = WAB;
    static final ArrayList<Person> people = new ArrayList<>();

    static boolean active() { return labelId > 0 && !people.isEmpty() && nextIndex(null) >= 0; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("asmaai", Context.MODE_PRIVATE); }

    static HashSet<String> sent(Context c, long label) {
        return new HashSet<>(prefs(c).getStringSet("sent_" + label, new HashSet<>()));
    }

    private static HashSet<String> sentCache = new HashSet<>();

    static void start(Context c, long label, String t, ArrayList<Person> ps, String msg, String app) {
        labelId = label; title = t; message = msg; pkg = app;
        people.clear();
        people.addAll(ps);
        sentCache = sent(c, label);
        prefs(c).edit().putString("msg", msg).putString("waPkg", app).apply();
        CollectorService s = CollectorService.instance;
        if (s != null) s.refresh();
    }

    static void stop() {
        labelId = -1;
        people.clear();
        CollectorService s = CollectorService.instance;
        if (s != null) s.refresh();
    }

    /** Index of the next person not messaged yet, or -1. */
    static int nextIndex(Context c) {
        HashSet<String> done = c == null ? sentCache : (sentCache = sent(c, labelId));
        for (int i = 0; i < people.size(); i++) if (!done.contains(String.valueOf(people.get(i).rawId))) return i;
        return -1;
    }

    static int doneCount() {
        int n = 0;
        for (Person p : people) if (sentCache.contains(String.valueOf(p.rawId))) n++;
        return n;
    }

    /** Opens the next chat with the message ready. Returns false when everyone is done. */
    static boolean openNext(Context c) {
        int i = nextIndex(c);
        if (i < 0) { stop(); return false; }
        Person p = people.get(i);
        String text = personalize(message, p.name, prefs(c).getString("prefix", ""));
        String digits = Num.canon(p.number);
        try {
            Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + digits
                    + "&text=" + URLEncoder.encode(text, "UTF-8")));
            if (installed(c, pkg)) in.setPackage(pkg);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(in);
        } catch (Exception e) {
            return false;
        }
        HashSet<String> done = sent(c, labelId);
        done.add(String.valueOf(p.rawId));
        sentCache = done;
        SharedPreferences sp = prefs(c);
        String today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        int count = today.equals(sp.getString("day", "")) ? sp.getInt("dayCount", 0) : 0;
        sp.edit().putStringSet("sent_" + labelId, done).putString("day", today).putInt("dayCount", count + 1).apply();
        CollectorService s = CollectorService.instance;
        if (s != null) s.refresh();
        return true;
    }

    static int todayCount(Context c) {
        SharedPreferences sp = prefs(c);
        String today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        return today.equals(sp.getString("day", "")) ? sp.getInt("dayCount", 0) : 0;
    }

    static void reset(Context c, long label) {
        prefs(c).edit().remove("sent_" + label).apply();
        if (label == labelId) sentCache = new HashSet<>();
    }

    /** The real name from the contact ("Ahmed (Group)" → "Ahmed"); unknown names become "Bapak/Ibu". */
    static String realName(String contactName, String prefix) {
        if (contactName == null) return "";
        String n = contactName.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
        String p = prefix == null ? "" : prefix.trim();
        if (n.matches("^(بدون اسم|" + java.util.regex.Pattern.quote(p.isEmpty() ? "\u0000" : p) + ")\\s*\\d+$")) return "";
        if (n.matches(".*\\d{6,}.*")) return "";
        return n;
    }

    static String personalize(String msg, String contactName, String prefix) {
        String n = realName(contactName, prefix);
        String fill = n.isEmpty() ? "Bapak/Ibu" : n;
        return msg.replace("{nama}", fill).replace("{الاسم}", n.isEmpty() ? "" : n).replace("  ", " ");
    }

    static boolean installed(Context c, String p) {
        try { c.getPackageManager().getPackageInfo(p, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }
}
