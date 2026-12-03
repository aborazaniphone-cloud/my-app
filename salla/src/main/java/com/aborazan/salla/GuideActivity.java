package com.aborazan.salla;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import static com.aborazan.salla.Ui.*;

/** 📘 دليل الرسائل: how the order message should look for each case, with examples to copy. */
public class GuideActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(TEAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TEAL);
        header.setPadding(dp(this, 18), dp(this, 14), dp(this, 18), dp(this, 14));
        header.addView(tv(this, "📘 دليل الرسائل", 24, WHITE, true));
        header.addView(tv(this, "كيف تكون رسالة الطلب في كل حالة — انسخ المثال وجرّبه", 13, MINT, false));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = column(this);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout rules = card(this);
        rules.setBackground(round(this, PALE, 16));
        rules.addView(tv(this, "📌 القواعد الذهبية", 17, TEAL, true));
        rules.addView(body(
                "• الجوال يبدأ بـ 05\n"
              + "• العنوان الوطني المختصر (4 حروف و4 أرقام مثل RRRD2929) لازم إذا الطلب يحتاج شحن\n"
              + "• المبلغ = الإجمالي النهائي على العميل (الشحن والرسوم داخلة فيه). ما كتبته؟ يحط السعر الافتراضي\n"
              + "• المنتج: اسمه في سطر لحاله. الخيار بين قوسين (أوقية)، والكمية ×2 أو 2× أو «عدد 2» بعد الاسم\n"
              + "• عنوانه مكتوب بالكلام (مو مختصر)؟ اكتب «الطلب:» فوق المنتجات أو حط الكمية ×1 عشان ما يختلط بالعنوان\n"
              + "• الدفع: «مدفوع» / «تم التحويل» — «غير مدفوع» — «الدفع عند الاستلام» / «كاش»\n"
              + "• الطلب على أكثر من رسالة: انسخ كل وحدة واضغط الفقاعة خلال 10 دقايق، وهو يجمعهم"));
        col.addView(rules);

        item(col, "١. مدفوع + شحن", "العميل دفع والطلب ينشحن",
                "محمد\n0551234567\nRRRD2929\nميني مستكه\nمدفوع 200",
                "ينشئ الطلب ويرسل للعميل الرسالة والفاتورة. وإذا ضغطت 📦 يصدر البوليصة ويرسلها.");
        item(col, "٢. غير مدفوع (رابط دفع)", "العميل بيدفع بعدين",
                "محمد\n0551234567\nRRRD2929\nميني مستكه\nغير مدفوع 200",
                "ينشئ الطلب ويرسل للعميل رابط الدفع. ما يصدر بوليصة لين يدفع.");
        item(col, "٣. الدفع عند الاستلام", "العميل يدفع للمندوب",
                "محمد\n0551234567\nRRRD2929\nميني مستكه\nالدفع عند الاستلام 220",
                "يحط رسوم الدفع عند الاستلام، والإجمالي يطلع 220 بالضبط.");
        item(col, "٤. بدون شحن (استلام)", "العميل يستلم من المحل أو المستودع",
                "محمد\n0551234567\nلا يحتاج شحن\nميني مستكه\nمدفوع 200",
                "الطلب «لا يتطلب شحن» وما يحتاج عنوان.");
        item(col, "٥. أكثر من منتج وكميات", "أكثر من منتج في نفس الطلب",
                "محمد\n0551234567\nRRRD2929\nميني مستكه ×2\nطيب كانوج عدد 1\nمدفوع 750",
                "يضيف كل منتج بكميته، والإجمالي يطلع 750.");
        item(col, "٥ب. منتج له خيارات (وزن، لون، مقاس…)", "المنتج في سلة فيه خيارات تختار منها",
                "محمد\n0551234567\nRRRD2929\nدقة العود الهندي (أوقية) ×2\nمدفوع 150",
                "يختار «أوقية 28 جرام» في نافذة خيارات سلة. أكثر من خيار: (أحمر، XL). ما كتبت خيار أو ما طابق؟ يوقف ويقول لك الخيارات الموجودة.");
        item(col, "٦. بدون مبلغ", "تبي السعر الافتراضي من سلة",
                "محمد\n0551234567\nRRRD2929\nميني مستكه\nمدفوع",
                "يحط سعر المنتج في سلة والشحن الافتراضي.");
        item(col, "٧. بوليصة لطلب انعمل قبل", "الطلب في سلة وتبي بوليصته",
                null,
                "انسخ رسالة التأكيد اللي أرسلها التطبيق للعميل (فيها رقم الطلب #…) واضغط الفقاعة — يصدر البوليصة ويرسلها.");
        item(col, "٧ب. طلب دولي جديد (قطر، الإمارات، الكويت، البحرين، عُمان)", "طلب دولي من الواتساب — ينشئه من الصفر",
                "خالد\n+974 5512 3456\nقطر - الدوحة - الوكرة\nدهن عود (ربع تولة)\nDHL\nمدفوع 500",
                "الرقم لازم بمفتاح الدولة. المبلغ بالريال السعودي. اكتب سمسا أو أرامكس أو DHL — ما كتبت؟ ياخذ شركة الشحن الدولية من ⚙️ إعدادات متجري (سمسا). ينشئ الطلب (الدولة والخريطة والحقول بالإنجليزي) ويرسل للعميل، وإذا مدفوع يكمل: العينة ← البوليصة ← الفاتورة الإنجليزية وجهّزوا لرقمك.");
        item(col, "٨. طلبات دولية", "طلبات منشأة في سلة بانتظار المراجعة",
                "طلب دولي\n302262836\n302265060",
                "يبدّل المنتجات بالعينة، يصلّح العنوان، يصدر البوليصة (الشركة المكتوبة جنب الرقم أو في الرسالة، وإلا الافتراضية) — والأوراق (البوليصة + الفاتورة بالإنجليزي + جهّزوا) لرقمك أنت.");
        item(col, "٩. إعادة طباعة بوليصة", "طلب دولي بوليصته صادرة",
                "طباعة بوليصة\n302262836",
                "يعيد إرسال البوليصة والفاتورة الإنجليزية وقائمة التجهيز — بدون ما يغيّر شي في الطلب.");
        item(col, "١٠. طباعة بوليصات مجموعة طلبات", "بوليصاتها صادرة من قبل",
                "بوليصات\n303724825\n303708721\n303704608",
                "يجمع البوليصات الصادرة كلها في ملف PDF واحد ويرسله لرقمك — اللي ما لها بوليصة ما يصدرها، يقول لك «ما هي صادرة» بس.");
        item(col, "١٣. عدة طلبات دفعة وحدة", "عندك رسائل طلبات كثيرة",
                "عدة طلبات\n\nالاسم: …\nالجوال: …\n…\n\nالاسم: …\nالجوال: …\n…",
                "أول سطر «عدة طلبات»، وبين كل طلب والثاني سطر فاضي. يطلع لك قائمة، تختار 🤖 أنشئها كلها أو 📦 مع البوليصات، ويسويها ورا بعض ويرسل لك: الاسم ← رقم الطلب، ورسالة «طلب دولي» جاهزة للدولية.");
        item(col, "١٢. تتبع بوليصات", "تبي تعرف وين وصلت الشحنات",
                "تتبع بوليصات\n303505460\n303510467",
                "يفتح كل طلب ياخذ رقم التتبع، ويقرأ صفحة الشركة (DHL / أرامكس / سمسا) ويرسل لك: راجعة، في الجمارك، ماشية، وصلت. تقدر تحط رقم تتبع DHL (10 أرقام) بدل رقم الطلب.");
        item(col, "١١. إلغاء بوليصات", "بوليصات صادرة تبي تلغيها",
                "إلغاء بوليصات\n303505460\n303510467",
                "يسألك مرة قبل ما يبدأ، ويلغي كل بوليصة ويصبر لين سلة تقول «تم»، ويفتح الطلب من جديد يتأكد إن رقم التتبع راح. بعدها تقدر تصدرها بشركة ثانية بـ«طلب دولي» + الأرقام + اسم الشركة.");

        LinearLayout warn = card(this);
        warn.setBackground(round(this, 0xFFFBE9E5, 16));
        warn.addView(tv(this, "⚠️ أخطاء شائعة", 17, RED, true));
        warn.addView(body(
                "• نزل المنتج الافتراضي بدل منتجك ← اسم المنتج ما انفهم: حطه في سطر لحاله، واكتب فوقه «الطلب:» أو بعده ×1\n"
              + "• نسيت العنوان المختصر ← «الطلب ناقص: العنوان الوطني المختصر» — انسخ رسالة العنوان واضغط الفقاعة\n"
              + "• نسخت رسالة قديمة ← «هذا الطلب انضاف من قبل #…»\n"
              + "• الطلب الدولي وقف عند العنوان ← اضغط «انسخ الصفحة» وأرسلها، أو كمّل العنوان بيدك وبعدين «طلب دولي + الرقم»\n"
              + "• وقف في النص ← اضغط الشريط الأحمر وشوف السجل، أو ⏹ لإيقافه"));
        col.addView(warn);

        setContentView(root);
    }

    private TextView body(String s) {
        TextView t = tv(this, s, 14, INK, false);
        t.setPadding(0, dp(this, 6), 0, 0);
        return t;
    }

    private void item(LinearLayout col, String title, String when, String example, String does) {
        LinearLayout c = card(this);
        c.addView(tv(this, title, 17, TEAL, true));
        c.addView(tv(this, when, 13, MUTED, false));
        if (example != null) {
            TextView ex = tv(this, example, 15, INK, false);
            ex.setTypeface(Typeface.MONOSPACE);
            ex.setBackground(round(this, 0xFFDCF8C6, 12));
            ex.setPadding(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));
            ex.setTextIsSelectable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(this, 8), 0, dp(this, 6));
            c.addView(ex, lp);
            c.addView(button(this, "📋 انسخ المثال", TEAL, WHITE, v -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("مثال", example));
                Toast.makeText(this, "✅ نسخته — الصقه في الواتساب وجرّب", Toast.LENGTH_SHORT).show();
            }), full(this, 40, 2));
        }
        TextView d = tv(this, "← " + does, 13, GREEN2, false);
        d.setPadding(0, dp(this, 8), 0, 0);
        c.addView(d);
        col.addView(c);
    }
}
