package com.aborazan.salla;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

import static com.aborazan.salla.Ui.*;

/** طلبات سلة: the home screen — today's work, the daily tools, the latest orders, the setup («زمرّد وذهب»). */
public class MainActivity extends Activity {
    private LinearLayout list, hero, ver, dockHome, dockSet;
    private ScrollView sv;
    private View scrim, settingsAt, todayCard, updateBanner;
    private TextView verSub;
    private ImageView verIcon;
    private Look.Pulse pulse;
    private int top;                // the status bar's height: the header runs under it
    private int side;               // the side margin (wider on a tablet, so the content keeps a phone's width)
    private boolean first = true;   // the first showing: the sections rise in, the numbers count up
    private boolean onSettings;     // the bottom bar's mark
    private int shownOrders = -1;   // what the numbers showed last time: they count on from there
    private double shownSum = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.gate(this)) return;
        LogSync.flush(this); // logs that waited for the internet
        Inbox.start(this);   // 💬 orders sent from the Claude chat
        // the header runs under a see-through status bar; the system's bottom bar is cream with dark buttons
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(CREAM);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, px(122)); // room above the floating bar
        list.setClipChildren(false);        // the tiles' shadows reach past their rows
        sv.addView(list);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        View fade = new View(this); // the content fades out under the floating bar
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00F6F1E7, 0xE6F6F1E7, CREAM}));
        root.addView(fade, new FrameLayout.LayoutParams(-1, px(100), Gravity.BOTTOM));
        dock(root);
        scrim = new View(this); // behind the status bar once the header has scrolled away
        scrim.setBackgroundColor(DEEP);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            int t = Build.VERSION.SDK_INT >= 30 ? ins.getInsets(WindowInsets.Type.statusBars()).top : ins.getSystemWindowInsetTop();
            if (t != top) {
                top = t;
                scrim.getLayoutParams().height = t;
                scrim.requestLayout();
                padHero();
            }
            return ins;
        });
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> scrolled(y));
        setContentView(root);
    }

    @Override protected void onPause() { super.onPause(); Inbox.mainVisible = false; if (pulse != null) pulse.stop(); }
    @Override
    protected void onResume() { super.onResume(); if (!License.allowed(this)) { License.lock(this); finish(); return; } Inbox.mainVisible = true; Store.migrate(this); render(); checkUpdate(); }

    private int latest; // the newest build on GitHub (0 = not known)
    private String latestName = "";

    private static String fetch(String url) throws Exception {
        java.net.HttpURLConnection k = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        k.setConnectTimeout(8000);
        k.setReadTimeout(8000);
        try (java.io.InputStream in = k.getInputStream()) {
            byte[] buf = new byte[128];
            int n = in.read(buf);
            return new String(buf, 0, Math.max(0, n), "UTF-8").trim();
        } finally { k.disconnect(); }
    }

    /** Is there a newer build? Only shows the «تحديث» banner — never updates by itself. */
    private void checkUpdate() {
        new Thread(() -> {
            for (String base : new String[]{Store.PAGES_BASE, Store.UPDATE_BASE}) {
                try {
                    int v = Integer.parseInt(fetch(base + "salla-version.txt?t=" + System.currentTimeMillis()));
                    String n = "";
                    try { n = fetch(base + "salla-name.txt?t=" + System.currentTimeMillis()); } catch (Exception ignored) {}
                    final String name = n.length() < 20 ? n : "";
                    if (v > myVersion()) runOnUiThread(() -> { latest = v; latestName = name; showUpdate(true); });
                    return;
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private String myName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    /** Downloads and installs inside the app (no browser). */
    private void update() { Updater.start(this); }

    private int myVersion() {
        try { return (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    private void openAccessibility() {
        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
    }

    // ------------------------------------------------------------------ the screen

    private void render() {
        if (pulse != null) pulse.stop();
        list.removeAllViews();
        updateBanner = null;
        verSub = null;
        int screen = getResources().getDisplayMetrics().widthPixels;
        side = Math.max(px(16), (screen - px(600)) / 2);
        boolean anim = first && ValueAnimator.areAnimatorsEnabled();
        Report.Home h = Report.home(this, 3);
        header(screen);
        today(h, anim);
        if (latest > 0) showUpdate(false);
        onboarding();
        work();
        recent(h);
        settings();
        version();
        if (anim) rise();
        first = false;
        Follow.schedule(this);
        Report.schedule(this);
        sv.post(() -> scrolled(sv.getScrollY()));
    }

    // ---- the header: the logo and the day, the bubble, the active store

    private void header(int screen) {
        boolean on = Bubble.on();
        hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(new Look.HeroBg(this, 34));
        padHero();

        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = tv(this, "م", 24, DEEP, true);
        logo.setTypeface(title(this));
        center(logo);
        logo.setBackground(Look.goldFill(this, 15));
        logo.setElevation(px(3));
        brand.addView(logo, new LinearLayout.LayoutParams(px(46), px(46)));

        String hello = (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 12 ? "صباح الخير" : "مساء الخير") + " — "
                + new java.text.SimpleDateFormat("EEEE d MMMM", Locale.forLanguageTag("ar-u-nu-latn")).format(new java.util.Date());
        // the bubble's state: the whole pill when there is room beside the names, else only its dot
        String state = on ? "الفقاعة شغّالة" : "الفقاعة مطفية";
        float room = screen - 2f * (side + px(4)) - px(58);
        float names = Math.max(Look.width(this, "مساعد الطلبات", title(this), 22), Look.width(this, hello, font(this, false), 12.5f));
        boolean full = names + Look.width(this, state, font(this, true), 12) + px(56) <= room;

        LinearLayout nm = new LinearLayout(this);
        nm.setOrientation(LinearLayout.VERTICAL);
        nm.setPaddingRelative(px(12), 0, px(8), 0);
        TextView app = tv(this, "مساعد الطلبات", 22, WHITE, true);
        app.setTypeface(title(this));
        nm.addView(app);
        nm.addView(tv(this, hello, 12.5f, GOLD2, false));
        brand.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout live = new LinearLayout(this);
        live.setGravity(Gravity.CENTER_VERTICAL);
        live.setBackground(stroke(this, 0x1AFFFFFF, 0x59E7C987, 16));
        live.setPaddingRelative(px(full ? 8 : 6), 0, px(full ? 12 : 6), 0);
        pulse = new Look.Pulse(this, on);
        live.addView(pulse, new LinearLayout.LayoutParams(px(20), px(20)));
        if (full) {
            TextView lt = tv(this, state, 12, on ? 0xFFEAF3F1 : 0xFFF6C2B6, true);
            lt.setPaddingRelative(px(4), 0, 0, 0);
            live.addView(lt);
        }
        live.setContentDescription(state);
        live.setOnClickListener(v -> {
            if (Bubble.on()) toast("✅ الفقاعة شغّالة: انسخ رسالة الطلب في الواتساب واضغط الفقاعة");
            else openAccessibility();
        });
        Look.touch(live, 16, true, true);
        brand.addView(live, new LinearLayout.LayoutParams(-2, px(32)));
        hero.addView(brand);

        LinearLayout store = new LinearLayout(this);
        store.setGravity(Gravity.CENTER_VERTICAL);
        store.setBackground(stroke(this, 0x14FFFFFF, 0x66E7C987, 18));
        store.setPaddingRelative(px(14), px(9), px(14), px(9));
        store.addView(Look.iconView(this, R.drawable.i_store, GOLD2), new LinearLayout.LayoutParams(px(24), px(24)));
        LinearLayout sn = new LinearLayout(this);
        sn.setOrientation(LinearLayout.VERTICAL);
        sn.setPaddingRelative(px(10), 0, px(8), 0);
        sn.addView(tv(this, "المتجر المفعّل", 11, SAGE, false));
        TextView stn = tv(this, Stores.activeName(this), 16, WHITE, true);
        one(stn);
        sn.addView(stn);
        store.addView(sn, new LinearLayout.LayoutParams(0, -2, 1));
        store.addView(tv(this, "بدّل ▾", 13, GOLD2, true));
        store.setOnClickListener(v -> storesDialog());
        Look.touch(store, 18, true, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = px(18);
        hero.addView(store, sp);
        list.addView(hero);
    }

    private void padHero() { if (hero != null) hero.setPaddingRelative(side + px(4), top + px(14), side + px(4), px(76)); }

    // ---- today: the count and the week, money, labels, stops, the time it saved

    private void today(Report.Home h, boolean anim) {
        Report.Day d = h.today;
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(this, WHITE, 26));
        c.setElevation(px(8));
        c.setPaddingRelative(px(18), px(12), px(18), px(13));

        boolean narrow = getResources().getConfiguration().screenWidthDp < 380;
        LinearLayout row = new LinearLayout(this); // the count with what it is and yesterday; the week at the end, both on the bottom
        row.setBaselineAligned(false);
        row.setGravity(Gravity.BOTTOM);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line1 = new LinearLayout(this); // the number and «طلب اليوم» on one baseline
        float bigSp = narrow ? 46 : 52;
        TextView big = tv(this, "0", bigSp, TEAL, true);
        big.setTypeface(title(this));
        big.setIncludeFontPadding(false);
        LinearLayout.LayoutParams bq = new LinearLayout.LayoutParams(-2, -2);
        bq.bottomMargin = -(int) (Look.sp(this, bigSp) * 0.38f); // digits have no tails: the font's room under the line goes
        line1.addView(big, bq);
        TextView tl = tv(this, "طلب اليوم", 15, INK, true);
        tl.setPaddingRelative(px(9), 0, px(4), 0);
        line1.addView(tl);
        col.addView(line1);
        TextView ys = tv(this, yesterday(h), 11.5f, MUTED, false);
        ys.setMaxLines(2);
        col.addView(ys);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        Look.Bars bars = new Look.Bars(this, narrow);
        bars.set(h.week, letters());
        LinearLayout.LayoutParams wq = new LinearLayout.LayoutParams(-2, -2);
        wq.setMarginStart(px(8));
        row.addView(bars, wq);
        c.addView(row);

        LinearLayout pills = new LinearLayout(this);
        TextView sum = pill(pills, "ريال اليوم", INK, 0);
        TextView lb = pill(pills, "بوليصات", INK, 1);
        TextView st = pill(pills, "توقّفت", d.stops > 0 ? RED : OK, 2);
        lb.setText(String.valueOf(d.labels()));
        st.setText(String.valueOf(d.stops));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = px(12);
        c.addView(pills, pp);

        View line = new View(this);
        line.setBackgroundColor(0xFFEFE6D3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(1));
        lp.topMargin = px(12);
        c.addView(line, lp);
        LinearLayout saved = new LinearLayout(this);
        saved.setGravity(Gravity.CENTER_VERTICAL);
        saved.setPaddingRelative(0, px(10), 0, 0);
        saved.addView(Look.iconView(this, R.drawable.i_clock, BROWN), new LinearLayout.LayoutParams(px(17), px(17)));
        TextView sl = tv(this, "", 12.5f, MUTED, false);
        sl.setPaddingRelative(px(7), 0, 0, 0);
        int mins = d.mins();
        if (mins > 0) {
            String dur = Report.duration(mins);
            SpannableStringBuilder s = new SpannableStringBuilder("وفّر عليك اليوم ");
            int a = s.length();
            s.append(dur).append(" تقريبًا");
            s.setSpan(new TypefaceSpan(font(this, true)), a, a + dur.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(BROWN), a, a + dur.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sl.setText(s);
        } else sl.setText("انسخ رسالة طلب في الواتساب واضغط الفقاعة، والتطبيق يكمل عنك");
        saved.addView(sl, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(saved);

        c.setOnClickListener(v -> startActivity(new Intent(this, ReportActivity.class)));
        c.setContentDescription("اليوم: " + d.orders + " طلب، " + Report.money(d.sum) + " ريال");
        Look.touch(c, 26, false, true);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-1, -2);
        q.setMargins(side, -px(62), side, 0);
        list.addView(c, q);
        todayCard = c;

        Look.fit(sum, 19, 12, Report.money(d.sum));
        countUp(big, anim ? 0 : shownOrders, d.orders, false, anim ? 380 : 0);
        countUp(sum, anim ? 0 : shownSum, d.sum, true, anim ? 480 : 0);
        shownOrders = d.orders;
        shownSum = d.sum;
        if (anim) bars.rise(360);
    }

    private TextView pill(LinearLayout row, String name, int color, int i) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setGravity(Gravity.CENTER);
        p.setBackground(round(this, CREAM, 16));
        p.setPadding(px(6), px(8), px(6), px(7));
        TextView n = tv(this, "", 19, color, true);
        n.setTypeface(title(this));
        center(n);
        n.setIncludeFontPadding(false);
        p.addView(n, new LinearLayout.LayoutParams(-1, -2));
        TextView l = tv(this, name, 11, MUTED, true);
        center(l);
        Look.fit(l, 11, 9, null);
        p.addView(l, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -2, 1);
        q.setMarginStart(i == 0 ? 0 : px(8));
        row.addView(p, q);
        return n;
    }

    private String yesterday(Report.Home h) {
        int t = h.today.orders, y = h.yesterday;
        if (y == 0) return "أمس: ما فيه طلبات";
        String s = "أمس: " + y;
        if (t > y) s += " — زيادة " + Math.round((t - y) * 100.0 / y) + "٪";
        return s;
    }

    /** The first letter of each of the last seven days, today last. */
    private static String[] letters() {
        String[] name = {"ح", "ن", "ث", "ر", "خ", "ج", "س"}; // Sunday … Saturday
        String[] out = new String[7];
        Calendar k = Calendar.getInstance();
        for (int i = 6; i >= 0; i--) { out[i] = name[k.get(Calendar.DAY_OF_WEEK) - 1]; k.add(Calendar.DAY_OF_MONTH, -1); }
        return out;
    }

    /** A number that counts from what it showed before (or from 0 the first time) to now. */
    private void countUp(TextView t, double from, double to, boolean money, long delay) {
        String end = money ? Report.money(to) : String.valueOf(Math.round(to));
        if (from < 0 || Math.abs(from - to) < 0.5 || !ValueAnimator.areAnimatorsEnabled()) { t.setText(end); return; }
        t.setText(money ? Report.money(from) : String.valueOf(Math.round(from)));
        ValueAnimator a = ValueAnimator.ofFloat((float) from, (float) to);
        a.setStartDelay(delay);
        a.setDuration(money ? 1100 : 800);
        a.setInterpolator(new DecelerateInterpolator(1.8f));
        a.addUpdateListener(x -> {
            float v = (float) x.getAnimatedValue();
            t.setText(money ? Report.money(v) : String.valueOf(Math.round(v)));
        });
        a.addListener(new AnimatorListenerAdapter() { @Override public void onAnimationEnd(Animator x) { t.setText(end); } });
        a.start();
    }

    // ---- a newer build

    /** The gold banner under today's card, and the version strip says so; late = found after the screen was up. */
    private void showUpdate(boolean late) {
        String nm = latestName.isEmpty() ? "#" + latest : latestName;
        if (verSub != null) {
            verSub.setText("فيه تحديث أحدث (" + nm + ") — اضغط هنا");
            verIcon.setImageDrawable(Look.icon(this, R.drawable.i_up, DEEP));
            ver.setOnClickListener(v -> update());
        }
        if (updateBanner != null) {
            ((TextView) updateBanner.findViewWithTag("name")).setText("تحديث جديد: " + nm);
            return;
        }
        LinearLayout up = new LinearLayout(this);
        up.setGravity(Gravity.CENTER_VERTICAL);
        up.setBackground(Look.goldFill(this, 20));
        up.setElevation(px(4));
        up.setPaddingRelative(px(12), px(10), px(14), px(10));
        up.addView(Look.chip(this, R.drawable.i_up, GOLD2, DEEP, 20, 18), new LinearLayout.LayoutParams(px(36), px(36)));
        LinearLayout ut = new LinearLayout(this);
        ut.setOrientation(LinearLayout.VERTICAL);
        ut.setPaddingRelative(px(12), 0, px(8), 0);
        TextView t1 = tv(this, "تحديث جديد: " + nm, 15, DEEP, true);
        t1.setTag("name");
        ut.addView(t1);
        ut.addView(tv(this, "عندك " + myName() + " — اضغط، ينزل ويتركّب", 11.5f, 0xFF4A3D22, false));
        up.addView(ut, new LinearLayout.LayoutParams(0, -2, 1));
        up.addView(Look.iconView(this, R.drawable.i_chev, DEEP), new LinearLayout.LayoutParams(px(18), px(18)));
        up.setOnClickListener(v -> update());
        Look.touch(up, 20, false, true);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-1, -2);
        q.setMargins(side, px(14), side, 0);
        int at = todayCard == null || list.indexOfChild(todayCard) < 0 ? list.getChildCount() : list.indexOfChild(todayCard) + 1;
        list.addView(up, at, q);
        updateBanner = up;
        if (late && ValueAnimator.areAnimatorsEnabled()) {
            up.setAlpha(0f);
            up.setTranslationY(-px(10));
            up.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(new DecelerateInterpolator(2f)).start();
        }
    }

    // ---- first run: what's needed before the first order, with a mark for each

    private void onboarding() {
        boolean acc = Bubble.on();
        boolean wa = installed(Bubble.WA) || installed(Bubble.WAB);
        boolean store = Store.ready(this);
        if (acc && wa && store) return;
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(stroke(this, WHITE, PALE, 22));
        c.setPaddingRelative(px(18), px(16), px(18), px(8));
        TextView t = tv(this, "أهلًا في مساعد الطلبات", 18, TEAL, true);
        t.setTypeface(title(this));
        c.addView(t);
        c.addView(tv(this, "يشتغل على جوالات أندرويد مع الواتساب، والطلبات تنعمل في سلة داخل التطبيق. كمّل الخطوات:", 12.5f, MUTED, false));
        step(c, wa, "الواتساب (العادي أو الأعمال) منزّل", null, null);
        step(c, acc, "تشغيل الفقاعة (إمكانية الوصول)", "شغّل", v -> openAccessibility());
        step(c, store, "إعدادات متجري (المنتج، الشحن، الدفع)", "افتح", v -> startActivity(new Intent(this, StoreActivity.class)));
        list.addView(c, cardParams(14));
    }

    private void step(LinearLayout c, boolean done, String text, String btn, View.OnClickListener go) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(9), 0, px(9));
        View mark;
        if (done) mark = Look.chip(this, R.drawable.i_check, OK, 0xFFE4F3EA, 16, 14);
        else {
            mark = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setStroke(px(2), 0xFFD8D2C4);
            mark.setBackground(g);
        }
        row.addView(mark, new LinearLayout.LayoutParams(px(28), px(28)));
        TextView t = tv(this, text, 14, done ? MUTED : INK, !done);
        t.setPaddingRelative(px(10), 0, px(8), 0);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (!done && btn != null) {
            TextView b = tv(this, btn, 13, WHITE, true);
            center(b);
            b.setBackground(round(this, TEAL, 18));
            b.setPaddingRelative(px(16), 0, px(16), 0);
            b.setOnClickListener(go);
            Look.touch(b, 18, true, true);
            row.addView(b, new LinearLayout.LayoutParams(-2, px(36)));
        }
        c.addView(row);
    }

    // ---- the daily work: six tiles, three a row

    private void work() {
        section("الشغل اليومي", null, null);
        boolean own = License.owner(this);
        if (own) talk();
        int pay = Follow.left(this, Follow.PAY);
        int[] icon = {R.drawable.i_follow, R.drawable.i_tools, R.drawable.i_chart, R.drawable.i_globe, R.drawable.i_chat, own ? R.drawable.i_spark : R.drawable.i_book};
        String[][] T = {
                {"المتابعة", "الدفع والتتبع"},
                {"الأدوات", "قوائم وتتبع وحذف"},
                {"تقرير اليوم", "الطلبات والمبالغ"},
                {"سلة", "لوحة التحكم"},
                {"رسائل العميل", "التأكيد والتذكير"},
                {own ? "المساعد" : "دليل الرسائل", own ? "اطلب بكلامك" : "أمثلة الطلب"}};
        View.OnClickListener[] go = {
                v -> startActivity(new Intent(this, FollowActivity.class)),
                v -> startActivity(new Intent(this, ToolsActivity.class)),
                v -> startActivity(new Intent(this, ReportActivity.class)),
                v -> startActivity(new Intent(this, SallaWebActivity.class)),
                v -> editMessage(),
                v -> startActivity(new Intent(this, own ? AssistActivity.class : GuideActivity.class))};
        for (int r = 0; r < 2; r++) {
            LinearLayout g = new LinearLayout(this);
            g.setClipChildren(false);
            for (int c = 0; c < 3; c++) {
                int k = r * 3 + c;
                g.addView(tile(icon[k], T[k][0], T[k][1], k == 0, k == 0 ? pay : 0, go[k]), new LinearLayout.LayoutParams(0, -1, 1));
            }
            LinearLayout.LayoutParams gq = new LinearLayout.LayoutParams(-1, -2);
            gq.setMargins(side - px(5), 0, side - px(5), 0);
            list.addView(g, gq);
        }
    }

    /** 🎙 The voice button (owners): the full width, gold, above the tiles. */
    private void talk() {
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPaddingRelative(px(14), px(13), px(16), px(13));
        t.setBackground(Look.goldFill(this, 22));
        t.setElevation(px(5));
        t.addView(Look.chip(this, R.drawable.i_mic, GOLD2, DEEP, 25, 24), new LinearLayout.LayoutParams(px(48), px(48)));
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPaddingRelative(px(12), 0, 0, 0);
        TextView a = tv(this, "تحدث معي", 19, DEEP, true);
        a.setTypeface(title(this));
        n.addView(a);
        n.addView(tv(this, "لتنفيذ أمر سريع", 13, 0xFF4A3A14, false));
        t.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        t.setContentDescription("تحدث معي لتنفيذ أمر سريع");
        t.setOnClickListener(v -> startActivity(new Intent(this, TalkActivity.class)));
        Look.touch(t, 22, false, true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(side, 0, side, px(8));
        list.addView(t, p);
    }

    /** A tile: an icon in a soft square, its name, one line under it; the first one filled, with a count when it has one. */
    private View tile(int icon, String name, String sub, boolean hero, int badge, View.OnClickListener l) {
        FrameLayout cell = new FrameLayout(this);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(4), px(14), px(4), px(12));
        if (hero) t.setBackground(grad(TEAL, DEEP, px(22), px(22), px(22), px(22)));
        else t.setBackground(stroke(this, WHITE, PALE, 22));
        t.setElevation(px(hero ? 6 : 1.5f));
        t.addView(Look.chip(this, icon, hero ? GOLD2 : TEAL, hero ? 0x29E7C987 : 0xFFEAF3F1, 25, 16), new LinearLayout.LayoutParams(px(48), px(48)));
        TextView n = tv(this, name, 13.5f, hero ? CREAM : INK, true);
        center(n);
        Look.fit(n, 13.5f, 10.5f, null);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = px(7);
        t.addView(n, np);
        TextView s = tv(this, sub, 10.5f, hero ? SAGE : MUTED, false);
        center(s);
        Look.fit(s, 10.5f, 8.5f, null);
        t.addView(s, new LinearLayout.LayoutParams(-1, -2));
        t.setOnClickListener(l);
        t.setContentDescription(name);
        Look.touch(t, 22, hero, true);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -1);
        tp.setMargins(px(5), px(5), px(5), px(5));
        cell.addView(t, tp);
        if (badge > 0) {
            TextView b = tv(this, badge > 99 ? "99+" : String.valueOf(badge), 11, WHITE, true);
            center(b);
            b.setIncludeFontPadding(false);
            GradientDrawable g = new GradientDrawable();
            g.setColor(RED);
            g.setCornerRadius(px(11));
            g.setStroke(px(2), WHITE);
            b.setBackground(g);
            b.setMinWidth(px(22));
            b.setPaddingRelative(px(5), 0, px(5), 0);
            b.setElevation(px(9));
            b.setContentDescription(badge + " بانتظار الدفع");
            cell.addView(b, new FrameLayout.LayoutParams(-2, px(22), Gravity.TOP | Gravity.END));
        }
        return cell;
    }

    private View section(String title, String link, View.OnClickListener go) {
        LinearLayout s = new LinearLayout(this);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.addView(tv(this, title, 15, BROWN, true));
        View l = new View(this);
        l.setBackgroundColor(0xFFE4D9C3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(1), 1);
        lp.setMarginStart(px(12));
        s.addView(l, lp);
        if (link != null) {
            TextView a = tv(this, link, 12.5f, TEAL, true);
            a.setPaddingRelative(px(12), px(6), 0, px(6));
            a.setOnClickListener(go);
            s.addView(a);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(side + px(4), px(24), side + px(4), px(10));
        list.addView(s, p);
        return s;
    }

    // ---- the latest work: the newest orders and stops

    private void recent(Report.Home h) {
        section("آخر الشغل", "الكل ‹", v -> startActivity(new Intent(this, ReportActivity.class)));
        LinearLayout c = card();
        if (h.recent.isEmpty()) {
            LinearLayout e = new LinearLayout(this);
            e.setGravity(Gravity.CENTER_VERTICAL);
            e.setPaddingRelative(px(14), px(16), px(14), px(16));
            e.addView(Look.chip(this, R.drawable.i_chat, TEAL, 0xFFEAF3F1, 20, 13), new LinearLayout.LayoutParams(px(40), px(40)));
            TextView t = tv(this, "ما فيه طلبات للحين. انسخ رسالة الطلب في الواتساب واضغط الفقاعة، ويطلع هنا.", 13, MUTED, false);
            t.setPaddingRelative(px(12), 0, 0, 0);
            e.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            c.addView(e);
        } else for (int i = 0; i < h.recent.size(); i++) {
            if (i > 0) c.addView(divider(), dividerParams());
            c.addView(event(h.recent.get(i)));
        }
        list.addView(c, cardParams(0));
    }

    private View event(JSONObject e) {
        boolean stop = "stop".equals(e.optString("k"));
        String lab = e.optString("lab"), no = e.optString("no"), pay = e.optString("pay");
        boolean intl = e.optBoolean("intl");
        int icon, fg, bg;
        if (stop) { icon = R.drawable.i_alert; fg = RED; bg = 0xFFF7E6E1; }
        else if (intl) { icon = R.drawable.i_globe; fg = TEAL; bg = 0xFFEAF3F1; }
        else if (!lab.isEmpty()) { icon = R.drawable.i_check; fg = OK; bg = 0xFFE4F3EA; }
        else { icon = R.drawable.i_box; fg = TEAL; bg = 0xFFEAF3F1; }
        String name = e.optString("name");
        if (name.isEmpty()) name = stop ? "طلب" : "#" + no;
        String sub = stop ? "وقف: " + e.optString("why")
                : "#" + no + " · " + ("cod".equals(pay) ? "عند الاستلام" : "unpaid".equals(pay) ? "غير مدفوع" : "مدفوع")
                + (intl ? " · " + (lab.isEmpty() ? "دولي" : lab) : lab.isEmpty() ? "" : " · بوليصة");
        double amt = e.optDouble("amt", 0);

        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(px(14), px(11), px(14), px(11));
        r.addView(Look.chip(this, icon, fg, bg, 20, 13), new LinearLayout.LayoutParams(px(38), px(38)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPaddingRelative(px(12), 0, px(8), 0);
        TextView nt = tv(this, name, 14, INK, true);
        one(nt);
        tx.addView(nt);
        TextView st = tv(this, sub, 11.5f, stop ? RED : MUTED, false);
        one(st);
        tx.addView(st);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout end = new LinearLayout(this);
        end.setOrientation(LinearLayout.VERTICAL);
        end.setGravity(Gravity.END);
        if (!stop && amt > 0) {
            TextView a = tv(this, Report.money(amt), 15, TEAL, true);
            a.setTypeface(title(this));
            a.setIncludeFontPadding(false);
            end.addView(a);
        }
        end.addView(tv(this, ago(e.optLong("t")), 10.5f, 0xFF93A5A2, false));
        r.addView(end);
        r.setOnClickListener(v -> startActivity(new Intent(this, ReportActivity.class)));
        Look.touch(r, 0, false, false);
        return r;
    }

    private static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "الحين";
        if (m < 60) return "قبل " + m + " د";
        if (m < 24 * 60) return "قبل " + (m / 60) + " س";
        long d = m / 1440;
        return d == 1 ? "أمس" : "قبل " + d + " يوم";
    }

    // ---- settings & help

    private void settings() {
        settingsAt = section("الإعدادات", null, null);
        LinearLayout c = card();
        boolean ready = Store.ready(this);
        c.addView(row(R.drawable.i_sliders, "إعدادات متجري", ready ? "المنتج: " + Store.product(this) : "ما اكتملت — كمّلها", !ready,
                v -> startActivity(new Intent(this, StoreActivity.class)), null));
        c.addView(divider(), dividerParams());
        View sends = row(R.drawable.i_send, "وش يوصل للعميل", Bubble.sendsSummary(this), false, v -> sendsDialog(), null);
        sendsNote = sends.findViewWithTag("sub");
        c.addView(sends);
        c.addView(divider(), dividerParams());
        c.addView(row(R.drawable.i_book, "دليل الرسائل", "كيف تكون رسالة الطلب، مع أمثلة", false,
                v -> startActivity(new Intent(this, GuideActivity.class)), null));
        c.addView(divider(), dividerParams());
        c.addView(row(R.drawable.i_doc, "أرسل السجل", "لما يوقف شي، يوصل للمطوّر", false, v -> {
            String s = !Pilot.lastLog(this).isEmpty() ? Pilot.lastLog(this) : "(ما فيه سجل — صار شي غلط؟ اكتب وش صار)";
            Bubble.sendToDeveloper(this, "مساعد الطلبات " + versionName() + " — Android " + Build.VERSION.RELEASE + " — جهاز " + License.code(this) + "\n" + s);
        }, null));
        if (License.owner(this)) {
            c.addView(divider(), dividerParams());
            c.addView(row(R.drawable.i_phone, "إدارة الأجهزة", "التفعيل والتجربة لكل جهاز", false,
                    v -> startActivity(new Intent(this, DevicesActivity.class)), null));
        }
        list.addView(c, cardParams(0));

        LinearLayout o = card();
        o.addView(toggleRow(R.drawable.i_layers, "يكمل الطلب وأنا برا التطبيق", "سلة تشتغل في الخلفية", "floatOn", true));
        o.addView(divider(), dividerParams());
        o.addView(toggleRow(R.drawable.i_copy, "منع تكرار الطلب", "نفس الرسالة ما تنضاف مرتين", "noDup", false));
        list.addView(o, cardParams(12));

        TextView note = tv(this, storesLine(), 11.5f, MUTED, false);
        note.setPaddingRelative(side + px(8), px(10), side + px(8), 0);
        list.addView(note);
    }

    /** A settings row: an icon in a cream square, its name and state, an arrow (or a switch). */
    private View row(int icon, String title, String sub, boolean warn, View.OnClickListener go, View end) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPaddingRelative(px(14), px(11), px(14), px(11));
        r.setMinimumHeight(px(64));
        r.addView(Look.chip(this, icon, BROWN, CREAM, 20, 13), new LinearLayout.LayoutParams(px(38), px(38)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPaddingRelative(px(12), 0, px(8), 0);
        tx.addView(tv(this, title, 14.5f, INK, true));
        TextView st = tv(this, sub, 11.5f, warn ? RED : MUTED, false);
        st.setMaxLines(2);
        st.setEllipsize(TextUtils.TruncateAt.END);
        st.setTag("sub");
        tx.addView(st);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        if (end != null) r.addView(end);
        else r.addView(Look.iconView(this, R.drawable.i_chev, 0xFFB0A487), new LinearLayout.LayoutParams(px(18), px(18)));
        r.setOnClickListener(go);
        Look.touch(r, 0, false, false);
        return r;
    }

    private View toggleRow(int icon, String title, String sub, String key, boolean def) {
        SharedPreferences p = Order.prefs(this);
        Look.Toggle tg = new Look.Toggle(this, p.getBoolean(key, def));
        View r = row(icon, title, sub, false, null, tg);
        r.setContentDescription(title + (tg.on() ? " — شغّال" : " — مطفي"));
        r.setOnClickListener(v -> {
            boolean on = !tg.on();
            tg.set(on);
            Order.prefs(this).edit().putBoolean(key, on).apply();
            v.setContentDescription(title + (on ? " — شغّال" : " — مطفي"));
        });
        return r;
    }

    // ---- the version strip

    private void version() {
        ver = new LinearLayout(this);
        ver.setGravity(Gravity.CENTER_VERTICAL);
        ver.setBackground(grad(0xFFEBCF91, GOLD3, px(20), px(20), px(20), px(20)));
        ver.setPaddingRelative(px(18), px(12), px(16), px(12));
        LinearLayout vt = new LinearLayout(this);
        vt.setOrientation(LinearLayout.VERTICAL);
        vt.addView(tv(this, "النسخة " + myName(), 14, DEEP, true));
        verSub = tv(this, "آخر تحديث مركّب", 11.5f, 0xFF4A3D22, false);
        vt.addView(verSub);
        ver.addView(vt, new LinearLayout.LayoutParams(0, -2, 1));
        verIcon = Look.iconView(this, R.drawable.i_check, DEEP);
        ver.addView(verIcon, new LinearLayout.LayoutParams(px(22), px(22)));
        list.addView(ver, cardParams(18));
        if (latest > 0) showUpdate(false);
    }

    // ---- the floating bar: home, Salla (the gold button), settings

    private void dock(FrameLayout root) {
        int screen = getResources().getDisplayMetrics().widthPixels;
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(round(this, DEEP, 32));
        bar.setElevation(px(10));
        dockHome = dockItem(R.drawable.i_home, "الرئيسية", v -> sv.smoothScrollTo(0, 0));
        dockSet = dockItem(R.drawable.i_sliders, "الإعدادات", v -> {
            if (settingsAt != null) sv.smoothScrollTo(0, Math.max(0, settingsAt.getTop() - top - px(12)));
        });
        bar.addView(dockHome, new LinearLayout.LayoutParams(0, -1, 1));
        bar.addView(new View(this), new LinearLayout.LayoutParams(px(84), 1));
        bar.addView(dockSet, new LinearLayout.LayoutParams(0, -1, 1));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Math.min(screen - px(44), px(420)), px(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bp.bottomMargin = px(14);
        root.addView(bar, bp);

        FrameLayout fab = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFF3DCA2, 0xFFBE9246});
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(px(4), CREAM);
        fab.setBackground(g);
        fab.setElevation(px(14));
        fab.addView(Look.iconView(this, R.drawable.i_globe, DEEP), new FrameLayout.LayoutParams(px(28), px(28), Gravity.CENTER));
        fab.setContentDescription("سلة — لوحة التحكم");
        fab.setOnClickListener(v -> startActivity(new Intent(this, SallaWebActivity.class)));
        Look.touch(fab, 31, false, true);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(px(62), px(62), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        fp.bottomMargin = px(45);
        root.addView(fab, fp);
        dockMark();
    }

    private LinearLayout dockItem(int icon, String name, View.OnClickListener go) {
        LinearLayout it = new LinearLayout(this);
        it.setOrientation(LinearLayout.VERTICAL);
        it.setGravity(Gravity.CENTER);
        it.addView(Look.iconView(this, icon, SAGE), new LinearLayout.LayoutParams(px(22), px(22)));
        TextView t = tv(this, name, 10.5f, SAGE, true);
        center(t);
        it.addView(t);
        it.setOnClickListener(go);
        it.setContentDescription(name);
        Look.touch(it, 28, true, false);
        return it;
    }

    private void dockMark() {
        mark(dockHome, onSettings ? SAGE : GOLD2);
        mark(dockSet, onSettings ? GOLD2 : SAGE);
    }

    private static void mark(LinearLayout item, int color) {
        ((ImageView) item.getChildAt(0)).getDrawable().setTint(color);
        ((TextView) item.getChildAt(1)).setTextColor(color);
    }

    private void scrolled(int y) {
        if (hero != null && top > 0) {
            float span = Math.max(1, hero.getHeight() - top - px(56));
            scrim.setAlpha(Math.max(0f, Math.min(1f, y / span)));
        }
        boolean set = settingsAt != null && settingsAt.getTop() > 0
                && (y + sv.getHeight() * 0.55f >= settingsAt.getTop() || !sv.canScrollVertically(1));
        if (set != onSettings) { onSettings = set; dockMark(); }
    }

    // ---- the first showing: the header's lines fade in, the sections rise one after another

    private void rise() {
        DecelerateInterpolator ease = new DecelerateInterpolator(2f);
        for (int i = 0; i < hero.getChildCount(); i++) {
            View v = hero.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(-px(6));
            v.animate().alpha(1f).translationY(0f).setStartDelay(40 + i * 90L).setDuration(480).setInterpolator(ease).start();
        }
        for (int i = 1, n = list.getChildCount(); i < n; i++) {
            View v = list.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(px(24));
            v.animate().alpha(1f).translationY(0f).setStartDelay(120 + Math.min(i - 1, 7) * 60L).setDuration(520).setInterpolator(ease).start();
        }
    }

    // ---- small pieces

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(stroke(this, WHITE, PALE, 22));
        c.setClipToOutline(true);
        return c;
    }

    private LinearLayout.LayoutParams cardParams(int topDp) {
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-1, -2);
        q.setMargins(side, px(topDp), side, 0);
        return q;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(0xFFF3ECDD);
        return d;
    }

    private LinearLayout.LayoutParams dividerParams() {
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-1, px(1));
        q.setMarginStart(px(64));
        q.setMarginEnd(px(14));
        return q;
    }

    private static void center(TextView t) {
        t.setGravity(Gravity.CENTER);
        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
    }

    private static void one(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }

    private int px(float v) { return dp(this, v); }

    // ------------------------------------------------------------------ 🏪 the stores

    private void storesDialog() {
        org.json.JSONArray a = Stores.all(this);
        String act = Stores.active(this);
        int n = a.length();
        String[] items = new String[n + 3];
        for (int i = 0; i < n; i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            items[i] = (o.optString("id").equals(act) ? "✅ " : "🏪 ") + o.optString("name");
        }
        items[n] = "➕ أضف متجر";
        items[n + 1] = "✏️ غيّر اسم المتجر المفعّل";
        items[n + 2] = "🗑️ احذف متجر";
        new AlertDialog.Builder(this).setTitle("🏪 المتاجر")
                .setItems(items, (d, i) -> {
                    if (i < n) {
                        org.json.JSONObject o = a.optJSONObject(i);
                        if (o.optString("id").equals(act)) return;
                        new AlertDialog.Builder(this).setTitle("🏪 " + o.optString("name"))
                                .setMessage("تبدّل للمتجر هذا؟\nالفقاعة والطلبات والمتابعة والتقرير كلها بتمشي عليه.\nوإذا فيه طلب شغّال الحين بيوقف.")
                                .setPositiveButton("بدّل", (x, y) -> {
                                    Stores.switchTo(this, o.optString("id"));
                                    toast("🏪 المتجر المفعّل: " + o.optString("name"));
                                    first = true; // the new store's numbers count up as they come in
                                    render();
                                })
                                .setNegativeButton("إلغاء", null).show();
                    } else if (i == n) addStore();
                    else if (i == n + 1) renameStore();
                    else removeStore();
                })
                .setNegativeButton("إغلاق", null).show();
    }

    private void addStore() {
        if (!Stores.multi()) {
            new AlertDialog.Builder(this).setTitle("🏪 أكثر من متجر")
                    .setMessage("جوالك ما يدعم حفظ أكثر من دخول للحين. حدّث «عارض الويب» من متجر قوقل بلاي وارجع جرّب.")
                    .setPositiveButton("تمام", null).show();
            return;
        }
        EditText name = input(this, "", "اسم المتجر", false);
        LinearLayout box = column(this);
        box.addView(name, full(this, 48, 4));
        new AlertDialog.Builder(this).setTitle("➕ متجر جديد").setView(box)
                .setPositiveButton("أضف", (d, w) -> {
                    String nm = name.getText().toString().trim();
                    if (nm.isEmpty()) { toast("اكتب اسم المتجر"); return; }
                    String id = Stores.add(this, nm);
                    Stores.switchTo(this, id);
                    render();
                    toast("🏪 سجّل دخولك في سلة لمتجر " + nm);
                    startActivity(new Intent(this, SallaWebActivity.class));
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void renameStore() {
        EditText name = input(this, Stores.activeName(this), "اسم المتجر", false);
        LinearLayout box = column(this);
        box.addView(name, full(this, 48, 4));
        new AlertDialog.Builder(this).setTitle("✏️ اسم المتجر").setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    String nm = name.getText().toString().trim();
                    if (!nm.isEmpty()) { Stores.rename(this, Stores.active(this), nm); render(); }
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void removeStore() {
        org.json.JSONArray a = Stores.all(this);
        String act = Stores.active(this);
        java.util.List<String> ids = new java.util.ArrayList<>(), names = new java.util.ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            if (!o.optString("id").equals(act)) { ids.add(o.optString("id")); names.add(o.optString("name")); }
        }
        if (ids.isEmpty()) { toast("ما فيه متجر ثاني تحذفه (المتجر المفعّل ما ينحذف)"); return; }
        new AlertDialog.Builder(this).setTitle("🗑️ أي متجر تحذف؟")
                .setItems(names.toArray(new String[0]), (d, i) -> new AlertDialog.Builder(this).setTitle("🗑️ " + names.get(i))
                        .setMessage("بيمسح دخوله في سلة وكل إعداداته ورسائله وتقريره ومتابعته من التطبيق.\nالمتجر نفسه في سلة ما يتأثر.")
                        .setPositiveButton("احذف", (x, y) -> { if (Stores.remove(this, ids.get(i))) { toast("انحذف"); render(); } })
                        .setNegativeButton("إلغاء", null).show())
                .setNegativeButton("إلغاء", null).show();
    }

    /** 🏪 Can this phone keep one Salla login per store? (the in-app browser's profiles) */
    private String storesLine() {
        String ver = "";
        try { android.content.pm.PackageInfo pi = android.webkit.WebView.getCurrentWebViewPackage(); if (pi != null) ver = pi.versionName; } catch (Throwable ignored) {}
        boolean ok = false;
        try { ok = androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE); } catch (Throwable ignored) {}
        String v = ver.isEmpty() ? "" : " (المتصفح الداخلي " + ver.split(" ")[0] + ")";
        return ok ? "🏪 ✅ جوالك يدعم أكثر من متجر، كل متجر بدخوله" + v
                : "🏪 ❌ جوالك ما يدعم أكثر من متجر للحين" + v + " — حدّث «عارض الويب» من متجر قوقل بلاي وارجع شيّك";
    }

    private void editProduct() {
        android.content.SharedPreferences p = Order.prefs(this);
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        EditText name = input(this, p.getString("pName", "تيست"), "اسم المنتج", false);
        EditText price = input(this, p.getString("pPrice", "0"), "السعر", false);
        EditText weight = input(this, p.getString("pWeight", "1"), "الوزن", false);
        EditText cost = input(this, p.getString("pCost", "0"), "التكلفة", false);
        for (Object[] r : new Object[][]{{"اسم المنتج", name}, {"السعر", price}, {"الوزن (كجم)", weight}, {"التكلفة", cost}}) {
            box.addView(tv(this, (String) r[0], 13, MUTED, true));
            box.addView((View) r[1], full(this, 48, 2));
        }
        TextView note = tv(this, "سوّ هذا المنتج مرة وحدة في متجرك على سلة بنفس الاسم، ويكون مخفي عن العملاء، عشان تلقاه وقت إضافة الطلب.", 12, MUTED, false);
        note.setPadding(0, dp(this, 10), 0, 0);
        box.addView(note);
        new AlertDialog.Builder(this).setTitle("المنتج الافتراضي").setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    p.edit().putString("pName", name.getText().toString().trim())
                            .putString("pPrice", price.getText().toString().trim())
                            .putString("pWeight", weight.getText().toString().trim())
                            .putString("pCost", cost.getText().toString().trim()).apply();
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void editMessage() {
        android.content.SharedPreferences p = Order.prefs(this);
        LinearLayout box = column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.addView(tv(this, "✅ رسالة الطلب المدفوع", 14, INK, true));
        EditText paid = input(this, p.getString("msgTpl", Bubble.DEFAULT_MSG), "", true);
        paid.setMinLines(4);
        box.addView(paid, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "⏳ رسالة الطلب غير المدفوع", 14, INK, true));
        EditText unpaid = input(this, p.getString("msgTplUnpaid", Bubble.DEFAULT_MSG_UNPAID), "", true);
        unpaid.setMinLines(6);
        box.addView(unpaid, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "💵 رسالة الدفع عند الاستلام", 14, INK, true));
        EditText cod = input(this, p.getString("msgTplCod", Bubble.DEFAULT_MSG_COD), "", true);
        cod.setMinLines(4);
        box.addView(cod, new LinearLayout.LayoutParams(-1, -2));
        box.addView(tv(this, "تنبدل تلقائي: {الاسم} {رقم_الطلب} {المبلغ} {رابط_الدفع} {طرق_الدفع}\nإذا ما انوجد رابط الدفع ينشال سطره. وتشغيلها وإيقافها من 📨.", 12, MUTED, false));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("📩 نص رسائل العميل").setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    String a = paid.getText().toString().trim(), b = unpaid.getText().toString().trim(), cc = cod.getText().toString().trim();
                    p.edit().putString("msgTplCod", cc.isEmpty() ? Bubble.DEFAULT_MSG_COD : cc)
                            .putString("msgTpl", a.isEmpty() ? Bubble.DEFAULT_MSG : a)
                            .putString("msgTplUnpaid", b.isEmpty() ? Bubble.DEFAULT_MSG_UNPAID : b).apply();
                    render();
                })
                .setNeutralButton("النص الأصلي", (d, w) -> { p.edit().remove("msgTpl").remove("msgTplUnpaid").remove("msgTplCod").apply(); render(); })
                .setNegativeButton("إلغاء", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private TextView sendsNote;

    /** 📨 two switches: the thank-you text and the invoice PDF. */
    private void sendsDialog() {
        android.content.SharedPreferences p = Order.prefs(this);
        String[] keys = {"sendConfirm", "sendInvoice", "sendLabel"};
        String[] labels = {"📩 رسالة التأكيد والشكر", "🧾 الفاتورة PDF", "📦 البوليصة PDF"};
        boolean[] on = new boolean[3];
        for (int i = 0; i < 3; i++) on[i] = p.getBoolean(keys[i], true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("📨 وش يوصل للعميل بعد الطلب؟")
                .setMultiChoiceItems(labels, on, (d, w, yes) -> on[w] = yes)
                .setPositiveButton("حفظ", (d, w) -> {
                    android.content.SharedPreferences.Editor e = p.edit();
                    for (int i = 0; i < 3; i++) e.putBoolean(keys[i], on[i]);
                    e.apply();
                    if (sendsNote != null) sendsNote.setText(Bubble.sendsSummary(this)); else render();
                    Toast.makeText(this, (on[0] || on[1] || on[2]) ? "انحفظ" : "انحفظ — ما بيوصل شي للعميل، الطلب ينشأ في سلة بس", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
