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

/** Add or change a catalog item (name, description, price, photos) or a ready post (name, text, photos). */
public class EditActivity extends Activity {
    private static final int PICK = 3;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String kind;
    private Data.Entry e;
    private EditText title, desc, price;
    private LinearLayout photos;
    private TextView photoNote;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        kind = getIntent().getStringExtra("kind");
        if (kind == null) kind = Data.ITEMS;
        String id = getIntent().getStringExtra("id");
        e = id == null ? null : Data.find(this, kind, id);
        boolean isNew = e == null;
        if (e == null) e = new Data.Entry();
        boolean item = Data.ITEMS.equals(kind);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView head = tv(this, (isNew ? (item ? "➕ صنف جديد" : "➕ عرض جديد") : (item ? "✏️ تعديل الصنف" : "✏️ تعديل العرض")),
                22, 0xFFF3E9D2, true);
        head.setBackgroundColor(GREEN);
        head.setPadding(dp(this, 18), dp(this, 16), dp(this, 18), dp(this, 16));
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout c = card(this);
        c.addView(tv(this, item ? "اسم الصنف" : "اسم العرض (لك أنت، ما ينرسل)", 14, MUTED, false));
        title = input(this, e.title, item ? "مثال: دهن كمبودي سوبر" : "مثال: عرض الخميس", false);
        c.addView(title, lp(50));
        c.addView(gap(tv(this, item ? "الوصف" : "نص العرض (هذا اللي ينرسل)", 14, MUTED, false)));
        desc = input(this, e.desc, item ? "مثال: تولة 12 جرام، ريحة ثقيلة، أصلي 100%" : "اكتب العرض كامل…", true);
        c.addView(desc, lp(-2));
        if (item) {
            c.addView(gap(tv(this, "السعر", 14, MUTED, false)));
            price = input(this, e.price, "مثال: 1500 ريال", false);
            c.addView(price, lp(50));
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
                    .setPositiveButton("احذف", (x, y) -> { Data.remove(this, kind, e.id); finish(); })
                    .setNegativeButton("لا", null).show());
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(this, 52), 1);
            dlp.setMarginStart(dp(this, 8));
            bar.addView(del, dlp);
        }
        root.addView(bar);
        setContentView(root);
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
        if (price != null) e.price = price.getText().toString().trim();
        if (e.title.isEmpty() && e.desc.isEmpty() && e.images.isEmpty() && e.videos.isEmpty()) {
            Toast.makeText(this, "اكتب شي أو أضف صورة", Toast.LENGTH_LONG).show();
            return;
        }
        if (e.title.isEmpty()) e.title = e.desc.length() > 25 ? e.desc.substring(0, 25) + "…" : e.desc;
        Data.put(this, kind, e);
        finish();
    }
}
