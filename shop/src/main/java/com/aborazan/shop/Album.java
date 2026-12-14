package com.aborazan.shop;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * An ad's files saved again into the gallery, so they are the newest on the phone and WhatsApp Business's
 * catalog picker shows them first: a cover cut from the video (when there is one), the video itself, then the photos.
 * They sit in Pictures/متجري so only these are ever removed afterwards.
 */
final class Album {
    private Album() {}

    static final String NAME = "متجري";
    private static final String DIR = Environment.DIRECTORY_PICTURES + "/" + NAME + "/";
    private static final String PREFIX = "matjari_";
    /** WhatsApp's catalog takes 10 files an item, a video up to 50 MB. */
    static final int MAX_FILES = 10;
    static final long MAX_VIDEO = 50L * 1000 * 1000;

    private static Uri images() { return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY); }
    private static Uri videos() { return MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY); }

    /** One file to save: a photo of the ad, a video of the ad, or the cover cut from the video. */
    private static final class Item {
        File photo; String video; Bitmap cover; long size;
        String kind() { return video != null ? "فيديو" : cover != null ? "غلاف" : "صورة"; }
    }

    static final class Result { int files; final ArrayList<String> notes = new ArrayList<>(); }

    /**
     * Saves the ad's files in order (cover, videos, photos; 10 at most), one second apart, the first one last,
     * so the newest-first picker shows them in the ad's order. Slow (a second a file): off the main thread.
     */
    static Result put(Context c, Data.Entry e) {
        clear(c);
        Result res = new Result();
        ContentResolver cr = c.getContentResolver();
        ArrayList<Item> items = new ArrayList<>();
        ArrayList<Item> vids = new ArrayList<>();
        for (String v : e.videos) {
            long size = size(c, v);
            if (size <= 0) { res.notes.add("فيديو ما انقرأ (يمكن انحذف من الاستوديو)"); continue; }
            Item it = new Item();
            it.video = v; it.size = size;
            if (size > MAX_VIDEO) { res.notes.add("فيديو " + (size / 1_000_000) + " ميجا أكبر من 50 — حطيت غلافه بس"); it.video = null; }
            vids.add(it);
        }
        if (!vids.isEmpty()) { // the cover: a frame of the first video
            Bitmap frame = Data.videoThumb(c, vids.get(0).video != null ? vids.get(0).video : e.videos.get(0), 1280);
            if (frame != null) { Item cov = new Item(); cov.cover = frame; items.add(cov); }
        }
        for (Item it : vids) if (it.video != null && items.size() < MAX_FILES) items.add(it);
        for (String im : e.images) {
            File f = Data.img(c, im);
            if (!f.exists() || items.size() >= MAX_FILES) continue;
            Item it = new Item();
            it.photo = f;
            items.add(it);
        }
        long now = System.currentTimeMillis();
        for (int i = items.size() - 1; i >= 0; i--) { // the last one first: the first one ends up the newest
            Item it = items.get(i);
            try {
                boolean isVideo = it.video != null;
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, PREFIX + now + "_" + (i + 1) + (isVideo ? ".mp4" : ".jpg"));
                v.put(MediaStore.MediaColumns.MIME_TYPE, isVideo ? "video/mp4" : "image/jpeg");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, DIR);
                v.put(MediaStore.MediaColumns.DATE_TAKEN, now + (items.size() - i) * 1000L);
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri u = cr.insert(isVideo ? videos() : images(), v);
                if (u == null) throw new IllegalStateException("المعرض ما قبله");
                try (OutputStream o = cr.openOutputStream(u)) {
                    if (o == null) throw new IllegalStateException("ما انفتح الملف");
                    if (it.cover != null) it.cover.compress(Bitmap.CompressFormat.JPEG, 90, o);
                    else if (it.photo != null) java.nio.file.Files.copy(it.photo.toPath(), o);
                    else try (InputStream in = cr.openInputStream(Uri.parse(it.video))) {
                        if (in == null) throw new IllegalStateException("الفيديو ما انفتح");
                        byte[] buf = new byte[1 << 16];
                        int n;
                        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    }
                }
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                cr.update(u, ready, null, null);
                res.files++;
                if (i > 0) Thread.sleep(1100); // the gallery sorts by the second a file was added
            } catch (Exception ex) {
                res.notes.add(it.kind() + " ما انحفظت في المعرض: " + ex.getMessage());
            }
        }
        for (Item it : items) if (it.cover != null) it.cover.recycle();
        return res;
    }

    private static long size(Context c, String uri) {
        try (android.os.ParcelFileDescriptor f = c.getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) {
            return f == null ? -1 : f.getStatSize();
        } catch (Exception e) { return -1; }
    }

    /** Removes the files this app saved (and any left half-written), photos and videos. */
    static void clear(Context c) {
        for (Uri u : new Uri[]{images(), videos()}) {
            try {
                c.getContentResolver().delete(u,
                        MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                        new String[]{DIR + "%", PREFIX + "%"});
            } catch (Exception ignored) {}
        }
    }
}
