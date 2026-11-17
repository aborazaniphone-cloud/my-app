package com.aborazan.radar;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Reads the notifications of WhatsApp, Telegram and Facebook as they arrive, keeps the ones that
 * look like oud offers, and (if asked) clears the rest so the phone stays quiet.
 */
public class RadarService extends NotificationListenerService {

    static final HashSet<String> APPS = new HashSet<>(Arrays.asList(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.messenger.web",
            "org.telegram.plus", "com.facebook.katana", "com.facebook.lite", "com.facebook.orca"));

    static final String CH_OFFERS = "offers", CH_SUMMARY = "summary";

    /** Tapping the original notification opened the exact chat; we keep that link for "open chat". */
    static final HashMap<Long, PendingIntent> chatLinks = new HashMap<>();
    static volatile boolean connected;

    private final LinkedHashSet<String> seen = new LinkedHashSet<>();

    @Override
    public void onListenerConnected() {
        connected = true;
        channels(this);
        scheduleSummary(this);
    }

    @Override
    public void onListenerDisconnected() { connected = false; }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (pkg.equals(getPackageName())) return;
        Notification n = sbn.getNotification();
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        boolean ongoing = (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0;
        boolean watched = APPS.contains(pkg);
        if (!summary) Store.count(this, "seen");
        if (watched && !summary && !ongoing) {
            try { read(pkg, n); } catch (Exception ignored) {}
        }
        boolean clean = watched ? Store.prefs(this).getBoolean("clean", true) : Store.prefs(this).getBoolean("cleanAll", true);
        if (clean && sbn.isClearable() && !ongoing && !keep(pkg, n)) {
            try {
                cancelNotification(sbn.getKey());
                if (!summary) Store.count(this, "cleared");
            } catch (Exception ignored) {}
        }
    }

    /** Never cleared: calls, alarms, timers, navigation, the phone's own system messages. */
    private static boolean keep(String pkg, Notification n) {
        String c = n.category == null ? "" : n.category;
        if (c.equals(Notification.CATEGORY_CALL) || c.equals(Notification.CATEGORY_MISSED_CALL)
                || c.equals(Notification.CATEGORY_ALARM) || c.equals(Notification.CATEGORY_STOPWATCH)
                || c.equals(Notification.CATEGORY_NAVIGATION) || c.equals(Notification.CATEGORY_TRANSPORT)
                || c.equals(Notification.CATEGORY_PROGRESS) || c.equals(Notification.CATEGORY_SYSTEM)) return true;
        if (n.fullScreenIntent != null) return true;
        String p = pkg.toLowerCase();
        return p.equals("android") || p.equals("com.android.systemui") || p.contains("dialer") || p.contains("telecom")
                || p.equals("com.android.phone") || p.contains("clock") || p.contains("incallui");
    }

    private static String s(CharSequence c) { return c == null ? "" : c.toString().trim(); }

    private void read(String pkg, Notification n) {
        Bundle ex = n.extras;
        String conv = s(ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        String title = s(ex.getCharSequence(Notification.EXTRA_TITLE));
        conv = conv.replaceAll("\\s*\\(\\d+[^)]*\\)\\s*$", "").replaceAll("\\s*[:：]\\s*\\d+.*$", "");

        // (sender, text) pairs
        ArrayList<String[]> msgs = new ArrayList<>();
        Parcelable[] arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (arr != null && arr.length > 0) {
            for (Parcelable p : arr) {
                if (!(p instanceof Bundle)) continue;
                Bundle b = (Bundle) p;
                String text = s(b.getCharSequence("text"));
                String sender = s(b.getCharSequence("sender"));
                if (sender.isEmpty()) {
                    Object per = b.get("sender_person");
                    if (per instanceof Person) sender = s(((Person) per).getName());
                }
                msgs.add(new String[]{sender, text});
            }
        } else {
            CharSequence[] lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null && lines.length > 0) for (CharSequence l : lines) msgs.add(new String[]{"", s(l)});
            else {
                String text = s(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
                if (text.isEmpty()) text = s(ex.getCharSequence(Notification.EXTRA_TEXT));
                msgs.add(new String[]{"", text});
            }
        }

        // Group name and sender when the app only gives a title like "Group: Sender" or "Sender @ Group".
        String group = conv, titleSender = "";
        if (group.isEmpty()) {
            if (title.contains(" @ ")) {
                titleSender = title.substring(0, title.indexOf(" @ ")).trim();
                group = title.substring(title.indexOf(" @ ") + 3).trim();
            } else if (title.contains(": ")) {
                group = title.substring(0, title.indexOf(": ")).trim();
                titleSender = title.substring(title.indexOf(": ") + 2).trim();
            } else {
                group = title;
                titleSender = title;
            }
        }
        if (group.isEmpty()) return;

        HashSet<String> groups = Store.set(this, "groups");
        if (!groups.contains(group)) { groups.add(group); Store.putSet(this, "groups", groups); }
        if (Store.set(this, "ignored").contains(group)) return;

        for (String[] m : msgs) {
            String sender = m[0].isEmpty() ? titleSender : m[0];
            String text = m[1];
            // Inbox-style lines carry the sender inside: "Sender: text"
            if (m[0].isEmpty() && text.contains(": ") && text.indexOf(": ") < 40) {
                sender = text.substring(0, text.indexOf(": ")).trim();
                text = text.substring(text.indexOf(": ") + 2).trim();
            }
            if (text.isEmpty()) continue;
            String key = pkg + "|" + group + "|" + sender + "|" + text.hashCode();
            if (!seen.add(key)) continue;
            if (seen.size() > 3000) { Iterator<String> it = seen.iterator(); it.next(); it.remove(); }

            Store.Hit hit = Store.match(this, text);
            if (hit == null) continue;
            Store.Offer o = new Store.Offer();
            o.id = System.currentTimeMillis() * 10 + (key.hashCode() & 7);
            o.time = System.currentTimeMillis();
            o.app = pkg;
            o.group = group;
            o.sender = sender.replaceFirst("^~\\s*", "");
            o.number = Store.findNumber(sender, text);
            o.text = text;
            o.hits = String.join("، ", hit.words);
            o.type = hit.type;
            if (isRepeat(o)) continue;
            Store.add(this, o);
            Store.count(this, "caught");
            if (n.contentIntent != null) chatLinks.put(o.id, n.contentIntent);
            alert(o);
        }
    }

    /** The same text from the same group within a day counts once (people re-post offers a lot). */
    private boolean isRepeat(Store.Offer o) {
        long from = System.currentTimeMillis() - 24L * 3600 * 1000;
        for (Store.Offer x : Store.load(this)) {
            if (x.time < from) break;
            if (x.group.equals(o.group) && x.text.equals(o.text)) return true;
        }
        return false;
    }

    private void alert(Store.Offer o) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String who = o.sender.isEmpty() ? "" : o.sender + ": ";
        Notification note = new Notification.Builder(this, CH_OFFERS)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFC9A24A)
                .setContentTitle((Store.BUY.equals(o.type) ? "🛒 طلب شراء في " : "🏷️ عرض بيع في ") + o.group)
                .setContentText(who + o.text)
                .setStyle(new Notification.BigTextStyle().bigText(who + o.text + "\n\nالكلمات: " + o.hits))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setGroup("offers")
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat), "↩️ رد عليه",
                        PendingIntent.getActivity(this, (int) (o.id % 100000) + 10,
                                new Intent(this, ReplyActivity.class).putExtra("id", o.id)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION),
                                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build())
                .build();
        try { nm.notify((int) (o.id % Integer.MAX_VALUE), note); } catch (Exception ignored) {}
    }

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel a = new NotificationChannel(CH_OFFERS, "طلبات وعروض العود", NotificationManager.IMPORTANCE_HIGH);
        a.setDescription("تنبيه لما الرادار يلقى أحد يبي يشتري أو يعرض عود");
        a.enableVibration(true);
        nm.createNotificationChannel(a);
        NotificationChannel b = new NotificationChannel(CH_SUMMARY, "ملخص اليوم", NotificationManager.IMPORTANCE_DEFAULT);
        nm.createNotificationChannel(b);
    }

    /** A short summary every evening at 9. */
    static void scheduleSummary(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        Intent i = new Intent(c, SummaryReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 2, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 21); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0);
        if (k.getTimeInMillis() < System.currentTimeMillis()) k.add(Calendar.DAY_OF_MONTH, 1);
        am.setInexactRepeating(AlarmManager.RTC, k.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
    }
}
