package com.aborazan.shop;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;

/**
 * Posting one offer to many WhatsApp groups: one group at a time, or 5 at a time (WhatsApp's limit).
 * The bubble picks the groups in WhatsApp's "send to" screen; the user only presses Send.
 */
final class Publish {
    private Publish() {}

    /** Groups the bubble still has to tick in the WhatsApp picker right now. */
    static final ArrayList<String> batch = new ArrayList<>();
    static volatile boolean selecting, sending;
    static long deadline, lastNext;

    // ---------------------------------------------------------------- automatic sending
    static boolean auto(Context c) { return p(c).getBoolean("pubAuto", false); }
    static int cap(Context c) { return p(c).getInt("autoCap", 100); }

    static int sentToday(Context c) {
        String d = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        return d.equals(p(c).getString("autoDay", "")) ? p(c).getInt("autoCount", 0) : 0;
    }

    private static void addToday(Context c, int n) {
        String d = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        int cur = d.equals(p(c).getString("autoDay", "")) ? p(c).getInt("autoCount", 0) : 0;
        p(c).edit().putString("autoDay", d).putInt("autoCount", cur + n).apply();
    }

    private static SharedPreferences p(Context c) { return Data.prefs(c); }

    static String postId(Context c) { return p(c).getString("pubPost", ""); }
    static int mode(Context c) { return p(c).getInt("pubMode", 5); }

    static Data.Entry post(Context c) {
        String id = postId(c);
        return id.isEmpty() ? null : Data.find(c, Data.POSTS, id);
    }

    static ArrayList<String> remaining(Context c, Data.Entry e) {
        ArrayList<String> out = new ArrayList<>();
        if (e == null) return out;
        for (String g : Data.groups(c)) if (!e.doneGroups.contains(g)) out.add(g);
        return out;
    }

    static boolean active(Context c) {
        Data.Entry e = post(c);
        return e != null && !remaining(c, e).isEmpty();
    }

    static void start(Context c, String id, int mode, boolean auto) {
        p(c).edit().putString("pubPost", id).putInt("pubMode", mode).putBoolean("pubAuto", auto).apply();
        lastNext = 0;
    }

    static void stop(Context c) {
        p(c).edit().remove("pubPost").putBoolean("pubAuto", false).apply();
        batch.clear();
        selecting = false;
        sending = false;
    }

    /**
     * Opens WhatsApp with the offer ready and lets the bubble tick the next group(s).
     * The groups are marked as sent now; untick them in the app if you didn't send.
     * Returns the names for this round, or null when all groups are done.
     */
    static synchronized ArrayList<String> next(Context c) {
        Data.Entry e = post(c);
        ArrayList<String> rest = remaining(c, e);
        if (e == null || rest.isEmpty()) { stop(c); return null; }
        // Ignore a second call while a round is still running (the app and the bubble can both ask).
        if (selecting || sending || System.currentTimeMillis() - lastNext < 4000) return new ArrayList<>();
        int n = Math.min(mode(c), rest.size());
        if (auto(c)) {
            int left = cap(c) - sentToday(c);
            if (left <= 0) { stop(c); throw new IllegalStateException("وصلت حد اليوم (" + cap(c) + " جروب)"); }
            n = Math.min(n, left);
            addToday(c, n);
        }
        lastNext = System.currentTimeMillis();
        ArrayList<String> now = new ArrayList<>(rest.subList(0, n));
        e.doneGroups.addAll(now);
        e.published++;
        e.lastPublished = System.currentTimeMillis();
        Data.put(c, Data.POSTS, e);
        batch.clear();
        batch.addAll(now);
        selecting = ShopBubble.on();
        deadline = System.currentTimeMillis() + 40_000;
        java.util.List<Data.Entry> one = java.util.Collections.singletonList(e);
        c.startActivity(Data.share(c, one, false, null));
        return now;
    }
}
