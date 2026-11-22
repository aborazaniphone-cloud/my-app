package com.aborazan.tasheel;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import static com.aborazan.tasheel.Ui.*;

/** تسهيل فقاعة: home screen. Each feature gets its own card (first one: bank codes). */
public class MainActivity extends Activity {
    private static final int BLUE = 0xFF0B5D7A;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BLUE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(BLUE);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "🫧 تسهيل فقاعة", 26, WHITE, true));
        header.addView(tv(this, "أشياء صغيرة تتعبك… الفقاعة تسويها بدالك", 13, MINT, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() { super.onResume(); render(); }

    private boolean readerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(new ComponentName(this, Catcher.class).flattenToString());
    }

    private void render() {
        list.removeAllViews();

        // ---------------- feature 1: bank codes
        LinearLayout c = card(this);
        c.addView(tv(this, "🔑 رمز التحقق من البنك", 18, INK, true));
        c.addView(tv(this, "توصلك رسالة الرمز (مثل الراجحي) ← الفقاعة تنسخ الرقم على طول، وإذا عرفت صفحة إدخال الرمز تلصقه في الخانة بنفسها. "
                + "زر الدفع / SUBMIT تضغطه أنت.", 14, MUTED, false));

        CheckBox on = new CheckBox(this);
        on.setText("الميزة شغالة");
        on.setChecked(Store.on(this));
        on.setOnCheckedChangeListener((v, x) -> Store.setOn(this, x));
        c.addView(on);
        CheckBox auto = new CheckBox(this);
        auto.setText("يلصق بنفسه إذا عرف صفحة الرمز");
        auto.setChecked(Store.autoPaste(this));
        auto.setOnCheckedChangeListener((v, x) -> Store.setAutoPaste(this, x));
        c.addView(auto);
        list.addView(c);

        // ---------------- setup
        LinearLayout s = card(this);
        s.addView(tv(this, "⚙️ التشغيل (مرة وحدة)", 17, INK, true));
        boolean bot = Bot.on(), reader = readerOn();
        s.addView(tv(this, (bot ? "✅" : "⬜") + " ١. الفقاعة (تسهيل الاستخدام): تلصق الرمز في الخانة", 14, bot ? OK : INK, false));
        if (!bot) s.addView(button(this, "شغّل الفقاعة", BLUE, WHITE, v -> open(Settings.ACTION_ACCESSIBILITY_SETTINGS)), full(this, 44, 6));
        s.addView(tv(this, "\n" + (reader ? "✅" : "⬜") + " ٢. قراءة الإشعارات: تمسك رسالة البنك أول ما توصل", 14, reader ? OK : INK, false));
        if (!reader) s.addView(button(this, "اسمح بقراءة الإشعارات", BLUE, WHITE,
                v -> open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)), full(this, 44, 6));
        if (!bot || !reader) {
            s.addView(tv(this, "\nإذا طلع لك «إعداد مقيد» أو الزر رمادي:\n"
                    + "افتح معلومات التطبيق ← ⋮ فوق ← «السماح بالإعدادات المقيدة» ← وارجع شغّلها.", 13, RED, false));
            s.addView(button(this, "افتح معلومات التطبيق", PALE, INK, v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { toast("افتح الإعدادات ← التطبيقات ← تسهيل فقاعة"); }
            }), full(this, 44, 6));
        }
        list.addView(s);

        // ---------------- try it
        LinearLayout t = card(this);
        t.addView(tv(this, "🧪 جرّبها", 17, INK, true));
        t.addView(tv(this, "اضغط «جرّب» وانتظر ثانيتين: بتطلع الفقاعة وتلصق رمز تجربة في الخانة اللي تحت.", 13, MUTED, false));
        EditText box = input(this, "", "رمز التحقق", false);
        box.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.setTextSize(22);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.setMargins(0, dp(this, 8), 0, 0);
        t.addView(box, bp);
        t.addView(button(this, "جرّب", GOLD, WHITE, v -> {
            if (!Bot.on()) { toast("شغّل الفقاعة أول (الخطوة ١)"); return; }
            box.setText("");
            box.requestFocus();
            String k = String.valueOf(100000 + (int) (Math.random() * 900000));
            new Handler(Looper.getMainLooper()).postDelayed(() -> Otp.incoming(this, getPackageName(),
                    "تجربة\nالرمز:" + k + "\nمبلغ:SAR 10.00\nلدى:تجربة"), 2000);
        }), full(this, 44, 8));
        list.addView(t);

        // ---------------- privacy
        LinearLayout p = card(this);
        p.addView(tv(this, "🔒 الأمان", 17, INK, true));
        p.addView(tv(this, "• التطبيق ما فيه إنترنت أصلاً، فالرمز ما يطلع من جوالك.\n"
                + "• ما يحفظ أي رمز: ينساه بعد دقيقتين ويمسحه من الحافظة.\n"
                + "• يقرأ رسائل الـSMS بس، مو الواتساب.\n"
                + "• ما يضغط زر الدفع أبداً، تتأكد من المبلغ وتضغطه أنت.", 14, MUTED, false));
        p.addView(tv(this, "\nبرمجة وتصميم أحمد الزهراني", 12, MUTED, false));
        list.addView(p);
    }

    private void open(String action) {
        try { startActivity(new Intent(action)); } catch (Exception e) { toast("افتح الإعدادات"); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
