package com.aborazan.isba;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

import static com.aborazan.isba.Ui.*;

/** إصبع: turning the bubble on, the taught tasks (rename, repeat, remove steps), and the log. */
public class MainActivity extends Activity {
    private LinearLayout list;
    private final Set<Integer> open = new HashSet<>();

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
        header.addView(tv(this, "☝ إصبع", 26, WHITE, true));
        header.addView(tv(this, "علّمها الخطوات مرة، وتعيدها بدالك", 13, MINT, false));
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

        // ---- on / off
        LinearLayout setup = card(this);
        setup.addView(tv(this, "⚙️ التشغيل", 17, INK, true));
        boolean on = Bot.on();
        setup.addView(tv(this, on ? "✅ الفقاعة شغالة: افتح تريدنق فيو في المتصفح وبتطلع لك."
                : "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة إصبع.", 14, on ? OK : MUTED, false));
        if (!on) setup.addView(button(this, "شغّل الفقاعة", TEAL, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), full(this, 46, 8));
        CheckBox every = new CheckBox(this);
        every.setText("تطلع في كل التطبيقات (مو بس المتصفح وتريدنق فيو)");
        every.setChecked(Store.everywhere(this));
        every.setOnCheckedChangeListener((v, c) -> { Store.setEverywhere(this, c); Bot.refresh(); });
        setup.addView(every);
        CheckBox fast = new CheckBox(this);
        fast.setText("سرعة مضاعفة (يقصّر الوقت بين الخطوات)");
        fast.setChecked(Store.speed(this) >= 2);
        fast.setOnCheckedChangeListener((v, c) -> Store.setSpeed(this, c ? 2 : 1));
        setup.addView(fast);
        setup.addView(tv(this, "\nطريقة الاستخدام:\n"
                + "• اضغط الفقاعة ☝ ← «علّمني مهمة جديدة».\n"
                + "• تصير الشاشة محمرّة شوي ويطلع شريط فوق: سوّ خطواتك عادي (ضغط، ضغط مطوّل، سحب، تكبير بإصبعين) وهي تسجّل وتنفّذ معك.\n"
                + "• ⌨ للكتابة: اضغط على الخانة أول، بعدين ⌨ واكتب النص (مثل رمز السهم).\n"
                + "• ⏱ انتظار ثابت، 👀 انتظر لين تطلع كلمة، ↩ رجوع، ⇅ تنقل الشريط تحت/فوق.\n"
                + "• ✓ تحفظ وتسمّي المهمة، ✕ تلغي.\n"
                + "• للتشغيل: اضغط الفقاعة واختر المهمة. وهي حمرا ■ اضغطها توقف على طول.\n"
                + "• تدور على الأزرار بالكلام المكتوب عليها، فلو تحركت الصفحة شوي تلقاها.\n"
                + "• ⚠️ قبل أي زر شراء أو بيع أو تأكيد، توقف وتسألك.", 13, MUTED, false));
        list.addView(setup);

        // ---- tasks
        JSONArray all = Store.all(this);
        LinearLayout tasks = card(this);
        tasks.addView(tv(this, "📋 مهماتي (" + all.length() + ")", 17, INK, true));
        if (all.length() == 0) tasks.addView(tv(this, "ما علّمتها شي للحين. افتح تريدنق فيو واضغط الفقاعة ← علّمني مهمة جديدة.", 13, MUTED, false));
        list.addView(tasks);
        for (int i = 0; i < all.length(); i++) list.addView(taskCard(i, all.optJSONObject(i)));

        // ---- log
        LinearLayout log = card(this);
        log.addView(tv(this, "📄 السجل", 17, INK, true));
        log.addView(tv(this, "إذا ضغطت غلط أو وقفت في خطوة، انسخ السجل وأرسله عشان أعدّلها.", 13, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
        bp.setMargins(dp(this, 3), dp(this, 8), dp(this, 3), 0);
        row.addView(button(this, "نسخ السجل", TEAL2, WHITE, v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("isba", Journal.read(this)));
            toast("نسخته");
        }), bp);
        row.addView(button(this, "مسح", PALE, INK, v -> { Journal.clear(this); toast("انمسح السجل"); }), bp);
        log.addView(row);
        list.addView(log);
    }

    private LinearLayout taskCard(int idx, JSONObject t) {
        LinearLayout c = card(this);
        if (t == null) return c;
        JSONArray steps = t.optJSONArray("steps");
        int n = steps == null ? 0 : steps.length();
        c.addView(tv(this, "▶ " + t.optString("name"), 16, INK, true));
        int rep = t.optInt("repeat", 1);
        c.addView(tv(this, n + " خطوات • " + (rep == 0 ? "تتكرر بلا توقف" : rep == 1 ? "مرة وحدة" : "تتكرر " + rep + " مرات"), 13, MUTED, false));

        boolean isOpen = open.contains(idx);
        c.addView(button(this, isOpen ? "إخفاء التفاصيل" : "التفاصيل والتعديل", PALE, INK, v -> {
            if (!open.remove(idx)) open.add(idx);
            render();
        }), full(this, 38, 8));
        if (!isOpen) return c;

        c.addView(tv(this, "\nالاسم", 13, INK, true));
        EditText name = input(this, t.optString("name"), "", false);
        c.addView(name);
        c.addView(tv(this, "\nكم مرة تتكرر؟ (0 = بلا توقف لين توقفها)", 13, INK, true));
        EditText repeat = input(this, String.valueOf(rep), "1", false);
        repeat.setInputType(InputType.TYPE_CLASS_NUMBER);
        c.addView(repeat);
        c.addView(tv(this, "\nالانتظار بين كل مرة والثانية (ثواني)", 13, INK, true));
        EditText pause = input(this, String.valueOf(t.optLong("pause", 1000) / 1000), "1", false);
        pause.setInputType(InputType.TYPE_CLASS_NUMBER);
        c.addView(pause);
        c.addView(button(this, "حفظ", TEAL, WHITE, v -> {
            try {
                String nm = name.getText().toString().trim();
                if (!nm.isEmpty()) t.put("name", nm);
                t.put("repeat", Math.max(0, parse(repeat.getText().toString(), 1)));
                t.put("pause", Math.max(0, parse(pause.getText().toString(), 1)) * 1000L);
                Store.put(this, idx, t);
                toast("حفظت");
                render();
            } catch (Exception e) { toast("ما قدرت أحفظ"); }
        }), full(this, 42, 8));

        c.addView(tv(this, "\nالخطوات (اضغط ✕ تحذف خطوة)", 13, INK, true));
        for (int i = 0; i < n; i++) {
            final int si = i;
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(0, dp(this, 4), 0, 0);
            JSONObject s = steps.optJSONObject(i);
            String gap = s != null && s.has("gap") ? "  (بعد " + (s.optLong("gap") / 100) / 10.0 + "ث)" : "";
            r.addView(tv(this, (i + 1) + ". " + Store.describe(s) + gap, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
            r.addView(button(this, "✕", PALE, RED, v -> {
                steps.remove(si);
                try { t.put("steps", steps); } catch (Exception ignored) {}
                Store.put(this, idx, t);
                render();
            }), new LinearLayout.LayoutParams(dp(this, 40), dp(this, 34)));
            c.addView(r);
        }

        c.addView(button(this, "🗑 احذف المهمة", RED, WHITE, v -> {
            new android.app.AlertDialog.Builder(this)
                    .setMessage("تحذف «" + t.optString("name") + "»؟")
                    .setPositiveButton("احذف", (d, w) -> { Store.remove(this, idx); open.clear(); render(); })
                    .setNegativeButton("لا", null)
                    .show();
        }), full(this, 42, 12));
        return c;
    }

    private static int parse(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
