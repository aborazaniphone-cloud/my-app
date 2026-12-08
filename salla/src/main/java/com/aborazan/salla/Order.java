package com.aborazan.salla;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One order from WhatsApp: read from the message, kept on the phone, typed into Salla. */
final class Order {
    long id, at;
    /** Salla's order number once it's created (e.g. 300838545). */
    String sallaNo = "", payLink = "", total = "";
    /** Total for the order (goes in as the price of the default product). */
    String amount = "";
    /** "auto" (decided by the address / shipping), or the person's own choice. */
    String ship = "auto", pay = "auto";

    /** Shipping: chosen by hand, else yes when there is a national short address. */
    boolean needsShipping() { return "ship".equals(ship) || (!"pickup".equals(ship) && (hasShort() || intl())); }
    /** Payment: chosen by hand, else paid for pick-up at the warehouse, unpaid (bank transfer) when shipped. */
    /** The message said «مدفوع» or «غير مدفوع» (or it's a pick-up, paid at the warehouse). */
    boolean payKnown() { return !"auto".equals(pay) || !needsShipping(); }
    boolean paid() { return "paid".equals(pay) || (!"unpaid".equals(pay) && !"cod".equals(pay) && !needsShipping()); }
    /** Cash on delivery: the courier collects; the label is fine. */
    boolean cod() { return "cod".equals(pay); }
    /** The message said «هدية» / «بوليصة» / «كاش»: paid, one button — create + label. */
    boolean direct;
    /** The name was guessed from an unlabelled line (it may really be part of the address). */
    transient boolean nameGuessed;
    String raw = "", name = "", phone = "", city = "", district = "", shortAddr = "", location = "", notes = "";
    /** Outside Saudi Arabia (Gulf): the country's name and dialling code; "" for a Saudi order. */
    String country = "", dial = "";
    /** When the shipping label was sent to the customer (0 = never). */
    long labelAt;
    /** The lines under «الطلب:» (empty = the default product). */
    java.util.List<Catalog.Item> items = new ArrayList<>();
    boolean intl() { return !country.isEmpty() || !dial.isEmpty(); }
    /** «DHL» / «سمسا» / «أرامكس» written in the message (any spelling): "dhl", "smsa", "aramex" or "" (not said). */
    String courier() { return courierIn(raw); }
    static final Pattern COURIER_DHL = Pattern.compile("(?i)(?<![\\p{L}])(?:dhl|d\\.h\\.l|دي\\s?[اإآ]?تش\\s?[اإآ]?ل|دي\\s?[اإآ]?تش|دي\\s?[اإآ]ش\\s?[اإآ]ل)(?![\\p{L}])");
    static final Pattern COURIER_SMSA = Pattern.compile("(?i)(?<![\\p{L}])(?:smsa|سمسا|سمسه|سمسة|سمسى|سمصا)(?![\\p{L}])");
    static final Pattern COURIER_ARAMEX = Pattern.compile("(?i)(?<![\\p{L}])(?:aramex|[اأإآ]ر[اأ]?مكس|[اأإآ]ر[اأ]?ميكس|[اأإآ]رامكس)(?![\\p{L}])");
    static String courierIn(String t) {
        if (t == null) return "";
        if (COURIER_DHL.matcher(t).find()) return "dhl";
        if (COURIER_SMSA.matcher(t).find()) return "smsa";
        if (COURIER_ARAMEX.matcher(t).find()) return "aramex";
        return "";
    }
    /** The courier for this order, as Salla names it: the message's, else this store's default; "" = ask him. */
    String courierFor(android.content.Context c) {
        String w = courierName(courier());
        if (!w.isEmpty()) return w;
        String d = intl() ? Store.intlCarrier(c) : Store.carrier(c);
        return Store.ASK.equals(d) ? "" : d;
    }
    static final Pattern HEADING = Pattern.compile("(?i)^(?:(?:طلب|طلبية|طلبيه|الطلب|اوردر|أوردر|order|عميل|زبون)(?:\\s+(?:جديد|جديدة|جديده|new))?|new\\s+order)$");
    static String courierName(String c) { return "dhl".equals(c) ? "DHL" : "smsa".equals(c) ? "سمسا" : "aramex".equals(c) ? "أرامكس" : ""; }
    String dialCode() { return dial.isEmpty() ? "966" : dial; }
    boolean done;

    // ------------------------------------------------------------------ handy forms

    String firstName() { String[] p = name.trim().split("\\s+", 2); return p.length > 0 ? p[0] : ""; }
    String lastName() { String[] p = name.trim().split("\\s+", 2); return p.length > 1 ? p[1] : ""; }
    /** 0534004468 → 534004468 (Salla's mobile box comes after a +966 picker). */
    String phone9() { return !dial.isEmpty() ? phone : phone.startsWith("0") ? phone.substring(1) : phone; }
    String phoneIntl() { return phone.isEmpty() ? "" : "+" + dialCode() + phone9(); }
    /** As shown and typed back in the order screen: "+974 55515771" for a Gulf number. */
    String phoneShown() { return dial.isEmpty() ? phone : "+" + dial + " " + phone; }

    /** Typed by hand: "+974 5551 5771" / "00974…" keep their country; anything else is Saudi. */
    void setPhone(String typed) {
        String d = latinDigits(typed == null ? "" : typed).replaceAll("[^0-9+]", "");
        Matcher m = PHONE_GULF.matcher(d.replace("+", "00"));
        if (m.find()) { dial = m.group(1); phone = m.group(2); if (country.isEmpty()) country = countryOf(dial); return; }
        dial = "";
        phone = normPhone(d);
    }
    String fullAddress() {
        StringBuilder b = new StringBuilder();
        for (String s : new String[]{city, district, shortAddr}) if (!s.isEmpty()) { if (b.length() > 0) b.append(" - "); b.append(s); }
        return b.toString();
    }

    /** Label → value pairs shown as chips in the bubble and in the Salla screen. */
    ArrayList<String[]> chips(Context c) {
        ArrayList<String[]> l = new ArrayList<>();
        add(l, "الاسم", name);
        add(l, "الاسم الأول", firstName());
        add(l, "اسم العائلة", lastName());
        add(l, "الجوال 5xx", phone9());
        add(l, "الجوال 05x", dial.isEmpty() ? phone : phoneShown());
        add(l, "الدولة", country);
        add(l, "المدينة", city);
        add(l, "الحي والعنوان", district);
        add(l, "العنوان المختصر", shortAddr);
        add(l, "الموقع", location);
        add(l, "العنوان كامل", fullAddress());
        add(l, "ملاحظات", notes);
        SharedPreferences p = prefs(c);
        add(l, "المنتج", intl() ? Store.intlProduct(c) : Store.product(c));
        add(l, "السعر", amount.isEmpty() ? p.getString("pPrice", "0") : amount);
        add(l, "الوزن", p.getString("pWeight", "1"));
        add(l, "التكلفة", p.getString("pCost", "0"));
        add(l, "الكمية", "1");
        return l;
    }

    private static void add(ArrayList<String[]> l, String k, String v) { if (v != null && !v.trim().isEmpty()) l.add(new String[]{k, v.trim()}); }

    // ------------------------------------------------------------------ reading the WhatsApp message

    private static final Pattern PHONE = Pattern.compile("(?:\\+?966|00966|0)?5\\d{8}");
    /** Gulf numbers with their country code: 00974 5551 5771 (Qatar), 965 Kuwait, 971 UAE, 973 Bahrain, 968 Oman. */
    private static final Pattern PHONE_GULF = Pattern.compile("(?:\\+|00)(974|965|971|973|968)(\\d{7,9})(?!\\d)");
    /** {name, code, words…}: a Gulf country named anywhere in the message. */
    private static final String[][] COUNTRIES = {
            {"قطر", "974", "قطر", "qatar", "doha", "الدوحة", "الدوحه", "الوكرة"},
            {"الكويت", "965", "الكويت", "kuwait"},
            {"الإمارات", "971", "الإمارات", "الامارات", "uae", "emirates", "dubai", "دبي", "أبوظبي", "ابوظبي", "abu dhabi", "الشارقة", "sharjah"},
            {"البحرين", "973", "البحرين", "bahrain", "manama", "المنامة"},
            {"عُمان", "968", "سلطنة عمان", "oman", "muscat", "مسقط"},
    };
    static String countryOf(String code) { for (String[] c : COUNTRIES) if (c[1].equals(code)) return c[0]; return ""; }
    private static final Pattern SHORT = Pattern.compile("(?<![A-Za-z])([A-Za-z]{4})\\s?(\\d{4})(?!\\d)");
    private static final Pattern PAID_AMT = Pattern.compile("(?:الطلب\\s*)?(?:مدفوع|تم\\s*الدفع|تم\\s*التحويل|محول)\\s*[:：\\-]?\\s*([0-9][0-9,٬]*(?:[.٫][0-9]{1,2})?)\\s*(?:ريال|ر\\.?\\s*س)?\\.?");
    private static final Pattern AMOUNT_LABEL = Pattern.compile("(?:المبلغ|الإجمالي|الاجمالي|إجمالي|اجمالي|المجموع|القيمة|السعر|الحساب|total|amount)\\s*[:：\\-=]?\\s*([0-9][0-9,٬]*(?:[.٫][0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMOUNT_RIYAL = Pattern.compile("([0-9][0-9,٬]*(?:[.٫][0-9]{1,2})?)\\s*(?:ريال|ر\\.?\\s?س|sar|﷼)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WA_PREFIX = Pattern.compile("^\\[[^\\]]{4,40}\\]\\s*(?:[^:：]{1,40}[:：]\\s*)?");
    private static final Pattern URL = Pattern.compile("https?://\\S+");

    private static final String[][] LABELS = {
            {"name", "الاسم", "الإسم", "اسم العميل", "اسم المستلم", "الاسم الكامل", "name"},
            {"phone", "الجوال", "الجوّال", "رقم الجوال", "جوال", "الهاتف", "رقم الهاتف", "رقم التواصل", "الرقم", "phone", "mobile"},
            {"city", "المدينة", "المدينه", "city"},
            {"district", "الحي", "العنوان", "عنوان", "الموقع", "address", "district"},
            {"short", "العنوان المختصر", "العنوان الوطني", "الرمز المختصر", "الرمز"},
            {"notes", "ملاحظات", "ملاحظة", "ملاحظه", "الطلب", "notes"},
    };

    // shipping / payment words in a message (matched on norm(): ا for أإآ, ه for ة, ي for ى)
    private static final Pattern PICKUP = Pattern.compile(
            "(?:لا|ما)\\s*(?:ي|ت)(?:حتاج|تطلب)\\s*(?:الي|الى|إلى)?\\s*شحن|بدون\\s*(?:شحن|توصيل)|(?:استلام|يستلم|يستلمه|بيستلمه)?\\s*من\\s*(?:المستودع|المحل|الفرع)");
    private static final Pattern SHIP = Pattern.compile("(?:ي|ت)(?:حتاج|تطلب)\\s*شحن|شحن\\s*سمسا");
    private static final Pattern UNPAID = Pattern.compile(
            "غير\\s*مدفوع|(?:لم|ما|مو|ماهو|ما\\s*هو)\\s*(?:يدفع|دفع|مدفوع|محول)");
    /** Cash on delivery: paid to the courier («الدفع عند الاستلام» / «كاش»). */
    private static final Pattern COD = Pattern.compile("(?:ال)?دفع\\s*عند\\s*الاستلام|عند\\s*الاستلام|cod");
    /** «هدية» / «بوليصة» / «كاش» (on norm()): paid already — straight to create + label. */
    static final Pattern DIRECT = Pattern.compile("(?<![\\p{L}])(?:ال)?(?:هديه|بوليصه|كاش)(?![\\p{L}])");
    private static final Pattern PAID = Pattern.compile("(?:تم\\s*)?(?:الدفع|التحويل)\\s*(?:تم)?|مدفوع(?:\\s*كامل(?:ا|اً)?)?|محول|دفع");
    // words that may sit around them on the same line ("الطلب مدفوع ✅")
    private static final Pattern FILLER = Pattern.compile("[\\s\\p{P}\\p{S}]|الطلب|و|والطلب|العميل|الحاله|ريال");

    /** {ship or null, pay or null, the line without those words}. Weak words count only on a line of their own. */
    static String[] status(String line) {
        String n = norm(line).replaceAll("[\\u064B-\\u0652\\u0640]", " ");
        boolean[] cut = new boolean[n.length()];
        String ship = null, pay = null;
        Matcher m;
        if ((m = PICKUP.matcher(n)).find()) { ship = "pickup"; mark(cut, m); }
        else if ((m = SHIP.matcher(n)).find()) { ship = "ship"; mark(cut, m); }
        if ((m = COD.matcher(n)).find()) { pay = "cod"; mark(cut, m); }
        else if ((m = UNPAID.matcher(n)).find()) { pay = "unpaid"; mark(cut, m); }
        StringBuilder rest = new StringBuilder();
        for (int i = 0; i < n.length(); i++) if (!cut[i]) rest.append(n.charAt(i));
        // weak words ("مدفوع", "توصيل", "استلام") only when nothing else is on the line
        if (pay == null) {
            Matcher p = PAID.matcher(rest);
            if (p.find() && FILLER.matcher(PAID.matcher(rest).replaceAll(" ")).replaceAll("").isEmpty()) {
                pay = "paid";
                return new String[]{ship, pay, ""};
            }
        }
        if (ship == null) {
            String r = rest.toString().replaceAll("\\s+", " ").trim();
            if (r.matches("(?:الطلب\\s*)?(?:توصيل|شحن|يتم الشحن|يشحن)")) return new String[]{"ship", pay, ""};
            if (r.matches("(?:الطلب\\s*)?(?:استلام|يستلم|بيستلم|استلام شخصي|استلام من عندنا)")) return new String[]{"pickup", pay, ""};
        }
        if (ship == null && pay == null) return new String[]{null, null, line};
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < line.length(); i++) if (i >= cut.length || !cut[i]) out.append(line.charAt(i));
        String left = out.toString().replaceAll("\\s+", " ").trim();
        if (FILLER.matcher(left).replaceAll("").isEmpty()) left = "";
        return new String[]{ship, pay, left};
    }

    private static void mark(boolean[] cut, Matcher m) {
        do { for (int i = m.start(); i < m.end(); i++) cut[i] = true; } while (m.find());
    }

    static Order parse(String text) {
        Order o = new Order();
        o.id = System.currentTimeMillis();
        o.at = o.id;
        o.raw = text == null ? "" : text.trim();
        Catalog.Split sp = Catalog.split(o.raw); // «الطلب:» product lines are read apart, the rest as before
        o.items = sp.items;
        String t = latinDigits(sp.items.isEmpty() ? o.raw : sp.rest);
        ArrayList<String> addr = new ArrayList<>();
        String pending = null;
        for (String line0 : t.split("\\r?\\n")) {
            String line = line0.replace('\u200f', ' ').replace('\u200e', ' ').replace('\u202a', ' ').replace('\u202c', ' ').trim();
            // copied from WhatsApp with several messages: "[12:30, 19/11/2026] فلان: النص"
            Matcher wa = WA_PREFIX.matcher(line);
            if (wa.find()) line = line.substring(wa.end());
            line = line.replaceAll("^[\\s*•\\-–▪️🔹🔸📌✅]+", "").trim();
            if (line.isEmpty()) continue;
            // a greeting is not a name: "السلام عليكم فلان 🌹" → "فلان"
            line = GREETING.matcher(line).replaceFirst("").replaceAll("^[\\s،,!.:]+", "").trim();
            if (line.replaceAll("[^\\p{L}\\d]", "").isEmpty()) continue;
            // a heading, not a name: «طلب جديد» / «طلبية» / «عميل جديد» / «New order»
            if (HEADING.matcher(line.replaceAll("[^\\p{L}\\s]", " ").trim()).matches()) continue;
            if (!courierIn(line).isEmpty()) {
                line = COURIER_SMSA.matcher(COURIER_DHL.matcher(line).replaceAll(" ")).replaceAll(" ").trim()
                        .replaceAll("^(?:شحن|الشحن|عن طريق|مع|بـ?|شركة)?\\s*[:：\\-]?\\s*$", "").trim();
                if (line.replaceAll("[^\\p{L}\\d]", "").isEmpty()) continue;
            }

            { // «هدية» / «بوليصة» / «كاش»: taken out of the line
                String nl = norm(line);
                Matcher dm = DIRECT.matcher(nl);
                if (dm.find()) {
                    o.direct = true;
                    String left = dm.replaceAll(" ").replaceAll("[\\s\\p{P}\\p{S}]+", " ").trim()
                            .replaceAll("^(?:الطلب|طلب|الدفع|دفع|مع|و)?\\s*$", "").trim();
                    if (left.replaceAll("[^\\p{L}\\d]", "").isEmpty()) continue;
                }
            }

            // "الاسم" on its own line → the next line is the name
            String onlyLabel = labelOf(line.replaceAll("[:：\\-]+$", "").trim(), true);
            if (onlyLabel != null) { pending = onlyLabel; continue; }

            // "الاسم: فلان"
            Matcher kv = Pattern.compile("^([^:：]{2,22})\\s*[:：]\\s*(.+)$").matcher(line);
            String key = null;
            if (kv.find()) {
                key = labelOf(kv.group(1).trim(), true);
                if (key != null) line = kv.group(2).trim();
            }
            if (key == null && pending != null) key = pending;
            pending = null;

            // «مدفوع 700» / «تم التحويل 700 ريال»: paid, and the amount
            Matcher pa = PAID_AMT.matcher(latinDigits(line).trim());
            if (pa.matches()) {
                if (o.amount.isEmpty()) o.amount = pa.group(1).replaceAll("[,٬]", "").replace('٫', '.');
                line = "مدفوع";
            }
            // the total: "المبلغ 3000" / "الإجمالي: 3,000" / "3000 ريال"
            Matcher am = AMOUNT_LABEL.matcher(line);
            if (!am.find()) { am = AMOUNT_RIYAL.matcher(line); if (!am.find()) am = null; }
            if (am != null) {
                if (o.amount.isEmpty()) o.amount = am.group(1).replaceAll("[,٬]", "").replace('٫', '.');
                line = line.replace(am.group(), " ").replaceAll("^[\\s:：\\-]+|[\\s:：\\-]+$", "").trim();
                if (line.isEmpty() || line.matches("(?:المبلغ|الإجمالي|الاجمالي|المجموع|ريال)")) continue;
            }

            // "لايحتاج شحن" / "مدفوع": what the message says about shipping and payment
            String[] st = status(line);
            if (st[0] != null && "auto".equals(o.ship)) o.ship = st[0];
            if (st[1] != null && "auto".equals(o.pay)) o.pay = st[1];
            line = st[2];
            if (line.isEmpty()) continue;

            // pull out what we recognise anywhere in the line
            Matcher u = URL.matcher(line);
            if (u.find()) { if (o.location.isEmpty()) o.location = u.group(); line = line.replace(u.group(), " ").trim(); }
            String squashed = line.replaceAll("[\\s\\-()_.]", "");
            Matcher gp = PHONE_GULF.matcher(squashed.replace("+", "00").replaceAll("^0{3,}", "00"));
            if (gp.find() && o.phone.isEmpty()) {
                o.dial = gp.group(1); o.phone = gp.group(2);
                String rest = line.replaceAll("[\\d+_\\-()]", " ").replaceAll("(?i)phone|mobile|tel|whatsapp|جوال|الجوال|هاتف|رقم", " ");
                if (rest.replaceAll("[^\\p{L}\\d]", "").isEmpty()) continue;
                line = removeDigitsRun(line.replace('_', ' '), gp.group());
            }
            Matcher ph = PHONE.matcher(squashed);
            if (ph.find() && o.phone.isEmpty()) {
                o.phone = normPhone(ph.group());
                if (squashed.replace(ph.group(), "").replaceAll("[^\\p{L}\\d]", "").isEmpty()) continue;
                line = removeDigitsRun(line, ph.group());
            }
            Matcher sh = SHORT.matcher(line);
            if (sh.find() && o.shortAddr.isEmpty()) {
                o.shortAddr = (sh.group(1) + sh.group(2)).toUpperCase(Locale.ROOT);
                line = line.replace(sh.group(), " ").trim();
            }
            if (line.isEmpty()) continue;

            if ("name".equals(key)) { if (o.name.isEmpty()) o.name = line; else addr.add(line); }
            else if ("city".equals(key)) o.city = line;
            else if ("district".equals(key)) addr.add(line);
            else if ("short".equals(key)) { if (o.shortAddr.isEmpty()) o.shortAddr = line; }
            else if ("notes".equals(key)) o.notes = o.notes.isEmpty() ? line : o.notes + "\n" + line;
            else if ("phone".equals(key)) { /* number already taken above */ }
            else if (o.name.isEmpty() && !line.matches(".*\\d.*") && cityIn(line) == null && line.split("\\s+").length <= 6) { o.name = line; o.nameGuessed = true; }
            else addr.add(line);
        }

        // no «الطلب:» line: product lines are still found among the leftover lines
        if (o.items.isEmpty()) {
            // any leftover line is a product only once the customer's name is known (else it may be the name)
            boolean addrKnown = (!o.shortAddr.isEmpty() || "pickup".equals(o.ship)) && !o.name.isEmpty();
            for (java.util.Iterator<String> it = addr.iterator(); it.hasNext(); ) {
                String l = it.next();
                if (cityIn(l) != null && !addrKnown) continue;
                if (!Catalog.looksLikeItem(l, addrKnown && cityIn(l) == null)) continue;
                Catalog.Item ci = Catalog.item(l);
                if (ci != null && !ci.query.isEmpty()) { o.items.add(ci); it.remove(); }
            }
        }
        if (!o.direct && DIRECT.matcher(norm(o.raw)).find()) o.direct = true; // also on a «الطلب:» line
        if (o.direct && !"cod".equals(o.pay)) o.pay = "paid";
        String a = String.join(" - ", addr).trim();
        String pad = " " + norm(text.replace('_', ' ').replace('-', ' ')) + " ";
        for (String[] c : COUNTRIES) {
            for (int i = 2; i < c.length && o.country.isEmpty(); i++) if (indexOfWord(pad, norm(c[i])) >= 0) o.country = c[0];
            if (!o.country.isEmpty()) { if (o.dial.isEmpty()) o.dial = c[1]; break; }
        }
        if (o.country.isEmpty() && !o.dial.isEmpty()) o.country = countryOf(o.dial);
        if (o.intl()) { // a Gulf address: keep it whole for copying, no Saudi city guessing
            o.district = a.replace('_', ' ');
            o.name = o.name.replaceAll("[^\\p{L}\\p{M}\\s.'\\-]", " ").replaceAll("\\s{2,}", " ").trim();
            return o;
        }
        if (o.city.isEmpty()) {
            String[] found = cityIn(a);
            if (found != null) {
                o.city = found[0];
                int at = Integer.parseInt(found[1]), len = Integer.parseInt(found[2]);
                a = (a.substring(0, at) + " " + a.substring(at + len)).replaceAll("^[\\s\\-،,]+|[\\s\\-،,]+$", "").replaceAll("\\s{2,}", " ");
            }
        } else {
            String[] c = cityIn(o.city);
            if (c != null) o.city = c[0];
        }
        o.district = a;
        o.name = o.name.replaceAll("[^\\p{L}\\p{M}\\s.'\\-]", " ").replaceAll("\\s{2,}", " ").trim(); // no emojis in a name
        return o;
    }

    private static final Pattern GREETING = Pattern.compile(
            "^(?:السلام عليكم(?: ورحمة الله(?: وبركاته)?)?|سلام عليكم|مرحبا(?:ً)?|هلا(?: والله)?|اهلا(?: وسهلا)?|أهلا(?: وسهلا)?|حياك الله)(?=\\s|$|[،,!.])");

    /** Our own "your order is in" WhatsApp message, copied by mistake instead of an order. */
    /** «طلب دولي» and under it Salla order numbers (one or more): the numbers, in order, no repeats. */
    /** «طباعة بوليصة» + numbers: the labels already out, printed and sent again (nothing changed in the orders). */
    static boolean intlPrint(String text) {
        return text != null && text.replace("ـ", "").replace('ة', 'ه').replace('أ', 'ا').contains("طباعه بوليص");
    }
    /** «بوليصات» and under it order numbers: the labels already out, gathered in one PDF (nothing issued, nothing changed). */
    /** «إلغاء بوليصات» + numbers: those labels cancelled (nothing else changed). */
    static boolean isCancel(String text) {
        return text != null && java.util.regex.Pattern.compile("الغا[ءئ]?(?:ال)?بوليص").matcher(norm(text).replaceAll("\\s+", "")).find();
    }
    /** «تتبع بوليصات» + numbers (orders, or DHL tracking numbers themselves): each one's state on its courier's page. */
    static boolean isTrack(String text) {
        return text != null && java.util.regex.Pattern.compile("تتبع(?:ال)?بوليص").matcher(norm(text).replaceAll("\\s+", "")).find();
    }
    /** «عدة طلبات» then several order messages, a blank line between them. */
    static boolean isMulti(String text) {
        if (text == null) return false;
        String first = text.trim().split("\n", 2)[0];
        return norm(first).replaceAll("\\s+", "").contains("عدهطلبات");
    }
    static java.util.List<String> multiBlocks(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String[] parts = text.trim().split("\n", 2);
        if (parts.length < 2) return out;
        for (String b : parts[1].split("\n\\s*\n")) if (!b.trim().isEmpty()) out.add(b.trim());
        return out;
    }

    /** «بيانات طلبات» + numbers: the orders read and sent back as ready «طلب دولي جديد» messages (nothing changed). */
    static boolean isRead(String text) {
        return text != null && java.util.regex.Pattern.compile("بيانات(?:ال)?طلب").matcher(norm(text).replaceAll("\\s+", "")).find();
    }
    static java.util.List<String> readNos(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!isRead(text)) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<!\\d)(\\d{6,12})(?!\\d)").matcher(latinDigits(text));
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }
    static java.util.List<String> trackNos(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!isTrack(text) || isRead(text)) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<!\\d)(\\d{6,12})(?!\\d)").matcher(latinDigits(text));
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }
    static java.util.List<String> cancelNos(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!isCancel(text) || isTrack(text) || isRead(text)) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<!\\d)(\\d{6,12})(?!\\d)").matcher(latinDigits(text));
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }
    static java.util.List<String> labelsNos(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (text == null || isCancel(text) || isTrack(text) || isRead(text) || !norm(text).contains("بوليصات")) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<!\\d)(\\d{6,12})(?!\\d)").matcher(latinDigits(text));
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }
    static java.util.List<String> intlNos(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (text == null || isCancel(text) || isTrack(text) || isRead(text) || !(text.replace("ـ", "").contains("طلب دولي") || intlPrint(text))) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<!\\d)(\\d{6,12})(?!\\d)").matcher(latinDigits(text));
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }

    static boolean isOurConfirmation(String text) {
        String n = norm(text == null ? "" : text);
        return n.contains("تم اضافه طلبك") || n.contains("تم إضافه طلبك");
    }

    private static String labelOf(String s, boolean exact) {
        String n = norm(s);
        for (String[] g : LABELS)
            for (int i = 1; i < g.length; i++)
                if (n.equals(norm(g[i]))) return g[0];
        return null;
    }

    private static String removeDigitsRun(String line, String digits) {
        // drop the phone from a line like "عبدالله 0534004468" while keeping the words
        StringBuilder b = new StringBuilder();
        for (String w : line.split("\\s+")) if (!w.replaceAll("[\\-()+]", "").matches("\\d{4,}")) b.append(w).append(' ');
        return b.toString().trim();
    }

    static String normPhone(String p) {
        String d = p.replaceAll("\\D", "");
        if (d.startsWith("00966")) d = d.substring(5);
        else if (d.startsWith("966")) d = d.substring(3);
        if (d.startsWith("5") && d.length() == 9) d = "0" + d;
        return d;
    }

    static String latinDigits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= '٠' && ch <= '٩') b.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') b.append((char) ('0' + ch - '۰'));
            else b.append(ch);
        }
        return b.toString();
    }

    /** Same length as the input, so positions found in it match the original text. */
    static String norm(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case 'أ': case 'إ': case 'آ': b.append('ا'); break;
                case 'ة': b.append('ه'); break;
                case 'ى': b.append('ي'); break;
                case 'ـ': case '\u00A0': case '\u202F': case '\u2009': case '\u200B': case '\u200C': case '\u200D': b.append(' '); break;
                default: b.append(Character.toLowerCase(ch));
            }
        }
        return b.toString();
    }

    /** {canonical name, spelling variants...}; longer names are checked first. */
    private static final String[][] CITIES = {
            {"مكة المكرمة", "مكة المكرمة", "مكه المكرمه", "مكة المكرمه", "مكه المكرمة", "مكة", "مكه"},
            {"المدينة المنورة", "المدينة المنورة", "المدينه المنوره", "المدينة المنوره", "المدينه المنورة"},
            {"خميس مشيط", "خميس مشيط", "خميس"},
            {"حفر الباطن", "حفر الباطن", "حفر"},
            {"أبو عريش", "أبو عريش", "ابو عريش"},
            {"الرياض", "الرياض"}, {"جدة", "جدة", "جده"}, {"الدمام", "الدمام"}, {"الخبر", "الخبر"},
            {"الظهران", "الظهران"}, {"الطائف", "الطائف"}, {"تبوك", "تبوك"}, {"بريدة", "بريدة", "بريده"},
            {"عنيزة", "عنيزة", "عنيزه"}, {"الرس", "الرس"}, {"حائل", "حائل"}, {"أبها", "أبها", "ابها"},
            {"جازان", "جازان", "جيزان"}, {"نجران", "نجران"}, {"الباحة", "الباحة", "الباحه"},
            {"الجبيل", "الجبيل"}, {"الأحساء", "الأحساء", "الاحساء", "الحسا"}, {"الهفوف", "الهفوف"},
            {"المبرز", "المبرز"}, {"القطيف", "القطيف"}, {"ينبع", "ينبع"}, {"القنفذة", "القنفذة", "القنفذه"},
            {"الليث", "الليث"}, {"رابغ", "رابغ"}, {"سكاكا", "سكاكا"}, {"عرعر", "عرعر"}, {"القريات", "القريات"},
            {"الخرج", "الخرج"}, {"المجمعة", "المجمعة", "المجمعه"}, {"الزلفي", "الزلفي"}, {"شقراء", "شقراء"},
            {"الدوادمي", "الدوادمي"}, {"بيشة", "بيشة", "بيشه"}, {"محايل عسير", "محايل عسير", "محايل"},
            {"صبيا", "صبيا"}, {"بلجرشي", "بلجرشي"}, {"الوجه", "الوجه"}, {"الدرعية", "الدرعية", "الدرعيه"},
            {"رفحاء", "رفحاء"}, {"طريف", "طريف"}, {"الخفجي", "الخفجي"}, {"النعيرية", "النعيرية", "النعيريه"},
            {"بقيق", "بقيق", "أبقيق"}, {"رأس تنورة", "رأس تنورة", "راس تنوره"}, {"العلا", "العلا"},
            {"المدينة المنورة", "المدينة", "المدينه"},
    };

    /** {city, start, length} of the first known city in s, or null. */
    static String[] cityIn(String s) {
        if (s == null || s.isEmpty()) return null;
        String n = " " + norm(s) + " ";
        String[] best = null;
        int bestAt = Integer.MAX_VALUE;
        for (String[] c : CITIES)
            for (int i = 1; i < c.length; i++) {
                String v = norm(c[i]);
                int at = indexOfWord(n, v);
                if (at >= 0 && (at < bestAt || (at == bestAt && best != null && v.length() > Integer.parseInt(best[2])))) {
                    bestAt = at;
                    best = new String[]{c[0], String.valueOf(at - 1), String.valueOf(v.length())};
                }
            }
        return best;
    }

    /** Whole-word match in a space-padded string; "ال" glued to the front is allowed off. */
    private static int indexOfWord(String padded, String w) {
        int from = 0;
        while (true) {
            int at = padded.indexOf(w, from);
            if (at < 0) return -1;
            char before = padded.charAt(at - 1), after = at + w.length() < padded.length() ? padded.charAt(at + w.length()) : ' ';
            if (!Character.isLetter(before) && !Character.isLetter(after)) return at;
            from = at + 1;
        }
    }

    // ------------------------------------------------------------------ storage

    /** An order already created in Salla that looks like this one: same message, or same phone and amount within 7 days. */
    static Order sameAs(Context c, Order n) {
        String raw = n.raw.trim();
        for (Order o : all(c)) {
            if (o.id == n.id || !o.done || o.sallaNo.isEmpty()) continue;
            if (!raw.isEmpty() && raw.equals(o.raw.trim())) return o;
            boolean recent = Math.abs(n.at - o.at) < 7L * 24 * 3600_000L || Math.abs(System.currentTimeMillis() - o.at) < 7L * 24 * 3600_000L;
            if (recent && !n.phone9().isEmpty() && n.phone9().equals(o.phone9()) && !n.amount.isEmpty()
                    && latinDigits(n.amount).replaceAll("[^0-9.]", "").equals(latinDigits(o.amount).replaceAll("[^0-9.]", ""))) return o;
        }
        return null;
    }

    /** The active store's settings (🏪 «salla» for the first store, «salla_s2» … for the others). */
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("salla" + Stores.suffix(c), Context.MODE_PRIVATE); }

    static String money(float v) { return v == Math.rint(v) ? String.valueOf((int) v) : String.format(Locale.US, "%.2f", v); }

    JSONObject json() {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id).put("at", at).put("raw", raw).put("name", name).put("phone", phone).put("city", city)
                    .put("district", district).put("short", shortAddr).put("loc", location).put("notes", notes).put("done", done).put("sno", sallaNo).put("plink", payLink).put("total", total).put("amt", amount).put("ship", ship).put("pay", pay).put("cty", country).put("dial", dial).put("lblAt", labelAt).put("direct", direct).put("items", itemsJson());
        } catch (Exception ignored) {}
        return j;
    }

    static Order from(JSONObject j) {
        Order o = new Order();
        o.id = j.optLong("id");
        o.at = j.optLong("at", o.id);
        o.raw = j.optString("raw"); o.name = j.optString("name"); o.phone = j.optString("phone");
        o.city = j.optString("city"); o.district = j.optString("district"); o.shortAddr = j.optString("short");
        o.location = j.optString("loc"); o.notes = j.optString("notes"); o.done = j.optBoolean("done"); o.sallaNo = j.optString("sno"); o.payLink = j.optString("plink", ""); o.total = j.optString("total", "");
        o.amount = j.optString("amt"); o.ship = j.optString("ship", "auto"); o.pay = j.optString("pay", "auto"); o.direct = j.optBoolean("direct");
        o.country = j.optString("cty", ""); o.dial = j.optString("dial", "");
        o.labelAt = j.optLong("lblAt", 0);
        JSONArray ia = j.optJSONArray("items");
        if (ia != null) for (int k = 0; k < ia.length(); k++) { JSONObject x = ia.optJSONObject(k); if (x != null) o.items.add(Catalog.Item.of(x)); }
        return o;
    }

    /** Newest first. */
    static ArrayList<Order> all(Context c) {
        ArrayList<Order> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("orders", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(from(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return l;
    }

    static void saveAll(Context c, ArrayList<Order> l) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < l.size() && i < 100; i++) a.put(l.get(i).json());
        prefs(c).edit().putString("orders", a.toString()).apply();
    }

    static Order get(Context c, long id) {
        for (Order o : all(c)) if (o.id == id) return o;
        return null;
    }

    void save(Context c) {
        ArrayList<Order> l = all(c);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == id) { l.set(i, this); found = true; break; }
        if (!found) l.add(0, this);
        saveAll(c, l);
    }

    static void delete(Context c, long id) {
        ArrayList<Order> l = all(c);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id == id) l.remove(i);
        saveAll(c, l);
    }

    /** The order the bubble and Salla screen are working on. */
    static Order current(Context c) {
        long id = prefs(c).getLong("current", 0);
        Order o = id == 0 ? null : get(c, id);
        if (o != null) return o;
        for (Order x : all(c)) if (!x.done) return x;
        return null;
    }

    static void setCurrent(Context c, long id) { prefs(c).edit().putLong("current", id).apply(); }

    /** What's still needed before the order can go to Salla. */
    ArrayList<String> missing() {
        ArrayList<String> m = new ArrayList<>();
        if (name.trim().isEmpty()) m.add("الاسم");
        if (phone.replaceAll("\\D", "").length() < (dial.isEmpty() ? 9 : 7)) m.add("رقم الجوال");
        if ("ship".equals(ship) && !hasShort() && !intl()) m.add("العنوان الوطني المختصر (الطلب يحتاج شحن)");
        return m;
    }

    /** Without a national short address the order goes to Salla as «لا يتطلب شحن» (no address at all). */
    boolean hasShort() { return shortAddr.trim().matches("[A-Za-z]{4}\\d{4}"); }

    /**
     * A message arrived (shared or copied). If an unfinished order came in the last 10 minutes,
     * this message completes it (orders often come in two messages); otherwise it's a new order.
     */
    static Order receive(Context c, String text) {
        Order n = parse(text);
        long now = System.currentTimeMillis();
        for (Order o : all(c)) {
            if (o.done || o.raw.isEmpty() || now - o.at > 10 * 60_000L || (o.missing().isEmpty() && (o.hasShort() || o.intl()))) continue;
            // never into an order already in Salla, or a complete one (pickup/no shipping too), or another customer's
            if (!o.sallaNo.isEmpty() || o.missing().isEmpty()) continue;
            String a = o.phone.replaceAll("\\D", ""), b = n.phone.replaceAll("\\D", "");
            if (a.length() >= 7 && b.length() >= 7 && !a.endsWith(b.length() > 9 ? b.substring(b.length() - 9) : b) && !b.endsWith(a.length() > 9 ? a.substring(a.length() - 9) : a)) continue;
            o.merge(n);
            o.at = now;
            o.save(c);
            return o;
        }
        n.save(c);
        return n;
    }

    /** An unfinished order from the last 10 minutes that a new message may complete. */
    static boolean openRecent(Context c) {
        long now = System.currentTimeMillis();
        for (Order o : all(c)) if (!o.done && !o.raw.isEmpty() && now - o.at <= 10 * 60_000L && o.sallaNo.isEmpty() && !o.missing().isEmpty()) return true;
        return false;
    }

    /** Walk-in customer at the warehouse: no shipping, paid, typed by hand. */
    static Order manual(Context c) {
        Order o = new Order();
        o.id = System.currentTimeMillis();
        o.at = o.id;
        o.ship = "pickup";
        o.pay = "paid";
        o.save(c);
        return o;
    }

    private JSONArray itemsJson() {
        JSONArray a = new JSONArray();
        try { for (Catalog.Item i : items) a.put(i.json()); } catch (Exception ignored) {}
        return a;
    }

    void merge(Order n) {
        if (items.isEmpty() && !n.items.isEmpty()) items = n.items;
        raw = raw.isEmpty() ? n.raw : raw + "\n\n" + n.raw;
        if (!name.isEmpty() && !n.name.isEmpty() && n.nameGuessed) {
            // a second "name" line is really the address
            n.district = n.district.isEmpty() ? n.name : n.name + " - " + n.district;
        } else if (name.isEmpty()) name = n.name;
        if (phone.isEmpty()) { phone = n.phone; dial = n.dial; }
        if (country.isEmpty()) country = n.country;
        if (city.isEmpty()) city = n.city;
        if (district.isEmpty()) district = n.district;
        else if (!n.district.isEmpty() && !district.contains(n.district)) district = district + " - " + n.district;
        if (shortAddr.isEmpty()) shortAddr = n.shortAddr;
        if (location.isEmpty()) location = n.location;
        if (!n.notes.isEmpty()) notes = notes.isEmpty() ? n.notes : notes + "\n" + n.notes;
        if (amount.isEmpty()) amount = n.amount;
        if ("auto".equals(ship)) ship = n.ship;
        if ("auto".equals(pay)) pay = n.pay;
    }

    String title() { return name.isEmpty() ? (phone.isEmpty() ? "طلب بدون اسم" : phone) : name; }
}
