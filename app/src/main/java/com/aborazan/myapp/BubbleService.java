package com.aborazan.myapp;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.ByteBuffer;

/** Floating bubble + tools panel + on-demand screen capture. */
public class BubbleService extends Service implements Panel.Host {
    static final String ACTION_START = "start";
    static final String ACTION_STOP = "stop";
    static final String ACTION_CAPTURE_OK = "capture_ok";
    static final String ACTION_CAPTURE_NO = "capture_no";
    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    private static final String CHANNEL = "bubble";

    static boolean running = false;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;

    // capture
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread imageThread;
    private final Object lock = new Object();
    private Image latest;
    private long latestTime;
    private long hiddenAt;

    // ui
    private TextView bubble;
    private WindowManager.LayoutParams bp;
    private TextView trash;
    private Panel panel;
    private CropOverlay overlay;
    private boolean busy = false;
    private final Runnable fade = () -> { if (bubble != null) bubble.animate().alpha(0.55f).setDuration(300); };

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        running = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(a)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_CAPTURE_OK.equals(a)) {
            onCaptureGranted(intent.getIntExtra(EXTRA_CODE, 0), intent.getParcelableExtra(EXTRA_DATA));
            return START_NOT_STICKY;
        }
        if (ACTION_CAPTURE_NO.equals(a)) {
            busy = false;
            showBubble();
            toast("لازم توافق على تصوير الشاشة عشان القص يشتغل");
            return START_NOT_STICKY;
        }
        goForeground(projection != null);
        showBubble();
        return START_NOT_STICKY;
    }

    private void goForeground(boolean withCapture) {
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                int t = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
                if (withCapture) t |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
                startForeground(1, n, t);
            } else if (withCapture) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            startForeground(1, n);
        }
    }

    // ---------- bubble ----------

    private void showBubble() {
        if (bubble != null || panel != null || busy) return;
        int size = Ui.dp(this, 58);
        bubble = new TextView(this);
        bubble.setText("✦");
        bubble.setTextSize(26);
        bubble.setTextColor(Ui.GOLD);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xF01F3B2D);
        g.setStroke(Ui.dp(this, 2.5f), Ui.GOLD);
        bubble.setBackground(g);
        bubble.setElevation(Ui.dp(this, 8));

        if (bp == null) {
            Point s = Ui.screen(this);
            bp = new WindowManager.LayoutParams(size, size,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            bp.gravity = Gravity.TOP | Gravity.START;
            bp.x = s.x - size - Ui.dp(this, 6);
            bp.y = (int) (s.y * 0.35f);
        }
        bubble.setOnTouchListener(new BubbleTouch());
        bubble.setScaleX(0.3f); bubble.setScaleY(0.3f); bubble.setAlpha(0f);
        wm.addView(bubble, bp);
        bubble.animate().scaleX(1).scaleY(1).alpha(1).setDuration(220).setInterpolator(new DecelerateInterpolator());
        main.removeCallbacks(fade);
        main.postDelayed(fade, 3000);
    }

    private void hideBubble() {
        main.removeCallbacks(fade);
        if (bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        }
        hideTrash();
    }

    private void showTrash() {
        if (trash != null) return;
        int size = Ui.dp(this, 64);
        trash = new TextView(this);
        trash.setText("✕");
        trash.setTextSize(26);
        trash.setTextColor(Color.WHITE);
        trash.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xCC000000);
        g.setStroke(Ui.dp(this, 2), 0x88FFFFFF);
        trash.setBackground(g);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        Point s = Ui.screen(this);
        p.x = (s.x - size) / 2;
        p.y = s.y - size - Ui.dp(this, 70);
        trash.setAlpha(0f);
        wm.addView(trash, p);
        trash.animate().alpha(1).setDuration(150);
    }

    private void hideTrash() {
        if (trash != null) {
            try { wm.removeView(trash); } catch (Exception ignored) {}
            trash = null;
        }
    }

    private boolean nearTrash() {
        if (trash == null || bubble == null) return false;
        WindowManager.LayoutParams tp = (WindowManager.LayoutParams) trash.getLayoutParams();
        float tx = tp.x + tp.width / 2f, ty = tp.y + tp.height / 2f;
        float bx = bp.x + bp.width / 2f, by = bp.y + bp.height / 2f;
        return Math.hypot(tx - bx, ty - by) < Ui.dp(this, 80);
    }

    private void snapToEdge() {
        if (bubble == null) return;
        Point s = Ui.screen(this);
        int margin = Ui.dp(this, 6);
        int targetX = (bp.x + bp.width / 2 < s.x / 2) ? margin : s.x - bp.width - margin;
        bp.y = Math.max(Ui.dp(this, 40), Math.min(bp.y, s.y - bp.height - Ui.dp(this, 90)));
        ValueAnimator va = ValueAnimator.ofInt(bp.x, targetX);
        va.setDuration(250);
        va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(an -> {
            if (bubble == null) { an.cancel(); return; }
            bp.x = (int) an.getAnimatedValue();
            try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {}
        });
        va.start();
    }

    private class BubbleTouch implements View.OnTouchListener {
        float downX, downY; int startX, startY; boolean dragging, longFired, wasNear;
        final Runnable longPress = () -> {
            longFired = true;
            if (bubble != null) bubble.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            cropScreen();
        };

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    main.removeCallbacks(fade);
                    v.setAlpha(1f);
                    v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80);
                    downX = e.getRawX(); downY = e.getRawY();
                    startX = bp.x; startY = bp.y;
                    dragging = false; longFired = false; wasNear = false;
                    main.postDelayed(longPress, 550);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) > Ui.dp(BubbleService.this, 10)) {
                        dragging = true;
                        main.removeCallbacks(longPress);
                        v.animate().scaleX(1).scaleY(1).setDuration(80);
                        showTrash();
                    }
                    if (dragging && bubble != null) {
                        bp.x = startX + (int) dx;
                        bp.y = startY + (int) dy;
                        wm.updateViewLayout(bubble, bp);
                        boolean near = nearTrash();
                        if (near != wasNear) {
                            wasNear = near;
                            if (trash != null) trash.animate().scaleX(near ? 1.3f : 1f).scaleY(near ? 1.3f : 1f).setDuration(120);
                            if (near) v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress);
                    v.animate().scaleX(1).scaleY(1).setDuration(80);
                    if (dragging) {
                        if (nearTrash()) {
                            hideBubble();
                            toast("انقفلت لقطة. تقدر تشغّلها من التطبيق");
                            stopSelf();
                            return true;
                        }
                        hideTrash();
                        snapToEdge();
                    } else if (!longFired && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        main.post(BubbleService.this::openPanel);
                    }
                    main.postDelayed(fade, 3000);
                    return true;
            }
            return false;
        }
    }

    // ---------- panel ----------

    private void openPanel() {
        if (panel != null || busy) return;
        hideBubble();
        panel = new Panel(this, wm, this);
        try {
            panel.show();
        } catch (Exception e) {
            panel = null;
            showBubble();
        }
    }

    @Override
    public void closePanel() {
        if (panel != null) { panel.dismiss(); panel = null; }
        main.postDelayed(this::showBubble, 120);
    }

    @Override
    public void insertText(String text) {
        if (panel != null) { panel.dismiss(); panel = null; }
        Inserter.insert(this, text);
        main.postDelayed(this::showBubble, 500);
    }

    // ---------- crop ----------

    @Override
    public void cropScreen() {
        if (busy) return;
        busy = true;
        if (panel != null) { panel.dismiss(); panel = null; }
        hideBubble();
        hiddenAt = SystemClock.uptimeMillis();
        if (projection == null) {
            try {
                startActivity(new Intent(this, CaptureActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Exception e) {
                busy = false;
                showBubble();
            }
            return;
        }
        main.postDelayed(this::grabAndShow, 300);
    }

    private void onCaptureGranted(int code, Intent data) {
        goForeground(true);
        try {
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            projection = m.getMediaProjection(code, data);
        } catch (Exception e) {
            projection = null;
        }
        if (projection == null) {
            busy = false;
            goForeground(false);
            showBubble();
            toast("ما قدرت أشغّل تصوير الشاشة");
            return;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                main.post(() -> {
                    releaseCapture();
                    goForeground(false);
                });
            }
        }, main);
        setupCapture();
        hiddenAt = SystemClock.uptimeMillis() + 250; // let the permission dialog fade out
        main.postDelayed(this::grabAndShow, 550);
    }

    private void setupCapture() {
        Point s = Ui.screen(this);
        imageThread = new HandlerThread("frames");
        imageThread.start();
        reader = ImageReader.newInstance(s.x, s.y, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(r -> {
            Image img;
            try { img = r.acquireLatestImage(); } catch (Exception e) { return; }
            if (img == null) return;
            synchronized (lock) {
                if (latest != null) latest.close();
                latest = img;
                latestTime = SystemClock.uptimeMillis();
            }
        }, new Handler(imageThread.getLooper()));
        display = projection.createVirtualDisplay("laqta", s.x, s.y,
                getResources().getDisplayMetrics().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, null);
    }

    private void grabAndShow() {
        new Runnable() {
            int tries = 0;
            @Override public void run() {
                long t;
                synchronized (lock) { t = latestTime; }
                if (t < hiddenAt + 30 && tries++ < 8) { main.postDelayed(this, 80); return; }
                Bitmap shot = grabFrame();
                if (shot == null) {
                    toast("ما قدرت ألتقط الشاشة، جرّب مرة ثانية");
                    finishCrop();
                    return;
                }
                overlay = new CropOverlay(BubbleService.this, wm, shot, new CropOverlay.Listener() {
                    @Override public void onSave(Bitmap crop) { save(crop, 0); finishCrop(); }
                    @Override public void onCopy(Bitmap crop) { save(crop, 1); finishCrop(); }
                    @Override public void onShare(Bitmap crop) { save(crop, 2); finishCrop(); }
                    @Override public void onCancel() { finishCrop(); }
                });
                try {
                    overlay.show();
                } catch (Exception e) {
                    overlay = null;
                    finishCrop();
                }
            }
        }.run();
    }

    private Bitmap grabFrame() {
        synchronized (lock) {
            if (latest == null) return null;
            try {
                Image.Plane p = latest.getPlanes()[0];
                int w = latest.getWidth(), h = latest.getHeight();
                int ps = p.getPixelStride(), rs = p.getRowStride();
                ByteBuffer src = p.getBuffer();
                src.rewind();
                ByteBuffer full = ByteBuffer.allocateDirect(rs * h);
                full.put(src);
                full.rewind();
                Bitmap wide = Bitmap.createBitmap(rs / ps, h, Bitmap.Config.ARGB_8888);
                wide.copyPixelsFromBuffer(full);
                if (wide.getWidth() == w) return wide;
                Bitmap out = Bitmap.createBitmap(wide, 0, 0, w, h);
                wide.recycle();
                return out;
            } catch (Exception e) {
                return null;
            }
        }
    }

    private void finishCrop() {
        if (overlay != null) { overlay.dismiss(); overlay = null; }
        busy = false;
        main.postDelayed(this::showBubble, 150);
    }

    private void releaseCapture() {
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        synchronized (lock) { if (latest != null) { latest.close(); latest = null; } latestTime = 0; }
        if (imageThread != null) { imageThread.quitSafely(); imageThread = null; }
        if (projection != null) { MediaProjection p = projection; projection = null; p.stop(); }
    }

    /** mode: 0 = save, 1 = copy to clipboard, 2 = share */
    private void save(Bitmap bmp, int mode) {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "laqta_" + System.currentTimeMillis() + ".png");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Laqta");
            v.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception();
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            v.clear();
            v.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(uri, v, null, null);

            if (mode == 1) {
                ClipboardManager cm = getSystemService(ClipboardManager.class);
                cm.setPrimaryClip(ClipData.newUri(getContentResolver(), "صورة", uri));
                toast("انسخت الصورة ✓ الصقها في أي محادثة");
            } else if (mode == 2) {
                Intent send = new Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "مشاركة الصورة")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else {
                toast("انحفظت في الاستديو ✅");
            }
        } catch (Exception e) {
            toast("صار خطأ في حفظ الصورة");
        }
    }

    // ---------- misc ----------

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "فقاعة لقطة",
                NotificationManager.IMPORTANCE_MIN));
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, BubbleService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("لقطة شغالة ✦")
                .setContentText("اضغط الفقاعة للردود والحافظة، ومطوّل للقص")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "إيقاف", stop).build())
                .build();
    }

    private void toast(String s) {
        main.post(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        if (panel != null) { panel.dismiss(); panel = null; }
        if (overlay != null) { overlay.dismiss(); overlay = null; }
        hideBubble();
        releaseCapture();
        super.onDestroy();
    }
}
