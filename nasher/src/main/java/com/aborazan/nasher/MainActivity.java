package com.aborazan.nasher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

import static com.aborazan.nasher.Ui.*;

/** «ناشر»: his ads, and the doors to Haraj. */
public class MainActivity extends Activity {
    private LinearLayout list;
    private int latest;            // a newer version's number, once known
    private String latestName = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(round(this, GREEN, 18));
        head.setPadding(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        head.addView(tv(this, "ناشر 📣", 24, WHITE, true));
        head.addView(tv(this, "إعلانك تكتبه مرة، وينشر ويتحدث في حراج من هنا", 13, 0xFFDCE7DF, false));
        col.addView(head);

        col.addView(row(
                button(this, "➕ إعلان جديد", GOLD, INK, v -> startActivity(new Intent(this, AdActivity.class))),
                button(this, "🌐 افتح حراج", WHITE, INK, v -> startActivity(new Intent(this, HarajActivity.class)))));
        col.addView(row(
                button(this, "🔄 حدّث الكل", WHITE, INK, v -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_REFRESH_ALL, true))),
                button(this, "⚙️ الإعدادات", WHITE, INK, v -> settings())));
        col.addView(row(
                button(this, "⬆️ تحديث التطبيق", WHITE, INK, v -> updateNow()),
                button(this, "ℹ️ نسختك " + Updater.myName(this), PALE, MUTED, v -> updateNow())));

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);

        TextView by = tv(this, "برمجة وتصميم أحمد الزهراني", 11, MUTED, false);
        by.setGravity(Gravity.CENTER);
        by.setPadding(0, dp(this, 20), 0, 0);
        col.addView(by, new LinearLayout.LayoutParams(-1, -2));

        setContentView(sv);
        Reminder.schedule(this);
    }

    @Override protected void onResume() {
        super.onResume();
        fillList();
        Updater.check(this, (code, name) -> {
            if (code > Updater.myCode(this)) { latest = code; latestName = name; fillList(); }
        });
    }

    /** «⬆️ تحديث التطبيق»: newer → download and install; else say so. */
    private void updateNow() {
        android.widget.Toast.makeText(this, "🔎 يشيك على آخر نسخة…", android.widget.Toast.LENGTH_SHORT).show();
        Updater.check(this, (code, name) -> {
            if (code == 0) { android.widget.Toast.makeText(this, "ما قدرت أشيك — تأكد من النت", android.widget.Toast.LENGTH_LONG).show(); return; }
            if (code <= Updater.myCode(this)) { android.widget.Toast.makeText(this, "✅ عندك آخر نسخة (" + Updater.myName(this) + ")", android.widget.Toast.LENGTH_LONG).show(); return; }
            new AlertDialog.Builder(this).setTitle("⬆️ نسخة " + (name.isEmpty() ? "جديدة" : name) + " جاهزة")
                    .setMessage("نسختك " + Updater.myName(this) + ". أنزّل الجديدة وأفتح لك التثبيت؟\n\nإعلاناتك وخطواتك المحفوظة تبقى زي ما هي.")
                    .setPositiveButton("حدّث", (d, w) -> Updater.install(this))
                    .setNegativeButton("بعدين", null).show();
        });
    }

    private LinearLayout row(View a, View b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 8), 0, 0);
        r.setLayoutParams(rp);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
        p1.setMargins(dp(this, 4), 0, dp(this, 4), 0);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
        p2.setMargins(dp(this, 4), 0, dp(this, 4), 0);
        r.addView(a, p1);
        r.addView(b, p2);
        return r;
    }

    private void fillList() {
        list.removeAllViews();
        if (latest > Updater.myCode(this)) {
            LinearLayout up = card(this);
            up.setBackground(round(this, GOLD, 16));
            up.addView(tv(this, "⬆️ نسخة " + (latestName.isEmpty() ? "جديدة" : latestName) + " جاهزة — اضغط هنا للتحديث", 15, INK, true));
            up.setOnClickListener(v -> Updater.install(this));
            list.addView(up);
        }
        List<Ad> ads = Ad.all(this);
        int live = 0, sold = 0;
        for (Ad a : ads) { if (a.posted() && a.hasUrl()) live++; if (a.sold()) sold++; }
        String sum = ads.isEmpty() ? "ما عندك إعلانات للحين. اضغط «➕ إعلان جديد»."
                : "📊 " + ads.size() + " إعلان · 🟢 " + live + " منشور · ✅ " + sold + " مباع";
        if (Prefs.remindOn(this)) sum += String.format(java.util.Locale.US, "\n⏰ تذكير التحديث كل يوم %02d:%02d", Prefs.hour(this), Prefs.minute(this));
        long last = Prefs.lastRefreshAll(this);
        if (last > 0) sum += "\n🔄 آخر تحديث للكل: " + ago(last);
        TextView s = tv(this, sum, 13, MUTED, false);
        s.setPadding(dp(this, 8), dp(this, 14), dp(this, 8), dp(this, 4));
        list.addView(s);

        for (Ad a : ads) {
            LinearLayout card = card(this);
            card.setOnClickListener(v -> startActivity(new Intent(this, AdActivity.class).putExtra("id", a.id)));
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            if (!a.photos.isEmpty()) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(thumb(a.photos.get(0)));
                iv.setBackground(round(this, PALE, 10));
                iv.setClipToOutline(true);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56));
                ip.setMarginEnd(dp(this, 10));
                top.addView(iv, ip);
            }
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(tv(this, a.title.isEmpty() ? "(بدون عنوان)" : a.title, 15, INK, true));
            String line = a.statusText() + (a.price.isEmpty() ? "" : " · " + a.price + " ريال") + (a.photos.isEmpty() ? "" : " · 🖼 " + a.photos.size());
            if (a.refreshedAt > 0) line += "\n🔄 آخر تحديث: " + ago(a.refreshedAt);
            txt.addView(tv(this, line, 12, a.sold() ? OK : MUTED, false));
            top.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(top);
            list.addView(card);
        }
    }

    static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "الحين";
        if (m < 60) return "قبل " + m + " دقيقة";
        long h = m / 60;
        if (h < 24) return "قبل " + h + " ساعة";
        return "قبل " + (h / 24) + " يوم";
    }

    private Bitmap thumb(String path) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 8;
        return BitmapFactory.decodeFile(path, o);
    }

    /** The learnt steps: see them, delete one. */
    private void manageSteps() {
        java.util.List<String> names = Recipes.names(this);
        if (names.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("🧭 خطوات النشر")
                    .setMessage("ما فيه خطوات محفوظة للحين.\n\nافتح إعلان ← «🚀 انشر في حراج» ← «🎓 علّمني خطوات جديدة»، وانشره بنفسك مرة وحدة.")
                    .setPositiveButton("تمام", null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("🧭 خطوات النشر")
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    String n = names.get(w);
                    new AlertDialog.Builder(this).setTitle("🧭 " + n)
                            .setMessage(Recipes.describe(Recipes.get(this, n)))
                            .setPositiveButton("تمام", null)
                            .setNegativeButton("🗑 احذفها", (x, y) -> { Recipes.delete(this, n); fillList(); })
                            .show();
                })
                .setNegativeButton("إغلاق", null).show();
    }

    private void settings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        box.addView(tv(this, "مدينتك (تنكتب في كل إعلان)", 12, MUTED, false));
        EditText city = input(this, Prefs.city(this), "مثل: الرياض", false);
        box.addView(city);
        box.addView(tv(this, "\nآخر سطر في كل إعلان", 12, MUTED, false));
        EditText sig = input(this, Prefs.signature(this), "مثل: للتواصل على الخاص", true);
        sig.setMinLines(2);
        box.addView(sig);
        box.addView(tv(this, "\nكم ثانية بين إعلان وإعلان وقت التحديث", 12, MUTED, false));
        EditText gap = input(this, String.valueOf(Prefs.gap(this)), "25", false);
        gap.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(gap);
        Switch on = new Switch(this);
        on.setText("⏰ ذكّرني أحدّث إعلاناتي كل يوم");
        on.setChecked(Prefs.remindOn(this));
        on.setPadding(0, dp(this, 14), 0, 0);
        box.addView(on);
        final int[] hm = {Prefs.hour(this), Prefs.minute(this)};
        TextView time = button(this, String.format(java.util.Locale.US, "الوقت: %02d:%02d", hm[0], hm[1]), PALE, INK, null);
        time.setOnClickListener(v -> new TimePickerDialog(this, (tp, h, m) -> {
            hm[0] = h; hm[1] = m;
            time.setText(String.format(java.util.Locale.US, "الوقت: %02d:%02d", h, m));
        }, hm[0], hm[1], false).show());
        box.addView(time, full(this, 44, 8));
        Switch auto = new Switch(this);
        auto.setText("🚀 انشر بدون ما تسألني «أنشر؟»");
        auto.setChecked(Prefs.autoPublish(this));
        auto.setPadding(0, dp(this, 16), 0, 0);
        box.addView(auto);
        int nSteps = Recipes.names(this).size();
        box.addView(button(this, "🧭 خطوات النشر المحفوظة (" + nSteps + ")", PALE, INK, v -> manageSteps()), full(this, 44, 12));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("⚙️ الإعدادات")
                .setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    Prefs.city(this, city.getText().toString());
                    Prefs.signature(this, sig.getText().toString());
                    try { Prefs.gap(this, Integer.parseInt(gap.getText().toString().trim())); } catch (Exception ignored) {}
                    Prefs.remind(this, on.isChecked(), hm[0], hm[1]);
                    Prefs.autoPublish(this, auto.isChecked());
                    if (on.isChecked() && Build.VERSION.SDK_INT >= 33
                            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    Reminder.schedule(this);
                    fillList();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
