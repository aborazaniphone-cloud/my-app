package com.aborazan.salla;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.util.Locale;

/** A short spoken message (the phone's own Arabic voice) written to a .wav file, to send the customer. */
final class Voice {
    interface Done { void ok(File f); void fail(String why); }

    static void make(Context c, String text, File out, Done d) {
        final TextToSpeech[] t = new TextToSpeech[1];
        t[0] = new TextToSpeech(c.getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS) { d.fail("محرك الصوت ما اشتغل"); return; }
            int r = t[0].setLanguage(new Locale("ar"));
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                t[0].shutdown();
                d.fail("ما فيه صوت عربي في الجوال (الإعدادات ← تحويل النص إلى كلام)");
                return;
            }
            t[0].setSpeechRate(0.95f);
            t[0].setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { t[0].shutdown(); d.ok(out); }
                @Override public void onError(String id) { t[0].shutdown(); d.fail("ما قدر يسجّل الصوت"); }
            });
            if (t[0].synthesizeToFile(text, new Bundle(), out, "order") != TextToSpeech.SUCCESS) {
                t[0].shutdown();
                d.fail("ما قدر يسجّل الصوت");
            }
        });
    }

    /** «السلام عليكم أحمد، تم إضافة طلبك برقم ٣ ٠ ١ …، المبلغ ٨٧ ريال…» — the order number read digit by digit. */
    static String text(Order o) {
        StringBuilder no = new StringBuilder();
        for (char ch : (o.sallaNo == null ? "" : o.sallaNo).toCharArray()) if (Character.isDigit(ch)) no.append(ch).append(' ');
        String name = o.name == null ? "" : o.name.trim();
        return "السلام عليكم" + (name.isEmpty() ? "" : " " + name) + ". "
                + "تم إضافة طلبك في نظامنا" + (no.length() > 0 ? " برقم " + no.toString().trim() : "") + ". "
                + (o.total == null || o.total.isEmpty() ? "" : "المبلغ " + o.total + " ريال. ")
                + "شاكرين لك ثقتك.";
    }
}
