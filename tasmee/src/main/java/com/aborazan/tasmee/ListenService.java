package com.aborazan.tasmee;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Tasmee keeps listening when you leave the app (to the map, say): a foreground service of type microphone,
 * so Android lets the app's WebView go on hearing you, with a notification («زد مرة»، «تجاوز»، «إيقاف»),
 * and, while the app is out of sight, a small bubble over the other apps: a ring that moves with your voice,
 * a line with the step under it. Tap: back to the app. Long press: the three buttons. Drag it to ✕: stop.
 */
public class ListenService extends Service {
    static final String START = "start", STOP = "stop", KEY = "key";
    private static final String CHANNEL = "listen";
    private static final int NOTE = 7;

    static ListenService on;               // the running service, if any
    static volatile String label = "يسمعك…";
    static volatile float level = 0f;
    static boolean appVisible = true;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout box;
    private Ring ring;
    private TextView line;
    private WindowManager.LayoutParams bp;
    private TextView trash;
    private LinearLayout keys;
    private final Runnable hideKeys = this::closeKeys;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (ring != null) { ring.set(level); if (line != null && !label.contentEquals(line.getText())) line.setText(label); }
            main.postDelayed(this, 90);
        }
    };

    static void start(Context c) {
        if (on != null) return;
        Intent i = new Intent(c, ListenService.class).setAction(START);
        try { c.startForegroundService(i); } catch (Exception ignored) { }
    }

    static void stop(Context c) {
        if (on != null) on.stopSelf();
    }

    /** the app went out of sight (true) or came back (false) */
    static void away(Context c, boolean out) {
        appVisible = !out;
        if (on == null) return;
        if (out) on.main.post(on::showBubble);
        else on.main.post(on::hideBubble);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        on = this;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String a = intent == null ? START : intent.getAction();
        if (STOP.equals(a)) { MainActivity.key("stop"); stopSelf(); return START_NOT_STICKY; }
        if (KEY.equals(a)) { MainActivity.key(intent.getStringExtra("k")); return START_NOT_STICKY; }
        goForeground();
        if (!appVisible) showBubble();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        hideBubble();
        main.removeCallbacksAndMessages(null);
        if (on == this) on = null;
        super.onDestroy();
    }

    // ---------- notification ----------

    private PendingIntent act(String k, int req) {
        Intent i = new Intent(this, ListenService.class).setAction(KEY).putExtra("k", k);
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "التسميع وأنت خارج التطبيق", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("تسميع يسمعك")
                .setContentText("القارئ يرد عليك وأنت في أي تطبيق")
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "زد مرة", act("more", 2)).build())
                .addAction(new Notification.Action.Builder(null, "تجاوز", act("skip", 3)).build())
                .addAction(new Notification.Action.Builder(null, "إيقاف",
                        PendingIntent.getService(this, 4, new Intent(this, ListenService.class).setAction(STOP),
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NOTE, n);
        } catch (Exception e) {
            try { startForeground(NOTE, n); } catch (Exception ignored) { stopSelf(); }
        }
    }

    // ---------- bubble ----------

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private Point screen() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            return new Point(b.width(), b.height());
        }
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p;
    }

    /** the ring: green disc, an outer ring that grows with your voice */
    private class Ring extends View {
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), mic = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float v = 0f;
        Ring(Context c) {
            super(c);
            disc.setColor(0xFF1B5E52);
            glow.setColor(0xFFCDAE73);
            glow.setStyle(Paint.Style.STROKE);
            mic.setColor(Color.WHITE);
            mic.setStyle(Paint.Style.STROKE);
            mic.setStrokeCap(Paint.Cap.ROUND);
        }
        void set(float x) { float t = Math.max(0f, Math.min(1f, x)); if (Math.abs(t - v) > 0.02f) { v = v + (t - v) * 0.6f; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), cx = w / 2f, cy = getHeight() / 2f, r = w * 0.34f;
            glow.setStrokeWidth(dp(2) + v * dp(5));
            glow.setAlpha((int) (90 + 165 * v));
            c.drawCircle(cx, cy, r + dp(3) + v * dp(4), glow);
            c.drawCircle(cx, cy, r, disc);
            // a small microphone
            mic.setStrokeWidth(dp(2.2f));
            float mw = r * 0.32f, mh = r * 0.62f;
            c.drawRoundRect(cx - mw / 2, cy - mh * 0.75f, cx + mw / 2, cy + mh * 0.2f, mw / 2, mw / 2, mic);
            c.drawArc(cx - mw, cy - mh * 0.45f, cx + mw, cy + mh * 0.45f, 20, 140, false, mic);
            c.drawLine(cx, cy + mh * 0.45f, cx, cy + mh * 0.7f, mic);
        }
    }

    private void showBubble() {
        if (box != null || !Settings.canDrawOverlays(this)) return;
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        ring = new Ring(this);
        box.addView(ring, new LinearLayout.LayoutParams(dp(64), dp(64)));
        line = new TextView(this);
        line.setText(label);
        line.setTextSize(11);
        line.setTextColor(Color.WHITE);
        line.setMaxLines(2);
        line.setGravity(Gravity.CENTER);
        line.setPadding(dp(8), dp(3), dp(8), dp(4));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xD9141E1B);
        g.setCornerRadius(dp(10));
        line.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(132), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        box.addView(line, lp);
        if (bp == null) {
            Point s = screen();
            bp = new WindowManager.LayoutParams(dp(132), LinearLayout.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            bp.gravity = Gravity.TOP | Gravity.START;
            bp.x = s.x - dp(132) - dp(4);
            bp.y = (int) (s.y * 0.30f);
        }
        ring.setOnTouchListener(new Touch());
        try { wm.addView(box, bp); } catch (Exception e) { box = null; ring = null; line = null; return; }
        box.setAlpha(0f);
        box.animate().alpha(1).setDuration(200);
        main.removeCallbacks(tick);
        main.post(tick);
    }

    private void hideBubble() {
        closeKeys();
        hideTrash();
        main.removeCallbacks(tick);
        if (box != null) { try { wm.removeView(box); } catch (Exception ignored) { } }
        box = null; ring = null; line = null;
    }

    private void showTrash() {
        if (trash != null) return;
        int size = dp(64);
        trash = new TextView(this);
        trash.setText("✕");
        trash.setTextSize(26);
        trash.setTextColor(Color.WHITE);
        trash.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xCC000000);
        trash.setBackground(g);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        Point s = screen();
        p.x = (s.x - size) / 2;
        p.y = s.y - size - dp(80);
        try { wm.addView(trash, p); } catch (Exception e) { trash = null; }
    }

    private void hideTrash() {
        if (trash != null) { try { wm.removeView(trash); } catch (Exception ignored) { } trash = null; }
    }

    private boolean nearTrash() {
        if (trash == null || box == null) return false;
        WindowManager.LayoutParams tp = (WindowManager.LayoutParams) trash.getLayoutParams();
        float tx = tp.x + tp.width / 2f, ty = tp.y + tp.height / 2f;
        float bx = bp.x + bp.width / 2f, by = bp.y + dp(32);
        return Math.hypot(tx - bx, ty - by) < dp(80);
    }

    private void snap() {
        if (box == null) return;
        Point s = screen();
        int target = bp.x + bp.width / 2 < s.x / 2 ? dp(4) : s.x - bp.width - dp(4);
        bp.y = Math.max(dp(40), Math.min(bp.y, s.y - dp(170)));
        ValueAnimator va = ValueAnimator.ofInt(bp.x, target);
        va.setDuration(220);
        va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(an -> {
            if (box == null) { an.cancel(); return; }
            bp.x = (int) an.getAnimatedValue();
            try { wm.updateViewLayout(box, bp); } catch (Exception ignored) { }
        });
        va.start();
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(i); } catch (Exception ignored) { }
    }

    /** the three buttons, next to the bubble */
    private void openKeys() {
        closeKeys();
        keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF0141E1B);
        g.setCornerRadius(dp(24));
        keys.setBackground(g);
        keys.setPadding(dp(6), dp(6), dp(6), dp(6));
        String[][] ks = {{"more", "زد مرة"}, {"skip", "تجاوز"}, {"stop", "إيقاف"}};
        for (String[] k : ks) {
            TextView b = new TextView(this);
            b.setText(k[1]);
            b.setTextSize(15);
            b.setTextColor(k[0].equals("stop") ? 0xFFE8A29A : Color.WHITE);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(14), dp(10), dp(14), dp(10));
            b.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                closeKeys();
                MainActivity.key(k[0]);
            });
            keys.addView(b);
        }
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        Point s = screen();
        p.x = Math.max(dp(8), Math.min(bp.x - dp(80), s.x - dp(270)));
        p.y = bp.y + dp(110);
        try { wm.addView(keys, p); } catch (Exception e) { keys = null; return; }
        main.removeCallbacks(hideKeys);
        main.postDelayed(hideKeys, 6000);
    }

    private void closeKeys() {
        main.removeCallbacks(hideKeys);
        if (keys != null) { try { wm.removeView(keys); } catch (Exception ignored) { } keys = null; }
    }

    private class Touch implements View.OnTouchListener {
        float dx0, dy0; int x0, y0; boolean drag, longDone, near;
        final Runnable longPress = () -> { longDone = true; if (ring != null) ring.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); openKeys(); };

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dx0 = e.getRawX(); dy0 = e.getRawY(); x0 = bp.x; y0 = bp.y;
                    drag = false; longDone = false; near = false;
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80);
                    main.postDelayed(longPress, 500);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float mx = e.getRawX() - dx0, my = e.getRawY() - dy0;
                    if (!drag && Math.hypot(mx, my) > dp(10)) {
                        drag = true; main.removeCallbacks(longPress); closeKeys(); showTrash();
                        v.animate().scaleX(1).scaleY(1).setDuration(80);
                    }
                    if (drag && box != null) {
                        bp.x = x0 + (int) mx; bp.y = y0 + (int) my;
                        try { wm.updateViewLayout(box, bp); } catch (Exception ignored) { }
                        boolean n = nearTrash();
                        if (n != near) {
                            near = n;
                            if (trash != null) trash.animate().scaleX(n ? 1.3f : 1f).scaleY(n ? 1.3f : 1f).setDuration(120);
                            if (n) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress);
                    v.animate().scaleX(1).scaleY(1).setDuration(80);
                    if (drag) {
                        if (nearTrash()) { hideBubble(); MainActivity.key("stop"); stopSelf(); return true; }
                        hideTrash(); snap();
                    } else if (!longDone && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        openApp();
                    }
                    return true;
            }
            return false;
        }
    }
}
