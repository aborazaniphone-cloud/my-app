package com.aborazan.shop;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;

import static com.aborazan.shop.Ui.*;

/** متجري: the catalog, ready posts to publish, and the setup. */
public class MainActivity extends Activity {
    private static final String[] TABS = {"إعلاناتي", "الأسماء", "الإعداد"};
    private FrameLayout body;
    private final Button[] tabs = new Button[TABS.length];
    private int tab = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!gate()) return;
        getWindow().setStatusBarColor(GREEN);
        tab = Math.max(0, Math.min(TABS.length - 1, getIntent().getIntExtra("tab", 0)));
        if (getIntent().getBooleanExtra("askContacts", false))
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 5);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(GREEN);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 8));
        header.addView(tv(this, "🛍️ متجري", 26, 0xFFF3E9D2, true));
        header.addView(tv(this, "إعلاناتك جاهزة للواتساب بضغطة", 13, 0xFFCFC5AE, false));
        updateBar = button(this, "", GOLD, INK, v -> askUpdate());
        updateBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(-1, dp(this, 42));
        up.topMargin = dp(this, 8);
        header.addView(updateBar, up);
        trialBar = button(this, "", 0xFF3E6B54, 0xFFF3E9D2, v -> startActivity(new Intent(this, LicenseActivity.class)));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(this, 40));
        tp.topMargin = dp(this, 8);
        header.addView(trialBar, tp);
        root.addView(header);
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(GREEN);
        bar.setPadding(dp(this, 8), 0, dp(this, 8), dp(this, 10));
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            Button t = button(this, TABS[i], GREEN2, 0xFFF3E9D2, v -> { tab = k; render(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 40), 1);
            p.setMargins(dp(this, 3), 0, dp(this, 3), 0);
            bar.addView(t, p);
            tabs[i] = t;
        }
        root.addView(bar);
        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        ReminderReceiver.schedule(this);
        Updater.check(this, (code, name) -> {
            if (code > Updater.myCode(this)) {
                updateBar.setText("🆕 فيه تحديث " + name + " — اضغط هنا وحدّث");
                updateBar.setVisibility(View.VISIBLE);
            }
        });
    }

    private Button updateBar;

    /** «🗑️ احذفه»: from the groups, the people, or all of them? */
    private void chooseDelete(Data.Entry e, ArrayList<String> groups, ArrayList<String> ppl) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<ArrayList<String>> picks = new ArrayList<>();
        if (!groups.isEmpty()) { labels.add("👥 الجروبات (" + groups.size() + ")"); picks.add(groups); }
        if (!ppl.isEmpty()) { labels.add("👤 الأفراد (" + ppl.size() + ")"); picks.add(ppl); }
        if (!groups.isEmpty() && !ppl.isEmpty()) {
            ArrayList<String> all = new ArrayList<>(groups);
            all.addAll(ppl);
            labels.add("🌐 الجميع (" + all.size() + ")");
            picks.add(all);
        }
        new AlertDialog.Builder(this).setTitle("🗑️ تحذف «" + e.title + "» من وين؟")
                .setItems(labels.toArray(new String[0]), (d, w) -> deleteFromGroups(e, picks.get(w)))
                .setNegativeButton("إلغاء", null).show();
    }

    /** The bubble opens each chat (group or person) that got this offer and deletes it for everyone. */
    private void deleteFromGroups(Data.Entry e, ArrayList<String> groups) {
        if (!bubbleOn()) { Toast.makeText(this, "فعّل الفقاعة أول", Toast.LENGTH_LONG).show(); return; }
        if (Publish.active(this)) { Toast.makeText(this, "وقّف النشر أول", Toast.LENGTH_LONG).show(); return; }
        if (e.desc.trim().isEmpty()) { Toast.makeText(this, "الإعلان ما فيه كلام — ما أقدر أميّز رسالته في الجروب", Toast.LENGTH_LONG).show(); return; }
        new AlertDialog.Builder(this).setTitle("🗑️ حذف «" + e.title + "»")
                .setMessage("الفقاعة بتفتح " + groups.size() + " محادثة وحدة وحدة، وتحذف العرض «حذف لدى الجميع».\n\n"
                        + "لا تلمس الشاشة لين تخلص. العرض اللي في محادثتك يبقى.")
                .setPositiveButton("احذف", (d, w) -> ShopBubble.delStart(this, e, groups))
                .setNegativeButton("إلغاء", null).show();
    }

    /** «⬆️ تحديث»: is there a newer version on the update repo? then download it and open Android's installer. */
    private void askUpdate() {
        Toast.makeText(this, "أشيك على التحديث…", Toast.LENGTH_SHORT).show();
        Updater.check(this, (code, name) -> {
            if (code == 0) { Toast.makeText(this, "ما قدرت أشيك — تأكد من النت", Toast.LENGTH_LONG).show(); return; }
            if (code <= Updater.myCode(this)) {
                Toast.makeText(this, "✅ عندك آخر نسخة (" + Updater.myName(this) + ")", Toast.LENGTH_LONG).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle("🆕 تحديث " + name)
                    .setMessage("نسختك " + Updater.myName(this) + ". أنزّل الجديدة وأفتح لك التثبيت؟\n\nإعلاناتك وإعداداتك تبقى زي ما هي.")
                    .setPositiveButton("حدّث", (d, w) -> Updater.install(this))
                    .setNegativeButton("بعدين", null).show();
        });
    }

    private Button trialBar;

    /** Welcome screen first; after the trial without activation, only the activation screen. */
    private boolean gate() {
        if (!License.accepted(this)) { startActivity(new Intent(this, WelcomeActivity.class)); finish(); return false; }
        if (!License.usable(this)) {
            startActivity(new Intent(this, LicenseActivity.class).putExtra("locked", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            finish();
            return false;
        }
        return true;
    }

    private static long lastCheck;

    /** Is this phone activated? asked quietly now and then; the trial bar follows the answer. */
    private void checkLicense() {
        if (System.currentTimeMillis() - lastCheck < 10 * 60_000L) return;
        lastCheck = System.currentTimeMillis();
        new Thread(() -> {
            Boolean ok = License.check(getApplicationContext());
            if (ok != null) runOnUiThread(() -> { if (!isFinishing()) { if (gate()) paintTrial(); } });
        }).start();
    }

    private void paintTrial() {
        if (trialBar == null) return;
        if (License.licensed(this)) {
            if (!License.renewSoon(this)) { trialBar.setVisibility(View.GONE); return; }
            trialBar.setVisibility(View.VISIBLE);
            trialBar.setText("⏳ اشتراكك ينتهي بعد " + License.yearDaysLeft(this) + " يوم  •  جدّد");
            return;
        }
        trialBar.setVisibility(View.VISIBLE);
        trialBar.setText("🎁 تجربة مجانية — باقي " + License.daysLeft(this) + " يوم  •  اشترك بـ" + License.price(this) + " ريال سنوياً");
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("tab")) tab = Math.max(0, Math.min(TABS.length - 1, i.getIntExtra("tab", 0)));
        if (i.getBooleanExtra("askContacts", false))
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 5);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!gate()) return;
        paintTrial();
        checkLicense();
        render();
        if (Publish.active(this) && Publish.auto(this) && !Publish.selecting && !Publish.sending)
            body.postDelayed(() -> { if (Publish.active(this) && Publish.auto(this)) nextRound(); },
                    Math.max(3500, Publish.waitMs(this) + 500));
    }

    private void render() {
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setBackground(round(this, i == tab ? GOLD : GREEN2, 12));
            tabs[i].setTextColor(i == tab ? INK : 0xFFF3E9D2);
        }
        body.removeAllViews();
        if (tab == 0) renderAds(); else if (tab == 1) renderNames(); else renderSetup();
    }

    /** Draws the page again (after a change made off the UI thread). */
    void refresh() { render(); }

    private void renderNames() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        NamesTab.render(this, col);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    // =================================================================== إعلاناتي: one list, found fast

    private static String query = "", section = "";
    private LinearLayout grid;
    private TextView gridNote;
    private ArrayList<Data.Entry> all = new ArrayList<>();
    private static final java.util.concurrent.ExecutorService COVERS = java.util.concurrent.Executors.newFixedThreadPool(2);

    private int sortHow() { return Data.prefs(this).getInt("adsSort", Ads.SORT_NEW); }

    private void renderAds() {
        all = Data.load(this, Data.POSTS);
        if (Ads.ARCHIVE.equals(section) ? Ads.count(all, Ads.ARCHIVE) == 0 : !section.isEmpty() && !Ads.sections(all).contains(section))
            section = "";
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true); // the search box doesn't take the focus (and the keyboard) by itself

        // search and order
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(this, 10), dp(this, 10), dp(this, 10), 0);
        LinearLayout sr = new LinearLayout(this);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        EditText q = input(this, query, "🔍 ابحث: اسم، كلمة، سعر…", false);
        q.setBackground(round(this, WHITE, 24));
        q.setPadding(dp(this, 16), 0, dp(this, 16), 0);
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        sr.addView(q, new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        Button clear = button(this, "✕", PALE, INK, v -> { q.setText(""); hideKeyboard(q); });
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(this, 46), dp(this, 46));
        cl.setMarginStart(dp(this, 6));
        sr.addView(clear, cl);
        Button sort = button(this, "⇅ " + Ads.SORTS[sortHow()], PALE, INK, v -> chooseSort());
        sort.setTextSize(13);
        LinearLayout.LayoutParams so = new LinearLayout.LayoutParams(-2, dp(this, 46));
        so.setMarginStart(dp(this, 6));
        sr.addView(sort, so);
        top.addView(sr);
        q.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                query = s.toString();
                clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                fillGrid();
            }
        });
        q.setOnEditorActionListener((v, id, ev) -> { hideKeyboard(q); return true; });

        // sections
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, dp(this, 8), 0, dp(this, 2));
        chip(chips, "الكل · " + Ads.count(all, ""), "");
        for (String s : Ads.sections(all)) chip(chips, s + " · " + Ads.count(all, s), s);
        int arc = Ads.count(all, Ads.ARCHIVE);
        if (arc > 0) chip(chips, "📦 الأرشيف · " + arc, Ads.ARCHIVE);
        hs.addView(chips);
        top.addView(hs);
        page.addView(top);

        // the grid
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        if (Publish.active(this)) col.addView(publishingCard());
        gridNote = tv(this, "", 15, MUTED, false);
        gridNote.setGravity(Gravity.CENTER);
        gridNote.setPadding(dp(this, 16), dp(this, 30), dp(this, 16), dp(this, 30));
        col.addView(gridNote);
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        col.addView(grid);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        // a new ad: in the section on screen
        LinearLayout bot = new LinearLayout(this);
        bot.setPadding(dp(this, 10), dp(this, 6), dp(this, 10), dp(this, 10));
        Button add = button(this, "➕ إعلان جديد", GOLD, INK, v -> startActivity(new Intent(this, EditActivity.class)
                .putExtra("section", Ads.ARCHIVE.equals(section) ? "" : section)));
        add.setTextSize(16);
        bot.addView(add, new LinearLayout.LayoutParams(-1, dp(this, 50)));
        page.addView(bot);

        body.addView(page, new FrameLayout.LayoutParams(-1, -1));
        page.requestFocus();
        fillGrid();
    }

    private void chip(LinearLayout row, String label, String key) {
        boolean on = key.equals(section);
        Button b = button(this, label, on ? GOLD : WHITE, INK, v -> { section = key; render(); });
        b.setTextSize(13);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
        p.setMarginEnd(dp(this, 6));
        row.addView(b, p);
    }

    private void chooseSort() {
        new AlertDialog.Builder(this).setTitle("⇅ الترتيب")
                .setSingleChoiceItems(Ads.SORTS, sortHow(), (d, w) -> {
                    Data.prefs(this).edit().putInt("adsSort", w).apply();
                    d.dismiss();
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void hideKeyboard(View v) {
        android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
        v.clearFocus();
    }

    /** Two ads a row, each a square picture with its name under it. */
    private void fillGrid() {
        if (grid == null) return;
        grid.removeAllViews();
        ArrayList<Data.Entry> shown = Ads.view(all, query, section, sortHow());
        boolean arc = Ads.ARCHIVE.equals(section);
        if (shown.isEmpty()) {
            gridNote.setVisibility(View.VISIBLE);
            gridNote.setText(all.isEmpty()
                    ? "اكتب إعلانك مرة وحدة بصوره وكلامه وسعره.\n\n📣 «انشر» يرسله لجروباتك وعملائك.\n📤 «أرسل» يرسله لمحادثة وحدة.\n\nوداخل الواتساب تضغط فقاعة متجري 🛍️ وتختاره."
                    : !query.trim().isEmpty() ? "ما لقيت إعلان فيه «" + query.trim() + "»"
                            + (arc ? " في الأرشيف" : section.isEmpty() ? "" : " في قسم «" + section + "»")
                    : arc ? "الأرشيف فاضي." : "ما فيه إعلانات في هذا القسم.");
            return;
        }
        gridNote.setVisibility(View.GONE);
        int w = getResources().getDisplayMetrics().widthPixels;
        int cw = (w - dp(this, 20) - dp(this, 10)) / 2;
        LinearLayout row = null;
        for (int i = 0; i < shown.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.bottomMargin = dp(this, 10);
                grid.addView(row, rp);
            }
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cw, -2);
            if (i % 2 == 1) cp.setMarginStart(dp(this, 10));
            row.addView(adCard(shown.get(i), cw), cp);
        }
        TextView tip = tv(this, arc ? "الإعلان المؤرشف ما يطلع في القائمة ولا في الفقاعة. افتحه ورجّعه متى ما بغيت."
                : "اضغط مطوّل على أي إعلان عشان تثبّته فوق ⭐", 12, MUTED, false);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(this, 4), 0, dp(this, 10));
        grid.addView(tip);
    }

    private View adCard(Data.Entry e, int cw) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(this, WHITE, 16));
        c.setClipToOutline(true);
        c.setElevation(dp(this, 1));
        FrameLayout pic = new FrameLayout(this);
        int px = Math.min(cw, 560);
        String key = Data.coverKey(e, px);
        if (key == null) { // words only: the words are its picture
            pic.setBackgroundColor(0xFFEFE6D2);
            TextView t = tv(this, e.desc.trim().isEmpty() ? e.title : e.desc.trim(), 13, INK, false);
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(6);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            t.setPadding(dp(this, 12), dp(this, 12), dp(this, 12), dp(this, 12));
            pic.addView(t, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(PALE);
            Bitmap b = Data.coverCached(key);
            if (b != null) iv.setImageBitmap(b);
            else {
                iv.setTag(key);
                android.content.Context app = getApplicationContext();
                COVERS.execute(() -> {
                    Bitmap bm = Data.cover(app, e, px);
                    if (bm != null) runOnUiThread(() -> { if (key.equals(iv.getTag())) iv.setImageBitmap(bm); });
                });
            }
            pic.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            if (e.images.isEmpty()) {
                TextView pl = tv(this, "▶", 22, WHITE, true);
                pl.setGravity(Gravity.CENTER);
                pl.setBackground(round(this, 0x99000000, 24));
                FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(this, 48), dp(this, 48), Gravity.CENTER);
                pic.addView(pl, pp);
            }
        }
        if (e.pinned) {
            TextView st = tv(this, "⭐", 15, INK, false);
            st.setGravity(Gravity.CENTER);
            st.setBackground(round(this, 0xE6FFFFFF, 16));
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(this, 32), dp(this, 32), Gravity.TOP | Gravity.START);
            sp.setMargins(dp(this, 6), dp(this, 6), dp(this, 6), 0);
            pic.addView(st, sp);
        }
        if (!e.price.trim().isEmpty()) {
            TextView pr = tv(this, e.price.trim(), 13, INK, true);
            pr.setMaxLines(1);
            pr.setEllipsize(android.text.TextUtils.TruncateAt.END);
            pr.setBackground(round(this, GOLD, 12));
            pr.setPadding(dp(this, 10), dp(this, 3), dp(this, 10), dp(this, 3));
            FrameLayout.LayoutParams ppr = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            ppr.setMargins(dp(this, 6), 0, dp(this, 6), dp(this, 6));
            pr.setMaxWidth(cw - dp(this, 12));
            pic.addView(pr, ppr);
        }
        c.addView(pic, new LinearLayout.LayoutParams(-1, cw));
        TextView title = tv(this, e.title, 14, INK, true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(this, 10), dp(this, 8), dp(this, 10), 0);
        c.addView(title);
        boolean now = e.id.equals(Publish.postId(this)) && Publish.active(this);
        String sub = (e.section.trim().isEmpty() || !section.isEmpty() ? "" : e.section.trim() + " · ")
                + (now ? "📣 تنشر الحين" : e.published > 0 ? "📣 نشرته " + e.published : "ما نشرته");
        TextView st = tv(this, sub, 12, now ? OK : MUTED, now);
        st.setMaxLines(1);
        st.setEllipsize(android.text.TextUtils.TruncateAt.END);
        st.setPadding(dp(this, 10), dp(this, 1), dp(this, 10), dp(this, 10));
        c.addView(st);
        c.setOnClickListener(v -> showAd(e));
        c.setOnLongClickListener(v -> { togglePin(e); return true; });
        return c;
    }

    /** Changes to an ad start from the saved one: the bubble may have marked groups since this screen was drawn. */
    private Data.Entry fresh(Data.Entry e) { return Data.find(this, Data.POSTS, e.id); }

    private void togglePin(Data.Entry e0) {
        Data.Entry e = fresh(e0);
        if (e == null) { render(); return; }
        e.pinned = !e.pinned;
        Data.put(this, Data.POSTS, e);
        Toast.makeText(this, e.pinned ? "⭐ ثبّته فوق" : "شلت التثبيت", Toast.LENGTH_SHORT).show();
        render();
    }

    private void setArchived(Data.Entry e0, boolean arc) {
        Data.Entry e = fresh(e0);
        if (e == null) { render(); return; }
        e.archived = arc;
        if (arc) e.pinned = false;
        Data.put(this, Data.POSTS, e);
        if (arc && e.id.equals(Publish.postId(this))) Publish.stop(this);
        Toast.makeText(this, arc ? "📦 انتقل للأرشيف" : "↩️ رجع لإعلاناتك", Toast.LENGTH_SHORT).show();
        render();
    }

    private View.OnClickListener closing(AlertDialog[] d, Runnable r) {
        return v -> { if (d[0] != null) d[0].dismiss(); r.run(); };
    }

    /** One ad: its pictures and words, and everything you can do with it. */
    private void showAd(Data.Entry e0) {
        Data.Entry e = fresh(e0);
        if (e == null) { render(); return; }
        AlertDialog[] dlg = new AlertDialog[1];
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        c.setPadding(dp(this, 18), dp(this, 16), dp(this, 18), dp(this, 4));
        if (!e.images.isEmpty() || !e.videos.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, 0, 0, dp(this, 10));
            int s = dp(this, 84);
            int shown = 0;
            for (int i = 0; i < e.videos.size() && shown < 8; i++, shown++) {
                FrameLayout f = new FrameLayout(this);
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = Data.videoThumb(this, e.videos.get(i), s);
                if (bm != null) iv.setImageBitmap(bm);
                iv.setClipToOutline(true);
                iv.setBackground(round(this, GREEN2, 10));
                f.addView(iv, new FrameLayout.LayoutParams(s, s));
                TextView pl = tv(this, "🎬", 22, WHITE, false);
                pl.setGravity(Gravity.CENTER);
                f.addView(pl, new FrameLayout.LayoutParams(s, s));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(s, s);
                p.setMarginEnd(dp(this, 6));
                row.addView(f, p);
            }
            for (int i = 0; i < e.images.size() && shown < 8; i++, shown++) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = Data.thumb(this, e.images.get(i), s);
                if (bm != null) iv.setImageBitmap(bm);
                iv.setClipToOutline(true);
                iv.setBackground(round(this, PALE, 10));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(s, s);
                p.setMarginEnd(dp(this, 6));
                row.addView(iv, p);
            }
            hs.addView(row);
            c.addView(hs);
        }
        c.addView(tv(this, (e.pinned ? "⭐ " : "") + e.title, 19, INK, true));
        String meta = (e.section.trim().isEmpty() ? "" : "📂 " + e.section.trim())
                + (!e.section.trim().isEmpty() && !e.price.trim().isEmpty() ? "   " : "")
                + (e.price.trim().isEmpty() ? "" : "💰 " + e.price.trim())
                + (e.archived ? "   📦 في الأرشيف" : "");
        if (!meta.isEmpty()) c.addView(tv(this, meta, 14, 0xFF8A7A50, true));
        if (!e.desc.isEmpty()) {
            TextView d = tv(this, e.desc, 14, MUTED, false);
            d.setMaxLines(8);
            d.setEllipsize(android.text.TextUtils.TruncateAt.END);
            d.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            d.setPadding(0, dp(this, 6), 0, 0);
            c.addView(d);
        }
        if (e.published > 0) {
            int allG = Data.groups(this).size(), allP = Data.people(this).size(), dg = 0, dpp = 0;
            for (String k : e.doneGroups) if (k.startsWith("p:")) dpp++; else dg++;
            TextView pub = tv(this, "📣 نشرته " + e.published + " مرة"
                    + (allG > 0 ? "  •  " + dg + " من " + allG + " جروب" : "")
                    + (allP > 0 ? "  •  " + dpp + " من " + allP + " شخص" : ""), 13, 0xFF8A7A50, false);
            pub.setPadding(0, dp(this, 6), 0, 0);
            c.addView(pub);
        }

        LinearLayout r1 = new LinearLayout(this);
        r1.setPadding(0, dp(this, 12), 0, 0);
        r1.addView(button(this, "📣 انشر", OK, WHITE, closing(dlg, () -> publish(e))), new LinearLayout.LayoutParams(0, dp(this, 48), 1.3f));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
        p1.setMarginStart(dp(this, 6));
        r1.addView(button(this, "📤 أرسل لمحادثة", PALE, INK, closing(dlg, () -> send(Collections.singletonList(e)))), p1);
        c.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setPadding(0, dp(this, 6), 0, 0);
        r2.addView(button(this, "✏️ تعديل", PALE, INK, closing(dlg, () ->
                startActivity(new Intent(this, EditActivity.class).putExtra("id", e.id)))), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        if (!e.archived) {
            LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
            p2.setMarginStart(dp(this, 6));
            r2.addView(button(this, e.pinned ? "شيل التثبيت" : "⭐ ثبّته فوق", PALE, INK, closing(dlg, () -> togglePin(e))), p2);
        }
        c.addView(r2);

        ArrayList<String> got = ShopBubble.deletable(this, e), ppl = ShopBubble.deletablePeople(this, e);
        if (!got.isEmpty() || !ppl.isEmpty()) {
            long left = e.lastPublished + ShopBubble.DELETE_WINDOW - System.currentTimeMillis();
            if (left > 0) {
                long hrs = Math.max(1, left / 3_600_000L);
                String what = (got.isEmpty() ? "" : got.size() + " جروب") + (!got.isEmpty() && !ppl.isEmpty() ? " + " : "")
                        + (ppl.isEmpty() ? "" : ppl.size() + " شخص");
                c.addView(button(this, "🗑️ احذفه من الواتساب (" + what + ") — باقي " + hrs + " ساعة", 0xFFF6DADA, 0xFF8A2020,
                        closing(dlg, () -> chooseDelete(e, got, ppl))), full(this, 44, 6));
            }
        }
        if (!e.doneGroups.isEmpty()) {
            c.addView(button(this, "🔄 ابدأ من جديد (رجّع كل الجروبات)", PALE, INK, closing(dlg, () -> {
                Data.Entry f = fresh(e);
                if (f != null) { f.doneGroups.clear(); Data.put(this, Data.POSTS, f); }
                render();
            })), full(this, 42, 6));
        }
        c.addView(button(this, e.archived ? "↩️ رجّعه لإعلاناتي" : "📦 أرشفه (خلص أو انباع)", PALE, INK,
                closing(dlg, () -> setArchived(e, !e.archived))), full(this, 42, 6));

        ScrollView sv = new ScrollView(this);
        sv.addView(c);
        dlg[0] = new AlertDialog.Builder(this).setView(sv).setNegativeButton("إغلاق", null).show();
    }

    /** Pick a group whose members this app saved, give it a shorter name: its contacts, its people list and later saves take it. */
    private void renameGroup() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 6);
            return;
        }
        ArrayList<String> gs = new ArrayList<>();
        for (String k : Data.prefs(this).getAll().keySet()) if (k.startsWith("cn:")) gs.add(k.substring(3));
        if (gs.isEmpty()) { Toast.makeText(this, "ما حفظت أرقام أي جروب للحين", Toast.LENGTH_LONG).show(); return; }
        Collections.sort(gs);
        new AlertDialog.Builder(this).setTitle("✏️ أي جروب؟")
                .setItems(gs.toArray(new String[0]), (d, w) -> renameGroup(gs.get(w)))
                .setNegativeButton("إلغاء", null).show();
    }

    void renameGroup(String old) {
        EditText f = new EditText(this);
        f.setText(old.replace("\u0640", "").replaceAll("[\\p{So}\\p{Sk}]", "").replaceAll("\\s+", " ").trim());
        f.setSingleLine(true);
        f.setSelectAllOnFocus(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        box.addView(tv(this, "الاسم الحالي: «" + old + "»\nاكتب الاسم الجديد:", 14, INK, false));
        box.addView(f);
        new AlertDialog.Builder(this).setTitle("✏️ اسم جديد").setView(box)
                .setPositiveButton("التالي", (d, w) -> {
                    String neu = f.getText().toString().replaceAll("[\\r\\n#]", " ").replaceAll("\\s+", " ").trim();
                    if (neu.isEmpty() || neu.equals(old)) return;
                    new Thread(() -> {
                        ArrayList<long[]> ids = new ArrayList<>();
                        ArrayList<String> to = new ArrayList<>();
                        try (android.database.Cursor cu = getContentResolver().query(android.provider.ContactsContract.Data.CONTENT_URI,
                                new String[]{android.provider.ContactsContract.Data._ID, android.provider.ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME},
                                android.provider.ContactsContract.Data.MIMETYPE + "=?",
                                new String[]{android.provider.ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE}, null)) {
                            while (cu != null && cu.moveToNext()) {
                                String nm = cu.getString(1);
                                if (nm == null || !nm.startsWith(old + " ")) continue;
                                ids.add(new long[]{cu.getLong(0)});
                                to.add(neu + nm.substring(old.length()));
                            }
                        } catch (Exception ignored) {}
                        runOnUiThread(() -> {
                            if (isFinishing()) return;
                            String ex = to.isEmpty() ? "" : "\n\nمثال: «" + to.get(0) + "»";
                            new AlertDialog.Builder(this).setTitle("✏️ " + ids.size() + " جهة اتصال")
                                    .setMessage("يصير اسمهم يبدأ بـ«" + neu + "» بدل «" + old + "»، والأرقام نفسها ما تتغيّر. والحفظ الجاي من هالجروب يكون بالاسم الجديد." + ex)
                                    .setPositiveButton("غيّرها", (d2, w2) -> new Thread(() -> {
                                        ArrayList<android.content.ContentProviderOperation> ops = new ArrayList<>();
                                        for (int i = 0; i < ids.size(); i++)
                                            ops.add(android.content.ContentProviderOperation.newUpdate(android.provider.ContactsContract.Data.CONTENT_URI)
                                                    .withSelection(android.provider.ContactsContract.Data._ID + "=?", new String[]{String.valueOf(ids.get(i)[0])})
                                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, to.get(i))
                                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, null)
                                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, null)
                                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, null).build());
                                        String err = null;
                                        try {
                                            for (int i = 0; i < ops.size(); i += 300)
                                                getContentResolver().applyBatch(android.provider.ContactsContract.AUTHORITY, new ArrayList<>(ops.subList(i, Math.min(ops.size(), i + 300))));
                                        } catch (Exception e) { err = e.getMessage(); }
                                        if (err == null) {
                                            android.content.SharedPreferences p = Data.prefs(this);
                                            int count = p.getInt("cn:" + old, 0);
                                            android.content.SharedPreferences.Editor ed = p.edit().remove("cn:" + old)
                                                    .putInt("cn:" + neu, Math.max(count, p.getInt("cn:" + neu, 0)));
                                            String idList = (p.getString("cnIds:" + neu, "") + "," + p.getString("cnIds:" + old, "")).replaceAll("^,+|,+$", "");
                                            ed.remove("cnIds:" + old).putString("cnIds:" + neu, idList);
                                            for (String k : p.getAll().keySet())   // the WhatsApp group that saved under «old» now saves under «neu»
                                                if (k.startsWith("cnAlias:") && old.equals(p.getString(k, ""))) ed.putString(k, neu);
                                            if (!p.contains("cnAlias:" + old)) ed.putString("cnAlias:" + old, neu);
                                            if (p.getBoolean("cnAll:" + old, false)) ed.remove("cnAll:" + old).putBoolean("cnAll:" + neu, true);
                                            ed.apply();
                                            Data.renamePeopleGroup(this, old, neu);
                                        }
                                        String fe = err;
                                        Journal.w(this, fe == null ? "✏️ «" + old + "» صار «" + neu + "» في " + ids.size() + " جهة اتصال" : "❌ تغيير الاسم: " + fe);
                                        runOnUiThread(() -> {
                                            Toast.makeText(this, fe == null ? "✅ تغيّر " + ids.size() + " — سوّ Refresh في واتساب" : "⛔ " + fe, Toast.LENGTH_LONG).show();
                                            render();
                                        });
                                    }).start())
                                    .setNegativeButton("لا", null).show();
                        });
                    }).start();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    /** Contacts this app saved as «<group> <n> <name>» where 3+ of one group share the name: found, shown, fixed only on «صلّحها». */
    private void fixNames() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 5);
            return;
        }
        Toast.makeText(this, "⏳ أدوّر…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            java.util.HashSet<String> mine = new java.util.HashSet<>();
            for (String k : Data.prefs(this).getAll().keySet()) if (k.startsWith("cn:")) mine.add(k.substring(3));
            java.util.regex.Pattern P = java.util.regex.Pattern.compile("^(.+?) ([0-9]{1,5}) (.+)$");
            java.util.HashMap<String, ArrayList<Long>> by = new java.util.HashMap<>();
            java.util.HashMap<Long, String[]> names = new java.util.HashMap<>();
            try (android.database.Cursor cu = getContentResolver().query(android.provider.ContactsContract.Data.CONTENT_URI,
                    new String[]{android.provider.ContactsContract.Data._ID, android.provider.ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME},
                    android.provider.ContactsContract.Data.MIMETYPE + "=?",
                    new String[]{android.provider.ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE}, null)) {
                while (cu != null && cu.moveToNext()) {
                    String nm = cu.getString(1);
                    if (nm == null) continue;
                    java.util.regex.Matcher m = P.matcher(nm.trim());
                    if (!m.matches() || !mine.contains(m.group(1)) || Num.isCountry(m.group(3))
                            || Num.isCountry(m.group(3).replaceAll("^.* ", ""))) continue; // a country is meant to repeat
                    by.computeIfAbsent(m.group(1) + "\u0000" + m.group(3), k -> new ArrayList<>()).add(cu.getLong(0));
                    names.put(cu.getLong(0), new String[]{nm.trim(), m.group(1) + " " + m.group(2)});
                }
            } catch (Exception ignored) {}
            ArrayList<Long> ids = new ArrayList<>();
            for (ArrayList<Long> l : by.values()) if (l.size() >= 3) ids.addAll(l);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (ids.isEmpty()) { Toast.makeText(this, "✅ ما فيه أسماء مكررة", Toast.LENGTH_LONG).show(); return; }
                String[] ex = names.get(ids.get(0));
                new AlertDialog.Builder(this).setTitle("🧹 " + ids.size() + " جهة اتصال باسم مكرر")
                        .setMessage("انحفظوا بنفس الاسم بالغلط. بشيل الاسم المكرر من آخرهم، مثلاً:\n«" + ex[0] + "»\n← «" + ex[1] + "»\n\nالرقم نفسه ما يتغيّر.")
                        .setPositiveButton("صلّحها", (d, w) -> new Thread(() -> {
                            ArrayList<android.content.ContentProviderOperation> ops = new ArrayList<>();
                            for (Long id : ids) ops.add(android.content.ContentProviderOperation.newUpdate(android.provider.ContactsContract.Data.CONTENT_URI)
                                    .withSelection(android.provider.ContactsContract.Data._ID + "=?", new String[]{String.valueOf(id)})
                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, names.get(id)[1])
                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, null)
                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, null)
                                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, null).build());
                            String err = null;
                            try {
                                for (int i = 0; i < ops.size(); i += 300)
                                    getContentResolver().applyBatch(android.provider.ContactsContract.AUTHORITY, new ArrayList<>(ops.subList(i, Math.min(ops.size(), i + 300))));
                            } catch (Exception e) { err = e.getMessage(); }
                            String fe = err;
                            Journal.w(this, fe == null ? "🧹 صلّحت " + ids.size() + " جهة اتصال باسم مكرر" : "❌ تصليح الأسماء: " + fe);
                            runOnUiThread(() -> Toast.makeText(this, fe == null ? "✅ صلّحت " + ids.size() + " — سوّ Refresh في واتساب" : "⛔ " + fe, Toast.LENGTH_LONG).show());
                        }).start())
                        .setNegativeButton("لا", null).show();
            });
        }).start();
    }

    /** The ad being published now: what's left, the next ones, and the buttons. */
    private View publishingCard() {
        Data.Entry cur = Publish.post(this);
        ArrayList<String> rest = Publish.remaining(this, cur);
        LinearLayout b = card(this);
        b.setBackground(round(this, 0xFFDDF1E4, 16));
        b.addView(tv(this, "📣 تنشر الحين: " + cur.title
                + (Publish.people(this) ? "  ←  👤 " + Publish.chosenLabel(this) : ""), 16, INK, true));
        b.addView(tv(this, "باقي " + rest.size() + (Publish.people(this) ? " شخص" : " جروب") + "  •  الجاي: " + String.join("، ",
                names(rest.subList(0, Math.min(Publish.mode(this), rest.size())))), 14, MUTED, false));
        LinearLayout br = new LinearLayout(this);
        br.setPadding(0, dp(this, 8), 0, 0);
        br.addView(button(this, "▶️ التالي", OK, WHITE, v -> nextRound()), new LinearLayout.LayoutParams(0, dp(this, 46), 1.5f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        sp.setMarginStart(dp(this, 6));
        br.addView(button(this, "⏹ وقّف", PALE, INK, v -> { Publish.stop(this); render(); }), sp);
        b.addView(br);
        return b;
    }

    private void send(java.util.List<Data.Entry> list) {
        try { startActivity(Data.share(this, list, null)); }
        catch (Exception ex) { Toast.makeText(this, "ما لقيت الواتساب", Toast.LENGTH_LONG).show(); }
    }

    /** Publish to groups: one group at a time, or 5 at a time (WhatsApp's limit). The bubble ticks the groups. */
    /** Groups or people? (asks only when both lists exist) */
    private void publish(Data.Entry e) {
        boolean g = !Data.groups(this).isEmpty(), pp = !Data.people(this).isEmpty();
        if (g && pp) {
            new AlertDialog.Builder(this).setTitle("📣 تنشر لمين؟")
                    .setItems(new String[]{"👥 الجروبات (" + Data.groups(this).size() + ")",
                            "👤 الأفراد (" + Data.people(this).size() + ")"}, (x, w) -> {
                        if (w == 1) pickPeopleGroups(e); else publishTo(e, false);
                    })
                    .show();
        } else if (pp) pickPeopleGroups(e);
        else publishTo(e, false);
    }

    /** Which people groups get this offer: one, several, or everyone. */
    private void pickPeopleGroups(Data.Entry e) {
        java.util.LinkedHashMap<String, Integer> groups = Data.peopleGroups(this);
        if (groups.isEmpty()) { Publish.choose(this, null); publishTo(e, true); return; }
        String[] keys = groups.keySet().toArray(new String[0]);
        String[] labels = new String[keys.length];
        for (int i = 0; i < keys.length; i++) labels[i] = keys[i] + "  (" + groups.get(keys[i]) + ")";
        java.util.Set<String> pre = suggested(e, keys);
        boolean[] on = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) on[i] = pre.contains(keys[i]);
        ArrayList<Data.Person> all = Data.persons(this);
        new AlertDialog.Builder(this)
                .setTitle(groupsTitle(all, keys, on))
                .setMultiChoiceItems(labels, on, (d, i, c) -> {
                    on[i] = c;
                    ((AlertDialog) d).setTitle(groupsTitle(all, keys, on));
                })
                .setPositiveButton("التالي ←", (x, y) -> {
                    ArrayList<String> sel = new ArrayList<>();
                    for (int i = 0; i < keys.length; i++) if (on[i]) sel.add(keys[i]);
                    if (sel.isEmpty()) { Toast.makeText(this, "اختر مجموعة، أو اضغط \"الكل\"", Toast.LENGTH_SHORT).show(); return; }
                    goPeople(e, sel);
                })
                .setNeutralButton("👤 الكل (" + all.size() + ")", (x, y) -> goPeople(e, new ArrayList<>()))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void goPeople(Data.Entry e, ArrayList<String> sel) {
        Data.prefs(this).edit().putString("pg_" + e.id, sel.isEmpty() ? "*" : String.join("\n", sel)).apply();
        Publish.choose(this, sel);
        publishTo(e, true);
    }

    /** "👤 يوصل لـ 23 شخص" — someone in two chosen groups counts once. */
    private String groupsTitle(ArrayList<Data.Person> all, String[] keys, boolean[] on) {
        java.util.HashSet<String> sel = new java.util.HashSet<>();
        for (int i = 0; i < keys.length; i++) if (on[i]) sel.add(keys[i]);
        if (sel.isEmpty()) return "👤 لمين ترسل العرض؟";
        int n = 0;
        for (Data.Person p : all) if (!Collections.disjoint(sel, p.tags)) n++;
        return "👤 يوصل لـ " + n + " شخص";
    }

    /** Last choice for this offer; otherwise the groups whose name shows up in the offer (e.g. كلمنتان). */
    private java.util.Set<String> suggested(Data.Entry e, String[] keys) {
        java.util.HashSet<String> out = new java.util.HashSet<>();
        String saved = Data.prefs(this).getString("pg_" + e.id, "");
        if ("*".equals(saved)) return out;
        if (!saved.isEmpty()) {
            for (String s : saved.split("\n")) for (String k : keys) if (k.equals(s)) out.add(k);
            if (!out.isEmpty()) return out;
        }
        String text = " " + ShopBubble.norm(e.title + " " + e.desc) + " ";
        java.util.List<String> skip = java.util.Arrays.asList("محبين", "محبي", "تجار", "زباين", "زبائن", "عملاء", "عود", "العود", "دهن", "جمله", "الجمله");
        for (String k : keys) {
            for (String w : ShopBubble.norm(k).split(" ")) {
                if (w.length() < 3 || skip.contains(w)) continue;
                String bare = w.startsWith("ال") && w.length() > 4 ? w.substring(2) : w;
                if (text.contains(w) || text.contains(" " + bare) || text.contains("ال" + bare)) { out.add(k); break; }
            }
        }
        return out;
    }

    private void publishTo(Data.Entry e, boolean people) {
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        java.util.Set<String> only = Publish.chosen(this);
        if (people) for (Data.Person p : Data.persons(this)) {
            if (!only.isEmpty() && Collections.disjoint(only, p.tags)) continue;
            keys.add("p:" + p.num);
            labels.add(p.name.isEmpty() ? "+" + p.num : p.name + "  (+" + p.num + ")");
        }
        else for (String gname : Data.groups(this)) { keys.add(gname); labels.add(gname); }
        if (keys.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("📣 انشر")
                    .setMessage("اكتب أسماء جروباتك أو أرقام الأفراد في الإعداد، والفقاعة ترسل لهم.\n\nأو افتح الواتساب الحين واختار بنفسك.")
                    .setPositiveButton("افتح الواتساب", (x, y) -> send(java.util.Collections.singletonList(e)))
                    .setNeutralButton("روح للإعداد", (x, y) -> { tab = 2; render(); })
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        String[] names = labels.toArray(new String[0]);
        boolean[] done = new boolean[names.length];
        int left = 0;
        for (int i = 0; i < names.length; i++) { done[i] = e.doneGroups.contains(keys.get(i)); if (!done[i]) left++; }
        final int leftF = left;
        String unit = people ? " شخص" + (only.isEmpty() ? "" : " — " + Publish.chosenLabel(this)) : " جروب";
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(left == 0 ? "✅ وصل للكل — اضغط \"ابدأ من جديد\" على العرض عشان تنشره مرة ثانية"
                        : "📣 باقي " + left + " من " + names.length + unit + " (المعلّم = انرسل له)")
                .setMultiChoiceItems(names, done, (dlg, i, on) -> {
                    if (on) e.doneGroups.add(keys.get(i)); else e.doneGroups.remove(keys.get(i));
                    Data.put(this, Data.POSTS, e);
                })
                .setPositiveButton("🤖 تلقائي", (x, y) -> { if (leftF > 0) confirmAuto(e, leftF, people); });
        if (people) b.setNegativeButton("واحد واحد", (x, y) -> { if (leftF > 0) begin(e, 1, false, true); });
        else b.setNegativeButton("5 في كل مرة", (x, y) -> { if (leftF > 0) begin(e, 5, false, false); })
                .setNeutralButton("واحد واحد", (x, y) -> { if (leftF > 0) begin(e, 1, false, false); });
        b.show();
    }

    private void confirmAuto(Data.Entry e, int left, boolean people) {
        if (!ShopBubble.on()) {
            Toast.makeText(this, "فعّل فقاعة متجري من الإعداد أول", Toast.LENGTH_LONG).show();
            return;
        }
        int today = Publish.sentTodayFor(this, people), cap = Publish.capFor(this, people);
        int n = Math.min(left, Math.max(0, cap - today));
        new AlertDialog.Builder(this).setTitle("🤖 إرسال تلقائي")
                .setMessage("بيرسل \"" + e.title + "\" لـ" + n + (people ? " شخص" : " جروب") + " لحاله، "
                        + (people ? "واحد واحد في الخاص، وبين كل شخص والثاني 20 إلى 60 ثانية.\n"
                                + "واللي له اسم تبدأ رسالته بـ\"هلا فلان 👋\"."
                                : "5 في كل دفعة، وبين الدفعات 15 إلى 40 ثانية (عشان يبان طبيعي وما ينحظر رقمك).")
                        + "\n\nأرسلت اليوم تلقائياً: " + today + " من " + cap + ".\n\n"
                        + "توقفه في أي لحظة بضغطة على الفقاعة 🤖.")
                .setPositiveButton("ابدأ", (x, y) -> begin(e, 5, true, people))
                .setNegativeButton("إلغاء", null).show();
    }

    private void begin(Data.Entry e, int mode, boolean auto, boolean people) {
        Publish.start(this, e.id, mode, auto, people);
        if (!ShopBubble.on())
            Toast.makeText(this, "💡 فعّل فقاعة متجري من الإعداد عشان تساعدك في الإرسال", Toast.LENGTH_LONG).show();
        nextRound();
    }

    private ArrayList<String> names(java.util.List<String> keys) {
        ArrayList<String> out = new ArrayList<>();
        for (String k : keys) out.add(Publish.nameOf(this, k));
        return out;
    }

    private void nextRound() {
        try {
            ArrayList<String> now = Publish.next(this);
            if (now == null) { Toast.makeText(this, "✅ خلصت كل الجروبات", Toast.LENGTH_LONG).show(); render(); return; }
            if (now.isEmpty()) return; // a round is already running
            if (now.size() == 1 && now.get(0).startsWith("📩")) {
                Toast.makeText(this, "📩 أرسل العرض لرقمك أول، وأول ما يرتفع كامل أحوّله للجروبات", Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, (ShopBubble.on() ? "الفقاعة بتختار: " : "اختر: ") + String.join("، ", now)
                    + " — وبعدها اضغط إرسال", Toast.LENGTH_LONG).show();
        } catch (License.Limit ex) {
            trialDialog(ex.getMessage());
            render();
        } catch (IllegalStateException ex) {
            Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show();
            render();
        } catch (Exception ex) {
            Journal.w(this, "❌ ما انفتح الواتساب: " + ex);
            Toast.makeText(this, "ما لقيت الواتساب", Toast.LENGTH_LONG).show();
        }
    }

    /** A trial limit: the message and «اطلب التفعيل». */
    private void trialDialog(String msg) {
        new AlertDialog.Builder(this).setTitle("🎁 التجربة المجانية").setMessage(msg)
                .setPositiveButton("💬 اشترك", (d, w) -> startActivity(new Intent(this, LicenseActivity.class)))
                .setNegativeButton("حسناً", null).show();
    }

    /** The log: what the bubble did, to see a problem or send it. */
    private void showLog() {
        String all = Journal.read(this);
        String shown = all.length() > 60_000 ? "…\n" + all.substring(all.length() - 60_000) : all;
        ScrollView sv = new ScrollView(this);
        TextView t = tv(this, shown.isEmpty() ? "السجل فاضي. انشر عرض، وبيتسجل هنا كل اللي تسويه الفقاعة." : shown, 12, INK, false);
        t.setTextIsSelectable(true);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        t.setPadding(dp(this, 14), dp(this, 8), dp(this, 14), dp(this, 8));
        sv.addView(t);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this).setTitle("📜 سجل متجري")
                .setView(sv)
                .setPositiveButton("📤 مشاركة", (x, y) -> {
                    if (all.isEmpty()) return;
                    startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "سجل متجري").putExtra(Intent.EXTRA_TEXT, all), "أرسل السجل"));
                })
                .setNeutralButton("📋 نسخ", (x, y) -> {
                    ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                            .setPrimaryClip(android.content.ClipData.newPlainText("سجل متجري", all));
                    Toast.makeText(this, "انسخ ✅", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("🗑 مسح", (x, y) -> new AlertDialog.Builder(this).setMessage("تمسح السجل؟")
                        .setPositiveButton("امسح", (a, b) -> { Journal.clear(this); render(); })
                        .setNegativeButton("لا", null).show())
                .show();
    }

    // =================================================================== setup

    /**
     * Android 13+ blocks Accessibility for apps installed from a file until "Allow restricted settings" is ticked.
     * Android lets no app tick it for itself, so this goes straight to متجري's own App info page and says which two taps are left.
     */
    private void removeRestriction() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        }
        Toast.makeText(this, "اضغط ⋮ فوق ← «السماح بالإعدادات المقيدة» (Allow restricted settings)\n"
                + "وبعدها ارجع واضغط «فعّل الفقاعة»", Toast.LENGTH_LONG).show();
    }

    private boolean bubbleOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        super.onRequestPermissionsResult(c, p, r);
        render();
    }

    private void renderSetup() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);

        col.addView(button(this, "⬆️ تحديث التطبيق (نسختك " + Updater.myName(this) + ")", PALE, INK, v -> askUpdate()),
                full(this, 44, 0));

        LinearLayout lic = card(this);
        boolean act = License.licensed(this);
        lic.addView(tv(this, act ? (License.renewSoon(this) ? "⏳ 🔐 متجري " : "✅ 🔐 متجري ") + License.state(this) : "🔐 الاشتراك", 17, INK, true));
        lic.addView(tv(this, act ? "كود جهازك: " + License.code(this)
                : "🎁 أنت في التجربة المجانية — باقي " + License.daysLeft(this) + " يوم.\n"
                + "في التجربة: " + License.TRIAL_NUMS + " أرقام لكل جروب، و" + License.TRIAL_GROUPS + " جروبات و" + License.TRIAL_PEOPLE
                + " أشخاص لكل إعلان.", 14, MUTED, false));
        LinearLayout lr = new LinearLayout(this);
        lr.setPadding(0, dp(this, 10), 0, 0);
        lr.addView(button(this, act ? (License.renewSoon(this) ? "🔁 جدّد" : "🔐 الاشتراك") : "🔓 اشترك", act && !License.renewSoon(this) ? PALE : GOLD, INK,
                v -> startActivity(new Intent(this, LicenseActivity.class))), new LinearLayout.LayoutParams(0, dp(this, 44), 1));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(this, 44), 1);
        lp2.setMarginStart(dp(this, 6));
        lr.addView(button(this, "📜 التعهد", PALE, INK,
                v -> startActivity(new Intent(this, WelcomeActivity.class).putExtra("view", true))), lp2);
        lic.addView(lr);
        col.addView(lic);

        LinearLayout b1 = card(this);
        b1.addView(tv(this, (bubbleOn() ? "✅ " : "") + "🛍️ فقاعة متجري", 17, INK, true));
        b1.addView(tv(this, "تطلع بس وأنت داخل الواتساب. تضغطها، تختار إعلاناتك، وتنكتب في المحادثة أو تنرسل مع الصور.",
                14, MUTED, false));
        if (!bubbleOn()) {
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, dp(this, 10), 0, 0);
            row.addView(button(this, "فعّل الفقاعة", GOLD, INK, v -> new AlertDialog.Builder(this).setTitle("تفعيل الفقاعة")
                    .setMessage("بتنفتح إعدادات إمكانية الوصول ← التطبيقات المثبتة ← متجري ← شغّله.\n\n"
                            + "إذا طلع \"إعداد مقيّد\": اضغط زر Restrict remove اللي جنب زر التفعيل.")
                    .setPositiveButton("افتح", (x, y) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .setNegativeButton("إلغاء", null).show()), new LinearLayout.LayoutParams(0, dp(this, 48), 1));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
            rp.setMarginStart(dp(this, 6));
            row.addView(button(this, "Restrict remove", PALE, INK, v -> removeRestriction()), rp);
            b1.addView(row);
        }
        if (bubbleOn()) {
            CheckBox show = new CheckBox(this);
            show.setText("أظهر الفقاعة داخل الواتساب");
            show.setTextSize(15);
            show.setTextColor(INK);
            show.setChecked(Data.prefs(this).getBoolean("bubbleShow", true));
            show.setOnCheckedChangeListener((v, c) -> Data.prefs(this).edit().putBoolean("bubbleShow", c).apply());
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
            sp.topMargin = dp(this, 8);
            b1.addView(show, sp);
            b1.addView(tv(this, "وقت النشر في الجروبات تظهر لحالها حتى لو مخفية.", 12, MUTED, false));
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            b1.addView(tv(this, "\nلو سمحت بجهات الاتصال: الفقاعة ترسل الصور على طول لنفس المحادثة، وتقدر تحفظ أرقام أعضاء الجروب (📇).", 13, MUTED, false));
            b1.addView(button(this, "اسمح بجهات الاتصال", PALE, INK,
                    v -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 4)), full(this, 44, 6));
        }
        col.addView(b1);


        LinearLayout b2 = card(this);
        b2.addView(tv(this, "💬 أرسل من:", 17, INK, true));
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(this, 8), 0, 0);
        String cur = Data.waPkg(this);
        for (String[] a : new String[][]{{Data.WAB, "واتساب أعمال"}, {Data.WA, "واتساب"}}) {
            if (!Data.installed(this, a[0])) continue;
            Button bt = button(this, a[1], a[0].equals(cur) ? GOLD : PALE, INK, v -> { Data.prefs(this).edit().putString("wa", a[0]).apply(); render(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 42), 1);
            p.setMarginEnd(dp(this, 6));
            r.addView(bt, p);
        }
        b2.addView(r);
        col.addView(b2);

        LinearLayout b3 = card(this);
        b3.addView(tv(this, "👥 جروباتك (للنشر)", 17, INK, true));
        b3.addView(tv(this, "اكتب أسماء الجروبات اللي تنشر فيها، كل جروب في سطر، بالضبط مثل ما هي مكتوبة في الواتساب. "
                + "الفقاعة تدوّر عليها بالاسم وتختارها لك.", 13, MUTED, false));
        Data.dropCutGroups(this);
        EditText groups = input(this, Data.prefs(this).getString("groups", ""), "تجار العود\nسوق البخور\n…", true);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = dp(this, 8);
        b3.addView(groups, gp);
        b3.addView(button(this, "💾 احفظ", GOLD, INK, v -> {
            Data.prefs(this).edit().putString("groups", groups.getText().toString()).apply();
            Toast.makeText(this, "انحفظت ✅", Toast.LENGTH_SHORT).show();
        }), full(this, 44, 8));
        b3.addView(tv(this, "\n📱 رقمك (للتحويل)", 15, INK, true));
        b3.addView(tv(this, "إذا كتبت رقمك: الفقاعة ترسل العرض لك أول، وتنتظر لين يرتفع كامل (✓)، "
                + "وبعدين تحوّله للجروبات 5 بعد 5 — بدون ما ترفع الصور والمقطع من جديد لكل دفعة.\n"
                + "للمقاطع بجودة HD: في الواتساب ← الإعدادات ← التخزين والبيانات ← جودة رفع الوسائط ← HD.\n"
                + "خلّه فاضي إذا تبي الطريقة القديمة.", 13, MUTED, false));
        EditText myNum = input(this, Data.prefs(this).getString("myNum", ""), "0551234567", false);
        myNum.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = dp(this, 8);
        b3.addView(myNum, mp);
        b3.addView(button(this, "💾 احفظ رقمي", PALE, INK, v -> {
            String raw = myNum.getText().toString().trim();
            String num = raw.isEmpty() ? "" : Num.canon(raw);
            if (!raw.isEmpty() && num.replace("+", "").length() < 9) {
                Toast.makeText(this, "الرقم مو صحيح", Toast.LENGTH_SHORT).show();
                return;
            }
            Data.prefs(this).edit().putString("myNum", num.replace("+", "")).apply();
            Toast.makeText(this, num.isEmpty() ? "انشال الرقم — رجعت الطريقة القديمة" : "انحفظ ✅ — النشر صار بالتحويل", Toast.LENGTH_SHORT).show();
        }), full(this, 44, 8));
        // «الأفراد» folds away: its list can be hundreds of lines
        LinearLayout pbCard = card(this);
        boolean pOpen = Data.prefs(this).getBoolean("peopleOpen", false);
        int pCount = Data.people(this).size(), gCount = Data.peopleGroups(this).size();
        TextView pHead = tv(this, (pOpen ? "▾ " : "◂ ") + "👤 الأفراد  ·  " + pCount + " شخص" + (gCount > 0 ? " في " + gCount + " مجموعة" : ""), 17, INK, true);
        pHead.setPadding(0, dp(this, 4), 0, dp(this, 4));
        pbCard.addView(pHead);
        LinearLayout pb = new LinearLayout(this);
        pb.setOrientation(LinearLayout.VERTICAL);
        pb.setVisibility(pOpen ? View.VISIBLE : View.GONE);
        pbCard.addView(pb);
        pHead.setOnClickListener(v -> {
            boolean open = pb.getVisibility() != View.VISIBLE;
            pb.setVisibility(open ? View.VISIBLE : View.GONE);
            Data.prefs(this).edit().putBoolean("peopleOpen", open).apply();
            pHead.setText((open ? "▾ " : "◂ ") + "👤 الأفراد  ·  " + pCount + " شخص" + (gCount > 0 ? " في " + gCount + " مجموعة" : ""));
        });
        pb.addView(tv(this, "(التجار اللي ينتظرون عروضك)", 13, MUTED, false));
        pb.addView(tv(this, "كل شخص في سطر: الرقم، وبعده الاسم إذا تبي. مثال:\n0551234567، أبو فهد\n+62 812 3456 789، Pak Budi\n"
                + "اللي له اسم تبدأ رسالته بـ\"هلا أبو فهد 👋\".", 13, MUTED, false));
        pb.addView(tv(this, "\n🏷️ المجموعات: اكتب # واسم المجموعة في سطر، واللي تحته كلهم منها:\n"
                + "# كلمنتان\n0551234567، أبو فهد\n0509876543، أبو سعد\n# بنقا\n0551234567، أبو فهد\n\n"
                + "الشخص يقدر يكون في أكثر من مجموعة (تكتب رقمه تحت كل وحدة)، ويوصله العرض مرة وحدة بس. "
                + "وقت النشر تختار المجموعة أو \"الكل\". وإذا اسم المجموعة مذكور في العرض تنختار لحالها.", 13, MUTED, false));
        java.util.LinkedHashMap<String, Integer> pg = Data.peopleGroups(this);
        if (!pg.isEmpty()) {
            StringBuilder sb = new StringBuilder("\n");
            for (java.util.Map.Entry<String, Integer> en : pg.entrySet())
                sb.append("🏷️ ").append(en.getKey()).append(": ").append(en.getValue()).append(" شخص\n");
            pb.addView(tv(this, sb.toString().trim(), 14, GREEN, true));
        }
        EditText people = input(this, Data.prefs(this).getString("people", ""), "# كلمنتان\n0551234567، أبو فهد", true);
        // the list scrolls inside its own box (about 12 lines), not the whole page
        people.setMaxLines(12);
        people.setVerticalScrollBarEnabled(true);
        people.setOnTouchListener((v, ev) -> {
            if (v.canScrollVertically(1) || v.canScrollVertically(-1)) v.getParent().requestDisallowInterceptTouchEvent(true);
            if (ev.getAction() == android.view.MotionEvent.ACTION_UP || ev.getAction() == android.view.MotionEvent.ACTION_CANCEL)
                v.getParent().requestDisallowInterceptTouchEvent(false);
            return false;
        });
        LinearLayout.LayoutParams ppl = new LinearLayout.LayoutParams(-1, -2);
        ppl.topMargin = dp(this, 8);
        pb.addView(people, ppl);
        pb.addView(button(this, "💾 احفظ", GOLD, INK, v -> {
            Data.prefs(this).edit().putString("people", people.getText().toString()).apply();
            int ng = Data.peopleGroups(this).size();
            Toast.makeText(this, "انحفظت ✅ (" + Data.people(this).size() + " شخص" + (ng > 0 ? "، " + ng + " مجموعة" : "") + ")", Toast.LENGTH_SHORT).show();
            render();
        }), full(this, 44, 8));
        LinearLayout capP = new LinearLayout(this);
        capP.setPadding(0, dp(this, 10), 0, 0);
        capP.addView(tv(this, "🤖 حد الأفراد في اليوم:  ", 14, INK, true));
        for (int v0 : new int[]{Publish.NO_CAP, 100, 200, 300}) {
            boolean on0 = Publish.capFor(this, true) == v0;
            Button cb = button(this, v0 == Publish.NO_CAP ? "بدون" : String.valueOf(v0), on0 ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("autoCapP", v0).apply(); render();
            });
            cb.setTextSize(13);
            LinearLayout.LayoutParams cpl = new LinearLayout.LayoutParams(-2, dp(this, 36));
            cpl.setMarginEnd(dp(this, 4));
            capP.addView(cb, cpl);
        }
        HorizontalScrollView capPs = new HorizontalScrollView(this);
        capPs.addView(capP);
        pb.addView(capPs);

        LinearLayout gapRow = new LinearLayout(this);
        gapRow.setPadding(0, dp(this, 10), 0, 0);
        gapRow.addView(tv(this, "⏱ بين كل رسالة والثانية:  ", 14, INK, true));
        for (int s0 : new int[]{15, 30, 60, 90, 120}) {
            boolean on0 = Publish.gapP(this) == s0;
            Button gb = button(this, s0 < 60 ? s0 + " ث" : (s0 / 60) + (s0 % 60 == 0 ? "" : ".5") + " د", on0 ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("gapP", s0).apply(); render();
            });
            gb.setTextSize(13);
            LinearLayout.LayoutParams gpl = new LinearLayout.LayoutParams(-2, dp(this, 36));
            gpl.setMarginEnd(dp(this, 4));
            gapRow.addView(gb, gpl);
        }
        HorizontalScrollView gapScroll = new HorizontalScrollView(this);
        gapScroll.addView(gapRow);
        pb.addView(gapScroll);
        pb.addView(tv(this, "الوقت يتغيّر شوي كل مرة (أقل أو أكثر بثلث) عشان ما يبان إنه إرسال آلي. كل ما طوّلت، كان أأمن لرقمك.", 12, MUTED, false));
        pb.addView(button(this, "🧹 صلّح الأسماء المكررة في جهات الاتصال", PALE, INK, v -> fixNames()), full(this, 42, 10));
        pb.addView(button(this, "✏️ غيّر اسم جروب في جهات الاتصال", PALE, INK, v -> renameGroup()), full(this, 42, 6));

        LinearLayout capRow = new LinearLayout(this);
        capRow.setPadding(0, dp(this, 10), 0, 0);
        capRow.addView(tv(this, "🤖 حد الإرسال التلقائي في اليوم:  ", 14, INK, true));
        for (int v0 : new int[]{50, 100, 150, 1000}) {
            boolean on0 = Publish.capFor(this, false) == v0;
            Button cb = button(this, v0 == 1000 ? "بدون" : String.valueOf(v0), on0 ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("autoCap", v0).apply(); render();
            });
            cb.setTextSize(13);
            LinearLayout.LayoutParams cpl = new LinearLayout.LayoutParams(-2, dp(this, 36));
            cpl.setMarginEnd(dp(this, 4));
            capRow.addView(cb, cpl);
        }
        HorizontalScrollView capScroll = new HorizontalScrollView(this);
        capScroll.addView(capRow);
        b3.addView(capScroll);
        col.addView(b3);
        col.addView(pbCard);

        LinearLayout lg = card(this);
        lg.addView(tv(this, "📜 السجل", 17, INK, true));
        lg.addView(tv(this, "كل اللي تسويه الفقاعة وقت النشر: وش كتبت في البحث، ووش لقت، ووش ما لقت. إذا صار شي غلط، شاركه.",
                13, MUTED, false));
        lg.addView(button(this, "📜 افتح السجل (" + Journal.lines(this) + " سطر)", PALE, INK, v -> showLog()), full(this, 44, 8));
        col.addView(lg);

        LinearLayout b4 = card(this);
        b4.addView(tv(this, "⏰ تذكير النشر كل أسبوع", 17, INK, true));
        CheckBox on = new CheckBox(this);
        on.setText("ذكّرني");
        on.setTextSize(15);
        on.setTextColor(INK);
        on.setChecked(Data.prefs(this).getBoolean("remind", false));
        on.setOnCheckedChangeListener((v, c) -> {
            Data.prefs(this).edit().putBoolean("remind", c).apply();
            ReminderReceiver.schedule(this);
            if (c && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
        });
        b4.addView(on);
        HorizontalScrollView dh = new HorizontalScrollView(this);
        LinearLayout days = new LinearLayout(this);
        int day = Data.prefs(this).getInt("remindDay", 5);
        for (int i = 0; i < ReminderReceiver.DAYS.length; i++) {
            final int k = i;
            Button d = button(this, ReminderReceiver.DAYS[i], i == day ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("remindDay", k).apply();
                ReminderReceiver.schedule(this);
                render();
            });
            d.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
            p.setMarginEnd(dp(this, 6));
            days.addView(d, p);
        }
        dh.addView(days);
        b4.addView(dh);
        HorizontalScrollView hh = new HorizontalScrollView(this);
        LinearLayout hours = new LinearLayout(this);
        hours.setPadding(0, dp(this, 6), 0, 0);
        int hour = Data.prefs(this).getInt("remindHour", 20);
        int[] hs = {9, 12, 16, 18, 20, 21, 22};
        for (int h : hs) {
            String label = (h > 12 ? h - 12 : h) + (h < 12 ? " الصبح" : h < 17 ? " الظهر" : " بالليل");
            Button bt = button(this, label, h == hour ? GOLD : PALE, INK, v -> {
                Data.prefs(this).edit().putInt("remindHour", h).apply();
                ReminderReceiver.schedule(this);
                render();
            });
            bt.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 38));
            p.setMarginEnd(dp(this, 6));
            hours.addView(bt, p);
        }
        hh.addView(hours);
        b4.addView(hh);
        col.addView(b4);
        extraCards(col);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    // =================================================================== stats, protection, smart reply, backup

    private static final int REQ_BACKUP = 71, REQ_RESTORE = 72;

    private LinearLayout statsCard() {
        LinearLayout c = card(this);
        c.addView(tv(this, "📊 إحصائياتك", 17, INK, true));
        int[] d = Stats.sum(this, 1), w = Stats.sum(this, 7), m = Stats.sum(this, 30), all = Stats.sum(this, 0);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(this, 8), 0, 0);
        String[][] cells = {{"اليوم", "" + (d[0] + d[1])}, {"7 أيام", "" + (w[0] + w[1])}, {"30 يوم", "" + (m[0] + m[1])}, {"الكل", "" + (all[0] + all[1])}};
        for (int i = 0; i < cells.length; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(round(this, CREAM, 12));
            cell.setPadding(0, dp(this, 8), 0, dp(this, 8));
            TextView num = tv(this, cells[i][1], 22, GREEN, true);
            num.setGravity(Gravity.CENTER);
            TextView lab = tv(this, cells[i][0], 12, MUTED, false);
            lab.setGravity(Gravity.CENTER);
            cell.addView(num);
            cell.addView(lab);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) lp.setMarginStart(dp(this, 6));
            row.addView(cell, lp);
        }
        c.addView(row);
        c.addView(tv(this, "وصول (جروبات + أفراد). آخر 30 يوم: 👥 " + m[0] + " جروب • 👤 " + m[1] + " شخص • 🗑️ " + m[2] + " حذف", 13, MUTED, false));
        // last 7 days as small bars
        int[] wk = Stats.week(this);
        int mx = 1;
        for (int v : wk) mx = Math.max(mx, v);
        LinearLayout bars = new LinearLayout(this);
        bars.setGravity(Gravity.BOTTOM);
        bars.setPadding(0, dp(this, 10), 0, 0);
        String[] dn = {"أحد", "إثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت"};
        java.util.Calendar cal = java.util.Calendar.getInstance();
        for (int i = 0; i < 7; i++) {
            LinearLayout bc = new LinearLayout(this);
            bc.setOrientation(LinearLayout.VERTICAL);
            bc.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            TextView v = tv(this, wk[i] == 0 ? "" : "" + wk[i], 11, MUTED, false);
            v.setGravity(Gravity.CENTER);
            bc.addView(v);
            View bar = new View(this);
            bar.setBackground(round(this, i == 6 ? GOLD : GREEN2, 4));
            bc.addView(bar, new LinearLayout.LayoutParams(dp(this, 18), Math.max(dp(this, 3), dp(this, 70) * wk[i] / mx)));
            java.util.Calendar ci = (java.util.Calendar) cal.clone();
            ci.add(java.util.Calendar.DAY_OF_YEAR, i - 6);
            TextView dl = tv(this, dn[ci.get(java.util.Calendar.DAY_OF_WEEK) - 1], 10, MUTED, false);
            dl.setGravity(Gravity.CENTER);
            bc.addView(dl);
            bars.addView(bc, new LinearLayout.LayoutParams(0, -2, 1));
        }
        c.addView(bars);
        // most published offers
        ArrayList<Data.Entry> posts = Data.load(this, Data.POSTS);
        Collections.sort(posts, (a, b) -> b.published - a.published);
        StringBuilder top = new StringBuilder();
        for (int i = 0; i < Math.min(3, posts.size()); i++) {
            if (posts.get(i).published == 0) break;
            top.append("\n").append(i + 1).append(". ").append(posts.get(i).title).append(" — ").append(posts.get(i).published).append(" دفعة")
               .append(" • وصل ").append(posts.get(i).doneGroups.size());
        }
        if (top.length() > 0) c.addView(tv(this, "\n🏆 أكثر الإعلانات نشراً:" + top, 13, INK, false));
        return c;
    }

    private void extraCards(LinearLayout col) {
        col.addView(statsCard());

        // ---- protecting the number
        LinearLayout p = card(this);
        p.addView(tv(this, "🛡️ حماية رقمك من الحظر", 17, INK, true));
        p.addView(tv(this, "الواتساب يحظر الأرقام اللي ترسل رسائل جماعية يشتكي منها الناس. عشان كذا:\n"
                + "• بين دفعات الجروبات 15 إلى 40 ثانية، وبين الأفراد 20 إلى 60 ثانية.\n"
                + "• فيه حد يومي للإرسال التلقائي. لا ترفعه كثير، خصوصاً لو رقمك جديد.\n"
                + "• أرسل لعملاء يعرفونك وجروبات أنت عضو فيها برضاهم.\n"
                + "• أي أحد يقول «لا ترسل» حطه هنا، أو من الفقاعة داخل محادثته ← 🚫 لا ترسل له.", 13, MUTED, false));
        p.addView(tv(this, "\n🚫 لا ترسل له (رقم أو اسم في كل سطر)", 15, INK, true));
        EditText bl = input(this, Data.prefs(this).getString("blocked", ""), "0551234567", true);
        bl.setMinLines(3);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(this, 8);
        p.addView(bl, blp);
        p.addView(button(this, "💾 احفظ القائمة", PALE, INK, v -> {
            Data.prefs(this).edit().putString("blocked", bl.getText().toString().trim()).apply();
            Toast.makeText(this, "انحفظت ✅ — ما يوصلهم شي (" + Publish.blocked(this).size() + ")", Toast.LENGTH_SHORT).show();
        }), full(this, 44, 8));
        col.addView(p);

        // ---- smart reply
        LinearLayout a = card(this);
        a.addView(tv(this, (Ai.key(this).isEmpty() ? "" : "✅ ") + "💬 الرد الذكي على الخاص", 17, INK, true));
        a.addView(tv(this, "في محادثة عميل خاصة: اضغط الفقاعة ← 💬 اقترح رد. يقرأ آخر الرسائل اللي على الشاشة، ويكتب رد بإعلاناتك وأسعارها. "
                + "ما ينرسل شي: تضغط «حطه في الرسالة» وتعدّله وترسله أنت.\n"
                + "لما تضغط «اقترح رد»، نص المحادثة اللي على الشاشة ينرسل لخدمة الذكاء الاصطناعي عشان يقترح الرد.\n"
                + "يحتاج مفتاح من console.anthropic.com ← API keys. كل رد يكلّف أقل من سنت. المفتاح يبقى في جوالك بس، وما يدخل النسخة الاحتياطية.", 13, MUTED, false));
        EditText key = input(this, Ai.key(this), "sk-ant-…", false);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2);
        kp.topMargin = dp(this, 8);
        a.addView(key, kp);
        a.addView(tv(this, "\nمعلومات تبي الرد يعرفها (اختياري)", 14, INK, true));
        EditText about = input(this, Ai.about(this), "مثال: التوصيل داخل الرياض 30 ريال، الدفع تحويل، نرد من 4 العصر…", true);
        about.setMinLines(3);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.topMargin = dp(this, 8);
        a.addView(about, ap);
        a.addView(button(this, "💾 احفظ", PALE, INK, v -> {
            Data.prefs(this).edit().putString("aiKey", key.getText().toString().trim()).putString("aiAbout", about.getText().toString().trim()).apply();
            Toast.makeText(this, "انحفظ ✅", Toast.LENGTH_SHORT).show();
            render();
        }), full(this, 44, 8));
        col.addView(a);

        // ---- backup
        LinearLayout k = card(this);
        k.addView(tv(this, "💾 النسخة الاحتياطية", 17, INK, true));
        long last = Data.prefs(this).getLong("lastBackup", 0);
        k.addView(tv(this, "تحفظ إعلاناتك وصورها وجروباتك وأرقامك وإعداداتك في ملف واحد. "
                + "خلّه في درايف أو أرسله لنفسك، وترجعه لو غيّرت جوالك. المقاطع ما تدخل الملف (تبقى في معرض جوالك).\n"
                + (last == 0 ? "ما حفظت نسخة للحين." : "آخر نسخة: " + new java.text.SimpleDateFormat("d/M/yyyy h:mm a", new java.util.Locale("ar")).format(new java.util.Date(last))), 13, MUTED, false));
        LinearLayout kr = new LinearLayout(this);
        kr.setPadding(0, dp(this, 8), 0, 0);
        kr.addView(button(this, "💾 احفظ نسخة", GOLD, INK, v -> {
            String name = "متجري-" + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".zip";
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE, name), REQ_BACKUP);
        }), new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        rp.setMarginStart(dp(this, 6));
        kr.addView(button(this, "📂 رجّع نسخة", PALE, INK, v -> new AlertDialog.Builder(this).setTitle("📂 ترجيع نسخة")
                .setMessage("بيمسح اللي في التطبيق الحين ويحط محتوى الملف بداله. متأكد؟")
                .setPositiveButton("اختر الملف", (x, y) -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_RESTORE))
                .setNegativeButton("إلغاء", null).show()), rp);
        k.addView(kr);
        col.addView(k);
    }

    @Override
    protected void onActivityResult(int code, int res, Intent data) {
        super.onActivityResult(code, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (code != REQ_BACKUP && code != REQ_RESTORE) return;
        Toast.makeText(this, code == REQ_BACKUP ? "أحفظ…" : "أرجّع…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg;
            try {
                if (code == REQ_BACKUP) {
                    int n = Backup.write(this, u);
                    Data.prefs(this).edit().putLong("lastBackup", System.currentTimeMillis()).apply();
                    msg = "✅ انحفظت النسخة (" + n + " صورة)";
                } else {
                    int n = Backup.read(this, u);
                    msg = Backup.restoredAds >= 0 ? "✅ رجعت النسخة (" + Backup.restoredAds + " إعلان، " + n + " صورة)"
                            : "✅ رجعت الإعدادات والصور (" + n + " صورة).\nهذي نسخة قديمة ما فيها الإعلانات، فإعلاناتك اللي في الجوال بقت زي ما هي.";
                }
            } catch (Exception ex) {
                msg = "❌ " + (ex.getMessage() == null ? ex.toString() : ex.getMessage());
            }
            String m = msg;
            runOnUiThread(() -> { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); render(); });
        }).start();
    }
}
