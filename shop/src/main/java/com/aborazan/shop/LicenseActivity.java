package com.aborazan.shop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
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

import java.util.ArrayList;

import static com.aborazan.shop.Ui.*;

/** التفعيل: the phone's code, the price, «اطلب التفعيل», and for the owner the list of activated phones. */
public class LicenseActivity extends Activity {
    private TextView status;
    private LinearLayout ownerBox;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(dp(this, 18), dp(this, 28), dp(this, 18), dp(this, 30));
        sv.addView(col);

        col.addView(tv(this, "🛍️ اشتراك متجري", 24, GREEN, true));
        status = tv(this, "", 15, INK, true);
        status.setPadding(0, dp(this, 6), 0, dp(this, 4));
        col.addView(status);

        LinearLayout price = card(this);
        price.setBackground(round(this, GREEN, 16));
        boolean launch = License.launchPrice(this);
        if (launch) {
            TextView was = tv(this, License.FULL_PRICE + " ريال", 18, 0xFFCFC5AE, false);
            was.setPaintFlags(was.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            was.setGravity(Gravity.CENTER);
            price.addView(was, new LinearLayout.LayoutParams(-1, -2));
        }
        TextView pr = tv(this, License.price(this) + " ريال", 34, GOLD, true);
        pr.setGravity(Gravity.CENTER);
        price.addView(pr, new LinearLayout.LayoutParams(-1, -2));
        TextView once = tv(this, launch ? "🎉 عرض الإطلاق لأول " + License.LAUNCH_SLOTS + " عميل · سنوياً، والتجديد بنفس السعر"
                : "اشتراك سنوي · يتجدد كل سنة", 15, 0xFFF3E9D2, true);
        once.setGravity(Gravity.CENTER);
        price.addView(once, new LinearLayout.LayoutParams(-1, -2));
        TextView all = tv(this, "كل المميزات بدون حدود: النشر لكل جروباتك وعملائك، وحفظ كل أرقام أعضاء الجروبات.", 13, 0xFFCFC5AE, false);
        all.setGravity(Gravity.CENTER);
        all.setPadding(0, dp(this, 6), 0, 0);
        price.addView(all, new LinearLayout.LayoutParams(-1, -2));
        col.addView(price);

        LinearLayout card = card(this);
        card.addView(tv(this, "كود جهازك", 13, MUTED, false));
        TextView code = tv(this, License.code(this), 34, GREEN, true);
        code.setGravity(Gravity.CENTER);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        code.setTextIsSelectable(true);
        code.setLetterSpacing(0.08f);
        card.addView(code, new LinearLayout.LayoutParams(-1, -2));
        card.addView(tv(this, "١. اضغط «" + askLabel() + "» وأرسل الرسالة\n٢. حوّل " + License.price(this) + " ريال\n٣. إذا تفعّل جهازك اضغط «تحقق»", 14, INK, false));
        card.addView(button(this, "💬 " + askLabel(), OK, WHITE, v -> ask()), full(this, 50, 10));
        card.addView(button(this, "📋 انسخ الكود", PALE, INK, v -> copy()), full(this, 44, 8));
        TextView note = tv(this, "المبلغ ما يسترجع بسبب حظر الرقم أو إيقافه من واتساب.", 12, MUTED, false);
        note.setPadding(0, dp(this, 8), 0, 0);
        card.addView(note);
        col.addView(card);

        col.addView(button(this, "🔄 تحقق من التفعيل", GOLD, INK, v -> check()), full(this, 48, 8));

        ownerBox = new LinearLayout(this);
        ownerBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(ownerBox);

        setContentView(sv);
        show();
        check();
    }

    private void show() {
        status.setTextColor(INK);
        if (License.licensed(this)) {
            status.setText((License.renewSoon(this) ? "⏳ " : "✅ ") + "جهازك " + License.state(this)
                    + (License.renewSoon(this) ? " — جدّد قبل ما ينتهي" : ""));
            status.setTextColor(License.renewSoon(this) ? 0xFFB8741A : OK);
        }
        else if (License.expired(this)) { status.setText("⛔ " + License.YEAR_OVER.replace("\n", " ")); status.setTextColor(RED); }
        else if (License.needsNet(this)) { status.setText("📶 جهازك مفعّل، بس أحتاج نت أتأكد. شغّل النت واضغط «تحقق»"); status.setTextColor(0xFFB8741A); }
        else if (License.inTrial(this)) status.setText("🎁 أنت في التجربة المجانية — باقي " + License.daysLeft(this) + " يوم");
        else { status.setText("⛔ " + License.over(this).replace("\n", " ")); status.setTextColor(RED); }

        ownerBox.removeAllViews();
        if (License.owner(this)) {
            ownerBox.addView(button(this, "👥 إدارة الأجهزة", GREEN2, 0xFFF3E9D2, v -> manage(this)), full(this, 46, 18));
        } else {
            TextView own = tv(this, "🔑 أنا المالك", 14, MUTED, true);
            own.setPadding(dp(this, 6), dp(this, 26), dp(this, 6), dp(this, 6));
            own.setOnClickListener(v -> ownerLogin(this, this::show));
            ownerBox.addView(own);
        }
    }

    private void check() {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            Boolean ok = License.check(getApplicationContext());
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing()) return;
                boolean wasLocked = getIntent().getBooleanExtra("locked", false);
                show();
                if (ok == null) {
                    if (!License.usable(this)) { status.setText("📶 ما قدرت أتحقق، تأكد من النت واضغط «تحقق»"); status.setTextColor(0xFFB8741A); }
                    return;
                }
                if (ok && wasLocked) open();
            });
        }).start();
    }

    private void open() {
        Toast.makeText(this, "✅ جهازك مفعّل", Toast.LENGTH_SHORT).show();
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private String askLabel() {
        return License.expired(this) || License.renewSoon(this) ? "جدّد الاشتراك" : "اطلب الاشتراك";
    }

    private void copy() {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("code", License.code(this)));
        Toast.makeText(this, "انتسخ الكود ✅", Toast.LENGTH_SHORT).show();
    }

    private void ask() {
        try { startActivity(License.askIntent(this)); }
        catch (Exception e) { copy(); Toast.makeText(this, "ما لقيت الواتساب — أرسل الكود للرقم 0599776340", Toast.LENGTH_LONG).show(); }
    }

    @Override
    public void onBackPressed() {
        if (License.usable(this)) super.onBackPressed(); else finishAffinity();
    }

    // ------------------------------------------------------------------ owner

    /** «أنا المالك»: his GitHub key → this phone is written in the list as مالك (that save tests the key). */
    static void ownerLogin(Activity a, Runnable done) {
        EditText key = input(a, License.token(a), "ألصق مفتاح GitHub هنا", false);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 18);
        box.setPadding(p, dp(a, 6), p, 0);
        box.addView(tv(a, "مرة وحدة بس:\n١. اضغط «سوّ المفتاح» (لازم تكون داخل حسابك في GitHub)\n٢. تحت Repository access اختر Only select repositories ← my-app\n٣. اضغط Generate token وانسخ المفتاح\n٤. ارجع هنا والصقه واضغط دخول", 13, INK, false));
        box.addView(button(a, "🌐 سوّ المفتاح في GitHub", GREEN2, WHITE, v -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                        "https://github.com/settings/personal-access-tokens/new?name=Shop+devices"
                                + "&description=" + android.net.Uri.encode("متجري: ملف الأجهزة")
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
                                if (e == null) doc.list.add(new License.Entry(me, License.OWNER, "المالك " + Build.MODEL.replaceAll("\\s+", "_")));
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

    /** «إدارة الأجهزة»: the activated phones; tap one to remove it, or add a code. */
    static void manage(Activity a) {
        Toast.makeText(a, "⏳ أجيب القائمة…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            License.Doc d = null;
            String err = null;
            try { d = License.load(a.getApplicationContext()); } catch (Exception ex) { err = ex.getMessage(); }
            final License.Doc fd = d;
            final String fe = err;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (fd == null) { Toast.makeText(a, "⛔ " + fe, Toast.LENGTH_LONG).show(); return; }
                ArrayList<String> rows = new ArrayList<>();
                rows.add("➕ أضف جهاز");
                for (License.Entry e : fd.list) rows.add(row(e));
                new AlertDialog.Builder(a)
                        .setTitle("👥 الأجهزة (" + fd.list.size() + ")")
                        .setItems(rows.toArray(new String[0]), (x, w) -> {
                            if (w == 0) add(a);
                            else options(a, fd.list.get(w - 1));
                        })
                        .setNegativeButton("إغلاق", null)
                        .show();
            });
        }).start();
    }

    /** One phone in the list: 🔑 owner, ♾️ for life, ✅ a running year with its end and days, ⛔ a run-out year. */
    private static String row(License.Entry e) {
        String who = e.code + (e.name.isEmpty() ? "" : "  —  " + e.name.replace('_', ' '));
        if (e.owner()) return "🔑 " + who;
        if (e.forever()) return "♾️ " + who + "  (مدى الحياة)";
        if (e.yearly()) {
            long left = e.endMs() - System.currentTimeMillis();
            if (left <= 0) return "⛔ " + who + "  (انتهى " + License.show(e.until) + " · يجدد بـ" + (e.launch ? License.LAUNCH_PRICE : License.FULL_PRICE) + ")";
            int d = (int) Math.max(1, (left + License.DAY - 1) / License.DAY);
            return (d <= License.WARN_DAYS ? "⏳ " : "✅ ") + who + "  (لين " + License.show(e.until) + " · باقي " + d + " يوم"
                    + " · " + (e.launch ? License.LAUNCH_PRICE : License.FULL_PRICE) + " ريال)";
        }
        return "❔ " + who + "  (" + e.status + ")";
    }

    /** A phone tapped in the list: renew it by a year, give it for life, or take it off. */
    private static void options(Activity a, License.Entry e) {
        if (e.owner()) { remove(a, e); return; }
        ArrayList<String> o = new ArrayList<>();
        o.add("➕ سنة (لين " + License.show(License.plusYear(e.yearly() ? e.until : "")) + ")");
        if (!e.forever()) o.add("♾️ خلّه مدى الحياة (مجاني)");
        o.add("🗑️ شيل التفعيل");
        new AlertDialog.Builder(a)
                .setTitle(row(e))
                .setItems(o.toArray(new String[0]), (x, w) -> {
                    String pick = o.get(w);
                    if (pick.startsWith("➕")) {
                        String to = License.plusYear(e.yearly() ? e.until : "");
                        save(a, "سنة لـ " + e.code + " لين " + to, doc -> {
                            License.Entry f = License.find(doc.list, e.code);
                            if (f == null) { f = new License.Entry(e.code, License.YEARLY, e.name); doc.list.add(f); }
                            f.until = License.plusYear(f.yearly() ? f.until : "");
                            f.status = License.YEARLY;
                        }, "✅ " + e.code + " صار لين " + License.show(to));
                    } else if (pick.startsWith("♾️")) {
                        save(a, "مدى الحياة لـ " + e.code, doc -> {
                            License.Entry f = License.find(doc.list, e.code);
                            if (f != null) { f.status = License.FOREVER; f.until = ""; }
                        }, "✅ " + e.code + " صار مدى الحياة");
                    } else remove(a, e);
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private static void add(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 18);
        box.setPadding(p, dp(a, 6), p, 0);
        EditText code = input(a, "", "كود الجهاز (مثل 7KQ4-M2XP)", false);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText name = input(a, "", "اسم العميل (اختياري)", false);
        box.addView(code, full(a, 50, 6));
        box.addView(name, full(a, 50, 8));
        android.widget.RadioGroup kind = new android.widget.RadioGroup(a);
        int left = License.launchLeft(a);
        android.widget.RadioButton year = new android.widget.RadioButton(a);
        year.setText("📅 سنة — لين " + License.show(License.plusYear("")));
        year.setId(View.generateViewId());
        android.widget.CheckBox launch = new android.widget.CheckBox(a);
        launch.setText("🎉 عرض الإطلاق " + License.LAUNCH_PRICE + " ريال (باقي " + left + " من " + License.LAUNCH_SLOTS + ")"
                + "\nبدونه: " + License.FULL_PRICE + " ريال");
        launch.setChecked(left > 0);
        android.widget.RadioButton life = new android.widget.RadioButton(a);
        life.setText("♾️ مدى الحياة (مجاني، هدية)");
        life.setId(View.generateViewId());
        kind.addView(year);
        kind.addView(life);
        kind.check(year.getId());
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2);
        kp.topMargin = dp(a, 6);
        box.addView(kind, kp);
        box.addView(launch, kp);
        kind.setOnCheckedChangeListener((g, id) -> launch.setEnabled(id == year.getId()));
        new AlertDialog.Builder(a)
                .setTitle("➕ فعّل جهاز")
                .setView(box)
                .setPositiveButton("فعّل", (d, w) -> {
                    String n = License.norm(code.getText().toString());
                    if (n.length() != 8) { Toast.makeText(a, "الكود 8 حروف وأرقام", Toast.LENGTH_LONG).show(); return; }
                    String c = n.substring(0, 4) + "-" + n.substring(4);
                    String nm = name.getText().toString().trim().replaceAll("\\s+", "_");
                    boolean forLife = kind.getCheckedRadioButtonId() == life.getId();
                    String to = License.plusYear("");
                    save(a, "فعّل " + c + (forLife ? " مدى الحياة" : " لين " + to), doc -> {
                        License.Entry e = License.find(doc.list, c);
                        if (e == null) { e = new License.Entry(c, License.YEARLY, nm); doc.list.add(e); }
                        else if (!nm.isEmpty()) e.name = nm;
                        if (e.owner()) return;
                        if (forLife) { e.status = License.FOREVER; e.until = ""; }
                        else {
                            e.until = License.plusYear(e.yearly() ? e.until : ""); e.status = License.YEARLY;
                            if (launch.isChecked()) e.launch = true;
                        }
                    }, "✅ تفعّل " + c + (forLife ? " مدى الحياة" : " لين " + License.show(to)) + " — يوصله خلال دقائق");
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private static void remove(Activity a, License.Entry e) {
        if (License.norm(e.code).equals(License.norm(License.code(a)))) {
            Toast.makeText(a, "هذا جهازك، ما أشيله", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(a)
                .setTitle("تشيل تفعيل " + e.code + "؟")
                .setMessage(e.name.isEmpty() ? "يرجع جهازه للتجربة أو يقفل." : e.name)
                .setPositiveButton("شيله", (d, w) -> save(a, "شيل " + e.code,
                        doc -> doc.list.remove(License.find(doc.list, e.code)), "تم — انشال " + e.code))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private static void save(Activity a, String msg, License.Change ch, String done) {
        Toast.makeText(a, "⏳ أحفظ…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String err = null;
            try { License.edit(a.getApplicationContext(), msg, ch); } catch (Exception ex) { err = ex.getMessage(); }
            final String fe = err;
            a.runOnUiThread(() -> Toast.makeText(a, fe == null ? done : "⛔ " + fe, Toast.LENGTH_LONG).show());
        }).start();
    }
}
