package com.bubble.volume;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class BubbleService extends Service {

    private static final String CHANNEL = "bubble";
    private static final String ACTION_STOP = "com.bubble.volume.STOP";
    private static final int MAX_GAIN_MB = 2000; // +20 dB at 100%

    private WindowManager wm;
    private WindowManager.LayoutParams params;
    private LinearLayout root;
    private LinearLayout panel;
    private TextView boostLabel;
    private TextView volumeLabel;
    private AudioManager audio;
    private LoudnessEnhancer enhancer;
    private SharedPreferences prefs;
    private int boost;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("bubble", MODE_PRIVATE);
        boost = prefs.getInt("boost", 40);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        goForeground();
        setupEnhancer();
        showBubble();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "فقاعة الصوت", NotificationManager.IMPORTANCE_MIN));

        Intent stop = new Intent(this, BubbleService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 0, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("فقاعة الصوت شغّالة")
                .setContentText("اضغط إيقاف لإخفاء الفقاعة")
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "إيقاف", stopPi).build())
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    private void setupEnhancer() {
        try {
            // Session 0 = global output mix, so it boosts YouTube and every other app.
            enhancer = new LoudnessEnhancer(0);
            applyBoost();
        } catch (Throwable t) {
            enhancer = null;
            Toast.makeText(this, "جهازك ما سمح بالتقوية، أزرار الصوت بتشتغل عادي",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void applyBoost() {
        if (enhancer == null) return;
        try {
            enhancer.setTargetGain(boost * MAX_GAIN_MB / 100);
            enhancer.setEnabled(boost > 0);
        } catch (Throwable ignored) {
        }
    }

    private void showBubble() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView bubble = new TextView(this);
        bubble.setText("🔊");
        bubble.setTextSize(26);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.argb(220, 25, 118, 210));
        circle.setStroke(dp(2), Color.WHITE);
        bubble.setBackground(circle);
        root.addView(bubble, new LinearLayout.LayoutParams(dp(60), dp(60)));

        panel = buildPanel();
        panel.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(250),
                LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(6);
        root.addView(panel, plp);

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs.getInt("x", dp(16));
        params.y = prefs.getInt("y", dp(200));

        bubble.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float touchX, touchY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - touchX);
                        int dy = (int) (e.getRawY() - touchY);
                        if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) moved = true;
                        if (moved) {
                            params.x = startX + dx;
                            params.y = startY + dy;
                            wm.updateViewLayout(root, params);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            prefs.edit().putInt("x", params.x).putInt("y", params.y).apply();
                        } else {
                            togglePanel();
                        }
                        return true;
                }
                return false;
            }
        });

        wm.addView(root, params);
    }

    private LinearLayout buildPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        p.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(235, 30, 30, 30));
        bg.setCornerRadius(dp(18));
        p.setBackground(bg);

        boostLabel = new TextView(this);
        boostLabel.setTextColor(Color.WHITE);
        boostLabel.setTextSize(16);
        boostLabel.setGravity(Gravity.CENTER);
        p.addView(boostLabel);

        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(boost);
        bar.setPadding(dp(8), dp(12), dp(8), dp(12));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                boost = value;
                updateLabels();
                applyBoost();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putInt("boost", boost).apply();
            }
        });
        p.addView(bar);

        volumeLabel = new TextView(this);
        volumeLabel.setTextColor(Color.LTGRAY);
        volumeLabel.setTextSize(14);
        volumeLabel.setGravity(Gravity.CENTER);
        p.addView(volumeLabel);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.addView(roundButton("−", Color.rgb(80, 80, 80), v -> changeVolume(AudioManager.ADJUST_LOWER)));
        row.addView(roundButton("+", Color.rgb(25, 118, 210), v -> changeVolume(AudioManager.ADJUST_RAISE)));
        row.addView(roundButton("✕", Color.rgb(198, 40, 40), v -> stopSelf()));
        p.addView(row);

        updateLabels();
        return p;
    }

    private Button roundButton(String text, int color, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(20);
        b.setTextColor(Color.WHITE);
        b.setPadding(0, 0, 0, 0);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(52));
        lp.setMargins(dp(8), dp(10), dp(8), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private void changeVolume(int direction) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0);
        updateLabels();
    }

    private void updateLabels() {
        String extra = enhancer == null ? " (غير مدعومة)" : "";
        boostLabel.setText("التقوية: +" + boost + "%" + extra);
        int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        volumeLabel.setText("صوت الجوال: " + cur + " / " + max);
    }

    private void togglePanel() {
        if (panel.getVisibility() == View.VISIBLE) {
            panel.setVisibility(View.GONE);
        } else {
            updateLabels();
            panel.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onDestroy() {
        if (root != null && wm != null) {
            try {
                wm.removeView(root);
            } catch (Throwable ignored) {
            }
        }
        if (enhancer != null) {
            try {
                enhancer.setEnabled(false);
                enhancer.release();
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
