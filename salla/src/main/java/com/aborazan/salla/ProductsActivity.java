package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

import static com.aborazan.salla.Ui.*;

/** «منتجاتي»: the products read from Salla — default ⭐, international 🌍, and a short name for each. */
public class ProductsActivity extends Activity {
    private LinearLayout list;
    private EditText search;
    private List<Catalog.Product> all;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "📦 منتجاتي", 24, WHITE, true));
        header.addView(tv(this, "⭐ المنتج الافتراضي  •  🌍 منتج الدولي  •  اضغط المنتج تكتب له اسم مختصر", 12, MINT, false));
        root.addView(header);

        LinearLayout top = column(this);
        top.addView(button(this, "🔄 جيب منتجاتي من سلة", TEAL, WHITE, v -> sync()), full(this, 48, 4));
        TextView reset = tv(this, "🗑 صفّر منتجاتي", 14, RED, true);
        reset.setGravity(Gravity.CENTER);
        reset.setPadding(0, dp(this, 4), 0, dp(this, 4));
        reset.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("🗑 صفّر منتجاتي")
                .setMessage("أكيد تمسح كل المنتجات وصورها وأسماءها المختصرة؟ بعدها تجيبها من سلة من جديد.\n(⭐ و🌍 يبقون، ويرجعون لمنتجاتهم بعد الجلب)")
                .setPositiveButton("امسح", (d, w) -> {
                    Catalog.clear(this);
                    all = Catalog.all(this);
                    render();
                    Toast.makeText(this, "انمسحت المنتجات — اضغط «🔄 جيب منتجاتي من سلة»", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("لا", null).show());
        top.addView(reset);
        search = input(this, "", "🔎 ابحث في منتجاتك", false);
        top.addView(search, full(this, 46, 6));
        root.addView(top);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { render(); }
        });

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override protected void onResume() { super.onResume(); all = Catalog.all(this); render(); }

    private void sync() {
        if (!Bubble.on()) { Toast.makeText(this, "شغّل الفقاعة أول", Toast.LENGTH_LONG).show(); return; }
        String pkg = QuickActivity.sallaApp(this);
        Intent i = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { Toast.makeText(this, "ما لقيت تطبيق سلة", Toast.LENGTH_LONG).show(); return; }
        Bubble.syncProducts = true;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        Toast.makeText(this, "🔄 أفتح سلة وأقرأ منتجاتك… لا تلمس الشاشة لين يخلص", Toast.LENGTH_LONG).show();
    }

    private void render() {
        list.removeAllViews();
        String def = Store.product(this), intl = Order.prefs(this).getString("pIntl", "").trim();
        if (all.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, "ما فيه منتجات للحين. اضغط «🔄 جيب منتجاتي من سلة» — يفتح سلة ويقرأ كل منتج باسمه وسعره وصورته.", 14, MUTED, false));
            list.addView(c);
            return;
        }
        String q = Catalog.key(search.getText().toString());
        int shown = 0;
        list.addView(tv(this, "  " + all.size() + " منتج", 13, MUTED, true));
        for (Catalog.Product p : all) {
            if (!q.isEmpty() && !Catalog.key(p.name + " " + p.alias).contains(q)) continue;
            if (++shown > 300) break;
            LinearLayout row = card(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView im = new ImageView(this);
            im.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap bm = p.img.isEmpty() ? null : BitmapFactory.decodeFile(new File(Catalog.imgDir(this), p.img).getPath());
            if (bm != null) im.setImageBitmap(bm); else im.setBackground(round(this, PALE, 10));
            row.addView(im, new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56)));
            LinearLayout txt = column(this);
            txt.setPadding(dp(this, 10), 0, dp(this, 6), 0);
            txt.addView(tv(this, p.name, 14, INK, true));
            txt.addView(tv(this, (p.price.isEmpty() ? "بدون سعر" : p.price + " ريال") + (p.alias.isEmpty() ? "" : "   •  مختصر: " + p.alias), 12, MUTED, false));
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            boolean isDef = p.name.equals(def), isIntl = p.name.equals(intl);
            TextView star = tv(this, isDef ? "⭐" : "☆", 24, isDef ? GOLD : MUTED, false);
            star.setPadding(dp(this, 6), 0, dp(this, 6), 0);
            star.setOnClickListener(v -> {
                Order.prefs(this).edit().putString("pName", p.name).putString("pPrice", p.price).putBoolean("storeDone", true).apply();
                Toast.makeText(this, "⭐ صار المنتج الافتراضي", Toast.LENGTH_SHORT).show();
                render();
            });
            row.addView(star);
            TextView globe = tv(this, isIntl ? "🌍" : "🌐", 22, MUTED, false);
            globe.setAlpha(isIntl ? 1f : 0.35f);
            globe.setOnClickListener(v -> {
                Order.prefs(this).edit().putString("pIntl", isIntl ? "" : p.name).apply();
                Toast.makeText(this, isIntl ? "الدولي يرجع للمنتج الافتراضي" : "🌍 صار منتج الطلبات الدولية", Toast.LENGTH_SHORT).show();
                render();
            });
            row.addView(globe);
            row.setOnClickListener(v -> editAlias(p));
            list.addView(row);
        }
    }

    private void editAlias(Catalog.Product p) {
        EditText in = input(this, p.alias, "مثال: كوكو ربع", false);
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.addView(tv(this, p.name, 14, INK, true));
        box.addView(tv(this, "اسم مختصر تكتبه في رسالة الطلب بدل الاسم الكامل:", 12, MUTED, false));
        box.addView(in, full(this, 48, 6));
        new AlertDialog.Builder(this).setTitle("✏️ اسم مختصر").setView(box)
                .setPositiveButton("حفظ", (d, w) -> { p.alias = in.getText().toString().trim(); Catalog.save(this, all); render(); })
                .setNegativeButton("إلغاء", null).show();
    }
}
