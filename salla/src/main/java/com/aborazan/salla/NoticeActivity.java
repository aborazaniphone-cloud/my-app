package com.aborazan.salla;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A notice that stays on screen until it's closed (e.g. an order that stopped). */
public class NoticeActivity extends Activity {
    static void show(Context c, String title, String msg) { show(c, title, msg, false); }

    /** report: a «📤 أرسل لكلود» button — the log + page (report file) copied, the Claude conversation opened. */
    static void show(Context c, String title, String msg, boolean report) {
        c.startActivity(new Intent(c, NoticeActivity.class).putExtra("t", title).putExtra("m", msg).putExtra("r", report)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
    }

    static final String CLAUDE_DEF = "https://claude.ai/code/session_0158fEKbhUzy9YhvGA2ysZqD";
    static String claudeLink(Context c) {
        String s = c.getSharedPreferences("support", MODE_PRIVATE).getString("claude", "");
        return s == null || s.trim().isEmpty() ? CLAUDE_DEF : s.trim();
    }
    /** The last stop's log + page, written by SallaWebActivity. */
    static java.io.File reportFile(Context c) { return new java.io.File(c.getFilesDir(), "سجل-الخطأ.txt"); }
    static void writeReport(Context c, String text, boolean append) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(reportFile(c), append)) { o.write(text.getBytes("UTF-8")); } catch (Exception ignored) {}
    }
    static String readReport(Context c) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(reportFile(c))) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = (int) (20 * d);
        box.setPadding(pad, pad, pad, pad);
        TextView t = new TextView(this);
        t.setText(getIntent().getStringExtra("t"));
        t.setTextSize(19);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setTextColor(0xFFB3261E);
        box.addView(t);
        TextView m = new TextView(this);
        m.setText(getIntent().getStringExtra("m"));
        m.setTextSize(16);
        m.setTextColor(0xFF1F2A28);
        m.setPadding(0, (int) (12 * d), 0, (int) (16 * d));
        box.addView(m);
        if (getIntent().getBooleanExtra("r", false)) {
            Button rep = new Button(this);
            rep.setText("📤 أرسل لكلود (السجل والصفحة)");
            rep.setAllCaps(false);
            rep.setOnClickListener(v -> sendToClaude());
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.bottomMargin = (int) (8 * d);
            box.addView(rep, rp);
        }
        Button ok = new Button(this);
        ok.setText("تمام");
        ok.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.START;
        box.addView(ok, lp);
        setContentView(box);
        setFinishOnTouchOutside(false);
    }

    private void sendToClaude() {
        String t = readReport(this);
        if (t.isEmpty()) { android.widget.Toast.makeText(this, "⛔ ما فيه سجل محفوظ", android.widget.Toast.LENGTH_LONG).show(); return; }
        if (!t.contains("\nURL ")) t += "\n\n(الصفحة ما انقرت — ممكن ما تكون جاهزة)";
        LogSync.put(this, LogSync.path(this, System.currentTimeMillis(), "مرسل", ""), t);
        android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(android.content.ClipData.newPlainText("سجل الخطأ", t));
        android.widget.Toast.makeText(this, "📋 السجل والصفحة منسوخة — الصقها في المحادثة وأرسل", android.widget.Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(claudeLink(this))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { android.widget.Toast.makeText(this, "⛔ ما قدرت أفتح المحادثة: " + e.getMessage(), android.widget.Toast.LENGTH_LONG).show(); }
    }
}
