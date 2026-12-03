package com.aborazan.salla;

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

/** Shared look: dark green, gold and cream, rounded cards. */
final class Ui {
    private Ui() {}

    static final int GREEN = 0xFF1F3B2D, GREEN2 = 0xFF2F5543, GOLD = 0xFFC9A24A, CREAM = 0xFFF6F1E7,
            WHITE = 0xFFFFFFFF, INK = 0xFF10302F, MUTED = 0xFF5E7472, PALE = 0xFFEFE6D3, RED = 0xFFB3412E, OK = 0xFF2F8F5B,
            TEAL = 0xFF0F5450, TEAL2 = 0xFF11403E, MINT = 0xFFBAF3E6, ORANGE = 0xFFE07B24,
            DEEP = 0xFF0B2C2C, GOLD2 = 0xFFE7C987, GOLD3 = 0xFFBC8F43, BROWN = 0xFF8A6A2E, SAGE = 0xFFA9C7C2;

    // the app's fonts (in assets/fonts): IBM Plex Sans Arabic for text, El Messiri for titles
    private static Typeface plex, plexBold, messiri;
    static Typeface font(Context c, boolean bold) {
        try {
            if (bold) { if (plexBold == null) plexBold = Typeface.createFromAsset(c.getAssets(), "fonts/plex-bold.ttf"); return plexBold; }
            if (plex == null) plex = Typeface.createFromAsset(c.getAssets(), "fonts/plex.ttf"); return plex;
        } catch (Exception e) { return bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT; }
    }
    static Typeface title(Context c) {
        try {
            if (messiri == null) messiri = new Typeface.Builder(c.getAssets(), "fonts/messiri.ttf").setFontVariationSettings("'wght' 700").build();
            return messiri;
        } catch (Exception e) { return font(c, true); }
    }
    static GradientDrawable grad(int a, int b, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        g.setCornerRadii(new float[]{tl, tl, tr, tr, br, br, bl, bl});
        return g;
    }
    static GradientDrawable stroke(Context c, int fill, int line, int r) {
        GradientDrawable g = round(c, fill, r);
        g.setStroke(dp(c, 1), line);
        return g;
    }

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
        t.setTypeface(font(c, bold));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static Button button(Context c, String text, int bg, int fg, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setTypeface(font(c, true));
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
        e.setTypeface(font(c, false));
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
