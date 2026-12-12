<div align="center">

# ✨ NEXORA

**كل نماذج الذكاء الاصطناعي المجانية في تطبيق أندرويد واحد: نص، صور، فيديو وملفات.**

*Every free AI model in one native Android app: text, images, video and files.*

![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![Build](https://github.com/Engibrahim527/NEXORA/actions/workflows/android.yml/badge.svg)](https://github.com/Engibrahim527/NEXORA/actions)

### [⬇️ تنزيل آخر نسخة (APK)](https://github.com/Engibrahim527/NEXORA/releases/latest)

</div>

---

## 🚀 المميزات

| | الميزة | التفاصيل |
|---|---|---|
| 💬 | **محادثة فورية** | الرد يظهر كلمة بكلمة، مع Markdown كامل (جداول، كود، قوائم) ونص قابل للتحديد |
| 🖼️ | **فهم الصور** | صور بدقة عالية حتى 2048px مع تصحيح الاتجاه، والتقاط مباشر من الكاميرا |
| 🎬 | **فهم الفيديو** | استخراج حتى 48 إطاراً موزعة على مدة الفيديو مع الطوابع الزمنية والدقة والمدة، فيحلّل النموذج الحركة والأحداث لحظة بلحظة |
| 📄 | **قراءة PDF** | كل صفحة تُعرض كصورة عالية الدقة، فتُقرأ الجداول والرسوم والمستندات الممسوحة ضوئياً |
| 📊 | **مستندات Office** | Word وExcel وPowerPoint وODF، مع استخراج النص والجداول والشرائح |
| 💻 | **ملفات الكود والنص** | أكثر من 60 امتداداً (Kotlin، Python، JSON، CSV…) |
| 👁️ | **جسر الرؤية** | إذا اخترت نموذجاً نصياً فقط، يصف نموذج رؤية الصور والفيديو بتفصيل كامل ويمرّر الوصف له. **كل نموذج يستطيع "رؤية" المرفقات** |
| ↻ | **التبديل التلقائي** | إذا تعطّل نموذج أو بلغ حد الاستخدام، يكمل نموذج مجاني آخر دون تدخل منك |
| ⚔️ | **ساحة النماذج** | سؤال واحد تجيب عنه كل النماذج بالتوازي، مع مقارنة السرعة والجودة، ثم **دمج أفضل إجابة** بواسطة نموذج حَكَم |
| 📚 | **السكلز والمستودعات** | ثبّت سكلز (`SKILL.md`) أو أي مستودع من GitHub **مرة واحدة**، فيُخزَّن ويُفهرس على الجهاز. مع كل سؤال يختار المحرك السكلز والملفات المناسبة لموضوعه، ويضيفها للسياق، ويعرض المصادر تحت الإجابة |
| 🧠 | **عرض التفكير** | يعرض خطوات تفكير النماذج التي تدعم ذلك (Qwen3 وDeepSeek R1 وغيرها) |
| 🗂️ | **سجل المحادثات** | بحث، تثبيت، إعادة تسمية، حذف، تعديل رسالة وإعادة إرسالها، وإعادة توليد الرد |
| 🎙️ | **إدخال صوتي** | تحدّث بدل الكتابة |
| 📤 | **المشاركة إلى التطبيق** | شارك صورة أو فيديو أو ملفاً من أي تطبيق إلى NEXORA مباشرة |
| 🔄 | **تحديثات تلقائية** | التطبيق ينبّهك عند صدور نسخة جديدة على GitHub |
| 🔒 | **الأمان** | المفتاح مشفّر بـ Android Keystore على جهازك ولا يُرفع إلى المستودع أبداً |
| 🌍 | **عربي وإنجليزي** | واجهة RTL كاملة، ووضع فاتح وداكن |

## 📚 المعرفة: السكلز والمستودعات

افتح **القائمة ← المعرفة**، وألصق أي رابط من GitHub، ثم اضغط **تثبيت**:

| ما تضيفه | مثال | ما يحدث |
|---|---|---|
| مستودع سكلز | `anthropics/skills` | كل مجلد فيه `SKILL.md` يتحول إلى سكل مستقل يمكن تفعيله أو تعطيله، وملفاته المرجعية تُفهرس أيضاً |
| مجلد أو ملف واحد | `github.com/o/r/tree/main/skills/pdf` | يثبّت هذا الجزء فقط |
| مستودع كود أو توثيق | `github.com/o/r` | تُفهرس كل الملفات النصية، ويُتجاهل `node_modules` و`build` والملفات الثنائية |

**كيف يختار المحرك المصادر لكل سؤال:**
1. **@الإشارة:** اكتب `@اسم-السكل` أو `@اسم-المستودع` لفرض استخدامه.
2. **التوجيه الذكي:** يقرأ النموذج فهرس السكلز والمستودعات، فيختار المناسب ويولّد كلمات بحث بالإنجليزية. بهذا يجد السؤال العربي مصادر مكتوبة بالإنجليزية.
3. **بحث BM25 محلي** (SQLite FTS4) على فهرس يفهم العربية (بدون تشكيل، وبتوحيد الهمزات والتاء المربوطة) والكود (يفكّك `camelCase` و`snake_case`).
4. يُجمَع أفضل سكلز ومقاطع ضمن حدّ حجم قابل للتعديل، وتظهر المصادر تحت الإجابة مع روابط إلى أسطرها على GitHub.

- التنزيل يتم كملف zip واحد لكل مستودع، فلا يتأثر بحدود GitHub API.
- **تحديث من GitHub** يعيد المزامنة، ويحافظ على السكلز التي عطّلتها.
- للمستودعات الخاصة أضف GitHub token في إعدادات المعرفة.
- تبويب **اختبار** يريك ما سيُختار لأي سؤال قبل أن تسأله.

## 📲 التثبيت

1. افتح **[صفحة الإصدارات](https://github.com/Engibrahim527/NEXORA/releases/latest)** من جوالك.
2. نزّل ملف `NEXORA-v1.0.X.apk` وثبّته (اسمح بالتثبيت من مصادر غير معروفة إذا طُلب ذلك).
3. افتح التطبيق، ألصق مفتاح BazaarLink (`sk-bl-…`)، ثم اضغط **حفظ واختبار الاتصال**.

> كل `push` إلى فرع `main` يبني نسخة جديدة تلقائياً عبر GitHub Actions وينشرها في الإصدارات، والتطبيق ينبّهك بها.

## 🏗️ البنية التقنية

```
app/src/main/java/com/nexora/ai/
├── data/
│   ├── api/ApiClient.kt        # عميل متوافق مع OpenAI: بث SSE، محتوى متعدد الوسائط، كشف قدرات النماذج
│   ├── db/Database.kt          # Room: المحادثات والرسائل
│   ├── ChatRepository.kt       # المحرك: جسر الرؤية، التبديل التلقائي، بناء السياق
│   ├── Settings.kt             # إعدادات مشفّرة (EncryptedSharedPreferences)
│   └── UpdateChecker.kt        # فحص إصدارات GitHub
├── knowledge/                  # السكلز والمستودعات: تنزيل، فهرسة FTS، توجيه ذكي، BM25
├── media/AttachmentProcessor.kt # صور، فيديو→إطارات، PDF→صفحات، Office→نص، كود
└── ui/                         # Jetpack Compose + Material 3
    ├── chat/                   # الشاشة الرئيسية
    ├── compare/                # ساحة النماذج والدمج
    └── settings/
```

**التقنيات:** Kotlin 2.0 • Jetpack Compose • Material 3 • Room • OkHttp (SSE) • kotlinx.serialization • Coil • Markdown renderer • R8

## 🛠️ البناء محلياً

```bash
./gradlew assembleRelease        # APK في app/build/outputs/apk/release/
./gradlew testDebugUnitTest      # اختبارات الوحدة
```

## 🔑 مفتاح التوقيع

يستخدم المستودع مفتاحاً عاماً (`keystore/nexora-public.jks`) حتى تُثبَّت كل نسخة فوق السابقة. لنشر التطبيق رسمياً (مثل Google Play)، أنشئ مفتاحاً خاصاً وأضفه كأسرار في المستودع:
`NEXORA_KEYSTORE_BASE64`، `NEXORA_KEYSTORE_PASSWORD`، `NEXORA_KEY_ALIAS`، `NEXORA_KEY_PASSWORD`.
بعدها يستخدمه الـ workflow تلقائياً. (تغيير المفتاح يتطلب إلغاء تثبيت النسخة القديمة مرة واحدة.)

---

## 🇬🇧 English

NEXORA is a native Kotlin/Compose client for OpenAI-compatible gateways (BazaarLink, OpenRouter…), built to get the most out of free models:

- **Multimodal attachments:** images, **video** (up to 48 timestamped key frames plus metadata), **PDF** (every page rendered), Office documents, and code/text files.
- **Vision relay:** text-only models get an exhaustive description of images and video written by a vision model, so every model can "see".
- **Auto-fallback:** if a model errors or is rate-limited, another free model takes over.
- **Skills & repositories:** install GitHub skill packs (`SKILL.md`) and code/docs repos once; they are indexed locally (SQLite FTS4, Arabic-aware tokenizer) and, per question, a model router + BM25 picks the relevant skills and excerpts, injects them as context and cites them under the answer.
- **Model Arena:** ask all models in parallel, compare them, and merge the best answer with a judge model.
- Streaming Markdown, visible reasoning, searchable history, voice input, share-to-app, encrypted key storage, in-app update notifications, Arabic and English UI with full RTL support.

Every push to `main` builds a signed APK and publishes it under **Releases**.
