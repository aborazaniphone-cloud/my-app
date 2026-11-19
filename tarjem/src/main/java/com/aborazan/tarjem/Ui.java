package com.aborazan.tarjem;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared look: 1688 orange on cream, rounded cards. */
final class Ui {
    private Ui() {}

    static final int GREEN = 0xFF1F3B2D, GREEN2 = 0xFF2F5543, GOLD = 0xFFC9A24A, CREAM = 0xFFF7F2E7,
            WHITE = 0xFFFFFFFF, INK = 0xFF1B1B1B, MUTED = 0xFF6E6A60, PALE = 0xFFEDE4CF, RED = 0xFFB3412E, OK = 0xFF2F8F5B,
            TEAL = 0xFF004D5A, TEAL2 = 0xFF0B6B78, MINT = 0xFFBAF3E6,
            ORANGE = 0xFFFF6A00, ORANGE2 = 0xFFFF8A3D, PEACH = 0xFFFFE7D6;

    static int dp(Context c, float v) { return (int) (v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable round(Context c, int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, r));
        return g;
    }

    static TextView tv(Context c, String text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static Button button(Context c, String text, int bg, int fg, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setBackground(round(c, bg, 12));
        b.setPadding(dp(c, 10), 0, dp(c, 10), 0);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(c, WHITE, 16));
        l.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(c, 4), dp(c, 6), dp(c, 4), dp(c, 6));
        l.setLayoutParams(p);
        return l;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 30));
        return l;
    }

    static LinearLayout.LayoutParams full(Context c, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(c, h));
        p.setMargins(0, dp(c, top), 0, 0);
        return p;
    }

    static EditText input(Context c, String text, String hint, boolean multi) {
        EditText e = new EditText(c);
        e.setText(text);
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        e.setBackground(round(c, CREAM, 12));
        e.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(4);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }
}
