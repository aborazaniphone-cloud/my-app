package com.aborazan.shop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

import static com.aborazan.shop.Ui.*;

/** Add or change an ad: its name (yours), the words it sends, a price and a section (both optional), photos and videos. */
public class EditActivity extends Activity {
    private static final int PICK = 3;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Data.Entry e;
    private EditText title, desc, price, sectionIn;
    private LinearLayout photos;
    private TextView photoNote;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        String id = getIntent().getStringExtra("id");
        e = id == null ? null : Data.find(this, Data.POSTS, id);
        boolean isNew = e == null;
        if (e == null) {
            e = new Data.Entry();
            String sec = getIntent().getStringExtra("section");
            if (sec != null) e.section = sec;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView head = tv(this, isNew ? "➕ إعلان جديد" : "✏️ تعديل الإعلان", 22, 0xFFF3E9D2, true);
        head.setBackgroundColor(GREEN);
        head.setPadding(dp(this, 18), dp(this, 16), dp(this, 18), dp(this, 16));
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout c = card(this);
        c.addView(tv(this, "اسم الإعلان (لك أنت عشان تلقاه، ما ينرسل)", 14, MUTED, false));
        title = input(this, e.title, "مثال: دهن كمبودي سوبر", false);
        c.addView(title, lp(50));
        c.addView(gap(tv(this, "نص الإعلان (هذا اللي ينرسل)", 14, MUTED, false)));
        desc = input(this, e.desc, "اكتب إعلانك كامل…", true);
        c.addView(desc, lp(-2));
        LinearLayout tr = new LinearLayout(this);
        tr.addView(button(this, "📝 قالب جاهز", PALE, INK, v -> pickTemplate()), new LinearLayout.LayoutParams(0, dp(this, 42), 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
        sp.setMarginStart(dp(this, 6));
        tr.addView(button(this, "⭐ احفظه قالب", PALE, INK, v -> saveTemplate()), sp);
        c.addView(tr, lp(-2));
        c.addView(gap(tv(this, "السعر (اختياري — ينكتب تحت النص: «السعر: …»)", 14, MUTED, false)));
        price = input(this, e.price, "مثال: 1100 ريال", false);
        c.addView(price, lp(50));
        c.addView(gap(tv(this, "القسم (اختياري — يساعدك تلقاه بين إعلاناتك)", 14, MUTED, false)));
        sectionIn = input(this, e.section, "مثال: عود، بخور، دهن", false);
        c.addView(sectionIn, lp(50));
        ArrayList<String> secs = Ads.sections(Data.load(this, Data.POSTS));
        if (!secs.isEmpty()) {
            HorizontalScrollView shs = new HorizontalScrollView(this);
            shs.setHorizontalScrollBarEnabled(false);
            LinearLayout srow = new LinearLayout(this);
            for (String s : secs) {
                Button sb = button(this, s, PALE, INK, v -> { sectionIn.setText(s); sectionIn.setSelection(s.length()); });
                sb.setTextSize(13);
                LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(-2, dp(this, 36));
                sbp.setMarginEnd(dp(this, 6));
                srow.addView(sb, sbp);
            }
            shs.addView(srow);
            c.addView(shs, lp(-2));
        }
        col.addView(c);

        LinearLayout pc = card(this);
        pc.addView(tv(this, "📷 الصور والفيديو", 17, INK, true));
        photoNote = tv(this, "", 13, MUTED, false);
        pc.addView(photoNote);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        photos = new LinearLayout(this);
        photos.setPadding(0, dp(this, 8), 0, dp(this, 8));
        hs.addView(photos);
        pc.addView(hs);
        pc.addView(button(this, "➕ أضف صور أو فيديو", PALE, INK, v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"})
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, PICK);
        }), full(this, 46, 4));
        col.addView(pc);
        paintPhotos();

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(GREEN);
        bar.setPadding(dp(this, 10), dp(this, 10), dp(this, 10), dp(this, 10));
        Button save = button(this, "💾 احفظ", GOLD, INK, v -> save());
        save.setTextSize(16);
        bar.addView(save, new LinearLayout.LayoutParams(0, dp(this, 52), 2));
        if (!isNew) {
            Button del = button(this, "🗑 احذف", GREEN2, 0xFFF3E9D2, v -> new AlertDialog.Builder(this)
                    .setMessage("تحذف \"" + e.title + "\"؟")
                    .setPositiveButton("احذف", (x, y) -> {
                        if (e.id.equals(Publish.postId(this))) Publish.stop(this);
                        Data.remove(this, Data.POSTS, e.id);
                        finish();
                    })
                    .setNegativeButton("لا", null).show());
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(this, 52), 1);
            dlp.setMarginStart(dp(this, 8));
            bar.addView(del, dlp);
        }
        root.addView(bar);
        setContentView(root);
    }

    // ------------------------------------------------------------------ ready-made offer texts

    private static final String[][] TEMPLATES = {
        {"🔥 عرض اليوم", "🔥 عرض اليوم فقط 🔥\n\n[اسم الصنف]\n[الوصف]\n\n💰 السعر: [السعر] ريال بدل [السعر القديم]\n⏳ العرض ينتهي الليلة\n\n📩 للطلب راسلني خاص"},
        {"⚡ كمية محدودة", "⚡ كمية محدودة ⚡\n\n[اسم الصنف]\n[الكمية] فقط\n\n💰 [السعر] ريال\nاللي يحجز أول ياخذ 👌\n\n📩 للحجز خاص"},
        {"🚚 توصيل مجاني", "🚚 توصيل مجاني 🚚\n\nلكل طلب فوق [المبلغ] ريال\n\n[اسم الصنف] — [السعر] ريال\n[اسم الصنف] — [السعر] ريال\n\n📩 اطلب الحين خاص"},
        {"🆕 وصلنا جديد", "🆕 وصلنا جديد 🆕\n\n[اسم الصنف]\n[الوصف]\n\n💰 [السعر] ريال\nشوف المقطع 👆\n\n📩 للطلب خاص"},
        {"🌙 عرض الجمعة", "🌙 جمعة مباركة 🌙\n\nعرض خاص لعملائنا:\n[اسم الصنف] — [السعر] ريال\n\nالعرض لين المغرب بإذن الله\n📩 للطلب خاص"},
        {"🎁 اشتر واحد والثاني", "🎁 عرض الهدية 🎁\n\nاشتر [اسم الصنف] بـ[السعر] ريال\nوخذ [الهدية] هدية مجاناً\n\nلين نفاد الكمية\n📩 للطلب خاص"},
        {"💯 تصفية", "💯 تصفية 💯\n\n[اسم الصنف]\nكان بـ[السعر القديم] — الحين [السعر] ريال فقط\n\nآخر الكمية\n📩 خاص"},
    };

    private ArrayList<String[]> templates() {
        ArrayList<String[]> out = new ArrayList<>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(Data.prefs(this).getString("templates", "[]"));
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.getJSONObject(i);
                out.add(new String[]{"⭐ " + o.optString("n"), o.optString("t"), "mine"});
            }
        } catch (Exception ignored) {}
        for (String[] t : TEMPLATES) out.add(new String[]{t[0], t[1], ""});
        return out;
    }

    private void pickTemplate() {
        ArrayList<String[]> all = templates();
        String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) names[i] = all.get(i)[0];
        new AlertDialog.Builder(this).setTitle("📝 اختر قالب")
                .setItems(names, (d, w) -> {
                    String t = all.get(w)[1];
                    Runnable put = () -> {
                        desc.setText(t);
                        int at = t.indexOf('[');
                        desc.requestFocus();
                        if (at >= 0) desc.setSelection(at, Math.max(at, t.indexOf(']', at) + 1)); else desc.setSelection(t.length());
                        Toast.makeText(this, "غيّر الكلام اللي بين [ ] بمعلومات عرضك", Toast.LENGTH_LONG).show();
                    };
                    if (desc.getText().toString().trim().isEmpty()) put.run();
                    else new AlertDialog.Builder(this).setMessage("بيمسح النص اللي كاتبه ويحط القالب. أكمل؟")
                            .setPositiveButton("نعم", (x, y) -> put.run()).setNegativeButton("لا", null).show();
                })
                .setNeutralButton("🗑 احذف قوالبي", (d, w) -> deleteTemplates())
                .setNegativeButton("إلغاء", null).show();
    }

    private void saveTemplate() {
        String t = desc.getText().toString().trim();
        if (t.isEmpty()) { Toast.makeText(this, "اكتب نص العرض أول", Toast.LENGTH_SHORT).show(); return; }
        EditText name = input(this, title.getText().toString().trim(), "اسم القالب", false);
        new AlertDialog.Builder(this).setTitle("⭐ احفظه قالب").setView(name)
                .setPositiveButton("احفظ", (d, w) -> {
                    try {
                        org.json.JSONArray a = new org.json.JSONArray(Data.prefs(this).getString("templates", "[]"));
                        String n = name.getText().toString().trim();
                        a.put(new org.json.JSONObject().put("n", n.isEmpty() ? "قالبي " + (a.length() + 1) : n).put("t", t));
                        Data.prefs(this).edit().putString("templates", a.toString()).apply();
                        Toast.makeText(this, "انحفظ ✅ — تلقاه في 📝 قالب جاهز", Toast.LENGTH_SHORT).show();
                    } catch (Exception ignored) {}
                }).setNegativeButton("إلغاء", null).show();
    }

    private void deleteTemplates() {
        ArrayList<String[]> mine = new ArrayList<>();
        for (String[] t : templates()) if ("mine".equals(t[2])) mine.add(t);
        if (mine.isEmpty()) { Toast.makeText(this, "ما عندك قوالب محفوظة", Toast.LENGTH_SHORT).show(); return; }
        String[] names = new String[mine.size()];
        boolean[] del = new boolean[mine.size()];
        for (int i = 0; i < names.length; i++) names[i] = mine.get(i)[0];
        new AlertDialog.Builder(this).setTitle("🗑 اختر اللي تحذفه")
                .setMultiChoiceItems(names, del, (d, w, on) -> del[w] = on)
                .setPositiveButton("احذف", (d, w) -> {
                    org.json.JSONArray keep = new org.json.JSONArray();
                    try {
                        org.json.JSONArray a = new org.json.JSONArray(Data.prefs(this).getString("templates", "[]"));
                        for (int i = 0; i < a.length(); i++) if (i >= del.length || !del[i]) keep.put(a.get(i));
                    } catch (Exception ignored) {}
                    Data.prefs(this).edit().putString("templates", keep.toString()).apply();
                }).setNegativeButton("إلغاء", null).show();
    }

    private LinearLayout.LayoutParams lp(int h) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, h < 0 ? -2 : dp(this, h));
        p.topMargin = dp(this, 4);
        return p;
    }

    private View gap(TextView t) {
        t.setPadding(0, dp(this, 12), 0, 0);
        return t;
    }

    private void paintPhotos() {
        photos.removeAllViews();
        int missing = 0;
        for (String v : e.videos) if (!Data.videoOk(this, v)) missing++;
        photoNote.setText((e.images.isEmpty() && e.videos.isEmpty() ? "ما فيه صور ولا فيديو. تنرسل مع الكلام."
                : Data.mediaLabel(e) + "  •  اضغط ✕ عشان تشيل")
                + "\nالفيديو ما ينسخ داخل التطبيق — لا تحذفه من الاستوديو."
                + (missing > 0 ? "\n⚠️ " + missing + " فيديو انحذف من الاستوديو، شيله وأضفه من جديد." : ""));
        int s = dp(this, 92);
        for (String v : new ArrayList<>(e.videos)) {
            FrameLayout f = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap bm = Data.videoThumb(this, v, s);
            if (bm != null) iv.setImageBitmap(bm);
            iv.setClipToOutline(true);
            iv.setBackground(round(this, Data.videoOk(this, v) ? GREEN2 : RED, 12));
            f.addView(iv, new FrameLayout.LayoutParams(s, s));
            TextView play = tv(this, "🎬", 26, WHITE, false);
            play.setGravity(android.view.Gravity.CENTER);
            f.addView(play, new FrameLayout.LayoutParams(s, s));
            TextView x = tv(this, "✕", 14, WHITE, true);
            x.setGravity(android.view.Gravity.CENTER);
            x.setBackground(round(this, 0xCC000000, 14));
            x.setOnClickListener(vv -> {
                e.videos.remove(v);
                try { getContentResolver().releasePersistableUriPermission(Uri.parse(v), Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (Exception ignored) {}
                paintPhotos();
            });
            FrameLayout.LayoutParams xp = new FrameLayout.LayoutParams(dp(this, 28), dp(this, 28));
            xp.setMargins(dp(this, 4), dp(this, 4), 0, 0);
            f.addView(x, xp);
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(s, s);
            fp.setMarginEnd(dp(this, 8));
            photos.addView(f, fp);
        }
        for (String name : new ArrayList<>(e.images)) {
            FrameLayout f = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap bm = Data.thumb(this, name, s);
            if (bm != null) iv.setImageBitmap(bm);
            iv.setClipToOutline(true);
            iv.setBackground(round(this, PALE, 12));
            f.addView(iv, new FrameLayout.LayoutParams(s, s));
            TextView x = tv(this, "✕", 14, WHITE, true);
            x.setGravity(android.view.Gravity.CENTER);
            x.setBackground(round(this, 0xCC000000, 14));
            x.setOnClickListener(v -> { e.images.remove(name); Data.img(this, name).delete(); paintPhotos(); });
            FrameLayout.LayoutParams xp = new FrameLayout.LayoutParams(dp(this, 28), dp(this, 28));
            xp.setMargins(dp(this, 4), dp(this, 4), 0, 0);
            f.addView(x, xp);
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(s, s);
            fp.setMarginEnd(dp(this, 8));
            photos.addView(f, fp);
        }
    }

    @Override
    protected void onActivityResult(int code, int res, Intent data) {
        super.onActivityResult(code, res, data);
        if (code != PICK || res != RESULT_OK || data == null) return;
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        photoNote.setText("أجهّز الصور…");
        new Thread(() -> {
            ArrayList<String> got = new ArrayList<>(), vids = new ArrayList<>();
            int bad = 0;
            for (Uri u : uris) {
                String type = getContentResolver().getType(u);
                if (type != null && type.startsWith("video")) {
                    try {
                        getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        vids.add(u.toString());
                    } catch (Exception ex) { bad++; }
                } else {
                    try { got.add(Data.copyImage(this, u)); } catch (Exception ex) { bad++; }
                }
            }
            final int badF = bad;
            ui.post(() -> {
                e.images.addAll(got);
                for (String v : vids) if (!e.videos.contains(v)) e.videos.add(v);
                if (badF > 0) Toast.makeText(this, badF + " ملف ما قدرت أقراه", Toast.LENGTH_LONG).show();
                paintPhotos();
            });
        }).start();
    }

    private void save() {
        e.title = title.getText().toString().trim();
        e.desc = desc.getText().toString().trim();
        e.price = price.getText().toString().trim();
        e.section = sectionIn.getText().toString().replaceAll("\\s+", " ").trim();
        if (e.title.isEmpty() && e.desc.isEmpty() && e.images.isEmpty() && e.videos.isEmpty()) {
            Toast.makeText(this, "اكتب شي أو أضف صورة", Toast.LENGTH_LONG).show();
            return;
        }
        if (e.title.isEmpty()) {
            String first = e.desc.split("\n")[0].replace("▪️", "").trim();
            e.title = first.isEmpty() ? "إعلان" : first.length() > 25 ? first.substring(0, 25) + "…" : first;
        }
        // what you edited goes onto the saved ad, so the groups the bubble marked meanwhile stay marked
        Data.Entry saved = Data.find(this, Data.POSTS, e.id);
        if (saved != null) {
            saved.title = e.title; saved.desc = e.desc; saved.price = e.price; saved.section = e.section;
            saved.images.clear(); saved.images.addAll(e.images);
            saved.videos.clear(); saved.videos.addAll(e.videos);
            Data.put(this, Data.POSTS, saved);
        } else Data.put(this, Data.POSTS, e);
        finish();
    }
}
