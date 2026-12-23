package com.aborazan.asmaai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.aborazan.asmaai.ContactStore.Group;
import com.aborazan.asmaai.ContactStore.Person;
import com.aborazan.asmaai.ContactStore.Stats;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One screen, four tabs: names, duplicates, statistics, ideas. All views built in code. */
public class MainActivity extends Activity {
    static final int GREEN = 0xFF1F3B2D, GREEN2 = 0xFF2F5543, GOLD = 0xFFC9A24A, CREAM = 0xFFF7F2E7,
            WHITE = 0xFFFFFFFF, INK = 0xFF1B1B1B, MUTED = 0xFF6E6A60, RED = 0xFFB3412E, PALE = 0xFFEDE4CF;
    private static final int REQ = 1;
    private static final String[] TABS = {"الأسماء", "المكررات", "إحصائيات", "أفكار", "الفقاعة"};
    private static final String[][] FILTERS = {
            {"all", "الكل"}, {"multi", "أكثر من رقم"}, {"nonum", "بدون رقم"},
            {"noname", "بدون اسم"}, {"apponly", "بس في واتساب/تطبيق"}, {"intl", "أرقام دولية"}, {"local", "بدون مفتاح +"}};

    private float d;
    private FrameLayout body;
    private TextView subtitle;
    private final Button[] tabButtons = new Button[TABS.length];
    private int tab = 0;
    private ArrayList<Person> all = new ArrayList<>();   // what the screens show (maybe one account only)
    private ArrayList<Person> full = new ArrayList<>();  // everything on the phone
    private LinearLayout accBar;
    private boolean loaded, backedUp, byNumber = true, reloadOnResume;
    private String query = "", filter = "all";
    private int dupLimit = 40;
    /** Third view of the duplicates tab: names alike at the start or the end. */
    private boolean byAffix;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    // =================================================================== lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        d = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("asmaai", MODE_PRIVATE);
        getWindow().setStatusBarColor(GREEN);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(GREEN);
        header.setPadding(dp(18), dp(14), dp(18), dp(6));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(tv("أسمائي", 26, 0xFFF3E9D2, true));
        subtitle = tv("قراءة وتنظيف جهات الاتصال", 13, 0xFFCFC5AE, false);
        titles.addView(subtitle);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        Button refresh = button("↻", GREEN2, 0xFFF3E9D2, v -> { if (hasPerm()) load(); });
        refresh.setTextSize(20);
        header.addView(refresh, new LinearLayout.LayoutParams(dp(48), dp(44)));
        root.addView(header);

        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setBackgroundColor(GREEN);
        tabBar.setPadding(dp(8), 0, dp(8), dp(10));
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            Button b = button(TABS[i], GREEN2, 0xFFF3E9D2, v -> selectTab(k));
            b.setTextSize(13);
            b.setPadding(dp(2), 0, dp(2), 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1);
            p.setMargins(dp(2), 0, dp(2), 0);
            tabBar.addView(b, p);
            tabButtons[i] = b;
        }
        root.addView(tabBar);

        HorizontalScrollView accScroll = new HorizontalScrollView(this);
        accScroll.setHorizontalScrollBarEnabled(false);
        accScroll.setBackgroundColor(GREEN2);
        accBar = new LinearLayout(this);
        accBar.setGravity(Gravity.CENTER_VERTICAL);
        accBar.setPadding(dp(10), dp(6), dp(10), dp(6));
        accScroll.addView(accBar);
        root.addView(accScroll);

        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        styleTabs();

        if (hasPerm()) load(); else askScreen(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (loaded && tab == 4) render();
        if (reloadOnResume && hasPerm()) { reloadOnResume = false; load(); }
    }

    private boolean hasPerm() {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    private void askScreen(boolean denied) {
        body.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(28), dp(28), dp(28), dp(28));
        TextView t = tv("👋 أهلاً\n\nالتطبيق يحتاج إذن قراءة جهات الاتصال عشان يفرز الأسماء ويطلع المكرر، "
                + "وإذن التعديل عشان يقدر يحذف المكرر لما تطلب.\n\nما يطلع شي من جوالك — كل شي يصير عندك.",
                17, INK, false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.3f);
        col.addView(t);
        if (denied) {
            TextView w = tv("رفضت الإذن. افتح الإعدادات ← الأذونات ← جهات الاتصال ← سماح.", 15, RED, true);
            w.setGravity(Gravity.CENTER);
            w.setPadding(0, dp(16), 0, 0);
            col.addView(w);
        }
        Button b = button(denied ? "افتح الإعدادات" : "اسمح بقراءة الأسماء", GOLD, INK, v -> {
            if (denied && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
                reloadOnResume = true;
            } else {
                requestPermissions(new String[]{Manifest.permission.READ_CONTACTS,
                        Manifest.permission.WRITE_CONTACTS}, REQ);
            }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(54));
        p.topMargin = dp(28);
        col.addView(b, p);
        body.addView(col, new FrameLayout.LayoutParams(-1, -1));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (hasPerm()) load(); else askScreen(true);
    }

    // =================================================================== loading

    private void load() {
        showBusy("أقرأ الأسماء…");
        bg.execute(() -> {
            try {
                ArrayList<Person> l = ContactStore.load(getContentResolver());
                ui.post(() -> {
                    full = l;
                    loaded = true;
                    applyScope();
                });
            } catch (Exception e) {
                ui.post(() -> showError("ما قدرت أقرأ الأسماء: " + e.getMessage()));
            }
        });
    }

    /** Shows either every contact or only those saved in the chosen main account. */
    private void applyScope() {
        String only = prefs.getString("only", "");
        LinkedHashMap<String, Integer> accs = ContactStore.realAccounts(full);
        if (!only.isEmpty() && !accs.containsKey(only)) only = "";
        ContactStore.only = only;
        if (only.isEmpty()) all = full;
        else {
            all = new ArrayList<>();
            for (Person p : full) if (p.accounts.contains(only)) all.add(p);
        }
        accBar.removeAllViews();
        TextView lab = tv("اعرض: ", 13, 0xFFF3E9D2, false);
        accBar.addView(lab);
        addScopeChip("كل الحسابات", "", only);
        for (Map.Entry<String, Integer> e : accs.entrySet()) addScopeChip(e.getKey() + " (" + e.getValue() + ")", e.getKey(), only);
        updateSubtitle();
        render();
    }

    private void addScopeChip(String text, String key, String current) {
        boolean on = key.equals(current);
        Button b = button(text, on ? GOLD : GREEN, on ? INK : 0xFFF3E9D2, v -> {
            prefs.edit().putString("only", key).apply();
            dupLimit = 40;
            applyScope();
        });
        b.setTextSize(13);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(34));
        p.setMarginStart(dp(6));
        accBar.addView(b, p);
    }

    private void updateSubtitle() {
        int nums = 0;
        for (Person p : all) nums += p.nums.size();
        int dups = ContactStore.byNumber(all, ignored()).size() + ContactStore.byName(all, ignored()).size();
        subtitle.setText(all.size() + " اسم  •  " + nums + " رقم  •  " + dups + " مجموعة مكررة");
    }

    private void showBusy(String msg) {
        body.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.addView(new ProgressBar(this));
        TextView t = tv(msg, 16, MUTED, false);
        t.setPadding(0, dp(12), 0, 0);
        col.addView(t);
        body.addView(col, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showError(String msg) {
        body.removeAllViews();
        TextView t = tv("⚠️ " + msg, 16, RED, false);
        t.setPadding(dp(24), dp(24), dp(24), dp(24));
        body.addView(t);
    }

    private void selectTab(int i) {
        tab = i;
        dupLimit = 40;
        styleTabs();
        render();
    }

    private void styleTabs() {
        for (int i = 0; i < tabButtons.length; i++) {
            boolean on = i == tab;
            tabButtons[i].setBackground(round(on ? GOLD : GREEN2, 12));
            tabButtons[i].setTextColor(on ? INK : 0xFFF3E9D2);
        }
    }

    private void render() {
        if (!loaded) return;
        body.removeAllViews();
        switch (tab) {
            case 0: renderNames(); break;
            case 1: renderDups(); break;
            case 2: renderStats(); break;
            case 3: renderIdeas(); break;
            default: renderBubble(); break;
        }
    }

    // =================================================================== tab 1: names

    private void renderNames() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(12), dp(12), 0);

        EditText search = new EditText(this);
        search.setHint("🔍 ابحث باسم أو رقم…");
        search.setSingleLine(true);
        search.setText(query);
        search.setTextSize(16);
        search.setBackground(round(WHITE, 14));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        col.addView(search, new LinearLayout.LayoutParams(-1, dp(50)));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, dp(8), 0, dp(4));
        for (String[] f : FILTERS) {
            boolean on = f[0].equals(filter);
            Button c = button(f[1], on ? GOLD : PALE, INK, v -> { filter = f[0]; render(); });
            c.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(36));
            p.setMarginEnd(dp(6));
            chips.addView(c, p);
        }
        hs.addView(chips);
        col.addView(hs);

        TextView count = tv("", 13, MUTED, false);
        count.setPadding(dp(4), dp(4), dp(4), dp(6));
        col.addView(count);

        ArrayList<Person> shown = new ArrayList<>();
        NameAdapter adapter = new NameAdapter(shown);
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parent, view, pos, id) -> openContact(shown.get(pos)));
        col.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1));

        Runnable apply = () -> {
            shown.clear();
            shown.addAll(filtered());
            adapter.notifyDataSetChanged();
            count.setText(shown.size() + " من " + all.size() + "  •  مرتبة أبجدياً  •  اضغط على الاسم يفتحه");
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { query = s.toString(); apply.run(); }
        });
        apply.run();
        body.addView(col, new FrameLayout.LayoutParams(-1, -1));
    }

    private ArrayList<Person> filtered() {
        String qn = Text.norm(query);
        String qd = query.replaceAll("[^0-9٠-٩]", "");
        if (!qd.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (char c : qd.toCharArray()) sb.append(c >= '٠' && c <= '٩' ? (char) ('0' + (c - '٠')) : c);
            qd = sb.toString();
            if (qd.startsWith("0")) qd = qd.replaceFirst("^0+", "");
        }
        ArrayList<Person> out = new ArrayList<>();
        for (Person p : all) {
            switch (filter) {
                case "multi": if (p.nums.size() < 2) continue; break;
                case "nonum": if (!p.nums.isEmpty()) continue; break;
                case "noname": if (!p.noName()) continue; break;
                case "apponly": if (!p.appOnly()) continue; break;
                case "intl": {
                    boolean any = false;
                    for (String n : p.nums) if (n.length() >= 8 && !n.startsWith("966") && !Num.isService(n)) any = true;
                    if (!any) continue;
                    break;
                }
                case "local": {
                    boolean any = false;
                    for (String r : p.raw) if (Num.isLocalFormat(r)) any = true;
                    if (!any) continue;
                    break;
                }
                default: break;
            }
            if (!query.trim().isEmpty()) {
                boolean hit = !qn.isEmpty() && p.norm.contains(qn);
                if (!hit && qd.length() >= 3) for (String n : p.nums) if (n.contains(qd)) { hit = true; break; }
                if (!hit) continue;
            }
            out.add(p);
        }
        return out;
    }

    private final class NameAdapter extends BaseAdapter {
        final List<Person> items;
        NameAdapter(List<Person> items) { this.items = items; }
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return items.get(i).id; }

        public View getView(int i, View v, ViewGroup parent) {
            LinearLayout row;
            if (v instanceof LinearLayout) row = (LinearLayout) v;
            else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(14), dp(10), dp(14), dp(10));
                row.addView(tv("", 17, INK, true));
                row.addView(tv("", 14, MUTED, false));
                row.addView(tv("", 12, 0xFF8A7A50, false));
                row.setLayoutParams(new ListView.LayoutParams(-1, -2));
            }
            Person p = items.get(i);
            ((TextView) row.getChildAt(0)).setText(p.shownName());
            ((TextView) row.getChildAt(1)).setText(p.numbersText());
            ((TextView) row.getChildAt(2)).setText(p.accountsText());
            row.setBackground(round(i % 2 == 0 ? WHITE : 0xFFFBF8F1, 10));
            return row;
        }
    }

    // =================================================================== tab 2: duplicates

    private HashSet<String> ignored() {
        return new HashSet<>(prefs.getStringSet("ignored", new HashSet<>()));
    }

    private void renderDups() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);

        HashSet<String> ign = ignored();
        ArrayList<Group> numG = ContactStore.byNumber(all, ign);
        ArrayList<Group> nameG = ContactStore.byName(all, ign);
        int inner = 0;
        for (Person p : all) inner += p.innerDups;

        ArrayList<Person> back = returned();
        if (!back.isEmpty()) col.addView(returnedCard(back));

        LinearLayout top = card();
        top.addView(tv("💾 قبل أي حذف ينحفظ ملف نسخة احتياطية تلقائياً في: التنزيلات ← Asmaai", 14, MUTED, false));
        Button bk = button("خذ نسخة احتياطية الحين", GREEN2, WHITE, v -> doBackup(true));
        top.addView(bk, full(46, 10));
        col.addView(top);

        LinearLayout seg = new LinearLayout(this);
        seg.setPadding(0, dp(4), 0, dp(4));
        ArrayList<Group> affG = ContactStore.byAffix(all, ign);
        Button a = button("📞 نفس الرقم (" + numG.size() + ")", byNumber && !byAffix ? GOLD : PALE, INK,
                v -> { byNumber = true; byAffix = false; dupLimit = 40; render(); });
        Button b = button("👤 نفس الاسم (" + nameG.size() + ")", !byNumber && !byAffix ? GOLD : PALE, INK,
                v -> { byNumber = false; byAffix = false; dupLimit = 40; render(); });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(46), 1);
        sp.setMargins(dp(3), 0, dp(3), 0);
        seg.addView(a, sp);
        seg.addView(b, new LinearLayout.LayoutParams(sp));
        col.addView(seg);
        Button af = button("🔤 بداية أو نهاية متشابهة (" + affG.size() + ")", byAffix ? GOLD : PALE, INK,
                v -> { byAffix = true; dupLimit = 40; render(); });
        LinearLayout.LayoutParams afp = new LinearLayout.LayoutParams(-1, dp(46));
        afp.setMargins(dp(3), 0, dp(3), dp(4));
        col.addView(af, afp);
        if (byAffix) {
            renderAffix(col, affG);
            body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            return;
        }

        if (inner > 0) {
            LinearLayout c = card();
            c.addView(tv("🔁 فيه " + inner + " رقم محفوظ مرتين داخل نفس الاسم", 15, INK, true));
            final int innerF = inner;
            c.addView(button("احذف التكرار الداخلي (" + inner + ")", GOLD, INK, v -> confirm(
                    "تنظيف داخلي", "بيتم حذف " + innerF + " رقم مكرر داخل نفس جهة الاتصال. الاسم يبقى وما ينحذف أي شخص.",
                    () -> runChange(() -> ContactStore.cleanInner(getContentResolver()) + " رقم انحذف"))), full(46, 8));
            col.addView(c);
        }

        ArrayList<Group> groups = byNumber ? numG : nameG;
        TextView explain = tv(byNumber
                ? "نفس الرقم محفوظ بأكثر من اسم. اختر الاسم الأصلي (⭐ = المقترح: اللي عنده أرقام أكثر واسمه أكمل)، والباقي ينحذف."
                : "أسماء متطابقة (بعد تجاهل الهمزات والتشكيل والمسافات). اختر الأصلي، وأرقام الباقين تنتقل له قبل الحذف.",
                14, MUTED, false);
        explain.setPadding(dp(6), dp(6), dp(6), dp(6));
        col.addView(explain);
        TextView note = tv("ℹ️ الأسماء الموجودة بس داخل واتساب أو تيليقرام ما تنعرض هنا، لأن حذفها من الجوال ما ينفع: التطبيق يرجّعها. "
                + "تلقاها في الأسماء ← فلتر \"بس في واتساب/تطبيق\".", 13, MUTED, false);
        note.setPadding(dp(6), 0, dp(6), dp(6));
        col.addView(note);

        if (groups.isEmpty()) {
            TextView ok = tv("ما فيه مكررات هنا 👌", 18, GREEN, true);
            ok.setGravity(Gravity.CENTER);
            ok.setPadding(0, dp(40), 0, dp(40));
            col.addView(ok);
        } else {
            int extra = 0;
            for (Group g : groups) extra += g.people.size() - 1;
            final int extraF = extra;
            col.addView(button("⚡ حل الكل تلقائياً — يحذف " + extra + " ويبقي المقترح", RED, WHITE, v -> confirm(
                    "حل الكل",
                    "بيتم حذف " + extraF + " جهة اتصال مكررة، ويبقى الأصلي المختار في كل مجموعة"
                            + " (وتنتقل له الأرقام الناقصة).\n\nبتنحفظ نسخة احتياطية قبل الحذف.",
                    () -> runChange(() -> {
                        int n = 0;
                        for (Group g : groups) n += logAndResolve(g, g.chosen, true);
                        return n + " مكرر انحذف";
                    }))), full(50, 4));
            for (int i = 0; i < groups.size() && i < dupLimit; i++) col.addView(groupCard(groups.get(i)));
            if (groups.size() > dupLimit) {
                col.addView(button("عرض المزيد (" + (groups.size() - dupLimit) + " باقي)", PALE, INK,
                        v -> { dupLimit += 60; render(); }), full(46, 8));
            }
        }
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private View groupCard(Group g) {
        LinearLayout c = card();
        c.addView(tv(g.title, 16, INK, true));
        int best = ContactStore.bestIndex(g.people);

        RadioGroup rg = new RadioGroup(this);
        rg.setPadding(0, dp(6), 0, dp(4));
        for (int i = 0; i < g.people.size(); i++) {
            Person p = g.people.get(i);
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(p.shownName() + (i == best ? "  ⭐" : "") + "\n" + p.numbersText() + "\n" + p.accountsText());
            rb.setTextSize(15);
            rb.setTextColor(INK);
            rb.setPadding(dp(4), dp(6), dp(4), dp(6));
            final int k = i;
            rb.setOnClickListener(v -> g.chosen = k);
            rb.setOnLongClickListener(v -> { openContact(p); return true; });
            rg.addView(rb);
            if (i == g.chosen) rb.setChecked(true);
        }
        c.addView(rg);

        CheckBox merge = new CheckBox(this);
        merge.setText("انقل أرقام المحذوفين للأصلي إذا ناقصة");
        merge.setTextSize(14);
        merge.setTextColor(MUTED);
        merge.setChecked(true);
        c.addView(merge);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(8), 0, 0);
        Button keep = button("✔ احتفظ بالمختار واحذف الباقي", GREEN, WHITE, v -> {
            Person k = g.people.get(g.chosen);
            StringBuilder del = new StringBuilder();
            for (int i = 0; i < g.people.size(); i++)
                if (i != g.chosen) del.append("• ").append(g.people.get(i).shownName()).append('\n');
            confirm("تأكيد", "يبقى: " + k.shownName() + "\n\nينحذف:\n" + del,
                    () -> runChange(() -> logAndResolve(g, g.chosen, merge.isChecked())
                            + " انحذف، وبقي " + k.shownName()));
        });
        keep.setTextSize(14);
        Button skip = button("مو مكرر", PALE, INK, v -> {
            HashSet<String> s = ignored();
            s.add(g.key);
            prefs.edit().putStringSet("ignored", s).apply();
            toast("ما راح أعرضها مرة ثانية");
            updateSubtitle();
            render();
        });
        skip.setTextSize(14);
        row.addView(keep, new LinearLayout.LayoutParams(0, dp(46), 2.2f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(46), 1);
        sp.setMarginStart(dp(8));
        row.addView(skip, sp);
        c.addView(row);
        return c;
    }

    // ---------------------------------------------------------------- names alike at the start or end

    private void renderAffix(LinearLayout col, ArrayList<Group> groups) {
        TextView explain = tv("أسماء تتشابه في أول كلمتين أو آخر كلمتين، مثل «محمد العتيبي» و«محمد العتيبي شغل»، أو اسم جروب ورقم مثل «تاجر 1» و«تاجر 2». "
                + "ممكن يكونون ناس مختلفين، فحدد اللي تبي تحذفه، أو «حدد الكل» إذا المجموعة كلها ما تبيها.", 14, MUTED, false);
        explain.setPadding(dp(6), dp(6), dp(6), dp(6));
        col.addView(explain);
        if (groups.isEmpty()) {
            TextView ok = tv("ما فيه أسماء متشابهة 👌", 18, GREEN, true);
            ok.setGravity(Gravity.CENTER);
            ok.setPadding(0, dp(40), 0, dp(40));
            col.addView(ok);
            return;
        }
        for (int i = 0; i < groups.size() && i < dupLimit; i++) col.addView(affixCard(groups.get(i)));
        if (groups.size() > dupLimit) {
            col.addView(button("عرض المزيد (" + (groups.size() - dupLimit) + " باقي)", PALE, INK,
                    v -> { dupLimit += 60; render(); }), full(46, 8));
        }
    }

    private View affixCard(Group g) {
        LinearLayout c = card();
        c.addView(tv(g.title, 16, INK, true));
        ArrayList<CheckBox> boxes = new ArrayList<>();
        Button del = button("", RED, WHITE, null);
        Runnable count = () -> {
            int n = 0;
            for (CheckBox x : boxes) if (x.isChecked()) n++;
            del.setText(n == 0 ? "🗑️ حدد اللي تبي تحذفه" : "🗑️ احذف المحدد (" + n + ")");
            del.setEnabled(n > 0);
            del.setAlpha(n > 0 ? 1f : 0.5f);
        };
        for (Person p : g.people) {
            CheckBox cb = new CheckBox(this);
            cb.setText(p.shownName() + "\n" + p.numbersText() + "\n" + p.accountsText());
            cb.setTextSize(15);
            cb.setTextColor(INK);
            cb.setPadding(dp(4), dp(6), dp(4), dp(6));
            cb.setOnCheckedChangeListener((v, on) -> count.run());
            cb.setOnLongClickListener(v -> { openContact(p); return true; });
            boxes.add(cb);
            c.addView(cb);
        }

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(8), 0, 0);
        Button all = button("☑️ حدد الكل", PALE, INK, v -> {
            boolean any = false;
            for (CheckBox x : boxes) if (!x.isChecked()) { any = true; break; }
            for (CheckBox x : boxes) x.setChecked(any);
        });
        all.setTextSize(14);
        Button skip = button("مو مكرر", PALE, INK, v -> {
            HashSet<String> s = ignored();
            s.add(g.key);
            prefs.edit().putStringSet("ignored", s).apply();
            toast("ما راح أعرضها مرة ثانية");
            render();
        });
        skip.setTextSize(14);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, dp(44), 1);
        row.addView(all, hp);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(44), 1);
        sp.setMarginStart(dp(8));
        row.addView(skip, sp);
        c.addView(row, 1); // under the title: a group can hold hundreds of names

        del.setTextSize(14);
        del.setOnClickListener(v -> {
            ArrayList<Person> pick = new ArrayList<>();
            for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) pick.add(g.people.get(i));
            if (pick.isEmpty()) return;
            StringBuilder names = new StringBuilder();
            for (Person p : pick) names.append("• ").append(p.shownName()).append('\n');
            ArrayList<Person> copies = copiesOf(pick);
            String only = ContactStore.only;
            AlertDialog.Builder q = new AlertDialog.Builder(this).setTitle("تحذف " + pick.size() + " اسم؟")
                    .setMessage("موجودة في:\n" + sources(copies) + "\nينحذف:\n" + names + "\nتنحفظ نسخة احتياطية قبل الحذف.")
                    .setPositiveButton(only.isEmpty() ? "احذف" : "من كل الحسابات", (x, w) -> removeEverywhere(copies))
                    .setNegativeButton("إلغاء", null);
            if (!only.isEmpty()) q.setNeutralButton("من " + only + " بس", (x, w) -> runChange(() -> {
                rememberGone(pick);
                for (Person p : pick) ContactStore.delete(getContentResolver(), p);
                return pick.size() + " اسم انحذف من " + only;
            }));
            q.show();
        });
        c.addView(del, 2, full(46, 8));
        count.run();
        return c;
    }

    /** Remembers what was deleted / kept, so we can spot contacts that come back. */
    private int logAndResolve(Group g, int keep, boolean merge) {
        HashSet<String> gone = new HashSet<>(prefs.getStringSet("gone", new HashSet<>()));
        HashSet<String> kept = new HashSet<>(prefs.getStringSet("kept", new HashSet<>()));
        for (int i = 0; i < g.people.size(); i++) (i == keep ? kept : gone).add(g.people.get(i).sig());
        prefs.edit().putStringSet("gone", gone).putStringSet("kept", kept).apply();
        return ContactStore.resolve(getContentResolver(), g, keep, merge);
    }

    /** Contacts that were deleted by this app but are on the phone again. */
    private ArrayList<Person> returned() {
        HashSet<String> gone = new HashSet<>(prefs.getStringSet("gone", new HashSet<>()));
        HashSet<String> kept = new HashSet<>(prefs.getStringSet("kept", new HashSet<>()));
        ArrayList<Person> out = new ArrayList<>();
        if (gone.isEmpty()) return out;
        HashMap<String, ArrayList<Person>> bySig = new HashMap<>();
        for (Person p : full) {
            String sg = p.sig();
            if (gone.contains(sg)) bySig.computeIfAbsent(sg, k -> new ArrayList<>()).add(p);
        }
        for (Map.Entry<String, ArrayList<Person>> e : bySig.entrySet()) {
            ArrayList<Person> ps = e.getValue();
            ps.sort((x, y) -> Boolean.compare(y.appOnly(), x.appOnly())); // app-only copies first
            int allowed = kept.contains(e.getKey()) ? 1 : 0;
            for (int i = 0; i < ps.size() - allowed; i++) out.add(ps.get(i));
        }
        return out;
    }

    private View returnedCard(ArrayList<Person> back) {
        LinearLayout c = card();
        c.setBackground(round(0xFFFBE9E4, 16));
        c.addView(tv("🔁 " + back.size() + " نسخة باقية من أسماء حذفتها", 17, RED, true));
        HashMap<String, Integer> src = new HashMap<>();
        int appOnly = 0;
        for (Person p : back) {
            if (p.appOnly()) appOnly++;
            for (String a : p.accounts) src.merge(a, 1, Integer::sum);
        }
        ArrayList<Map.Entry<String, Integer>> l = new ArrayList<>(src.entrySet());
        l.sort((x, y) -> y.getValue() - x.getValue());
        StringBuilder sb = new StringBuilder("موجودة في:\n");
        for (Map.Entry<String, Integer> e : l) sb.append("• ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        if (appOnly > 0)
            sb.append("\n").append(appOnly).append(" منها موجودة بس داخل تطبيق (واتساب/تيليقرام…). "
                    + "التطبيق نفسه يرجّعها لأنه يحتفظ بنسخته من الأسماء.");
        c.addView(tv(sb.toString(), 14, INK, false));
        StringBuilder names = new StringBuilder("\nأمثلة:\n");
        for (int i = 0; i < back.size() && i < 8; i++)
            names.append("• ").append(back.get(i).shownName()).append("  ").append(back.get(i).accountsText()).append('\n');
        c.addView(tv(names.toString(), 13, MUTED, false));
        c.addView(button("🗑️ راجعها واحذفها", RED, WHITE, v -> pickReturned(back)), full(46, 6));
        c.addView(button("خلّها، وامسح السجل", PALE, INK, v -> {
            prefs.edit().remove("gone").remove("kept").apply();
            render();
        }), full(46, 6));
        return c;
    }

    /** What is left of deleted names, gathered by name without its number («سحر الشرق» × 202). Nothing is ticked for you. */
    private void pickReturned(ArrayList<Person> back) {
        LinkedHashMap<String, ArrayList<Person>> m = new LinkedHashMap<>();
        for (Person p : back) {
            String k = ContactStore.noDigits(p.norm);
            m.computeIfAbsent(k.isEmpty() ? p.norm : k, x -> new ArrayList<>()).add(p);
        }
        ArrayList<ArrayList<Person>> gs = new ArrayList<>(m.values());
        gs.sort((x, y) -> y.size() - x.size());
        CharSequence[] items = new CharSequence[gs.size()];
        boolean[] on = new boolean[gs.size()];
        for (int i = 0; i < items.length; i++) {
            ArrayList<Person> g = gs.get(i);
            items[i] = g.get(0).shownName() + (g.size() > 1 ? "\n" + g.size() + " نسخة" : "");
        }
        AlertDialog d = new AlertDialog.Builder(this).setTitle("حدد اللي تبي تحذفه")
                .setMultiChoiceItems(items, on, (x, w, c) -> on[w] = c)
                .setPositiveButton("التالي", (x, w) -> {
                    ArrayList<Person> pick = new ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) pick.addAll(gs.get(i));
                    if (pick.isEmpty()) { toast("ما حددت شي"); return; }
                    confirm("تحذف " + pick.size() + " نسخة؟", "ينحذف من كل الحسابات:\n" + sources(pick)
                            + "\nتنحفظ نسخة احتياطية قبل الحذف.", () -> removeEverywhere(pick));
                })
                .setNeutralButton("حدد الكل", null)
                .setNegativeButton("إلغاء", null).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            boolean any = false;
            for (boolean x : on) if (!x) { any = true; break; }
            for (int i = 0; i < on.length; i++) { on[i] = any; d.getListView().setItemChecked(i, any); }
        });
    }

    private String sources(List<Person> ps) {
        LinkedHashMap<String, Integer> src = new LinkedHashMap<>();
        for (Person p : ps) for (String a : p.accounts) src.merge(a, 1, Integer::sum);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : src.entrySet()) sb.append("• ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        return sb.toString();
    }

    private void removeEverywhere(List<Person> pick) {
        runChange(() -> {
            rememberGone(pick);
            for (Person p : pick) ContactStore.deleteEverywhere(getContentResolver(), p);
            return pick.size() + " نسخة انحذفت";
        });
    }

    private void rememberGone(List<Person> pick) {
        HashSet<String> gone = new HashSet<>(prefs.getStringSet("gone", new HashSet<>()));
        for (Person p : pick) gone.add(p.sig());
        prefs.edit().putStringSet("gone", gone).apply();
    }

    /** Every contact with the same name and numbers as the picked ones, in any account or app. */
    private ArrayList<Person> copiesOf(List<Person> pick) {
        HashSet<String> sigs = new HashSet<>();
        for (Person p : pick) sigs.add(p.sig());
        ArrayList<Person> out = new ArrayList<>();
        for (Person p : full) if (sigs.contains(p.sig())) out.add(p);
        return out;
    }

    private interface Change { String run() throws Exception; }

    /** Runs a contacts change in the background after making sure a backup exists, then reloads. */
    private void runChange(Change change) {
        showBusy("أنظّف…");
        bg.execute(() -> {
            try {
                String bk = null;
                if (!backedUp) { bk = ContactStore.backup(this, full); backedUp = true; }
                String msg = change.run();
                ArrayList<Person> l = ContactStore.load(getContentResolver());
                final String m = msg + (bk == null ? "" : "\nالنسخة الاحتياطية: " + bk);
                ui.post(() -> {
                    full = l;
                    applyScope();
                    new AlertDialog.Builder(this).setTitle("تم ✅").setMessage(m).setPositiveButton("زين", null).show();
                });
            } catch (Exception e) {
                ui.post(() -> { render(); toast("صار خطأ: " + e.getMessage()); });
            }
        });
    }

    private void doBackup(boolean announce) {
        bg.execute(() -> {
            try {
                String path = ContactStore.backup(this, full);
                backedUp = true;
                if (announce) ui.post(() -> new AlertDialog.Builder(this).setTitle("انحفظت ✅")
                        .setMessage(path + "\n\nتقدر ترجعها من تطبيق جهات الاتصال ← استيراد ← ملف vcf")
                        .setPositiveButton("زين", null).show());
            } catch (Exception e) {
                ui.post(() -> toast("ما انحفظت: " + e.getMessage()));
            }
        });
    }

    // =================================================================== tab 3: statistics

    private void renderStats() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);

        Stats s = ContactStore.stats(all);
        ArrayList<Group> numG = ContactStore.byNumber(all, new HashSet<>());
        ArrayList<Group> nameG = ContactStore.byName(all, new HashSet<>());
        int extraByNum = 0;
        for (Group g : numG) extraByNum += g.people.size() - 1;

        String[][] tiles = {
                {String.valueOf(s.persons), "اسم في جوالك"},
                {String.valueOf(s.numbers), "رقم مختلف"},
                {String.valueOf(s.nameExtra), "اسم مكرر زيادة\n(في " + s.nameGroups + " مجموعة)"},
                {String.valueOf(s.numbersShared), "رقم مسجّل بأكثر من اسم"},
                {String.valueOf(s.innerDups), "رقم مكرر داخل نفس الاسم"},
                {String.valueOf(s.countries), "دولة في أرقامك"},
                {String.valueOf(s.noNumber), "اسم بدون رقم"},
                {String.valueOf(s.noName), "رقم بدون اسم"},
        };
        for (int i = 0; i < tiles.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            for (int k = i; k < i + 2 && k < tiles.length; k++) {
                LinearLayout t = new LinearLayout(this);
                t.setOrientation(LinearLayout.VERTICAL);
                t.setGravity(Gravity.CENTER);
                t.setBackground(round(k < 2 ? GREEN : WHITE, 16));
                t.setPadding(dp(8), dp(14), dp(8), dp(14));
                TextView big = tv(tiles[k][0], 30, k < 2 ? GOLD : GREEN, true);
                big.setGravity(Gravity.CENTER);
                TextView lab = tv(tiles[k][1], 13, k < 2 ? 0xFFF3E9D2 : MUTED, false);
                lab.setGravity(Gravity.CENTER);
                t.addView(big);
                t.addView(lab);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
                p.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(t, p);
            }
            col.addView(row);
        }

        if (s.persons > 0) {
            int clean = s.persons - extraByNum;
            double pct = 100.0 * (s.nameExtra + extraByNum) / s.persons;
            LinearLayout c = card();
            c.addView(tv("🧹 لو نظّفت المكرر بالرقم", 16, INK, true));
            c.addView(tv("بيصير عندك تقريباً " + clean + " اسم بدل " + s.persons
                    + "\nنسبة الفوضى في جوالك: " + String.format(java.util.Locale.US, "%.1f", Math.min(pct, 100)) + "%",
                    15, MUTED, false));
            col.addView(c);
        }

        Insights.Section srcS = new Insights.Section("📁 من وين جاية أسماءك؟",
                "كل حساب أو تطبيق وكم اسم فيه (الاسم الواحد ممكن يكون في أكثر من حساب)", true);
        HashMap<String, Integer> src = new HashMap<>();
        int appOnly = 0;
        for (Person p : all) {
            if (p.appOnly()) appOnly++;
            for (String a : p.accounts) src.merge(a, 1, Integer::sum);
        }
        ArrayList<Map.Entry<String, Integer>> srcL = new ArrayList<>(src.entrySet());
        srcL.sort((x, y) -> y.getValue() - x.getValue());
        for (Map.Entry<String, Integer> e : srcL) srcS.rows.add(new Insights.Row(e.getKey(), e.getValue(), null));
        if (appOnly > 0) srcS.rows.add(new Insights.Row("⚠️ أسماء موجودة بس داخل تطبيقات", appOnly, null));
        if (!srcS.rows.isEmpty()) col.addView(sectionView(srcS));

        col.addView(oneAccountCard());

        Insights.Section top = new Insights.Section("🔁 أكثر الأسماء تكراراً", "نفس الاسم محفوظ أكثر من مرة", true);
        for (int i = 0; i < nameG.size() && i < 12; i++) {
            Group g = nameG.get(i);
            top.rows.add(new Insights.Row(g.people.get(0).name, g.people.size(), null));
        }
        if (!top.rows.isEmpty()) col.addView(sectionView(top));

        Insights.Section nums = new Insights.Section("📞 أرقام مسجّلة بأكثر من اسم", "الرقم ← الأسماء اللي محفوظ فيها", false);
        HashMap<String, ArrayList<String>> owners = new HashMap<>();
        for (Person p : all)
            for (String n : p.nums) if (n.length() >= 6) owners.computeIfAbsent(n, k -> new ArrayList<>()).add(p.shownName());
        ArrayList<Map.Entry<String, ArrayList<String>>> multi = new ArrayList<>();
        for (Map.Entry<String, ArrayList<String>> e : owners.entrySet()) if (e.getValue().size() > 1) multi.add(e);
        multi.sort((x, y) -> y.getValue().size() - x.getValue().size());
        for (int i = 0; i < multi.size() && i < 15; i++) {
            Map.Entry<String, ArrayList<String>> e = multi.get(i);
            nums.rows.add(new Insights.Row("‎" + Num.pretty(e.getKey()) + "  (" + e.getValue().size() + ")", 0,
                    String.join("، ", e.getValue())));
        }
        if (!nums.rows.isEmpty()) col.addView(sectionView(nums));

        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Gather every contact into one chosen account: export the missing ones to a file to import there. */
    private View oneAccountCard() {
        LinearLayout c = card();
        c.addView(tv("📦 اجمع كل أسماءك في حساب واحد", 17, INK, true));
        c.addView(tv("اختر الحساب اللي تبي تخليه. أطلع لك ملف فيه كل الأسماء اللي ناقصته "
                + "(بدون المكرر وبدون نسخ واتساب)، تستورده فيه، وبعدها توقف مزامنة جهات الاتصال في باقي الحسابات.", 14, MUTED, false));
        for (Map.Entry<String, Integer> e : ContactStore.realAccounts(full).entrySet()) {
            String acc = e.getKey();
            int missing = ContactStore.missingFrom(full, acc).size();
            Button b = button("خلّها كلها في: " + acc + "  (فيه " + e.getValue() + "، ناقصه " + missing + ")",
                    GREEN2, WHITE, v -> exportTo(acc));
            b.setTextSize(14);
            c.addView(b, full(50, 8));
        }
        return c;
    }

    private void exportTo(String acc) {
        ArrayList<Person> people = ContactStore.missingFrom(full, acc);
        if (people.isEmpty()) { toast("كل الأسماء موجودة أصلاً في " + acc); return; }
        bg.execute(() -> {
            try {
                String path = ContactStore.exportFor(this, people, acc);
                ui.post(() -> new AlertDialog.Builder(this).setTitle("الملف جاهز ✅ (" + people.size() + " اسم)")
                        .setMessage(path + "\n\nالخطوات:\n"
                                + "1) افتح تطبيق جهات الاتصال ← الإعدادات ← استيراد/تصدير ← استيراد من ملف.\n"
                                + "2) اختر الحساب: " + acc + "، وبعدين اختر هذا الملف.\n"
                                + "3) انتظر لين يخلص، وتأكد إن الأسماء صارت في " + acc + ".\n"
                                + "4) الإعدادات ← الحسابات ← كل حساب ثاني ← مزامنة ← طفّي جهات الاتصال بس (الإيميل يبقى).\n"
                                + "5) في إعدادات جهات الاتصال خلّ " + acc + " هو مكان الحفظ الافتراضي.\n"
                                + "6) في أسمائي اضغط فوق على " + acc + " عشان تشوف أسماءه بس، ونظّف مكرراته.")
                        .setPositiveButton("زين", null).show());
            } catch (Exception ex) {
                ui.post(() -> toast("ما انحفظ الملف: " + ex.getMessage()));
            }
        });
    }

    // =================================================================== tab 5: bubble & labels

    private boolean serviceOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private void renderBubble() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);

        LinearLayout c = card();
        c.setBackground(round(GREEN, 16));
        c.addView(tv("🫧 فقاعة جمع الأرقام", 19, GOLD, true));
        c.addView(tv("افتح أي جروب في فيسبوك أو واتساب أو تيليقرام، واضغط الفقاعة: تنزّل الصفحة لحالها وتلقط كل رقم "
                + "مع اسم صاحبه. اضغطها مرة ثانية عشان توقف، وبعدها تختار البادئة والحساب والمجموعة وتحفظ.\n\n"
                + "• اسحب الفقاعة لأي مكان   • ضغطة مطوّلة = إخفاء", 14, 0xFFF3E9D2, false));
        boolean on = serviceOn();
        CollectorService svc = CollectorService.instance;
        if (!on || svc == null) {
            c.addView(tv("\nالفقاعة تحتاج إذن \"إمكانية الوصول\" مرة وحدة.", 15, GOLD, true));
            c.addView(button("فعّل الفقاعة", GOLD, INK, v -> new AlertDialog.Builder(this).setTitle("تفعيل الفقاعة")
                    .setMessage("1) بتنفتح لك إعدادات إمكانية الوصول.\n"
                            + "2) ادخل \"التطبيقات المثبتة\" (أو \"الخدمات\") ← أسمائي ← شغّله ← سماح.\n\n"
                            + "إذا طلع لك إنه \"إعداد مقيّد\": ارجع لمعلومات تطبيق أسمائي ← النقاط الثلاث ⋮ فوق ← "
                            + "\"السماح بالإعدادات المقيدة\"، وبعدها جرّب مرة ثانية.\n\n"
                            + "الفقاعة تقرأ الشاشة بس وقت ما تضغطها للجمع، وما يطلع شي من جوالك.")
                    .setPositiveButton("افتح الإعدادات", (x, y) -> {
                        reloadOnResume = true;
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    })
                    .setNeutralButton("معلومات التطبيق", (x, y) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null))))
                    .setNegativeButton("إلغاء", null).show()), full(50, 10));
        } else if (!svc.bubbleShown()) {
            c.addView(button("أظهر الفقاعة", GOLD, INK, v -> { svc.showBubble(); render(); }), full(50, 10));
        } else {
            c.addView(tv("\n✅ الفقاعة شغّالة — روح للجروب واضغطها.", 15, GOLD, true));
            c.addView(button("أخفِ الفقاعة", GREEN2, WHITE, v -> { svc.hideBubble(); render(); }), full(46, 8));
        }
        col.addView(c);

        int pending = CollectorService.found.size();
        if (pending > 0) {
            LinearLayout pc = card();
            pc.addView(tv("📋 عندك " + pending + " رقم مجموع وما انحفظ", 16, INK, true));
            pc.addView(button("راجعها واحفظها", GOLD, INK,
                    v -> startActivity(new Intent(this, ReviewActivity.class))), full(48, 8));
            col.addView(pc);
        }

        TextView gt = tv("🏷️ المجموعات (التصنيفات)", 18, INK, true);
        gt.setPadding(dp(8), dp(14), dp(8), dp(4));
        col.addView(gt);
        LinearLayout groups = new LinearLayout(this);
        groups.setOrientation(LinearLayout.VERTICAL);
        groups.addView(tv("أقرأ المجموعات…", 14, MUTED, false));
        col.addView(groups);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        bg.execute(() -> {
            ArrayList<ContactStore.Label> ls = ContactStore.labels(getContentResolver());
            ui.post(() -> {
                if (tab != 4) return;
                groups.removeAllViews();
                boolean any = false;
                for (ContactStore.Label l : ls) {
                    if (l.members.isEmpty()) continue;
                    any = true;
                    groups.addView(labelCard(l));
                }
                if (!any) groups.addView(tv("ما فيه مجموعات للحين. أول ما تحفظ أرقام من الفقاعة بتطلع هنا.", 14, MUTED, false));
            });
        });
    }

    private View labelCard(ContactStore.Label l) {
        LinearLayout c = card();
        c.addView(tv(l.title, 17, INK, true));
        c.addView(tv(l.members.size() + " اسم  •  📁 " + l.account, 14, MUTED, false));
        Button send = button("📨 أرسل لهم رسالة واتساب", GREEN, WHITE, v -> startActivity(
                new Intent(this, SendActivity.class).putExtra("label", l.id).putExtra("title", l.title)));
        c.addView(send, full(48, 8));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(8), 0, 0);
        Button delAll = button("🗑 احذفهم كلهم (" + l.members.size() + ")", RED, WHITE, v -> confirm("حذف المجموعة",
                "بينحذف " + l.members.size() + " اسم اللي في مجموعة \"" + l.title + "\" من حساب " + l.account
                        + "، والمجموعة نفسها.\n\nبتنحفظ نسخة احتياطية قبل.",
                () -> runChange(() -> ContactStore.deleteLabel(getContentResolver(), l, true) + " اسم انحذف من \"" + l.title + "\"")));
        delAll.setTextSize(14);
        Button delLabel = button("احذف التصنيف بس", PALE, INK, v -> confirm("حذف التصنيف",
                "يشيل التصنيف \"" + l.title + "\" بس، والأسماء تبقى.",
                () -> runChange(() -> { ContactStore.deleteLabel(getContentResolver(), l, false); return "انشال التصنيف، والأسماء باقية"; })));
        delLabel.setTextSize(14);
        row.addView(delAll, new LinearLayout.LayoutParams(0, dp(46), 1.3f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(46), 1);
        sp.setMarginStart(dp(8));
        row.addView(delLabel, sp);
        c.addView(row);
        return c;
    }

    // =================================================================== tab 4: ideas

    private void renderIdeas() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        LinearLayout intro = card();
        intro.setBackground(round(GREEN, 16));
        intro.addView(tv("💡 أفكار من خارج الصندوق", 18, GOLD, true));
        intro.addView(tv("وش تقول أرقامك عنك؟ دول، شبكات، عوائل، أرقام مميزة، وأشياء تحتاج تنظيف.",
                14, 0xFFF3E9D2, false));
        col.addView(intro);
        for (Insights.Section s : Insights.compute(all)) col.addView(sectionView(s));
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private View sectionView(Insights.Section s) {
        LinearLayout c = card();
        c.addView(tv(s.title, 17, INK, true));
        if (s.note != null && !s.note.isEmpty()) {
            TextView n = tv(s.note, 13, MUTED, false);
            n.setPadding(0, 0, 0, dp(6));
            c.addView(n);
        }
        int max = 1;
        for (Insights.Row r : s.rows) max = Math.max(max, r.count);
        for (Insights.Row r : s.rows) {
            if (s.bars && r.value == null) {
                LinearLayout line = new LinearLayout(this);
                line.setPadding(0, dp(5), 0, 0);
                line.addView(tv(r.label, 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
                line.addView(tv(String.valueOf(r.count), 14, GREEN, true));
                c.addView(line);
                LinearLayout bar = new LinearLayout(this);
                View fill = new View(this);
                fill.setBackground(round(GOLD, 4));
                bar.addView(fill, new LinearLayout.LayoutParams(0, dp(8), r.count));
                bar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(8), max - r.count));
                bar.setBackground(round(PALE, 4));
                c.addView(bar, new LinearLayout.LayoutParams(-1, dp(8)));
            } else {
                LinearLayout line = new LinearLayout(this);
                line.setOrientation(LinearLayout.VERTICAL);
                line.setPadding(0, dp(6), 0, dp(6));
                line.addView(tv(r.label, 14, MUTED, false));
                line.addView(tv(r.value == null ? String.valueOf(r.count) : r.value, 15, INK, true));
                c.addView(line);
            }
        }
        return c;
    }

    // =================================================================== helpers

    private void openContact(Person p) {
        try {
            reloadOnResume = true;
            startActivity(new Intent(Intent.ACTION_VIEW, ContactStore.uriOf(p)));
        } catch (Exception e) {
            reloadOnResume = false;
            toast("ما قدرت أفتحه");
        }
    }

    private void confirm(String title, String msg, Runnable yes) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setPositiveButton("نفّذ", (dlg, w) -> yes.run())
                .setNegativeButton("إلغاء", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(10), dp(10), dp(10), dp(30));
        return col;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(WHITE, 16));
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(4), dp(6), dp(4), dp(6));
        c.setLayoutParams(p);
        return c;
    }

    private LinearLayout.LayoutParams full(int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(h));
        p.setMargins(dp(4), dp(top), dp(4), dp(4));
        return p;
    }

    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private Button button(String text, int bg, int fg, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setBackground(round(bg, 12));
        b.setPadding(dp(12), 0, dp(12), 0);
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

    private int dp(float v) { return (int) (v * d); }
}
