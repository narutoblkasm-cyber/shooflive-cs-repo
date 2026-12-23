# شوف لايف (ShoofLive) — مستودع CloudStream مُحدَّث

مستودع مستقل يحتوي إضافة **شوف لايف** بعد تحديث موقع `www.shooflive.watch` لتخطيط HTML/CSS جديد ومشغّل جديد.
النسخة القديمة في مستودع `mehdigm` توقفت عن التشغيل لأنها كانت تبحث عن الروابط بدون `www.` وعن مشغّل `albaplayer` القديم.

## ما الذي أُصلِح؟

| المشكلة | الحل |
| --- | --- |
| كل روابط الموقع أصبحت تبدأ بـ `www.` فلم تعد البطاقات تُقرأ | تحديث `CARD_LINK_RE` لقبول `www.` ونطاقات الموقع، وتوحيد كل الروابط إلى `https://www.shooflive.watch/...` |
| الصفحة الرئيسية أصبحت تعتمد على شريط `slx-slide` | قراءة شرائح الميزات وعرضها في قسم «مميزات شوف لايف» |
| المشغّل الجديد `shooof.online/play/<slug>` بدل `/albaplayer/` | قراءة قائمة السيرفرات من `<script id="sp-data">` (`servers[].src`) مع دعم `/embed/<id>/` و`noscript` كبديل |
| `ld+json` الأول على صفحة الحلقة هو `Organization` لا `VideoObject` | اختيار بلوك `VideoObject` لاستخراج صورة الحلقة و`embedUrl` |
| روابط REST للبحث تعيد `www.shooflive.watch\/...` | توحيدها عبر `canonicalUrl` |
| Referer الخاص بـ VOE كان اسم نطاق فقط | تحويله إلى رابط كامل `https://.../` |

مستخرجات `cdnplus.sbs` (P.A.C.K.E.R.) و`voe.sx` (إعادة توجيه + فك تشفير) تعمل كما هي وتم التحقق منها على صفحات حيّة.

## التثبيت في CloudStream

### 1) انشر المستودع على حسابك في GitHub
1. أنشئ مستودعًا جديدًا باسم `shooflive-cs-repo` (أو أي اسم تريده).
2. ارفع محتويات هذا المجلد إليه على الفرع `main`.
3. **قبل الرفع** شغّل أداة ضبط الروابط باسم حسابك:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\setup-repo.ps1 -User YOUR_GITHUB_USER
   ```
   (أو استبدل `__GITHUB_USER__` و`__GITHUB_REPO__` يدويًا في `repo.json` و`plugins.json`.)
4. انتظر حتى ينهي **GitHub Actions** (`Build ShoofLive Plugin`) بناء الملف `build/ShoofLive.cs3` وتحديث `fileSize` تلقائيًا.

### 2) أضف المستودع داخل CloudStream
- **بالرابط المباشر (الأسرع):**
  الإعدادات ← المستودعات (Repos) ← «+» ← أدخل:
  ```
  https://raw.githubusercontent.com/YOUR_GITHUB_USER/shooflive-cs-repo/main/repo.json
  ```
- **أو بالـ Shortcode:**
  سجّل shortcode جديدًا في [سجل مستودعات CloudStream](https://recloudstream.github.io/repos/) يشير إلى رابط `repo.json` أعلاه، ثم أدخل الاسم المختصر في التطبيق.

بعدها ابحث عن **«شوف لايف (ShoofLive)»** في قائمة الإضافات وثبّتها (الإصدار `3`).

## البناء محليًا

يتطلب Android SDK وJDK 17 وGradle 8.9:

```bash
gradle :ShoofLive:testDebugUnitTest :ShoofLive:make
```

ناتج البناء: `ShoofLive/build/ShoofLive.cs3` (يُنسخ تلقائيًا إلى `build/` بواسطة GitHub Actions).

## فحص المحلّل بدون Android

```bash
node scripts/verify-parser.mjs
```

يفحص القواعد مقابل نماذج HTML حقيقية محفوظة في `fixtures/`.

## ملاحظات

- الكود مبني على إضافة `ShoofLive` الأصلية من مستودع `mehdigm4life/mehdigm-stream` مع تحديثات التوافق المذكورة أعلاه.
- ملفات `fixtures/` هي نسخ من صفحات عامة لأغراض اختبار المحلّل فقط؛ يمكن حذفها إذا أردت تصغير المستودع (لكنtests الوحدة تعتمد عليها).
