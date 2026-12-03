package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/** The code screen: the only screen until this phone's code is in devices.txt. */
public class LicenseActivity extends Activity {
    private TextView status;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL2);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(dp(this, 18), dp(this, 30), dp(this, 18), dp(this, 30));
        sv.addView(col);

        TextView t = tv(this, "مساعد الطلبات", 24, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "التطبيق يشتغل بعد التفعيل. أرسل كود جهازك لأحمد، وإذا فعّله اضغط «تحقق».", 14, MUTED, false));

        LinearLayout card = card(this);
        card.addView(tv(this, "كود جهازك", 13, MUTED, false));
        TextView code = tv(this, License.code(this), 34, DEEP, true);
        code.setGravity(Gravity.CENTER);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        code.setTextIsSelectable(true);
        code.setLetterSpacing(0.08f);
        card.addView(code, new LinearLayout.LayoutParams(-1, -2));
        card.addView(button(this, "💬 أرسل الكود لأحمد", OK, WHITE, v -> send()), full(this, 48, 10));
        card.addView(button(this, "📋 انسخ الكود", PALE, INK, v -> copy()), full(this, 44, 8));
        col.addView(card);

        status = tv(this, "", 15, INK, true);
        status.setPadding(dp(this, 6), dp(this, 12), dp(this, 6), dp(this, 6));
        col.addView(status);
        col.addView(button(this, "🔄 تحقق", TEAL, WHITE, v -> check()), full(this, 48, 6));

        TextView own = tv(this, "🔑 أنا المالك", 14, MUTED, true);
        own.setPadding(dp(this, 6), dp(this, 28), dp(this, 6), dp(this, 6));
        own.setOnClickListener(v -> ownerLogin(this, this::open));
        col.addView(own);


        setContentView(sv);
        check();
    }

    private void show() {
        String s = License.p(this).getString("state", License.NONE);
        long until = License.p(this).getLong("until", 0);
        if (License.allowed(this)) status.setText("✅ مفعّل");
        else if (License.EXPIRED.equals(s)) { status.setText("⛔ انتهت التجربة (" + License.dayOf(until) + ")، كلّم أحمد"); status.setTextColor(RED); }
        else if (License.OK.equals(s)) { status.setText("📶 تحتاج نت عشان أتحقق من التفعيل"); status.setTextColor(ORANGE); }
        else { status.setText("⛔ جهازك غير مفعّل، أرسل الكود لأحمد"); status.setTextColor(RED); }
    }

    private void check() {
        if (busy) return;
        busy = true;
        status.setTextColor(INK);
        status.setText("⏳ يتحقق…");
        new Thread(() -> {
            String s = License.check(getApplicationContext());
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing()) return;
                if (s == null && !License.allowed(this)) { status.setText("📶 ما قدرت أتحقق، تأكد من النت واضغط «تحقق»"); status.setTextColor(ORANGE); return; }
                if (License.allowed(this)) open(); else show();
            });
        }).start();
    }

    private void open() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private void copy() {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("code", License.code(this)));
        Toast.makeText(this, "انتسخ الكود ✅", Toast.LENGTH_SHORT).show();
    }

    private void send() {
        String msg = "السلام عليكم، أبي تفعيل مساعد الطلبات\nكود جهازي: " + License.code(this);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + Store.DEV_PHONE + "?text=" + Uri.encode(msg))));
        } catch (Exception e) { copy(); }
    }

    @Override
    public void onBackPressed() { finishAffinity(); }

    /** «أنا المالك»: his GitHub key → this phone is written in the file as مالك (that save is the key's test). */
    static void ownerLogin(Activity a, Runnable done) {
        EditText key = input(a, License.token(a), "ألصق مفتاح GitHub هنا", false);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 18);
        box.setPadding(p, dp(a, 6), p, 0);
        box.addView(tv(a, "مرة وحدة بس:\n١. اضغط «سوّ المفتاح» (لازم تكون داخل حسابك في GitHub)\n٢. تحت Repository access اختر Only select repositories ← my-app\n٣. اضغط Generate token وانسخ المفتاح\n٤. ارجع هنا والصقه واضغط دخول", 13, INK, false));
        box.addView(button(a, "🌐 سوّ المفتاح في GitHub", TEAL, WHITE, v -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://github.com/settings/personal-access-tokens/new?name=Salla+devices"
                                + "&description=" + Uri.encode("مساعد الطلبات: ملف الأجهزة")
                                + "&target_name=aborazaniphone-cloud&contents=write")));
            } catch (Exception e) { Toast.makeText(a, "افتح github.com من المتصفح", Toast.LENGTH_LONG).show(); }
        }), full(a, 46, 10));
        box.addView(key, full(a, 50, 10));
        box.addView(tv(a, "المفتاح يتحفظ على هذا الجهاز بس.", 12, MUTED, false));
        new AlertDialog.Builder(a)
                .setTitle("🔑 دخول المالك")
                .setView(box)
                .setPositiveButton("دخول", (d, w) -> {
                    String tok = key.getText().toString().trim();
                    if (tok.isEmpty()) return;
                    String old = License.token(a);
                    License.p(a).edit().putString("token", tok).apply();
                    Toast.makeText(a, "⏳ يتحقق من المفتاح…", Toast.LENGTH_SHORT).show();
                    String me = License.code(a);
                    new Thread(() -> {
                        String err = null;
                        try {
                            License.edit(a.getApplicationContext(), "مالك: " + me, doc -> {
                                License.Entry e = License.find(doc.list, me);
                                if (e == null) doc.list.add(new License.Entry(me, License.OWNER, "أحمد " + Build.MODEL.replaceAll("\\s+", "_")));
                                else e.status = License.OWNER;
                            });
                        } catch (Exception ex) { err = ex.getMessage(); }
                        final String fe = err;
                        a.runOnUiThread(() -> {
                            if (fe != null) {
                                License.p(a).edit().putString("token", old).apply();
                                Toast.makeText(a, "⛔ " + fe, Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(a, "✅ هذا الجهاز صار مالك", Toast.LENGTH_SHORT).show();
                                done.run();
                            }
                        });
                    }).start();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
