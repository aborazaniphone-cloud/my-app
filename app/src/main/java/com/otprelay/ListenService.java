package com.otprelay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.wifi.WifiManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Tablet side: keeps one open connection to the relay and shows each code as a notification. */
public class ListenService extends Service {

    public interface Listener { void onCode(String otp, String from, String body); void onState(String state); }

    private static final String CH_CODES = "codes";
    private static final String CH_SERVICE = "service_v2";
    private static final int ID_SERVICE = 1;

    private static volatile Listener listener;
    private static volatile String state = "";

    private volatile boolean running;
    private volatile HttpURLConnection conn;
    private Thread worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private ConnectivityManager.NetworkCallback netCallback;

    public static void setListener(Listener l) { listener = l; }
    public static String state() { return state; }

    public static void start(Context c) {
        Intent i = new Intent(c, ListenService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, ListenService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels(this);
        // Keep CPU and Wi-Fi awake so the open connection survives screen-off.
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OtpRelay:listen");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        } catch (Exception ignored) {}
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OtpRelay:wifi");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        } catch (Exception ignored) {}
        // When the network comes back, reconnect immediately instead of waiting for backoff.
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { kick(); }
            };
            cm.registerDefaultNetworkCallback(netCallback);
        } catch (Exception ignored) {}
    }

    /** Drop the current connection and wake the worker so it reconnects now. */
    private void kick() {
        HttpURLConnection c = conn;
        if (c != null) c.disconnect();
        Thread w = worker;
        if (w != null) w.interrupt();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = new Notification.Builder(this, CH_SERVICE)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle("ناقل الرموز")
                .setContentText("بانتظار الرموز من الجوال")
                .setContentIntent(openApp(this))
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_SERVICE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID_SERVICE, n);
        }
        if (worker == null || !worker.isAlive()) {
            running = true;
            worker = new Thread(this::loop, "relay-listener");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        HttpURLConnection c = conn;
        if (c != null) c.disconnect();
        if (worker != null) worker.interrupt();
        try { if (wakeLock != null) wakeLock.release(); } catch (Exception ignored) {}
        try { if (wifiLock != null) wifiLock.release(); } catch (Exception ignored) {}
        try {
            if (netCallback != null)
                ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCallback);
        } catch (Exception ignored) {}
        setState("متوقف");
        super.onDestroy();
    }

    private void setState(String s) {
        state = s;
        Listener l = listener;
        if (l != null) main.post(() -> l.onState(s));
    }

    private void loop() {
        long backoff = 2000;
        while (running) {
            String code = Relay.code(this);
            try {
                String since = Relay.prefs(this).getString("last_id", "");
                if (since.isEmpty()) since = "2m";
                URL url = new URL(Relay.SERVER + "/" + Relay.topic(code) + "/json?since="
                        + URLEncoder.encode(since, "UTF-8"));
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(70000); // server sends keepalive every ~45s
                conn.setRequestProperty("Accept-Encoding", "identity"); // no gzip buffering on the stream
                int rc = conn.getResponseCode();
                if (rc != 200) throw new Exception("HTTP " + rc);
                setState("🟢 متصل وبانتظار الرموز");
                backoff = 2000;
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (running && (line = r.readLine()) != null) handleLine(code, line);
                }
            } catch (Exception e) {
                if (!running) break;
                setState("🟠 يحاول الاتصال… (" + e.getClass().getSimpleName() + ")");
            } finally {
                HttpURLConnection c = conn;
                if (c != null) c.disconnect();
            }
            if (!running) break;
            try { Thread.sleep(backoff); backoff = Math.min(backoff * 2, 30000); }
            catch (InterruptedException e) { backoff = 2000; }
        }
    }

    private void handleLine(String code, String line) {
        try {
            JSONObject ev = new JSONObject(line);
            if (!"message".equals(ev.optString("event"))) return;
            Relay.prefs(this).edit().putString("last_id", ev.optString("id")).apply();
            JSONObject m = new JSONObject(Relay.decrypt(code, ev.optString("message")));
            // Ignore anything older than 10 minutes (e.g. replay after a long offline period).
            if (System.currentTimeMillis() - m.optLong("t") > 10 * 60 * 1000) return;
            String otp = m.optString("otp");
            String from = m.optString("from");
            String body = m.optString("body");
            saveHistory(otp, from, body);
            notifyCode(otp, from, body);
            Listener l = listener;
            if (l != null) main.post(() -> l.onCode(otp, from, body));
        } catch (Exception ignored) {
            // Not ours / wrong key / malformed: skip.
        }
    }

    private void saveHistory(String otp, String from, String body) {
        try {
            JSONArray old = new JSONArray(Relay.prefs(this).getString("history", "[]"));
            JSONArray neu = new JSONArray();
            JSONObject item = new JSONObject();
            item.put("otp", otp); item.put("from", from); item.put("body", body);
            item.put("t", System.currentTimeMillis());
            neu.put(item);
            for (int i = 0; i < old.length() && i < 9; i++) neu.put(old.get(i));
            Relay.prefs(this).edit().putString("history", neu.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void notifyCode(String otp, String from, String body) {
        int id = (int) (System.currentTimeMillis() & 0x7fffffff);
        String copyText = otp.isEmpty() ? body : otp;
        Intent copy = new Intent(this, CopyReceiver.class)
                .putExtra("text", copyText).putExtra("id", id);
        PendingIntent copyPi = PendingIntent.getBroadcast(this, id, copy,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CH_CODES)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle(otp.isEmpty() ? "رسالة من " + from : "الرمز: " + otp)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(from + "\n" + body))
                .setContentIntent(openApp(this))
                .addAction(new Notification.Action.Builder(null, "نسخ", copyPi).build())
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 60 * 1000)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .build();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(id, n);
    }

    static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel codes = new NotificationChannel(CH_CODES, "الرموز الواصلة",
                NotificationManager.IMPORTANCE_HIGH);
        codes.enableVibration(true);
        nm.createNotificationChannel(codes);
        nm.deleteNotificationChannel("service");
        nm.createNotificationChannel(new NotificationChannel(CH_SERVICE, "حالة الاستقبال",
                NotificationManager.IMPORTANCE_LOW));
    }
}
