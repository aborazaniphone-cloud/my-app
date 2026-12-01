package com.aborazan.salla;

import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/** 📊 the report screen: today / yesterday / 7 days / this month, send it on WhatsApp, the evening notification's time. */
public class ReportActivity extends Activity {

    private TextView body;
    private String text = "";
    private final Button[] tabs = new Button[4];

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "📊 التقرير", 24, WHITE, true));
        header.addView(tv(this, "كل طلب مرّ على التطبيق — يتحسب من بعد تحديث 17.2", 13, MINT, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = { "اليوم", "أمس", "7 أيام", "الشهر" };
        for (int i = 0; i < 4; i++) {
            final int k = i;
            tabs[i] = button(this, names[i], PALE, INK, v -> show(k));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
            lp.setMargins(dp(this, 3), 0, dp(this, 3), 0);
            row.addView(tabs[i], lp);
        }
        col.addView(row);

        LinearLayout card = card(this);
        body = tv(this, "", 16, INK, false);
        body.setTextIsSelectable(true);
        card.addView(body);
        col.addView(card);

        String staff = Store.staffPhone(this);
        col.addView(button(this, "📤 أرسله واتساب" + (staff.isEmpty() ? "" : " لـ +" + staff), TEAL, WHITE, v -> send()), full(this, 46, 8));
        col.addView(button(this, "📋 نسخ", PALE, INK, v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("report", text));
            Toast.makeText(this, "انسخ التقرير", Toast.LENGTH_SHORT).show();
        }), full(this, 44, 8));

        LinearLayout set = card(this);
        set.addView(tv(this, "🔔 الإشعار اليومي", 16, TEAL, true));
        CheckBox on = new CheckBox(this);
        on.setText("يطلع لي التقرير كل يوم بالليل");
        on.setChecked(Report.on(this));
        on.setOnCheckedChangeListener((x, yes) -> { Report.p(this).edit().putBoolean("on", yes).apply(); Report.schedule(this); });
        set.addView(on);
        Button time = button(this, "⏰ الوقت: " + Report.timeText(this), PALE, INK, null);
        time.setOnClickListener(v -> new TimePickerDialog(this, (tp, h, m) -> {
            Report.p(this).edit().putInt("h", h).putInt("m", m).apply();
            Report.schedule(this);
            time.setText("⏰ الوقت: " + Report.timeText(this));
        }, Report.hour(this), Report.minute(this), false).show());
        set.addView(time, full(this, 44, 6));
        set.addView(button(this, "🔔 جرّب الإشعار الحين", PALE, INK, v -> { askNotify(); Report.notifyNow(this); }), full(this, 44, 6));
        col.addView(set);

        setContentView(root);
        askNotify();
        Report.schedule(this);
        show(0);
        if (getIntent().getBooleanExtra("send", false)) send();
    }

    private void askNotify() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] { "android.permission.POST_NOTIFICATIONS" }, 9);
    }

    private void show(int k) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEEE d MMMM", new java.util.Locale("ar"));
        switch (k) {
            case 1: text = Report.text(this, Report.dayStart(1), Report.dayStart(0), "تقرير أمس — " + f.format(new java.util.Date(Report.dayStart(1)))); break;
            case 2: text = Report.text(this, Report.dayStart(6), Report.dayStart(-1), "آخر 7 أيام"); break;
            case 3: {
                java.util.Calendar c = java.util.Calendar.getInstance();
                int d = c.get(java.util.Calendar.DAY_OF_MONTH) - 1;
                text = Report.text(this, Report.dayStart(d), Report.dayStart(-1), "تقرير شهر " + new java.text.SimpleDateFormat("MMMM", new java.util.Locale("ar")).format(new java.util.Date()));
                break;
            }
            default: text = Report.today(this);
        }
        body.setText(text);
        for (int i = 0; i < 4; i++) tabs[i].setBackground(round(this, i == k ? GOLD : PALE, 12));
    }

    private void send() {
        String staff = Store.staffPhone(this);
        try {
            Intent i;
            if (!staff.isEmpty()) i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + staff + "&text=" + Uri.encode(text)));
            else i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage("com.whatsapp");
            startActivity(i);
        } catch (Exception e) {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "أرسل التقرير"));
        }
    }
}
