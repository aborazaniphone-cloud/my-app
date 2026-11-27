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
import android.view.View;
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

        // ---- which voice speaks
        LinearLayout pc = card(this);
        pc.addView(tv(this, "🗣️ مزوّد الصوت", 17, INK, true));
        pc.addView(tv(this, "اللي تختاره يقرأ الرسالة. ولو فشل (نت/رصيد/مفتاح) يرجع تلقائي لصوت الجوال.", 14, MUTED, false));
        android.widget.RadioGroup prov = new android.widget.RadioGroup(this);
        String[][] provs = {{"eleven", "⭐ ElevenLabs"}, {"nabrah", "🟢 نبرة"}, {"phone", "📱 صوت الجوال"}};
        String curP = Voice.provider(this);
        for (String[] pv : provs) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(pv[1]); rb.setTextSize(15); rb.setId(View.generateViewId());
            rb.setChecked(pv[0].equals(curP));
            rb.setOnClickListener(x -> Order.prefs(this).edit().putString("voiceProvider", pv[0]).apply());
            prov.addView(rb);
        }
        pc.addView(prov, wrap(6));
        col.addView(pc, wrap(12));

        // ---- Nabrah: Saudi voices (his clones too)
        LinearLayout nc = card(this);
        nc.addView(tv(this, "🟢 نبرة (Nabrah)", 17, INK, true));
        nc.addView(tv(this, "🔑 المفتاح (يبدأ بـ nb_) — الصقه هنا، ولا ترسله لأحد", 14, INK, false), wrap(6));
        android.widget.EditText nkey = input(this, "", Voice.nbKey(this).isEmpty() ? "الصق المفتاح" : "محفوظ ✅ (الصق جديد لو تبي تغيّره)", false);
        nkey.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        nc.addView(nkey, wrap(4));
        TextView nNote = tv(this, Voice.nbVoice(this).isEmpty() ? "— ما اخترت صوت" : "🎤 الصوت: " + Order.prefs(this).getString("nbVoiceName", ""), 13, MUTED, false);
        nc.addView(nNote, wrap(6));
        android.widget.RadioGroup nVoices = new android.widget.RadioGroup(this);
        nc.addView(nVoices, wrap(4));
        android.widget.RadioGroup nModel = new android.widget.RadioGroup(this);
        nModel.setOrientation(LinearLayout.HORIZONTAL);
        for (String[] m : new String[][]{{"nabrah_tts_v2", "v2 (الأحدث)"}, {"nabrah_tts_v1", "v1"}}) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(m[1]); rb.setId(View.generateViewId());
            rb.setChecked(m[0].equals(Voice.nbModel(this)));
            rb.setOnClickListener(x -> Order.prefs(this).edit().putString("nbModel", m[0]).apply());
            nModel.addView(rb);
        }
        nc.addView(nModel, wrap(4));
        LinearLayout nr = new LinearLayout(this);
        Button nLoad = button(this, "🔄 احفظ وجيب أصواتي", TEAL, WHITE, v -> {
            String k = Voice.clean(nkey.getText().toString());
            if (!k.isEmpty()) { Order.prefs(this).edit().putString("nbKey", k).apply(); nkey.setText(""); nkey.setHint("محفوظ ✅ (الصق جديد لو تبي تغيّره)"); }
            if (Voice.nbKey(this).isEmpty()) { Toast.makeText(this, "الصق المفتاح أول", Toast.LENGTH_SHORT).show(); return; }
            nNote.setText("⏳ يجيب أصواتك من نبرة…"); nNote.setTextColor(MUTED);
            Voice.nabrahVoices(this, new Voice.Voices() {
                @Override public void ok(java.util.List<String[]> l) {
                    runOnUiThread(() -> {
                        nVoices.removeAllViews();
                        String cur = Voice.nbVoice(VoiceActivity.this);
                        for (String[] v : l) {
                            android.widget.RadioButton rb = new android.widget.RadioButton(VoiceActivity.this);
                            boolean ready = "true".equals(v[2]);
                            rb.setText(("true".equals(v[3]) ? "" : "⭐ ") + v[1] + (ready ? "" : " (يتجهّز…)"));
                            rb.setTextSize(14); rb.setId(View.generateViewId()); rb.setEnabled(ready);
                            rb.setChecked(v[0].equals(cur));
                            rb.setOnClickListener(x -> {
                                Order.prefs(VoiceActivity.this).edit().putString("nbVoice", v[0]).putString("nbVoiceName", v[1]).apply();
                                nNote.setText("🎤 الصوت: " + v[1]); nNote.setTextColor(OK);
                            });
                            nVoices.addView(rb);
                        }
                        nNote.setText(l.isEmpty() ? "ما فيه أصوات في حسابك" : "اختر الصوت (⭐ = أصواتك المستنسخة)"); nNote.setTextColor(l.isEmpty() ? RED : MUTED);
                    });
                }
                @Override public void fail(String why) { runOnUiThread(() -> { nNote.setText("❌ " + why); nNote.setTextColor(RED); }); }
            });
        });
        nr.addView(nLoad, new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        Button nTry = button(this, "▶️ جرّب", PALE, INK, v -> {
            if (Voice.nbKey(this).isEmpty() || Voice.nbVoice(this).isEmpty()) { Toast.makeText(this, "احفظ المفتاح واختر صوت أول", Toast.LENGTH_SHORT).show(); return; }
            nNote.setText("⏳ يجهّز الصوت من نبرة…"); nNote.setTextColor(MUTED);
            java.io.File f = new java.io.File(getCacheDir(), "nabrah-try.wav");
            Voice.nabrah(this, Voice.fillNatural(Voice.tpl(this), "أحمد البغدادي", "302029621", "46"), f, new Voice.Done() {
                @Override public void ok(java.io.File out) {
                    runOnUiThread(() -> {
                        nNote.setText("✅ اشتغل — " + Order.prefs(VoiceActivity.this).getString("nbVoiceName", "")); nNote.setTextColor(OK);
                        try {
                            if (player != null) player.release();
                            player = new android.media.MediaPlayer();
                            player.setDataSource(out.getAbsolutePath()); player.prepare(); player.start();
                        } catch (Exception e) { nNote.setText("انصنع الصوت بس ما قدر يشغّله: " + e.getMessage()); }
                    });
                }
                @Override public void fail(String why) { runOnUiThread(() -> { nNote.setText("❌ " + why); nNote.setTextColor(RED); }); }
            });
        });
        LinearLayout.LayoutParams ntl = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        ntl.setMarginStart(dp(this, 8));
        nr.addView(nTry, ntl);
        nc.addView(nr, wrap(8));
        col.addView(nc, wrap(12));

        // ---- ElevenLabs: his own cloned voice
        LinearLayout ec = card(this);
        ec.addView(tv(this, "⭐ ElevenLabs", 17, INK, true));
        ec.addView(tv(this, "صوتك المستنسخ (Eleven v4).", 14, MUTED, false));
        ec.addView(tv(this, "🔑 المفتاح (API Key) — الصقه هنا، ولا ترسله لأحد", 14, INK, false), wrap(6));
        android.widget.EditText key = input(this, "", Voice.elKey(this).isEmpty() ? "الصق المفتاح" : "محفوظ ✅ (الصق جديد لو تبي تغيّره)", false);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        ec.addView(key, wrap(4));
        ec.addView(tv(this, "🎤 Voice ID", 14, INK, false), wrap(6));
        android.widget.EditText vid = input(this, Voice.elVoice(this), "Voice ID", false);
        ec.addView(vid, wrap(4));
        TextView stabLabel = tv(this, "", 14, INK, false);
        ec.addView(stabLabel, wrap(10));
        android.widget.SeekBar stab = new android.widget.SeekBar(this);
        stab.setMax(100);
        stab.setProgress(Math.round(Order.prefs(this).getFloat("elStab", 0.35f) * 100));
        Runnable showStab = () -> stabLabel.setText("🎚️ الطبيعية: " + stab.getProgress() + "٪ ثبات  (يسار = أطبع وفيه حياة، يمين = ثابت ورتيب). المقترح 35");
        showStab.run();
        stab.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int p, boolean u) { showStab.run(); }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar b) {
                Order.prefs(VoiceActivity.this).edit().putFloat("elStab", b.getProgress() / 100f).apply();
            }
        });
        ec.addView(stab, wrap(2));
        TextView elNote = tv(this, Voice.elKey(this).isEmpty() ? "— ما فيه مفتاح للحين" : "✅ المفتاح محفوظ (آخره …" + tail(Voice.elKey(this)) + ")", 13, Voice.elKey(this).isEmpty() ? MUTED : OK, false);
        ec.addView(elNote, wrap(6));
        LinearLayout er = new LinearLayout(this);
        Button elSave = button(this, "💾 احفظ", TEAL, WHITE, v -> {
            String k = Voice.clean(key.getText().toString()), id = Voice.clean(vid.getText().toString());
            android.content.SharedPreferences.Editor e = Order.prefs(this).edit();
            if (!k.isEmpty()) e.putString("elKey", k);
            e.putString("elVoice", id.isEmpty() ? Voice.EL_VOICE_DEFAULT : id).apply();
            key.setText("");
            key.setHint("محفوظ ✅ (الصق جديد لو تبي تغيّره)");
            boolean has = !Voice.elKey(this).isEmpty();
            elNote.setText(has ? "✅ المفتاح محفوظ (آخره …" + tail(Voice.elKey(this)) + ")" : "— ما فيه مفتاح للحين");
            elNote.setTextColor(has ? OK : MUTED);
            Toast.makeText(this, "انحفظ", Toast.LENGTH_SHORT).show();
        });
        er.addView(elSave, new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        Button elTry = button(this, "▶️ جرّب بصوتي", PALE, INK, v -> {
            if (Voice.elKey(this).isEmpty()) { Toast.makeText(this, "احفظ المفتاح أول", Toast.LENGTH_SHORT).show(); return; }
            elNote.setText("⏳ يجهّز الصوت من ElevenLabs…");
            elNote.setTextColor(MUTED);
            java.io.File f = new java.io.File(getCacheDir(), "eleven-try.wav");
            String text = Voice.fillNatural(Voice.tpl(this), "أحمد الزهراني", "302029621", "46");
            Voice.eleven(this, text, f, new Voice.Done() {
                @Override public void ok(java.io.File out) {
                    runOnUiThread(() -> {
                        elNote.setText("✅ اشتغل! هذا صوتك");
                        elNote.setTextColor(OK);
                        try {
                            if (player != null) player.release();
                            player = new android.media.MediaPlayer();
                            player.setDataSource(out.getAbsolutePath());
                            player.prepare();
                            player.start();
                        } catch (Exception e) { elNote.setText("انصنع الصوت بس ما قدر يشغّله: " + e.getMessage()); }
                    });
                }
                @Override public void fail(String why) {
                    runOnUiThread(() -> { elNote.setText("❌ " + why); elNote.setTextColor(RED); });
                }
            });
        });
        LinearLayout.LayoutParams etl = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        etl.setMarginStart(dp(this, 8));
        er.addView(elTry, etl);
        ec.addView(er, wrap(8));
        col.addView(ec, wrap(12));

        // ---- the phone's voice: pick the most natural Arabic one
        LinearLayout vc = card(this);
        vc.addView(tv(this, "🔊 صوت الجوال (احتياطي)", 17, INK, true));
        vc.addView(tv(this, "اختر الصوت اللي يقرأ الرسالة. جرّب كل واحد بـ ▶️ واختار الأطبع.", 14, MUTED, false));
        voices = new android.widget.RadioGroup(this);
        vc.addView(voices, wrap(6));
        voiceNote = tv(this, "⏳ يجيب الأصوات…", 13, MUTED, false);
        vc.addView(voiceNote);
        col.addView(vc, wrap(12));
        loadVoices();

        // ---- what the phone says
        LinearLayout tc = card(this);
        tc.addView(tv(this, "✍️ نص الرسالة الصوتية — الطلب المدفوع", 17, INK, true));
        tc.addView(tv(this, "اكتب اللي تبيه. {الاسم} و{رقم_الطلب} و{المبلغ} تتبدل بحق كل طلب.", 14, MUTED, false));
        tc.addView(tv(this, "💡 اكتبه بلهجتك مثل ما تتكلم. ومع ElevenLabs تقدر تحط مشاعر بين قوسين مربعة قبل الجملة، مثل:\n"
                + "[warm] هلا والله {الاسم}… ← بدفا\n[cheerful] أبشر بسعدك ← بفرحة\n[laughs] ← ضحكة خفيفة\n"
                + "(صوت الجوال ما يفهمها، فيشيلها لحاله)", 13, MUTED, false), wrap(4));
        android.widget.EditText tpl = input(this, Voice.tpl(this), "نص الرسالة", true);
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

        // ---- the text for an order waiting for payment
        LinearLayout uc = card(this);
        uc.addView(tv(this, "✍️ نص الرسالة الصوتية — الطلب الغير مدفوع", 17, INK, true));
        uc.addView(tv(this, "اكتب اللي تبيه. {الاسم} و{رقم_الطلب} و{المبلغ} تتبدل بحق كل طلب.", 14, MUTED, false));
        android.widget.EditText utpl = input(this, Order.prefs(this).getString("voiceTplUnpaid", Voice.DEFAULT_TPL_UNPAID), "نص الرسالة", true);
        uc.addView(utpl, wrap(6));
        LinearLayout ur = new LinearLayout(this);
        Button usave = button(this, "💾 احفظ", TEAL, WHITE, v -> {
            String t = utpl.getText().toString().trim();
            Order.prefs(this).edit().putString("voiceTplUnpaid", t.isEmpty() ? Voice.DEFAULT_TPL_UNPAID : t).apply();
            if (t.isEmpty()) utpl.setText(Voice.DEFAULT_TPL_UNPAID);
            Toast.makeText(this, "انحفظ", Toast.LENGTH_SHORT).show();
        });
        ur.addView(usave, new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        Button uhear = button(this, "▶️ اسمعها", PALE, INK, v -> {
            if (tts == null) return;
            tts.setSpeechRate(0.95f);
            android.speech.tts.Voice pv = Voice.pick(this, tts);
            if (pv != null) tts.setVoice(pv);
            tts.speak(Voice.fill(utpl.getText().toString(), "أحمد الزهراني", "302029621", "46"), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "tpl");
        });
        LinearLayout.LayoutParams uhl = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        uhl.setMarginStart(dp(this, 8));
        ur.addView(uhear, uhl);
        Button ureset = button(this, "↩️ الأصلي", PALE, INK, v -> utpl.setText(Voice.DEFAULT_TPL_UNPAID));
        LinearLayout.LayoutParams url = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        url.setMarginStart(dp(this, 8));
        ur.addView(ureset, url);
        uc.addView(ur, wrap(8));
        col.addView(uc, wrap(12));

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

    private android.media.MediaPlayer player;

    private static String tail(String k) { return k.length() <= 4 ? k : k.substring(k.length() - 4); }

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
                    tts.speak(Voice.fill(Voice.tpl(this), "أحمد الزهراني", "302029621", "46"), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "try");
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
        if (player != null) { player.release(); player = null; }
    }
}
