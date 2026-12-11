package com.aborazan.nasher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Photo thumbnails decoded off the screen's thread, sized to what is shown, and kept (taps used to wait for them). */
final class Thumbs {
    private Thumbs() {}

    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(2);
    private static final Handler main = new Handler(Looper.getMainLooper());

    static void show(ImageView iv, String path, int px) {
        String key = path + "@" + px;
        iv.setTag(key);
        Bitmap hit = cache.get(key);
        if (hit != null) { iv.setImageBitmap(hit); return; }
        iv.setImageDrawable(null);
        pool.execute(() -> {
            Bitmap b = null;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, o);
                int s = 1;
                while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2;
                BitmapFactory.Options o2 = new BitmapFactory.Options();
                o2.inSampleSize = s;
                b = BitmapFactory.decodeFile(path, o2);
            } catch (Throwable ignored) {}
            if (b == null) return;
            cache.put(key, b);
            final Bitmap fb = b;
            main.post(() -> { if (key.equals(iv.getTag())) iv.setImageBitmap(fb); });
        });
    }
}
