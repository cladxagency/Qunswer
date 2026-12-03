# دليل التنفيذ خطوة بخطوة — Qunswer

## الجزء الأول: تجهيز GitHub
1. نزّل ملف ZIP على الهاتف أو الكمبيوتر.
2. فك الضغط من تطبيق الملفات/مستكشف الملفات. لا ترفع ملف ZIP وحده؛ GitHub لا يفك ضغطه تلقائيًا داخل المستودع.
3. افتح GitHub وسجّل الدخول.
4. اضغط New repository، واكتب الاسم `Qunswer`.
5. اجعل المستودع Public أو Private حسب اختيارك، ولا تضف README تلقائيًا.
6. افتح المستودع ثم Add file ثم Upload files.
7. ارفع محتويات المجلد بعد فك الضغط، بما فيها المجلد المخفي `.github`.
8. اضغط Commit changes.

## الجزء الثاني: بناء APK
1. افتح تبويب Actions في مستودع Qunswer.
2. إذا ظهر زر Enable workflows فاضغطه.
3. افتح Android Build.
4. اضغط Run workflow ثم Run workflow.
5. انتظر حتى تتحول النتيجة إلى أخضر.
6. افتح نتيجة التشغيل الناجح.
7. من Artifacts نزّل `Qunswer-debug-apk`.
8. فك ضغط ملف Artifact وثبّت `app-debug.apk` على هاتف اختبار.
9. هذه نسخة Debug للاختبار وليست إصدارًا نهائيًا موقعًا للنشر.

## الجزء الثالث: نشر الموقع على Cloudflare Pages
1. افتح Cloudflare Dashboard.
2. اختر Workers & Pages ثم Create ثم Pages ثم Connect to Git.
3. امنح Cloudflare صلاحية الوصول إلى مستودع Qunswer.
4. اختر مستودع Qunswer والفرع `main`.
5. اضبط Root directory على `website`.
6. اترك Build command فارغًا، ومجلد الإخراج `.`.
7. اضغط Save and Deploy.
8. بعد النشر افتح رابط `pages.dev` وتأكد من ظهور الموقع.

## الجزء الرابع: تفعيل زر تنزيل APK
1. افتح `website/config.js` داخل GitHub.
2. اضغط Edit.
3. استبدل `YOUR_GITHUB_USERNAME/Qunswer` باسم حسابك ومستودعك الفعلي، مثل `my-account/Qunswer`.
4. احفظ التعديل عبر Commit changes.
5. انتظر إعادة نشر Cloudflare Pages.

## الجزء الخامس: إعداد إصدار APK موقع
لا تشارك ملف التوقيع أو كلمات مروره مع أي شخص. من الكمبيوتر يمكن إنشاء مفتاح توقيع باستخدام أداة Android Studio الرسمية، أو الاستعانة بمطور موثوق. حوّل ملف keystore إلى Base64 بأداة موثوقة دون رفعه إلى مستودع GitHub. ثم أضف القيم التالية من Settings → Secrets and variables → Actions → New repository secret:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

بعدها افتح Actions → Android Signed Release → Run workflow، وأدخل tag مثل `v0.1.0`. سيظهر APK ضمن GitHub Releases. لا تشغّل هذا المسار قبل إعداد الأسرار ومراجعة ملف التوقيع.

## الجزء السادس: ما يلزم منك لاختبار الاتصال
- هاتف Android فعلي وشريحة SIM.
- هاتف ثانٍ للاتصال التجريبي.
- تسجيل صوتي تجريبي لا يحتوي معلومات شخصية.
- اختبار مستوى الصوت والسماعة والبلوتوث وسماعة الرأس.
- تأكيد أن المتصل يسمع التسجيل من هاتفه الثاني. معاينة الملف داخل Qunswer لا تثبت وصوله إلى المتصل.
- لا تفعّل الرد الآلي على رقم عمل حقيقي قبل نجاح جميع الاختبارات.

## الجزء السابع: Google Play لاحقًا
- إنشاء حساب Play Console واستكمال التحقق.
- تجهيز صفحة المتجر والأيقونة ولقطات الشاشة.
- نشر سياسة خصوصية صحيحة ومطابقة للوظائف الفعلية.
- تعبئة Data safety وإعلانات الأذونات بدقة.
- بناء AAB موقع والاحتفاظ بمفتاح التوقيع.
- استيفاء متطلبات الاختبار المغلق التي تظهر لحسابك في Play Console.
- مراجعة سياسة أذونات Call Log/Phone؛ لا تضف أذونات سجل المكالمات لمجرد تسهيل التطوير.
