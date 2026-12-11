package com.aborazan.nasher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import static com.aborazan.nasher.Ui.*;

/** «ناشر»: his ads, and the doors to Haraj. */
public class MainActivity extends Activity {
    private LinearLayout list;
    private int latest;            // a newer version's number, once known
    private String latestName = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Buy.wipeOld(this);
        forgetGoneSites();
        forgetSteps();
        getWindow().setStatusBarColor(GREEN);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        LinearLayout col = column(this);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(col);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(round(this, GREEN, 18));
        head.setPadding(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14));
        head.addView(tv(this, "ناشر 📣", 24, WHITE, true));
        head.addView(tv(this, "إعلانك تكتبه مرة، وينشر ويتحدث في حراج من هنا", 13, 0xFFDCE7DF, false));
        col.addView(head);

        col.addView(row(
                button(this, "➕ إعلان جديد", GOLD, INK, v -> startActivity(new Intent(this, AdActivity.class))),
                button(this, Sites.many() ? "🌐 افتح المواقع" : "🌐 افتح حراج", WHITE, INK, v -> {
                    if (!Sites.many()) { startActivity(new Intent(this, HarajActivity.class)); return; }
                    new AlertDialog.Builder(this).setTitle("🌐 أي موقع؟")
                            .setItems(Sites.names(), (d, w) -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_OPEN, Sites.ALL[w].home)))
                            .show();
                })));
        col.addView(row(
                button(this, "🔄 حدّث الكل", WHITE, INK, v -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_REFRESH_ALL, true))),
                button(this, "⚙️ الإعدادات", WHITE, INK, v -> settings())));
        col.addView(row(
                button(this, "🛒 دوّر بايعين", GOLD, INK, v -> startActivity(new Intent(this, BuyActivity.class))),
                button(this, "🧮 عمولة حراج", WHITE, INK, v -> fees())));
        col.addView(row(
                button(this, "⬆️ تحديث التطبيق", WHITE, INK, v -> updateNow()),
                button(this, "ℹ️ نسختك " + Updater.myName(this), PALE, MUTED, v -> updateNow())));

        // 🔑 signed in on each site?
        loginLine = tv(this, Logins.line(this), 13, INK, false);
        loginLine.setPadding(dp(this, 4), dp(this, 10), dp(this, 4), dp(this, 2));
        loginLine.setOnClickListener(v -> logins());
        col.addView(loginLine);
        probeHost = col;
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);

        TextView by = tv(this, "برمجة وتصميم أحمد الزهراني", 11, MUTED, false);
        by.setGravity(Gravity.CENTER);
        by.setPadding(0, dp(this, 20), 0, 0);
        col.addView(by, new LinearLayout.LayoutParams(-1, -2));

        setContentView(sv);
        Reminder.schedule(this);
    }

    @Override protected void onResume() {
        super.onResume();
        if (loginLine != null) loginLine.setText(Logins.line(this));
        // 🔑 no hidden check on every visit any more (it loaded a whole Haraj page behind and taps waited): «🔄 افحص الحين» only
        Drops.check(this);
        fillList();
        Updater.check(this, (code, name) -> {
            if (code > Updater.myCode(this)) { latest = code; latestName = name; fillList(); }
        });
    }

    /** «⬆️ تحديث التطبيق»: newer → download and install; else say so. */
    private void updateNow() {
        android.widget.Toast.makeText(this, "🔎 يشيك على آخر نسخة…", android.widget.Toast.LENGTH_SHORT).show();
        Updater.check(this, (code, name) -> {
            if (code == 0) { android.widget.Toast.makeText(this, "ما قدرت أشيك — تأكد من النت", android.widget.Toast.LENGTH_LONG).show(); return; }
            if (code <= Updater.myCode(this)) { android.widget.Toast.makeText(this, "✅ عندك آخر نسخة (" + Updater.myName(this) + ")", android.widget.Toast.LENGTH_LONG).show(); return; }
            new AlertDialog.Builder(this).setTitle("⬆️ نسخة " + (name.isEmpty() ? "جديدة" : name) + " جاهزة")
                    .setMessage("نسختك " + Updater.myName(this) + ". أنزّل الجديدة وأفتح لك التثبيت؟\n\nإعلاناتك وخطواتك المحفوظة تبقى زي ما هي.")
                    .setPositiveButton("حدّث", (d, w) -> Updater.install(this))
                    .setNegativeButton("بعدين", null).show();
        });
    }

    private TextView loginLine;
    private LinearLayout probeHost;

    private void checkLogins() {
        if (probeHost == null) return;
        loginLine.setText(Logins.line(this) + "  ⏳");
        Logins.check(this, probeHost, () -> loginLine.setText(Logins.line(this) + "  ⏳"), () -> loginLine.setText(Logins.line(this)));
    }

    /** 🔑 each site's sign-in: tap one to open it, or to say yourself «I'm in» / «I'm out». */
    private void logins() {
        String[] n = new String[Sites.ALL.length];
        for (int i = 0; i < n.length; i++) {
            int v = Prefs.login(this, Sites.ALL[i].key);
            n[i] = Logins.mark(v) + " " + Sites.ALL[i].name + (v == 1 ? ": داخل" : v == 0 ? ": مو داخل" : ": ما قدرت أتأكد");
        }
        new AlertDialog.Builder(this).setTitle("🔑 الدخول")
                .setItems(n, (d, w) -> {
                    Sites.Site st = Sites.ALL[w];
                    new AlertDialog.Builder(this).setTitle("🔑 " + st.name)
                            .setItems(new String[]{"🌐 افتحه وسجّل دخولك", "✅ أنا داخل", "🔴 أنا طالع"}, (x, y) -> {
                                if (y == 0) startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_OPEN, st.home));
                                else { Prefs.login(this, st.key, y == 1 ? 1 : 0); loginLine.setText(Logins.line(this)); }
                            }).show();
                })
                .setPositiveButton("🔄 افحص الحين", (d, w) -> checkLogins())
                .setNegativeButton("تمام", null).show();
    }

    /** 3.8: no teaching: the saved steps go (once), and no ad points at them. The pledge setting he had stays. */
    private void forgetSteps() {
        android.content.SharedPreferences sp = getSharedPreferences("nasher_once", MODE_PRIVATE);
        if (sp.getBoolean("noSteps", false)) return;
        // a phone that published with steps kept ticking the pledge by default: say so before the steps go
        if (!getSharedPreferences("prefs", MODE_PRIVATE).contains("pledgeOk")) Prefs.pledgeOk(this, Prefs.pledgeOk(this));
        for (String n : Recipes.names(this)) Recipes.delete(this, n);
        for (Ad a : Ad.all(this)) if (a.recipe != null && !a.recipe.isEmpty()) { a.recipe = ""; a.save(this); }
        sp.edit().putBoolean("noSteps", true).apply();
    }

    /** 3.0 is Haraj only: what 2.6–2.9 kept for the other sites goes (once). */
    private void forgetGoneSites() {
        android.content.SharedPreferences sp = getSharedPreferences("nasher_once", MODE_PRIVATE);
        if (sp.getBoolean("goneSites", false)) return;
        for (String n : Recipes.names(this)) for (String g : Sites.GONE) if (n.startsWith(g)) Recipes.delete(this, n);
        for (Ad a : Ad.all(this)) if (a.sites.length() > 0 || a.siteSteps.length() > 0) { a.sites = new org.json.JSONObject(); a.siteSteps = new org.json.JSONObject(); a.save(this); }
        sp.edit().putBoolean("goneSites", true).apply();
    }

    private LinearLayout row(View a, View b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(this, 8), 0, 0);
        r.setLayoutParams(rp);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
        p1.setMargins(dp(this, 4), 0, dp(this, 4), 0);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
        p2.setMargins(dp(this, 4), 0, dp(this, 4), 0);
        r.addView(a, p1);
        r.addView(b, p2);
        return r;
    }

    private void fillList() {
        list.removeAllViews();
        if (latest > Updater.myCode(this)) {
            LinearLayout up = card(this);
            up.setBackground(round(this, GOLD, 16));
            up.addView(tv(this, "⬆️ نسخة " + (latestName.isEmpty() ? "جديدة" : latestName) + " جاهزة — اضغط هنا للتحديث", 15, INK, true));
            up.setOnClickListener(v -> Updater.install(this));
            list.addView(up);
        }
        List<Ad> ads = Ad.all(this);
        int live = 0, sold = 0;
        for (Ad a : ads) { if (a.posted() && a.hasUrl()) live++; if (a.sold()) sold++; }
        String sum = ads.isEmpty() ? "ما عندك إعلانات للحين. اضغط «➕ إعلان جديد»."
                : "📊 " + ads.size() + " إعلان · 🟢 " + live + " منشور · ✅ " + sold + " مباع";
        int dueN = 0;
        for (Ad a : Ad.live(this)) if (a.dueNow()) dueN++;
        if (live > 0) sum += "\n🔄 مستحق التحديث الحين: " + dueN + " من " + live;
        if (Prefs.roundsOn(this)) {
            StringBuilder t = new StringBuilder();
            for (int r = 0; r < Prefs.rounds(this); r++) t.append(r == 0 ? "" : " · ").append(Prefs.roundTime(this, r));
            sum += "\n⏰ دورات التحديث: " + t + (Reminder.selfRunOk(this) ? " (لحالها)" : " (بتنبيه)");
        }
        List<Ad> q = Ad.queue(this);
        if (!q.isEmpty()) sum += "\n📅 الطابور: " + q.size() + " إعلان · الجاي " + when(Reminder.nextPublishTime(this));
        long last = Prefs.lastRefreshAll(this);
        if (last > 0) sum += "\n🔄 آخر تحديث للكل: " + ago(last);
        TextView s = tv(this, sum, 13, MUTED, false);
        s.setPadding(dp(this, 8), dp(this, 14), dp(this, 8), dp(this, 4));
        list.addView(s);

        for (Ad a : ads) {
            LinearLayout card = card(this);
            card.setOnClickListener(v -> startActivity(new Intent(this, AdActivity.class).putExtra("id", a.id)));
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            if (!a.photos.isEmpty()) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Thumbs.show(iv, a.photos.get(0), dp(this, 64));
                iv.setBackground(round(this, PALE, 10));
                iv.setClipToOutline(true);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56));
                ip.setMarginEnd(dp(this, 10));
                top.addView(iv, ip);
            }
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(tv(this, a.title.isEmpty() ? "(بدون عنوان)" : a.title, 15, INK, true));
            String line = a.statusText() + (a.price.isEmpty() ? "" : " · " + a.price + " ريال") + (a.photos.isEmpty() ? "" : " · 🖼 " + a.photos.size())
                    + (a.statsLine().isEmpty() || a.sold() ? "" : "\n" + a.statsLine());
            if (a.posted() && a.hasUrl()) {
                line += "\n" + a.dueText();
                if (Prefs.roundsOn(this) && a.slotIn(this) >= 0) line += " · دورته " + Prefs.roundTime(this, a.slotIn(this));
                if (a.refreshedAt > 0) line += "\n🔄 آخر تحديث: " + ago(a.refreshedAt);
            }
            if (a.queued()) {
                int at = 0;
                for (int k = 0; k < q.size(); k++) if (q.get(k).id == a.id) at = k;
                line += "\n📅 رقم " + (at + 1) + " في الطابور" + (at == 0 ? " · " + when(Reminder.nextPublishTime(this)) : "")
                        + (Recipes.get(this, a.recipe) == null ? "\n⚠️ ما له خطوات نشر" : "");
            }
            txt.addView(tv(this, line, 12, a.sold() ? OK : MUTED, false));
            top.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(top);
            list.addView(card);
        }
    }

    /** «اليوم 10:00» / «بكرة 10:00» / the date. */
    static String when(long t) {
        java.util.Calendar now = java.util.Calendar.getInstance(), c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        String hm = String.format(java.util.Locale.US, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
        int d = c.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR)
                + 365 * (c.get(java.util.Calendar.YEAR) - now.get(java.util.Calendar.YEAR));
        if (d <= 0) return "اليوم " + hm;
        if (d == 1) return "بكرة " + hm;
        return String.format(java.util.Locale.US, "%d/%d %s", c.get(java.util.Calendar.DAY_OF_MONTH), c.get(java.util.Calendar.MONTH) + 1, hm);
    }

    static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "الحين";
        if (m < 60) return "قبل " + m + " دقيقة";
        long h = m / 60;
        if (h < 24) return "قبل " + h + " ساعة";
        return "قبل " + (h / 24) + " يوم";
    }

    private Bitmap thumb(String path) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 8;
        return BitmapFactory.decodeFile(path, o);
    }

    /** The learnt steps: see them, delete one. */
    private void manageSteps() {
        java.util.List<String> names = Recipes.names(this);
        if (names.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("🧭 خطوات النشر")
                    .setMessage("ما فيه خطوات محفوظة للحين.\n\nافتح إعلان ← «🚀 انشر في حراج» ← «🎓 علّمني خطوات جديدة»، وانشره بنفسك مرة وحدة.")
                    .setPositiveButton("تمام", null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("🧭 خطوات النشر")
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    String n = names.get(w);
                    new AlertDialog.Builder(this).setTitle("🧭 " + n)
                            .setMessage(Recipes.describe(Recipes.get(this, n)))
                            .setPositiveButton("تمام", null)
                            .setNegativeButton("🗑 احذفها", (x, y) -> { Recipes.delete(this, n); fillList(); })
                            .show();
                })
                .setNegativeButton("إغلاق", null).show();
    }

    /** The number of rounds changed: share the ads out again, evenly. */
    private void spreadRounds() {
        int n = Prefs.rounds(this), i = 0;
        List<Ad> live = Ad.live(this);
        live.sort((x, y) -> Long.compare(x.due(), y.due()));
        for (Ad a : live) { a.slot = i++ % n; a.save(this); }
    }

    // ------------------------------------------------------------------ 🧮 Haraj's 1%

    private void fees() {
        List<Ad> due = new java.util.ArrayList<>(), paid = new java.util.ArrayList<>();
        for (Ad a : Ad.all(this)) if (a.sold()) (a.feePaid ? paid : due).add(a);
        double total = 0;
        StringBuilder b = new StringBuilder();
        for (Ad a : due) {
            double f = Drops.fee(a);
            total += f;
            long p = Drops.money(a.soldPrice.isEmpty() ? a.price : a.soldPrice);
            b.append("• ").append(a.title).append("\n   ")
                    .append(p > 0 ? String.format(java.util.Locale.US, "بعته بـ %,d ← العمولة %,.2f ريال", p, f) : "ما كتبت بكم بعته")
                    .append("\n");
        }
        final double sum = total;
        String head = due.isEmpty() ? "ما عليك عمولة ✅" : String.format(java.util.Locale.US, "عليك %,.2f ريال من %d بيعة", total, due.size());
        String foot = "\n\nعمولة حراج ١٪ من سعر البيع، وتدفعها خلال ١٠ أيام من استلام كامل المبلغ (حسب تعهد حراج). والعقار ما عليه عمولة."
                + (total > 0 && total < 20 ? "\nحراج يقول: إذا أقل من ٢٠ ريال تبرّع فيها لجمعية خيرية رسمية بالنيابة عن حراج." : "")
                + (paid.isEmpty() ? "" : "\n\n✅ مدفوعة من قبل: " + paid.size());
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("🧮 " + head)
                .setMessage((b.length() == 0 ? "علّم الإعلان «✅ انباع» واكتب بكم بعته، وأحسب لك العمولة هنا." : b.toString().trim()) + foot)
                .setPositiveButton("تمام", null);
        if (!due.isEmpty()) {
            String pay = "https://haraj.com.sa/commission.php";
            for (Ad a : due) if (a.feeUrl.startsWith("http")) { pay = a.feeUrl; break; } // its own «دفع الرسوم» link
            final String payUrl = pay;
            d.setNeutralButton("💳 ادفع في حراج", (x, w) -> startActivity(new Intent(this, HarajActivity.class).putExtra(HarajActivity.EXTRA_OPEN, payUrl)));
            d.setNegativeButton("✅ دفعتها", (x, w) -> new AlertDialog.Builder(this).setTitle("✅ دفعت العمولة؟")
                    .setMessage(String.format(java.util.Locale.US, "أعلّم %d بيعة إنها مدفوعة (%,.2f ريال)؟", due.size(), sum))
                    .setPositiveButton("إيه دفعتها", (y, z) -> { for (Ad a : due) { a.feePaid = true; a.save(this); } Toast.makeText(this, "✅ علّمتها مدفوعة", Toast.LENGTH_SHORT).show(); })
                    .setNegativeButton("لا", null).show());
        }
        d.show();
    }

    private void settings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);
        box.addView(tv(this, "مدينتك (تنكتب في كل إعلان)", 12, MUTED, false));
        EditText city = input(this, Prefs.city(this), "مثل: الرياض", false);
        box.addView(city);
        box.addView(tv(this, "\nآخر سطر في كل إعلان", 12, MUTED, false));
        EditText sig = input(this, Prefs.signature(this), "مثل: للتواصل على الخاص", true);
        sig.setMinLines(2);
        box.addView(sig);
        box.addView(tv(this, "\nكم ثانية بين إعلان وإعلان وقت التحديث", 12, MUTED, false));
        EditText gap = input(this, String.valueOf(Prefs.gap(this)), "25", false);
        gap.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(gap);
        // 🔄 the refresh rounds
        box.addView(tv(this, "\n🔄 التحديث الموزّع على اليوم", 14, INK, true));
        box.addView(tv(this, "حراج يقبل تحديث واحد لكل إعلان كل 24 ساعة. كل إعلان ياخذ دورة من دورات اليوم، فيكون عندك إعلان فوق في كل وقت.", 12, MUTED, false));
        Switch on = new Switch(this);
        on.setText("شغّل دورات التحديث");
        on.setChecked(Prefs.roundsOn(this));
        on.setPadding(0, dp(this, 8), 0, 0);
        box.addView(on);
        final int[] rf = {Prefs.rounds(this), Prefs.fromHour(this), Prefs.toHour(this)};
        TextView rounds = button(this, "", PALE, INK, null);
        TextView span = button(this, "", PALE, INK, null);
        Runnable show = () -> {
            rounds.setText("عدد الدورات في اليوم: " + rf[0]);
            span.setText(String.format(java.util.Locale.US, "من الساعة %02d:00 إلى %02d:00", rf[1], rf[2]));
        };
        show.run();
        rounds.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("كم دورة في اليوم؟")
                .setItems(new String[]{"1", "2", "3", "4", "5", "6"}, (d, w) -> { rf[0] = w + 1; show.run(); }).show());
        span.setOnClickListener(v -> new TimePickerDialog(this, (tp, h, m) -> {
            rf[1] = h;
            new TimePickerDialog(this, (tp2, h2, m2) -> { rf[2] = Math.max(h2, Math.min(23, rf[1] + 1)); show.run(); }, rf[2], 0, false).show();
            show.run();
            Toast.makeText(this, "وبعدها: آخر ساعة", Toast.LENGTH_SHORT).show();
        }, rf[1], 0, false).show());
        box.addView(rounds, full(this, 42, 6));
        box.addView(span, full(this, 42, 6));
        Switch self = new Switch(this);
        self.setText("🤖 يشتغل لحاله (يفتح حراج بنفسه ويحدّث وينشر)");
        self.setChecked(Prefs.selfRun(this));
        self.setPadding(0, dp(this, 10), 0, 0);
        box.addView(self);
        box.addView(tv(this, "إذا طفّيته: يجيك تنبيه وقت كل دورة، وتضغطه فيشتغل وأنت تشوف.", 12, MUTED, false));
        // 📅 the publish queue
        box.addView(tv(this, "\n📅 طابور النشر", 14, INK, true));
        box.addView(tv(this, "إعلان جديد واحد كل 24 ساعة من الطابور، ناشر يعبّي نموذج حراج بنفسه، وبدون ما يسألك «أنشر؟».", 12, MUTED, false));
        final int[] ph = {Prefs.pubHour(this)};
        TextView pub = button(this, String.format(java.util.Locale.US, "ساعة النشر: %02d:00", ph[0]), PALE, INK, null);
        pub.setOnClickListener(v -> new TimePickerDialog(this, (tp, h, m) -> {
            ph[0] = h;
            pub.setText(String.format(java.util.Locale.US, "ساعة النشر: %02d:00", h));
        }, ph[0], 0, false).show());
        box.addView(pub, full(this, 42, 6));
        box.addView(tv(this, " ", 6, MUTED, false));
        Switch auto = new Switch(this);
        auto.setText("🚀 انشر بدون ما تسألني «أنشر؟»");
        auto.setChecked(Prefs.autoPublish(this));
        auto.setPadding(0, dp(this, 16), 0, 0);
        box.addView(auto);
        // 💸 suggest a lower price (never by itself)
        box.addView(tv(this, "\n💸 اقترح تخفيض", 14, INK, true));
        box.addView(tv(this, "إذا الإعلان ما انباع بعد المدة، يجيك تنبيه «أنزّل السعر؟» وأنت تختار ✅ وافق أو ❌ لا. ما يغيّر شي بدون موافقتك، وما ينزل تحت «أقل سعر» اللي تكتبه في الإعلان.", 12, MUTED, false));
        Switch drop = new Switch(this);
        drop.setText("💸 شغّل اقتراح التخفيض");
        drop.setChecked(Prefs.dropOn(this));
        drop.setPadding(0, dp(this, 8), 0, 0);
        box.addView(drop);
        final int[] df = {Prefs.dropDays(this), Prefs.dropPct(this)};
        TextView dd = button(this, "", PALE, INK, null), dpc = button(this, "", PALE, INK, null);
        Runnable showDrop = () -> { dd.setText("بعد كم يوم بدون بيع: " + df[0]); dpc.setText("كم أنزّل كل مرة: " + df[1] + "٪"); };
        showDrop.run();
        dd.setOnClickListener(v -> {
            final int[] o = {3, 5, 7, 10, 14, 21, 30};
            String[] n = new String[o.length];
            for (int i = 0; i < o.length; i++) n[i] = o[i] + " يوم";
            new AlertDialog.Builder(this).setTitle("بعد كم يوم؟").setItems(n, (d, w) -> { df[0] = o[w]; showDrop.run(); }).show();
        });
        dpc.setOnClickListener(v -> {
            final int[] o = {2, 3, 5, 7, 10, 15};
            String[] n = new String[o.length];
            for (int i = 0; i < o.length; i++) n[i] = o[i] + "٪";
            new AlertDialog.Builder(this).setTitle("كم النسبة؟").setItems(n, (d, w) -> { df[1] = o[w]; showDrop.run(); }).show();
        });
        box.addView(dd, full(this, 42, 6));
        box.addView(dpc, full(this, 42, 6));
        // ✅ Haraj's pledge (1% fee, true information): his own promise — Nasher ticks it only if he says so here
        box.addView(tv(this, "\n✅ تعهد حراج", 14, INK, true));
        box.addView(tv(this, "حراج يطلب قبل كل إعلان تتعهد وتقسم بالله إنك تدفع رسوم ١٪ إذا انباع عن طريقه، وإن المعلومات صحيحة. إذا شغّلت هذا، ناشر يعلّم التعهد بدالك. وإذا طفّيته، تعلّمه أنت بيدك.", 12, MUTED, false));
        Switch pledge = new Switch(this);
        pledge.setText("✅ أوافق على التعهد، علّمه عني تلقائياً");
        pledge.setChecked(Prefs.pledgeOk(this));
        box.addView(pledge);
        // 🛰️ «وضع Claude» (temporary)
        box.addView(tv(this, "\n🛰️ وضع Claude (مؤقت)", 14, INK, true));
        box.addView(tv(this, "مفتاح GitHub: يخلي Claude يتحكم بمتصفح ناشر عن بعد عشان يتعلم صفحات حراج. يبقى في جوالك بس. تشغّله من زر «🛰️ شغّل وضع Claude» في المتصفح. امسحه بعد التجربة.", 12, MUTED, false));
        EditText gh = input(this, Prefs.ghToken(this), "github_pat_…", false);
        gh.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(gh);
        Switch trust = new Switch(this);
        trust.setText("🛰️ لا تسألني، وافق على كل ضغطات Claude");
        trust.setChecked(Prefs.rcTrust(this));
        box.addView(trust);
        // 3.8: no saved steps to manage (teaching is gone)
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("⚙️ الإعدادات")
                .setView(sv)
                .setPositiveButton("حفظ", (d, w) -> {
                    Prefs.city(this, city.getText().toString());
                    Prefs.signature(this, sig.getText().toString());
                    try { Prefs.gap(this, Integer.parseInt(gap.getText().toString().trim())); } catch (Exception ignored) {}
                    int oldRounds = Prefs.rounds(this);
                    Prefs.rounds(this, on.isChecked(), rf[0], rf[1], rf[2], self.isChecked());
                    if (oldRounds != rf[0]) spreadRounds();
                    Prefs.pubHour(this, ph[0]);
                    Prefs.autoPublish(this, auto.isChecked());
                    Prefs.drop(this, drop.isChecked(), df[0], df[1]);
                    Prefs.ghToken(this, gh.getText().toString());
                    Prefs.pledgeOk(this, pledge.isChecked());
                    Prefs.rcTrust(this, trust.isChecked());
                    if (self.isChecked() && Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
                        new AlertDialog.Builder(this).setTitle("🤖 يشتغل لحاله")
                                .setMessage("عشان يفتح حراج بنفسه وقت الدورة، أندرويد يطلب إذن «الظهور فوق التطبيقات» لـ«ناشر».\n\nفعّله في الصفحة الجاية، وارجع.")
                                .setPositiveButton("افتح الإذن", (x, y) -> {
                                    try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                                })
                                .setNegativeButton("بعدين", null).show();
                    }
                    if ((on.isChecked() || drop.isChecked() || !Ad.queue(this).isEmpty()) && Build.VERSION.SDK_INT >= 33
                            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    Reminder.schedule(this);
                    fillList();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
