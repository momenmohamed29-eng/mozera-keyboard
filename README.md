# liquid-glass-keyboard (MOZERA)

Android Liquid Glass keyboard with multi-layout support, live translation, smart clipboard, and voice typing.
كيبورد أندرويد بتصميم Liquid Glass مع تخطيطات متعددة، ترجمة فورية، حافظة ذكية، وكتابة صوتية.

## Features / المزايا

- **Layouts**: English QWERTY + standard Arabic (`ض ص ث ق ف غ ع ه خ ح ج` / `ش س ي ب ل ا ت ن م ك ط` / `ذ ء ؤ ر ى ة و ز ظ د`), ascending number row `1..0` (Arabic-Indic `١..٠`), `؟123`/`?123` per language.
- **Bottom row (Gboard)**: symbols · globe · space · comma (plain) · emoji · period · enter.
- **Suggestions**: frequency-ranked 50k offline dictionaries per language, per-word script detection, personal lexicon (emails learned with digits by default), clipboard fallback chip, 45ms coalesced refresh (no typing lag).
- **Liquid Glass**: AGSL per-key shader (rim, glare, pressed lens, dark edge band), cross-window blur (`glass_blur` 0–80), transparency slider, spring press (honors `reduced_motion`).
- **Quick settings (✨)**: one-handed dock, split mode, haptics, translation, clipboard, voice, settings — with horizontal scroll.
- **One-handed / split**: dock left/right at 74% with restore chevron; split rows with a 28dp center gap.
- **Translation**: manual-only composer (ترجمة button), language pickers, retry.
- **Smart clipboard**: history, images, search, folders, pin, edit — enabled by default.
- **Voice**: password-field-only gating (works in search boxes), permission handoff.
- **Settings**: Gboard-style cards with icon chips, sliders, feel-test row, live full-size preview.
- **Floating keyboard**: drag, size cycle, dock.

## Build / البناء

```bash
export ANDROID_HOME=$HOME/android-sdk ANDROID_SDK_ROOT=$HOME/android-sdk
export GRADLE_OPTS="-Xmx380m -XX:MaxMetaspaceSize=400m -XX:+UseSerialGC -XX:+UseCompressedOops -Dfile.encoding=UTF-8"
gradle assembleDebug          # downloads the50k word lists on first run
gradle testDebugUnitTest      # policy/codec/engine suites
```

Branch: `dev/keyboard-foundation` in `momenmohamed29-eng/mozera-keyboard`.

---

# 📊 حالة المشروع الشاملة — آخر نقطة: **v23 / `e08f571`** (2026-12-23)

> هذا الملف هو **سجل الحالة الرسمي**. يُحدَّث بعد كل إضافة/تحديث: أين وصلنا،
> ماذا فُعِل، ماذا بقي، والخطوة القادمة. (بروتوكول المستخدم المُلزَم.)

## العدّادات الآن
| المؤشر | الرقم |
|---|---|
| إصدارات APK | **23** (v1→v23، الأحدث فقط محفوظ) |
| Commit على الفرع | **521** (آخر: `e08f571`) |
| اختبارات | **118/118** ✅ |
| Lint | **0 أخطاء** ✅ |
| CI | أخضر على كل إصداراتنالصخرة (v17→v23) ✅ |
| كود |30 ملف Kotlin /8,863 سطر +18 ملف اختبار |
| مجموعات الإصلاح المغلقة | **4/15** (4،5،7،9) +3 كود مكتمل بانتظار جهاز (1،2،3) +1 نصف (14) |
| شكاوى المستخدم المسجّلة |14 → معظمها مصلحة كود+اختبارات، الباقي في «فاضل» أدناه |
| تنظيف الورك سبيس | ✅21,227→**798 ملف** /3,184→**595 ميجا** (بعد حذف21 APK قديم + `platforms/data`) |

## حالة الـ15 مجموعة إصلاح
| # | المجموعة | الحالة |
|---|---|---|
|1| ترتيب عربي/إنجليزي | ✅ كود+اختبارات — device-verify معلّق |
|2| ضغط مطوّل (بوب أب) | ✅ كود+اختبارات — device-verify معلّق |
|3| لوحة عائمة | ✅ كود+اختبارات (سحب/إرساء/تثبيت) — device-verify معلّق |
|4| مقسّم/يد واحدة | ✅ مغلقة (device-pending) |
|5| معاينة حية | ✅ مغلقة (device-pending) |
|6| شريط أدوات | 🟡 مفتوحة — أيقونات/مواضع RTL للمايك والإعدادات متبقية |
|7| تخصيص أدوات سريعة | ✅ مغلقة (device-pending) |
|8| حافظة (مجلدات) | 🟡 بحث/تعديل/صور شغّال، **المجلدات ناقصة** + device |
|9| مترجم يدوي | ✅ مغلقة (device-pending) |
|10| صوت | 🟡 أساس (v15: أذونات/لوحة) — نتائج جزئية+دقة AR/EN متبقية |
|11| جودة اقتراحات | 🟡 v21–23: تنبؤ كلمتين+تصحيح+سياق+تنسيق Gboard — **معايرة جودة مستمرة** |
|12| تصحيح/قاموس شخصي | 🟡 يعمل (تشفير+تعلم+بريد) — مراجعة سلامة مستمرة |
|13| زجاج سائل Honor | 🟡 mega#3 مكتمل كود (HonorGlass/Tint/GlassLabels) — **device-verify + تأكيد الأداء** |
|14| إعدادات | 🟡 صفوف Gboard+زجاج موحّد+خلفية غامقة — **باقي polish** |
|15| استقرار | 🟡 v23 بدأ تحصين المسارات — **مراجعة شاملة متبقية** |

## الإعدادات — نتيجة الجرد (موجود vs متفعل)
- **الكل موصول ويُقرأ في الكيبورد**: صف الأرقام، أرقام عربية، اهتزاز، حجم/نمط المفاتيح، حدثة الشاشة، اقتراحات، تصحيح، تطبيع همزات، تعلم شخصي/بيانات، حافظة ذكية، لقطات شاشة، ترجمة (+ مصدر/هدف)، صوت، أدوات الشريط وعددها، محتوى المسافة، سحب المسافة للغة، لغة زر التبديل، لغات مفعّلة، كشف لغة تلقائي، عائم (+حجم/إزاحة)، ضغط مطوّل، شفافية الزجاج (`GlassMaterial` AGSL)، تمويه (`glass_blur`)، تقليل حركة (`reduced_motion`).
- **ملاحظة**: شفافية الزجاج تعمل على مسار AGSL/الزجاج الاحتياطي — على مسار مادة Honor قد لا تُظهر أثرًا (بانتظار التحقق) → بند في «فاضل».
- **لا يوجد إعداد ميّت غير مفعّل** بعد مراجعة كل getter مقابل الكود.

## فاضل — الباقي بالترتيب (الخطوة القادمة مُعلَّمة ✅NEXT)
1. ✅NEXT **v24**: قراءة `Goo.java` (844 سطر، liquidgboard-ref) ودمج تأثيره (آخر ملف غير مقروء) + شفافية الزجاج على مسار Honor + إغلاق بند مايك/RTL في الشريط (مجموعة6).
2. مجلدات الحافظة (مجموعة8).
3. صوت: نتائج جزئية + دقة (مجموعة10).
4. معايرة جودة اقتراحات + إيميل/تعلم (مجموعات11-12).
5. إعدادات polish أخير (مجموعة14).
6. مراجعة استقرار شاملة: تسريبات/دورة حياة/أنواع المحرر/إمكانية الوصول (مجموعة15).
7. **موجة device-verify** — كل قوائم f/checklist v17→v23 معلّقة حتى يقرّر المستخدم التجربة.
8. حذف أي كود قديم بلا فائدة عند كل إضافة جديدة (سياسة مُلزَمة).

## بروتوكول العمل المُلزَم (سياسة المستخدم — مثبّت)
1. بعد **كل** إضافة/تحديث: مراجعة فورية لكل الوظائف القديمة (اختبارات+lint+مسارات) للتأكد من عدم تأثرها.
2. عند إضافة جديد: **حذف** أي شيء قديم بلا لزوم/غير مُفعَّل، وتفعيله أو إعادة بنائه من الأول.
3. بعد النهاية: إبلاغ المستخدم فورًا — فاضل قد إيه، وصلنا لحد فين بالضبط، إيه اللي اشتغل عليه، وإيه الخطوة القادمة — دون أن يسأل.
4. الاستمرار بوتيرة ثابتة بدون توقف حتى نهاية الخطة.
