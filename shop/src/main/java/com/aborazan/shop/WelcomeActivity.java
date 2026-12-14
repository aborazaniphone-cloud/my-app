package com.aborazan.shop;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static com.aborazan.shop.Ui.*;

/** The first screen: welcome, how to keep the number safe, and the user's pledge. «view» = read again from the settings. */
public class WelcomeActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        boolean view = getIntent().getBooleanExtra("view", false) || License.accepted(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(dp(this, 20), dp(this, 34), dp(this, 20), dp(this, 30));
        sv.addView(col);

        col.addView(tv(this, "🛍️ أهلاً فيك في متجري", 25, GREEN, true));
        TextView intro = tv(this, "عشان تستفيد منه وتحافظ على رقمك:", 16, INK, false);
        intro.setPadding(0, dp(this, 10), 0, dp(this, 4));
        col.addView(intro);

        LinearLayout tips = card(this);
        for (String t : new String[]{"✅  انشر بهدوء، ولجروبات أنت عضو فيها", "✅  أرسل لعملاء يبون عروضك", "✅  أرقامك وبياناتك تبقى في جوالك"}) {
            TextView x = tv(this, t, 16, INK, false);
            x.setPadding(0, dp(this, 5), 0, dp(this, 5));
            tips.addView(x);
        }
        col.addView(tips);

        LinearLayout warn = card(this);
        warn.setBackground(round(this, 0xFFFFF4DC, 16));
        warn.addView(tv(this, "تنبيه مهم", 16, 0xFF8A5A10, true));
        warn.addView(tv(this, "واتساب ما يحب الإرسال الكثير والسريع، وممكن يوقف الرقم اللي يكثر منه. التطبيق يمشي بهدوء عشان يحميك، والاستخدام المعتدل مسؤوليتك.", 15, INK, false));
        col.addView(warn);

        TextView ind = tv(this, "«متجري» تطبيق مستقل وما يتبع واتساب.", 14, MUTED, false);
        ind.setPadding(dp(this, 6), dp(this, 8), dp(this, 6), dp(this, 10));
        col.addView(ind);

        if (view) {
            col.addView(button(this, "رجوع", GREEN2, 0xFFF3E9D2, v -> finish()), full(this, 50, 8));
        } else {
            CheckBox ok = new CheckBox(this);
            ok.setText("فهمت، وأتحمل مسؤولية استخدامي لرقمي");
            ok.setTextSize(15);
            ok.setTextColor(INK);
            col.addView(ok);
            Button go = button(this, "يلا نبدأ", GOLD, INK, v -> {
                License.accept(this);
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            });
            go.setTextSize(17);
            go.setEnabled(false);
            go.setAlpha(0.45f);
            ok.setOnCheckedChangeListener((x, on) -> { go.setEnabled(on); go.setAlpha(on ? 1f : 0.45f); });
            col.addView(go, full(this, 54, 10));
        }
        setContentView(sv);
    }

    @Override
    public void onBackPressed() {
        if (License.accepted(this)) super.onBackPressed(); else finishAffinity();
    }
}
