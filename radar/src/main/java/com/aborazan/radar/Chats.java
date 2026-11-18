package com.aborazan.radar;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * WhatsApp chats exported with "Export chat" (without media): stored inside the app, one file per group,
 * and read back as messages. Handles Arabic and English phones, 12/24-hour clocks, Android and iPhone exports.
 */
final class Chats {
    private Chats() {}

    static final class Msg {
        long time;
        String group, sender, text;
    }

    static final class Info {
        String group;
        int count;
        long first, last;
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "chats");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File fileFor(Context c, String group) {
        try { return new File(dir(c), URLEncoder.encode(group, "UTF-8") + ".txt"); }
        catch (Exception e) { return new File(dir(c), Math.abs(group.hashCode()) + ".txt"); }
    }

    private static String groupOf(File f) {
        String n = f.getName().replaceAll("\\.txt$", "");
        try { return URLDecoder.decode(n, "UTF-8"); } catch (Exception e) { return n; }
    }

    static List<File> files(Context c) {
        ArrayList<File> out = new ArrayList<>();
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) if (f.getName().endsWith(".txt")) out.add(f);
        return out;
    }

    static void remove(Context c, String group) { fileFor(c, group).delete(); }

    static void removeAll(Context c) { for (File f : files(c)) f.delete(); }

    // ------------------------------------------------------------------ import

    /** Saves one shared export (.txt or .zip). Returns {group name, message count} or null. */
    static String[] importUri(Context c, Uri u, String subject) throws Exception {
        ContentResolver cr = c.getContentResolver();
        String name = displayName(cr, u);
        byte[] data;
        try (InputStream in = cr.openInputStream(u)) { data = readAll(in); }
        String text;
        boolean zip = (name != null && name.toLowerCase().endsWith(".zip"))
                || (data.length > 2 && data[0] == 'P' && data[1] == 'K');
        if (zip) {
            text = null;
            try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(data))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    if (e.getName().toLowerCase().endsWith(".txt")) {
                        text = new String(readAll(z), StandardCharsets.UTF_8);
                        if (name == null || name.toLowerCase().endsWith(".zip") && groupFrom(name).isEmpty()) name = e.getName();
                        break;
                    }
                }
            }
            if (text == null) throw new Exception("الملف المضغوط ما فيه محادثة");
        } else {
            text = new String(data, StandardCharsets.UTF_8);
        }
        String group = groupFrom(name);
        if (group.isEmpty() && subject != null) group = groupFrom(subject);
        if (group.isEmpty()) group = "جروب " + (files(c).size() + 1);
        List<Msg> msgs = parse(text, group);
        if (msgs.isEmpty()) throw new Exception("ما لقيت رسائل في ملف " + group);
        try (FileOutputStream o = new FileOutputStream(fileFor(c, group))) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
        return new String[]{group, String.valueOf(msgs.size())};
    }

    /** Splits export text into whole messages (a dated line plus its continuation lines). */
    private static ArrayList<String> blocks(String text) {
        ArrayList<String> out = new ArrayList<>();
        StringBuilder cur = null;
        for (String l : text.split("\\r?\\n")) {
            if (head(clean(l)) != null) {
                if (cur != null) out.add(cur.toString());
                cur = new StringBuilder(l);
            } else if (cur != null) cur.append('\n').append(l);
        }
        if (cur != null) out.add(cur.toString());
        return out;
    }

    /** Adds messages (in export format) to a group, keeping what's already there and skipping repeats. */
    static int addText(Context c, String group, String text) throws Exception {
        if (parse(text, group).isEmpty()) throw new Exception("ما لقيت رسائل في النص");
        File f = fileFor(c, group);
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        if (f.exists()) all.addAll(blocks(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
        int before = all.size();
        all.addAll(blocks(text));
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(String.join("\n", all).getBytes(StandardCharsets.UTF_8)); }
        return all.size() - before;
    }

    private static String displayName(ContentResolver cr, Uri u) {
        try (Cursor q = cr.query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst()) return q.getString(0);
        } catch (Exception ignored) {}
        return u.getLastPathSegment();
    }

    /** "WhatsApp Chat with رواد العود.txt" / "دردشة واتساب مع رواد العود.txt" → "رواد العود" */
    static String groupFrom(String s) {
        if (s == null) return "";
        String n = s.replaceAll("(?i)\\.(txt|zip)$", "").replaceAll("\\s*\\(\\d+\\)$", "").trim();
        n = n.replaceAll("(?i)^.*?(whatsapp chat with|whatsapp chat -|chat with)\\s*", "");
        n = n.replaceAll("^.*?(دردشة واتساب مع|محادثة واتساب مع|دردشة واتساب -|محادثة مع|دردشة مع)\\s*", "");
        return n.trim();
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int r;
        while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
        return b.toByteArray();
    }

    // ------------------------------------------------------------------ read back

    static List<Msg> all(Context c) {
        ArrayList<Msg> out = new ArrayList<>();
        for (File f : files(c)) {
            try {
                String t = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                out.addAll(parse(t, groupOf(f)));
            } catch (Exception ignored) {}
        }
        return out;
    }

    static List<Info> infos(Context c) {
        ArrayList<Info> out = new ArrayList<>();
        for (File f : files(c)) {
            try {
                String g = groupOf(f);
                List<Msg> m = parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), g);
                Info i = new Info();
                i.group = g;
                i.count = m.size();
                for (Msg x : m) {
                    if (i.first == 0 || x.time < i.first) i.first = x.time;
                    if (x.time > i.last) i.last = x.time;
                }
                out.add(i);
            } catch (Exception ignored) {}
        }
        out.sort((a, b) -> Long.compare(b.last, a.last));
        return out;
    }

    // ------------------------------------------------------------------ parsing

    /** Copied messages: "[2:37 PM, 18/11/2026] Sender: text" (time first). */
    private static final Pattern HEAD2 = Pattern.compile(
            "^\\[(\\d{1,2}):(\\d{2})(?::\\d{2})?\\s*([AaPp]\\.?\\s?[Mm]\\.?|ص|م)?,\\s*(\\d{1,4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,4})\\]\\s*(.*)$");

    /** {a, b, c, hour, min} + am/pm + rest of the line, from either line format; null if not a message start. */
    private static Object[] head(String line) {
        Matcher m = HEAD.matcher(line);
        if (m.matches())
            return new Object[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), m.group(6), m.group(7), m.group(1).length() == 4};
        m = HEAD2.matcher(line);
        if (m.matches())
            return new Object[]{Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)),
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3), m.group(7), m.group(4).length() == 4};
        return null;
    }

    private static final Pattern HEAD = Pattern.compile(
            "^\\[?(\\d{1,4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,4}),?\\s+(\\d{1,2}):(\\d{2})(?::\\d{2})?\\s*([AaPp]\\.?\\s?[Mm]\\.?|ص|م)?\\]?\\s*-?\\s*(.*)$");

    /** Arabic digits → 0-9, invisible direction marks out, Arabic comma → comma. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '٠' && ch <= '٩') b.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') b.append((char) ('0' + ch - '۰'));
            else if (ch == '‎' || ch == '‏' || ch == '﻿' || (ch >= '‪' && ch <= '‮')
                    || (ch >= '⁦' && ch <= '⁩')) continue;
            else if (ch == ' ' || ch == ' ') b.append(' ');
            else if (ch == '،') b.append(',');
            else b.append(ch);
        }
        return b.toString();
    }

    private static final String[] SKIP = {"<media omitted>", "<تم استبعاد الوسائط>", "تم استبعاد الوسائط",
            "this message was deleted", "تم حذف هذه الرسالة", "you deleted this message", "لقد حذفت هذه الرسالة",
            "null", "image omitted", "video omitted", "sticker omitted", "audio omitted"};

    static List<Msg> parse(String content, String group) {
        String[] lines = content.split("\\r?\\n");
        // Day/month order: look at all dates first.
        int max1 = 0, max2 = 0;
        boolean ymd = false;
        for (String raw : lines) {
            Object[] h = head(clean(raw));
            if (h == null) continue;
            if ((Boolean) h[7]) ymd = true;
            max1 = Math.max(max1, (Integer) h[0]);
            max2 = Math.max(max2, (Integer) h[1]);
        }
        boolean mdy = !ymd && max2 > 12 && max1 <= 12;

        ArrayList<Msg> out = new ArrayList<>();
        Msg cur = null;
        for (String raw : lines) {
            String line = clean(raw);
            Object[] h = head(line);
            if (h != null) {
                cur = null;
                String rest = (String) h[6];
                int idx = rest.indexOf(": ");
                if (idx <= 0 || idx > 60) continue; // "X joined", "Messages are end-to-end encrypted"…
                int a = (Integer) h[0], b = (Integer) h[1], c = (Integer) h[2];
                int day, month, year;
                if (ymd) { year = a; month = b; day = c; }
                else if (mdy) { month = a; day = b; year = c; }
                else { day = a; month = b; year = c; }
                if (year < 100) year += 2000;
                int hour = (Integer) h[3], min = (Integer) h[4];
                String ap = h[5] == null ? "" : ((String) h[5]).toLowerCase().replace(".", "").replace(" ", "");
                if ((ap.equals("pm") || ap.equals("م")) && hour < 12) hour += 12;
                if ((ap.equals("am") || ap.equals("ص")) && hour == 12) hour = 0;
                Calendar k = Calendar.getInstance();
                k.set(year, month - 1, day, hour, min, 0);
                k.set(Calendar.MILLISECOND, 0);
                cur = new Msg();
                cur.time = k.getTimeInMillis();
                cur.group = group;
                cur.sender = rest.substring(0, idx).replaceFirst("^~\\s*", "").trim();
                cur.text = rest.substring(idx + 2).trim();
                out.add(cur);
            } else if (cur != null && !line.trim().isEmpty()) {
                cur.text = cur.text + "\n" + line.trim();
            }
        }
        ArrayList<Msg> keep = new ArrayList<>();
        for (Msg x : out) {
            String t = x.text.trim().toLowerCase();
            boolean skip = t.isEmpty();
            for (String s : SKIP) if (t.equals(s)) skip = true;
            if (!skip) keep.add(x);
        }
        return keep;
    }
}
