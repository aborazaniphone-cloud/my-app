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
 * The shipping label (بوليصة) of one order: downloaded from the link Salla opens in the browser,
 * kept as a PDF in the app's cache, and handed to WhatsApp through {@link Files}.
 */
final class Waybill {
    static final String AUTH = "com.aborazan.salla.files";

    static File dir(Context c) {
        File d = new File(c.getCacheDir(), "waybill");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static Uri uri(File f) { return Uri.parse("content://" + AUTH + "/" + Uri.encode(f.getName())); }

    /** Downloads the label as a PDF. A picture is turned into a one-page PDF; a web page is searched for its PDF link. */
    static File fetch(Context c, String url, String no) throws Exception {
        File out = new File(dir(c), no + ".pdf");
        for (int hop = 0; hop < 3; hop++) {
            byte[] body;
            String type;
            HttpURLConnection k = (HttpURLConnection) new URL(url).openConnection();
            try {
                k.setInstanceFollowRedirects(true);
                k.setConnectTimeout(15000);
                k.setReadTimeout(30000);
                k.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/120 Mobile");
                int code = k.getResponseCode();
                if (code >= 400) throw new Exception("HTTP " + code);
                type = k.getContentType() == null ? "" : k.getContentType().toLowerCase();
                InputStream in = k.getInputStream();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > 20_000_000) throw new Exception("too big"); }
                body = b.toByteArray();
            } finally { k.disconnect(); }
            Pilot.note("📦 download: " + body.length + " bytes, " + type);
            if (body.length > 4 && body[0] == '%' && body[1] == 'P' && body[2] == 'D' && body[3] == 'F') {
                try (FileOutputStream f = new FileOutputStream(out)) { f.write(body); }
                return out;
            }
            Bitmap bm = BitmapFactory.decodeByteArray(body, 0, body.length);
            if (bm != null) { imageToPdf(bm, out); return out; }
            // a web page: look for the PDF (or label picture) link inside it
            String html = new String(body, "UTF-8");
            Matcher m = Pattern.compile("(https?:)?//[^\"'\\s<>]+?\\.(pdf|png|jpe?g)(\\?[^\"'\\s<>]*)?", Pattern.CASE_INSENSITIVE).matcher(html);
            if (!m.find()) throw new Exception("not a PDF (" + type + ")");
            String next = m.group().startsWith("//") ? "https:" + m.group() : m.group();
            Pilot.note("📦 the page links to " + next);
            url = next.replace("&amp;", "&");
        }
        throw new Exception("too many links");
    }

    private static void imageToPdf(Bitmap bm, File out) throws Exception {
        PdfDocument d = new PdfDocument();
        PdfDocument.Page p = d.startPage(new PdfDocument.PageInfo.Builder(bm.getWidth(), bm.getHeight(), 1).create());
        p.getCanvas().drawBitmap(bm, 0, 0, null);
        d.finishPage(p);
        try (FileOutputStream f = new FileOutputStream(out)) { d.writeTo(f); }
        d.close();
    }

    /** Serves the labels to WhatsApp (read only, one file at a time, with a readable name). */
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
