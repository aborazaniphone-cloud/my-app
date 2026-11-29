package com.aborazan.shop;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** متجري's log: what the bubble did while publishing, so a problem can be seen and sent. Keeps only the recent part. */
final class Journal {
    private Journal() {}

    private static final long MAX = 200_000, KEEP = 120_000;
    private static final SimpleDateFormat T = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
    private static String last = "";
    private static int repeats;

    static File file(Context c) { return new File(c.getFilesDir(), "log.txt"); }

    static synchronized void w(Context c, String line) {
        if (c == null || line == null) return;
        // The same line again and again (waiting loops) is written once, with a count.
        if (line.equals(last)) { repeats++; return; }
        try {
            File f = file(c);
            try (java.io.Writer o = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                if (repeats > 0) o.write("   (×" + (repeats + 1) + ")\n");
                o.write(T.format(new Date()) + "  " + line + "\n");
            }
            last = line;
            repeats = 0;
            if (f.length() > MAX) {
                String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                s = s.substring(Math.max(0, s.length() - (int) KEEP));
                int nl = s.indexOf('\n');
                if (nl >= 0) s = s.substring(nl + 1);
                Files.write(f.toPath(), ("…\n" + s).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }

    static synchronized String read(Context c) {
        try {
            File f = file(c);
            return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
        } catch (Exception e) { return ""; }
    }

    static synchronized void clear(Context c) {
        file(c).delete();
        last = "";
        repeats = 0;
    }

    static int lines(Context c) {
        String s = read(c);
        if (s.isEmpty()) return 0;
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') n++;
        return n;
    }
}
