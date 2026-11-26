package com.aborazan.farraz;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements PhotoView.Listener {

    private static final int REQ_CAM = 1, REQ_PICK = 2;
    private static final String[] NAMES = {"", "زين", "أسود", "أبيض", "متلاصق"};

    private PhotoView photo;
    private LinearLayout resultBox;
    private TextView modeHint, calibTv, strictLbl, totalsTv;
    private Button goodBtn, darkBtn, paleBtn, areaBtn, showGoodBtn;

    private Bitmap src;
    private Analyzer.Result res;
    private Bitmap shown;
    private Rect area;
    private boolean showGood, busy, again;
    private int mode;            // 0 none, 1 good, 2 dark, 3 pale (next tap teaches that colour)
    private Uri camUri;
    private SharedPreferences sp;

    // running totals over several photos
    private int samples;
    private long tGood, tDark, tPale, taGood, taDark, taPale;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("farraz", MODE_PRIVATE);
        if (b != null && b.getString("cam") != null) camUri = Uri.parse(b.getString("cam"));
        buildUi();
        handle(getIntent());
    }

    @Override protected void onSaveInstanceState(Bundle o) {
        super.onSaveInstanceState(o);
        if (camUri != null) o.putString("cam", camUri.toString());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    @SuppressWarnings("deprecation")
    private void handle(Intent i) {
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) load(u);
        }
    }

    // ---------------- UI ----------------
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(Ui.BROWN);
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 10));
        head.addView(Ui.tv(this, "فرّاز", 22, Ui.WHITE, true));
        head.addView(Ui.tv(this, "يفرز لك العود الزين من الأسود والأبيض باللون", 13, 0xFFE9DFC9, false));
        root.addView(head);

        photo = new PhotoView(this);
        photo.emptyText = "صوّر الكومة أو اختر صورة";
        photo.setListener(this);
        root.addView(photo, new LinearLayout.LayoutParams(-1, 0, 1f));

        ScrollView scroll = new ScrollView(this);
        int panelH = (int) (getResources().getDisplayMetrics().heightPixels * 0.44f);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, panelH));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 30));
        scroll.addView(col);

        col.addView(Ui.row(this,
                Ui.button(this, "📷 صوّر", Ui.BROWN, Ui.WHITE, v -> takePhoto()),
                Ui.button(this, "🖼 من الاستوديو", Ui.BROWN2, Ui.WHITE, v -> pick())));

        // results
        LinearLayout rc = Ui.card(this);
        rc.addView(Ui.tv(this, "النتيجة", 16, Ui.BROWN, true));
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        rc.addView(resultBox);
        col.addView(rc);
        showEmptyResult();

        // teaching the colours
        LinearLayout cc = Ui.card(this);
        cc.addView(Ui.tv(this, "علّمه الألوان", 16, Ui.BROWN, true));
        cc.addView(Ui.tv(this, "اضغط الزر، بعدين اضغط على قطعة من هالنوع في الصورة. سوّها في كل صورة بإضاءة جديدة، وكل ما علّمته أكثر صار أدق.", 13, Ui.MUTED, false));
        goodBtn = Ui.button(this, "🟢 زين", Ui.PALE, Ui.INK, v -> setMode(1));
        darkBtn = Ui.button(this, "🔴 أسود", Ui.PALE, Ui.INK, v -> setMode(2));
        paleBtn = Ui.button(this, "🟡 أبيض", Ui.PALE, Ui.INK, v -> setMode(3));
        cc.addView(Ui.row(this, goodBtn, darkBtn, paleBtn));
        modeHint = Ui.tv(this, "", 13, Ui.RED, true);
        modeHint.setPadding(0, Ui.dp(this, 6), 0, 0);
        cc.addView(modeHint);
        calibTv = Ui.tv(this, "", 13, Ui.MUTED, false);
        calibTv.setPadding(0, Ui.dp(this, 4), 0, 0);
        cc.addView(calibTv);
        cc.addView(Ui.row(this, Ui.button(this, "↺ امسح التعليم", Ui.PALE, Ui.INK, v -> resetCalib())));
        col.addView(cc);

        // strictness
        LinearLayout sc = Ui.card(this);
        strictLbl = Ui.tv(this, "", 15, Ui.BROWN, true);
        sc.addView(strictLbl);
        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(sp.getInt("strict", 50));
        sb.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        updateStrictLabel(sb.getProgress());
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { updateStrictLabel(p); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                sp.edit().putInt("strict", s.getProgress()).apply();
                analyse(false);
            }
        });
        sc.addView(sb);
        LinearLayout ends = new LinearLayout(this);
        ends.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView l1 = Ui.tv(this, "أخف", 12, Ui.MUTED, false), l2 = Ui.tv(this, "أشد", 12, Ui.MUTED, false);
        l2.setGravity(Gravity.END);
        ends.addView(l1, new LinearLayout.LayoutParams(0, -2, 1f));
        ends.addView(l2, new LinearLayout.LayoutParams(0, -2, 1f));
        sc.addView(ends);
        col.addView(sc);

        // area + view
        LinearLayout vc = Ui.card(this);
        vc.addView(Ui.tv(this, "المنطقة والعرض", 16, Ui.BROWN, true));
        vc.addView(Ui.tv(this, "يحسب اللي داخل حدود الورقة لحاله. إذا دخل شي مو منها، حدد المنطقة بإصبعك.", 13, Ui.MUTED, false));
        areaBtn = Ui.button(this, "▭ حدد المنطقة", Ui.PALE, Ui.INK, v -> toggleArea());
        Button whole = Ui.button(this, "⤢ الورقة كاملة", Ui.PALE, Ui.INK, v -> { area = null; analyse(false); });
        vc.addView(Ui.row(this, areaBtn, whole));
        showGoodBtn = Ui.button(this, "👁 أظهر الزين", Ui.PALE, Ui.INK, v -> {
            showGood = !showGood;
            showGoodBtn.setText(showGood ? "🙈 أخفِ الزين" : "👁 أظهر الزين");
            redraw();
        });
        vc.addView(Ui.row(this, showGoodBtn));
        col.addView(vc);

        // totals
        LinearLayout tc = Ui.card(this);
        tc.addView(Ui.tv(this, "مجموع العينات", 16, Ui.BROWN, true));
        tc.addView(Ui.tv(this, "صوّر أكثر من عينة من نفس الكمية واجمعها، عشان النسبة تكون أدق.", 13, Ui.MUTED, false));
        totalsTv = Ui.tv(this, "ما فيه عينات.", 14, Ui.INK, false);
        totalsTv.setPadding(0, Ui.dp(this, 6), 0, 0);
        tc.addView(totalsTv);
        tc.addView(Ui.row(this,
                Ui.button(this, "➕ أضف للمجموع", Ui.BROWN2, Ui.WHITE, v -> addToTotals()),
                Ui.button(this, "🧮 صفّر", Ui.PALE, Ui.INK, v -> { samples = 0; tGood = tDark = tPale = taGood = taDark = taPale = 0; showTotals(); })));
        col.addView(tc);

        // save / share
        col.addView(Ui.row(this,
                Ui.button(this, "💾 حفظ الصورة", Ui.BROWN, Ui.WHITE, v -> saveOrShare(false)),
                Ui.button(this, "📤 مشاركة", Ui.GREEN, Ui.WHITE, v -> saveOrShare(true))));

        // tips
        LinearLayout tips = Ui.card(this);
        tips.addView(Ui.tv(this, "عشان يطلع الفرز صح", 16, Ui.BROWN, true));
        tips.addView(Ui.tv(this,
                "• افرد العود طبقة وحدة على ورقة أو كرتون أبيض، والقطع ما تلمس بعض قد ما تقدر.\n"
                        + "• صوّر من فوق مباشرة، في نور قوي ومتساوي وبدون ظل.\n"
                        + "• علّمه قطعة زينة وقطعة سودا من نفس الصورة.\n"
                        + "• القطع المتلاصقة تطلع بدائرة رمادية متقطعة وما تنحسب. فرّقها وصوّر مرة ثانية.\n"
                        + "• النسبة بالعدد وبالمساحة، مو بالوزن. السود غالبًا أثقل.\n"
                        + "• يفرز باللون بس، والشم والتبخير هم الحكم الأخير.",
                13, Ui.INK, false));
        col.addView(tips);

        TextView credit = Ui.tv(this, "برمجة وتصميم أحمد الزهراني", 12, Ui.MUTED, false);
        credit.setGravity(Gravity.CENTER);
        credit.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        credit.setPadding(0, Ui.dp(this, 10), 0, 0);
        col.addView(credit);

        setContentView(root);
        getWindow().setStatusBarColor(Ui.BROWN);
        showCalib();
    }

    private void updateStrictLabel(int p) {
        String s = p < 35 ? "أخف" : p > 65 ? "أشد" : "عادي";
        strictLbl.setText("شدة الفرز: " + s);
    }

    private void setMode(int m) {
        if (src == null) { toast("صوّر أو اختر صورة أول"); return; }
        mode = mode == m ? 0 : m;
        if (photo.areaMode) toggleArea();
        goodBtn.setBackground(Ui.round(this, mode == 1 ? 0xFFBFE6CC : Ui.PALE, 12));
        darkBtn.setBackground(Ui.round(this, mode == 2 ? 0xFFF3C2BA : Ui.PALE, 12));
        paleBtn.setBackground(Ui.round(this, mode == 3 ? 0xFFF6E3A6 : Ui.PALE, 12));
        modeHint.setText(mode == 0 ? "" : "👆 الحين اضغط على قطعة " + NAMES[mode] + " في الصورة (كبّر الصورة لو تحتاج)");
    }

    private void toggleArea() {
        if (src == null) { toast("صوّر أو اختر صورة أول"); return; }
        photo.areaMode = !photo.areaMode;
        if (photo.areaMode && mode != 0) {
            mode = 0;
            for (Button b : new Button[]{goodBtn, darkBtn, paleBtn}) b.setBackground(Ui.round(this, Ui.PALE, 12));
            modeHint.setText("");
        }
        areaBtn.setBackground(Ui.round(this, photo.areaMode ? 0xFFBFDDF6 : Ui.PALE, 12));
        areaBtn.setText(photo.areaMode ? "✋ اسحب على الكومة" : "▭ حدد المنطقة");
    }

    // ---------------- colours the user taught ----------------
    private float[][] cents() {
        float[][] c = new float[4][];
        for (int k = 1; k <= 3; k++) {
            int n = sp.getInt("n" + k, 0);
            c[k] = n > 0 ? new float[]{sp.getFloat("L" + k, 0), sp.getFloat("a" + k, 0), sp.getFloat("b" + k, 0)}
                    : Analyzer.DEFAULT_LAB[k].clone();
        }
        return c;
    }

    private void addSample(int k, float[] s) {
        int n = sp.getInt("n" + k, 0);
        float L = sp.getFloat("L" + k, 0), a = sp.getFloat("a" + k, 0), b = sp.getFloat("b" + k, 0);
        // newer taps count more (lighting changes between photos)
        float w = n == 0 ? 1f : Math.max(0.35f, 1f / (n + 1));
        sp.edit().putInt("n" + k, n + 1)
                .putFloat("L" + k, L + (s[0] - L) * w)
                .putFloat("a" + k, a + (s[1] - a) * w)
                .putFloat("b" + k, b + (s[2] - b) * w).apply();
    }

    private void resetCalib() {
        SharedPreferences.Editor e = sp.edit();
        for (int k = 1; k <= 3; k++) e.remove("n" + k).remove("L" + k).remove("a" + k).remove("b" + k);
        e.apply();
        showCalib();
        analyse(false);
    }

    private void showCalib() {
        StringBuilder s = new StringBuilder("المعلَّم: ");
        for (int k = 1; k <= 3; k++) {
            int n = sp.getInt("n" + k, 0);
            s.append(NAMES[k]).append(n > 0 ? " ✓" + n : " –");
            if (k < 3) s.append("   ");
        }
        if (sp.getInt("n1", 0) == 0 || sp.getInt("n2", 0) == 0) s.append("\nعلّمه قطعة زينة وقطعة سودا على الأقل، عشان يضبط على إضاءتك.");
        calibTv.setText(s);
    }

    // ---------------- photo in ----------------
    private void takePhoto() {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "farraz_" + System.currentTimeMillis() + ".jpg");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Farraz");
            camUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, camUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_CAM);
        } catch (ActivityNotFoundException e) {
            toast("ما لقيت تطبيق كاميرا");
        } catch (Exception e) {
            toast("ما قدرت أفتح الكاميرا: " + e.getMessage());
        }
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try { startActivityForResult(i, REQ_PICK); } catch (ActivityNotFoundException e) { toast("ما لقيت الاستوديو"); }
    }

    @Override protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req == REQ_CAM) {
            if (code == RESULT_OK && camUri != null) load(camUri);
            else if (camUri != null) { try { getContentResolver().delete(camUri, null, null); } catch (Exception ignored) {} }
        } else if (req == REQ_PICK && code == RESULT_OK && data != null && data.getData() != null) {
            load(data.getData());
        }
    }

    private void load(Uri u) {
        showBusy("⏳ أفتح الصورة…");
        new Thread(() -> {
            Bitmap b = null;
            String err = null;
            try { b = decode(u, 1600); } catch (Throwable t) { err = t.getMessage(); }
            Bitmap fb = b;
            String fe = err;
            runOnUiThread(() -> {
                if (fb == null) { toast("ما قدرت أفتح الصورة" + (fe != null ? ": " + fe : "")); showEmptyResult(); return; }
                src = fb;
                area = null;
                res = null;
                if (photo.areaMode) toggleArea();
                analyse(true);
            });
        }).start();
    }

    private Bitmap decode(Uri u, int max) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        Bitmap b;
        try (InputStream in = getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) return null;
        int rot = 0;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            int or = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            rot = or == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : or == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : or == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        } catch (Exception ignored) {}
        float sc = Math.min(1f, max / (float) Math.max(b.getWidth(), b.getHeight()));
        if (rot != 0 || sc < 1f) {
            Matrix m = new Matrix();
            m.postScale(sc, sc);
            m.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            b = r;
        }
        return b.copy(Bitmap.Config.ARGB_8888, false);
    }

    // ---------------- analysis ----------------
    private void analyse(boolean refit) {
        if (src == null) return;
        if (busy) { again = true; return; }
        busy = true;
        showBusy("⏳ أفرز…");
        final Bitmap s = src;
        final Rect a = area == null ? null : new Rect(area);
        final float[][] c = cents();
        final float strict = (sp.getInt("strict", 50) - 50) / 50f;
        final boolean sg = showGood;
        new Thread(() -> {
            Analyzer.Result r = null;
            Bitmap ov = null;
            String err = null;
            try {
                r = Analyzer.run(s, a, c, strict);
                ov = Analyzer.render(s, r, sg);
            } catch (Throwable t) { err = t.toString(); }
            Analyzer.Result fr = r;
            Bitmap fo = ov;
            String fe = err;
            runOnUiThread(() -> {
                busy = false;
                if (fr == null) { toast("صار خطأ: " + fe); showEmptyResult(); }
                else {
                    res = fr;
                    shown = fo;
                    photo.setBitmap(fo, refit);
                    showResult();
                }
                if (again) { again = false; analyse(false); }
            });
        }).start();
    }

    private void redraw() {
        if (src == null || res == null) return;
        shown = Analyzer.render(src, res, showGood);
        photo.setBitmap(shown, false);
    }

    @Override public void onTap(int x, int y) {
        if (res == null) return;
        if (mode != 0) {
            float[] s = Analyzer.sample(res, x, y);
            if (s == null) { toast("اضغط على القطعة نفسها، مو على الورقة"); return; }
            addSample(mode, s);
            toast("تمام، تعلّمت لون " + NAMES[mode]);
            setMode(mode); // off
            showCalib();
            analyse(false);
            return;
        }
        int id = Analyzer.pieceNear(res, x, y);
        if (id > 0) {
            int cl = res.cls[id];
            toast(cl == Analyzer.CLUMP ? "هذي قطع متلاصقة، ما انحسبت. فرّقها وصوّر مرة ثانية" : "هذي محسوبة: " + NAMES[cl]);
        }
    }

    @Override public void onArea(RectF r) {
        area = new Rect((int) r.left, (int) r.top, (int) r.right, (int) r.bottom);
        toggleArea();
        analyse(false);
    }

    // ---------------- results ----------------
    private static String pct(double part, double whole) {
        if (whole <= 0) return "0٪";
        return String.format(Locale.US, "%.0f٪", 100 * part / whole);
    }

    private void showBusy(String t) {
        resultBox.removeAllViews();
        resultBox.addView(Ui.tv(this, t, 14, Ui.MUTED, false));
    }

    private void showEmptyResult() {
        resultBox.removeAllViews();
        resultBox.addView(Ui.tv(this, "صوّر العود مفرود على ورقة بيضا، أو شارك صورة من الواتساب لـ«فرّاز».", 14, Ui.MUTED, false));
    }

    private List<String[]> lines() {
        // {text, colour}
        List<String[]> l = new ArrayList<>();
        Analyzer.Result r = res;
        int tc = r.cGood + r.cDark + r.cPale;
        long ta = r.aGood + r.aDark + r.aPale;
        l.add(new String[]{"🟢 الزين: " + pct(r.cGood, tc) + " بالعدد · " + pct(r.aGood, ta) + " بالمساحة", "g"});
        l.add(new String[]{"🔴 الأسود: " + pct(r.cDark, tc) + " بالعدد · " + pct(r.aDark, ta) + " بالمساحة", "d"});
        l.add(new String[]{"🟡 الأبيض: " + pct(r.cPale, tc) + " بالعدد · " + pct(r.aPale, ta) + " بالمساحة", "p"});
        l.add(new String[]{"القطع المحسوبة: " + tc + " (زين " + r.cGood + " · أسود " + r.cDark + " · أبيض " + r.cPale + ")", "m"});
        return l;
    }

    private int colourOf(String k) {
        switch (k) {
            case "g": return Ui.GREEN;
            case "d": return Ui.RED;
            case "p": return Ui.YELLOW;
            default: return Ui.MUTED;
        }
    }

    private void showResult() {
        resultBox.removeAllViews();
        Analyzer.Result r = res;
        int tc = r.cGood + r.cDark + r.cPale;
        if (tc == 0) {
            resultBox.addView(Ui.tv(this, r.clumps > 0
                    ? "كل القطع متلاصقة وما قدرت أفرزها. افردها طبقة وحدة وفرّق بينها، وصوّر مرة ثانية."
                    : "ما لقيت قطع. تأكد إن العود على ورقة أو كرتون أبيض والصورة واضحة.", 14, Ui.RED, false));
            return;
        }
        for (String[] ln : lines()) resultBox.addView(Ui.tv(this, ln[0], ln[1].equals("m") ? 13 : 16, colourOf(ln[1]), !ln[1].equals("m")));
        if (r.clumps > 0) {
            long all = r.aGood + r.aDark + r.aPale + r.aClump;
            resultBox.addView(Ui.tv(this, "⚪ " + r.clumps + " كتلة متلاصقة ما انحسبت (" + pct(r.aClump, all)
                    + " من الكومة). فرّقها لو تبي نسبة أدق.", 13, Ui.GREY, false));
        }
        if (!r.paperFound && area == null)
            resultBox.addView(Ui.tv(this, "ما لقيت الورقة البيضا، فحسبت الصورة كاملة. حدد المنطقة لو دخل شي غريب.", 13, Ui.RED, false));
    }

    private void addToTotals() {
        if (res == null) { toast("ما فيه نتيجة"); return; }
        samples++;
        tGood += res.cGood; tDark += res.cDark; tPale += res.cPale;
        taGood += res.aGood; taDark += res.aDark; taPale += res.aPale;
        showTotals();
        toast("انضافت للمجموع");
    }

    private void showTotals() {
        if (samples == 0) { totalsTv.setText("ما فيه عينات."); return; }
        long tc = tGood + tDark + tPale, ta = taGood + taDark + taPale;
        totalsTv.setText("مجموع " + samples + " عينة (" + tc + " قطعة):\n"
                + "الزين " + pct(tGood, tc) + " بالعدد · " + pct(taGood, ta) + " بالمساحة\n"
                + "الأسود " + pct(tDark, tc) + " بالعدد · " + pct(taDark, ta) + " بالمساحة\n"
                + "الأبيض " + pct(tPale, tc) + " بالعدد · " + pct(taPale, ta) + " بالمساحة");
    }

    // ---------------- save / share ----------------
    private Bitmap composite() {
        int w = shown.getWidth(), h = shown.getHeight();
        List<String[]> ls = lines();
        float ts = Math.max(22f, w / 32f);
        int head = (int) (ts * 1.55f * (ls.size() + 2) + ts);
        Bitmap out = Bitmap.createBitmap(w, h + head, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Ui.CREAM);
        c.drawBitmap(shown, 0, 0, null);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.RIGHT);
        float x = w - ts * 0.7f, y = h + ts * 1.5f;
        p.setTextSize(ts * 1.1f);
        p.setFakeBoldText(true);
        p.setColor(Ui.BROWN);
        c.drawText("فرّاز — نتيجة الفرز", x, y, p);
        y += ts * 1.6f;
        p.setTextSize(ts);
        for (String[] ln : ls) {
            p.setFakeBoldText(!ln[1].equals("m"));
            p.setColor(colourOf(ln[1]));
            c.drawText(ln[0], x, y, p);
            y += ts * 1.55f;
        }
        p.setFakeBoldText(false);
        p.setTextSize(ts * 0.7f);
        p.setColor(Ui.MUTED);
        c.drawText("برمجة وتصميم أحمد الزهراني", x, y, p);
        return out;
    }

    private void saveOrShare(boolean share) {
        if (shown == null || res == null) { toast("ما فيه نتيجة"); return; }
        Bitmap out = composite();
        new Thread(() -> {
            Uri u = null;
            String err = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, "farraz_result_" + System.currentTimeMillis() + ".jpg");
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Farraz");
                u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                try (OutputStream os = getContentResolver().openOutputStream(u)) {
                    out.compress(Bitmap.CompressFormat.JPEG, 92, os);
                }
            } catch (Exception e) { err = e.getMessage(); u = null; }
            Uri fu = u;
            String fe = err;
            runOnUiThread(() -> {
                if (fu == null) { toast("ما قدرت أحفظ: " + fe); return; }
                if (!share) { toast("انحفظت في الصور ← Farraz"); return; }
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/jpeg");
                i.putExtra(Intent.EXTRA_STREAM, fu);
                i.setClipData(ClipData.newRawUri("", fu));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "شارك نتيجة الفرز"));
            });
        }).start();
    }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_SHORT).show(); }
}
