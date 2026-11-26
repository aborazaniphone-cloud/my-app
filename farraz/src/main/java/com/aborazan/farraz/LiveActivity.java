package com.aborazan.farraz;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;

/**
 * Live sorting: the phone sits on a stand above the paper, the worker spreads a batch under it,
 * and the screen circles every bad piece a few times a second. When none are left it says the batch
 * is clean and buzzes once.
 */
public class LiveActivity extends Activity {

    private static final int REQ_PERM = 7;
    private static final int ANALYSE_W = 480;        // analysis width (fast enough for ~4 looks a second)
    private static final long EVERY_MS = 220;

    private TextureView tv;
    private Overlay overlay;
    private TextView counter, hint;
    private Button goodBtn, darkBtn, paleBtn, pauseBtn, torchBtn;
    private FrameLayout stage;

    private SharedPreferences sp;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CaptureRequest.Builder req;
    private Size size;
    private boolean hasFlash, torch, paused, busy;
    private HandlerThread camThread, workThread;
    private Handler camH, workH;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile Analyzer.Result last;
    private int mode;               // next tap teaches: 1 good, 2 dark, 3 pale
    private int cleanFrames, lastBad = -1;
    private boolean announcedClean;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("farraz", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(0xFF000000);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        counter = Ui.tv(this, "⏳ أشغّل الكاميرا…", 24, Ui.WHITE, true);
        counter.setGravity(Gravity.CENTER);
        counter.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        counter.setPadding(Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 4));
        root.addView(counter);
        hint = Ui.tv(this, "حط الجوال فوق الورقة، وافرد الدفعة تحته", 13, 0xFFCFC6B3, false);
        hint.setGravity(Gravity.CENTER);
        hint.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        hint.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), Ui.dp(this, 8));
        root.addView(hint);

        stage = new FrameLayout(this);
        tv = new TextureView(this);
        overlay = new Overlay(this);
        stage.addView(tv);
        stage.addView(overlay);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(0xFF1A1510);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 10));
        goodBtn = Ui.button(this, "🟢 علّم زين", Ui.PALE, Ui.INK, v -> setMode(1));
        darkBtn = Ui.button(this, "🔴 علّم أسود", Ui.PALE, Ui.INK, v -> setMode(2));
        paleBtn = Ui.button(this, "🟡 علّم أبيض", Ui.PALE, Ui.INK, v -> setMode(3));
        bar.addView(Ui.row(this, goodBtn, darkBtn, paleBtn));
        pauseBtn = Ui.button(this, "⏸ وقّف", Ui.BROWN2, Ui.WHITE, v -> {
            paused = !paused;
            pauseBtn.setText(paused ? "▶ كمّل" : "⏸ وقّف");
        });
        torchBtn = Ui.button(this, "🔦 الفلاش", Ui.BROWN2, Ui.WHITE, v -> toggleTorch());
        Button back = Ui.button(this, "↩ رجوع", Ui.BROWN, Ui.WHITE, v -> finish());
        bar.addView(Ui.row(this, pauseBtn, torchBtn, back));
        root.addView(bar);
        setContentView(root);

        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });
        overlay.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) onTap(e.getX(), e.getY());
            return true;
        });
    }

    // ---------------- lifecycle ----------------
    @Override protected void onResume() {
        super.onResume();
        camThread = new HandlerThread("cam"); camThread.start(); camH = new Handler(camThread.getLooper());
        workThread = new HandlerThread("sort"); workThread.start(); workH = new Handler(workThread.getLooper());
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM);
        } else if (tv.isAvailable()) {
            openCamera();
        }
        ui.postDelayed(loop, 600);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(loop);
        closeCamera();
        if (camThread != null) camThread.quitSafely();
        if (workThread != null) workThread.quitSafely();
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r != REQ_PERM) return;
        if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) { if (tv.isAvailable()) openCamera(); }
        else { toast("لازم تسمح للكاميرا عشان الفرز المباشر"); finish(); }
    }

    // ---------------- camera ----------------
    private void openCamera() {
        if (device != null || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            CameraManager cm = getSystemService(CameraManager.class);
            String id = null;
            CameraCharacteristics ch = null;
            for (String c : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(c);
                Integer f = cc.get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraCharacteristics.LENS_FACING_BACK) { id = c; ch = cc; break; }
            }
            if (id == null) { toast("ما لقيت الكاميرا الخلفية"); return; }
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            size = pickSize(map.getOutputSizes(SurfaceTexture.class));
            Boolean fl = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            hasFlash = fl != null && fl;
            torchBtn.setEnabled(hasFlash);
            torchBtn.setAlpha(hasFlash ? 1f : 0.4f);
            fitStage();
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { device = d; startPreview(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); device = null; }
                @Override public void onError(CameraDevice d, int e) {
                    d.close(); device = null;
                    ui.post(() -> toast("الكاميرا مشغولة أو صار خطأ (" + e + ")"));
                }
            }, camH);
        } catch (Exception e) {
            toast("ما قدرت أفتح الكاميرا: " + e.getMessage());
        }
    }

    /** A 4:3 size around 1280×960, so the preview isn't stretched and stays light. */
    private static Size pickSize(Size[] all) {
        Size best = null;
        for (Size s : all) {
            int w = Math.max(s.getWidth(), s.getHeight()), h = Math.min(s.getWidth(), s.getHeight());
            if (w * 3 != h * 4 || w > 1600) continue;
            if (best == null || w * h > best.getWidth() * best.getHeight()) best = s;
        }
        return best != null ? best : all[0];
    }

    /** Size the preview to the camera's shape (portrait), centred. */
    private void fitStage() {
        stage.post(() -> {
            int sw = stage.getWidth(), sh = stage.getHeight();
            if (sw == 0 || size == null) return;
            float ratio = Math.max(size.getWidth(), size.getHeight()) / (float) Math.min(size.getWidth(), size.getHeight());
            int w = sw, h = (int) (sw * ratio);
            if (h > sh) { h = sh; w = (int) (sh / ratio); }
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
            tv.setLayoutParams(p);
            overlay.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        });
    }

    private void startPreview() {
        try {
            SurfaceTexture st = tv.getSurfaceTexture();
            if (st == null || device == null) return;
            st.setDefaultBufferSize(size.getWidth(), size.getHeight());
            Surface s = new Surface(st);
            req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(s);
            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            req.set(CaptureRequest.FLASH_MODE, torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            device.createCaptureSession(Collections.singletonList(s), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession c) {
                    if (device == null) return;
                    session = c;
                    try { c.setRepeatingRequest(req.build(), null, camH); } catch (Exception ignored) {}
                }
                @Override public void onConfigureFailed(CameraCaptureSession c) { ui.post(() -> toast("ما اشتغلت الكاميرا")); }
            }, camH);
        } catch (Exception e) {
            ui.post(() -> toast("ما اشتغلت الكاميرا: " + e.getMessage()));
        }
    }

    private void toggleTorch() {
        if (!hasFlash || session == null || req == null) return;
        torch = !torch;
        req.set(CaptureRequest.FLASH_MODE, torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        try { session.setRepeatingRequest(req.build(), null, camH); } catch (Exception ignored) {}
        torchBtn.setText(torch ? "🔦 طفّه" : "🔦 الفلاش");
    }

    private void closeCamera() {
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        session = null; device = null;
    }

    // ---------------- sorting loop ----------------
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            ui.postDelayed(this, EVERY_MS);
            if (paused || busy || session == null || !tv.isAvailable() || tv.getWidth() == 0) return;
            int w = ANALYSE_W, h = Math.round(ANALYSE_W * tv.getHeight() / (float) tv.getWidth());
            Bitmap frame;
            try { frame = tv.getBitmap(w, h); } catch (Exception e) { return; }
            if (frame == null) return;
            busy = true;
            final float[][] c = Calib.cents(sp);
            final float strict = Calib.strict(sp);
            workH.post(() -> {
                Analyzer.Result r = null;
                try { r = Analyzer.run(frame, null, c, strict); } catch (Throwable ignored) {}
                Analyzer.Result fr = r;
                ui.post(() -> {
                    busy = false;
                    if (fr != null) show(fr);
                });
            });
        }
    };

    private void show(Analyzer.Result r) {
        last = r;
        overlay.set(r);
        int bad = r.cDark + r.cPale, all = bad + r.cGood;
        if (all == 0 && r.clumps == 0) {
            counter.setText("حط الدفعة تحت الكاميرا");
            counter.setTextColor(Ui.WHITE);
            hint.setText("على ورقة بيضا، والقطع متفرقة");
            cleanFrames = 0; announcedClean = false; lastBad = -1;
            return;
        }
        if (bad > 0) {
            counter.setText("باقي " + bad + " رديئة  (🔴 " + r.cDark + "  🟡 " + r.cPale + ")");
            counter.setTextColor(0xFFFF6B5A);
            cleanFrames = 0; announcedClean = false;
        } else if (r.clumps > 0) {
            counter.setText("فرّق القطع المتلاصقة ⚪");
            counter.setTextColor(0xFFDDDDDD);
            cleanFrames = 0;
        } else {
            cleanFrames++;
            counter.setText(cleanFrames >= 3 ? "✓ نظيفة — " + all + " قطعة زينة" : "…أتأكد");
            counter.setTextColor(0xFF5BE08A);
            if (cleanFrames >= 3 && !announcedClean) { announcedClean = true; buzz(); }
        }
        hint.setText(r.clumps > 0 ? r.clumps + " كتلة متلاصقة ما انحسبت (دائرة رمادية)" : "زين " + r.cGood + " · أسود " + r.cDark + " · أبيض " + r.cPale);
        lastBad = bad;
    }

    private void buzz() {
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {}
    }

    // ---------------- teaching ----------------
    private void setMode(int m) {
        mode = mode == m ? 0 : m;
        goodBtn.setBackground(Ui.round(this, mode == 1 ? 0xFFBFE6CC : Ui.PALE, 12));
        darkBtn.setBackground(Ui.round(this, mode == 2 ? 0xFFF3C2BA : Ui.PALE, 12));
        paleBtn.setBackground(Ui.round(this, mode == 3 ? 0xFFF6E3A6 : Ui.PALE, 12));
        if (mode != 0) hint.setText("👆 اضغط على القطعة في الشاشة");
    }

    private void onTap(float x, float y) {
        Analyzer.Result r = last;
        if (r == null || overlay.getWidth() == 0) return;
        int ix = (int) (x * r.w / overlay.getWidth()), iy = (int) (y * r.h / overlay.getHeight());
        if (mode != 0) {
            float[] s = Analyzer.sample(r, ix, iy);
            if (s == null) { toast("اضغط على القطعة نفسها"); return; }
            Calib.add(sp, mode, s);
            toast("تمام، تعلّمت لون " + (mode == 1 ? "الزين" : mode == 2 ? "الأسود" : "الأبيض"));
            setMode(mode);
            return;
        }
        int id = Analyzer.pieceNear(r, ix, iy);
        if (id > 0) {
            int cl = r.cls[id];
            toast(cl == Analyzer.CLUMP ? "متلاصقة، فرّقها" : cl == Analyzer.GOOD ? "زينة" : cl == Analyzer.DARK ? "سودا" : "بيضا");
        }
    }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_SHORT).show(); }

    // ---------------- drawing on top of the camera ----------------
    static final class Overlay extends View {
        private Analyzer.Result r;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        Overlay(Context c) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            fill.setStyle(Paint.Style.FILL);
        }

        void set(Analyzer.Result res) { r = res; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (r == null) return;
            float sx = getWidth() / (float) r.w, sy = getHeight() / (float) r.h;
            float sw = Ui.dp(getContext(), 3);
            for (int i = 1; i <= r.n; i++) {
                if (!r.valid[i]) continue;
                int cl = r.cls[i];
                if (cl == Analyzer.GOOD) continue;
                float cx = (r.minX[i] + r.maxX[i]) / 2f * sx, cy = (r.minY[i] + r.maxY[i]) / 2f * sy;
                float rad = (Math.max(r.maxX[i] - r.minX[i], r.maxY[i] - r.minY[i]) / 2f + r.trim) * sx + sw * 2;
                if (cl == Analyzer.CLUMP) {
                    p.setColor(0xFFBBBBBB);
                    p.setStrokeWidth(sw * 0.7f);
                    p.setPathEffect(new DashPathEffect(new float[]{sw * 3, sw * 2}, 0));
                    c.drawCircle(cx, cy, rad, p);
                    p.setPathEffect(null);
                    continue;
                }
                int col = cl == Analyzer.DARK ? Analyzer.C_DARK : Analyzer.C_PALE;
                fill.setColor((col & 0x00FFFFFF) | 0x33000000);
                c.drawCircle(cx, cy, rad, fill);
                p.setColor(col);
                p.setStrokeWidth(sw);
                c.drawCircle(cx, cy, rad, p);
            }
        }
    }
}
