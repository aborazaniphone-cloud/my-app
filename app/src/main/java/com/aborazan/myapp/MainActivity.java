package com.aborazan.myapp;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Setup screen: permissions checklist + start/stop the bubble. */
public class MainActivity extends Activity {
    private LinearLayout checks;
    private TextView mainBtn;
    private boolean startAfterOverlay = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = Ui.dp(this, 22);
        root.setPadding(pad, Ui.dp(this, 36), pad, pad);
        sv.addView(root);

        TextView logo = Ui.text(this, "✦", 46, Ui.GOLD, true);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo, new LinearLayout.LayoutParams(-1, -2));
        TextView title = Ui.text(this, "لقطة", 38, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = Ui.text(this, "ردودك الجاهزة، وحافظتك، وقص الشاشة\nفي فقاعة وحدة فوق كل التطبيقات", 16, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(0, 1.25f);
        sub.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 22));
        root.addView(sub, new LinearLayout.LayoutParams(-1, -2));

        mainBtn = Ui.button(this, "", Ui.GOLD, Ui.DARK, v -> toggle());
        mainBtn.setTextSize(19);
        mainBtn.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        root.addView(mainBtn, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("الصلاحيات"));
        checks = new LinearLayout(this);
        checks.setOrientation(LinearLayout.VERTICAL);
        root.addView(checks);

        root.addView(section("طريقة الاستخدام"));
        String[][] how = {
                {"👆", "ضغطة على الفقاعة", "تفتح الردود الجاهزة والحافظة"},
                {"✋", "ضغطة مطوّلة", "تقص جزء من الشاشة على طول"},
                {"↕️", "اسحبها", "لأي مكان، ولو رميتها على ✕ تحت تنقفل"},
                {"📋", "الحافظة", "انسخ أي نص، وأول ما تفتح الفقاعة ينحفظ تلقائياً"},
                {"✍️", "حدّد أي نص", "واختر \"حفظ في لقطة\" من القائمة"},
                {"{ }", "خانات في الرد", "اكتب {الاسم} أو {السعر}، وتعبّيها وقت الإرسال"},
        };
        LinearLayout howBox = new LinearLayout(this);
        howBox.setOrientation(LinearLayout.VERTICAL);
        howBox.setBackground(Ui.round(this, Ui.SURF, 18));
        howBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        for (String[] h : how) howBox.addView(infoRow(h[0], h[1], h[2]));
        root.addView(howBox);

        setContentView(sv);
    }

    private TextView section(String s) {
        TextView t = Ui.text(this, s, 15, Ui.GOLD, true);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 26), 0, Ui.dp(this, 10));
        return t;
    }

    private View infoRow(String icon, String title, String desc) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        TextView i = Ui.text(this, icon, 20, Ui.TEXT, false);
        i.setGravity(Gravity.CENTER);
        r.addView(i, new LinearLayout.LayoutParams(Ui.dp(this, 40), -2));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(Ui.dp(this, 10), 0, 0, 0);
        tx.addView(Ui.text(this, title, 16, Ui.TEXT, true));
        TextView d = Ui.text(this, desc, 14, Ui.MUTED, false);
        tx.addView(d);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    private View checkRow(String title, String desc, boolean ok, boolean optional, Runnable fix) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.round(this, Ui.SURF, 18));
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(Ui.text(this, title + (optional ? "  (اختياري)" : ""), 16, Ui.TEXT, true));
        TextView d = Ui.text(this, desc, 13, Ui.MUTED, false);
        d.setLineSpacing(0, 1.15f);
        d.setPadding(0, Ui.dp(this, 3), 0, 0);
        tx.addView(d);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        TextView b;
        if (ok) {
            b = Ui.text(this, "✓ مفعّل", 14, 0xFF8FD19E, true);
            b.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 4), 0);
        } else {
            b = Ui.button(this, "تفعيل", Ui.GOLD, Ui.DARK, v -> fix.run());
            b.setTextSize(14);
        }
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMarginStart(Ui.dp(this, 10));
        r.addView(b, bp);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = Ui.dp(this, 8);
        r.setLayoutParams(p);
        return r;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        if (startAfterOverlay && Settings.canDrawOverlays(this)) {
            startAfterOverlay = false;
            toggle();
        }
    }

    private void refresh() {
        boolean overlay = Settings.canDrawOverlays(this);
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        boolean a11y = a11yOn();

        checks.removeAllViews();
        checks.addView(checkRow("الظهور فوق التطبيقات",
                "عشان الفقاعة تطلع فوق واتساب وكروم وغيرها.\nإذا طلع لك \"إعداد مقيّد\": من معلومات التطبيق اضغط ⋮ ثم \"السماح بالإعدادات المقيدة\".",
                overlay, false, this::openOverlaySettings));
        checks.addView(checkRow("الكتابة التلقائية",
                "تخلي الرد ينكتب في خانة الكتابة على طول بدل النسخ واللصق. من القائمة اختر \"لقطة: الكتابة التلقائية\" وفعّله.",
                a11y, true, () -> {
                    Toast.makeText(this, "اختر \"لقطة: الكتابة التلقائية\" وفعّله", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                }));
        if (Build.VERSION.SDK_INT >= 33) {
            checks.addView(checkRow("الإشعارات",
                    "إشعار صغير يبيّن إن لقطة شغالة، ومنه توقفها.",
                    notif, true, () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5)));
        }

        boolean on = BubbleService.running;
        mainBtn.setText(on ? "■  إيقاف الفقاعة" : "▶  تشغيل الفقاعة");
        mainBtn.setTextColor(on ? Ui.TEXT : Ui.DARK);
        mainBtn.setBackground(Ui.pressable(this, on ? Ui.SURF2 : Ui.GOLD, 18));
    }

    private boolean a11yOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private void openOverlaySettings() {
        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
    }

    private void toggle() {
        if (BubbleService.running) {
            startService(new Intent(this, BubbleService.class).setAction(BubbleService.ACTION_STOP));
            mainBtn.postDelayed(this::refresh, 300);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "فعّل \"الظهور فوق التطبيقات\" لـ لقطة وارجع", Toast.LENGTH_LONG).show();
            startAfterOverlay = true;
            openOverlaySettings();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4);
            return;
        }
        startBubble();
    }

    private void startBubble() {
        startForegroundService(new Intent(this, BubbleService.class).setAction(BubbleService.ACTION_START));
        Toast.makeText(this, "الفقاعة شغالة ✦", Toast.LENGTH_SHORT).show();
        mainBtn.postDelayed(() -> moveTaskToBack(true), 400);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        refresh();
        if (requestCode == 4) startBubble();
    }
}
