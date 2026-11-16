package com.aborazan.myapp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

/** Small helpers for building the UI in code with one consistent look. */
final class Ui {
    static final int BG = 0xFF1F3B2D;
    static final int CARD = 0xFF13221A;
    static final int SURF = 0xFF213629;
    static final int SURF2 = 0xFF2B4537;
    static final int GOLD = 0xFFC9A24A;
    static final int TEXT = 0xFFF3E9D2;
    static final int MUTED = 0xFFA3B4A9;
    static final int DARK = 0xFF1B1B1B;
    static final int RED = 0xFFC0574B;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static Drawable pressable(Context c, int color, float radiusDp) {
        GradientDrawable mask = round(c, 0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, color, radiusDp), mask);
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static TextView button(Context c, String s, int bg, int fg, View.OnClickListener l) {
        TextView t = text(c, s, 16, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        t.setBackground(pressable(c, bg, 14));
        t.setOnClickListener(l);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView chip(Context c, String s, boolean on, View.OnClickListener l) {
        TextView t = text(c, s, 14, on ? DARK : TEXT, on);
        t.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        t.setBackground(pressable(c, on ? GOLD : SURF2, 20));
        t.setOnClickListener(l);
        return t;
    }

    static EditText field(Context c, String hint, boolean multi) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(0xFF7F9386);
        e.setTextColor(TEXT);
        e.setTextSize(16);
        e.setBackground(round(c, SURF2, 12));
        e.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(4);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    /** Full physical screen size in pixels. */
    static Point screen(Context c) {
        WindowManager wm = c.getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            return new Point(b.width(), b.height());
        }
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p;
    }

    static String ago(long t) {
        long s = (System.currentTimeMillis() - t) / 1000;
        if (s < 60) return "الحين";
        if (s < 3600) return "قبل " + (s / 60) + " د";
        if (s < 86400) return "قبل " + (s / 3600) + " س";
        return "قبل " + (s / 86400) + " يوم";
    }
}
