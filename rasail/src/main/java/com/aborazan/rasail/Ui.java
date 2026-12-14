package com.aborazan.rasail;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared look: navy, sky and cream-white, rounded cards. */
final class Ui {
    private Ui() {}

    static final int NAVY = 0xFF1E3A5F, NAVY2 = 0xFF2E5582, SKY = 0xFF3FA7D6, GOLD = 0xFFF2B84B, BG = 0xFFF4F6F9,
            WHITE = 0xFFFFFFFF, INK = 0xFF1B1F24, MUTED = 0xFF6B7380, PALE = 0xFFE3E8EF, RED = 0xFFC0453A,
            OK = 0xFF2F8F5B, HEAD_TEXT = 0xFFF4F6F9, HEAD_MUTED = 0xFFB8C6D9;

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
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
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
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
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
        l.setPadding(dp(c, 10), dp(c, 6), dp(c, 10), dp(c, 30));
        return l;
    }

    static LinearLayout.LayoutParams full(Context c, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(c, h));
        p.setMargins(0, dp(c, top), 0, 0);
        return p;
    }

    static EditText input(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextColor(INK);
        e.setHintTextColor(MUTED);
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        e.setBackground(round(c, WHITE, 12));
        e.setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9));
        e.setSingleLine(true);
        return e;
    }

    /** "label ......... value" on one line. */
    static LinearLayout pair(Context c, String label, String value, int valueColor) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(c, 5), 0, dp(c, 5));
        TextView a = tv(c, label, 14, INK, false);
        TextView b = tv(c, value, 14, valueColor, true);
        b.setTextDirection(View.TEXT_DIRECTION_LTR);
        r.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(b, new LinearLayout.LayoutParams(-2, -2));
        return r;
    }
}
