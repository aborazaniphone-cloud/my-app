package com.aborazan.myapp;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.net.Uri;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The tools sheet that opens from the bubble: quick replies, clipboard history, crop. */
class Panel {
    interface Host {
        void closePanel();
        void cropScreen();
        void insertText(String text);
    }

    private static int lastTab = 0; // 0 = replies, 1 = clipboard
    private static final Pattern PHONE = Pattern.compile("^[+0-9][0-9\\s\\-]{6,}$");

    private final Context c;
    private final WindowManager wm;
    private final Host host;

    private Root root;
    private LinearLayout card;
    private TextView status;
    private TextView tabReplies, tabClips;
    private EditText search;
    private HorizontalScrollView chipsScroll;
    private LinearLayout chips;
    private ScrollView scroll;
    private LinearLayout list;
    private LinearLayout footer;
    private View listHeader;

    private int tab = lastTab;
    private String cat = null;
    private boolean inSubView = false;
    private boolean clipChecked = false;
    private int fullHeight;

    Panel(Context c, WindowManager wm, Host host) {
        this.c = c; this.wm = wm; this.host = host;
    }

    /** Root view that turns the Back key into "go back / close". */
    private class Root extends FrameLayout {
        Root(Context ctx) { super(ctx); }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (inSubView) render(); else host.closePanel();
                }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
    }

    void show() {
        Point scr = Ui.screen(c);
        fullHeight = scr.y;

        root = new Root(c);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(0x99000000);
        root.setOnClickListener(v -> host.closePanel());
        root.setFocusableInTouchMode(true);

        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(c, Ui.CARD, 26));
        card.setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 16));
        card.setClickable(true); // don't let taps fall through to the dim background
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM);
        cp.topMargin = (int) (fullHeight * 0.26f);
        cp.leftMargin = cp.rightMargin = Ui.dp(c, 8);
        cp.bottomMargin = Ui.dp(c, 8);
        root.addView(card, cp);

        // shrink the top gap while the keyboard is open
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            int want = h < fullHeight * 0.75f ? Ui.dp(c, 30) : (int) (fullHeight * 0.26f);
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) card.getLayoutParams();
            if (p.topMargin != want) { p.topMargin = want; card.post(() -> card.setLayoutParams(p)); }
        });

        // grab handle
        View handle = new View(c);
        handle.setBackground(Ui.round(c, 0xFF3D5A4A, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(Ui.dp(c, 42), Ui.dp(c, 5));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.bottomMargin = Ui.dp(c, 10);
        card.addView(handle, hp);

        // header: title + crop + close
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Ui.text(c, "لقطة", 22, Ui.TEXT, true));
        status = Ui.text(c, "", 13, Ui.GOLD, false);
        status.setVisibility(View.GONE);
        titles.addView(status);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView crop = Ui.button(c, "✂  قص الشاشة", Ui.GOLD, Ui.DARK, v -> host.cropScreen());
        header.addView(crop);
        TextView close = Ui.button(c, "✕", Ui.SURF2, Ui.TEXT, v -> host.closePanel());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(c, 46), Ui.dp(c, 46));
        clp.setMarginStart(Ui.dp(c, 8));
        header.addView(close, clp);
        card.addView(header);

        // tabs
        LinearLayout tabs = new LinearLayout(c);
        tabs.setBackground(Ui.round(c, Ui.SURF, 16));
        tabs.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
        tabReplies = Ui.button(c, "💬  الردود الجاهزة", Ui.SURF, Ui.TEXT, v -> switchTab(0));
        tabClips = Ui.button(c, "📋  الحافظة", Ui.SURF, Ui.TEXT, v -> switchTab(1));
        tabs.addView(tabReplies, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(tabClips, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = Ui.dp(c, 12);
        card.addView(tabs, tp);

        // list header: search + category chips
        LinearLayout lh = new LinearLayout(c);
        lh.setOrientation(LinearLayout.VERTICAL);
        listHeader = lh;
        search = Ui.field(c, "🔍  بحث", false);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            public void onTextChanged(CharSequence s, int a, int b, int d) {}
            public void afterTextChanged(Editable s) { renderList(); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(c, 10);
        lh.addView(search, sp);
        chipsScroll = new HorizontalScrollView(c);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(c);
        chipsScroll.addView(chips);
        LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(-1, -2);
        chp.topMargin = Ui.dp(c, 10);
        lh.addView(chipsScroll, chp);
        card.addView(lh);

        // list
        scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 10));
        scroll.addView(list);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        footer = new LinearLayout(c);
        card.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        root.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
            if (hasFocus && !clipChecked) {
                clipChecked = true;
                if (Store.captureClipboard(c)) {
                    flash("📋 انحفظ اللي نسخته في الحافظة");
                    if (tab == 1 && !inSubView) renderList();
                }
            }
        });

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN;
        p.windowAnimations = android.R.style.Animation_InputMethod;
        wm.addView(root, p);
        root.requestFocus();
        render();
    }

    void dismiss() {
        if (root == null) return;
        hideKeyboard();
        try { wm.removeView(root); } catch (Exception ignored) {}
        root = null;
    }

    private void flash(String s) {
        status.setText(s);
        status.setVisibility(View.VISIBLE);
        status.postDelayed(() -> status.setVisibility(View.GONE), 3500);
    }

    private void hideKeyboard() {
        InputMethodManager im = c.getSystemService(InputMethodManager.class);
        if (root != null) im.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    private void switchTab(int t) {
        if (tab == t && !inSubView) return;
        tab = t; lastTab = t; cat = null;
        search.setText("");
        render();
    }

    // ---------- main lists ----------

    private void render() {
        inSubView = false;
        hideKeyboard();
        listHeader.setVisibility(View.VISIBLE);
        styleTab(tabReplies, tab == 0);
        styleTab(tabClips, tab == 1);
        chipsScroll.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        search.setHint(tab == 0 ? "🔍  ابحث في الردود" : "🔍  ابحث في المنسوخات");
        renderList();
    }

    private void styleTab(TextView t, boolean on) {
        t.setTextColor(on ? Ui.DARK : Ui.MUTED);
        t.setBackground(on ? Ui.pressable(c, Ui.GOLD, 13) : Ui.pressable(c, Ui.SURF, 13));
    }

    private void renderList() {
        if (inSubView) return;
        list.removeAllViews();
        footer.removeAllViews();
        String q = search.getText().toString().trim();
        if (tab == 0) renderReplies(q); else renderClips(q);
        scroll.scrollTo(0, 0);
    }

    private void renderReplies(String q) {
        chips.removeAllViews();
        List<String> cats = Store.categories(c);
        if (cat != null && !cats.contains(cat)) cat = null;
        addChip("الكل", cat == null, () -> { cat = null; renderList(); });
        for (String k : cats) addChip(k, k.equals(cat), () -> { cat = k; renderList(); });

        int shown = 0;
        for (Store.Reply r : Store.replies(c)) {
            if (cat != null && !cat.equals(r.cat)) continue;
            if (!q.isEmpty() && !r.title.contains(q) && !r.text.contains(q)) continue;
            String meta = r.cat == null || r.cat.isEmpty() ? null : "# " + r.cat;
            addRow(r.title, r.text, 2, meta, false,
                    () -> use(r.text),
                    () -> replyOptions(r));
            shown++;
        }
        if (shown == 0) {
            empty(q.isEmpty() ? "ما فيه ردود هنا.\nاضغط \"＋ رد جديد\" وسوّ أول رد."
                    : "ما لقيت شي بهالكلمة.");
        } else if (InsertService.instance == null) {
            hint("💡 فعّل \"الكتابة التلقائية\" من التطبيق عشان الرد ينكتب في المحادثة على طول.");
        }
        footer.addView(spaced(Ui.button(c, "＋  رد جديد", Ui.GOLD, Ui.DARK, v -> editReply(null)), true));
    }

    private void addChip(String s, boolean on, Runnable r) {
        TextView t = Ui.chip(c, s, on, v -> r.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMarginEnd(Ui.dp(c, 6));
        chips.addView(t, p);
    }

    private void renderClips(String q) {
        List<Store.Clip> all = Store.clips(c);
        List<Store.Clip> ordered = new ArrayList<>();
        for (Store.Clip k : all) if (k.pinned) ordered.add(k);
        for (Store.Clip k : all) if (!k.pinned) ordered.add(k);

        int shown = 0;
        for (Store.Clip k : ordered) {
            if (!q.isEmpty() && !k.text.contains(q)) continue;
            String kind = kind(k.text);
            String meta = (k.pinned ? "📌 مثبّت · " : "") + Ui.ago(k.time) + (kind == null ? "" : " · " + kind);
            addRow(null, k.text, 3, meta, k.pinned, () -> use(k.text), () -> clipOptions(k));
            shown++;
        }
        if (shown == 0) {
            empty(q.isEmpty()
                    ? "الحافظة فاضية.\n\nانسخ أي نص من أي تطبيق، وبعدها اضغط الفقاعة، وينحفظ هنا تلقائياً.\n\nأو حدّد النص واختر \"حفظ في لقطة\" من القائمة."
                    : "ما لقيت شي بهالكلمة.");
        }
        if (!all.isEmpty()) {
            footer.addView(spaced(Ui.button(c, "🗑  مسح غير المثبّت", Ui.SURF2, Ui.TEXT, v ->
                    options("تمسح كل المنسوخات غير المثبّتة؟",
                            new String[]{"إيه، امسح", "لا"},
                            new Runnable[]{() -> { Store.clearUnpinned(c); render(); }, this::render})), true));
        }
    }

    private String kind(String s) {
        String t = s.trim();
        if (PHONE.matcher(t).matches()) return "رقم";
        if (Patterns.WEB_URL.matcher(t).matches() && !t.contains(" ")) return "رابط";
        if (Patterns.EMAIL_ADDRESS.matcher(t).matches()) return "إيميل";
        return null;
    }

    private void addRow(String title, String body, int lines, String meta, boolean highlight,
                        Runnable onTap, Runnable onMore) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.pressable(c, highlight ? Ui.SURF2 : Ui.SURF, 16));
        row.setPadding(Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 12));
        row.setOnClickListener(v -> onTap.run());
        row.setOnLongClickListener(v -> { onMore.run(); return true; });

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        if (title != null) texts.addView(Ui.text(c, title, 16, Ui.TEXT, true));
        TextView b = Ui.text(c, body, title == null ? 15 : 14, title == null ? Ui.TEXT : Ui.MUTED, false);
        b.setMaxLines(lines);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        b.setLineSpacing(0, 1.15f);
        texts.addView(b);
        if (meta != null) {
            TextView m = Ui.text(c, meta, 12, Ui.GOLD, false);
            m.setPadding(0, Ui.dp(c, 4), 0, 0);
            texts.addView(m);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        TextView more = Ui.text(c, "⋮", 22, Ui.MUTED, true);
        more.setGravity(Gravity.CENTER);
        more.setBackground(Ui.pressable(c, 0x00000000, 20));
        more.setOnClickListener(v -> onMore.run());
        row.addView(more, new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 44)));

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = Ui.dp(c, 8);
        list.addView(row, p);
    }

    private void empty(String s) {
        TextView t = Ui.text(c, s, 15, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(Ui.dp(c, 16), Ui.dp(c, 40), Ui.dp(c, 16), Ui.dp(c, 20));
        list.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void hint(String s) {
        TextView t = Ui.text(c, s, 13, Ui.MUTED, false);
        t.setPadding(Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4), 0);
        t.setLineSpacing(0, 1.2f);
        list.addView(t);
    }

    private View spaced(View v, boolean full) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(full ? 0 : -2, -2, full ? 1 : 0);
        p.topMargin = Ui.dp(c, 6);
        v.setLayoutParams(p);
        return v;
    }

    // ---------- actions ----------

    private void use(String text) {
        List<String> slots = Store.slots(text);
        if (slots.isEmpty()) host.insertText(text); else fillSlots(text, slots);
    }

    private void replyOptions(Store.Reply r) {
        options(r.title,
                new String[]{"✏️  تعديل", "📄  نسخ فقط", "🗑  حذف"},
                new Runnable[]{
                        () -> editReply(r),
                        () -> { copy(r.text); host.closePanel(); },
                        () -> options("تحذف \"" + r.title + "\"؟", new String[]{"إيه، احذف", "لا"},
                                new Runnable[]{() -> { Store.deleteReply(c, r.id); render(); }, this::render})
                });
    }

    private void clipOptions(Store.Clip k) {
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        labels.add("📄  نسخ فقط"); acts.add(() -> { copy(k.text); host.closePanel(); });
        labels.add(k.pinned ? "📌  إلغاء التثبيت" : "📌  تثبيت");
        acts.add(() -> { k.pinned = !k.pinned; Store.updateClip(c, k); render(); });
        labels.add("💬  حفظه كرد جاهز");
        acts.add(() -> {
            Store.Reply r = new Store.Reply();
            r.id = 0; r.cat = ""; r.text = k.text;
            r.title = k.text.length() > 24 ? k.text.substring(0, 24).trim() + "…" : k.text;
            editReply(r);
        });
        String kind = kind(k.text);
        if ("رقم".equals(kind)) {
            labels.add("📞  اتصال"); acts.add(() -> open(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + k.text.replaceAll("[\\s\\-]", "")))));
            labels.add("🟢  واتساب"); acts.add(() -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + k.text.replaceAll("[^0-9]", "")))));
        } else if ("رابط".equals(kind)) {
            String u = k.text.trim().startsWith("http") ? k.text.trim() : "https://" + k.text.trim();
            labels.add("🌐  فتح الرابط"); acts.add(() -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(u))));
        }
        labels.add("↗️  مشاركة");
        acts.add(() -> open(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, k.text), "مشاركة")));
        labels.add("🗑  حذف"); acts.add(() -> { Store.deleteClip(c, k.id); render(); });
        options(k.text.length() > 60 ? k.text.substring(0, 60) + "…" : k.text,
                labels.toArray(new String[0]), acts.toArray(new Runnable[0]));
    }

    private void copy(String text) {
        Inserter.lastSet = text.trim();
        android.content.ClipboardManager cm = c.getSystemService(android.content.ClipboardManager.class);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("لقطة", text));
        Toast.makeText(c, "انسخ ✓", Toast.LENGTH_SHORT).show();
    }

    private void open(Intent i) {
        host.closePanel();
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(c, "ما فيه تطبيق يفتح هذا", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- sub views ----------

    private LinearLayout subView(String title) {
        inSubView = true;
        listHeader.setVisibility(View.GONE);
        list.removeAllViews();
        footer.removeAllViews();
        TextView back = Ui.text(c, "→  رجوع", 15, Ui.GOLD, true);
        back.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 8));
        back.setOnClickListener(v -> render());
        list.addView(back);
        if (title != null) {
            TextView t = Ui.text(c, title, 18, Ui.TEXT, true);
            t.setPadding(0, 0, 0, Ui.dp(c, 12));
            t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            list.addView(t);
        }
        scroll.scrollTo(0, 0);
        return list;
    }

    private void options(String title, String[] labels, Runnable[] acts) {
        LinearLayout box = subView(title);
        for (int i = 0; i < labels.length; i++) {
            Runnable a = acts[i];
            boolean danger = labels[i].contains("حذف") || labels[i].contains("امسح");
            TextView b = Ui.button(c, labels[i], danger ? 0xFF4A2A26 : Ui.SURF, danger ? 0xFFF2B8B0 : Ui.TEXT, v -> a.run());
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            b.setPadding(Ui.dp(c, 18), Ui.dp(c, 15), Ui.dp(c, 18), Ui.dp(c, 15));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.bottomMargin = Ui.dp(c, 8);
            box.addView(b, p);
        }
    }

    private TextView label(String s) {
        TextView t = Ui.text(c, s, 14, Ui.MUTED, true);
        t.setPadding(Ui.dp(c, 2), Ui.dp(c, 10), 0, Ui.dp(c, 6));
        return t;
    }

    private void editReply(Store.Reply existing) {
        boolean isNew = existing == null || existing.id == 0;
        Store.Reply r = existing != null ? existing : new Store.Reply();
        LinearLayout box = subView(isNew ? "رد جديد" : "تعديل الرد");

        box.addView(label("العنوان"));
        EditText title = Ui.field(c, "مثال: سعر الكمبودي", false);
        if (r.title != null) title.setText(r.title);
        box.addView(title);

        box.addView(label("التصنيف"));
        EditText cat = Ui.field(c, "مثال: أسعار", false);
        if (r.cat != null) cat.setText(r.cat);
        box.addView(cat);
        List<String> cats = Store.categories(c);
        if (!cats.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(c);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(c);
            for (String k : cats) {
                TextView ch = Ui.chip(c, k, false, v -> cat.setText(k));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
                p.setMarginEnd(Ui.dp(c, 6));
                row.addView(ch, p);
            }
            hs.addView(row);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
            hp.topMargin = Ui.dp(c, 8);
            box.addView(hs, hp);
        }

        box.addView(label("النص"));
        EditText text = Ui.field(c, "اكتب الرد هنا…", true);
        if (r.text != null) text.setText(r.text);
        box.addView(text);
        TextView tip = Ui.text(c, "💡 حط كلمة بين { } مثل {الاسم} أو {السعر}، وتعبّيها وقت الإرسال.", 13, Ui.MUTED, false);
        tip.setPadding(Ui.dp(c, 2), Ui.dp(c, 8), 0, 0);
        box.addView(tip);

        LinearLayout btns = new LinearLayout(c);
        btns.addView(spaced(Ui.button(c, "حفظ", Ui.GOLD, Ui.DARK, v -> {
            String tx = text.getText().toString().trim();
            if (tx.isEmpty()) { Toast.makeText(c, "اكتب نص الرد", Toast.LENGTH_SHORT).show(); return; }
            String ti = title.getText().toString().trim();
            r.title = ti.isEmpty() ? (tx.length() > 24 ? tx.substring(0, 24) + "…" : tx) : ti;
            r.cat = cat.getText().toString().trim();
            r.text = tx;
            Store.putReply(c, r);
            tab = 0; lastTab = 0;
            render();
            flash("✅ انحفظ الرد");
        }), true));
        footer.addView(btns, new LinearLayout.LayoutParams(-1, -2));
    }

    private void fillSlots(String text, List<String> slots) {
        LinearLayout box = subView("عبّ الخانات");
        List<EditText> fields = new ArrayList<>();
        for (String s : slots) {
            box.addView(label(s));
            EditText e = Ui.field(c, s, false);
            box.addView(e);
            fields.add(e);
        }
        TextView preview = Ui.text(c, text, 14, Ui.MUTED, false);
        preview.setBackground(Ui.round(c, Ui.SURF, 12));
        preview.setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10));
        preview.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = Ui.dp(c, 14);
        box.addView(preview, pp);

        Runnable update = () -> preview.setText(apply(text, slots, fields));
        for (EditText e : fields) {
            e.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
                public void onTextChanged(CharSequence s, int a, int b, int d) {}
                public void afterTextChanged(Editable s) { update.run(); }
            });
        }
        footer.addView(spaced(Ui.button(c, "إدخال ✓", Ui.GOLD, Ui.DARK,
                v -> host.insertText(apply(text, slots, fields))), true));

        EditText first = fields.get(0);
        first.requestFocus();
        first.postDelayed(() -> {
            InputMethodManager im = c.getSystemService(InputMethodManager.class);
            im.showSoftInput(first, 0);
        }, 200);
    }

    private static String apply(String text, List<String> slots, List<EditText> fields) {
        String out = text;
        for (int i = 0; i < slots.size(); i++) {
            String v = fields.get(i).getText().toString().trim();
            if (!v.isEmpty()) out = out.replace("{" + slots.get(i) + "}", v);
        }
        return out;
    }
}
