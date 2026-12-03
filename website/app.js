const copy = {
  en: {
    navFeatures:"Features",navPrivacy:"Privacy",navFaq:"FAQ",download:"Download",
    heroTitle:"Your calls.<br><span>Your rules.</span>",
    heroText:"A focused call-assistant workspace for your profile, voice messages and call records — with local-first data controls.",
    downloadApk:"Download APK",exploreFeatures:"Explore features",heroNote:"Android installation package · Manual installation",
    trustLocal:"Your profile and records stay on your phone",trustVoice:"Import, record and preview audio",trustAndroid:"Built as a native Android app",
    featuresEyebrow:"MADE FOR YOUR WORKFLOW",featuresTitle:"A calmer way to manage call workflows.",featuresText:"Keep the essentials together, without sending your private call data to a cloud dashboard.",
    featureOneTitle:"One clear control",featureOneText:"A master switch keeps the configured workflow preference visible and easy to pause.",
    featureTwoTitle:"Your voice, ready",featureTwoText:"Import an audio file or record a message with your phone microphone, then preview it in the app.",
    featureThreeTitle:"Private by design",featureThreeText:"Profile settings and the app's own call records are stored locally, with backup export and restore.",
    privacyEyebrow:"YOUR DATA, YOUR DEVICE",privacyTitle:"Private information belongs on your phone.",
    privacyText:"Qunswer's starter app stores profile preferences, imported voice files and its own records on the device. Backups are created only when you choose to export them.",
    privacyFine:"Call automation and WhatsApp delivery are not enabled in this starter release. See the technical notes before relying on call handling.",
    downloadEyebrow:"GET QUNSWER",downloadTitle:"Start with your own workspace.",downloadText:"Download the Android APK from the latest published release. Manual installation is required.",
    comingSoon:"Coming soon",privacyPolicy:"Privacy policy",faqTitle:"Is automatic call audio enabled?",faqText:"Not in this starter build. Caller-audible audio and automated WhatsApp delivery require additional supported telephony and provider integration."
  },
  ar: {
    navFeatures:"المميزات",navPrivacy:"الخصوصية",navFaq:"الأسئلة",download:"تحميل",
    heroTitle:"مكالماتك.<br><span>بإدارتك.</span>",
    heroText:"مساحة منظمة لإدارة ملفك ورسائلك الصوتية وسجلاتك، مع أولوية حفظ البيانات محليًا على هاتفك.",
    downloadApk:"تحميل APK",exploreFeatures:"استكشف المميزات",heroNote:"حزمة أندرويد · تثبيت يدوي",
    trustLocal:"ملفك وسجلاتك محفوظة على هاتفك",trustVoice:"استيراد وتسجيل ومعاينة الصوت",trustAndroid:"تطبيق أندرويد أصلي",
    featuresEyebrow:"مصمم لطريقة عملك",featuresTitle:"طريقة أكثر هدوءًا لإدارة المكالمات.",featuresText:"اجمع الأدوات الأساسية دون رفع بيانات مكالماتك الخاصة إلى لوحة تحكم سحابية.",
    featureOneTitle:"زر تحكم واضح",featureOneText:"مفتاح رئيسي لإظهار حالة التفعيل وإيقاف الإعدادات مؤقتًا.",
    featureTwoTitle:"رسالتك الصوتية جاهزة",featureTwoText:"استورد ملفًا صوتيًا أو سجّل رسالة بميكروفون الهاتف ثم استمع إليها داخل التطبيق.",
    featureThreeTitle:"الخصوصية أولًا",featureThreeText:"تُحفظ إعدادات الملف والسجلات التي ينشئها التطبيق محليًا مع إمكانية النسخ الاحتياطي والاستعادة.",
    privacyEyebrow:"بياناتك على جهازك",privacyTitle:"بياناتك الخاصة مكانها هاتفك.",
    privacyText:"يحفظ الإصدار التمهيدي إعدادات الملف والملفات الصوتية المستوردة والسجلات التي ينشئها التطبيق على الجهاز. لا يتم إنشاء نسخة احتياطية إلا باختيارك.",
    privacyFine:"الرد الآلي على المكالمات وإرسال واتساب غير مفعلين في هذه الحزمة التمهيدية. راجع الملاحظات التقنية قبل الاعتماد على إدارة المكالمات.",
    downloadEyebrow:"احصل على Qunswer",downloadTitle:"ابدأ بمساحة العمل الخاصة بك.",downloadText:"حمّل APK من أحدث إصدار منشور. يتطلب التثبيت اليدوي.",
    comingSoon:"قريبًا",privacyPolicy:"سياسة الخصوصية",faqTitle:"هل تشغيل الصوت داخل المكالمة مفعل؟",faqText:"ليس في هذه الحزمة التمهيدية. تشغيل الصوت للمتصل وإرسال واتساب آليًا يحتاجان إلى تكامل إضافي مدعوم مع الاتصالات ومزود الخدمة."
  }
};
let lang = "en";
function applyLanguage(next) {
  lang = next;
  document.documentElement.lang = next;
  document.documentElement.dir = next === "ar" ? "rtl" : "ltr";
  document.querySelectorAll("[data-i18n]").forEach(el => {
    const key = el.dataset.i18n;
    if (copy[next][key]) el.innerHTML = copy[next][key];
  });
  document.getElementById("languageToggle").textContent = next === "en" ? "العربية" : "English";
}
document.getElementById("languageToggle").addEventListener("click", () => applyLanguage(lang === "en" ? "ar" : "en"));
document.getElementById("year").textContent = new Date().getFullYear();

const config = window.QUNSWER_CONFIG || {};
const repo = config.githubRepository || "";
const validRepo = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repo) && !repo.startsWith("YOUR_");
const downloadUrl = validRepo ? `https://github.com/${repo}/releases/latest/download/Qunswer.apk` : "";
const downloadButton = document.getElementById("downloadButton");
const heroDownload = document.getElementById("heroDownload");
const status = document.getElementById("downloadStatus");
if (downloadUrl) {
  downloadButton.href = downloadUrl;
  heroDownload.href = downloadUrl;
  status.textContent = "";
} else {
  downloadButton.href = "#";
  heroDownload.href = "#download";
  status.textContent = "Set your GitHub repository in website/config.js after creating it to activate APK downloads.";
}
const playButton = document.getElementById("playButton");
if (config.playStoreUrl) {
  playButton.href = config.playStoreUrl;
  playButton.target = "_blank";
  playButton.rel = "noopener";
  playButton.removeAttribute("aria-disabled");
} else {
  playButton.addEventListener("click", e => e.preventDefault());
}
applyLanguage("en");
