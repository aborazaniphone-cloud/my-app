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

/** A notice that stays on screen until it's closed (e.g. the Salla wallet can't pay for a label). */
public class NoticeActivity extends Activity {
    static void show(Context c, String title, String msg) {
        c.startActivity(new Intent(c, NoticeActivity.class).putExtra("t", title).putExtra("m", msg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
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
        Button ok = new Button(this);
        ok.setText("تمام");
        ok.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.START;
        box.addView(ok, lp);
        setContentView(box);
        setFinishOnTouchOutside(false);
    }
}
