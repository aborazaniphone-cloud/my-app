package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * «تحديث» inside the app: downloads the APK itself (no browser, no system Download Manager)
 * and hands it to Android's installer. Only when the merchant presses the button — nothing automatic.
 * After the first in-app update the app is its own installer, so Android 12+ updates it with no prompt.
 */
final class Updater {
    private Updater() {}

    private static volatile boolean running;

    static void start(Activity a) {
        if (running) { Toast.makeText(a, "التحديث شغّال", Toast.LENGTH_SHORT).show(); return; }
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a)
                    .setTitle("سماح بالتحديث")
                    .setMessage("أول مرة بس: فعّل «السماح من هذا المصدر» لمساعد الطلبات، وارجع اضغط تحديث.")
                    .setPositiveButton("افتح الإعداد", (d, w) -> {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) { Toast.makeText(a, "افتح إعدادات تثبيت التطبيقات", Toast.LENGTH_LONG).show(); }
                    })
                    .setNegativeButton("لاحقًا", null)
                    .show();
            return;
        }
        TextView msg = Ui.tv(a, "⬇️ ينزّل التحديث… 0٪", 16, Ui.INK, false);
        int p = Ui.dp(a, 20);
        msg.setPadding(p, p, p, p);
        final boolean[] cancel = {false};
        AlertDialog dlg = new AlertDialog.Builder(a)
                .setView(msg)
                .setCancelable(false)
                .setNegativeButton("إلغاء", (d, w) -> cancel[0] = true)
                .show();
        running = true;
        new Thread(() -> {
            String err = null;
            File f = new File(a.getCacheDir(), "update.apk");
            try {
                download(Store.PAGES_BASE + "Salla.apk", f, a, msg, cancel);
                if (cancel[0]) err = "";
            } catch (Exception e1) {
                if (cancel[0]) err = "";
                else try { download(Store.UPDATE_BASE + "Salla.apk", f, a, msg, cancel); if (cancel[0]) err = ""; }
                catch (Exception e2) { err = cancel[0] ? "" : "ما قدرت أنزّل التحديث، تأكد من النت وجرّب مرة ثانية"; }
            }
            if (err == null) {
                a.runOnUiThread(() -> msg.setText("📦 يثبّت التحديث… التطبيق بيقفل ويرجع، افتحه بعدها"));
                try { install(a, f); } catch (Exception e) { err = "ما قدرت أثبّت: " + e.getMessage(); }
            }
            running = false;
            final String fe = err;
            a.runOnUiThread(() -> {
                if (fe != null) {
                    try { dlg.dismiss(); } catch (Exception ignored) {}
                    if (!fe.isEmpty()) Toast.makeText(a, fe, Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private static void download(String url, File to, Activity a, TextView msg, boolean[] cancel) throws Exception {
        HttpURLConnection k = (HttpURLConnection) new URL(url + "?t=" + System.currentTimeMillis()).openConnection();
        k.setConnectTimeout(15000);
        k.setReadTimeout(30000);
        k.setUseCaches(false);
        k.setInstanceFollowRedirects(true);
        try {
            if (k.getResponseCode() != 200) throw new Exception("HTTP " + k.getResponseCode());
            long total = k.getContentLengthLong();
            long got = 0;
            int last = -1;
            try (InputStream in = k.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancel[0]) return;
                    out.write(buf, 0, n);
                    got += n;
                    int pct = total > 0 ? (int) (got * 100 / total) : -1;
                    if (pct != last) {
                        last = pct;
                        final String t = pct >= 0 ? "⬇️ ينزّل التحديث… " + pct + "٪" : "⬇️ ينزّل التحديث… " + (got / 1024 / 1024) + " ميجا";
                        a.runOnUiThread(() -> msg.setText(t));
                    }
                }
            }
            if (got < 100_000 || (total > 0 && got != total)) throw new Exception("ناقص");
        } finally { k.disconnect(); }
    }

    private static void install(Context c, File f) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("salla.apk", 0, f.length())) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent done = PendingIntent.getBroadcast(c, id, new Intent(c, Done.class), fl);
            s.commit(done.getIntentSender());
        }
    }

    /** The installer's answer: asks the merchant to confirm (first time), or says what went wrong. */
    public static class Done extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { c.startActivity(confirm); } catch (Exception ignored) {}
                }
            } else if (st != PackageInstaller.STATUS_SUCCESS) {
                String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(c, "ما تم التحديث" + (m != null ? ": " + m : ""), Toast.LENGTH_LONG).show();
            }
        }
    }
}
