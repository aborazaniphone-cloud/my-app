package com.aborazan.salla;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

import static com.aborazan.salla.Ui.*;

/** طلبات سلة: the orders that came from WhatsApp, and the setup. */
public class MainActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!License.gate(this)) return;
        LogSync.flush(this); // logs that waited for the internet
        Inbox.start(this);   // 💬 orders sent from the Claude chat
        getWindow().setStatusBarColor(TEAL2);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, dp(this, 28));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override protected void onPause() { super.onPause(); Inbox.mainVisible = false; }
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

    /** Is there a newer build? Only shows the «تحديث» button — never updates by itself. */
    private void checkUpdate() {
        new Thread(() -> {
            for (String base : new String[]{Store.PAGES_BASE, Store.UPDATE_BASE}) {
                try {
                    int v = Integer.parseInt(fetch(base + "salla-version.txt?t=" + System.currentTimeMillis()));
                    String n = "";
                    try { n = fetch(base + "salla-name.txt?t=" + System.currentTimeMillis()); } catch (Exception ignored) {}
                    final String name = n.length() < 20 ? n : "";
                    if (v > myVersion()) runOnUiThread(() -> { latest = v; latestName = name; render(); });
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

    /** First run: what's needed before the first order, with a ✓ for each. */
    private void onboarding() {
        boolean acc = Bubble.on();
        boolean wa = installed(Bubble.WA) || installed(Bubble.WAB);
        boolean store = Store.ready(this);
        if (acc && wa && store) return;
        LinearLayout c = card(this);
        c.addView(tv(this, "👋 أهلًا في مساعد الطلبات", 18, TEAL, true));
        c.addView(tv(this, "يشتغل على جوالات أندرويد مع الواتساب، والطلبات تنعمل في سلة داخل التطبيق. كمّل الخطوات:", 13, MUTED, false));
        step(c, wa, "١. الواتساب (العادي أو الأعمال) منزّل", null, null);
        step(c, acc, "٢. تشغيل الفقاعة (إمكانية الوصول)", "شغّل", v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        });
        step(c, store, "٣. إعدادات متجري (المنتج، الشحن، الدفع)", "افتح", v -> startActivity(new Intent(this, StoreActivity.class)));
        list.addView(c);
    }

    private void step(LinearLayout c, boolean done, String text, String btn, View.OnClickListener go) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(this, 6), 0, 0);
        TextView t = tv(this, (done ? "✅ " : "⬜ ") + text, 15, done ? OK : INK, !done);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (!done && btn != null) row.addView(button(this, btn, TEAL, WHITE, go), new LinearLayout.LayoutParams(dp(this, 80), dp(this, 40)));
        c.addView(row);
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    private void render() {
        list.removeAllViews();
        int px16 = dp(this, 16);

        // ---- the header: logo, name, the active store
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        float r32 = dp(this, 32);
        head.setBackground(grad(TEAL2, DEEP, 0, 0, r32, r32));
        head.setPadding(dp(this, 20), dp(this, 22), dp(this, 20), dp(this, 64));
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView logo = tv(this, "م", 24, DEEP, true);
        logo.setTypeface(title(this));
        logo.setGravity(android.view.Gravity.CENTER);
        logo.setBackground(grad(0xFFF0D596, 0xFFBE9246, dp(this, 14), dp(this, 14), dp(this, 14), dp(this, 14)));
        brand.addView(logo, new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dp(this, 12), 0, 0, 0);
        TextView appName = tv(this, "مساعد الطلبات", 24, WHITE, true);
        appName.setTypeface(title(this));
        names.addView(appName);
        int hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        names.addView(tv(this, (hr < 12 ? "صباح الخير" : "مساء الخير") + " — " + new java.text.SimpleDateFormat("EEEE d MMMM", new java.util.Locale("ar")).format(new java.util.Date()), 13, GOLD2, false));
        brand.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(brand);

        LinearLayout store = new LinearLayout(this);
        store.setGravity(android.view.Gravity.CENTER_VERTICAL);
        store.setBackground(stroke(this, 0x12FFFFFF, 0x66E7C987, 18));
        store.setPadding(px16, dp(this, 10), px16, dp(this, 10));
        store.setClickable(true);
        store.setOnClickListener(v -> storesDialog());
        LinearLayout sn = new LinearLayout(this);
        sn.setOrientation(LinearLayout.VERTICAL);
        sn.addView(tv(this, "المتجر المفعّل", 12, SAGE, false));
        sn.addView(tv(this, Stores.activeName(this), 17, WHITE, true));
        store.addView(sn, new LinearLayout.LayoutParams(0, -2, 1));
        store.addView(tv(this, "بدّل ▾", 14, GOLD2, true));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = dp(this, 20);
        head.addView(store, sp);
        list.addView(head);

        // ---- the bubble + today
        boolean on = Bubble.on();
        LinearLayout stat = new LinearLayout(this);
        stat.setOrientation(LinearLayout.VERTICAL);
        stat.setBackground(round(this, WHITE, 24));
        stat.setElevation(dp(this, 6));
        stat.setPadding(dp(this, 18), dp(this, 18), dp(this, 18), dp(this, 18));
        LinearLayout brow = new LinearLayout(this);
        brow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView dot = new TextView(this);
        dot.setBackground(grad(on ? 0xFFF0D596 : 0xFFDDD5C4, on ? 0xFFBE9246 : 0xFFC9C2B3, dp(this, 23), dp(this, 23), dp(this, 23), dp(this, 23)));
        brow.addView(dot, new LinearLayout.LayoutParams(dp(this, 46), dp(this, 46)));
        LinearLayout bt = new LinearLayout(this);
        bt.setOrientation(LinearLayout.VERTICAL);
        bt.setPadding(dp(this, 12), 0, dp(this, 8), 0);
        bt.addView(tv(this, on ? "الفقاعة شغّالة" : "الفقاعة مطفية", 16, on ? INK : RED, true));
        bt.addView(tv(this, on ? "انسخ رسالة الطلب في الواتساب واضغطها" : "شغّلها من إعدادات تسهيل الاستخدام", 13, MUTED, false));
        brow.addView(bt, new LinearLayout.LayoutParams(0, -2, 1));
        if (!on) brow.addView(button(this, "شغّلها", TEAL, WHITE, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception e) { toast("افتح إعدادات تسهيل الاستخدام"); }
        }), new LinearLayout.LayoutParams(dp(this, 84), dp(this, 44)));
        stat.addView(brow);
        View line = new View(this);
        line.setBackgroundColor(PALE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(this, 1));
        lp.setMargins(0, px16, 0, px16);
        stat.addView(line, lp);
        int[] n = Report.todayCounts(this);
        LinearLayout tiles = new LinearLayout(this);
        String[] tl = {"طلبات اليوم", "بوليصات", "توقّفت"};
        for (int i = 0; i < 3; i++) {
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(android.view.Gravity.CENTER);
            t.setBackground(round(this, CREAM, 16));
            t.setPadding(0, dp(this, 10), 0, dp(this, 10));
            TextView num = tv(this, String.valueOf(n[i]), 26, i == 2 && n[i] > 0 ? RED : TEAL, true);
            num.setTypeface(title(this));
            num.setGravity(android.view.Gravity.CENTER);
            t.addView(num);
            TextView lab = tv(this, tl[i], 12, MUTED, true);
            lab.setGravity(android.view.Gravity.CENTER);
            t.addView(lab);
            t.setClickable(true);
            t.setOnClickListener(v -> startActivity(new Intent(this, ReportActivity.class)));
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -2, 1);
            q.setMargins(dp(this, 4), 0, dp(this, 4), 0);
            tiles.addView(t, q);
        }
        stat.addView(tiles);
        LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
        stp.setMargins(px16, -dp(this, 40), px16, 0);
        list.addView(stat, stp);

        // ---- an update, the first-run steps
        if (latest > 0) {
            Button up = button(this, "⬆️ تحديث متوفر: " + (latestName.isEmpty() ? "#" + latest : latestName) + " (عندك " + myName() + ")", GOLD3, DEEP, v -> update());
            up.setBackground(grad(0xFFEBCF91, GOLD3, dp(this, 18), dp(this, 18), dp(this, 18), dp(this, 18)));
            LinearLayout.LayoutParams uq = new LinearLayout.LayoutParams(-1, dp(this, 54));
            uq.setMargins(px16, px16, px16, 0);
            list.addView(up, uq);
        }
        LinearLayout ob = new LinearLayout(this);
        ob.setOrientation(LinearLayout.VERTICAL);
        ob.setPadding(dp(this, 12), 0, dp(this, 12), 0);
        LinearLayout keep = list; list = ob; onboarding(); list = keep;
        if (ob.getChildCount() > 0) list.addView(ob);

        // ---- the daily work: six tiles, three a row
        section("الشغل اليومي");
        String[][] T = {
                {"📋", "المتابعة", "الدفع والتتبع"},
                {"🧰", "الأدوات", "قوائم وتتبع وحذف"},
                {"📊", "تقرير اليوم", "الطلبات والمبالغ"},
                {"🌐", "سلة", "لوحة التحكم"},
                {"💬", "رسائل العميل", "التأكيد والتذكير"},
                {License.owner(this) ? "🤖" : "📖", License.owner(this) ? "المساعد" : "دليل الرسائل", License.owner(this) ? "اطلب بكلامك" : "أمثلة الطلب"}};
        View.OnClickListener[] go = {
                v -> startActivity(new Intent(this, FollowActivity.class)),
                v -> startActivity(new Intent(this, ToolsActivity.class)),
                v -> startActivity(new Intent(this, ReportActivity.class)),
                v -> startActivity(new Intent(this, SallaWebActivity.class)),
                v -> editMessage(),
                v -> startActivity(new Intent(this, License.owner(this) ? AssistActivity.class : GuideActivity.class))};
        for (int r = 0; r < 2; r++) {
            LinearLayout g = new LinearLayout(this);
            for (int c = 0; c < 3; c++) { int k = r * 3 + c; g.addView(tile(T[k][0], T[k][1], T[k][2], k == 0, go[k]), cell(c)); }
            LinearLayout.LayoutParams gq = new LinearLayout.LayoutParams(-1, -2);
            gq.setMargins(dp(this, 10), r == 0 ? 0 : dp(this, 12), dp(this, 10), 0);
            list.addView(g, gq);
        }
        Follow.schedule(this);
        Report.schedule(this);

        // ---- settings & help
        section("الإعدادات والمساعدة");
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(stroke(this, WHITE, PALE, 22));
        boolean ready = Store.ready(this);
        menu.addView(row("١", "إعدادات متجري", ready ? "المنتج: " + Store.product(this) : "ما اكتملت — كمّلها", !ready, v -> startActivity(new Intent(this, StoreActivity.class))));
        menu.addView(row("٢", "وش يوصل للعميل", Bubble.sendsSummary(this), false, v -> sendsDialog()));
        menu.addView(row("٣", "دليل الرسائل", "كيف تكون رسالة الطلب، مع أمثلة", false, v -> startActivity(new Intent(this, GuideActivity.class))));
        menu.addView(row("٤", "أرسل السجل", "لما يوقف شي، يوصل للمطوّر", false, v -> {
            String s = !Pilot.lastLog(this).isEmpty() ? Pilot.lastLog(this) : "(ما فيه سجل — صار شي غلط؟ اكتب وش صار)";
            Bubble.sendToDeveloper(this, "مساعد الطلبات " + versionName() + " — Android " + android.os.Build.VERSION.RELEASE + " — جهاز " + License.code(this) + "\n" + s);
        }));
        if (License.owner(this))
            menu.addView(row("٥", "إدارة الأجهزة", "التفعيل والتجربة لكل جهاز", false, v -> startActivity(new Intent(this, DevicesActivity.class))));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.setMargins(px16, 0, px16, 0);
        list.addView(menu, mp);

        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.VERTICAL);
        opts.setBackground(stroke(this, WHITE, PALE, 22));
        opts.setPadding(px16, dp(this, 8), px16, dp(this, 10));
        android.widget.CheckBox floatOn = new android.widget.CheckBox(this);
        floatOn.setText("يكمل الطلب وأنا برا التطبيق");
        floatOn.setTextSize(14); floatOn.setTypeface(font(this, false)); floatOn.setTextColor(INK);
        floatOn.setChecked(Order.prefs(this).getBoolean("floatOn", true));
        floatOn.setOnCheckedChangeListener((b, yes) -> Order.prefs(this).edit().putBoolean("floatOn", yes).apply());
        opts.addView(floatOn);
        android.widget.CheckBox noDup = new android.widget.CheckBox(this);
        noDup.setText("منع تكرار الطلب (نفس الرسالة ما تنضاف مرتين)");
        noDup.setTextSize(14); noDup.setTypeface(font(this, false)); noDup.setTextColor(INK);
        noDup.setChecked(Order.prefs(this).getBoolean("noDup", false));
        noDup.setOnCheckedChangeListener((b, yes) -> Order.prefs(this).edit().putBoolean("noDup", yes).apply());
        opts.addView(noDup);
        opts.addView(tv(this, storesLine(), 12, MUTED, false));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, -2);
        op.setMargins(px16, dp(this, 12), px16, 0);
        list.addView(opts, op);

        // ---- the version strip
        LinearLayout ver = new LinearLayout(this);
        ver.setOrientation(LinearLayout.VERTICAL);
        ver.setBackground(grad(0xFFEBCF91, GOLD3, dp(this, 20), dp(this, 20), dp(this, 20), dp(this, 20)));
        ver.setPadding(dp(this, 18), dp(this, 12), dp(this, 18), dp(this, 12));
        ver.addView(tv(this, "النسخة " + myName(), 14, DEEP, true));
        ver.addView(tv(this, latest > 0 ? "فيه تحديث أحدث — اضغط فوق" : "آخر تحديث مركّب", 12, 0xFF4A3D22, false));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1, -2);
        vp.setMargins(px16, dp(this, 20), px16, 0);
        list.addView(ver, vp);
        sendsNote = null;
    }

    /** A square-ish tile: an icon in a soft circle, a name, one line under it; the first one filled. */
    private View tile(String icon, String name, String sub, boolean hero, View.OnClickListener l) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(this, 6), dp(this, 16), dp(this, 6), dp(this, 14));
        if (hero) t.setBackground(grad(TEAL, DEEP, dp(this, 22), dp(this, 22), dp(this, 22), dp(this, 22)));
        else t.setBackground(stroke(this, WHITE, PALE, 22));
        t.setElevation(dp(this, hero ? 5 : 1));
        TextView ic = tv(this, icon, 22, INK, false);
        ic.setGravity(android.view.Gravity.CENTER);
        ic.setBackground(round(this, hero ? 0x29E7C987 : 0xFFEAF3F1, 26));
        t.addView(ic, new LinearLayout.LayoutParams(dp(this, 52), dp(this, 52)));
        TextView n = tv(this, name, 14, hero ? CREAM : INK, true);
        n.setGravity(android.view.Gravity.CENTER);
        n.setPadding(0, dp(this, 10), 0, 0);
        t.addView(n);
        TextView s2 = tv(this, sub, 11, hero ? SAGE : MUTED, false);
        s2.setGravity(android.view.Gravity.CENTER);
        s2.setMaxLines(1);
        t.addView(s2);
        t.setClickable(true);
        t.setForeground(getDrawable(android.R.drawable.list_selector_background));
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout.LayoutParams cell(int i) {
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -2, 1);
        q.setMargins(dp(this, 6), 0, dp(this, 6), 0);
        return q;
    }

    private void section(String title) {
        LinearLayout s = new LinearLayout(this);
        s.setGravity(android.view.Gravity.CENTER_VERTICAL);
        s.addView(tv(this, title, 15, BROWN, true));
        View l = new View(this);
        l.setBackgroundColor(0xFFE4D9C3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(this, 1), 1);
        lp.setMargins(dp(this, 12), 0, 0, 0);
        s.addView(l, lp);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(this, 20), dp(this, 24), dp(this, 20), dp(this, 12));
        list.addView(s, p);
    }

    /** A big tile: an icon in a soft square, its name, one line under it. */
    private View bigCard(String icon, String title, String sub, boolean hero, View.OnClickListener go) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(hero ? round(this, TEAL, 22) : stroke(this, WHITE, PALE, 22));
        c.setPadding(px(16), px(16), px(16), px(16));
        c.setMinimumHeight(px(128));
        c.setClickable(true);
        c.setOnClickListener(go);
        TextView ic = tv(this, icon, 20, INK, false);
        ic.setGravity(android.view.Gravity.CENTER);
        ic.setBackground(round(this, hero ? 0x29E7C987 : 0xFFEAF3F1, 14));
        c.addView(ic, new LinearLayout.LayoutParams(px(44), px(44)));
        TextView t = tv(this, title, 16, hero ? CREAM : INK, true);
        t.setPadding(0, px(10), 0, px(2));
        c.addView(t);
        c.addView(tv(this, sub, 12, hero ? SAGE : MUTED, false));
        return c;
    }

    /** A settings row: a number badge, its name and state, an arrow. */
    private View row(String mark, String title, String sub, boolean warn, View.OnClickListener go) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(android.view.Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(12), px(16), px(12));
        r.setMinimumHeight(px(64));
        r.setClickable(true);
        r.setOnClickListener(go);
        TextView m = tv(this, mark, 15, BROWN, true);
        m.setGravity(android.view.Gravity.CENTER);
        m.setBackground(round(this, CREAM, 12));
        r.addView(m, new LinearLayout.LayoutParams(px(40), px(40)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(px(14), 0, px(8), 0);
        tx.addView(tv(this, title, 15, INK, true));
        TextView st = tv(this, sub, 12, warn ? RED : MUTED, false);
        st.setMaxLines(2);
        st.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tx.addView(st);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(tv(this, "‹", 22, 0xFFB0A487, true));
        return r;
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
        String[] keys = {"sendConfirm", "sendInvoice"};
        String[] labels = {"📩 رسالة التأكيد والشكر", "🧾 الفاتورة PDF"};
        boolean[] on = new boolean[2];
        for (int i = 0; i < 2; i++) on[i] = p.getBoolean(keys[i], true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("📨 وش يوصل للعميل بعد الطلب؟")
                .setMultiChoiceItems(labels, on, (d, w, yes) -> on[w] = yes)
                .setPositiveButton("حفظ", (d, w) -> {
                    android.content.SharedPreferences.Editor e = p.edit();
                    for (int i = 0; i < 2; i++) e.putBoolean(keys[i], on[i]);
                    e.apply();
                    if (sendsNote != null) sendsNote.setText(Bubble.sendsSummary(this)); else render();
                    Toast.makeText(this, (on[0] || on[1]) ? "انحفظ" : "انحفظ — ما بيوصل شي للعميل، الطلب ينشأ في سلة بس", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
