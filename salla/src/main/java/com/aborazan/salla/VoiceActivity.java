package com.aborazan.salla;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;

import static com.aborazan.salla.Ui.*;

/** His four spoken pieces of the customer's voice message: record, listen, record again. */
public class VoiceActivity extends Activity {
    private AudioRecord rec;
    private volatile boolean recording;
    private int recIndex = -1;
    private final Button[] recBtn = new Button[4];
    private final TextView[] state = new TextView[4];
    private AudioTrack track;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = column(this);
        col.setPadding(dp(this, 18), dp(this, 18), dp(this, 18), dp(this, 18));
        col.addView(tv(this, "🎙️ الرسالة الصوتية للعميل", 22, INK, true));
        col.addView(tv(this, "سجّل الأربعة بصوتك مرة وحدة. والجوال يقول الاسم ورقم الطلب والمبلغ بينها:\n"
                + "🎙️1 ← الاسم ← 🎙️2 ← رقم الطلب ← 🎙️3 ← المبلغ ← 🎙️4\n"
                + "لو ناقص واحد منها، يرسل الرسالة كلها بصوت الجوال.", 14, MUTED, false), wrap(6));
        for (int i = 0; i < 4; i++) {
            final int k = i;
            LinearLayout card = card(this);
            card.addView(tv(this, (i + 1) + ") " + Voice.PIECES[i], 17, INK, true));
            card.addView(tv(this, "مثل: " + Voice.EXAMPLES[i], 14, MUTED, false));
            state[i] = tv(this, "", 13, OK, false);
            card.addView(state[i]);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            recBtn[i] = button(this, "🎙️ سجّل", TEAL, WHITE, v -> toggle(k));
            row.addView(recBtn[i], new LinearLayout.LayoutParams(0, dp(this, 44), 1));
            Button play = button(this, "▶️ اسمع", PALE, INK, v -> play(k));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
            lp.setMarginStart(dp(this, 8));
            row.addView(play, lp);
            card.addView(row, wrap(8));
            col.addView(card, wrap(12));
            showState(i);
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        sv.addView(col);
        setContentView(sv);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
    }

    private LinearLayout.LayoutParams wrap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(this, top), 0, 0);
        return p;
    }

    private void showState(int i) {
        long len = Voice.clip(this, i).length();
        state[i].setText(len > Voice.RATE / 5 ? "✅ مسجّل (" + String.format(java.util.Locale.ROOT, "%.1f", len / 2.0 / Voice.RATE) + " ثانية)" : "— ما انسجّل");
        state[i].setTextColor(len > Voice.RATE / 5 ? OK : MUTED);
    }

    private void toggle(int i) {
        if (recording) { stop(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            return;
        }
        int min = AudioRecord.getMinBufferSize(Voice.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, Voice.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, Voice.RATE));
            rec.startRecording();
        } catch (Exception e) { Toast.makeText(this, "ما قدرت أشغّل المايك", Toast.LENGTH_LONG).show(); return; }
        recording = true;
        recIndex = i;
        recBtn[i].setText("⏹️ وقّف");
        state[i].setText("🔴 يسجّل… تكلم الحين");
        state[i].setTextColor(RED);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        new Thread(() -> {
            byte[] buf = new byte[4096];
            while (recording) { int n = rec.read(buf, 0, buf.length); if (n > 0) out.write(buf, 0, n); }
            try { rec.stop(); } catch (Exception ignored) {}
            rec.release();
            byte[] b = out.toByteArray();
            short[] s = new short[b.length / 2];
            for (int k = 0; k < s.length; k++) s[k] = (short) ((b[2 * k] & 0xFF) | (b[2 * k + 1] << 8));
            try { Voice.writePcm(Voice.clip(this, i), Voice.trim(s, 700)); } catch (Exception ignored) {}
            runOnUiThread(() -> { recBtn[i].setText("🎙️ سجّل من جديد"); showState(i); });
        }).start();
    }

    private void stop() { recording = false; }

    private void play(int i) {
        if (recording) stop();
        try {
            short[] s = Voice.readPcm(Voice.clip(this, i));
            if (s.length == 0) { Toast.makeText(this, "ما انسجّل للحين", Toast.LENGTH_SHORT).show(); return; }
            if (track != null) { track.release(); }
            track = new AudioTrack(AudioManager.STREAM_MUSIC, Voice.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, s.length * 2, AudioTrack.MODE_STATIC);
            track.write(s, 0, s.length);
            track.play();
        } catch (Exception e) { Toast.makeText(this, "ما انسجّل للحين", Toast.LENGTH_SHORT).show(); }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (recording) stop();
        if (track != null) { track.release(); track = null; }
    }
}
