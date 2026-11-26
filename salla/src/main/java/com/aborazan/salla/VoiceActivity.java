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

        // ---- the phone's voice: pick the most natural Arabic one
        LinearLayout vc = card(this);
        vc.addView(tv(this, "🔊 صوت الجوال", 17, INK, true));
        vc.addView(tv(this, "اختر الصوت اللي يقرأ الرسالة. جرّب كل واحد بـ ▶️ واختار الأطبع.", 14, MUTED, false));
        voices = new android.widget.RadioGroup(this);
        vc.addView(voices, wrap(6));
        voiceNote = tv(this, "⏳ يجيب الأصوات…", 13, MUTED, false);
        vc.addView(voiceNote);
        col.addView(vc, wrap(12));
        loadVoices();

        // ---- what the phone says
        LinearLayout tc = card(this);
        tc.addView(tv(this, "✍️ نص الرسالة الصوتية", 17, INK, true));
        tc.addView(tv(this, "اكتب اللي تبيه. {الاسم} و{رقم_الطلب} و{المبلغ} تتبدل بحق كل طلب.", 14, MUTED, false));
        android.widget.EditText tpl = input(this, Order.prefs(this).getString("voiceTpl", Voice.DEFAULT_TPL), "نص الرسالة", true);
        tc.addView(tpl, wrap(6));
        LinearLayout tr = new LinearLayout(this);
        Button save = button(this, "💾 احفظ", TEAL, WHITE, v -> {
            String t = tpl.getText().toString().trim();
            Order.prefs(this).edit().putString("voiceTpl", t.isEmpty() ? Voice.DEFAULT_TPL : t).apply();
            if (t.isEmpty()) tpl.setText(Voice.DEFAULT_TPL);
            Toast.makeText(this, "انحفظ", Toast.LENGTH_SHORT).show();
        });
        tr.addView(save, new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        Button hear = button(this, "▶️ اسمعها", PALE, INK, v -> {
            if (tts == null) return;
            tts.setSpeechRate(0.95f);
            android.speech.tts.Voice pv = Voice.pick(this, tts);
            if (pv != null) tts.setVoice(pv);
            tts.speak(Voice.fill(tpl.getText().toString(), "أحمد الزهراني", "302029621", "46"), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "tpl");
        });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        hl.setMarginStart(dp(this, 8));
        tr.addView(hear, hl);
        Button reset = button(this, "↩️ الأصلي", PALE, INK, v -> tpl.setText(Voice.DEFAULT_TPL));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        rl.setMarginStart(dp(this, 8));
        tr.addView(reset, rl);
        tc.addView(tr, wrap(8));
        col.addView(tc, wrap(12));

        col.addView(tv(this, "🎙️ تسجيلاتك (اختياري — لو موجودة تُستخدم بدل النص)", 17, INK, true), wrap(18));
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
        col.addView(button(this, "🗑️ امسح تسجيلاتي (يصير الصوت كله صوت الجوال)", PALE, RED, v -> {
            for (int i = 0; i < 4; i++) { Voice.clip(this, i).delete(); showState(i); }
            Toast.makeText(this, "انمسحت التسجيلات", Toast.LENGTH_SHORT).show();
        }), wrap(12));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        sv.addView(col);
        setContentView(sv);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
    }

    private android.widget.RadioGroup voices;
    private TextView voiceNote;
    private android.speech.tts.TextToSpeech tts;

    private void loadVoices() {
        tts = new android.speech.tts.TextToSpeech(this, st -> runOnUiThread(() -> {
            if (st != android.speech.tts.TextToSpeech.SUCCESS) { voiceNote.setText("محرك الصوت ما اشتغل"); return; }
            tts.setLanguage(new java.util.Locale("ar"));
            java.util.List<android.speech.tts.Voice> l = Voice.arabic(tts);
            if (l.isEmpty()) { voiceNote.setText("ما فيه أصوات عربية. الإعدادات ← تحويل النص إلى كلام ← محرك Google ← تثبيت بيانات الصوت ← العربية"); return; }
            String cur = Voice.pick(this, tts).getName();
            voices.removeAllViews();
            int n = 0;
            for (android.speech.tts.Voice v : l) {
                n++;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                android.widget.RadioButton rb = new android.widget.RadioButton(this);
                String q = v.getQuality() >= android.speech.tts.Voice.QUALITY_VERY_HIGH ? "عالي جدًا" : v.getQuality() >= android.speech.tts.Voice.QUALITY_HIGH ? "عالي" : "عادي";
                rb.setText("صوت " + n + " — " + v.getLocale().getDisplayCountry(new java.util.Locale("ar")) + " — جودة " + q + (v.isNetworkConnectionRequired() ? " (إنترنت)" : ""));
                rb.setTextSize(14);
                rb.setChecked(v.getName().equals(cur));
                rb.setOnClickListener(x -> {
                    for (int i = 0; i < voices.getChildCount(); i++) ((android.widget.RadioButton) ((LinearLayout) voices.getChildAt(i)).getChildAt(0)).setChecked(false);
                    rb.setChecked(true);
                    Order.prefs(this).edit().putString("ttsVoice", v.getName()).apply();
                });
                row.addView(rb, new LinearLayout.LayoutParams(0, -2, 1));
                Button play = button(this, "▶️", TEAL, WHITE, x -> {
                    tts.setVoice(v);
                    tts.setSpeechRate(0.95f);
                    tts.speak(Voice.fill(Order.prefs(this).getString("voiceTpl", Voice.DEFAULT_TPL), "أحمد الزهراني", "302029621", "46"), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "try");
                });
                row.addView(play, new LinearLayout.LayoutParams(dp(this, 56), dp(this, 40)));
                voices.addView(row);
            }
            voiceNote.setText(l.size() + " صوت عربي في جوالك. اللي تختاره يقرأ الرسالة كاملة لو ما فيه تسجيلات.");
        }));
    }

    @Override protected void onDestroy() { super.onDestroy(); if (tts != null) tts.shutdown(); }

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
