package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

import static com.aborazan.salla.Ui.*;

/** 🔑 إدارة الأجهزة (owners only): add a code, extend a trial, make it دائم / مالك, stop it. */
public class DevicesActivity extends Activity {
    private LinearLayout rows;
    private TextView note;
    private List<License.Entry> list = new ArrayList<>();
    private long now = System.currentTimeMillis();
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.owner(this)) { finish(); return; }
        getWindow().setStatusBarColor(TEAL2);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);

        TextView t = tv(this, "🔑 إدارة الأجهزة", 22, TEAL, true);
        t.setTypeface(title(this));
        col.addView(t);
        col.addView(tv(this, "كود هذا الجهاز: " + License.code(this), 13, MUTED, false));

        // ---- add a device
        LinearLayout add = card(this);
        add.addView(tv(this, "إضافة جهاز", 16, INK, true));
        EditText code = input(this, "", "الكود، مثل A7K2-9QXM", false);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        add.addView(code, full(this, 50, 8));
        EditText name = input(this, "", "الاسم، مثل أبو فهد", false);
        add.addView(name, full(this, 50, 8));
        RadioGroup kind = new RadioGroup(this);
        kind.setOrientation(RadioGroup.HORIZONTAL);
        String[] kinds = {"تجربة ٧ أيام", "دائم", "مالك"};
        for (int i = 0; i < kinds.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(100 + i);
            r.setText(kinds[i]);
            r.setTypeface(font(this, false));
            r.setTextColor(INK);
            kind.addView(r);
        }
        kind.check(100);
        add.addView(kind);
        add.addView(button(this, "➕ أضف واحفظ", OK, WHITE, v -> {
            String c = License.norm(code.getText().toString());
            if (c.length() != 8) { Toast.makeText(this, "الكود لازم ٨ حروف وأرقام", Toast.LENGTH_LONG).show(); return; }
            String fc = c.substring(0, 4) + "-" + c.substring(4);
            String nm = name.getText().toString().trim().replaceAll("\\s+", " ");
            int k = kind.getCheckedRadioButtonId() - 100;
            save("إضافة " + fc, doc -> {
                License.Entry e = License.find(doc.list, fc);
                String st = k == 2 ? License.OWNER : k == 1 ? License.FOREVER : License.plus7(e == null ? "" : e.status, doc.now);
                if (e == null) doc.list.add(new License.Entry(fc, st, nm));
                else { e.status = st; if (!nm.isEmpty()) e.name = nm; }
            }, () -> { code.setText(""); name.setText(""); });
        }), full(this, 48, 8));
        col.addView(add);

        // ---- the devices
        note = tv(this, "⏳ يجيب القائمة…", 14, MUTED, false);
        note.setPadding(dp(this, 6), dp(this, 10), dp(this, 6), dp(this, 4));
        col.addView(note);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        col.addView(rows);

        col.addView(button(this, "🔄 حدّث القائمة", PALE, INK, v -> load()), full(this, 44, 14));
        col.addView(button(this, "🔑 غيّر مفتاح GitHub", PALE, INK, v -> LicenseActivity.ownerLogin(this, this::load)), full(this, 44, 8));

        setContentView(sv);
        load();
    }

    private void load() {
        if (busy) return;
        busy = true;
        note.setText("⏳ يجيب القائمة…");
        new Thread(() -> {
            String err = null;
            License.Doc d = null;
            try { d = License.load(getApplicationContext()); } catch (Exception e) { err = e.getMessage(); }
            final String fe = err; final License.Doc fd = d;
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing()) return;
                if (fe != null) { note.setText("⛔ " + fe); return; }
                list = fd.list; now = fd.now;
                render();
            });
        }).start();
    }

    private void render() {
        rows.removeAllViews();
        String head = list.isEmpty() ? "ما فيه أجهزة بعد" : "الأجهزة (" + list.size() + ") — اضغط على الجهاز لتغييره";
        if (License.token(this).isEmpty()) head += "\n🔒 عرض بس: الحفظ من الجوال يحتاج مفتاح GitHub (أو أرسل الكود لـ Claude)";
        note.setText(head);
        for (License.Entry e : list) {
            LinearLayout c = card(this);
            boolean me = License.norm(e.code).equals(License.norm(License.code(this)));
            c.addView(tv(this, (e.name.isEmpty() ? "بدون اسم" : e.name) + (me ? "  (هذا الجهاز)" : ""), 16, INK, true));
            TextView cd = tv(this, e.code, 14, MUTED, false);
            cd.setTextDirection(View.TEXT_DIRECTION_LTR);
            cd.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            c.addView(cd);
            String st; int color;
            if (e.owner()) { st = "👑 مالك"; color = GOLD3; }
            else if (e.forever()) { st = "✅ دائم"; color = OK; }
            else if (e.until() == 0) { st = "⚠️ تاريخ غير مفهوم: " + e.status; color = RED; }
            else if (now <= e.until()) {
                long left = (e.until() - now) / License.DAY + 1;
                st = "⏳ تجربة لين " + e.status + " (باقي " + left + (left == 1 ? " يوم)" : " أيام)"); color = ORANGE;
            } else { st = "⛔ انتهت " + e.status; color = RED; }
            c.addView(tv(this, st, 14, color, true));
            c.setOnClickListener(v -> actions(e, me));
            rows.addView(c);
        }
    }

    private void actions(License.Entry e, boolean me) {
        String[] items = {"⏳ تمديد ٧ أيام", "✅ دائم", "👑 مالك", "⛔ إيقاف (حذف)"};
        new AlertDialog.Builder(this)
                .setTitle((e.name.isEmpty() ? e.code : e.name))
                .setItems(items, (d, w) -> {
                    String code = e.code;
                    if (w == 3) {
                        new AlertDialog.Builder(this)
                                .setMessage((me ? "هذا جهازك! بيقفل عليك. " : "") + "توقف " + (e.name.isEmpty() ? code : e.name) + "؟")
                                .setPositiveButton("إيقاف", (d2, w2) -> save("إيقاف " + code, doc -> {
                                    License.Entry x = License.find(doc.list, code);
                                    if (x != null) doc.list.remove(x);
                                }, null))
                                .setNegativeButton("لا", null).show();
                        return;
                    }
                    save((w == 0 ? "تمديد " : w == 1 ? "دائم " : "مالك ") + code, doc -> {
                        License.Entry x = License.find(doc.list, code);
                        if (x == null) { x = new License.Entry(code, "", e.name); doc.list.add(x); }
                        x.status = w == 0 ? License.plus7(x.forever() ? "" : x.status, doc.now) : w == 1 ? License.FOREVER : License.OWNER;
                    }, null);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void save(String msg, License.Change ch, Runnable after) {
        if (busy) { Toast.makeText(this, "انتظر، فيه حفظ شغّال", Toast.LENGTH_SHORT).show(); return; }
        if (License.token(this).isEmpty()) { LicenseActivity.ownerLogin(this, this::load); return; }
        busy = true;
        note.setText("⏳ يحفظ…");
        new Thread(() -> {
            String err = null;
            License.Doc d = null;
            try { d = License.edit(getApplicationContext(), msg, ch); } catch (Exception ex) { err = ex.getMessage(); }
            final String fe = err; final License.Doc fd = d;
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing()) return;
                if (fe != null) { note.setText("⛔ " + fe); Toast.makeText(this, "⛔ " + fe, Toast.LENGTH_LONG).show(); return; }
                list = fd.list; now = fd.now;
                render();
                Toast.makeText(this, "✅ انحفظ، يوصل للجهاز خلال ٣ دقايق تقريبًا", Toast.LENGTH_LONG).show();
                if (after != null) after.run();
                if (!License.allowed(this)) { License.lock(this); finish(); }
            });
        }).start();
    }
}
