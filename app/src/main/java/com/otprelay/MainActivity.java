package com.otprelay;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity implements ListenService.Listener {

    private static final int BLUE = 0xFF1F6FEB;
    private static final int INK = 0xFF1B1F24;
    private static final int MUTED = 0xFF57606A;

    private LinearLayout root;
    private TextView stateView, bigCode, historyView, sendStatus;
    private String lastOtp = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ListenService.createChannels(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFFF6F8FA);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = dp(20);
        root.setPadding(p, dp(36), p, p);
        sv.addView(root);
        setContentView(sv);
        render();
        if (Relay.MODE_RECEIVER.equals(Relay.mode(this))) askNotifications();
    }

    @Override protected void onResume() {
        super.onResume();
        ListenService.setListener(this);
        render();
    }

    @Override protected void onPause() {
        ListenService.setListener(null);
        super.onPause();
    }

    // ---------- screens ----------

    private void render() {
        root.removeAllViews();
        stateView = bigCode = historyView = sendStatus = null;
        String mode = Relay.mode(this);
        if (Relay.MODE_SENDER.equals(mode)) renderSender();
        else if (Relay.MODE_RECEIVER.equals(mode)) renderReceiver();
        else renderChooser();
    }

    private void renderChooser() {
        title("ناقل الرموز");
        text("ينقل رموز التحقق (OTP) من جوالك إلى التاب تلقائياً.\n\nثبّت التطبيق على الجهازين، وابدأ بالتاب.", MUTED, 16);
        space(24);
        button("📱 هذا التاب (أبغى توصله الرموز)", true, v -> {
            Relay.prefs(this).edit().putString("mode", Relay.MODE_RECEIVER)
                    .putString("code", Relay.newCode()).remove("last_id").apply();
            askNotifications();
            ListenService.start(this);
            render();
        });
        space(12);
        button("☎️ هذا الجوال (اللي توصله الرسائل)", false, v -> {
            Relay.prefs(this).edit().putString("mode", Relay.MODE_SENDER).apply();
            render();
        });
    }

    private void renderReceiver() {
        title("التاب: استقبال الرموز");

        card(c -> {
            label(c, "رمز الربط (اكتبه في الجوال):");
            TextView code = new TextView(this);
            code.setText(Relay.code(this));
            code.setTextSize(26);
            code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            code.setTextColor(INK);
            code.setGravity(Gravity.CENTER);
            code.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            code.setTextIsSelectable(true);
            code.setPadding(0, dp(8), 0, dp(8));
            c.addView(code);
        });

        stateView = text(ListenService.state().isEmpty() ? "…" : ListenService.state(), MUTED, 14);
        space(8);

        card(c -> {
            label(c, "آخر رمز وصل:");
            bigCode = new TextView(this);
            bigCode.setTextSize(44);
            bigCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            bigCode.setTextColor(BLUE);
            bigCode.setGravity(Gravity.CENTER);
            bigCode.setPadding(0, dp(6), 0, dp(6));
            c.addView(bigCode);
            Button copy = makeButton("نسخ الرمز", true);
            copy.setOnClickListener(v -> copy(lastOtp));
            c.addView(copy);
        });

        historyView = text("", MUTED, 14);
        loadHistory();

        space(20);
        button("🔋 السماح بالعمل في الخلفية", false, v -> askBattery());
        space(8);
        button("تشغيل الاستقبال من جديد", false, v -> { ListenService.start(this); toast("تم"); });
        space(8);
        button("تغيير الإعداد", false, v -> reset());

        ListenService.start(this);
    }

    private void renderSender() {
        title("الجوال: إرسال الرموز");

        card(c -> {
            label(c, "رمز الربط (تلقاه في شاشة التاب):");
            EditText in = new EditText(this);
            in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            in.setTypeface(Typeface.MONOSPACE);
            in.setTextSize(20);
            in.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            in.setTextDirection(View.TEXT_DIRECTION_LTR);
            in.setHint("XXXX-XXXX-XXXX-XXXX");
            in.setText(Relay.code(this));
            c.addView(in);
            Button save = makeButton("حفظ", true);
            save.setOnClickListener(v -> {
                String s = in.getText().toString();
                if (!Relay.isValidCode(s)) { toast("الرمز غير صحيح، تأكد منه (16 حرف)"); return; }
                Relay.prefs(this).edit().putString("code", Relay.normalize(s)).apply();
                toast("تم الحفظ ✅");
                askSms();
                render();
            });
            c.addView(save);
        });

        CheckBox only = new CheckBox(this);
        only.setText("حوّل الرسائل اللي فيها رمز بس");
        only.setTextSize(16);
        only.setChecked(Relay.onlyCodes(this));
        only.setOnCheckedChangeListener((v, on) ->
                Relay.prefs(this).edit().putBoolean("only_codes", on).apply());
        root.addView(only);
        space(4);

        boolean smsOk = checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
        boolean paired = !Relay.code(this).isEmpty();
        text((smsOk ? "✅ إذن الرسائل مفعّل" : "⚠️ إذن الرسائل غير مفعّل")
                + "\n" + (paired ? "✅ مربوط بالتاب" : "⚠️ اكتب رمز الربط"), INK, 15);

        String last = Relay.prefs(this).getString("last_status", "");
        long t = Relay.prefs(this).getLong("last_time", 0);
        sendStatus = text(last.isEmpty() ? "لم يُرسل شيء بعد" : last + " — " + time(t), MUTED, 14);

        space(16);
        if (!smsOk) { button("السماح بقراءة الرسائل", true, v -> askSms()); space(8); }
        button("📨 إرسال رمز تجربة للتاب", smsOk, v -> sendTest());
        space(8);
        button("🔋 السماح بالعمل في الخلفية", false, v -> askBattery());
        space(8);
        button("تغيير الإعداد", false, v -> reset());
    }

    // ---------- actions ----------

    private void sendTest() {
        String code = Relay.code(this);
        if (code.isEmpty()) { toast("اكتب رمز الربط أول"); return; }
        String otp = String.valueOf(100000 + new java.util.Random().nextInt(900000));
        toast("جاري الإرسال…");
        new Thread(() -> {
            String status;
            try {
                Relay.send(code, "تجربة", "رمز التحقق الخاص بك هو " + otp, otp);
                status = "✅ أُرسل رمز التجربة " + otp;
            } catch (Exception e) {
                status = "❌ فشل: " + e.getMessage();
            }
            String s = status;
            Relay.prefs(this).edit().putString("last_status", s)
                    .putLong("last_time", System.currentTimeMillis()).apply();
            runOnUiThread(() -> { toast(s); render(); });
        }).start();
    }

    private void reset() {
        ListenService.stop(this);
        Relay.prefs(this).edit().clear().apply();
        render();
    }

    private void askSms() {
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, 1);
        }
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    private void askBattery() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        try {
            if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } else {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
                toast("من البطارية: خله يعمل في الخلفية");
            }
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] perms, int[] res) {
        super.onRequestPermissionsResult(rc, perms, res);
        render();
    }

    private void copy(String s) {
        if (s == null || s.isEmpty()) { toast("ما فيه رمز"); return; }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("OTP", s));
        toast("تم نسخ " + s);
    }

    // ---------- ListenService.Listener ----------

    @Override public void onCode(String otp, String from, String body) {
        if (!otp.isEmpty()) copy(otp); // app is open: copy straight away
        loadHistory();
    }

    @Override public void onState(String s) {
        if (stateView != null) stateView.setText(s);
    }

    private void loadHistory() {
        if (historyView == null) return;
        try {
            JSONArray a = new JSONArray(Relay.prefs(this).getString("history", "[]"));
            if (a.length() > 0) {
                JSONObject first = a.getJSONObject(0);
                lastOtp = first.optString("otp");
                if (lastOtp.isEmpty()) lastOtp = first.optString("body");
                bigCode.setText(first.optString("otp").isEmpty() ? "—" : first.optString("otp"));
            } else {
                bigCode.setText("—");
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                sb.append(time(o.optLong("t"))).append("  ·  ").append(o.optString("from"))
                        .append("\n").append(o.optString("body")).append("\n\n");
            }
            historyView.setText(sb.length() == 0 ? "ما وصل شيء بعد." : "السجل:\n\n" + sb);
        } catch (Exception ignored) {}
    }

    // ---------- tiny UI helpers ----------

    private interface Fill { void into(LinearLayout c); }

    private void card(Fill f) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), 0xFFD0D7DE);
        c.setBackground(bg);
        f.into(c);
        root.addView(c);
        space(12);
    }

    private void label(LinearLayout c, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(MUTED);
        t.setTextSize(14);
        c.addView(t);
    }

    private void title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(26);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(INK);
        t.setPadding(0, 0, 0, dp(14));
        root.addView(t);
    }

    private TextView text(String s, int color, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, dp(4), 0, dp(4));
        root.addView(t);
        return t;
    }

    private Button makeButton(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        if (primary) { bg.setColor(BLUE); b.setTextColor(Color.WHITE); }
        else { bg.setColor(Color.WHITE); bg.setStroke(dp(1), 0xFFD0D7DE); b.setTextColor(INK); }
        b.setBackground(bg);
        b.setPadding(dp(12), dp(14), dp(12), dp(14));
        return b;
    }

    private void button(String s, boolean primary, View.OnClickListener l) {
        Button b = makeButton(s, primary);
        b.setOnClickListener(l);
        root.addView(b, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void space(int h) {
        View v = new View(this);
        root.addView(v, new LinearLayout.LayoutParams(1, dp(h)));
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private static String time(long t) {
        return t == 0 ? "" : new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t));
    }
}
