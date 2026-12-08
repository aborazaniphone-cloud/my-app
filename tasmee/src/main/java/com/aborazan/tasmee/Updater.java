package com.aborazan.tasmee;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;

/**
 * «تحديث التطبيق»: the newest Tasmee.apk from the public update repo (the code repo is private, so the
 * app can't read it), downloaded inside the app, then Android's «تحديث هذا التطبيق؟».
 */
final class Updater {
    private Updater() {}

    static final String BASE = "https://github.com/aborazaniphone-cloud/salla-releases/releases/latest/download/";
    private static final String AUTH = "com.aborazan.tasmee.files";

    interface Found { void on(int code, String name); }

    static int myCode(Context c) {
        try { return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    static String myName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    /** The newest version's number and name, on a background thread; code 0 = couldn't tell. */
    static void check(Activity a, Found f) {
        new Thread(() -> {
            int v = 0;
            String n = "";
            try {
                v = Integer.parseInt(fetch(BASE + "tasmee-version.txt"));
                try { n = fetch(BASE + "tasmee-name.txt"); } catch (Exception ignored) {}
            } catch (Exception ignored) {}
            final int code = v;
            final String name = n;
            a.runOnUiThread(() -> f.on(code, name));
        }).start();
    }

    private static String fetch(String url) throws Exception {
        java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        k.setConnectTimeout(10000);
        k.setReadTimeout(10000);
        k.setInstanceFollowRedirects(true);
        k.setUseCaches(false);
        try (java.io.InputStream in = k.getInputStream()) {
            byte[] buf = new byte[128];
            int n = in.read(buf);
            return new String(buf, 0, Math.max(0, n), "UTF-8").trim();
        } finally { k.disconnect(); }
    }

    private static boolean busy;

    static void install(Activity a) {
        if (busy) return;
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "اسمح لـ«تسميع» يثبّت التحديثات، وبعدها ارجع واضغط «تحديث التطبيق» مرة ثانية", Toast.LENGTH_LONG).show();
            try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) {}
            return;
        }
        busy = true;
        Toast.makeText(a, "⬇️ ينزّل التحديث…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File f = new File(dir(a), "update.apk");
            try {
                java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(BASE + "Tasmee.apk").openConnection();
                k.setConnectTimeout(15000);
                k.setReadTimeout(30000);
                k.setInstanceFollowRedirects(true);
                try (java.io.InputStream in = k.getInputStream(); java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                } finally { k.disconnect(); }
                a.runOnUiThread(() -> {
                    busy = false;
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW)
                                .setDataAndType(Uri.parse("content://" + AUTH + "/update.apk"), "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        a.startActivity(i);
                    } catch (Exception e) { Toast.makeText(a, "ما قدرت أفتح التثبيت", Toast.LENGTH_LONG).show(); }
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> { busy = false; Toast.makeText(a, "ما قدرت أنزّل التحديث — تأكد من النت وجرب بعد شوي", Toast.LENGTH_LONG).show(); });
            }
        }).start();
    }

    static File dir(Context c) {
        File d = new File(c.getCacheDir(), "update");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Serves only the downloaded update.apk to the installer. */
    public static class Files extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        private File file(Uri u) throws java.io.FileNotFoundException {
            File f = new File(dir(getContext()), "update.apk");
            if (!"update.apk".equals(u.getLastPathSegment()) || !f.exists()) throw new java.io.FileNotFoundException(u.toString());
            return f;
        }

        @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws java.io.FileNotFoundException {
            return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
            File f;
            try { f = file(u); } catch (Exception e) { return null; }
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{"Tasmee.apk", f.length()});
            return c;
        }

        @Override public String getType(Uri u) { return "application/vnd.android.package-archive"; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }
}
