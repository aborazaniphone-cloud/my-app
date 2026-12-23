package com.aborazan.asmaai;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;
import android.provider.MediaStore;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Reads the phone book, finds duplicates, merges / deletes, writes backups. */
final class ContactStore {
    private ContactStore() {}

    static final class Person {
        long id;
        String lookup;
        String name = "";
        String norm = "";
        final ArrayList<String> raw = new ArrayList<>();
        final ArrayList<String> nums = new ArrayList<>(); // unique canonical numbers
        int innerDups;
        final ArrayList<String> emails = new ArrayList<>();
        final HashMap<Long, String> rawAcc = new HashMap<>(); // raw contact id -> account label
        final HashMap<String, HashSet<String>> where = new HashMap<>(); // number/email -> accounts holding it
        final ArrayList<String> accounts = new ArrayList<>(); // where this contact's copies live

        String accountsText() {
            return accounts.isEmpty() ? "📁 ؟" : "📁 " + String.join("  •  ", accounts);
        }

        /** True when every copy belongs to an app (WhatsApp, Telegram…) — no real phone/Google entry. */
        boolean appOnly() {
            if (accounts.isEmpty()) return false;
            for (String a : accounts) if (!isAppLabel(a)) return false;
            return true;
        }

        /** Name + numbers, used to notice a deleted contact that came back. */
        String sig() {
            ArrayList<String> n = new ArrayList<>(nums);
            Collections.sort(n);
            return norm + "|" + String.join(",", n);
        }

        boolean noName() {
            for (int i = 0; i < name.length(); i++) if (Character.isLetter(name.charAt(i))) return false;
            return true;
        }

        String shownName() { return name.trim().isEmpty() ? "(بدون اسم)" : name; }

        String numbersText() {
            if (nums.isEmpty()) return "بدون رقم";
            StringBuilder sb = new StringBuilder();
            for (String n : nums) {
                if (sb.length() > 0) sb.append("  ،  ");
                String f = Num.flag(n);
                sb.append('\u200E').append(Num.pretty(n));
                if (!f.isEmpty() && !n.startsWith("966")) sb.append(' ').append(f);
            }
            return sb.toString();
        }
    }

    static final class Group {
        String title;
        final ArrayList<Person> people = new ArrayList<>();
        int chosen;
        String key;
    }

    static final class Stats {
        int persons, numbers, nameGroups, nameExtra, numberGroups, numbersShared, innerDups, noNumber, noName, countries;
    }

    // ---------------------------------------------------------------- reading

    static ArrayList<Person> load(ContentResolver cr) {
        LinkedHashMap<Long, Person> map = new LinkedHashMap<>();
        Cursor c = cr.query(Contacts.CONTENT_URI,
                new String[]{Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY},
                null, null, null);
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    Person p = new Person();
                    p.id = c.getLong(0);
                    p.lookup = c.getString(1);
                    String n = c.getString(2);
                    p.name = n == null ? "" : n.trim();
                    map.put(p.id, p);
                }
            } finally { c.close(); }
        }
        HashMap<Long, String> rawLabel = new HashMap<>();
        Cursor rc = cr.query(RawContacts.CONTENT_URI,
                new String[]{RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts._ID},
                RawContacts.DELETED + "=0", null, null);
        if (rc != null) {
            try {
                while (rc.moveToNext()) {
                    Person p = map.get(rc.getLong(0));
                    if (p == null) continue;
                    String a = accountLabel(rc.getString(1), rc.getString(2));
                    rawLabel.put(rc.getLong(3), a);
                    p.rawAcc.put(rc.getLong(3), a);
                    if (!p.accounts.contains(a)) p.accounts.add(a);
                }
            } finally { rc.close(); }
        }
        Cursor ph = cr.query(Phone.CONTENT_URI, new String[]{Phone.CONTACT_ID, Phone.NUMBER, Phone.RAW_CONTACT_ID},
                null, null, null);
        HashSet<String> seenInRaw = new HashSet<>();
        if (ph != null) {
            try {
                while (ph.moveToNext()) {
                    Person p = map.get(ph.getLong(0));
                    String n = ph.getString(1);
                    if (p == null || n == null || n.trim().isEmpty()) continue;
                    p.raw.add(n);
                    String cn = Num.canon(n);
                    if (cn.isEmpty()) continue;
                    // A real duplicate is the same number twice inside ONE account copy.
                    // The same number in the Google copy and the WhatsApp copy is normal, not a duplicate.
                    if (!seenInRaw.add(ph.getLong(2) + "|" + cn)) p.innerDups++;
                    if (!p.nums.contains(cn)) p.nums.add(cn);
                    String lab = rawLabel.get(ph.getLong(2));
                    if (lab != null) p.where.computeIfAbsent(cn, k -> new HashSet<>()).add(lab);
                }
            } finally { ph.close(); }
        }
        Cursor em = cr.query(android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                new String[]{android.provider.ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                        android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS,
                android.provider.ContactsContract.CommonDataKinds.Email.RAW_CONTACT_ID}, null, null, null);
        if (em != null) {
            try {
                while (em.moveToNext()) {
                    Person p = map.get(em.getLong(0));
                    String e = em.getString(1);
                    if (p == null || e == null || e.trim().isEmpty()) continue;
                    String k = e.trim().toLowerCase(Locale.ROOT);
                    if (!p.emails.contains(k)) p.emails.add(k);
                    String lab = rawLabel.get(em.getLong(2));
                    if (lab != null) p.where.computeIfAbsent(k, x -> new HashSet<>()).add(lab);
                }
            } finally { em.close(); }
        }
        ArrayList<Person> list = new ArrayList<>(map.values());
        for (Person p : list) p.norm = Text.norm(p.name);
        sortByName(list);
        return list;
    }

    static final String WA = "واتساب", WAB = "واتساب أعمال", TG = "تيليقرام", MEET = "Meet";

    /** Short readable name for an account: Google → part before @, apps → their name. */
    static String accountLabel(String type, String name) {
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        if (t.isEmpty()) return "الجوال";
        if (t.equals("com.whatsapp.w4b")) return WAB;
        if (t.startsWith("com.whatsapp")) return WA;
        if (t.contains("telegram")) return TG;
        if (t.contains("meet") || t.contains("tachyon") || t.contains("duo")) return MEET;
        if (t.contains("sim")) return "SIM";
        if (t.equals("com.google") && name != null) {
            int at = name.indexOf('@');
            return at > 0 ? name.substring(0, at) : name;
        }
        if (t.contains("phone") || t.contains("local") || t.contains("device")) return "الجوال";
        if (t.contains("viber")) return "Viber";
        if (t.contains("signal")) return "Signal";
        if (t.contains("imo")) return "imo";
        if (t.contains("botim")) return "Botim";
        if (name != null && !name.isEmpty()) return name;
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    static boolean isAppLabel(String a) {
        return a.equals(WA) || a.equals(WAB) || a.equals(TG) || a.equals(MEET) || a.equals("Viber")
                || a.equals("Signal") || a.equals("imo") || a.equals("Botim");
    }

    static void sortByName(List<Person> list) {
        Collator col = Collator.getInstance(new Locale("ar"));
        Collections.sort(list, (a, b) -> {
            if (a.noName() != b.noName()) return a.noName() ? 1 : -1;
            return col.compare(a.name, b.name);
        });
    }

    // ---------------------------------------------------------------- analysis

    /** Contacts that share at least one number, chained together (A~B, B~C → one group). */
    static ArrayList<Group> byNumber(List<Person> all, HashSet<String> ignored) {
        HashMap<String, ArrayList<Integer>> owners = new HashMap<>();
        for (int i = 0; i < all.size(); i++)
            for (String n : all.get(i).nums) {
                if (n.length() < 6 || all.get(i).appOnly()) continue;
                owners.computeIfAbsent(n, k -> new ArrayList<>()).add(i);
            }
        int[] parent = new int[all.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        HashMap<Integer, ArrayList<String>> shared = new HashMap<>();
        for (java.util.Map.Entry<String, ArrayList<Integer>> e : owners.entrySet()) {
            ArrayList<Integer> o = e.getValue();
            if (o.size() < 2) continue;
            for (int k = 1; k < o.size(); k++) union(parent, o.get(0), o.get(k));
        }
        for (java.util.Map.Entry<String, ArrayList<Integer>> e : owners.entrySet()) {
            if (e.getValue().size() < 2) continue;
            shared.computeIfAbsent(find(parent, e.getValue().get(0)), k -> new ArrayList<>()).add(e.getKey());
        }
        LinkedHashMap<Integer, Group> groups = new LinkedHashMap<>();
        for (int i = 0; i < all.size(); i++) {
            int r = find(parent, i);
            if (!shared.containsKey(r)) continue;
            Group g = groups.get(r);
            if (g == null) { g = new Group(); groups.put(r, g); }
            g.people.add(all.get(i));
        }
        ArrayList<Group> out = new ArrayList<>();
        for (java.util.Map.Entry<Integer, Group> e : groups.entrySet()) {
            Group g = e.getValue();
            ArrayList<String> nums = shared.get(e.getKey());
            Collections.sort(nums);
            g.key = "n:" + String.join(",", nums);
            if (ignored.contains(g.key)) continue;
            StringBuilder t = new StringBuilder("📞 ");
            for (int k = 0; k < nums.size() && k < 3; k++) {
                if (k > 0) t.append("  ،  ");
                t.append('\u200E').append(Num.pretty(nums.get(k)));
            }
            if (nums.size() > 3) t.append(" …");
            t.append("\nمسجّل باسم ").append(g.people.size()).append(" أشخاص");
            g.title = t.toString();
            g.chosen = bestIndex(g.people);
            out.add(g);
        }
        Collections.sort(out, (a, b) -> b.people.size() - a.people.size());
        return out;
    }

    /** Same name (after removing diacritics, hamza forms, ة/ه, spaces…). */
    static ArrayList<Group> byName(List<Person> all, HashSet<String> ignored) {
        LinkedHashMap<String, Group> m = new LinkedHashMap<>();
        for (Person p : all) {
            if (p.norm.isEmpty() || p.noName() || p.appOnly()) continue;
            Group g = m.get(p.norm);
            if (g == null) { g = new Group(); g.key = "a:" + p.norm; m.put(p.norm, g); }
            g.people.add(p);
        }
        ArrayList<Group> out = new ArrayList<>();
        for (Group g : m.values()) {
            if (g.people.size() < 2 || ignored.contains(g.key)) continue;
            g.title = "👤 " + g.people.get(0).name + "\nمكرر " + g.people.size() + " مرات";
            g.chosen = bestIndex(g.people);
            out.add(g);
        }
        Collections.sort(out, (a, b) -> b.people.size() - a.people.size());
        return out;
    }

    /**
     * Names alike at the start or the end: the same first two words ("محمد العتيبي", "محمد العتيبي شغل") or the same
     * last two ("أبو فهد العنزي", "فهد العنزي"). Numbers don't count, so names built from a group's name and a counter
     * ("تاجر 1", "تاجر 2") come together even when that name is a single word. Not proof of one person, so nothing is suggested: the person picks.
     * Groups where every name is the same are left to byName.
     */
    static ArrayList<Group> byAffix(List<Person> all, HashSet<String> ignored) {
        LinkedHashMap<String, Group> m = new LinkedHashMap<>();
        for (Person p : all) {
            if (p.norm.isEmpty() || p.noName() || p.appOnly()) continue;
            String bare = noDigits(p.norm);
            if (bare.isEmpty()) continue;
            String[] w = bare.split(" ");
            String[] keys;
            if (w.length >= 2) keys = new String[]{"p:" + w[0] + " " + w[1], "q:" + w[w.length - 2] + " " + w[w.length - 1]};
            else if (!bare.equals(p.norm)) keys = new String[]{"p:" + w[0]}; // one word and a counter
            else continue;
            for (String k : keys) {
                Group g = m.get(k);
                if (g == null) { g = new Group(); g.key = k; m.put(k, g); }
                g.people.add(p);
            }
        }
        ArrayList<Group> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Group g : m.values()) {
            if (g.people.size() < 2 || ignored.contains(g.key)) continue;
            HashSet<String> norms = new HashSet<>();
            ArrayList<Long> ids = new ArrayList<>();
            for (Person p : g.people) { norms.add(p.norm); ids.add(p.id); }
            if (norms.size() < 2) continue; // all the same name: that is "نفس الاسم"
            Collections.sort(ids);
            if (!seen.add(ids.toString())) continue; // the same people under another key
            boolean start = g.key.startsWith("p:");
            ArrayList<String> words = Text.words(noDigits(g.people.get(0).name));
            String shown = words.size() >= 2
                    ? (start ? words.get(0) + " " + words.get(1) : words.get(words.size() - 2) + " " + words.get(words.size() - 1))
                    : g.key.substring(2);
            g.title = (start ? "🔤 يبدأ بـ «" : "🔤 ينتهي بـ «") + shown + "»\n" + g.people.size() + " أسماء";
            g.chosen = -1;
            out.add(g);
        }
        Collections.sort(out, (a, b) -> b.people.size() - a.people.size());
        return out;
    }

    static String noDigits(String s) { return s.replaceAll("\\p{N}+", " ").replaceAll("\\s+", " ").trim(); }

    /** Suggested original: most numbers, then the longest (most complete) name. */
    static int bestIndex(List<Person> ps) {
        int best = 0;
        for (int i = 1; i < ps.size(); i++) {
            Person a = ps.get(i), b = ps.get(best);
            if (a.noName() != b.noName()) { if (!a.noName()) best = i; continue; }
            if (a.nums.size() > b.nums.size()
                    || (a.nums.size() == b.nums.size() && a.name.length() > b.name.length())) best = i;
        }
        return best;
    }

    static Stats stats(List<Person> all) {
        Stats s = new Stats();
        s.persons = all.size();
        HashMap<String, Integer> numOwners = new HashMap<>();
        HashMap<String, Integer> names = new HashMap<>();
        HashSet<String> countries = new HashSet<>();
        for (Person p : all) {
            s.numbers += p.nums.size();
            s.innerDups += p.innerDups;
            if (p.nums.isEmpty()) s.noNumber++;
            if (p.noName()) s.noName++;
            else if (!p.norm.isEmpty()) names.merge(p.norm, 1, Integer::sum);
            for (String n : p.nums) {
                if (n.length() >= 6) numOwners.merge(n, 1, Integer::sum);
                Num.Country c = Num.country(n);
                if (c != null) countries.add(c.code);
            }
        }
        for (int v : names.values()) if (v > 1) { s.nameGroups++; s.nameExtra += v - 1; }
        for (int v : numOwners.values()) if (v > 1) s.numbersShared++;
        s.numberGroups = byNumber(all, new HashSet<>()).size();
        s.countries = countries.size();
        return s;
    }

    // ---------------------------------------------------------------- changes

    static Uri uriOf(Person p) {
        if (p.lookup != null) return Contacts.getLookupUri(p.id, p.lookup);
        return ContentUris.withAppendedId(Contacts.CONTENT_URI, p.id);
    }

    /** When set, changes touch only this account's copy; other accounts' copies are left untouched. */
    static String only = "";

    /** Deletes the contact with every copy joined to it, whatever account is being viewed. */
    static void deleteEverywhere(ContentResolver cr, Person p) { cr.delete(uriOf(p), null, null); }

    static void delete(ContentResolver cr, Person p) {
        if (only.isEmpty()) { cr.delete(uriOf(p), null, null); return; }
        for (java.util.Map.Entry<Long, String> e : p.rawAcc.entrySet())
            if (e.getValue().equals(only))
                cr.delete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, e.getKey()), null, null);
    }

    /** Keeps people[keep]; copies any numbers it lacks from the others (if merge), then deletes the others. */
    static int resolve(ContentResolver cr, Group g, int keep, boolean merge) {
        Person k = g.people.get(keep);
        if (merge) {
            long rawId = rawIdOf(cr, k);
            HashSet<String> have = new HashSet<>(k.nums);
            for (int i = 0; i < g.people.size(); i++) {
                if (i == keep) continue;
                for (String r : g.people.get(i).raw) {
                    String cn = Num.canon(r);
                    if (cn.isEmpty() || have.contains(cn) || rawId < 0) continue;
                    ContentValues v = new ContentValues();
                    v.put(Data.RAW_CONTACT_ID, rawId);
                    v.put(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE);
                    v.put(Phone.NUMBER, r);
                    v.put(Phone.TYPE, Phone.TYPE_MOBILE);
                    cr.insert(Data.CONTENT_URI, v);
                    have.add(cn);
                }
            }
        }
        int deleted = 0;
        for (int i = 0; i < g.people.size(); i++) {
            if (i == keep) continue;
            delete(cr, g.people.get(i));
            deleted++;
        }
        return deleted;
    }

    private static long rawIdOf(ContentResolver cr, Person p) {
        if (!only.isEmpty())
            for (java.util.Map.Entry<Long, String> e : p.rawAcc.entrySet())
                if (e.getValue().equals(only)) return e.getKey();
        long contactId = p.id;
        Cursor c = cr.query(RawContacts.CONTENT_URI, new String[]{RawContacts._ID},
                RawContacts.CONTACT_ID + "=? AND " + RawContacts.DELETED + "=0",
                new String[]{String.valueOf(contactId)}, null);
        if (c == null) return -1;
        try { return c.moveToFirst() ? c.getLong(0) : -1; } finally { c.close(); }
    }

    // ---------------------------------------------------------------- accounts & labels (groups)

    /** Real accounts on the phone (Google, phone storage…): label -> {type, name}. Most contacts first. */
    static LinkedHashMap<String, String[]> accountList(ContentResolver cr) {
        HashMap<String, String[]> acc = new HashMap<>();
        HashMap<String, Integer> count = new HashMap<>();
        Cursor c = cr.query(RawContacts.CONTENT_URI, new String[]{RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME},
                RawContacts.DELETED + "=0", null, null);
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    String l = accountLabel(c.getString(0), c.getString(1));
                    if (isAppLabel(l) || l.equals("SIM")) continue;
                    acc.putIfAbsent(l, new String[]{c.getString(0), c.getString(1)});
                    count.merge(l, 1, Integer::sum);
                }
            } finally { c.close(); }
        }
        ArrayList<String> keys = new ArrayList<>(acc.keySet());
        Collections.sort(keys, (a, b) -> count.get(b) - count.get(a));
        LinkedHashMap<String, String[]> out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, acc.get(k));
        return out;
    }

    /** Every canonical number already on the phone. */
    static HashSet<String> allNumbers(ContentResolver cr) {
        HashSet<String> s = new HashSet<>();
        Cursor c = cr.query(Phone.CONTENT_URI, new String[]{Phone.NUMBER}, null, null, null);
        if (c != null) {
            try { while (c.moveToNext()) { String cn = Num.canon(c.getString(0)); if (!cn.isEmpty()) s.add(cn); } }
            finally { c.close(); }
        }
        return s;
    }

    private static long groupId(ContentResolver cr, String title, String type, String name) {
        String sel = android.provider.ContactsContract.Groups.TITLE + "=? AND "
                + android.provider.ContactsContract.Groups.DELETED + "=0 AND "
                + (type == null ? android.provider.ContactsContract.Groups.ACCOUNT_TYPE + " IS NULL"
                                : android.provider.ContactsContract.Groups.ACCOUNT_TYPE + "=? AND "
                                  + android.provider.ContactsContract.Groups.ACCOUNT_NAME + "=?");
        String[] args = type == null ? new String[]{title} : new String[]{title, type, name};
        Cursor c = cr.query(android.provider.ContactsContract.Groups.CONTENT_URI,
                new String[]{android.provider.ContactsContract.Groups._ID}, sel, args, null);
        if (c != null) {
            try { if (c.moveToFirst()) return c.getLong(0); } finally { c.close(); }
        }
        ContentValues v = new ContentValues();
        v.put(android.provider.ContactsContract.Groups.TITLE, title);
        v.put(android.provider.ContactsContract.Groups.GROUP_VISIBLE, 1);
        v.put(android.provider.ContactsContract.Groups.ACCOUNT_TYPE, type);
        v.put(android.provider.ContactsContract.Groups.ACCOUNT_NAME, name);
        Uri u = cr.insert(android.provider.ContactsContract.Groups.CONTENT_URI, v);
        return u == null ? -1 : ContentUris.parseId(u);
    }

    /** Saves {displayName, number} pairs as new contacts in one account, all under one label. Returns how many. */
    static int saveAll(ContentResolver cr, List<String[]> people, String type, String name, String label) throws Exception {
        long gid = label == null || label.trim().isEmpty() ? -1 : groupId(cr, label.trim(), type, name);
        int saved = 0;
        ArrayList<android.content.ContentProviderOperation> ops = new ArrayList<>();
        for (String[] p : people) {
            int back = ops.size();
            ops.add(android.content.ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                    .withValue(RawContacts.ACCOUNT_TYPE, type).withValue(RawContacts.ACCOUNT_NAME, name).build());
            ops.add(android.content.ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, back)
                    .withValue(Data.MIMETYPE, android.provider.ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, p[0]).build());
            ops.add(android.content.ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, back)
                    .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                    .withValue(Phone.NUMBER, p[1]).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build());
            if (gid > 0)
                ops.add(android.content.ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValueBackReference(Data.RAW_CONTACT_ID, back)
                        .withValue(Data.MIMETYPE, android.provider.ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                        .withValue(android.provider.ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, gid).build());
            saved++;
            if (ops.size() > 300) { cr.applyBatch(android.provider.ContactsContract.AUTHORITY, ops); ops.clear(); }
        }
        if (!ops.isEmpty()) cr.applyBatch(android.provider.ContactsContract.AUTHORITY, ops);
        return saved;
    }

    static final class Label {
        long id; String title, account;
        final ArrayList<Long> members = new ArrayList<>(); // raw contact ids
    }

    /** The user's own labels (not the built-in "My contacts" etc.) with their members. */
    static ArrayList<Label> labels(ContentResolver cr) {
        LinkedHashMap<Long, Label> m = new LinkedHashMap<>();
        Cursor c = cr.query(android.provider.ContactsContract.Groups.CONTENT_URI,
                new String[]{android.provider.ContactsContract.Groups._ID, android.provider.ContactsContract.Groups.TITLE,
                        android.provider.ContactsContract.Groups.ACCOUNT_TYPE, android.provider.ContactsContract.Groups.ACCOUNT_NAME},
                android.provider.ContactsContract.Groups.DELETED + "=0 AND "
                        + android.provider.ContactsContract.Groups.SYSTEM_ID + " IS NULL", null,
                android.provider.ContactsContract.Groups.TITLE + " ASC");
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    Label l = new Label();
                    l.id = c.getLong(0);
                    l.title = c.getString(1) == null ? "(بدون اسم)" : c.getString(1);
                    l.account = accountLabel(c.getString(2), c.getString(3));
                    m.put(l.id, l);
                }
            } finally { c.close(); }
        }
        Cursor d = cr.query(Data.CONTENT_URI,
                new String[]{android.provider.ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, Data.RAW_CONTACT_ID},
                Data.MIMETYPE + "=?",
                new String[]{android.provider.ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE}, null);
        if (d != null) {
            try {
                while (d.moveToNext()) {
                    Label l = m.get(d.getLong(0));
                    if (l != null && !l.members.contains(d.getLong(1))) l.members.add(d.getLong(1));
                }
            } finally { d.close(); }
        }
        return new ArrayList<>(m.values());
    }

    /** Name + first phone number of each contact in the label, in label order. */
    static ArrayList<SendQueue.Person> labelMembers(ContentResolver cr, Label l) {
        HashMap<Long, String> names = new HashMap<>(), nums = new HashMap<>();
        for (int from = 0; from < l.members.size(); from += 400) {
            List<Long> part = l.members.subList(from, Math.min(l.members.size(), from + 400));
            StringBuilder in = new StringBuilder();
            for (long id : part) { if (in.length() > 0) in.append(','); in.append(id); }
            Cursor c = cr.query(Data.CONTENT_URI, new String[]{Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1},
                    Data.RAW_CONTACT_ID + " IN (" + in + ") AND " + Data.MIMETYPE + " IN (?,?)",
                    new String[]{Phone.CONTENT_ITEM_TYPE,
                            android.provider.ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE}, null);
            if (c == null) continue;
            try {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String v = c.getString(2);
                    if (v == null) continue;
                    if (Phone.CONTENT_ITEM_TYPE.equals(c.getString(1))) nums.putIfAbsent(id, v);
                    else names.putIfAbsent(id, v);
                }
            } finally { c.close(); }
        }
        ArrayList<SendQueue.Person> out = new ArrayList<>();
        for (long id : l.members) {
            String n = nums.get(id);
            if (n != null && !Num.canon(n).isEmpty()) out.add(new SendQueue.Person(id, names.getOrDefault(id, ""), n));
        }
        return out;
    }

    /** Deletes every contact in the label (only these copies), then the label itself. */
    static int deleteLabel(ContentResolver cr, Label l, boolean withMembers) {
        int n = 0;
        if (withMembers)
            for (long id : l.members) n += cr.delete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, id), null, null);
        cr.delete(ContentUris.withAppendedId(android.provider.ContactsContract.Groups.CONTENT_URI, l.id), null, null);
        return n;
    }

    /** Removes the same number saved twice inside one contact. Returns rows removed. */
    static int cleanInner(ContentResolver cr) {
        Cursor c = cr.query(Phone.CONTENT_URI, new String[]{Phone._ID, Phone.RAW_CONTACT_ID, Phone.NUMBER},
                null, null, Phone.RAW_CONTACT_ID + " ASC, " + Phone.IS_SUPER_PRIMARY + " DESC, " + Phone._ID + " ASC");
        if (c == null) return 0;
        ArrayList<Long> drop = new ArrayList<>();
        try {
            HashSet<String> seen = new HashSet<>();
            while (c.moveToNext()) {
                String cn = Num.canon(c.getString(2));
                if (cn.isEmpty()) continue;
                if (!seen.add(c.getLong(1) + "|" + cn)) drop.add(c.getLong(0));
            }
        } finally { c.close(); }
        for (long id : drop) cr.delete(ContentUris.withAppendedId(Data.CONTENT_URI, id), null, null);
        return drop.size();
    }

    /** Writes every name + number to Download/Asmaai/…vcf. Returns the shown path. */
    static String backup(Context ctx, List<Person> all) throws Exception {
        return writeVcf(ctx, all, "asmaai-backup-" + stamp() + ".vcf");
    }

    /** Google/phone accounts (not WhatsApp & co.) with how many contacts each holds. */
    static LinkedHashMap<String, Integer> realAccounts(List<Person> all) {
        HashMap<String, Integer> m = new HashMap<>();
        for (Person p : all)
            for (String a : p.accounts) if (!isAppLabel(a) && !a.equals("SIM")) m.merge(a, 1, Integer::sum);
        ArrayList<java.util.Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        Collections.sort(l, (x, y) -> y.getValue() - x.getValue());
        LinkedHashMap<String, Integer> out = new LinkedHashMap<>();
        for (java.util.Map.Entry<String, Integer> e : l) out.put(e.getKey(), e.getValue());
        return out;
    }

    /** Contacts that are NOT yet in the target account (and are not app-only ghosts). */
    static ArrayList<Person> missingFrom(List<Person> all, String target) {
        // Every number/email the target account already holds, in any contact.
        HashSet<String> inTarget = new HashSet<>();
        for (Person p : all)
            for (java.util.Map.Entry<String, HashSet<String>> e : p.where.entrySet())
                if (e.getValue().contains(target)) inTarget.add(e.getKey());
        ArrayList<Person> out = new ArrayList<>();
        for (Person p : all) {
            if (p.appOnly() || (p.nums.isEmpty() && p.emails.isEmpty())) continue;
            boolean lacks = false;
            for (String n : p.nums) if (!lacks && needs(p, n, target, inTarget)) lacks = true;
            for (String e : p.emails) if (!lacks && needs(p, e, target, inTarget)) lacks = true;
            if (lacks) out.add(p);
        }
        return out;
    }

    /** A number/email needs exporting if a real account holds it but the target account doesn't have it anywhere. */
    private static boolean needs(Person p, String key, String target, HashSet<String> inTarget) {
        if (inTarget.contains(key)) return false;
        HashSet<String> w = p.where.get(key);
        if (w == null) return false;
        for (String a : w) if (!isAppLabel(a) && !a.equals(target)) return true;
        return false;
    }

    static String exportFor(Context ctx, List<Person> people, String target) throws Exception {
        return writeVcf(ctx, people, "asmaai-to-" + target.replaceAll("[^A-Za-z0-9._-]", "_") + "-" + stamp() + ".vcf");
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
    }

    private static String writeVcf(Context ctx, List<Person> all, String file) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Person p : all) {
            sb.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
            String n = esc(p.name);
            sb.append("FN:").append(n).append("\r\n");
            sb.append("N:;").append(n).append(";;;\r\n");
            HashSet<String> done = new HashSet<>();
            for (String r : p.raw) {
                String cn = Num.canon(r);
                if (!cn.isEmpty() && !done.add(cn)) continue;
                sb.append("TEL;TYPE=CELL:").append(esc(r)).append("\r\n");
            }
            for (String e : p.emails) sb.append("EMAIL:").append(esc(e)).append("\r\n");
            sb.append("END:VCARD\r\n");
        }
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, file);
        v.put(MediaStore.Downloads.MIME_TYPE, "text/x-vcard");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Asmaai");
        ContentResolver cr = ctx.getContentResolver();
        Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (u == null) throw new Exception("ما قدرت أنشئ ملف النسخة");
        try (OutputStream os = cr.openOutputStream(u)) {
            if (os == null) throw new Exception("ما قدرت أكتب ملف النسخة");
            os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
        return "التنزيلات ← Asmaai ← " + file;
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", " ");
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[rb] = ra;
    }
}
