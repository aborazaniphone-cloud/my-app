package com.aborazan.jundi;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import static com.aborazan.jundi.Ui.*;

/** جندي: turning the bubble on, choosing the jobs, the places, and the log. */
public class MainActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(GREEN);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "⚔ جندي", 26, WHITE, true));
        header.addView(tv(this, "المهام اليومية في Last War بضغطة", 13, PALE, false));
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
        setup.addView(tv(this, on ? "✅ الفقاعة شغالة: افتح Last War وبتطلع لك."
                : "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة جندي.", 14, on ? OK : MUTED, false));
        if (!on) setup.addView(button(this, "شغّل الفقاعة", GREEN, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), full(this, 46, 8));
        setup.addView(tv(this, "\nطريقة الاستخدام:\n"
                + "• اضغط الفقاعة ⚔ وأنت في القاعدة ← تبدأ المهام وحدة ورا الثانية، ويطلع تحت الفقاعة وش تسوي.\n"
                + "• اضغطها وهي حمرا ■ ← توقف على طول.\n"
                + "• ضغطة مطوّلة ← تعلّمها مكان المباني، أو تشغل مهمة وحدة بس.\n"
                + "• أول مرة: علّمها الحلبة بضغطتين: نص المبنى، وبعدها صورة VS اللي فوقه. تدور عليه بشكله حتى لو تحركت الخريطة.\n"
                + "• أزرار اليسار تعرفها من نفسها، وتقدر تعلّمها إذا غلطت.", 13, MUTED, false));
        list.addView(setup);

        // ---- jobs
        LinearLayout jobs = card(this);
        jobs.addView(tv(this, "📋 المهام", 17, INK, true));
        for (int i = 0; i < Prefs.JOBS.length; i++) {
            String k = Prefs.JOBS[i];
            CheckBox c = new CheckBox(this);
            c.setText(Prefs.JOB_NAMES[i]);
            c.setTextSize(15);
            c.setChecked(Prefs.job(this, k));
            c.setOnCheckedChangeListener((v, ch) -> Prefs.setJob(this, k, ch));
            jobs.addView(c);
        }
        jobs.addView(tv(this, "\n• الموارد: تضغط فقاعات الموارد فوق المباني، وتحرك الخريطة شوي عشان تلقى الباقي.\n"
                + "• المهام السرية: Mega Refresh وتوافق على الجواهر، بعدين Mega Deploy.\n"
                + "• الحلبة: تلقى المبنى بشكله، تضغط VS، وتلعب الحلبة الشغالة ضد أضعف خصم لين تخلص المحاولات.\n"
                + "• الرادار: Claim All.\n"
                + "• الشاحنات: هالنسخة تفتحها وتسجّل الشاشة بس، والإرسال بقاعدة التذاكر يجي في النسخة الجاية.", 13, MUTED, false));
        list.addView(jobs);

        // ---- places
        LinearLayout places = card(this);
        places.addView(tv(this, "📍 الأماكن", 17, INK, true));
        for (int i = 0; i < Prefs.PLACES.length; i++) {
            String k = Prefs.PLACES[i];
            boolean t = Prefs.taught(this, k);
            String side = (k.equals("trucks") || k.equals("radar")) ? " (تلقائي)" : " (ما تعلّمته)";
            places.addView(tv(this, (t ? "✅ " : "▫️ ") + Prefs.PLACE_NAMES[i] + (t ? "" : side), 14, t ? OK : MUTED, false));
        }
        boolean sh = Shape.taught(this, "arena");
        places.addView(tv(this, (sh ? "✅ " : "▫️ ") + "شكل مبنى الحلبة" + (sh ? "" : " (ما تعلّمته)"), 14, sh ? OK : MUTED, false));
        places.addView(tv(this, "تعلّمها من الفقاعة وأنت داخل اللعبة: ضغطة مطوّلة ← علّمني.", 12, MUTED, false));
        places.addView(button(this, "امسح الأماكن", PALE, INK, v -> {
            android.content.SharedPreferences.Editor e = Prefs.p(this).edit();
            for (String k : Prefs.PLACES) e.remove("px_" + k).remove("py_" + k);
            e.apply();
            Shape.file(this, "arena").delete();
            Prefs.p(this).edit().remove("vs_dx").remove("vs_dy").apply();
            render();
        }), full(this, 40, 8));
        list.addView(places);

        // ---- group message
        LinearLayout gm = card(this);
        gm.addView(tv(this, "💬 رسالة القروب", 17, INK, true));
        gm.addView(tv(this, "ما تنرسل إلا لما تضغط زرها من الفقاعة: ضغطة مطوّلة ← رسالة نصية ← 💬 رسالة القروب. تروح للشات ← Private ← القروب، وتكتبها وترسلها.", 13, MUTED, false));
        gm.addView(tv(this, "\nاسم القروب", 13, INK, true));
        android.widget.EditText gName = input(this, Prefs.group(this), "Operation Squad", false);
        gm.addView(gName);
        gm.addView(tv(this, "\nالرسالة", 13, INK, true));
        android.widget.EditText gMsg = input(this, Prefs.message(this), "", true);
        gm.addView(gMsg);
        gm.addView(button(this, "حفظ", GREEN, WHITE, v -> {
            Prefs.p(this).edit().putString("group", gName.getText().toString().trim())
                    .putString("msg", gMsg.getText().toString().trim()).apply();
            toast("حفظت");
        }), full(this, 44, 8));
        list.addView(gm);

        // ---- digger + plane alerts
        LinearLayout dg = card(this);
        dg.addView(tv(this, "🚜 الحفار ✈️ الطيارة", 17, INK, true));
        dg.addView(tv(this, "إذا شغّلت المراقبة من الفقاعة، يشيك كل 5 ثواني على الأيقونة فوق شريط الشات وعلى كلام الشريط (Dig Up Treasure / Test Flight Failure). أول ما يطلع واحد، يروح Private ← القروب ويرسل رسالته. ما يعيد على نفس التنبيه إلا إذا اختفى وطلع من جديد.", 13, MUTED, false));
        boolean d1 = Shape.taught(this, "digger"), d2 = Shape.taught(this, "plane"), dw = Prefs.watch(this);
        dg.addView(tv(this, (d1 ? "✅ " : "▫️ ") + "أيقونة الحفار" + (d1 ? "" : " (اختياري، الكلام يكفي)"), 14, d1 ? OK : MUTED, false));
        dg.addView(tv(this, (d2 ? "✅ " : "▫️ ") + "أيقونة الطيارة" + (d2 ? "" : " (اختياري، الكلام يكفي)"), 14, d2 ? OK : MUTED, false));
        dg.addView(tv(this, dw ? "👁 المراقبة شغالة" : "👁 المراقبة طافية", 14, dw ? OK : MUTED, false));
        CheckBox msgOn = new CheckBox(this);
        msgOn.setText("📣 أرسل رسالة في القروب قبل المشاركة في حفار وطيارة التحالف");
        msgOn.setTextSize(14);
        msgOn.setChecked(Prefs.p(this).getBoolean("alert_msg_on", true));
        msgOn.setOnCheckedChangeListener((v, ch) -> Prefs.p(this).edit().putBoolean("alert_msg_on", ch).apply());
        dg.addView(msgOn);
        dg.addView(tv(this, "\nقروب التنبيهات (اسمه بالإنجليزي)", 13, INK, true));
        android.widget.EditText aGroup = input(this, Prefs.alertGroup(this), "Operation Squad", false);
        dg.addView(aGroup);
        dg.addView(tv(this, "\nرسالة الحفار", 13, INK, true));
        android.widget.EditText dMsg = input(this, Prefs.digMessage(this), "", true);
        dg.addView(dMsg);
        dg.addView(tv(this, "\nرسالة الطيارة", 13, INK, true));
        android.widget.EditText pMsg = input(this, Prefs.planeMessage(this), "", true);
        dg.addView(pMsg);
        dg.addView(tv(this, "\n— سؤال القروب قبل حفاري / طيارتي (يردون بالإنجليزي) —", 13, INK, true));
        String[][] asks = {
                {"ask_dig", Prefs.DEF_ASK_DIG, "السؤال قبل الكنز"},
                {"ask_plane", Prefs.DEF_ASK_PLANE, "السؤال قبل الطيارة"},
                {"go_dig", Prefs.DEF_GO_DIG, "إذا وافقوا (الكنز)"},
                {"go_plane", Prefs.DEF_GO_PLANE, "إذا وافقوا (الطيارة)"},
                {"ask_cancel", Prefs.DEF_CANCEL, "إذا رفضوا أو ما ردوا"},
                {"ask_english", Prefs.DEF_ENGLISH, "إذا ردوا بالعربي"}};
        android.widget.EditText[] askIn = new android.widget.EditText[asks.length];
        for (int i = 0; i < asks.length; i++) {
            dg.addView(tv(this, "\n" + asks[i][2], 13, INK, true));
            askIn[i] = input(this, Prefs.str(this, asks[i][0], asks[i][1]), "", true);
            dg.addView(askIn[i]);
        }
        dg.addView(button(this, "حفظ", GREEN, WHITE, v -> {
            android.content.SharedPreferences.Editor ed = Prefs.p(this).edit();
            for (int i = 0; i < asks.length; i++) ed.putString(asks[i][0], askIn[i].getText().toString().trim());
            ed.apply();
            Prefs.p(this).edit().putString("alert_group", aGroup.getText().toString().trim())
                    .putString("dig_msg", dMsg.getText().toString().trim())
                    .putString("plane_msg", pMsg.getText().toString().trim()).apply();
            toast("حفظت");
        }), full(this, 44, 8));
        list.addView(dg);

        // ---- log
        LinearLayout log = card(this);
        log.addView(tv(this, "📄 السجل", 17, INK, true));
        log.addView(tv(this, "إذا وقفت الفقاعة في خطوة أو ضغطت غلط، أرسل السجل عشان أعدّل الخطوة. فيه كل شاشة قرأتها وكل ضغطة.", 13, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        bp.setMargins(dp(this, 3), dp(this, 8), dp(this, 3), 0);
        row.addView(button(this, "مشاركة", GREEN, WHITE, v -> share()), bp);
        row.addView(button(this, "نسخ", GREEN2, WHITE, v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("jundi", Journal.read(this)));
            toast("نسخت السجل");
        }), bp);
        row.addView(button(this, "مسح", PALE, INK, v -> { Journal.clear(this); toast("انمسح السجل"); }), bp);
        log.addView(row);
        list.addView(log);

        list.addView(tv(this, "\nبرمجة وتصميم أحمد الزهراني", 12, MUTED, false));
    }

    private void share() {
        String s = Journal.read(this);
        if (s.isEmpty()) { toast("السجل فاضي"); return; }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, s.length() > 90_000 ? s.substring(s.length() - 90_000) : s);
        startActivity(Intent.createChooser(i, "إرسال السجل"));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
