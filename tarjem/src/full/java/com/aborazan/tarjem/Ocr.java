package com.aborazan.tarjem;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Reads Chinese written inside pictures, on the phone itself (full version). */
final class Ocr {
    private Ocr() {}

    static final boolean AVAILABLE = true;

    static final class Line {
        final String text;
        final Rect r;
        Line(String text, Rect r) { this.text = text; this.r = r; }
    }

    private static TextRecognizer rec;

    static synchronized List<Line> read(Bitmap shot) throws Exception {
        if (rec == null) rec = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        Text res = Tasks.await(rec.process(InputImage.fromBitmap(shot, 0)), 8, TimeUnit.SECONDS);
        List<Line> out = new ArrayList<>();
        for (Text.TextBlock b : res.getTextBlocks())
            for (Text.Line l : b.getLines()) out.add(new Line(l.getText(), l.getBoundingBox()));
        return out;
    }

    static synchronized void close() {
        if (rec != null) try { rec.close(); } catch (Exception ignored) {}
        rec = null;
    }
}
