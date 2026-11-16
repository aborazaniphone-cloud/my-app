package com.aborazan.myapp;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Puts text into whatever text box the user was typing in (or onto the clipboard). */
final class Inserter {
    static String lastSet;

    private Inserter() {}

    static void insert(Context c, String text) {
        lastSet = text.trim();
        try {
            ClipboardManager cm = c.getSystemService(ClipboardManager.class);
            cm.setPrimaryClip(ClipData.newPlainText("لقطة", text));
        } catch (Exception ignored) {}

        InsertService s = InsertService.instance;
        Handler h = new Handler(Looper.getMainLooper());
        if (s == null) {
            Toast.makeText(c, "انسخ ✓ اضغط مطوّل على خانة الكتابة واختر لصق", Toast.LENGTH_LONG).show();
            return;
        }
        // give the other app's window a moment to get focus back
        h.postDelayed(() -> {
            if (!s.pasteInto(text)) {
                Toast.makeText(c, "انسخ ✓ الصقه في المكان اللي تبيه", Toast.LENGTH_SHORT).show();
            }
        }, 350);
    }
}
