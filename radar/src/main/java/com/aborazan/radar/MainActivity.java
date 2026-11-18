package com.aborazan.radar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.aborazan.radar.Ui.*;

/** رادار السوق: import WhatsApp group exports, see what the oud market is doing, export it all in one file. */
public class MainActivity extends Activity {
    private static final String[] TABS = {"الجروبات", "التحليل", "تصدير"};
    private static final int[] DAYS = {2, 3, 7, 30, 0};
    private static final String[] DAY_NAMES = {"يومين", "3 أيام", "أسبوع", "شهر", "الكل"};
    private static int days = 3, tab = 0;

    private FrameLayout body;
    private TextView subtitle;
    private final Button[] tabs = new Button[TABS.length];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(GREEN);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(GREEN);
        head.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 8));
        head.addView(tv(this, "📡 رادار السوق", 26, 0xFFF3E9D2, true));
        subtitle = tv(this, "", 13, 0xFFCFC5AE, false);
        head.addView(subtitle);
        root.addView(head);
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
        if (!handleShare(getIntent())) render();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleShare(i);
    }

    // =================================================================== import (shared from WhatsApp)

    private boolean handleShare(Intent i) {
        if (i == null) return false;
        ArrayList<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) uris.addAll(l);
        }
        if (uris.isEmpty()) return false;
        i.setAction(null);
        String subject = i.getStringExtra(Intent.EXTRA_SUBJECT);
        tab = 0;
        busy("أقرأ المحادثة…");
        bg.execute(() -> {
            StringBuilder msg = new StringBuilder();
            for (Uri u : uris) {
                try {
                    String[] r = Chats.importUri(this, u, uris.size() == 1 ? subject : null);
                    msg.append("✅ ").append(r[0]).append(" — ").append(r[1]).append(" رسالة\n");
                } catch (Exception e) {
                    msg.append("⚠️ ").append(e.getMessage()).append('\n');
                }
            }
            ui.post(() -> {
                render();
                new AlertDialog.Builder(this).setTitle("انضاف للرادار").setMessage(msg.toString().trim()
                        + "\n\nكمّل صدّر باقي الجروبات بنفس الطريقة.").setPositiveButton("زين", null).show();
            });
        });
        return true;
    }

    // =================================================================== screens

    private void render() {
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setBackground(round(this, i == tab ? GOLD : GREEN2, 12));
            tabs[i].setTextColor(i == tab ? INK : 0xFFF3E9D2);
        }
        busy("أجهّز…");
        final int t = tab, d = days;
        bg.execute(() -> {
            List<Chats.Info> infos = Chats.infos(this);
            Analyzer.Report rep = t == 0 ? null : Analyzer.analyze(Chats.all(this), d);
            ui.post(() -> {
                if (t != tab || d != days) return;
                int total = 0;
                for (Chats.Info i : infos) total += i.count;
                subtitle.setText(infos.size() + " جروب  •  " + total + " رسالة");
                body.removeAllViews();
                if (t == 0) renderGroups(infos);
                else if (t == 1) renderAnalysis(rep);
                else renderExport(rep);
            });
        });
    }

    private void busy(String s) {
        body.removeAllViews();
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.addView(new ProgressBar(this));
        c.addView(tv(this, s, 15, MUTED, false));
        body.addView(c, new FrameLayout.LayoutParams(-1, -1));
    }

    private LinearLayout page() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return col;
    }

    private static String day(long t) { return t == 0 ? "" : new SimpleDateFormat("d/M", Locale.US).format(new Date(t)); }

    // ---------------------------------------------------------------- tab 1: groups

    private void renderGroups(List<Chats.Info> infos) {
        LinearLayout col = page();
        LinearLayout how = card(this);
        how.setBackground(round(this, 0xFFFFF4DC, 16));
        how.addView(tv(this, "📥 كيف تضيف جروب", 17, INK, true));
        how.addView(tv(this, "1) افتح الجروب في الواتساب\n2) ⋮ ← المزيد ← تصدير الدردشة\n3) بدون وسائط\n4) اختر \"رادار\" من قائمة المشاركة\n\n"
                + "إذا صدّرت نفس الجروب مرة ثانية، ينحدّث بالرسائل الجديدة.", 14, INK, false));
        col.addView(how);

        LinearLayout rb = card(this);
        rb.addView(tv(this, "📖 جروب يمنع التصدير؟", 17, INK, true));
        rb.addView(tv(this, "فقاعة القراءة: تفتح الجروب، تضغطها، وتختار الفترة، فتطلع لفوق وتقرأ الرسائل لحالها. "
                + "ما تطلع إلا لما تشغّلها من هنا، وما تشتغل في الخلفية.", 13, MUTED, false));
        ReaderService rs = ReaderService.instance;
        if (rs == null) {
            rb.addView(button(this, "فعّل فقاعة القراءة", GOLD, INK, v -> new AlertDialog.Builder(this).setTitle("تفعيل")
                    .setMessage("الإعدادات ← إمكانية الوصول ← التطبيقات المثبتة ← رادار ← شغّله.\n\n"
                            + "إذا طلع \"إعداد مقيّد\": معلومات تطبيق رادار ← ⋮ ← \"السماح بالإعدادات المقيدة\".")
                    .setPositiveButton("افتح", (x, y) -> startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .setNeutralButton("معلومات التطبيق", (x, y) -> startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null))))
                    .setNegativeButton("إلغاء", null).show()), full(this, 46, 8));
        } else if (!rs.shown()) {
            rb.addView(button(this, "أظهر فقاعة القراءة", GOLD, INK, v -> { rs.show(); render(); }), full(this, 46, 8));
        } else {
            rb.addView(button(this, "أخفِ فقاعة القراءة", GREEN2, WHITE, v -> { rs.hide(); render(); }), full(this, 46, 8));
        }
        rb.addView(button(this, "📋 الصق رسائل منسوخة", PALE, INK, v -> paste()), full(this, 44, 6));
        col.addView(rb);

        if (infos.isEmpty()) {
            TextView t = tv(this, "ما فيه جروبات للحين.", 16, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(this, 30), 0, dp(this, 30));
            col.addView(t);
            return;
        }
        for (Chats.Info i : infos) {
            LinearLayout c = card(this);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(tv(this, "👥 " + i.group, 16, INK, true));
            txt.addView(tv(this, i.count + " رسالة  •  من " + day(i.first) + " إلى " + day(i.last), 13, MUTED, false));
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            Button del = button(this, "✕", PALE, RED, v -> new AlertDialog.Builder(this).setMessage("تشيل \"" + i.group + "\" من الرادار؟")
                    .setPositiveButton("شيله", (x, y) -> { Chats.remove(this, i.group); render(); })
                    .setNegativeButton("لا", null).show());
            row.addView(del, new LinearLayout.LayoutParams(dp(this, 44), dp(this, 40)));
            c.addView(row);
            col.addView(c);
        }
        col.addView(button(this, "🗑 امسح كل الجروبات", PALE, RED, v -> new AlertDialog.Builder(this)
                .setMessage("تمسح كل المحادثات من الرادار؟ (ما تنمسح من الواتساب)")
                .setPositiveButton("امسح", (x, y) -> { Chats.removeAll(this); render(); })
                .setNegativeButton("لا", null).show()), full(this, 44, 12));
    }

    /** Messages copied from WhatsApp (long-press → select → copy) pasted in with the group name. */
    private void paste() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(this, 18), dp(this, 8), dp(this, 18), 0);
        android.widget.EditText g = input(this, "", "اسم الجروب", false);
        android.widget.EditText t = input(this, "", "الصق الرسائل هنا", true);
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0 && cm.getPrimaryClip().getItemAt(0).getText() != null)
            t.setText(cm.getPrimaryClip().getItemAt(0).getText());
        box.addView(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(this, 8);
        box.addView(t, p);
        new AlertDialog.Builder(this).setTitle("📋 الصق رسائل").setView(box)
                .setPositiveButton("أضف", (x, y) -> {
                    String name = g.getText().toString().trim();
                    if (name.isEmpty()) { Toast.makeText(this, "اكتب اسم الجروب", Toast.LENGTH_LONG).show(); return; }
                    try {
                        int n = Chats.addText(this, name, t.getText().toString());
                        Toast.makeText(this, "انضاف " + n + " رسالة ✅", Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    render();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tab == 0 && body != null && body.getChildCount() > 0) render();
    }

    // ---------------------------------------------------------------- tab 2: analysis

    private void periodChips(LinearLayout col) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, 0, 0, dp(this, 6));
        for (int i = 0; i < DAYS.length; i++) {
            final int d = DAYS[i];
            Button b = button(this, DAY_NAMES[i], d == days ? GOLD : PALE, INK, v -> { days = d; render(); });
            b.setTextSize(13);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 38), 1);
            p.setMargins(dp(this, 2), 0, dp(this, 2), 0);
            r.addView(b, p);
        }
        col.addView(r);
    }

    private String periodName() {
        for (int i = 0; i < DAYS.length; i++) if (DAYS[i] == days) return days == 0 ? "كل الرسائل" : "آخر " + DAY_NAMES[i];
        return "";
    }

    private void renderAnalysis(Analyzer.Report r) {
        LinearLayout col = page();
        periodChips(col);
        if (r == null || r.messages == 0) {
            TextView t = tv(this, "ما فيه رسائل. أضف جروبات من صفحة \"الجروبات\".", 16, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(this, 40), 0, 0);
            col.addView(t);
            return;
        }
        col.addView(tv(this, periodName() + " (" + day(r.from) + " – " + day(r.to) + ")  •  " + r.groups + " جروب", 13, MUTED, false));
        String[][] tiles = {{String.valueOf(r.messages), "رسالة"}, {String.valueOf(r.offers), "عرض بيع"},
                {String.valueOf(r.requests), "طلب شراء"}, {String.valueOf(r.sold), "تم البيع"}};
        for (int i = 0; i < tiles.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            for (int k = i; k < i + 2; k++) {
                LinearLayout t = new LinearLayout(this);
                t.setOrientation(LinearLayout.VERTICAL);
                t.setGravity(Gravity.CENTER);
                t.setBackground(round(this, k == 0 ? GREEN : WHITE, 16));
                t.setPadding(dp(this, 8), dp(this, 12), dp(this, 8), dp(this, 12));
                TextView big = tv(this, tiles[k][0], 28, k == 0 ? GOLD : GREEN, true);
                big.setGravity(Gravity.CENTER);
                TextView lab = tv(this, tiles[k][1], 13, k == 0 ? 0xFFF3E9D2 : MUTED, false);
                lab.setGravity(Gravity.CENTER);
                t.addView(big);
                t.addView(lab);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
                p.setMargins(dp(this, 4), dp(this, 4), dp(this, 4), dp(this, 4));
                row.addView(t, p);
            }
            col.addView(row);
        }
        bars(col, "🌳 أكثر الغابات المعروضة", "من " + r.offers + " عرض", r.originsOffered, r.offers);
        bars(col, "🛒 أكثر الغابات المطلوبة", "من " + r.requests + " طلب", r.originsWanted, r.requests);
        bars(col, "📦 نوع البضاعة المعروضة", "", r.types, r.offers);
        if (!r.prices.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, "💰 الأسعار (ريال)", 17, INK, true));
            c.addView(tv(this, "من العروض اللي فيها سعر ووحدة واضحة وغابة وحدة", 12, MUTED, false));
            for (String[] p : r.prices) {
                LinearLayout line = new LinearLayout(this);
                line.setOrientation(LinearLayout.VERTICAL);
                line.setPadding(0, dp(this, 8), 0, 0);
                line.addView(tv(this, p[0] + " — " + p[1], 15, INK, true));
                line.addView(tv(this, "متوسط " + p[2] + "  •  من " + p[3] + " إلى " + p[4] + "  •  " + p[5] + " عرض", 14, GREEN, false));
                c.addView(line);
            }
            col.addView(c);
        }
        bars(col, "👤 أنشط التجار (عدد العروض)", "", r.sellers, 0);
        bars(col, "👥 أنشط الجروبات (عدد الرسائل)", "", r.byGroup, 0);
        bars(col, "🕐 أوقات نشر العروض", "", r.hours, 0);
        bars(col, "🔁 أكثر العروض تكراراً", "نفس التاجر نزّل نفس العرض أكثر من مرة", r.reposted, 0);
        if (!r.soldTexts.isEmpty()) {
            LinearLayout c = card(this);
            c.addView(tv(this, "✅ رسائل \"تم البيع\"", 17, INK, true));
            for (String s : r.soldTexts) {
                TextView t = tv(this, "• " + s, 13, MUTED, false);
                t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                t.setPadding(0, dp(this, 4), 0, 0);
                c.addView(t);
            }
            col.addView(c);
        }
        LinearLayout note = card(this);
        note.setBackground(round(this, 0xFFFFF4DC, 16));
        note.addView(tv(this, "💡 هذي أرقام بالعدّ (كلمات)، مو فهم. للتحليل العميق: صفحة \"تصدير\" ← صدّر الملف وأرسله لـClaude.", 13, INK, false));
        col.addView(note);
    }

    private void bars(LinearLayout col, String title, String note, Map<String, Integer> m, int total) {
        if (m.isEmpty()) return;
        LinearLayout c = card(this);
        c.addView(tv(this, title, 17, INK, true));
        if (!note.isEmpty()) c.addView(tv(this, note, 12, MUTED, false));
        int max = 1;
        for (int v : m.values()) max = Math.max(max, v);
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            LinearLayout line = new LinearLayout(this);
            line.setPadding(0, dp(this, 6), 0, 0);
            TextView lab = tv(this, e.getKey(), 14, INK, false);
            lab.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            line.addView(lab, new LinearLayout.LayoutParams(0, -2, 1));
            String v = String.valueOf(e.getValue());
            if (total > 0) v += "  (" + Math.round(100.0 * e.getValue() / total) + "٪)";
            line.addView(tv(this, v, 14, GREEN, true));
            c.addView(line);
            LinearLayout bar = new LinearLayout(this);
            bar.setBackground(round(this, PALE, 4));
            View fill = new View(this);
            fill.setBackground(round(this, GOLD, 4));
            bar.addView(fill, new LinearLayout.LayoutParams(0, dp(this, 8), e.getValue()));
            bar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(this, 8), max - e.getValue()));
            c.addView(bar, new LinearLayout.LayoutParams(-1, dp(this, 8)));
        }
        col.addView(c);
    }

    // ---------------------------------------------------------------- tab 3: export

    private void renderExport(Analyzer.Report r) {
        LinearLayout col = page();
        periodChips(col);
        int n = r == null ? 0 : r.messages;
        LinearLayout c = card(this);
        c.addView(tv(this, "📤 صدّر كل الجروبات في ملف واحد", 17, INK, true));
        c.addView(tv(this, periodName() + "  •  " + n + " رسالة\n\nملف CSV فيه كل رسالة في سطر: الجروب، التاريخ، الوقت، المرسل، "
                + "النوع (عرض/طلب)، الغابة، نوع البضاعة، السعر، النص. ينحفظ في التنزيلات ← Radar، "
                + "وترسله لـClaude عشان يعطيك تحليل عميق.", 14, MUTED, false));
        c.addView(button(this, "📤 صدّر وشارك الملف", GOLD, INK, v -> { if (r != null && n > 0) exportCsv(r); }), full(this, 50, 10));
        col.addView(c);

        LinearLayout c2 = card(this);
        c2.addView(tv(this, "📋 تقرير مختصر", 17, INK, true));
        c2.addView(tv(this, "نفس أرقام صفحة التحليل كنص، تنسخه أو ترسله.", 14, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(this, 10), 0, 0);
        row.addView(button(this, "📋 انسخ", PALE, INK, v -> {
            if (r == null || n == 0) return;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("رادار", Analyzer.text(r, periodName())));
            Toast.makeText(this, "انسخ ✅", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, dp(this, 46), 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(this, 46), 1);
        sp.setMarginStart(dp(this, 6));
        row.addView(button(this, "📤 شارك", GREEN2, WHITE, v -> {
            if (r == null || n == 0) return;
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Analyzer.text(r, periodName())), "شارك التقرير"));
        }), sp);
        c2.addView(row);
        col.addView(c2);
    }

    private static String csv(String s) {
        if (s == null) s = "";
        return "\"" + s.replace("\"", "\"\"").replace("\r", " ") + "\"";
    }

    private void exportCsv(Analyzer.Report r) {
        busy("أجهّز الملف…");
        final String period = periodName();
        bg.execute(() -> {
            try {
                StringBuilder b = new StringBuilder("﻿");
                b.append("الجروب,التاريخ,الوقت,المرسل,النوع,الغابة,البضاعة,تم البيع,السعر,الوحدة,النص\n");
                SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.US), t = new SimpleDateFormat("HH:mm", Locale.US);
                ArrayList<Analyzer.Row> rows = new ArrayList<>(r.rows);
                rows.sort((x, y) -> Long.compare(x.msg.time, y.msg.time));
                for (Analyzer.Row row : rows) {
                    Date dt = new Date(row.msg.time);
                    b.append(csv(row.msg.group)).append(',').append(csv(d.format(dt))).append(',').append(csv(t.format(dt))).append(',')
                            .append(csv(row.msg.sender)).append(',').append(csv(row.kind)).append(',')
                            .append(csv(String.join(" / ", row.origins))).append(',').append(csv(String.join(" / ", row.types))).append(',')
                            .append(csv(row.sold ? "نعم" : "")).append(',')
                            .append(csv(row.price == null ? "" : Analyzer.fmt(row.price.value))).append(',')
                            .append(csv(row.price == null ? "" : row.price.unit)).append(',')
                            .append(csv(row.msg.text)).append('\n');
                }
                String name = "radar-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".csv";
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/Radar");
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new Exception("ما قدرت أسوي الملف");
                try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(b.toString().getBytes(StandardCharsets.UTF_8)); }
                ui.post(() -> {
                    render();
                    Intent s = new Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, u)
                            .putExtra(Intent.EXTRA_SUBJECT, "رادار السوق — " + period)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    s.setClipData(ClipData.newRawUri("", u));
                    Toast.makeText(this, "انحفظ في التنزيلات ← Radar ✅", Toast.LENGTH_LONG).show();
                    startActivity(Intent.createChooser(s, "أرسل الملف"));
                });
            } catch (Exception e) {
                ui.post(() -> { render(); Toast.makeText(this, "ما انحفظ: " + e.getMessage(), Toast.LENGTH_LONG).show(); });
            }
        });
    }
}
