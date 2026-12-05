# صوتي — المهام القادمة

## التحديث القادم (1.4)
- [ ] **زر تحديث داخل التطبيق (OTA):** فحص نسخة أحدث عند الفتح + زر «تحديث» يحمّل APK ويثبّته مباشرة.
  - الخطة: ينشر الـ workflow ملف `sawti/version.json` (versionCode, versionName, url, notes) + `Sawti.apk`
    على رابط ثابت عام (gh-pages في salla-releases عبر RELEASES_TOKEN، مثل نمط Salla).
  - في التطبيق: صلاحية REQUEST_INSTALL_PACKAGES، تنزيل عبر DownloadManager/OkHttp، تثبيت عبر FileProvider.
  - شرط مسبق: إزالة المفتاح الافتراضي المدمج من APK (ELEVEN_API_KEY فارغ) لأن ملف التحديث سيكون عاماً؛
    المستخدم يضع مفتاحه من الإعدادات (محفوظ مشفّراً، ولا يضيع مع التحديث).

## أفكار مؤجلة
- تصميم صوت بالوصف (Voice Design)
- الدبلجة
- مكتبة الأصوات
- ترجمات SRT
- فصل المتكلمين في التفريغ
- سجل ElevenLabs
- قص الصوت
- المفضلة
- نص طويل / كتاب صوتي
