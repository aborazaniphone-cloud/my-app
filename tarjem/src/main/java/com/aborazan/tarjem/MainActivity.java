package com.aborazan.tarjem;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.common.model.DownloadConditions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.aborazan.tarjem.Ui.*;

/** ترجم 1688: setup, settings, and a box to translate any Chinese text. */
public class MainActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(ORANGE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(ORANGE);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "译 ترجم 1688", 26, WHITE, true));
        header.addView(tv(this, "الكلام الصيني يتترجم فوقه بمكانه", 13, PEACH, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() { super.onResume(); render(); }

    private void render() {
        list.removeAllViews();
        android.content.SharedPreferences p = Prefs.p(this);

        // ---- on / off
        LinearLayout setup = card(this);
        setup.addView(tv(this, "⚙️ التشغيل", 17, INK, true));
        boolean on = Bubble.on();
        setup.addView(tv(this, on ? "✅ الفقاعة شغالة: افتح 1688 وبتطلع لك."
                : "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة ترجم 1688.", 14, on ? OK : MUTED, false));
        if (!on) setup.addView(button(this, "شغّل الفقاعة", ORANGE, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), full(this, 46, 8));
        setup.addView(tv(this, "\nطريقة الاستخدام:\n"
                + "• اضغط الفقاعة 译 ← تنكتب الترجمة فوق الصيني.\n"
                + "• اضغطها مرة ثانية (✕) ← ترجع الشاشة مثل ما كانت.\n"
                + "• ضغطة مطوّلة ← الترجمة التلقائية (تشتغل لحالها بعد كل تمرير وكل صفحة). الإطار الأخضر يعني إنها شغالة.\n"
                + "• تقدر تسحب الفقاعة لأي مكان.", 13, MUTED, false));
        list.addView(setup);

        // ---- settings
        LinearLayout s = card(this);
        s.addView(tv(this, "🔧 الإعدادات", 17, INK, true));
        boolean ar = !"en".equals(Prefs.lang(this));
        LinearLayout row = new LinearLayout(this);
        row.addView(button(this, (ar ? "✓ " : "") + "عربي", ar ? ORANGE : PALE, ar ? WHITE : INK,
                v -> { p.edit().putString("lang", "ar").apply(); Bubble.reload(); render(); }), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        p2.setMarginStart(dp(this, 8));
        row.addView(button(this, (!ar ? "✓ " : "") + "English", !ar ? ORANGE : PALE, !ar ? WHITE : INK,
                v -> { p.edit().putString("lang", "en").apply(); Bubble.reload(); render(); }), p2);
        s.addView(tv(this, "لغة الترجمة (أسماء المنتجات أحياناً أوضح بالإنجليزي):", 13, MUTED, false));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(this, 6);
        s.addView(row, rp);

        boolean auto = Prefs.auto(this);
        s.addView(button(this, (auto ? "🟢 " : "⚪ ") + "الترجمة التلقائية بعد التمرير: " + (auto ? "شغالة" : "مطفية"), PALE, INK,
                v -> { p.edit().putBoolean("auto", !auto).apply(); Bubble.reload(); render(); }), full(this, 44, 10));

        boolean img = Prefs.images(this);
        boolean canImg = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        s.addView(button(this, (img && canImg ? "🟢 " : "⚪ ") + "ترجمة الكلام اللي داخل الصور: " + (!canImg ? "يحتاج أندرويد 11" : img ? "شغالة" : "مطفية"), PALE, INK,
                v -> { if (canImg) { p.edit().putBoolean("images", !img).apply(); render(); } }), full(this, 44, 8));

        s.addView(button(this, "📱 التطبيقات اللي تطلع فيها الفقاعة (" + Prefs.apps(this).size() + ")", PALE, INK, v -> pickApps()), full(this, 44, 8));
        s.addView(button(this, "⬇️ نزّل الترجمة بدون نت (احتياط)", PALE, INK, v -> downloadOffline()), full(this, 44, 8));
        s.addView(tv(this, "الترجمة تكون من قوقل عن طريق النت لأنها أدق. لو انقطع النت يستخدم الترجمة اللي على الجوال إذا نزّلتها (حوالي 30 ميقا).", 12, MUTED, false));
        list.addView(s);

        // ---- translate any text
        LinearLayout t = card(this);
        t.addView(tv(this, "📝 ترجم نص", 17, INK, true));
        t.addView(tv(this, "الصق كلام صيني (مثلاً رسالة من المورد) واضغط ترجم. وتقدر من أي تطبيق تحدد الكلام ← «ترجم من الصيني».", 12, MUTED, false));
        EditText in = input(this, "", "الصق الكلام الصيني هنا", true);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, -2);
        ip.topMargin = dp(this, 8);
        t.addView(in, ip);
        TextView out = tv(this, "", 16, INK, false);
        out.setTextIsSelectable(true);
        out.setPadding(0, dp(this, 10), 0, 0);
        LinearLayout r2 = new LinearLayout(this);
        r2.addView(button(this, "📋 الصق", PALE, INK, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData cd = cm.getPrimaryClip();
            if (cd != null && cd.getItemCount() > 0 && cd.getItemAt(0).getText() != null) in.setText(cd.getItemAt(0).getText());
        }), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, dp(this, 44), 2);
        p3.setMarginStart(dp(this, 8));
        r2.addView(button(this, "译 ترجم", ORANGE, WHITE, v -> {
            String src = in.getText().toString().trim();
            if (src.isEmpty()) return;
            out.setText("⏳ ...");
            String lang = Prefs.lang(this);
            new Thread(() -> {
                String res = Tr.one(src, lang);
                runOnUiThread(() -> out.setText(res));
            }).start();
        }), p3);
        t.addView(r2, rp);
        t.addView(out);
        list.addView(t);

        TextView credit = tv(this, "برمجة وتصميم أحمد الزهراني", 12, MUTED, false);
        credit.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        credit.setPadding(0, dp(this, 14), 0, 0);
        list.addView(credit);
    }

    private void pickApps() {
        PackageManager pm = getPackageManager();
        List<ResolveInfo> all = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        List<String[]> apps = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (ResolveInfo r : all) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            apps.add(new String[]{String.valueOf(r.loadLabel(pm)), pkg});
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        Set<String> chosen = Prefs.apps(this);
        String[] names = new String[apps.size()];
        boolean[] checks = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            names[i] = apps.get(i)[0];
            checks[i] = chosen.contains(apps.get(i)[1]) || apps.get(i)[1].contains("1688");
        }
        new AlertDialog.Builder(this).setTitle("وين تطلع الفقاعة؟")
                .setMultiChoiceItems(names, checks, (d, i, c) -> checks[i] = c)
                .setPositiveButton("حفظ", (d, w) -> {
                    HashSet<String> s = new HashSet<>();
                    for (int i = 0; i < apps.size(); i++) if (checks[i]) s.add(apps.get(i)[1]);
                    if (!seenPkg(apps, Prefs.P1688)) s.add(Prefs.P1688); // 1688 stays on even if it isn't installed yet
                    Prefs.p(this).edit().putStringSet("apps", s).apply();
                    Bubble.reload();
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private static boolean seenPkg(List<String[]> apps, String pkg) {
        for (String[] a : apps) if (a[1].equals(pkg)) return true;
        return false;
    }

    private void downloadOffline() {
        toast("⏳ جاري التنزيل…");
        String lang = Prefs.lang(this);
        Tr.translator(lang).downloadModelIfNeeded(new DownloadConditions.Builder().build())
                .addOnSuccessListener(x -> toast("✅ تنزلت. الحين تشتغل الترجمة حتى بدون نت"))
                .addOnFailureListener(e -> toast("ما تنزلت، تأكد من النت وجرب مرة ثانية"));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
