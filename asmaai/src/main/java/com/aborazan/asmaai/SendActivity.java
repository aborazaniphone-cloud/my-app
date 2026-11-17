package com.aborazan.asmaai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;

/** One message to everyone in a label: opens each WhatsApp chat with the text ready, you press Send. */
public class SendActivity extends Activity {
    private static final int GREEN = 0xFF1F3B2D, GREEN2 = 0xFF2F5543, GOLD = 0xFFC9A24A, CREAM = 0xFFF7F2E7,
            WHITE = 0xFFFFFFFF, INK = 0xFF1B1B1B, MUTED = 0xFF6E6A60, PALE = 0xFFEDE4CF, OK = 0xFF2F8F5B;

    private float d;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long labelId;
    private String title;
    private ArrayList<SendQueue.Person> people = new ArrayList<>();
    private EditText msg;
    private TextView preview, progress;
    private Button go;
    private LinearLayout list, appRow;
    private String app;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("asmaai", MODE_PRIVATE);
        getWindow().setStatusBarColor(GREEN);
        labelId = getIntent().getLongExtra("label", -1);
        title = getIntent().getStringExtra("title");
        if (title == null) title = "";
        app = prefs.getString("waPkg", SendQueue.installed(this, SendQueue.WAB) ? SendQueue.WAB : SendQueue.WA);

        TextView loading = tv("أقرأ أسماء المجموعة…", 16, MUTED, false);
        loading.setGravity(Gravity.CENTER);
        setContentView(loading);
        new Thread(() -> {
            ArrayList<SendQueue.Person> ps = new ArrayList<>();
            for (ContactStore.Label l : ContactStore.labels(getContentResolver()))
                if (l.id == labelId) ps = ContactStore.labelMembers(getContentResolver(), l);
            final ArrayList<SendQueue.Person> fin = ps;
            ui.post(() -> { people = fin; build(); });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (go != null) refreshState();
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(GREEN);
        head.setPadding(dp(18), dp(14), dp(18), dp(14));
        head.addView(tv("📨 رسالة لمجموعة: " + title, 20, 0xFFF3E9D2, true));
        progress = tv("", 14, 0xFFCFC5AE, false);
        head.addView(progress);
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(10), dp(12), dp(20));
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout c = card();
        c.addView(tv("الرسالة", 16, INK, true));
        c.addView(tv("{nama} ينحط مكانه اسم الشخص، واللي ما نعرف اسمه ينكتب له Bapak/Ibu. عدّلها أو امسحها واكتب غيرها.",
                13, MUTED, false));
        msg = new EditText(this);
        msg.setText(prefs.getString("msg", SendQueue.DEFAULT_MSG));
        msg.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        msg.setMinLines(5);
        msg.setGravity(Gravity.TOP | Gravity.START);
        msg.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        msg.setTextSize(15);
        msg.setBackground(round(0xFFF7F2E7, 12));
        msg.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = dp(8);
        c.addView(msg, mp);
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(8), 0, 0);
        Button def = button("الرسالة الافتراضية", PALE, INK, v -> msg.setText(SendQueue.DEFAULT_MSG));
        Button clr = button("امسحها", PALE, INK, v -> msg.setText(""));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(42), 1);
        bp.setMarginEnd(dp(6));
        r.addView(def, bp);
        r.addView(clr, new LinearLayout.LayoutParams(0, dp(42), 1));
        c.addView(r);
        TextView pv = tv("كيف بتوصل لأول واحد:", 13, MUTED, true);
        pv.setPadding(0, dp(10), 0, dp(2));
        c.addView(pv);
        preview = tv("", 14, INK, false);
        preview.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        preview.setBackground(round(0xFFDCF8C6, 12));
        preview.setPadding(dp(12), dp(10), dp(12), dp(10));
        c.addView(preview);
        msg.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int cc) {}
            public void onTextChanged(CharSequence s, int a, int b, int cc) {}
            public void afterTextChanged(Editable s) { updatePreview(); }
        });
        col.addView(c);

        LinearLayout ac = card();
        ac.addView(tv("أرسل من:", 14, MUTED, false));
        appRow = new LinearLayout(this);
        appRow.setPadding(0, dp(6), 0, 0);
        ac.addView(appRow);
        col.addView(ac);
        paintApps();

        LinearLayout tips = card();
        tips.setBackground(round(0xFFFFF4DC, 16));
        tips.addView(tv("💡 عشان ما ينحظر رقمك: لا تتعدى " + SendQueue.DAILY_SAFE + " شخص جديد في اليوم، "
                + "خل الرسالة قصيرة وطبيعية، وأي أحد يقول لا ترسل لي احذفه.", 13, INK, false));
        col.addView(tips);

        TextView lt = tv("الأسماء", 16, INK, true);
        lt.setPadding(dp(8), dp(10), dp(8), dp(4));
        col.addView(lt);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        col.addView(button("صفّر التقدّم (أبدأ من أول واحد)", PALE, INK, v -> new AlertDialog.Builder(this)
                .setMessage("ترجع كل الأسماء كأنك ما أرسلت لهم؟")
                .setPositiveButton("صفّر", (x, y) -> { SendQueue.reset(this, labelId); refreshState(); })
                .setNegativeButton("لا", null).show()), full(44));

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(GREEN);
        bar.setPadding(dp(10), dp(10), dp(10), dp(10));
        go = button("", GOLD, INK, v -> next());
        go.setTextSize(16);
        bar.addView(go, new LinearLayout.LayoutParams(-1, dp(56)));
        root.addView(bar);
        setContentView(root);
        refreshState();
    }

    private void paintApps() {
        appRow.removeAllViews();
        String[][] apps = {{SendQueue.WAB, "واتساب أعمال"}, {SendQueue.WA, "واتساب"}};
        for (String[] a : apps) {
            if (!SendQueue.installed(this, a[0])) continue;
            boolean on = a[0].equals(app);
            Button b = button(a[1], on ? GOLD : PALE, INK, v -> { app = a[0]; paintApps(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1);
            p.setMarginEnd(dp(6));
            appRow.addView(b, p);
        }
        if (appRow.getChildCount() == 0) appRow.addView(tv("ما لقيت واتساب في الجوال", 14, 0xFFB3412E, false));
    }

    private void updatePreview() {
        if (preview == null) return;
        HashSet<String> done = SendQueue.sent(this, labelId);
        SendQueue.Person first = null;
        for (SendQueue.Person p : people) if (!done.contains(String.valueOf(p.rawId))) { first = p; break; }
        if (first == null && !people.isEmpty()) first = people.get(0);
        preview.setText(first == null ? "" : SendQueue.personalize(msg.getText().toString(), first.name, prefs.getString("prefix", "")));
    }

    private void refreshState() {
        HashSet<String> done = SendQueue.sent(this, labelId);
        int n = 0, next = -1;
        list.removeAllViews();
        for (int i = 0; i < people.size(); i++) {
            SendQueue.Person p = people.get(i);
            boolean ok = done.contains(String.valueOf(p.rawId));
            if (ok) n++; else if (next < 0) next = i;
            TextView t = tv((ok ? "✅ " : "⬜ ") + p.name + "\n‎" + Num.pretty(Num.canon(p.number)), 14, ok ? MUTED : INK, false);
            t.setBackground(round(ok ? 0xFFF1ECE0 : WHITE, 12));
            t.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(3), 0, dp(3));
            list.addView(t, lp);
        }
        int today = SendQueue.todayCount(this);
        progress.setText(people.size() + " شخص  •  تم " + n + "  •  باقي " + (people.size() - n)
                + "  •  أرسلت اليوم " + today);
        if (people.isEmpty()) { go.setText("ما فيه أرقام في هذي المجموعة"); go.setEnabled(false); }
        else if (next < 0) { go.setText("خلصت المجموعة كلها ✅"); go.setBackground(round(OK, 12)); go.setTextColor(WHITE); go.setEnabled(false); }
        else go.setText("افتح محادثة " + (next + 1) + " من " + people.size() + ": " + people.get(next).name);
        updatePreview();
    }

    private void next() {
        String text = msg.getText().toString().trim();
        if (text.isEmpty()) { toast("اكتب الرسالة أول"); return; }
        if (SendQueue.todayCount(this) == SendQueue.DAILY_SAFE) {
            new AlertDialog.Builder(this).setTitle("وصلت " + SendQueue.DAILY_SAFE + " اليوم")
                    .setMessage("الأحسن تكمل بكرة عشان ما ينحظر رقمك. تبي تكمل برضو؟")
                    .setPositiveButton("كمّل", (x, y) -> { prefs.edit().putInt("dayCount", SendQueue.DAILY_SAFE + 1).apply(); openNow(text); })
                    .setNegativeButton("أكمل بكرة", null).show();
            return;
        }
        openNow(text);
    }

    private void openNow(String text) {
        SendQueue.start(this, labelId, title, people, text, app);
        if (!SendQueue.openNext(this)) { toast("خلصت المجموعة ✅"); refreshState(); return; }
        if (CollectorService.instance != null && CollectorService.instance.bubbleShown())
            toast("اضغط إرسال، وبعدها اضغط الفقاعة الخضراء للي بعده");
        else toast("اضغط إرسال، وارجع هنا للي بعده");
    }

    // ------------------------------------------------------------------ helpers

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(WHITE, 16));
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(5), 0, dp(5));
        c.setLayoutParams(p);
        return c;
    }

    private LinearLayout.LayoutParams full(int h) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(h));
        p.setMargins(0, dp(10), 0, 0);
        return p;
    }

    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String text, int bg, int fg, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setBackground(round(bg, 12));
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        return b;
    }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(float v) { return (int) (v * d); }
}
