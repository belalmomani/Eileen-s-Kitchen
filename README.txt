خطوات النشر على Google Play (مرة واحدة ثم تتكرر البناءات تلقائيًا):

1) أنشئ مستودعًا PRIVATE على github.com وارفع محتويات هذا المجلد كما هي (بما فيها .github).
2) Actions ← "Create Upload Keystore (run ONCE)" ← Run workflow. شغّله مرة واحدة فقط.
   نزّل الملف المضغوط UPLOAD-KEYSTORE-KEEP-PRIVATE من Artifacts (يُحذف خلال يوم)،
   واحفظ نسخة من upload-keystore.jks في مكان آمن خارج GitHub.
3) Settings ← Secrets and variables ← Actions ← أضف 4 أسرار بالقيم الموجودة في secrets-to-add.txt:
   KEYSTORE_B64 ، KEYSTORE_PASSWORD ، KEY_ALIAS ، KEY_PASSWORD
4) Actions ← "Build Play Release" ← Run workflow. نزّل EileensKitchen-PlayStore-AAB وارفعه إلى Play Console.
   (إن ظهر اسم الملف TEST-ONLY فهذا يعني أن الأسرار لم تُضَف بشكل صحيح.)
5) فعّل "Play App Signing" عند أول رفع (افتراضي). مفتاح الرفع هذا قابل لإعادة التعيين من Google إن ضاع.

عند كل إصدار جديد: ارفع versionCode في app/build.gradle (1 ← 2 ← 3 ...).

==== مهم جدًا: ثبات التوقيع ====
- مفتاح الرفع يُنشأ مرة واحدة فقط. بعد أن تضيف الأسرار الأربعة لا تشغّل "Create Upload Keystore" مرة ثانية (الملف نفسه يرفض ذلك).
- احفظ نسخة من upload-keystore.jks و secrets-to-add.txt خارج GitHub (الـ Artifact يُحذف بعد يوم).
- كل بناء يطبع بصمة المفتاح في ملخص التشغيل (Summary). يجب أن تكون نفسها في كل إصدار.
- إذا ضاع المفتاح: Play Console ← Setup ← App signing ← Request upload key reset، وارفع upload_certificate.pem الخاص بالمفتاح الجديد.
