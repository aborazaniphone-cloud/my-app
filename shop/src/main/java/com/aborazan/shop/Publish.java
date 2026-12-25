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
    /** Everyone this round meant to reach (batch empties as the bubble ticks them). */
    static final ArrayList<String> round = new ArrayList<>();
    /** How many rounds a group failed to get ticked — after 2 it's left alone. */
    static final java.util.HashMap<String, Integer> misses = new java.util.HashMap<>();
    static volatile boolean selecting, sending;

    // ---------------------------------------------------------------- forwarding from your own chat
    /** Your own number (digits); set in the app's settings. Empty = the old way (share straight to the groups). */
    static String myNum(Context c) { return p(c).getString("myNum", ""); }
    /** Groups get the offer by forwarding it from your own chat (uploaded once), not by sharing it to them. */
    static boolean forward(Context c) { return !people(c) && !myNum(c).isEmpty() && ShopBubble.on(); }
    /** The offer id that's already in your own chat and fully uploaded (✓) — forwarding can start. */
    static volatile String readyFor = "";

    /** How many chat messages the offer makes: one per photo/video, or one for words only. */
    static int rows(Context c, Data.Entry e) {
        int n = 0;
        for (String im : e.images) if (Data.img(c, im).exists()) n++;
        for (String v : e.videos) if (Data.videoOk(c, v)) n++;
        return Math.max(1, n);
    }
    static long deadline, lastNext;

    // ---------------------------------------------------------------- automatic sending
    static boolean auto(Context c) { return p(c).getBoolean("pubAuto", false); }

    /** "groups" or "people". */
    static String target(Context c) { return p(c).getString("pubTarget", "groups"); }
    static boolean people(Context c) { return "people".equals(target(c)); }
    private static String sfx(Context c) { return people(c) ? "P" : ""; }

    static int cap(Context c) { return capFor(c, people(c)); }
    static int capFor(Context c, boolean people) { return p(c).getInt(people ? "autoCapP" : "autoCap", people ? NO_CAP : 100); }
    /** «بدون حد» */
    static final int NO_CAP = 100000;

    static int sentToday(Context c) { return sentTodayFor(c, people(c)); }
    static int sentTodayFor(Context c, boolean people) {
        String k = people ? "P" : "";
        String d = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        return d.equals(p(c).getString("autoDay" + k, "")) ? p(c).getInt("autoCount" + k, 0) : 0;
    }

    private static void addToday(Context c, int n) {
        String k = sfx(c);
        String d = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        int cur = d.equals(p(c).getString("autoDay" + k, "")) ? p(c).getInt("autoCount" + k, 0) : 0;
        p(c).edit().putString("autoDay" + k, d).putInt("autoCount" + k, cur + n).apply();
    }

    /** Rest between rounds: a few seconds for groups; between people what the owner chose, a little different each time. */
    static long gap(Context c) { return people(c) ? (curGap > 0 ? curGap : gapP(c) * 1000L) : 12_000; }

    /** The owner's seconds between one person's message and the next (default 30). */
    static int gapP(Context c) { return p(c).getInt("gapP", 30); }

    /** this round's wait: the chosen seconds, 70–130 % of it, so it never looks like a machine */
    private static long curGap;
    private static void newGap(Context c) { curGap = (long) (gapP(c) * 1000L * (0.7 + Math.random() * 0.6)); }

    /** «لا ترسل له»: numbers (and names) the owner never sends offers to. */
    static java.util.HashSet<String> blocked(Context c) {
        java.util.HashSet<String> out = new java.util.HashSet<>();
        for (String l : p(c).getString("blocked", "").split("\n")) {
            String t = l.trim();
            if (t.isEmpty()) continue;
            String digits = t.replaceAll("[^0-9٠-٩+]", "");
            out.add(digits.length() >= 9 ? Num.canon(digits) : t);
        }
        return out;
    }

    static boolean isBlocked(Context c, Data.Person pp) {
        java.util.HashSet<String> b = blocked(c);
        return b.contains(pp.num) || (!pp.name.isEmpty() && b.contains(pp.name));
    }

    /** Adds a number or a name to «لا ترسل له»; false when it was there already. */
    static boolean block(Context c, String who) {
        String t = who.trim();
        if (t.isEmpty()) return false;
        String digits = t.replaceAll("[^0-9٠-٩+]", "");
        String k = digits.length() >= 9 ? Num.canon(digits) : t;
        if (blocked(c).contains(k)) return false;
        String cur = p(c).getString("blocked", "").trim();
        p(c).edit().putString("blocked", cur.isEmpty() ? k : cur + "\n" + k).apply();
        return true;
    }

    /** Keys of everyone to reach: group names, or "p:" + number for people. */
    static ArrayList<String> targets(Context c) {
        ArrayList<String> out = new ArrayList<>();
        if (people(c)) {
            java.util.Set<String> only = chosen(c);
            for (Data.Person pp : Data.persons(c))
                if ((only.isEmpty() || !java.util.Collections.disjoint(only, pp.tags)) && !isBlocked(c, pp)) out.add("p:" + pp.num);
        } else out.addAll(Data.groups(c));
        return out;
    }

    /** People groups this offer goes to now (empty = everyone). */
    static java.util.LinkedHashSet<String> chosen(Context c) {
        java.util.LinkedHashSet<String> s = new java.util.LinkedHashSet<>();
        for (String g : p(c).getString("pubPGroups", "").split("\n")) if (!g.trim().isEmpty()) s.add(g.trim());
        return s;
    }

    static void choose(Context c, java.util.Collection<String> groups) {
        p(c).edit().putString("pubPGroups", groups == null ? "" : String.join("\n", groups)).apply();
    }

    /** "كلمنتان + بنقا" or "الكل". */
    static String chosenLabel(Context c) {
        java.util.Set<String> s = chosen(c);
        return s.isEmpty() ? "الكل" : String.join(" + ", s);
    }

    static String nameOf(Context c, String key) {
        if (!key.startsWith("p:")) return key;
        String num = key.substring(2);
        for (String[] pp : Data.people(c)) if (pp[0].equals(num)) return pp[1].isEmpty() ? "+" + num : pp[1];
        return "+" + num;
    }

    private static SharedPreferences p(Context c) { return Data.prefs(c); }

    static ArrayList<String> names(Context c, java.util.List<String> keys) {
        ArrayList<String> out = new ArrayList<>();
        for (String k : keys) out.add(nameOf(c, k));
        return out;
    }

    static String postId(Context c) { return p(c).getString("pubPost", ""); }
    static int mode(Context c) { return p(c).getInt("pubMode", 5); }

    static Data.Entry post(Context c) {
        String id = postId(c);
        return id.isEmpty() ? null : Data.find(c, Data.POSTS, id);
    }

    static ArrayList<String> remaining(Context c, Data.Entry e) {
        ArrayList<String> out = new ArrayList<>();
        if (e == null) return out;
        for (String g : targets(c)) if (!e.doneGroups.contains(g)) out.add(g);
        return out;
    }

    static boolean active(Context c) {
        Data.Entry e = post(c);
        return e != null && !remaining(c, e).isEmpty();
    }

    static void start(Context c, String id, int mode, boolean auto, boolean people) {
        p(c).edit().putString("pubPost", id).putInt("pubMode", people ? 1 : mode).putBoolean("pubAuto", auto)
                .putString("pubTarget", people ? "people" : "groups").apply();
        lastNext = 0;
        readyFor = "";
    }

    /** How long until the next round may start. */
    static long waitMs(Context c) { return Math.max(0, gap(c) - (System.currentTimeMillis() - lastNext)); }

    /** Done (everyone got it) or deleted: forget the publish order quietly, so it never comes back on its own. */
    static void finish(Context c) {
        p(c).edit().remove("pubPost").putBoolean("pubAuto", false).apply();
        batch.clear();
        round.clear();
        misses.clear();
        readyFor = "";
        ShopBubble.fwdStop();
        selecting = false;
        sending = false;
    }

    static void stop(Context c) {
        if (!postId(c).isEmpty()) Journal.w(c, "⏹ وقف النشر");
        p(c).edit().remove("pubPost").putBoolean("pubAuto", false).apply();
        batch.clear();
        round.clear();
        misses.clear();
        readyFor = "";
        ShopBubble.fwdStop();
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
        if (selecting || sending || System.currentTimeMillis() - lastNext < gap(c)) return new ArrayList<>();
        if (ShopBubble.fwdBusy()) return new ArrayList<>();
        if (!License.usable(c)) { stop(c); throw new License.Limit(License.over(c)); }
        int trialLeft = License.sendsLeft(c, e.id, people(c));
        if (trialLeft <= 0) {
            stop(c);
            Journal.w(c, "🎁 وصل حد التجربة لهذا العرض");
            throw new License.Limit(License.trialStop(people(c)
                    ? "النشر لـ" + License.TRIAL_PEOPLE + " أشخاص بس لكل إعلان"
                    : "النشر لـ" + License.TRIAL_GROUPS + " جروبات بس لكل إعلان"));
        }
        if (forward(c) && !e.id.equals(readyFor)) {
            // Step 1: the offer goes to your own number first; the bubble waits for ✓, then the forwarding rounds start.
            Journal.w(c, "━━ «" + e.title + "» 📩 أرسله لرقمك أول (+" + myNum(c) + ")");
            batch.clear();
            round.clear();
            c.startActivity(Data.share(c, java.util.Collections.singletonList(e), myNum(c) + "@s.whatsapp.net"));
            ShopBubble.fwdSelf(rows(c, e));
            ArrayList<String> self = new ArrayList<>();
            self.add("📩 رقمك");
            return self;
        }
        int n = Math.min(Math.min(mode(c), rest.size()), trialLeft);
        if (auto(c)) {
            int left = cap(c) - sentToday(c);
            if (left <= 0) { stop(c); Journal.w(c, "⏹ وصلت حد اليوم"); throw new IllegalStateException("وصلت حد اليوم (" + cap(c) + " جروب)"); }
            n = Math.min(n, left);
            addToday(c, n);
        }
        lastNext = System.currentTimeMillis();
        newGap(c);
        ArrayList<String> now = new ArrayList<>(rest.subList(0, n));
        License.addSends(c, e.id, people(c), n);
        e.doneGroups.addAll(now);
        Stats.add(c, people(c) ? Stats.PEOPLE : Stats.GROUPS, now.size());
        e.published++;
        e.lastPublished = System.currentTimeMillis();
        Data.put(c, Data.POSTS, e);
        Journal.w(c, "━━ «" + e.title + "» " + (auto(c) ? "🤖 تلقائي" : "يدوي") + " — "
                + (people(c) ? "أفراد (" + chosenLabel(c) + ")" : "جروبات") + " — الحين: " + String.join("، ", names(c, now))
                + " — باقي بعدها " + (rest.size() - n));
        if (people(c)) {
            // Straight into that person's chat, with a greeting by name.
            String key = now.get(0), num = key.substring(2), name = nameOf(c, key);
            Journal.w(c, "👤 أفتح محادثة +" + num);
            String hi = name.startsWith("+") ? "" : "هلا " + name + " 👋";
            batch.clear();
            selecting = false;
            c.startActivity(Data.share(c, java.util.Collections.singletonList(e), num + "@s.whatsapp.net", hi));
            if (auto(c)) ShopBubble.sendSoon();
            ArrayList<String> shown = new ArrayList<>();
            shown.add(name);
            return shown;
        }
        batch.clear();
        batch.addAll(now);
        round.clear();
        round.addAll(now);
        if (forward(c)) {
            // Step 2: open your own chat, select the offer, ↪️ forward, and the bubble ticks these groups.
            selecting = false;
            Journal.w(c, "↪️ أحوّل من محادثتك");
            ShopBubble.fwdRound(rows(c, e));
            return now;
        }
        selecting = ShopBubble.on();
        if (!selecting) Journal.w(c, "⚠️ الفقاعة مو شغالة — اختار الجروبات بنفسك");
        deadline = System.currentTimeMillis() + 40_000;
        java.util.List<Data.Entry> one = java.util.Collections.singletonList(e);
        c.startActivity(Data.share(c, one, null));
        return now;
    }
}
