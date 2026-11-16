package com.aborazan.myapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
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
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.ByteBuffer;

/**
 * Keeps a floating bubble on screen. Tapping it grabs the current screen
 * (through one long-lived MediaProjection virtual display) and opens the
 * crop overlay.
 */
public class BubbleService extends Service {
    static final String ACTION_START = "start";
    static final String ACTION_STOP = "stop";
    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    private static final String CHANNEL = "bubble";

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private float density;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread imageThread;
    private final Object lock = new Object();
    private Image latest;
    private long latestTime;

    private TextView bubble;
    private WindowManager.LayoutParams bubbleParams;
    private CropOverlay overlay;
    private boolean busy = false;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        density = getResources().getDisplayMetrics().density;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);

        int code = intent.getIntExtra(EXTRA_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        releaseCapture();
        try {
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            projection = m.getMediaProjection(code, data);
        } catch (Exception e) {
            projection = null;
        }
        if (projection == null) {
            toast("ما قدرت أشغّل تصوير الشاشة");
            stopSelf();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { main.post(BubbleService.this::stopSelf); }
        }, main);
        setupCapture();
        showBubble();
        return START_NOT_STICKY;
    }

    // ---------- screen capture ----------

    private Rect screenBounds() {
        return wm.getMaximumWindowMetrics().getBounds();
    }

    private void setupCapture() {
        Rect b = screenBounds();
        int w = b.width(), h = b.height();
        imageThread = new HandlerThread("frames");
        imageThread.start();
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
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
        display = projection.createVirtualDisplay("laqta", w, h,
                getResources().getDisplayMetrics().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, null);
    }

    private Bitmap grabFrame() {
        synchronized (lock) {
            if (latest == null) return null;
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
        }
    }

    private void releaseCapture() {
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        synchronized (lock) { if (latest != null) { latest.close(); latest = null; } }
        if (imageThread != null) { imageThread.quitSafely(); imageThread = null; }
        if (projection != null) { projection.stop(); projection = null; }
    }

    // ---------- bubble ----------

    private void showBubble() {
        if (bubble != null) return;
        int size = (int) (56 * density);
        bubble = new TextView(this);
        bubble.setText("✂");
        bubble.setTextSize(24);
        bubble.setTextColor(Color.WHITE);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Color.parseColor("#E61F3B2D"));
        g.setStroke((int) (2.5f * density), Color.parseColor("#C9A24A"));
        bubble.setBackground(g);
        bubble.setElevation(8 * density);

        if (bubbleParams == null) {
            bubbleParams = new WindowManager.LayoutParams(size, size,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            bubbleParams.gravity = Gravity.TOP | Gravity.START;
            bubbleParams.x = (int) (12 * density);
            bubbleParams.y = (int) (220 * density);
        }
        bubble.setOnTouchListener(new BubbleTouch());
        wm.addView(bubble, bubbleParams);
    }

    private void hideBubble() {
        if (bubble != null) { wm.removeView(bubble); bubble = null; }
    }

    private class BubbleTouch implements View.OnTouchListener {
        float downX, downY; int startX, startY; boolean moved, longFired;
        final Runnable longPress = () -> {
            longFired = true;
            toast("تم إغلاق لقطة");
            stopSelf();
        };

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startX = bubbleParams.x; startY = bubbleParams.y;
                    moved = false; longFired = false;
                    main.postDelayed(longPress, 800);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moved && Math.hypot(dx, dy) > 10 * density) {
                        moved = true;
                        main.removeCallbacks(longPress);
                    }
                    if (moved && bubble != null) {
                        bubbleParams.x = startX + (int) dx;
                        bubbleParams.y = startY + (int) dy;
                        wm.updateViewLayout(bubble, bubbleParams);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    main.removeCallbacks(longPress);
                    if (!moved && !longFired) onBubbleTap();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress);
                    return true;
            }
            return false;
        }
    }

    private void onBubbleTap() {
        if (busy || projection == null) return;
        busy = true;
        hideBubble();
        final long tapTime = SystemClock.uptimeMillis();
        // wait for a fresh frame that no longer contains the bubble
        main.postDelayed(new Runnable() {
            int tries = 0;
            @Override public void run() {
                long t;
                synchronized (lock) { t = latestTime; }
                if (t < tapTime + 50 && tries++ < 6) { main.postDelayed(this, 80); return; }
                Bitmap shot = grabFrame();
                if (shot == null) {
                    toast("ما قدرت ألتقط الشاشة، جرّب مرة ثانية");
                    finishCrop();
                    return;
                }
                overlay = new CropOverlay(BubbleService.this, wm, shot, new CropOverlay.Listener() {
                    @Override public void onSave(Bitmap crop) { save(crop, false); finishCrop(); }
                    @Override public void onShare(Bitmap crop) { save(crop, true); finishCrop(); }
                    @Override public void onCancel() { finishCrop(); }
                });
                overlay.show();
            }
        }, 220);
    }

    private void finishCrop() {
        if (overlay != null) { overlay.dismiss(); overlay = null; }
        busy = false;
        if (projection != null) showBubble();
    }

    // ---------- saving ----------

    private void save(Bitmap bmp, boolean share) {
        try {
            ContentValues v = new ContentValues();
            String name = "laqta_" + System.currentTimeMillis() + ".png";
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Laqta");
            v.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("insert failed");
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            v.clear();
            v.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(uri, v, null, null);

            if (share) {
                Intent send = new Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(send, "مشاركة الصورة")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(chooser);
            } else {
                toast("انحفظت في الصور ✅ (Pictures/Laqta)");
            }
        } catch (Exception e) {
            toast("صار خطأ في الحفظ");
        }
    }

    // ---------- misc ----------

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "فقاعة لقطة",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, BubbleService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("لقطة شغالة")
                .setContentText("اضغط الفقاعة عشان تقص جزء من الشاشة")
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
        main.removeCallbacksAndMessages(null);
        if (overlay != null) { overlay.dismiss(); overlay = null; }
        hideBubble();
        releaseCapture();
        super.onDestroy();
    }
}
