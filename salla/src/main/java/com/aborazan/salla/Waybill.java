package com.aborazan.salla;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Files handed to WhatsApp (invoice, label, voice) live in the app's cache and are shared through {@link Files}.
 */
final class Waybill {
    static final String AUTH = "com.aborazan.salla.files";

    static File dir(Context c) {
        File d = new File(c.getCacheDir(), "waybill");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static Uri uri(File f) { return Uri.parse("content://" + AUTH + "/" + Uri.encode(f.getName())); }

    public static class Files extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        private File file(Uri u) throws java.io.FileNotFoundException {
            File d = dir(getContext());
            File f = new File(d, u.getLastPathSegment() == null ? "" : u.getLastPathSegment());
            try {
                if (!f.getCanonicalPath().startsWith(d.getCanonicalPath() + File.separator) || !f.exists())
                    throw new java.io.FileNotFoundException(u.toString());
            } catch (java.io.IOException e) { throw new java.io.FileNotFoundException(u.toString()); }
            return f;
        }

        @Override
        public ParcelFileDescriptor openFile(Uri u, String mode) throws java.io.FileNotFoundException {
            return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override
        public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
            File f;
            try { f = file(u); } catch (Exception e) { return null; }
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            if (f.getName().endsWith(".apk")) { c.addRow(new Object[]{"Salla.apk", f.length()}); return c; }
            if (f.getName().endsWith(".wav")) { // the spoken confirmation
                c.addRow(new Object[]{"رسالة طلب " + f.getName().replace("voice-", "").replace(".wav", "") + ".wav", f.length()});
                return c;
            }
            String no = f.getName().replace(".pdf", "");
            boolean inv = no.startsWith("inv-");
            c.addRow(new Object[]{inv ? "فاتورة طلب " + no.substring(4) + ".pdf" : "بوليصة شحن طلب " + no + ".pdf", f.length()});
            return c;
        }

        @Override public String getType(Uri u) {
            String n = String.valueOf(u.getLastPathSegment());
            return n.endsWith(".wav") ? "audio/wav" : n.endsWith(".apk") ? "application/vnd.android.package-archive" : "application/pdf";
        }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }
}
