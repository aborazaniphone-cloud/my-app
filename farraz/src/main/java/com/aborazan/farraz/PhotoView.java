package com.aborazan.farraz;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** The photo: pinch to zoom, drag to move, double-tap to fit, tap to pick a piece, or draw an area. */
final class PhotoView extends View {

    interface Listener {
        void onTap(int x, int y);
        void onArea(RectF r);
    }

    private Bitmap bmp;
    private final Matrix m = new Matrix(), inv = new Matrix();
    private final Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG), hint = new Paint(Paint.ANTI_ALIAS_FLAG),
            area = new Paint(Paint.ANTI_ALIAS_FLAG), areaFill = new Paint();
    private final ScaleGestureDetector sg;
    private final GestureDetector gd;
    private Listener listener;
    private float fitScale = 1;
    boolean areaMode;
    private RectF drawing;          // image coords while drawing
    private float ax, ay;
    String emptyText = "";

    PhotoView(Context c) {
        super(c);
        hint.setColor(0xFFE9DFC9);
        hint.setTextSize(Ui.dp(c, 16));
        hint.setTextAlign(Paint.Align.CENTER);
        area.setStyle(Paint.Style.STROKE);
        area.setColor(0xFF2E9BFF);
        area.setStrokeWidth(Ui.dp(c, 2.5f));
        areaFill.setColor(0x222E9BFF);
        sg = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float cur = scale(), f = d.getScaleFactor();
                float target = Math.max(fitScale, Math.min(fitScale * 10, cur * f));
                f = target / cur;
                m.postScale(f, f, d.getFocusX(), d.getFocusY());
                invalidate();
                return true;
            }
        });
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                m.postTranslate(-dx, -dy);
                invalidate();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (bmp == null || listener == null) return false;
                float[] p = toImage(e.getX(), e.getY());
                listener.onTap((int) p[0], (int) p[1]);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) { fit(); return true; }
        });
    }

    void setListener(Listener l) { listener = l; }

    void setBitmap(Bitmap b, boolean refit) {
        boolean sizeChanged = bmp == null || b == null || bmp.getWidth() != b.getWidth() || bmp.getHeight() != b.getHeight();
        bmp = b;
        if (refit || sizeChanged) fit(); else invalidate();
    }

    private float scale() { float[] v = new float[9]; m.getValues(v); return v[Matrix.MSCALE_X]; }

    void fit() {
        if (bmp == null || getWidth() == 0) { invalidate(); return; }
        float s = Math.min(getWidth() / (float) bmp.getWidth(), getHeight() / (float) bmp.getHeight());
        fitScale = s;
        m.reset();
        m.postScale(s, s);
        m.postTranslate((getWidth() - bmp.getWidth() * s) / 2f, (getHeight() - bmp.getHeight() * s) / 2f);
        invalidate();
    }

    private float[] toImage(float x, float y) {
        m.invert(inv);
        float[] p = {x, y};
        inv.mapPoints(p);
        return p;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { fit(); }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(0xFF2A221C);
        if (bmp == null) {
            c.drawText(emptyText, getWidth() / 2f, getHeight() / 2f, hint);
            return;
        }
        c.drawBitmap(bmp, m, bp);
        if (drawing != null) {
            RectF r = new RectF(drawing);
            m.mapRect(r);
            c.drawRect(r, areaFill);
            c.drawRect(r, area);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return true;
        if (areaMode) {
            float[] p = toImage(e.getX(), e.getY());
            float x = Math.max(0, Math.min(bmp.getWidth(), p[0])), y = Math.max(0, Math.min(bmp.getHeight(), p[1]));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    ax = x; ay = y;
                    drawing = new RectF(x, y, x, y);
                    break;
                case MotionEvent.ACTION_MOVE:
                    drawing = new RectF(Math.min(ax, x), Math.min(ay, y), Math.max(ax, x), Math.max(ay, y));
                    break;
                case MotionEvent.ACTION_UP:
                    RectF r = drawing;
                    drawing = null;
                    if (r != null && r.width() > 20 && r.height() > 20 && listener != null) listener.onArea(r);
                    break;
                default: break;
            }
            invalidate();
            return true;
        }
        sg.onTouchEvent(e);
        gd.onTouchEvent(e);
        return true;
    }
}
