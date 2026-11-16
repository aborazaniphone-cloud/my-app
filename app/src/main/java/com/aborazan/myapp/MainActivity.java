package com.aborazan.myapp;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Setup screen: asks for the needed permissions, then starts the floating bubble. */
public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 10;
    private static final int REQ_NOTIF = 11;
    private boolean waitingForOverlay = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float d = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#1F3B2D"));
        int pad = (int) (28 * d);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("لقطة");
        title.setTextSize(40);
        title.setTextColor(Color.parseColor("#F3E9D2"));
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView info = new TextView(this);
        info.setText("شغّل الفقاعة، وبتطلع لك دائرة صغيرة فوق أي تطبيق.\n"
                + "اضغطها وحدد بإصبعك الجزء اللي تبيه من الشاشة، "
                + "وبعدها احفظه صورة أو شاركه.\n\n"
                + "• اسحب الفقاعة لأي مكان\n"
                + "• اضغط عليها مطوّل عشان تقفلها\n\n"
                + "لما يسألك أندرويد عن التسجيل اختر: الشاشة بالكامل.");
        info.setTextSize(17);
        info.setTextColor(Color.parseColor("#DDD3BC"));
        info.setGravity(Gravity.CENTER);
        info.setLineSpacing(0, 1.3f);
        info.setPadding(0, (int) (16 * d), 0, (int) (28 * d));
        root.addView(info);

        root.addView(makeButton("تشغيل الفقاعة", "#C9A24A", "#1B1B1B", v -> start()), lp(d));
        root.addView(makeButton("إيقاف", "#2F5543", "#F3E9D2", v -> {
            Intent i = new Intent(this, BubbleService.class).setAction(BubbleService.ACTION_STOP);
            startService(i);
            Toast.makeText(this, "تم الإيقاف", Toast.LENGTH_SHORT).show();
        }), lp(d));

        setContentView(root);
    }

    private LinearLayout.LayoutParams lp(float d) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (56 * d));
        p.topMargin = (int) (12 * d);
        return p;
    }

    private Button makeButton(String text, String bg, String fg, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(19);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fg));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(bg));
        g.setCornerRadius(16 * getResources().getDisplayMetrics().density);
        b.setBackground(g);
        b.setOnClickListener(l);
        return b;
    }

    private void start() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "فعّل \"الظهور فوق التطبيقات\" لـ لقطة ثم ارجع", Toast.LENGTH_LONG).show();
            waitingForOverlay = true;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        askCapture();
    }

    private void askCapture() {
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (waitingForOverlay && Settings.canDrawOverlays(this)) {
            waitingForOverlay = false;
            start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == REQ_NOTIF) askCapture(); // continue even if refused
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "لازم توافق على تصوير الشاشة عشان تشتغل الفقاعة", Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent(this, BubbleService.class)
                .setAction(BubbleService.ACTION_START)
                .putExtra(BubbleService.EXTRA_CODE, resultCode)
                .putExtra(BubbleService.EXTRA_DATA, data);
        startForegroundService(i);
        Toast.makeText(this, "الفقاعة شغالة ✂", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }
}
