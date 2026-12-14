package com.aborazan.shop;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * The album «متجري» in the phone's gallery: an ad's photos are put there, as the newest photos on the phone,
 * so WhatsApp Business's catalog can pick them. Only photos this app put there are ever removed.
 */
final class Album {
    private Album() {}

    static final String NAME = "متجري";
    private static final String DIR = Environment.DIRECTORY_PICTURES + "/" + NAME + "/";
    private static final String PREFIX = "matjari_";

    private static Uri images() { return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY); }

    /**
     * Empties the album, then puts the ad's photos in (10 at most), the first one the newest, so a picker
     * that shows the newest first shows them in the ad's order. An ad with only a video gets one frame of it.
     * Returns how many photos are there now.
     */
    static int put(Context c, Data.Entry e) {
        clear(c);
        ContentResolver cr = c.getContentResolver();
        ArrayList<File> files = new ArrayList<>();
        for (String im : e.images) {
            File f = Data.img(c, im);
            if (f.exists() && files.size() < 10) files.add(f);
        }
        Bitmap frame = null;
        if (files.isEmpty()) for (String v : e.videos) {
            frame = Data.videoThumb(c, v, 1280);
            if (frame != null) break;
        }
        int k = !files.isEmpty() ? files.size() : frame != null ? 1 : 0;
        long now = System.currentTimeMillis();
        int n = 0;
        for (int i = k - 1; i >= 0; i--) { // the last one first: the first one ends up the newest
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, PREFIX + now + "_" + (i + 1) + ".jpg");
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, DIR);
                v.put(MediaStore.Images.Media.DATE_TAKEN, now - i * 1000L);
                v.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri u = cr.insert(images(), v);
                if (u == null) continue;
                try (OutputStream o = cr.openOutputStream(u)) {
                    if (o == null) throw new IllegalStateException("ما انفتح الملف");
                    if (files.isEmpty()) frame.compress(Bitmap.CompressFormat.JPEG, 90, o);
                    else java.nio.file.Files.copy(files.get(i).toPath(), o);
                }
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.Images.Media.IS_PENDING, 0);
                cr.update(u, ready, null, null);
                n++;
            } catch (Exception ex) {
                Journal.w(c, "⚠️ صورة ما انحطت في ألبوم «" + NAME + "»: " + ex.getMessage());
            }
        }
        if (frame != null) frame.recycle();
        return n;
    }

    /** Removes the photos this app put in the album (and any left half-written). */
    static void clear(Context c) {
        try {
            c.getContentResolver().delete(images(),
                    MediaStore.Images.Media.RELATIVE_PATH + " LIKE ? AND " + MediaStore.Images.Media.DISPLAY_NAME + " LIKE ?",
                    new String[]{DIR + "%", PREFIX + "%"});
        } catch (Exception ignored) {}
    }
}
