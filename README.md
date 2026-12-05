# صوتي — استوديو الصوت بالذكاء الاصطناعي

تطبيق أندرويد (Kotlin + Jetpack Compose، أقل إصدار Android 8 / minSdk 26) يعمل عبر واجهة ElevenLabs.

## الحصول على ملف APK

### الطريقة 1: GitHub Actions (بدون تثبيت أي شيء)
1. أنشئ مستودعاً **خاصاً (Private)** على GitHub (المفتاح موجود داخل `gradle.properties`).
2. ارفع محتويات هذا المجلد إليه (من الموقع: Add file ← Upload files، واسحب كل الملفات والمجلدات بما فيها `.github`).
3. يبدأ البناء تلقائياً من تبويب **Actions** (حوالي 5–8 دقائق).
4. عند الانتهاء ستجد الملف `Sawti.apk` في تبويب **Releases** — افتحه من الجوال ونزّله وثبّته مباشرة.

> لإبقاء المفتاح خارج الكود: احذف السطر `ELEVEN_API_KEY` من `gradle.properties`
> وأضفه كـ Secret باسم `ELEVEN_API_KEY` من Settings ← Secrets and variables ← Actions.

### الطريقة 2: Android Studio
افتح المجلد في Android Studio ثم: Build ← Build App Bundle(s) / APK(s) ← Build APK(s).
أو من الطرفية: `./gradlew assembleRelease` ← الملف في `app/build/outputs/apk/release/app-release.apk`.
(الخطوط تُنزَّل تلقائياً في GitHub Actions؛ محلياً ضع ملفات TTF في `app/src/main/res/font` بالأسماء المذكورة في ملف الـ workflow، وإلا يُستخدم خط النظام.)

## التوقيع
- ملف المفتاح: `app/sawti-release.jks` — الاسم المستعار `sawti` — كلمة المرور `SawtiStudio2026`.
- احتفظ بهذا الملف؛ التحديثات المستقبلية للتطبيق يجب أن تُوقَّع بنفس المفتاح.

## البنية
```
app/src/main/java/com/sawti/studio/
├── MainActivity.kt          نقطة الدخول، اتجاه RTL
├── MainViewModel.kt         الحالة وكل العمليات
├── data/ElevenApi.kt        كل نداءات ElevenLabs ورسائل الأخطاء العربية
├── data/KeyStore.kt         حفظ المفتاح بـ EncryptedSharedPreferences
├── data/Models.kt           النماذج والأصوات الاحتياطية
├── audio/AudioController.kt مشغّل واحد مشترك + Visualizer (48 عموداً)
├── audio/Recorder.kt        التسجيل من المايك (m4a)
└── ui/                      الثيم، الرأس والموجة، التبويبات الستة، النتائج
```
