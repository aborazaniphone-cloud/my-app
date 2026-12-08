package com.aborazan.salla;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/** 🧰 a tool's result, laid out like a WhatsApp message: copy it, or send it on WhatsApp. */
public class ResultActivity extends Activity {
    static void show(Context c, String title, String text) {
        String tk = Bubble.took();
        if (!tk.isEmpty()) text = text + "\n\n" + tk;
        c.startActivity(new Intent(c, ResultActivity.class).putExtra("t", title).putExtra("m", text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL2);
        final String text = getIntent().getStringExtra("m");
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setBackgroundColor(CREAM);
        TextView t = tv(this, getIntent().getStringExtra("t"), 20, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        LinearLayout row = new LinearLayout(this);
        row.addView(button(this, "📋 انسخ", PALE, INK, v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("result", text));
            Toast.makeText(this, "انتسخ ✅", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(this, 8), 1));
        row.addView(button(this, "💬 واتساب", OK, WHITE, v -> share(text)), new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        col.addView(row, full(this, 46, 10));
        // back into the app: the tools, or the home screen
        LinearLayout nav = new LinearLayout(this);
        nav.addView(button(this, "🧰 الأدوات", PALE, INK, v -> back(ToolsActivity.class)), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        View gap2 = new View(this);
        nav.addView(gap2, new LinearLayout.LayoutParams(dp(this, 8), 1));
        nav.addView(button(this, "🏠 الرئيسية", PALE, INK, v -> back(MainActivity.class)), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        col.addView(nav, full(this, 44, 8));
        ScrollView sv = new ScrollView(this);
        LinearLayout c = card(this);
        TextView m = tv(this, text, 15, INK, false);
        m.setTextIsSelectable(true);
        c.addView(m);
        sv.addView(c);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(col);
    }

    private void back(Class<?> to) {
        startActivity(new Intent(this, to).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    @Override public void onBackPressed() { back(ToolsActivity.class); }

    private void share(String text) {
        Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        for (String pkg : new String[]{"com.whatsapp.w4b", "com.whatsapp"}) {
            try { startActivity(new Intent(s).setPackage(pkg)); return; } catch (Exception ignored) {}
        }
        startActivity(Intent.createChooser(s, "أرسل"));
    }
}
