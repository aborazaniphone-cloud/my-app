package com.aborazan.orudi;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.aborazan.orudi.Ui.*;

/** عروضي: the report of today's offers, the settings, and the log. */
public class MainActivity extends Activity {
    private LinearLayout list;
    private int tab = 0; // 0 report, 1 settings, 2 log
    private final List<Button> tabs = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF2F7F6);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 10));
        header.addView(tv(this, "🛒 عروضي", 26, WHITE, true));
        header.addView(tv(this, "أحسن عروض المقاضي في نينجا اليوم", 13, MINT, false));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(this, 10), 0, 0);
        String[] names = {"📋 التقرير", "⚙️ الإعدادات", "🧾 السجل"};
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            Button t = button(this, names[i], TEAL2, WHITE, v -> { tab = k; render(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
            lp.setMargins(dp(this, 3), 0, dp(this, 3), 0);
            bar.addView(t, lp);
            tabs.add(t);
        }
        header.addView(bar);
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        list = column(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() { super.onResume(); render(); }

    @Override
    protected void onNewIntent(Intent i) { super.onNewIntent(i); tab = 0; render(); }

    private void render() {
        for (int i = 0; i < tabs.size(); i++)
            tabs.get(i).setBackground(round(this, i == tab ? WHITE : TEAL2, 12));
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).setTextColor(i == tab ? TEAL : WHITE);
        list.removeAllViews();
        if (tab == 0) renderReport();
        else if (tab == 1) renderSettings();
        else renderLog();
    }

    // ------------------------------------------------------------------ report

    private void renderReport() {
        LinearLayout start = card(this);
        boolean on = Bot.on();
        if (!on) {
            start.addView(tv(this, "الفقاعة مطفية. شغّلها من إعدادات تسهيل الاستخدام ← التطبيقات المثبتة ← فقاعة عروضي.", 14, MUTED, false));
            start.addView(button(this, "شغّل الفقاعة", TEAL, WHITE, v -> {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
            }), full(this, 46, 8));
        } else {
            start.addView(button(this, "🛒 افتح نينجا وابدأ البحث", ORANGE, WHITE, v -> openNinja(true)), full(this, 50, 0));
            start.addView(tv(this, "أو افتح نينجا بنفسك واضغط الفقاعة 🛒. يقعد يبحث كم دقيقة، وتقدر توقفه بضغطة على الفقاعة.", 12, MUTED, false));
        }
        list.addView(start);

        String[] time = {""};
        List<Item> all = Store.load(this, time);
        if (all.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, "ما فيه تقرير للحين. شغّل البحث أول مرة.", 15, MUTED, false));
            list.addView(c);
            return;
        }
        boolean premium = Prefs.premium(this);
        List<Item> offers = new ArrayList<>();
        for (Item it : all) if (it.isOffer() && !it.out && (premium || !it.premium)) offers.add(it);

        LinearLayout sum = card(this);
        sum.addView(tv(this, "🗓 " + time[0], 15, INK, true));
        int days = Store.daysKnown(this);
        sum.addView(tv(this, "قريت " + all.size() + " منتج، منها " + offers.size() + " عليها عرض."
                + (days <= 1 ? "\nسجل الأسعار بدأ اليوم: من بكرة يصير يقارن بالأيام اللي قبل ويكشف الخصم الوهمي." : "\nعندي أسعار " + days + " يوم أقارن فيها."), 13, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button share = button(this, "📤 شارك التقرير", TEAL, WHITE, v -> share(offers));
        row.addView(share, new LinearLayout.LayoutParams(0, dp(this, 42), 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
        sp.setMargins(dp(this, 8), 0, 0, 0);
        row.addView(button(this, "🔄 ابحث من جديد", PEACH, INK, v -> openNinja(true)), sp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 10), 0, 0);
        sum.addView(row, rp);
        list.addView(sum);

        // ---- the strongest offers of the day
        int min = Prefs.minDiscount(this);
        List<Item> top = new ArrayList<>();
        for (Item it : offers) if (it.discount() >= min) top.add(it);
        top.sort(Comparator.<Item>comparingDouble(MainActivity::score).reversed());
        LinearLayout tc = card(this);
        tc.addView(tv(this, "⭐ أقوى عروض اليوم", 18, ORANGE, true));
        if (top.isEmpty()) tc.addView(tv(this, "ما فيه عروض خصمها " + min + "% أو أكثر.", 13, MUTED, false));
        for (int i = 0; i < Math.min(15, top.size()); i++) tc.addView(row(top.get(i), true));
        list.addView(tc);

        // ---- each section
        for (int s = 0; s < Prefs.SECTIONS.length; s++) {
            String k = Prefs.SECTIONS[s];
            List<Item> mine = new ArrayList<>();
            int seen = 0;
            for (Item it : all) if (k.equals(it.section)) seen++;
            for (Item it : offers) if (k.equals(it.section)) mine.add(it);
            if (seen == 0) continue;
            mine.sort(Comparator.<Item>comparingDouble(MainActivity::score).reversed());
            LinearLayout c = card(this);
            c.addView(tv(this, Prefs.SECTION_NAMES[s] + "  (" + mine.size() + " عرض من " + seen + ")", 16, TEAL, true));
            if (mine.isEmpty()) c.addView(tv(this, "ما لقيت عروض في هذا القسم.", 13, MUTED, false));
            int showN = Math.min(12, mine.size());
            for (int i = 0; i < showN; i++) c.addView(row(mine.get(i), false));
            if (mine.size() > showN) {
                final List<Item> rest = mine.subList(showN, mine.size());
                TextView more = tv(this, "＋ باقي العروض (" + rest.size() + ")", 14, TEAL2, true);
                more.setPadding(0, dp(this, 8), 0, 0);
                more.setOnClickListener(v -> {
                    int at = c.indexOfChild(v);
                    c.removeView(v);
                    for (Item it : rest) c.addView(row(it, false), at++);
                });
                c.addView(more);
            }
            list.addView(c);
        }
    }

    /** Bigger discount first; a price that really is the lowest gets a push, a fake discount a penalty. */
    private static double score(Item it) {
        double s = it.discount();
        if (it.tag.startsWith("🔥")) s += 10;
        else if (it.tag.startsWith("⚠")) s -= 15;
        return s;
    }

    private View row(Item it, boolean showSection) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(this, 8), 0, dp(this, 8));

        SpannableStringBuilder t = new SpannableStringBuilder();
        t.append(it.name);
        t.setSpan(new StyleSpan(Typeface.BOLD), 0, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.append("\n");
        int a = t.length();
        t.append(Item.money(it.price)).append(" ر.س");
        t.setSpan(new ForegroundColorSpan(RED), a, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setSpan(new StyleSpan(Typeface.BOLD), a, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setSpan(new RelativeSizeSpan(1.15f), a, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (it.old > it.price) {
            t.append("   ");
            int o = t.length();
            t.append(Item.money(it.old));
            t.setSpan(new StrikethroughSpan(), o, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setSpan(new ForegroundColorSpan(MUTED), o, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int d = (int) Math.round(it.discount());
        if (d > 0) {
            t.append("   ");
            int o = t.length();
            t.append("−").append(String.valueOf(d)).append("%");
            t.setSpan(new ForegroundColorSpan(OK), o, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setSpan(new StyleSpan(Typeface.BOLD), o, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        r.addView(tv(this, t.toString(), 14, INK, false));
        ((TextView) r.getChildAt(0)).setText(t);

        StringBuilder sub = new StringBuilder();
        if (it.hasDeal()) sub.append("🏷 اشتري ").append(it.dealCount).append(" بـ ").append(Item.money(it.dealPrice))
                .append(" (الحبة ").append(Item.money(it.best())).append(")   ");
        String pu = it.perUnit();
        if (!pu.isEmpty()) sub.append("⚖ ").append(pu).append("   ");
        if (it.premium) sub.append("👑 بريميوم   ");
        if (showSection) sub.append(Prefs.sectionName(it.section).replaceAll("^\\S+\\s", "")).append("   ");
        if (!it.tag.isEmpty()) sub.append("\n").append(it.tag);
        if (sub.length() > 0) r.addView(tv(this, sub.toString().trim(), 12, it.tag.startsWith("⚠") ? RED : MUTED, false));

        View line = new View(this);
        line.setBackgroundColor(0xFFE4ECEA);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(r);
        box.addView(line, new LinearLayout.LayoutParams(-1, dp(this, 1)));
        return box;
    }

    private void share(List<Item> offers) {
        List<Item> top = new ArrayList<>(offers);
        top.sort(Comparator.<Item>comparingDouble(MainActivity::score).reversed());
        StringBuilder b = new StringBuilder("🛒 أحسن عروض نينجا اليوم\n\n");
        String last = null;
        for (int s = 0; s < Prefs.SECTIONS.length; s++) {
            int n = 0;
            for (Item it : top) {
                if (!Prefs.SECTIONS[s].equals(it.section)) continue;
                if (n == 0) b.append("\n").append(Prefs.SECTION_NAMES[s]).append("\n");
                b.append("• ").append(it.name).append(" — ").append(Item.money(it.price)).append(" ر.س");
                if (it.old > it.price) b.append(" بدل ").append(Item.money(it.old));
                int d = (int) Math.round(it.discount());
                if (d > 0) b.append(" (−").append(d).append("%)");
                if (it.hasDeal()) b.append(" — اشتري ").append(it.dealCount).append(" بـ ").append(Item.money(it.dealPrice));
                b.append("\n");
                if (++n >= 8) break;
            }
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, b.toString().trim());
        startActivity(Intent.createChooser(i, "شارك التقرير"));
    }

    // ------------------------------------------------------------------ open Ninja

    private void openNinja(boolean autoStart) {
        if (!Bot.on()) { toast("شغّل الفقاعة أول"); tab = 0; render(); return; }
        String pkg = Prefs.pkg(this);
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(q, PackageManager.MATCH_ALL)) {
                String p = ri.activityInfo.packageName;
                CharSequence label = ri.loadLabel(getPackageManager());
                String l = label == null ? "" : label.toString();
                if (Prefs.isNinja(this, p) || l.contains("نينجا") || l.equalsIgnoreCase("ninja")) {
                    Prefs.setPkg(this, p);
                    launch = getPackageManager().getLaunchIntentForPackage(p);
                    break;
                }
            }
        }
        if (launch == null) { toast("ما لقيت تطبيق نينجا في الجوال، افتحه بنفسك واضغط الفقاعة"); return; }
        Prefs.setAutoStart(this, autoStart);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
    }

    // ------------------------------------------------------------------ settings

    private void renderSettings() {
        LinearLayout c = card(this);
        c.addView(tv(this, "🔎 وش يدور", 17, INK, true));
        c.addView(tv(this, "كل قسم له كلمات يبحث عنها في نينجا (افصل بينها بفاصلة). اللي تطفيه ما يبحث فيه.", 13, MUTED, false));
        for (int i = 0; i < Prefs.SECTIONS.length; i++) {
            final int k = i;
            CheckBox cb = new CheckBox(this);
            cb.setText(Prefs.SECTION_NAMES[i]);
            cb.setTextSize(15);
            cb.setTypeface(Typeface.DEFAULT_BOLD);
            cb.setChecked(Prefs.sectionOn(this, Prefs.SECTIONS[i]));
            cb.setOnCheckedChangeListener((v, ch) -> Prefs.setSectionOn(this, Prefs.SECTIONS[k], ch));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.setMargins(0, dp(this, 10), 0, 0);
            c.addView(cb, cp);
            EditText e = input(this, Prefs.wordsText(this, i), "كلمات البحث", false);
            e.setSingleLine(false);
            e.addTextChangedListener(new Saver(s -> Prefs.setWords(this, k, s)));
            c.addView(e);
        }
        c.addView(button(this, "رجّع الكلمات الأصلية", PALE, INK, v -> {
            for (int i = 0; i < Prefs.SECTIONS.length; i++) Prefs.setWords(this, i, Prefs.SECTION_WORDS[i]);
            render();
        }), full(this, 40, 12));
        list.addView(c);

        LinearLayout o = card(this);
        o.addView(tv(this, "⚙️ خيارات", 17, INK, true));
        o.addView(number("كم مرة ينزل في نتائج كل كلمة (أكثر = أبطأ ويشوف أكثر)", Prefs.pages(this), n -> Prefs.setPages(this, n)));
        o.addView(number("أقل خصم يدخل «أقوى العروض» (%)", Prefs.minDiscount(this), n -> Prefs.setMinDiscount(this, n)));
        CheckBox pr = new CheckBox(this);
        pr.setText("أنا مشترك بريميوم (أحسب أسعار بريميوم)");
        pr.setChecked(Prefs.premium(this));
        pr.setOnCheckedChangeListener((v, ch) -> Prefs.setPremium(this, ch));
        o.addView(pr);
        list.addView(o);
    }

    private View number(String label, int value, java.util.function.IntConsumer save) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(this, 8), 0, dp(this, 4));
        r.addView(tv(this, label, 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText e = input(this, String.valueOf(value), "", false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setGravity(Gravity.CENTER);
        e.addTextChangedListener(new Saver(s -> { try { save.accept(Integer.parseInt(s.trim())); } catch (Exception ignored) {} }));
        r.addView(e, new LinearLayout.LayoutParams(dp(this, 70), -2));
        return r;
    }

    private static final class Saver implements TextWatcher {
        private final java.util.function.Consumer<String> f;
        Saver(java.util.function.Consumer<String> f) { this.f = f; }
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void afterTextChanged(Editable s) { f.accept(s.toString()); }
    }

    // ------------------------------------------------------------------ log

    private void renderLog() {
        LinearLayout c = card(this);
        c.addView(tv(this, "🧾 السجل", 17, INK, true));
        c.addView(tv(this, "إذا ما ضبط شي، انسخ السجل وأرسله لي عشان أصلحه.", 13, MUTED, false));
        String log = Journal.read(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(this, "📋 انسخ السجل", TEAL, WHITE, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("log", log));
            toast("نسخته");
        }), new LinearLayout.LayoutParams(0, dp(this, 42), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
        lp.setMargins(dp(this, 8), 0, 0, 0);
        row.addView(button(this, "🗑 امسحه", PALE, INK, v -> { Journal.clear(this); render(); }), lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 8), 0, dp(this, 8));
        c.addView(row, rp);
        String tail = log.length() > 20000 ? "…" + log.substring(log.length() - 20000) : log;
        TextView t = tv(this, tail.isEmpty() ? "فاضي" : tail, 11, INK, false);
        t.setTextIsSelectable(true);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        c.addView(t);
        list.addView(c);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
