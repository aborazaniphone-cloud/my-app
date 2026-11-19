package com.aborazan.salla;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A small "receipt" picture saved as the newest photo, for Salla's bank-transfer upload. */
final class Receipt {
    private Receipt() {}

    /** Returns the file name, or null if it couldn't be saved. */
    static String make(Context c, Order o) {
        try {
            Bitmap b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.drawColor(0xFFFFFFFF);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.RIGHT);
            p.setColor(0xFF004D5A);
            p.setTextSize(64);
            p.setFakeBoldText(true);
            cv.drawText("إيصال تحويل بنكي", 860, 120, p);
            p.setFakeBoldText(false);
            p.setColor(0xFF1B1B1B);
            p.setTextSize(48);
            cv.drawText(o.title(), 860, 230, p);
            cv.drawText((o.amount.isEmpty() ? "" : o.amount + " ريال"), 860, 320, p);
            cv.drawText(o.phone, 860, 410, p);
            p.setTextSize(36);
            p.setColor(0xFF6E6A60);
            cv.drawText(new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.ROOT).format(new Date()), 860, 520, p);

            String name = "salla_receipt_" + System.currentTimeMillis() + ".jpg";
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/إيصالات سلة");
            Uri u = c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (u == null) return null;
            try (OutputStream out = c.getContentResolver().openOutputStream(u)) {
                b.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            return name;
        } catch (Exception e) {
            return null;
        }
    }
}
