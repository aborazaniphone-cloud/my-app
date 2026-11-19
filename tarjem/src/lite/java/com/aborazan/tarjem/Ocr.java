package com.aborazan.tarjem;

import android.graphics.Bitmap;
import android.graphics.Rect;

import java.util.Collections;
import java.util.List;

/** Lite version: no picture reading. */
final class Ocr {
    private Ocr() {}

    static final boolean AVAILABLE = false;

    static final class Line {
        final String text;
        final Rect r;
        Line(String text, Rect r) { this.text = text; this.r = r; }
    }

    static List<Line> read(Bitmap shot) { return Collections.emptyList(); }

    static void close() {}
}
