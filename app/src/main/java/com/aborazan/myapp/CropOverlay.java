package com.aborazan.myapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full-screen window showing the frozen screenshot; the user drags a box to crop. */
class CropOverlay {
    interface Listener {
        void onSave(Bitmap crop);
        void onCopy(Bitmap crop);
        void onShare(Bitmap crop);
        void onCancel();
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Bitmap shot;
    private final Listener listener;
    private final float d;
    private FrameLayout root;
    private LinearLayout bar;
    private TextView hint;
    private CropView cropView;

    CropOverlay(Context ctx, WindowManager wm, Bitmap shot, Listener l) {
        this.ctx = ctx; this.wm = wm; this.shot = shot; this.listener = l;
        this.d = ctx.getResources().getDisplayMetrics().density;
    }

    void show() {
        root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.BLACK);
        cropView = new CropView(ctx);
        root.addView(cropView, new FrameLayout.LayoutParams(-1, -1));

        hint = new TextView(ctx);
        hint.setText("✂  اسحب بإصبعك على الجزء اللي تبيه");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(16);
        hint.setPadding((int) (16 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));
        hint.setBackground(round("#B3000000"));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hp.topMargin = (int) (70 * d);
        root.addView(hint, hp);

        bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
        bar.setBackground(round("#E613221A"));
        bar.addView(button("حفظ", "#C9A24A", "#1B1B1B", v -> { Bitmap c = crop(); if (c != null) listener.onSave(c); }));
        bar.addView(button("نسخ", "#C9A24A", "#1B1B1B", v -> { Bitmap c = crop(); if (c != null) listener.onCopy(c); }));
        bar.addView(button("مشاركة", "#C9A24A", "#1B1B1B", v -> { Bitmap c = crop(); if (c != null) listener.onShare(c); }));
        bar.addView(button("إلغاء", "#444444", "#FFFFFF", v -> listener.onCancel()));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bp.bottomMargin = (int) (56 * d);
        bp.leftMargin = bp.rightMargin = (int) (14 * d);
        root.addView(bar, bp);

        // only cancel is visible until something is selected
        for (int i = 0; i < 3; i++) bar.getChildAt(i).setVisibility(View.GONE);

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.OPAQUE);
        p.gravity = Gravity.TOP | Gravity.START;
        p.layoutInDisplayCutoutMode = android.os.Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        wm.addView(root, p);
    }

    void dismiss() {
        if (root != null) {
            try { wm.removeView(root); } catch (Exception ignored) {}
            root = null;
        }
    }

    private GradientDrawable round(String color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(color));
        g.setCornerRadius(18 * d);
        return g;
    }

    private Button button(String text, String bg, String fg, View.OnClickListener l) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(Color.parseColor(fg));
        b.setBackground(round(bg));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (50 * d), 1);
        lp.setMargins((int) (5 * d), 0, (int) (5 * d), 0);
        b.setLayoutParams(lp);
        return b;
    }

    /** Selected area in screenshot pixels, or null if too small. */
    private Bitmap crop() {
        RectF r = cropView.selectionOnScreen();
        if (r == null) return null;
        int x = Math.max(0, Math.round(r.left));
        int y = Math.max(0, Math.round(r.top));
        int x2 = Math.min(shot.getWidth(), Math.round(r.right));
        int y2 = Math.min(shot.getHeight(), Math.round(r.bottom));
        if (x2 - x < 8 || y2 - y < 8) return null;
        return Bitmap.createBitmap(shot, x, y, x2 - x, y2 - y);
    }

    private class CropView extends View {
        private final int[] loc = new int[2];
        private final Paint dim = new Paint();
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float sx, sy, ex, ey;
        private boolean has = false;

        CropView(Context c) {
            super(c);
            dim.setColor(Color.parseColor("#99000000"));
            border.setColor(Color.WHITE);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(2.5f * d);
            handle.setColor(Color.parseColor("#C9A24A"));
        }

        private RectF sel() {
            return new RectF(Math.min(sx, ex), Math.min(sy, ey), Math.max(sx, ex), Math.max(sy, ey));
        }

        RectF selectionOnScreen() {
            if (!has) return null;
            getLocationOnScreen(loc);
            RectF r = sel();
            r.offset(loc[0], loc[1]);
            return r;
        }

        @Override
        protected void onDraw(Canvas c) {
            getLocationOnScreen(loc);
            // view pixels == screen pixels, so just shift the screenshot into place
            c.drawBitmap(shot, -loc[0], -loc[1], null);
            float w = getWidth(), h = getHeight();
            if (!has) { c.drawRect(0, 0, w, h, dim); return; }
            RectF r = sel();
            c.drawRect(0, 0, w, r.top, dim);
            c.drawRect(0, r.bottom, w, h, dim);
            c.drawRect(0, r.top, r.left, r.bottom, dim);
            c.drawRect(r.right, r.top, w, r.bottom, dim);
            c.drawRect(r, border);
            float rad = 6 * d;
            c.drawCircle(r.left, r.top, rad, handle);
            c.drawCircle(r.right, r.top, rad, handle);
            c.drawCircle(r.left, r.bottom, rad, handle);
            c.drawCircle(r.right, r.bottom, rad, handle);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sx = ex = e.getX(); sy = ey = e.getY();
                    has = true;
                    bar.setVisibility(View.INVISIBLE);
                    hint.setVisibility(View.INVISIBLE);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    ex = e.getX(); ey = e.getY();
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    ex = e.getX(); ey = e.getY();
                    RectF r = sel();
                    boolean ok = r.width() > 20 * d && r.height() > 20 * d;
                    if (!ok) has = false;
                    for (int i = 0; i < 3; i++) bar.getChildAt(i).setVisibility(ok ? View.VISIBLE : View.GONE);
                    bar.setVisibility(View.VISIBLE);
                    if (!ok) {
                        hint.setVisibility(View.VISIBLE);
                    } else {
                        hint.setText("تقدر تعيد التحديد بسحبة جديدة");
                        hint.setVisibility(View.VISIBLE);
                    }
                    invalidate();
                    return true;
            }
            return false;
        }
    }
}
