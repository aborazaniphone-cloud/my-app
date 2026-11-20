package com.aborazan.orudi;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The run log: every screen the bot read (its words and where they are) and every tap.
 * The user sends it so a step that stopped can be fixed.
 */
final class Journal {
    private Journal() {}

    private static final long MAX = 400_000;

    private static File file(Context c) { return new File(c.getFilesDir(), "log.txt"); }

    static synchronized void add(Context c, String line) {
        try {
            File f = file(c);
            if (f.length() > MAX) {
                // keep the newer half
                String all = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                Files.write(f.toPath(), all.substring(all.length() / 2).getBytes(StandardCharsets.UTF_8));
            }
            String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            try (FileWriter w = new FileWriter(f, true)) { w.write(t + "  " + line + "\n"); }
        } catch (Exception ignored) {}
    }

    static synchronized String read(Context c) {
        try { return new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8); }
        catch (Exception e) { return ""; }
    }

    static synchronized void clear(Context c) { file(c).delete(); }
}
