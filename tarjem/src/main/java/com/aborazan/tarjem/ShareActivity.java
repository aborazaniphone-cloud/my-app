package com.aborazan.tarjem;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import static com.aborazan.tarjem.Ui.*;

/** Select Chinese text anywhere → «ترجم من الصيني» → a small box with the translation. */
public class ShareActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        CharSequence cs = Intent.ACTION_PROCESS_TEXT.equals(i.getAction())
                ? i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) : i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String src = cs == null ? "" : cs.toString().trim();

        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackgroundColor(WHITE);
        box.addView(tv(this, "译 الترجمة", 17, ORANGE, true));
        TextView orig = tv(this, src, 13, MUTED, false);
        orig.setTextIsSelectable(true);
        box.addView(orig);
        TextView out = tv(this, "⏳ ...", 17, INK, false);
        out.setTextIsSelectable(true);
        out.setPadding(0, dp(this, 10), 0, dp(this, 10));
        box.addView(out);
        LinearLayout row = new LinearLayout(this);
        row.addView(button(this, "📋 نسخ", ORANGE, WHITE, v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ترجمة", out.getText()));
            Toast.makeText(this, "انسخت", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        p2.setMarginStart(dp(this, 8));
        row.addView(button(this, "تم", PALE, INK, v -> finish()), p2);
        box.addView(row);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        setContentView(sv);

        if (src.isEmpty()) { out.setText("ما فيه كلام"); return; }
        String lang = Prefs.lang(this);
        new Thread(() -> {
            String res = Tr.one(src, lang);
            runOnUiThread(() -> out.setText(res));
        }).start();
    }
}
