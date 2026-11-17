package com.aborazan.asmaai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.aborazan.asmaai.CollectorService.Found;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** After the bubble stops: pick the numbers, add a prefix, choose the account and label, save. */
public class ReviewActivity extends Activity {
    private static final int GREEN = 0xFF1F3B2D, GREEN2 = 0xFF2F5543, GOLD = 0xFFC9A24A, CREAM = 0xFFF7F2E7,
            WHITE = 0xFFFFFFFF, INK = 0xFF1B1B1B, MUTED = 0xFF6E6A60, PALE = 0xFFEDE4CF, RED = 0xFFB3412E;

    private float d;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayList<Found> items = new ArrayList<>();
    private final ArrayList<CheckBox> boxes = new ArrayList<>();
    private LinkedHashMap<String, String[]> accounts = new LinkedHashMap<>();
    private String account = "";
    private EditText prefix, label;
    private final java.util.HashMap<Found, Integer> seq = new java.util.HashMap<>();
    private Button save;
    private LinearLayout accRow;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("asmaai", MODE_PRIVATE);
        getWindow().setStatusBarColor(GREEN);
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 1);
        }
        build();
    }

    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        super.onRequestPermissionsResult(c, p, r);
        build();
    }

    private void build() {
        items.clear();
        items.addAll(CollectorService.found.values());
        boxes.clear();
        boolean perm = checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED;
        HashSet<String> have = perm ? ContactStore.allNumbers(getContentResolver()) : new HashSet<>();
        accounts = perm ? ContactStore.accountList(getContentResolver()) : new LinkedHashMap<>();
        String pref = prefs.getString("saveTo", prefs.getString("only", ""));
        account = accounts.containsKey(pref) ? pref : (accounts.isEmpty() ? "" : accounts.keySet().iterator().next());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(GREEN);
        head.setPadding(dp(18), dp(14), dp(18), dp(14));
        head.addView(tv("📞 الأرقام اللي جمعتها", 22, 0xFFF3E9D2, true));
        int newOnes = 0;
        for (Found f : items) if (!have.contains(f.canon)) newOnes++;
        head.addView(tv(items.size() + " رقم  •  " + newOnes + " جديد  •  " + (items.size() - newOnes) + " محفوظ عندك أصلاً",
                14, 0xFFCFC5AE, false));
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(10), dp(12), dp(20));
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout opts = card();
        opts.addView(tv("اسم الجروب — ينكتب بين قوسين بعد كل اسم، وبنفسه تنحفظ المجموعة عشان تحذفهم مرة وحدة", 14, MUTED, false));
        String title = CollectorService.sourceTitle == null || CollectorService.sourceTitle.isEmpty()
                ? prefs.getString("label", "") : CollectorService.sourceTitle;
        label = input(title, "مثال: تجار عود بنكة");
        opts.addView(label, new LinearLayout.LayoutParams(-1, dp(50)));

        TextView pt = tv("البادئة — للي ما لقيت اسمه (يتبعها رقم تسلسل)", 14, MUTED, false);
        pt.setPadding(0, dp(10), 0, 0);
        opts.addView(pt);
        prefix = input(prefs.getString("prefix", ""), "مثال: تاجر بنكة");
        opts.addView(prefix, new LinearLayout.LayoutParams(-1, dp(50)));
        android.text.TextWatcher tw = new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(android.text.Editable s) { refreshNames(); }
        };
        prefix.addTextChangedListener(tw);
        label.addTextChangedListener(tw);
        TextView hint = tv("مثال: أحمد (تجار عود بنكة)  •  تاجر بنكة 1 (تجار عود بنكة)\nاضغط مطوّل على أي اسم عشان تعدّله.", 13, MUTED, false);
        hint.setPadding(0, dp(6), 0, 0);
        opts.addView(hint);

        TextView at = tv("احفظهم في حساب:", 14, MUTED, false);
        at.setPadding(0, dp(10), 0, dp(4));
        opts.addView(at);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        accRow = new LinearLayout(this);
        hs.addView(accRow);
        opts.addView(hs);
        paintAccounts();
        col.addView(opts);

        LinearLayout sel = new LinearLayout(this);
        sel.setPadding(0, dp(6), 0, dp(6));
        Button all = button("حدد الجديد كله", PALE, INK, v -> { for (int i = 0; i < boxes.size(); i++) boxes.get(i).setChecked(!have.contains(items.get(i).canon)); });
        Button none = button("الغي التحديد", PALE, INK, v -> { for (CheckBox c : boxes) c.setChecked(false); });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(44), 1);
        sp.setMargins(dp(3), 0, dp(3), 0);
        sel.addView(all, sp);
        sel.addView(none, new LinearLayout.LayoutParams(sp));
        col.addView(sel);

        for (Found f : items) {
            boolean exists = have.contains(f.canon);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(round(exists ? 0xFFF1ECE0 : WHITE, 12));
            row.setPadding(dp(8), dp(4), dp(8), dp(4));
            CheckBox cb = new CheckBox(this);
            cb.setTextSize(15);
            cb.setTextColor(exists ? MUTED : INK);
            cb.setChecked(!exists);
            cb.setOnCheckedChangeListener((v, c) -> { refreshNames(); countSelected(); });
            cb.setOnLongClickListener(v -> { editName(f); return true; });
            row.addView(cb);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.setMargins(0, dp(3), 0, dp(3));
            col.addView(row, rp);
            boxes.add(cb);
        }
        refreshNames();

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(GREEN);
        bar.setPadding(dp(10), dp(10), dp(10), dp(10));
        save = button("احفظ", GOLD, INK, v -> doSave());
        save.setTextSize(16);
        Button clear = button("امسح القائمة", GREEN2, 0xFFF3E9D2, v -> new AlertDialog.Builder(this)
                .setMessage("تمسح كل الأرقام المجموعة بدون حفظ؟")
                .setPositiveButton("امسح", (x, y) -> { CollectorService.found.clear(); finish(); })
                .setNegativeButton("لا", null).show());
        bar.addView(save, new LinearLayout.LayoutParams(0, dp(52), 2));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(52), 1);
        cp.setMarginStart(dp(8));
        bar.addView(clear, cp);
        root.addView(bar);
        setContentView(root);
        countSelected();
    }

    /** "Name (Group)" — or "Prefix 1 (Group)" when no name was found. The phone number never goes in the name. */
    private String finalName(Found f) {
        String g = label == null ? "" : label.getText().toString().trim();
        String base;
        if (f.name != null && !f.name.isEmpty()) base = f.name;
        else {
            String p = prefix == null ? "" : prefix.getText().toString().trim();
            Integer n = seq.get(f);
            base = (p.isEmpty() ? "بدون اسم" : p) + " " + (n == null ? 1 : n);
        }
        return g.isEmpty() ? base : base + " (" + g + ")";
    }

    private void refreshNames() {
        seq.clear();
        int k = 0;
        for (int i = 0; i < boxes.size(); i++) {
            Found f = items.get(i);
            if ((f.name == null || f.name.isEmpty()) && boxes.get(i).isChecked()) seq.put(f, ++k);
        }
        for (int i = 0; i < boxes.size(); i++) {
            Found f = items.get(i);
            boolean exists = boxes.get(i).getCurrentTextColor() == MUTED;
            boxes.get(i).setText(finalName(f) + "\n\u200E" + Num.pretty(f.canon)
                    + (f.app.isEmpty() ? "" : "   •  " + f.app) + (exists ? "   •  محفوظ عندك" : ""));
        }
    }

    private void editName(Found f) {
        EditText e = input(f.name == null ? "" : f.name, "الاسم");
        new AlertDialog.Builder(this).setTitle("عدّل الاسم").setView(e)
                .setPositiveButton("تمام", (x, y) -> { f.name = e.getText().toString().trim(); refreshNames(); })
                .setNegativeButton("إلغاء", null).show();
    }

    private void countSelected() {
        int n = 0;
        for (CheckBox c : boxes) if (c.isChecked()) n++;
        if (save != null) save.setText("احفظ " + n + " رقم" + (account.isEmpty() ? "" : " في " + account));
    }

    private void paintAccounts() {
        accRow.removeAllViews();
        if (accounts.isEmpty()) { accRow.addView(tv("ما لقيت حسابات — بينحفظون في الجوال", 14, MUTED, false)); return; }
        for (String a : accounts.keySet()) {
            boolean on = a.equals(account);
            Button b = button(a, on ? GOLD : PALE, INK, v -> { account = a; paintAccounts(); countSelected(); });
            b.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(38));
            p.setMarginEnd(dp(6));
            accRow.addView(b, p);
        }
    }

    private void doSave() {
        ArrayList<String[]> people = new ArrayList<>();
        ArrayList<String> savedKeys = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            if (!boxes.get(i).isChecked()) continue;
            Found f = items.get(i);
            people.add(new String[]{finalName(f), f.raw.startsWith("+") || f.raw.startsWith("00") ? f.raw : "+" + f.canon});
            savedKeys.add(f.canon);
        }
        if (people.isEmpty()) { toast("ما حددت ولا رقم"); return; }
        String lab = label.getText().toString().trim();
        String[] acc = accounts.get(account);
        final String labF = lab;
        prefs.edit().putString("prefix", prefix.getText().toString()).putString("label", lab)
                .putString("saveTo", account).apply();
        save.setEnabled(false);
        save.setText("أحفظ…");
        new Thread(() -> {
            try {
                int n = ContactStore.saveAll(getContentResolver(), people,
                        acc == null ? null : acc[0], acc == null ? null : acc[1], labF);
                for (String k : savedKeys) CollectorService.found.remove(k);
                ui.post(() -> new AlertDialog.Builder(this).setTitle("انحفظت ✅")
                        .setMessage(n + " اسم انحفظ في " + (account.isEmpty() ? "الجوال" : account)
                                + (labF.isEmpty() ? "" : "\nفي مجموعة: " + labF)
                                + "\n\nتحذفهم كلهم مرة وحدة من أسمائي ← الفقاعة ← المجموعات.")
                        .setPositiveButton("زين", (x, y) -> finish()).setCancelable(false).show());
            } catch (Exception e) {
                ui.post(() -> { save.setEnabled(true); countSelected(); toast("ما انحفظت: " + e.getMessage()); });
            }
        }).start();
    }

    // ------------------------------------------------------------------ helpers

    private EditText input(String text, String hint) {
        EditText e = new EditText(this);
        e.setText(text);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setTextSize(16);
        e.setBackground(round(0xFFF7F2E7, 12));
        e.setPadding(dp(12), 0, dp(12), 0);
        return e;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(WHITE, 16));
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        return c;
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
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setStateListAnimator(null);
        b.setGravity(Gravity.CENTER);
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
