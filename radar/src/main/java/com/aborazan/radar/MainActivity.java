package com.aborazan.radar;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/** The radar: offers it caught, the keywords it looks for, and the setup. */
public class MainActivity extends Activity {
    static final int GREEN = 0xFF1F3B2D, GREEN2 = 0xFF2F5543, GOLD = 0xFFC9A24A, CREAM = 0xFFF7F2E7,
            WHITE = 0xFFFFFFFF, INK = 0xFF1B1B1B, MUTED = 0xFF6E6A60, PALE = 0xFFEDE4CF, RED = 0xFFB3412E, OK = 0xFF2F8F5B;
    private static final String[] TABS = {"الرادار", "الكلمات", "الإعداد"};

    private float d;
    private FrameLayout body;
    private TextView subtitle;
    private final Button[] tabButtons = new Button[TABS.length];
    private int tab = 0;
    private boolean onlyNew = true;
    private String kind = "";   // "", buy, sell
    private Runnable afterContacts;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // =================================================================== lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(GREEN);
        RadarService.channels(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(GREEN);
        header.setPadding(dp(18), dp(14), dp(18), dp(8));
        header.addView(tv("📡 رادار العود", 26, 0xFFF3E9D2, true));
        subtitle = tv("", 13, 0xFFCFC5AE, false);
        header.addView(subtitle);
        root.addView(header);

        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setBackgroundColor(GREEN);
        tabBar.setPadding(dp(8), 0, dp(8), dp(10));
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            Button t = button(TABS[i], GREEN2, 0xFFF3E9D2, v -> { tab = k; render(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1);
            p.setMargins(dp(3), 0, dp(3), 0);
            tabBar.addView(t, p);
            tabButtons[i] = t;
        }
        root.addView(tabBar);
        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (!listenerOn()) tab = 2;
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private boolean listenerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName() + "/");
    }

    private void render() {
        int[] k = Store.counts(this);
        String state = !listenerOn() ? "⚠️ الرادار متوقف — شغّله من الإعداد"
                : RadarService.connected ? "✅ متصل" : "⚠️ مفصول — اضغط \"أعد تشغيل الرادار\" في الإعداد";
        subtitle.setText(state + "\nاليوم: شاف " + k[0] + " إشعار  •  مسح " + k[1] + "  •  لقط " + k[2]);
        for (int i = 0; i < tabButtons.length; i++) {
            tabButtons[i].setBackground(round(i == tab ? GOLD : GREEN2, 12));
            tabButtons[i].setTextColor(i == tab ? INK : 0xFFF3E9D2);
        }
        body.removeAllViews();
        if (tab == 0) renderOffers(); else if (tab == 1) renderWords(); else renderSetup();
    }

    // =================================================================== offers

    private void renderOffers() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        ArrayList<Store.Offer> all = Store.load(this);
        int fresh = 0;
        for (Store.Offer o : all) if (o.status == Store.NEW) fresh++;

        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, 0, 0, dp(6));
        Button a = button("🆕 الجديد (" + fresh + ")", onlyNew ? GOLD : PALE, INK, v -> { onlyNew = true; render(); });
        Button b = button("الكل (" + all.size() + ")", onlyNew ? PALE : GOLD, INK, v -> { onlyNew = false; render(); });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(42), 1);
        sp.setMargins(dp(3), 0, dp(3), 0);
        chips.addView(a, sp);
        chips.addView(b, new LinearLayout.LayoutParams(sp));
        col.addView(chips);

        LinearLayout kinds = new LinearLayout(this);
        kinds.setPadding(0, 0, 0, dp(6));
        String[][] ks = {{"", "الكل"}, {Store.BUY, "🛒 يبون يشترون"}, {Store.SELL, "🏷️ يعرضون"}};
        for (String[] k : ks) {
            Button kb = button(k[1], kind.equals(k[0]) ? GREEN2 : PALE, kind.equals(k[0]) ? WHITE : INK, v -> { kind = k[0]; render(); });
            kb.setTextSize(13);
            LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, dp(38), 1);
            kp.setMargins(dp(3), 0, dp(3), 0);
            kinds.addView(kb, kp);
        }
        col.addView(kinds);

        int shown = 0;
        for (Store.Offer o : all) {
            if (!kind.isEmpty() && !kind.equals(o.type)) continue;
            if (onlyNew && o.status != Store.NEW) continue;
            if (onlyNew || o.status != Store.IGNORED) { col.addView(offerCard(o)); shown++; }
            if (shown >= 200) break;
        }
        if (shown == 0) {
            TextView e = tv(!listenerOn() ? "الرادار متوقف. روح للإعداد وشغّله."
                    : onlyNew ? "ما فيه شي جديد 👌\nأول ما أحد يطلب أو يعرض عود في أي جروب بيطلع هنا ويوصلك تنبيه."
                    : "ما فيه عروض للحين.", 16, MUTED, false);
            e.setGravity(Gravity.CENTER);
            e.setPadding(dp(20), dp(50), dp(20), dp(50));
            col.addView(e);
        } else if (onlyNew && fresh > 1) {
            col.addView(button("✓ علّم الكل كمقروء", PALE, INK, v -> {
                ArrayList<Store.Offer> l = Store.load(this);
                for (Store.Offer o : l) if (o.status == Store.NEW) o.status = Store.DONE;
                Store.save(this, l);
                render();
            }), full(46, 8));
        }
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private View offerCard(Store.Offer o) {
        LinearLayout c = card();
        if (o.status != Store.NEW) c.setBackground(round(0xFFF3EEE3, 16));
        boolean buyer = Store.BUY.equals(o.type);
        TextView badge = tv(buyer ? "🛒 يبي يشتري" : "🏷️ يعرض للبيع", 13, buyer ? WHITE : INK, true);
        badge.setBackground(round(buyer ? OK : GOLD, 10));
        badge.setPadding(dp(10), dp(3), dp(10), dp(3));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.bottomMargin = dp(6);
        c.addView(badge, bl);
        c.addView(tv("👥 " + o.group + "  •  " + appName(o.app) + "  •  " + ago(o.time), 13, MUTED, false));
        String who = o.sender.isEmpty() ? "" : o.sender;
        if (!o.number.isEmpty() && !who.replaceAll("\\D", "").contains(o.number.substring(Math.max(0, o.number.length() - 6))))
            who += (who.isEmpty() ? "" : "  •  ") + "‎+" + o.number;
        if (!who.isEmpty()) {
            TextView w = tv(who, 16, INK, true);
            w.setPadding(0, dp(4), 0, dp(2));
            c.addView(w);
        }
        TextView t = tv("", 15, INK, false);
        t.setText(highlight(o.text, o.hits));
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(4), 0, dp(4));
        c.addView(t);
        c.addView(tv("🎯 " + o.hits, 12, 0xFF8A7A50, false));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(8), 0, 0);
        Button rep = button(o.replied ? "↩️ رديت" : "↩️ رد", o.replied ? PALE : OK, o.replied ? INK : WHITE,
                v -> { ReplyActivity.reply(this, o); render(); });
        row.addView(rep, new LinearLayout.LayoutParams(0, dp(44), 1.1f));
        Button open = button("💬 الجروب", GREEN, WHITE, v -> openChat(o));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, dp(44), 1.1f);
        op.setMarginStart(dp(6));
        row.addView(open, op);
        if (!o.number.isEmpty()) {
            Button save = button(o.saved ? "✓" : "👤 احفظ", o.saved ? PALE : GOLD, INK, v -> { if (!o.saved) saveSeller(o); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), o.saved ? 0.5f : 1f);
            p.setMarginStart(dp(6));
            row.addView(save, p);
        }
        if (o.status == Store.NEW) {
            Button done = button("✓", PALE, OK, v -> { o.status = Store.DONE; Store.update(this, o); render(); });
            Button no = button("✕", PALE, RED, v -> { o.status = Store.IGNORED; Store.update(this, o); render(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 0.5f);
            p.setMarginStart(dp(6));
            row.addView(done, p);
            row.addView(no, new LinearLayout.LayoutParams(p));
        }
        c.addView(row);
        return c;
    }

    private CharSequence highlight(String text, String hits) {
        SpannableString sp = new SpannableString(text);
        String n = Store.norm(text);
        if (n.length() != text.length()) return sp;
        for (String h : hits.split("، ")) {
            String k = Store.norm(h.trim());
            if (k.isEmpty()) continue;
            int i = n.indexOf(k);
            while (i >= 0) {
                sp.setSpan(new BackgroundColorSpan(0x66C9A24A), i, i + k.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = n.indexOf(k, i + k.length());
            }
        }
        return sp;
    }

    private void openChat(Store.Offer o) {
        PendingIntent pi = RadarService.chatLinks.get(o.id);
        if (pi != null) {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    ActivityOptions op = ActivityOptions.makeBasic();
                    op.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    pi.send(this, 0, null, null, null, null, op.toBundle());
                } else pi.send();
                return;
            } catch (Exception ignored) {}
        }
        if (!o.number.isEmpty() && o.app.contains("whatsapp")) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + o.number));
                i.setPackage(o.app);
                startActivity(i);
                return;
            } catch (Exception ignored) {}
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage(o.app);
        if (launch != null) {
            toast("افتح جروب: " + o.group);
            startActivity(launch);
        } else toast("ما قدرت أفتح التطبيق");
    }

    // =================================================================== save the seller

    private boolean contactsPerm() {
        return checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 7 && contactsPerm() && afterContacts != null) { Runnable a = afterContacts; afterContacts = null; a.run(); }
        render();
    }

    private void saveSeller(Store.Offer o) {
        if (!contactsPerm()) {
            afterContacts = () -> saveSeller(o);
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 7);
            return;
        }
        LinkedHashMap<String, String[]> accs = accounts(getContentResolver());
        String pref = Store.prefs(this).getString("saveTo", "");
        String acc = accs.containsKey(pref) ? pref : (accs.isEmpty() ? "" : accs.keySet().iterator().next());
        String base = o.sender.isEmpty() || o.sender.replaceAll("[^0-9]", "").length() >= 7 ? "تاجر" : o.sender;
        String name = base + " (" + o.group + ")";
        EditText e = new EditText(this);
        e.setText(name);
        e.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("احفظ البايع في " + (acc.isEmpty() ? "الجوال" : acc))
                .setMessage("‎+" + o.number + "\nبتنحفظ بتصنيف: " + o.group)
                .setView(e)
                .setPositiveButton("احفظ", (x, y) -> {
                    String[] a = accs.get(acc);
                    String nm = e.getText().toString().trim();
                    new Thread(() -> {
                        try {
                            insert(getContentResolver(), nm.isEmpty() ? name : nm, "+" + o.number,
                                    a == null ? null : a[0], a == null ? null : a[1], o.group);
                            o.saved = true;
                            Store.update(this, o);
                            ui.post(() -> { toast("انحفظ ✅"); render(); });
                        } catch (Exception ex) {
                            ui.post(() -> toast("ما انحفظ: " + ex.getMessage()));
                        }
                    }).start();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    static String accountLabel(String type, String name) {
        String t = type == null ? "" : type;
        if (t.isEmpty()) return "الجوال";
        if (t.equals("com.google") && name != null) return name.contains("@") ? name.substring(0, name.indexOf('@')) : name;
        return null; // app accounts (WhatsApp, Telegram…) can't hold our contacts
    }

    static LinkedHashMap<String, String[]> accounts(ContentResolver cr) {
        HashMap<String, String[]> acc = new HashMap<>();
        HashMap<String, Integer> count = new HashMap<>();
        Cursor c = cr.query(ContactsContract.RawContacts.CONTENT_URI,
                new String[]{ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.ACCOUNT_NAME},
                ContactsContract.RawContacts.DELETED + "=0", null, null);
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    String l = accountLabel(c.getString(0), c.getString(1));
                    if (l == null) continue;
                    acc.putIfAbsent(l, new String[]{c.getString(0), c.getString(1)});
                    count.merge(l, 1, Integer::sum);
                }
            } finally { c.close(); }
        }
        ArrayList<String> keys = new ArrayList<>(acc.keySet());
        Collections.sort(keys, (x, y) -> count.get(y) - count.get(x));
        LinkedHashMap<String, String[]> out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, acc.get(k));
        return out;
    }

    private static long groupId(ContentResolver cr, String title, String type, String name) {
        String sel = ContactsContract.Groups.TITLE + "=? AND " + ContactsContract.Groups.DELETED + "=0 AND "
                + (type == null ? ContactsContract.Groups.ACCOUNT_TYPE + " IS NULL"
                : ContactsContract.Groups.ACCOUNT_TYPE + "=? AND " + ContactsContract.Groups.ACCOUNT_NAME + "=?");
        String[] args = type == null ? new String[]{title} : new String[]{title, type, name};
        Cursor c = cr.query(ContactsContract.Groups.CONTENT_URI, new String[]{ContactsContract.Groups._ID}, sel, args, null);
        if (c != null) {
            try { if (c.moveToFirst()) return c.getLong(0); } finally { c.close(); }
        }
        ContentValues v = new ContentValues();
        v.put(ContactsContract.Groups.TITLE, title);
        v.put(ContactsContract.Groups.GROUP_VISIBLE, 1);
        v.put(ContactsContract.Groups.ACCOUNT_TYPE, type);
        v.put(ContactsContract.Groups.ACCOUNT_NAME, name);
        Uri u = cr.insert(ContactsContract.Groups.CONTENT_URI, v);
        return u == null ? -1 : ContentUris.parseId(u);
    }

    static void insert(ContentResolver cr, String display, String number, String type, String name, String label) throws Exception {
        long gid = label == null || label.isEmpty() ? -1 : groupId(cr, label, type, name);
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, type)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, name).build());
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, display).build());
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build());
        if (gid > 0)
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, gid).build());
        cr.applyBatch(ContactsContract.AUTHORITY, ops);
    }

    // =================================================================== keywords

    private void renderWords() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);

        LinearLayout how = card();
        how.setBackground(round(0xFFFFF4DC, 16));
        how.addView(tv("الرادار يلقط الرسالة إذا فيها كلمة من \"كلمات العود\" ومعها كلمة طلب أو كلمة بيع. "
                + "كل كلمة في سطر. الهمزات والتاء المربوطة ما تفرق، و\"عود\" يلقط \"العود\" و\"بالعود\".", 14, INK, false));
        col.addView(how);

        CheckBox wb = new CheckBox(this);
        wb.setText("🛒 نبّهني على اللي يبون يشترون");
        wb.setTextSize(15);
        wb.setTextColor(INK);
        wb.setChecked(Store.watchBuy(this));
        wb.setOnCheckedChangeListener((v, c) -> Store.prefs(this).edit().putBoolean("watchBuy", c).apply());
        CheckBox ws = new CheckBox(this);
        ws.setText("🏷️ نبّهني على اللي يعرضون للبيع");
        ws.setTextSize(15);
        ws.setTextColor(INK);
        ws.setChecked(Store.watchSell(this));
        ws.setOnCheckedChangeListener((v, c) -> Store.prefs(this).edit().putBoolean("watchSell", c).apply());
        LinearLayout tg = card();
        tg.addView(wb);
        tg.addView(ws);
        col.addView(tg);

        EditText top = wordBox(col, "🪵 كلمات العود", "لازم وحدة منها تكون في الرسالة.", Store.topic(this));
        EditText buy = wordBox(col, "🛒 كلمات الطلب (يبي يشتري)", "مطلوب، ابي، ابحث عن…", Store.buy(this));
        EditText sell = wordBox(col, "🏷️ كلمات البيع (يعرض)", "للبيع، متوفر، السعر…", Store.sell(this));
        EditText exc = wordBox(col, "🚫 كلمات الاستبعاد", "أي رسالة فيها وحدة منها يتجاهلها.", Store.exclude(this));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(6), 0, 0);
        Button save = button("💾 احفظ الكلمات", GOLD, INK, v -> {
            Store.prefs(this).edit().putString("w_topic", top.getText().toString()).putString("w_buy", buy.getText().toString())
                    .putString("w_sell", sell.getText().toString()).putString("w_exclude", exc.getText().toString()).apply();
            toast("انحفظت ✅");
        });
        Button def = button("رجّع الافتراضي", PALE, INK, v -> {
            top.setText(Store.DEFAULT_TOPIC); buy.setText(Store.DEFAULT_BUY);
            sell.setText(Store.DEFAULT_SELL); exc.setText(Store.DEFAULT_EXCLUDE);
        });
        row.addView(save, new LinearLayout.LayoutParams(0, dp(48), 1.4f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
        p.setMarginStart(dp(8));
        row.addView(def, p);
        col.addView(row);

        LinearLayout rc = card();
        rc.addView(tv("↩️ الردود الجاهزة", 17, INK, true));
        rc.addView(tv("تنكتب لك في الخاص لما تضغط \"رد\". {الاسم} = اسم الشخص، {الجروب} = اسم الجروب.", 13, MUTED, false));
        rc.addView(tv("\n🛒 للي يبي يشتري:", 14, INK, true));
        EditText rb = multi(Store.prefs(this).getString("replyBuy", ReplyActivity.DEFAULT_BUY));
        rc.addView(rb, boxLp());
        rc.addView(tv("\n🏷️ للي يعرض:", 14, INK, true));
        EditText rs = multi(Store.prefs(this).getString("replySell", ReplyActivity.DEFAULT_SELL));
        rc.addView(rs, boxLp());
        rc.addView(button("💾 احفظ الردود", GOLD, INK, v -> {
            Store.prefs(this).edit().putString("replyBuy", rb.getText().toString()).putString("replySell", rs.getText().toString()).apply();
            toast("انحفظت ✅");
        }), full(46, 10));
        col.addView(rc);

        LinearLayout c3 = card();
        c3.addView(tv("🧪 جرّب رسالة", 17, INK, true));
        c3.addView(tv("الصق أي رسالة من جروباتك وشوف وش بيسوي الرادار (احفظ الكلمات أول).", 13, MUTED, false));
        EditText test = multi("");
        test.setHint("مثال: مطلوب دهن عود كمبودي كمية، من عنده يكلمني خاص");
        c3.addView(test, boxLp());
        TextView res = tv("", 15, INK, true);
        res.setPadding(0, dp(8), 0, 0);
        c3.addView(res);
        test.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int cc) {}
            public void onTextChanged(CharSequence s, int a, int b, int cc) {}
            public void afterTextChanged(Editable s) {
                if (s.toString().trim().isEmpty()) { res.setText(""); return; }
                Store.Hit h = Store.match(MainActivity.this, s.toString());
                res.setTextColor(h == null ? RED : OK);
                res.setText(h == null ? "✕ ما راح يلقطها"
                        : (Store.BUY.equals(h.type) ? "✓ بيلقطها كـ 🛒 طلب شراء" : "✓ بيلقطها كـ 🏷️ عرض بيع")
                        + "\nالكلمات: " + String.join("، ", h.words));
            }
        });
        col.addView(c3);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private EditText wordBox(LinearLayout col, String title, String note, String text) {
        LinearLayout c = card();
        c.addView(tv(title, 17, INK, true));
        c.addView(tv(note, 13, MUTED, false));
        EditText e = multi(text);
        c.addView(e, boxLp());
        col.addView(c);
        return e;
    }

    // =================================================================== setup

    private void renderSetup() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        sv.addView(col);
        boolean on = listenerOn();

        LinearLayout s1 = card();
        s1.addView(tv((on ? "✅ " : "1️⃣ ") + "إذن قراءة الإشعارات", 17, INK, true));
        s1.addView(tv("الرادار يقرأ إشعارات الواتساب والتيليقرام وفيسبوك أول ما توصل، ويدوّر فيها على اللي يطلبون أو يعرضون عود. "
                + "كل شي داخل جوالك وما يطلع منه شي.", 14, MUTED, false));
        if (!on) {
            s1.addView(button("فعّل الرادار", GOLD, INK, v -> new AlertDialog.Builder(this).setTitle("تفعيل الرادار")
                    .setMessage("بتنفتح لك صفحة \"الوصول للإشعارات\" ← اختر رادار ← سماح.\n\n"
                            + "إذا طلع لك إنه \"إعداد مقيّد\": ارجع لمعلومات تطبيق رادار ← ⋮ فوق ← "
                            + "\"السماح بالإعدادات المقيدة\"، وبعدها جرّب مرة ثانية.")
                    .setPositiveButton("افتح", (x, y) -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
                    .setNeutralButton("معلومات التطبيق", (x, y) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null))))
                    .setNegativeButton("إلغاء", null).show()), full(50, 10));
        }
        if (on) {
            s1.addView(tv(RadarService.connected ? "\n✅ متصل ويقرأ الإشعارات." : "\n⚠️ الإذن موجود بس الرادار مفصول. اضغط الزر.",
                    14, RadarService.connected ? OK : RED, true));
            s1.addView(button("🔄 أعد تشغيل الرادار", RadarService.connected ? PALE : GOLD, INK, v -> {
                restartListener();
                toast("أعدت تشغيله… انتظر ثواني وارجع هنا");
                ui.postDelayed(this::render, 2500);
            }), full(46, 8));
        }
        col.addView(s1);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            LinearLayout s2 = card();
            s2.addView(tv("2️⃣ اسمح للرادار ينبّهك", 17, INK, true));
            s2.addView(tv("عشان يوصلك تنبيه لما يلقى طلب أو عرض.", 14, MUTED, false));
            s2.addView(button("اسمح بالتنبيهات", GOLD, INK,
                    v -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5)), full(48, 8));
            col.addView(s2);
        }

        LinearLayout s3 = card();
        s3.addView(tv("🔕 إشعارات الواتساب: صامتة وتنمسح", 17, INK, true));
        s3.addView(tv("الرادار ما يشوف شي إذا إشعارات الواتساب مقفلة. افتحها وخلها صامتة، والرادار يمسحها أول ما يقراها، "
                + "فيبقى جوالك هادي مثل الحين، وما يوصلك إلا تنبيه الرادار.\n\n"
                + "1) اضغط الزر تحت ← شغّل الإشعارات.\n"
                + "2) ادخل \"إشعارات المجموعات\" وخلها \"صامتة\" (بدون صوت ولا نافذة منبثقة).\n"
                + "3) داخل الواتساب: الجروبات اللي تبي الرادار يراقبها لا تكون مكتومة.\n"
                + "4) سوّ نفس الشي لواتساب أعمال والتيليقرام إذا تبيهم.", 14, MUTED, false));
        for (String[] a : new String[][]{{"com.whatsapp.w4b", "واتساب أعمال"}, {"com.whatsapp", "واتساب"},
                {"org.telegram.messenger", "تيليقرام"}, {"com.facebook.katana", "فيسبوك"}}) {
            if (!installed(a[0])) continue;
            s3.addView(button("افتح إشعارات " + a[1], GREEN2, WHITE, v -> {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a[0]);
                try { startActivity(i); } catch (Exception e) { toast("ما قدرت أفتحها"); }
            }), full(44, 6));
        }
        CheckBox clean = new CheckBox(this);
        clean.setText("امسح إشعارات الواتساب والتيليقرام وفيسبوك بعد ما أقراها (الرسائل تبقى غير مقروءة في التطبيق)");
        clean.setTextSize(14);
        clean.setTextColor(INK);
        clean.setChecked(Store.prefs(this).getBoolean("clean", true));
        clean.setOnCheckedChangeListener((v, c) -> Store.prefs(this).edit().putBoolean("clean", c).apply());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(8);
        s3.addView(clean, cp);
        CheckBox all = new CheckBox(this);
        all.setText("امسح إشعارات كل التطبيقات الثانية بعد\n(ما يلمس المكالمات والمنبّه والموسيقى والتحميل والخرائط)");
        all.setTextSize(14);
        all.setTextColor(INK);
        all.setChecked(Store.prefs(this).getBoolean("cleanAll", true));
        all.setOnCheckedChangeListener((v, c) -> Store.prefs(this).edit().putBoolean("cleanAll", c).apply());
        s3.addView(all);
        col.addView(s3);

        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
            LinearLayout s4 = card();
            s4.addView(tv("🔋 خل الرادار يشتغل دايم", 17, INK, true));
            s4.addView(tv("بعض الجوالات توقف التطبيقات عشان البطارية. اسمح للرادار يشتغل في الخلفية.", 14, MUTED, false));
            s4.addView(button("اسمح", GOLD, INK, v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { toast("ما قدرت أفتحها"); }
            }), full(46, 8));
            col.addView(s4);
        }

        LinearLayout s5 = card();
        s5.addView(tv("👤 \"احفظه\" يحفظ البايع في حساب:", 17, INK, true));
        if (!contactsPerm()) {
            s5.addView(button("اسمح بجهات الاتصال", PALE, INK, v -> requestPermissions(new String[]{
                    Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 7)), full(44, 8));
        } else {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            LinearLayout r = new LinearLayout(this);
            r.setPadding(0, dp(8), 0, 0);
            LinkedHashMap<String, String[]> accs = accounts(getContentResolver());
            String cur = Store.prefs(this).getString("saveTo", accs.isEmpty() ? "" : accs.keySet().iterator().next());
            for (String a : accs.keySet()) {
                Button b = button(a, a.equals(cur) ? GOLD : PALE, INK, v -> { Store.prefs(this).edit().putString("saveTo", a).apply(); render(); });
                b.setTextSize(13);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(38));
                p.setMarginEnd(dp(6));
                r.addView(b, p);
            }
            hs.addView(r);
            s5.addView(hs);
        }
        col.addView(s5);

        ArrayList<String> groups = new ArrayList<>(Store.set(this, "groups"));
        Collections.sort(groups);
        LinearLayout s6 = card();
        s6.addView(tv("👥 الجروبات اللي شافها الرادار", 17, INK, true));
        s6.addView(tv(groups.isEmpty() ? "تطلع هنا أول ما توصل رسائل. شيل الصح عن الجروبات اللي ما تبي الرادار يراقبها (العايلة مثلاً)."
                : "شيل الصح عن الجروبات اللي ما تبي الرادار يراقبها.", 13, MUTED, false));
        HashSet<String> ignored = Store.set(this, "ignored");
        for (String g : groups) {
            CheckBox cb = new CheckBox(this);
            cb.setText(g);
            cb.setTextSize(15);
            cb.setTextColor(INK);
            cb.setChecked(!ignored.contains(g));
            cb.setOnCheckedChangeListener((v, c) -> {
                HashSet<String> ig = Store.set(this, "ignored");
                if (c) ig.remove(g); else ig.add(g);
                Store.putSet(this, "ignored", ig);
            });
            s6.addView(cb);
        }
        col.addView(s6);
        body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    // =================================================================== helpers

    /** Re-binds the notification listener (fixes "permission on but not working", often after an update). */
    private void restartListener() {
        ComponentName cn = new ComponentName(this, RadarService.class);
        PackageManager pm = getPackageManager();
        try {
            pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) {}
        try { android.service.notification.NotificationListenerService.requestRebind(cn); } catch (Exception ignored) {}
    }

    private boolean installed(String p) {
        try { getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { return false; }
    }

    private static String appName(String pkg) {
        if (pkg.equals("com.whatsapp.w4b")) return "واتساب أعمال";
        if (pkg.contains("whatsapp")) return "واتساب";
        if (pkg.contains("telegram")) return "تيليقرام";
        if (pkg.contains("facebook")) return "فيسبوك";
        return pkg;
    }

    private static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "الحين";
        if (m < 60) return "قبل " + m + " د";
        if (m < 24 * 60) return "قبل " + (m / 60) + " س";
        return "قبل " + (m / 1440) + " يوم";
    }

    private EditText multi(String text) {
        EditText e = new EditText(this);
        e.setText(text);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinLines(4);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        e.setTextSize(15);
        e.setBackground(round(0xFFF7F2E7, 12));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    private LinearLayout.LayoutParams boxLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        return p;
    }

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
        p.setMargins(0, dp(top), 0, 0);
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
        b.setTextSize(14);
        b.setBackground(round(bg, 12));
        b.setPadding(dp(10), 0, dp(10), 0);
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

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(float v) { return (int) (v * d); }
}
