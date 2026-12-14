package com.aborazan.rasail;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.aborazan.rasail.Ui.*;

/** رسائلي: the inbox sorted (banks, codes, ads, personal, other), a spending summary from bank messages, search. */
public class MainActivity extends Activity {
    private static final String[] TABS = {"🏦 البنوك", "🔑 الرموز", "📢 العروض", "👤 الشخصية", "📨 أخرى", "💰 المصاريف"};
    private static final int MONEY = 5;
    private static final String[] MONTHS = {"يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
            "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"};
    private static final String TRANSFERS = "count_transfers";
    private static int tab = MONEY;
    /** The sender picked in the strip under the tab's header, or null for all of them. */
    private static String source = null;
    /** What the red button calls each tab's messages, and the backup file's name. */
    private static final String[] WORD = {"رسائل البنوك", "الرموز", "العروض", "الرسائل الشخصية", "الرسائل الأخرى"};
    private static final String[] FILE = {"بنوك", "رموز", "عروض", "شخصية", "أخرى"};
    private static final String PENDING_CAT = "pending_cat";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Button[] chips = new Button[TABS.length];
    private FrameLayout body;
    private TextView banner;
    private static final int ROLE_REQ = 2;
    private TextView subtitle;
    private EditText search;
    private String query = "";
    private boolean loaded, loading, asked;

    private List<Sms> all = new ArrayList<>();
    private final List<List<Sms>> cats = new ArrayList<>();
    private List<Money.Txn> txns = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        for (int i = 0; i < Sms.CATS; i++) cats.add(new ArrayList<>());
        tab = getIntent().getIntExtra("tab", tab);
        getWindow().setStatusBarColor(NAVY);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(NAVY);
        head.setPadding(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 10));
        head.addView(tv(this, "✉️ رسائلي", 26, HEAD_TEXT, true));
        subtitle = tv(this, "", 13, HEAD_MUTED, false);
        head.addView(subtitle);
        search = input(this, "🔍 ابحث في كل الرسائل");
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable s) {
                query = Classify.norm(s.toString()).trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
        head.addView(search, full(this, 44, 10));
        root.addView(head);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackgroundColor(NAVY);
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 10));
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            Button t = button(this, TABS[i], NAVY2, HEAD_TEXT, v -> {
                tab = k;
                source = null;
                if (search.length() > 0) search.setText(""); else render();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
            p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
            bar.addView(t, p);
            chips[i] = t;
        }
        hs.addView(bar);
        root.addView(hs);

        body = new FrameLayout(this);
        banner = tv(this, "", 13, INK, true);
        banner.setBackgroundColor(GOLD);
        banner.setPadding(dp(this, 16), dp(this, 6), dp(this, 16), dp(this, 6));
        banner.setSingleLine(true);
        banner.setEllipsize(TextUtils.TruncateAt.END);
        banner.setOnClickListener(v -> DefaultApp.openDefaultApps(this));
        root.addView(banner, new LinearLayout.LayoutParams(-1, -2));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        render();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("tab")) { tab = i.getIntExtra("tab", tab); render(); }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (canRead()) { load(); render(); resumePendingDelete(); }
        else if (!asked) { asked = true; askPermissions(); }
        else render();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (canRead()) load(); else render();
    }

    private boolean canRead() {
        return checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    private void askPermissions() {
        List<String> p = new ArrayList<>();
        p.add(Manifest.permission.READ_SMS);
        p.add(Manifest.permission.RECEIVE_SMS);
        if (android.os.Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(p.toArray(new String[0]), 1);
    }

    private SharedPreferences prefs() { return getSharedPreferences(Otp.PREFS, MODE_PRIVATE); }

    private void load() {
        if (loading) return;
        loading = true;
        if (!loaded) render();
        bg.execute(() -> {
            List<Sms> list = Sms.readInbox(getContentResolver());
            List<List<Sms>> c = new ArrayList<>();
            for (int i = 0; i < Sms.CATS; i++) c.add(new ArrayList<>());
            List<Money.Txn> t = new ArrayList<>();
            for (Sms s : list) {
                c.get(s.cat).add(s);
                if (s.cat == Sms.BANK) {
                    Money.Txn x = Money.parse(s.body);
                    if (x != null) { x.date = s.date; x.bank = s.bank != null ? s.bank : s.address; x.sms = s; t.add(x); }
                }
            }
            ui.post(() -> {
                all = list;
                for (int i = 0; i < Sms.CATS; i++) { cats.get(i).clear(); cats.get(i).addAll(c.get(i)); }
                txns = t;
                loaded = true;
                loading = false;
                render();
                resumePendingDelete();
            });
        });
    }

    // ───────────────────────── screens ─────────────────────────

    private void render() {
        if (body == null) return;
        for (int i = 0; i < chips.length; i++) {
            String label = TABS[i] + (i < Sms.CATS && loaded ? "  " + cats.get(i).size() : "");
            chips[i].setText(label);
            boolean on = i == tab && query.isEmpty();
            chips[i].setBackground(round(this, on ? GOLD : NAVY2, 12));
            chips[i].setTextColor(on ? INK : HEAD_TEXT);
        }
        subtitle.setText(loaded ? all.size() + " رسالة في جوالك · ما يطلع شي منه" : "يرتّب رسائلك ويحسب مصاريفك");
        boolean isDef = DefaultApp.isDefault(this);
        banner.setVisibility(isDef ? View.VISIBLE : View.GONE);
        if (isDef) banner.setText("⚠️ رسائلي هو الافتراضي · اضغط للرجوع");
        body.removeAllViews();
        if (!canRead()) { noPermission(); return; }
        if (!loaded) {
            ProgressBar pb = new ProgressBar(this);
            body.addView(pb, new FrameLayout.LayoutParams(dp(this, 48), dp(this, 48), Gravity.CENTER));
            return;
        }
        if (!query.isEmpty()) {
            List<Sms> hits = new ArrayList<>();
            for (Sms s : all) if (s.search.contains(query)) hits.add(s);
            list(hits, tv(this, hits.size() + " نتيجة", 13, MUTED, false), true);
        } else if (tab == MONEY) {
            money();
        } else {
            List<Sms> shown = filtered(cats.get(tab));
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.VERTICAL);
            if (tab == Sms.OTP) head.addView(otpHeader());
            else { View del = deleteButton(tab); if (del != null) head.addView(del); }
            head.addView(sourceStrip(cats.get(tab)));
            list(shown, head, false);
        }
    }

    private void noPermission() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        LinearLayout c = card(this);
        c.addView(tv(this, "يحتاج إذن قراءة الرسائل", 18, INK, true));
        c.addView(tv(this, "التطبيق يقرأ الرسائل اللي في جوالك عشان يرتبها ويحسب مصاريفك. كل شي يصير داخل جوالك، وما يرسل ولا يحذف أي رسالة.", 14, MUTED, false));
        c.addView(button(this, "✅ اسمح", NAVY, WHITE, v -> askPermissions()), full(this, 46, 12));
        c.addView(button(this, "⚙️ افتح إعدادات التطبيق", PALE, INK, v -> openSettings()), full(this, 46, 8));
        c.addView(tv(this, "إذا الإذن رمادي وما يرضى ينفتح: في إعدادات التطبيق اضغط ⋮ فوق ← «السماح بالإعدادات المحظورة»، وبعدها الأذونات ← الرسائل ← سماح.", 13, MUTED, false));
        col.addView(c);
        sv.addView(col);
        body.addView(sv);
    }

    private void openSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    // ───────────────────────── senders strip ─────────────────────────

    private static String sourceOf(Sms s) { return s.bank != null ? s.bank : s.address; }

    private static List<Sms> filtered(List<Sms> list) {
        if (source == null) return list;
        List<Sms> out = new ArrayList<>();
        for (Sms s : list) if (source.equals(sourceOf(s))) out.add(s);
        return out;
    }

    /** The codes the red button deletes: all of them, or only the picked sender's. */
    private List<Sms> targets(int cat) { return new ArrayList<>(filtered(cats.get(cat))); }

    /** The red button: everything in the tab, or only the picked sender's; null when there is nothing. */
    private Button deleteButton(int cat) {
        int n = targets(cat).size();
        if (n == 0) return null;
        String label = source == null ? "🗑️ احذف كل " + WORD[cat] + " (" + n + ")" : "🗑️ احذف رسائل " + source + " (" + n + ")";
        Button b = button(this, label, RED, WHITE, v -> askDelete(cat));
        b.setFocusable(false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(this, 46));
        p.setMargins(dp(this, 4), dp(this, 8), dp(this, 4), 0);
        b.setLayoutParams(p);
        return b;
    }

    /** One thin row of senders with their counts, scrolling sideways; tap one to see only its messages. */
    private View sourceStrip(List<Sms> list) {
        Map<String, Integer> counts = new HashMap<>();
        for (Sms s : list) counts.merge(sourceOf(s), 1, Integer::sum);
        if (source != null && !counts.containsKey(source)) source = null;
        List<Map.Entry<String, Integer>> es = new ArrayList<>(counts.entrySet());
        Collections.sort(es, (a, b) -> b.getValue() - a.getValue());

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(this, 2), dp(this, 6), dp(this, 2), dp(this, 4));
        View[] picked = new View[1];
        row.addView(chip("الكل " + list.size(), source == null, v -> { source = null; render(); }));
        if (source == null) picked[0] = row.getChildAt(0);
        for (int i = 0; i < Math.min(80, es.size()); i++) {
            String k = es.get(i).getKey();
            boolean on = k.equals(source);
            Button b = chip(k + " " + es.get(i).getValue(), on, v -> { source = k.equals(source) ? null : k; render(); });
            row.addView(b);
            if (on) picked[0] = b;
        }
        hs.addView(row);
        hs.post(() -> {
            if (picked[0] != null) hs.scrollTo(Math.max(0, picked[0].getLeft() - (hs.getWidth() - picked[0].getWidth()) / 2), 0);
        });
        return hs;
    }

    private Button chip(String text, boolean on, View.OnClickListener l) {
        Button b = button(this, text, on ? GOLD : WHITE, on ? INK : NAVY, l);
        b.setTextSize(13);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        b.setFocusable(false);
        b.setPadding(dp(this, 12), 0, dp(this, 12), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 32));
        p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
        b.setLayoutParams(p);
        return b;
    }

    private View otpHeader() {
        LinearLayout c = card(this);
        Switch sw = new Switch(this);
        sw.setText("انسخ الرمز تلقائياً أول ما يوصل");
        sw.setTextSize(15);
        sw.setTextColor(INK);
        sw.setChecked(Otp.autoCopy(this));
        sw.setOnCheckedChangeListener((v, on) -> prefs().edit().putBoolean(Otp.AUTO_COPY, on).apply());
        c.addView(sw);
        String note = "أول ما توصل رسالة فيها رمز، يطلع لك إشعار فيه الرمز وزر «نسخ». واضغط الرمز الأصفر تحت عشان تنسخه.";
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            note += "\n⚠️ الإشعارات مقفلة، فما راح يطلع لك الإشعار.";
        }
        c.addView(tv(this, note, 13, MUTED, false));
        Button del = deleteButton(Sms.OTP);
        if (del != null) {
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) del.getLayoutParams();
            p.setMargins(0, dp(this, 12), 0, 0);
            c.addView(del);
        }
        return c;
    }

    // ───────────────────────── deleting ─────────────────────────

    private void askDelete(int cat) {
        List<Sms> list = targets(cat);
        int n = list.size();
        if (n == 0) return;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), dp(this, 8));
        col.addView(tv(this, "بس " + (source == null ? WORD[cat] : "رسائل " + source + " في هذا القسم") + "، والباقي ما ينلمس. قبل الحذف تنحفظ نسخة في التنزيلات ← Rasail.", 14, INK, false));
        if (cat == Sms.BANK) col.addView(tv(this, "\n⚠️ المصاريف محسوبة من رسائل البنوك، فلو حذفتها تختفي عملياتها من ملخص المصاريف.", 14, RED, true));
        if (cat == Sms.PERSONAL) col.addView(tv(this, "\n⚠️ هذي رسائل ناس، وبعد الحذف ما ترجع لصندوق الرسائل (تبقى بس في ملف النسخة).", 14, RED, true));
        col.addView(tv(this, "\n👀 عينة من اللي بينحذف (والكل تشوفه في القائمة):", 14, NAVY, true));
        for (int i = 0; i < Math.min(25, n); i++) {
            Sms s = list.get(i);
            String one = s.body.replace('\n', ' ');
            if (one.length() > 70) one = one.substring(0, 70) + "…";
            TextView t = tv(this, (s.code != null ? "🔑 " + s.code + "  ·  " : "✉️ ") + s.address + "\n" + one, 13, MUTED, false);
            t.setPadding(0, dp(this, 6), 0, dp(this, 6));
            col.addView(t);
        }
        if (n > 25) col.addView(tv(this, "… و" + (n - 25) + " غيرها", 13, MUTED, true));
        col.addView(tv(this, "\nأندرويد ما يسمح بالحذف إلا لتطبيق الرسائل الافتراضي، فإذا مو الافتراضي بيسألك الجوال تخليه الافتراضي.", 13, MUTED, false));
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        new AlertDialog.Builder(this)
                .setTitle("🗑️ تحذف " + n + " رسالة" + (source == null ? " من " + WORD[cat] : " من " + source) + "؟")
                .setView(sv)
                .setPositiveButton("احذف", (d, w) -> {
                    if (cat != Sms.PERSONAL) { becomeDefaultThenDelete(cat); return; }
                    new AlertDialog.Builder(this)
                            .setTitle("متأكد؟")
                            .setMessage("بتنحذف " + n + " رسالة شخصية من جوالك.")
                            .setPositiveButton("إيه، احذف", (d2, w2) -> becomeDefaultThenDelete(cat))
                            .setNegativeButton("لا", null)
                            .show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private static final String PENDING = "pending_delete";

    /** The person said "delete" and went to make Rasail the default: finish the job when they come back (10 minutes). */
    private void setPending(boolean on) {
        prefs().edit().putLong(PENDING, on ? System.currentTimeMillis() : 0).apply();
    }

    private boolean pending() {
        long t = prefs().getLong(PENDING, 0);
        return t > 0 && System.currentTimeMillis() - t < 10 * 60 * 1000L;
    }

    /** Called on return to the app and after each load: deletes when it was asked for and Rasail is now the default. */
    private void resumePendingDelete() {
        if (loaded && !loading && pending() && DefaultApp.isDefault(this)) {
            setPending(false);
            deleteMessages(prefs().getInt(PENDING_CAT, Sms.OTP));
        }
    }

    private void becomeDefaultThenDelete(int cat) {
        prefs().edit().putInt(PENDING_CAT, cat).apply();
        if (DefaultApp.isDefault(this)) { deleteMessages(cat); return; }
        DefaultApp.rememberPrevious(this);
        setPending(true);
        RoleManager rm = getSystemService(RoleManager.class);
        if (rm == null || !rm.isRoleAvailable(RoleManager.ROLE_SMS)) {
            Toast.makeText(this, "جوالك ما يسمح بتغيير تطبيق الرسائل", Toast.LENGTH_LONG).show();
            return;
        }
        try { startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), ROLE_REQ); }
        catch (RuntimeException e) { Toast.makeText(this, "ما قدرت أطلب الإذن: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != ROLE_REQ) return;
        if (DefaultApp.isDefault(this)) { setPending(false); deleteMessages(prefs().getInt(PENDING_CAT, Sms.OTP)); }
        else Toast.makeText(this, "رسائلي ما صار الافتراضي للحين. إذا خليته الافتراضي من الإعدادات، ارجع هنا ويكمل الحذف لحاله.", Toast.LENGTH_LONG).show();
    }

    private void deleteMessages(int cat) {
        if (cat < 0 || cat >= Sms.CATS) return;
        List<Sms> targets = targets(cat);
        if (targets.isEmpty()) return;
        int total = targets.size();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(this, 22), dp(this, 18), dp(this, 22), dp(this, 14));
        TextView pct = tv(this, "0%", 30, NAVY, true);
        pct.setGravity(Gravity.CENTER);
        pct.setTextDirection(View.TEXT_DIRECTION_LTR);
        box.addView(pct, new LinearLayout.LayoutParams(-1, -2));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(total);
        box.addView(bar, full(this, 18, 8));
        TextView line = tv(this, "⏳ أحفظ النسخة…", 14, MUTED, false);
        line.setGravity(Gravity.CENTER);
        box.addView(line, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog wait = new AlertDialog.Builder(this).setView(box).setCancelable(false).show();

        bg.execute(() -> {
            String file = backup(targets, FILE[cat]);
            int done = 0, passed = 0;
            if (file != null) {
                for (int i = 0; i < total; i += 100) {
                    List<Sms> part = targets.subList(i, Math.min(total, i + 100));
                    StringBuilder ids = new StringBuilder();
                    for (Sms s : part) { if (ids.length() > 0) ids.append(','); ids.append(s.id); }
                    int got = 0;
                    try { got = getContentResolver().delete(Uri.parse("content://sms"), "_id IN (" + ids + ")", null); }
                    catch (RuntimeException ignored) { }
                    if (got == 0) { // some phones refuse a batch: one by one
                        for (Sms s : part) {
                            try { got += getContentResolver().delete(Uri.parse("content://sms/" + s.id), null, null); }
                            catch (RuntimeException ignored) { }
                        }
                    }
                    done += got;
                    passed += part.size();
                    final int p = passed, d = done;
                    ui.post(() -> {
                        bar.setProgress(p);
                        pct.setText((int) (100L * p / total) + "%");
                        line.setText("أحذف… " + p + " من " + total);
                    });
                }
            }
            final int n = done;
            ui.post(() -> {
                wait.dismiss();
                loaded = false;
                load();
                String msg = file == null ? "ما قدرت أحفظ النسخة، فما حذفت شي"
                        : n == 0 ? "⚠️ الجوال ما سمح بالحذف"
                        : "✅ انحذف " + n + " رسالة";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            });
        });
    }

    /** Every message to delete, as text in Download/Rasail; the file name, or null when it could not be written. */
    private String backup(List<Sms> items, String kind) {
        String name = kind + "-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date()) + ".txt";
        StringBuilder sb = new StringBuilder();
        for (Sms s : items) {
            sb.append(s.address).append("  |  ").append(longDate(s.date)).append('\n').append(s.body).append("\n──────────\n");
        }
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Rasail");
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) return null;
            try (OutputStream o = getContentResolver().openOutputStream(u)) {
                if (o == null) return null;
                o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
            return name;
        } catch (Exception e) {
            return null;
        }
    }

    // ───────────────────────── message lists ─────────────────────────

    private void list(List<Sms> items, View header, boolean showCat) {
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setPadding(dp(this, 8), dp(this, 4), dp(this, 8), dp(this, 24));
        lv.setClipToPadding(false);
        if (header != null) lv.addHeaderView(header, null, false);
        if (items.isEmpty()) {
            TextView e = tv(this, "ما فيه رسائل هنا", 15, MUTED, false);
            e.setGravity(Gravity.CENTER);
            e.setPadding(0, dp(this, 40), 0, 0);
            lv.addFooterView(e, null, false);
        }
        lv.setAdapter(new BaseAdapter() {
            public int getCount() { return items.size(); }
            public Object getItem(int i) { return items.get(i); }
            public long getItemId(int i) { return items.get(i).id; }
            public View getView(int i, View v, ViewGroup parent) {
                Row r = v == null ? new Row() : (Row) v.getTag();
                Sms s = items.get(i);
                r.bind(s, showCat);
                return r.root;
            }
        });
        lv.setOnItemClickListener((p, v, pos, id) -> {
            Object o = p.getItemAtPosition(pos);
            if (o instanceof Sms) open((Sms) o);
        });
        body.addView(lv);
    }

    /** One message in a list. */
    private final class Row {
        final LinearLayout root, card;
        final TextView who, when, text;
        final Button code;
        Sms sms;

        Row() {
            root = new LinearLayout(MainActivity.this);
            root.setPadding(0, dp(MainActivity.this, 4), 0, dp(MainActivity.this, 4));
            root.setTag(this);
            card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(round(MainActivity.this, WHITE, 14));
            card.setPadding(dp(MainActivity.this, 12), dp(MainActivity.this, 10), dp(MainActivity.this, 12), dp(MainActivity.this, 10));
            root.addView(card, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout top = new LinearLayout(MainActivity.this);
            who = tv(MainActivity.this, "", 14, NAVY, true);
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            when = tv(MainActivity.this, "", 12, MUTED, false);
            top.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(when, new LinearLayout.LayoutParams(-2, -2));
            card.addView(top);
            code = button(MainActivity.this, "", GOLD, INK, v -> {
                if (sms != null && sms.code != null) copyCode(sms.code);
            });
            code.setTextSize(16);
            code.setFocusable(false);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, dp(MainActivity.this, 38));
            cp.setMargins(0, dp(MainActivity.this, 6), 0, dp(MainActivity.this, 2));
            card.addView(code, cp);
            text = tv(MainActivity.this, "", 14, INK, false);
            text.setMaxLines(3);
            text.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(text);
        }

        void bind(Sms s, boolean showCat) {
            sms = s;
            who.setText((showCat ? TABS[s.cat].substring(0, 2) + " " : "") + s.who());
            when.setText(shortDate(s.date));
            text.setText(s.body);
            if (s.code != null) { code.setVisibility(View.VISIBLE); code.setText("📋 " + s.code); }
            else code.setVisibility(View.GONE);
        }
    }

    private void copyCode(String c) {
        Otp.copy(this, "code", c);
        Toast.makeText(this, "انتسخ الرمز " + c, Toast.LENGTH_SHORT).show();
    }

    private void open(Sms s) {
        ScrollView sv = new ScrollView(this);
        TextView t = tv(this, s.body + "\n\n" + longDate(s.date), 15, INK, false);
        t.setTextIsSelectable(true);
        t.setPadding(dp(this, 20), dp(this, 12), dp(this, 20), dp(this, 4));
        sv.addView(t);
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(s.who()).setView(sv)
                .setNegativeButton("إغلاق", null);
        if (s.code != null) {
            d.setPositiveButton("🔑 نسخ الرمز", (x, y) -> copyCode(s.code));
            d.setNeutralButton("نسخ النص", (x, y) -> copyText(s.body));
        } else {
            d.setPositiveButton("📋 نسخ النص", (x, y) -> copyText(s.body));
            if (Classify.isPhone(s.address)) {
                d.setNeutralButton("↩️ رد", (x, y) -> {
                    try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + s.address))); }
                    catch (RuntimeException e) { Toast.makeText(this, "ما لقيت تطبيق رسائل", Toast.LENGTH_SHORT).show(); }
                });
            }
        }
        d.show();
    }

    private void copyText(String text) {
        Otp.copy(this, "sms", text);
        Toast.makeText(this, "انتسخ النص", Toast.LENGTH_SHORT).show();
    }

    // ───────────────────────── spending ─────────────────────────

    private static String sar(double v) { return String.format(Locale.US, "%,.2f ر.س", v); }

    private static long startOfDay(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static long startOfMonth(int monthsBack) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(startOfDay(System.currentTimeMillis()));
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.add(Calendar.MONTH, -monthsBack);
        return c.getTimeInMillis();
    }

    private void money() {
        boolean withTransfers = prefs().getBoolean(TRANSFERS, true);
        List<Money.Txn> use = new ArrayList<>();
        for (Money.Txn t : txns) if (withTransfers || !Money.TRANSFER.equals(t.kind)) use.add(t);

        long now = System.currentTimeMillis(), today = startOfDay(now), week = today - 6L * 86400000L;
        long month = startOfMonth(0), lastMonth = startOfMonth(1);
        double dToday = 0, dWeek = 0, dMonth = 0, dLast = 0;
        int nMonth = 0, foreign = 0;
        Map<String, double[]> shops = new HashMap<>(), kinds = new HashMap<>(), banks = new HashMap<>();
        double[] months = new double[6];
        long[] monthStart = new long[7];
        for (int i = 0; i <= 6; i++) monthStart[i] = startOfMonth(i);

        for (Money.Txn t : use) {
            if (!t.sar()) { if (t.date >= month) foreign++; continue; }
            if (t.date >= today) dToday += t.amount;
            if (t.date >= week) dWeek += t.amount;
            if (t.date >= month) {
                dMonth += t.amount; nMonth++;
                add(shops, t.merchant, t.amount);
                add(kinds, t.kind, t.amount);
                add(banks, t.bank, t.amount);
            } else if (t.date >= lastMonth) dLast += t.amount;
            for (int i = 0; i < 6; i++) if (t.date >= monthStart[i] && (i == 0 || t.date < monthStart[i - 1])) months[i] += t.amount;
        }

        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);

        LinearLayout c = card(this);
        c.addView(tv(this, "صرفك هذا الشهر", 14, MUTED, false));
        TextView big = tv(this, sar(dMonth), 30, NAVY, true);
        big.setTextDirection(View.TEXT_DIRECTION_LTR);
        big.setGravity(Gravity.START);
        c.addView(big);
        c.addView(tv(this, nMonth + " عملية", 13, MUTED, false));
        c.addView(pair(this, "اليوم", sar(dToday), INK));
        c.addView(pair(this, "آخر 7 أيام", sar(dWeek), INK));
        c.addView(pair(this, "الشهر اللي فات", sar(dLast), INK));
        if (foreign > 0) c.addView(tv(this, "وفيه " + foreign + " عملية بعملات ثانية (ما انحسبت في المجموع)", 12, MUTED, false));
        Switch sw = new Switch(this);
        sw.setText("احسب التحويلات مع المصاريف");
        sw.setTextColor(INK);
        sw.setChecked(withTransfers);
        sw.setOnCheckedChangeListener((v, on) -> { prefs().edit().putBoolean(TRANSFERS, on).apply(); render(); });
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(-1, -2);
        swp.setMargins(0, dp(this, 8), 0, 0);
        c.addView(sw, swp);
        col.addView(c);

        c = card(this);
        c.addView(tv(this, "📊 آخر 6 شهور", 16, INK, true));
        double max = 1;
        for (double v : months) max = Math.max(max, v);
        Calendar cal = Calendar.getInstance();
        for (int i = 0; i < 6; i++) {
            cal.setTimeInMillis(monthStart[i]);
            c.addView(barRow(MONTHS[cal.get(Calendar.MONTH)], months[i], max, i == 0 ? SKY : PALE));
        }
        col.addView(c);

        if (!shops.isEmpty()) col.addView(top("🛍️ أكثر الأماكن صرفاً هذا الشهر", shops, 8));
        if (!kinds.isEmpty()) col.addView(top("🧾 حسب النوع", kinds, 6));
        if (banks.size() > 1) col.addView(top("🏦 حسب البنك", banks, 8));

        c = card(this);
        c.addView(tv(this, "🕒 آخر العمليات", 16, INK, true));
        int shown = 0;
        for (Money.Txn t : use) {
            if (shown++ >= 40) break;
            LinearLayout r = pair(this, t.merchant + "  ·  " + shortDate(t.date),
                    t.sar() ? sar(t.amount) : String.format(Locale.US, "%,.2f %s", t.amount, t.cur), t.sar() ? INK : MUTED);
            r.setOnClickListener(v -> open((Sms) t.sms));
            c.addView(r);
        }
        if (use.isEmpty()) c.addView(tv(this, "ما لقيت عمليات شراء في رسائل البنوك.", 14, MUTED, false));
        col.addView(c);

        col.addView(tv(this, "الأرقام محسوبة من رسائل البنوك اللي في جوالك، فإذا حذفت رسائل قديمة ما تنحسب. الحوالات الواردة والاسترداد والعمليات المرفوضة ما تنحسب.", 12, MUTED, false));
        sv.addView(col);
        body.addView(sv);
    }

    private static void add(Map<String, double[]> m, String k, double v) {
        double[] a = m.get(k);
        if (a == null) m.put(k, a = new double[2]);
        a[0] += v;
        a[1]++;
    }

    private LinearLayout top(String title, Map<String, double[]> m, int n) {
        LinearLayout c = card(this);
        c.addView(tv(this, title, 16, INK, true));
        List<Map.Entry<String, double[]>> es = new ArrayList<>(m.entrySet());
        Collections.sort(es, (a, b) -> Double.compare(b.getValue()[0], a.getValue()[0]));
        double max = es.isEmpty() ? 1 : Math.max(1, es.get(0).getValue()[0]);
        for (int i = 0; i < Math.min(n, es.size()); i++) {
            Map.Entry<String, double[]> e = es.get(i);
            c.addView(barRow(e.getKey() + " (" + (int) e.getValue()[1] + ")", e.getValue()[0], max, SKY));
        }
        return c;
    }

    private LinearLayout barRow(String label, double v, double max, int color) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(this, 5), 0, dp(this, 3));
        r.addView(pair(this, label, sar(v), INK));
        LinearLayout track = new LinearLayout(this);
        track.setBackground(round(this, BG, 4));
        track.setWeightSum(1f);
        View fill = new View(this);
        fill.setBackground(round(this, color, 4));
        float w = (float) Math.max(0.01, Math.min(1, v / max));
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, w));
        r.addView(track, new LinearLayout.LayoutParams(-1, dp(this, 8)));
        return r;
    }

    // ───────────────────────── dates ─────────────────────────

    private static String shortDate(long t) {
        Calendar now = Calendar.getInstance(), c = Calendar.getInstance();
        c.setTimeInMillis(t);
        if (t >= startOfDay(System.currentTimeMillis())) return new SimpleDateFormat("h:mm a", Locale.US).format(new Date(t));
        if (c.get(Calendar.YEAR) == now.get(Calendar.YEAR)) return new SimpleDateFormat("d/M", Locale.US).format(new Date(t));
        return new SimpleDateFormat("d/M/yyyy", Locale.US).format(new Date(t));
    }

    private static String longDate(long t) {
        return new SimpleDateFormat("yyyy/MM/dd  h:mm a", Locale.US).format(new Date(t));
    }
}
