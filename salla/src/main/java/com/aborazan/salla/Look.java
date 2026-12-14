package com.aborazan.salla;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import static com.aborazan.salla.Ui.*;

/** The home screen's look («زمرّد وذهب»): line icons, the header's pattern, the week's bars, the live dot, switches. */
final class Look {
    private Look() {}

    // ------------------------------------------------------------------ icons (res/drawable/i_*.xml, tinted here)

    static Drawable icon(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }

    static ImageView iconView(Context c, int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(icon(c, res, color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** An icon in the middle of a soft rounded square (or a circle). */
    static FrameLayout chip(Context c, int res, int fg, int bg, int iconDp, int radiusDp) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(round(c, bg, radiusDp));
        f.addView(iconView(c, res, fg), new FrameLayout.LayoutParams(dp(c, iconDp), dp(c, iconDp), Gravity.CENTER));
        return f;
    }

    // ------------------------------------------------------------------ touch

    private static final DecelerateInterpolator EASE = new DecelerateInterpolator();

    /** Pressed: a ripple in the view's shape and a slight shrink (shrink = false for rows inside a card). */
    static void touch(View v, int radiusDp, boolean onDark, boolean shrink) {
        Context c = v.getContext();
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(onDark ? 0x2EFFFFFF : 0x1A0F5450), null,
                radiusDp > 0 ? round(c, WHITE, radiusDp) : new android.graphics.drawable.ColorDrawable(WHITE)));
        if (!shrink) return;
        v.setOnTouchListener((x, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x.animate().scaleX(0.965f).scaleY(0.965f).setStartDelay(0).setDuration(90).setInterpolator(EASE).start(); break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: x.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).setInterpolator(EASE).start(); break;
            }
            return false; // the click and the ripple still happen
        });
    }

    // ------------------------------------------------------------------ text

    static float sp(Context c, float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics()); }

    /**
     * One line that shrinks to its width (from maxSp down to minSp, then «…»). widest: the longest text it will
     * show (a number counting up shows shorter ones on the way); null = its own text.
     */
    static void fit(TextView t, float maxSp, float minSp, String widest) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextSize(maxSp);
        t.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            int lastW = -1;
            @Override public void onLayoutChange(View v, int l, int tp, int r, int b, int ol, int ot, int or, int ob) {
                int w = r - l - t.getCompoundPaddingLeft() - t.getCompoundPaddingRight();
                if (w <= 0 || w == lastW) return;
                lastW = w;
                String s = widest != null ? widest : String.valueOf(t.getText());
                TextPaint p = new TextPaint(t.getPaint());
                float size = maxSp;
                while (size > minSp) {
                    p.setTextSize(sp(t.getContext(), size));
                    if (p.measureText(s) <= w) break;
                    size -= 0.5f;
                }
                if (Math.abs(t.getTextSize() - sp(t.getContext(), size)) > 0.5f) t.setTextSize(size);
            }
        });
    }

    /** How wide a text is at a size (sp), in pixels. */
    static float width(Context c, String s, android.graphics.Typeface face, float sizeSp) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(face);
        p.setTextSize(sp(c, sizeSp));
        return p.measureText(s);
    }

    // ------------------------------------------------------------------ the header

    /** Green gradient, a gold glow and a teal one, a faint lattice of eight-pointed stars; lower corners rounded. */
    static final class HeroBg extends Drawable {
        private final float r, cell, half;
        private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), gold = new Paint(Paint.ANTI_ALIAS_FLAG),
                teal = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path(), lattice = new Path();
        private final RectF box = new RectF();
        private float gx, gy, gr, tx, ty, tr;

        HeroBg(Context c, float radiusDp) {
            float d = c.getResources().getDisplayMetrics().density;
            r = radiusDp * d;
            cell = 44 * d;
            half = 11 * d;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1f, 0.9f * d));
            line.setColor(0x21E7C987);
        }

        @Override protected void onBoundsChange(Rect b) {
            if (b.isEmpty()) return;
            box.set(b);
            clip.reset();
            clip.addRoundRect(box, new float[]{0, 0, 0, 0, r, r, r, r}, Path.Direction.CW);
            base.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, TEAL2, DEEP, Shader.TileMode.CLAMP));
            float w = b.width(), h = b.height();
            gx = b.left + w * 0.16f; gy = b.top + h * 0.2f; gr = Math.max(w, h) * 0.5f;
            gold.setShader(new RadialGradient(gx, gy, gr, new int[]{0x52E7C987, 0x1AE7C987, 0x00E7C987}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            tx = b.left + w * 0.86f; ty = b.top + h * 0.95f; tr = Math.max(w, h) * 0.5f;
            teal.setShader(new RadialGradient(tx, ty, tr, new int[]{0x4D28AA96, 0x1428AA96, 0x0028AA96}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            // the lattice: one star per cell, joined edge to edge; a star sits on the middle line
            lattice.reset();
            float c = cell / 2f, dg = half * 1.41421356f;
            float x0 = b.left + w / 2f - (float) Math.ceil(w / 2f / cell) * cell;
            for (float y = b.top + c; y < b.bottom + cell; y += cell)
                for (float x = x0; x < b.right + cell; x += cell) {
                    lattice.addRect(x - half, y - half, x + half, y + half, Path.Direction.CW);
                    lattice.moveTo(x, y - dg); lattice.lineTo(x + dg, y); lattice.lineTo(x, y + dg); lattice.lineTo(x - dg, y); lattice.close();
                    lattice.moveTo(x - c, y); lattice.lineTo(x - dg, y);
                    lattice.moveTo(x + dg, y); lattice.lineTo(x + c, y);
                    lattice.moveTo(x, y - c); lattice.lineTo(x, y - dg);
                    lattice.moveTo(x, y + dg); lattice.lineTo(x, y + c);
                }
        }

        @Override public void draw(Canvas cv) {
            if (box.isEmpty()) return;
            int s = cv.save();
            cv.clipPath(clip);
            cv.drawRect(box, base);
            cv.drawCircle(gx, gy, gr, gold);
            cv.drawCircle(tx, ty, tr, teal);
            cv.drawPath(lattice, line);
            cv.restoreToCount(s);
        }

        @Override public void getOutline(android.graphics.Outline o) {
            Rect b = getBounds();
            o.setRoundRect(b.left, b.top - (int) r, b.right, b.bottom, r); // top corners square (above the screen)
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ------------------------------------------------------------------ the week

    /** The last seven days' orders: thin rounded bars, today in gold, the day's letter under each. Baseline = the bars' foot. */
    static final class Bars extends View {
        private int[] v = new int[7];
        private String[] days = {"", "", "", "", "", "", ""};
        private float grow = 1f;
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), gold = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float bw, gap, chart, label, base;

        Bars(Context c, boolean narrow) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            bw = (narrow ? 9 : 11) * d;
            gap = (narrow ? 5 : 6) * d;
            chart = 56 * d;
            bar.setColor(0xFFD6E6E2);
            txt.setColor(0xFF93A5A2);
            txt.setTextSize(sp(c, 9f));
            txt.setTypeface(font(c, true));
            txt.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = txt.getFontMetrics(); // the letters' room: their dots and tails too
            base = chart + 3 * d - fm.ascent * 0.8f;
            label = base - chart + fm.descent;
            setLayoutDirection(LAYOUT_DIRECTION_LTR); // oldest on the left, today on the right (as drawn in the design)
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(int[] values, String[] letters) { v = values; days = letters; invalidate(); }

        /** The bars rise from nothing. */
        void rise(long delay) {
            grow = 0f;
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setStartDelay(delay);
            a.setDuration(900);
            a.setInterpolator(new DecelerateInterpolator(2f));
            a.addUpdateListener(x -> { grow = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension((int) (7 * bw + 6 * gap), (int) (chart + label)); }

        @Override public int getBaseline() { return (int) chart; }

        @Override protected void onDraw(Canvas cv) {
            int max = 1;
            for (int x : v) max = Math.max(max, x);
            float minH = 4 * getResources().getDisplayMetrics().density;
            for (int i = 0; i < 7; i++) {
                float x = i * (bw + gap);
                float h = Math.max(minH, (chart - 2) * v[i] / max) * grow;
                if (h < 0.5f) continue;
                r.set(x, chart - h, x + bw, chart);
                if (i == 6) {
                    gold.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0xFFF2D89A, 0xFFBE9246, Shader.TileMode.CLAMP));
                    cv.drawRoundRect(r, bw / 2, bw / 2, gold);
                } else cv.drawRoundRect(r, bw / 2, bw / 2, bar);
                if (days[i] != null) cv.drawText(days[i], x + bw / 2, base, txt);
            }
        }
    }

    // ------------------------------------------------------------------ the bubble's dot

    /** Green with a ring that breathes while the bubble is on; still and rose-coloured when it is off. */
    static final class Pulse extends View {
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean on;
        private float t;
        private ValueAnimator a;

        Pulse(Context c, boolean on) {
            super(c);
            this.on = on;
            dot.setColor(on ? 0xFF5BE0A3 : 0xFFF09A88);
            ring.setColor(on ? 0xFF5BE0A3 : 0xFFF09A88);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!on || !ValueAnimator.areAnimatorsEnabled()) return;
            a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(1900);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.addUpdateListener(x -> { t = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }

        void stop() { if (a != null) { a.cancel(); a = null; } }

        @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }

        @Override protected void onDraw(Canvas cv) {
            float d = getResources().getDisplayMetrics().density, cx = getWidth() / 2f, cy = getHeight() / 2f, r = 4 * d;
            if (on) {
                ring.setAlpha((int) (110 * (1 - t)));
                cv.drawCircle(cx, cy, r + 5 * d * t, ring);
            } else {
                ring.setAlpha(60);
                cv.drawCircle(cx, cy, r + 3 * d, ring);
            }
            cv.drawCircle(cx, cy, r, dot);
        }
    }

    // ------------------------------------------------------------------ a switch

    /** On/off: a pill whose knob slides to the end when on (left, in Arabic). Drawn only — its row takes the touch. */
    static final class Toggle extends View {
        private boolean on;
        private float pos;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final ArgbEvaluator MIX = new ArgbEvaluator();

        Toggle(Context c, boolean on) {
            super(c);
            this.on = on;
            pos = on ? 1f : 0f;
            knob.setColor(WHITE);
            float d = c.getResources().getDisplayMetrics().density;
            knob.setShadowLayer(2 * d, 0, 0.7f * d, 0x40000000);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        boolean on() { return on; }

        void set(boolean v) {
            if (v == on) return;
            on = v;
            ValueAnimator a = ValueAnimator.ofFloat(pos, v ? 1f : 0f);
            a.setDuration(200);
            a.setInterpolator(new DecelerateInterpolator());
            a.addUpdateListener(x -> { pos = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }

        @Override protected void onMeasure(int w, int h) {
            float d = getResources().getDisplayMetrics().density;
            setMeasuredDimension((int) (46 * d), (int) (28 * d));
        }

        @Override protected void onDraw(Canvas cv) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight(), pad = 3 * d, kr = h / 2f - pad;
            track.setColor((Integer) MIX.evaluate(pos, 0xFFD8D2C4, TEAL));
            cv.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, track);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            float off = rtl ? w - pad - kr : pad + kr, onX = rtl ? pad + kr : w - pad - kr;
            cv.drawCircle(off + (onX - off) * pos, h / 2f, kr, knob);
        }
    }

    /** A gold-to-brown fill, as on the logo and the version strip. */
    static GradientDrawable goldFill(Context c, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFF3DCA2, 0xFFBE9246});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }
}
