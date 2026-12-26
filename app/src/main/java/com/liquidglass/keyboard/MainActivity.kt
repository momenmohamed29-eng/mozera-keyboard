package com.liquidglass.keyboard

import android.app.AlertDialog
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel

/** MOZERA settings hub: grouped controls with a consistent dark/glass design system. */
class MainActivity : AppCompatActivity() {
    private var previewButton: Button? = null
    private var livePreviewPanel: LinearLayout? = null
    private var livePreviewRows: LinearLayout? = null
    private var livePreviewText: TextView? = null
    private var livePreviewToolbar: LinearLayout? = null
    private var livePreviewToolbarLabel: TextView? = null
    private var livePreviewLanguageId: String? = null
    private var livePreviewHasInput = false
    companion object { private const val REQUEST_AUDIO_PERMISSION = 741; private const val REQUEST_CLIPBOARD_IMAGE = 742; private const val REQUEST_MIC_SETTINGS = 743 }
    private val textPrimary by lazy(LazyThreadSafetyMode.NONE) { getColor(R.color.mozera_text_primary) }
    private val textSecondary by lazy(LazyThreadSafetyMode.NONE) { getColor(R.color.mozera_text_secondary) }
    private val line by lazy(LazyThreadSafetyMode.NONE) { Color.argb(72, 255, 255, 255) }
    private val accent by lazy(LazyThreadSafetyMode.NONE) { getColor(R.color.mozera_accent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply {
            // Dark glass identity — the wine backdrop read as "قرف" next to
            // the liquid-glass keyboard; settings must share its world.
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    android.graphics.Color.rgb(26, 24, 31),
                    android.graphics.Color.rgb(18, 17, 23),
                    android.graphics.Color.rgb(12, 11, 15)
                )
            )
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(38))
        }

        val activeLanguage = KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this))
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(20))
            background = cardBackground(26, true)
            elevation = dp(5).toFloat()
        }
        val brandHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logoFrame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(34, 255, 255, 255))
                setStroke(dp(1), line)
            }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_mozera_foreground)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(5), dp(5), dp(5), dp(5))
                contentDescription = "شعار MOZERA"
            }, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER))
        }
        brandHeader.addView(logoFrame, LinearLayout.LayoutParams(dp(68), dp(68)).apply {
            marginEnd = dp(14)
        })
        val brandCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "MOZERA"
                setTextColor(textPrimary)
                textSize = 27f
                letterSpacing = 0.13f
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = "AI KEYBOARD  •  LIQUID GLASS"
                setTextColor(getColor(R.color.mozera_glass_edge))
                textSize = 9f
                letterSpacing = 0.12f
                setPadding(0, dp(4), 0, 0)
            })
        }
        brandHeader.addView(brandCopy, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        hero.addView(brandHeader, fullWidth())
        hero.addView(TextView(this).apply {
            text = "كتابة أذكى. تحكّم أكثر."
            setTextColor(textPrimary)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(5))
        })
        hero.addView(TextView(this).apply {
            text = "تحكم في تجربة الكتابة والمظهر واللغات والأدوات من مكان واحد."
            setTextColor(textSecondary)
            textSize = 13f
        })
        hero.addView(TextView(this).apply {
            text = "اللغة النشطة: ${activeLanguage.name}  •  MOZERA 2.1"
            setTextColor(getColor(R.color.mozera_glass_highlight))
            textSize = 12f
            setPadding(0, dp(14), 0, 0)
        })
        root.addView(hero, fullWidth().apply { bottomMargin = dp(14) })

        val setup = section("البدء السريع", "تفعيل MOZERA واختيارها كلوحة المفاتيح الأساسية", "⌨")
        setup.addView(actionButton("فتح إعدادات لوحات المفاتيح", "⚙") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        setup.addView(actionButton("اختيار MOZERA الآن", "⌨") {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        })
        root.addView(setup)

        val language = section("اللغات والتخطيط", "إدارة لغة الكتابة وسلوك مفاتيح التبديل", "🌐")
        val languageStatus = TextView(this).apply {
            text = "لغة الكتابة الحالية: ${activeLanguage.name}"
            setTextColor(getColor(R.color.mozera_text_secondary))
            textSize = 14f
            setPadding(dp(2), dp(4), dp(2), dp(12))
        }
        language.addView(languageStatus)
        language.addView(actionButton("إدارة لغات الكتابة", "🌐") { showLanguageDialog(languageStatus) })
        language.addView(actionButton("تحديد اللغات المفعّلة للتبديل", "☑") { showEnabledLanguagesDialog(languageStatus) })
        language.addView(infoRow("تخطيط المفاتيح", "تخطيط MOZERA القياسي: QWERTY للإنجليزية وتخطيط عربي موحّد مع ثبات زر الحذف وزر اللغة. أزلنا ملفات التخطيط التجريبية غير المتناسقة."))
        language.addView(actionButton("وظيفة زر تبديل اللغة", "⇄") {
            val labels = arrayOf("التبديل الفوري للغة التالية", "فتح قائمة اللغات")
            val selected = if (KeyboardPrefs.getLanguageButtonAction(this) == "picker") 1 else 0
            AlertDialog.Builder(this).setTitle("زر اللغة")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    KeyboardPrefs.setLanguageButtonAction(this, if (which == 1) "picker" else "switch")
                    notifyKeyboardSettingsChanged()
                    dialog.dismiss()
                }.setNegativeButton("إغلاق", null).show()
        })
        language.addView(settingSwitch("اكتشاف اللغة تلقائيًا أثناء الكتابة", KeyboardPrefs.isAutomaticLanguageDetectionEnabled(this)) {
            KeyboardPrefs.setAutomaticLanguageDetectionEnabled(this, it)
            notifyKeyboardSettingsChanged()
        })
        language.addView(infoRow("التبديل التلقائي", "يتعرّف MOZERA على الكلمات المكتملة فقط، ولا يبدّل التخطيط إلا عند ثقة مرتفعة. يعمل داخل حقول النص العادية، ويمكن إيقافه من هنا."))
        language.addView(settingSwitch("السحب على زر المسافة لتبديل اللغة", KeyboardPrefs.isSpaceSwipeLanguageEnabled(this)) {
            KeyboardPrefs.setSpaceSwipeLanguageEnabled(this, it)
        })
        language.addView(settingSwitch("لوحة عائمة قابلة للتحريك", KeyboardPrefs.isFloatingMode(this)) { enabled ->
            KeyboardPrefs.setFloatingMode(this, enabled)
            if (!enabled) KeyboardPrefs.setFloatingOffset(this, 0, 0)
            notifyKeyboardSettingsChanged()
        })
        language.addView(actionButton("محتوى زر المسافة", "␣") {
            val labels = arrayOf("إظهار اسم اللغة", "إخفاء النص")
            val values = arrayOf("language", "hidden")
            val selected = values.indexOf(KeyboardPrefs.getSpacebarContent(this)).coerceAtLeast(0)
            AlertDialog.Builder(this).setTitle("زر المسافة")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    KeyboardPrefs.setSpacebarContent(this, values[which])
                    notifyKeyboardSettingsChanged()
                    dialog.dismiss()
                }.setNegativeButton("إغلاق", null).show()
        })
        root.addView(language)

        val appearance = section("المظهر والراحة", "ضبط حجم المفاتيح وهدوء الواجهة", "◈")
        addSlider(appearance, "ارتفاع المفاتيح", KeyboardPrefs.getKeyHeightDp(this), 42, 74, " dp") {
            KeyboardPrefs.setKeyHeightDp(this, it)
            refreshLiveKeyboardPreview()
        }
        addSlider(appearance, "شفافية الزجاج في التطبيق ولوحة المفاتيح", KeyboardPrefs.getGlassOpacity(this), 0, 100, "%") {
            KeyboardPrefs.setGlassOpacity(this, it)
            refreshLiveKeyboardPreview()
            notifyKeyboardSettingsChanged()
        }
        addSlider(appearance, "ضبابية الخلفية الزجاجية (0 = إيقاف)", KeyboardPrefs.getGlassBlur(this), 0, 80, " dp") {
            KeyboardPrefs.setGlassBlur(this, it)
            notifyKeyboardSettingsChanged()
        }
        appearance.addView(settingSwitch("تقليل الحركات والتأثيرات", KeyboardPrefs.isReducedMotionEnabled(this)) {
            KeyboardPrefs.setReducedMotionEnabled(this, it)
            notifyKeyboardSettingsChanged()
        })
        // Native background blur is requested by the IME window when supported.
        // Its availability is managed by Android at runtime; transparency remains user-adjustable here.
        appearance.addView(actionButton("نمط شكل المفاتيح", "◈") {
            val values = arrayOf("google", "ios", "samsung")
            val labels = arrayOf("Google — زجاج متوازن", "iOS — حواف ناعمة", "Samsung — مفاتيح أكثر تحديدًا")
            val selected = values.indexOf(KeyboardPrefs.getKeyboardStyle(this)).coerceAtLeast(0)
            AlertDialog.Builder(this).setTitle("نمط شكل المفاتيح")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    KeyboardPrefs.setKeyboardStyle(this, values[which])
                    notifyKeyboardSettingsChanged()
                    dialog.dismiss()
                }.setNegativeButton("إغلاق", null).show()
        })
        appearance.addView(actionButton("معدل تحديث شاشة لوحة المفاتيح", "◷") {
            val rates = intArrayOf(0, 60, 90, 120)
            val labels = arrayOf("تلقائي — يختار النظام", "60 هرتز", "90 هرتز", "120 هرتز")
            val selected = rates.indexOf(KeyboardPrefs.getPreferredRefreshRate(this)).coerceAtLeast(0)
            AlertDialog.Builder(this).setTitle("تفضيل معدل تحديث لوحة المفاتيح")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    KeyboardPrefs.setPreferredRefreshRate(this, rates[which])
                    notifyKeyboardSettingsChanged()
                    dialog.dismiss()
                }
                .setNegativeButton("إغلاق", null)
                .show()
        })
        appearance.addView(infoRow("ملاحظة الأداء", "هذا تفضيل يرسله MOZERA للنظام. لا يثبت عدد الإطارات الفعلي؛ السلاسة تعتمد أيضًا على أداء الجهاز وطريقة رسم الواجهة."))

        appearance.addView(settingSwitch("إظهار صف الأرقام العلوي", KeyboardPrefs.isShowNumRow(this)) {
            KeyboardPrefs.setShowNumRow(this, it)
            refreshLiveKeyboardPreview()
        })
        appearance.addView(settingSwitch("استخدام الأرقام العربية ٠١٢٣", KeyboardPrefs.isArabicDigits(this)) {
            KeyboardPrefs.setArabicDigits(this, it)
            refreshLiveKeyboardPreview()
        })
        appearance.addView(settingSwitch("اهتزاز خفيف عند الضغط", KeyboardPrefs.isHapticEnabled(this)) {
            KeyboardPrefs.setHapticEnabled(this, it)
        })
        // LiquidGboard-style feel test (reference screenshot 070243): try
        // each key type and type into a live field before saving settings.
        appearance.addView(TextView(this).apply {
            text = "جرّب الإحساس"
            setTextColor(getColor(R.color.mozera_glass_highlight))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), dp(10), dp(4), dp(4))
        })
        val feelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun feelChip(label: String) = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(textPrimary)
            minHeight = dp(40)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GlassMaterial.surfaceStateDrawable(this@MainActivity, 16, true)
            setOnClickListener {
                if (KeyboardPrefs.isHapticEnabled(this@MainActivity)) {
                    @Suppress("DEPRECATION")
                    (getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator)
                        ?.vibrate(android.os.VibrationEffect.createOneShot(18, 60))
                }
                android.widget.Toast.makeText(
                    this@MainActivity, "إحساس: $label", android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
        listOf("مفتاح", "مسافة", "حذف", "إدخال").forEach { label ->
            feelRow.addView(feelChip(label), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) })
        }
        appearance.addView(feelRow)
        appearance.addView(EditText(this).apply {
            hint = "اكتب هنا لتجربة الشكل والاهتزاز…"
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = 14f
            minHeight = dp(52)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GlassMaterial.surfaceStateDrawable(this@MainActivity, 16, true)
        }, fullWidth().apply { topMargin = dp(6) })
        appearance.addView(actionButton("مدة الضغط المطوّل لإظهار الحروف البديلة", "⌛") {
            val durations = intArrayOf(
                LongPressDurationPolicy.USE_SYSTEM_DEFAULT, 350, 450, 550, 650, 800, 1000
            )
            val labels = arrayOf(
                "حسب إعدادات النظام", "350 مللي ثانية", "450 مللي ثانية",
                "550 مللي ثانية", "650 مللي ثانية", "800 مللي ثانية", "1000 مللي ثانية"
            )
            val selected = durations.indexOf(KeyboardPrefs.getLongPressDurationMs(this)).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("مدة الضغط المطوّل")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    KeyboardPrefs.setLongPressDurationMs(this, durations[which])
                    notifyKeyboardSettingsChanged()
                    dialog.dismiss()
                }
                .setNegativeButton("إغلاق", null)
                .show()
        })
        root.addView(appearance)

        val tools = section("شريط الأدوات والاقتراحات", "اختيار الأدوات التي تظهر أعلى لوحة المفاتيح", "☷")
        tools.addView(actionButton("تخصيص ترتيب وأدوات الشريط", "☷") { showToolbarCustomizer() })
        tools.addView(settingSwitch("إظهار اقتراحات الكلمات والعبارات", KeyboardPrefs.isShowSuggestionsEnabled(this)) {
            KeyboardPrefs.setShowSuggestionsEnabled(this, it)
        })
        tools.addView(settingSwitch("التصحيح التلقائي للكلمات", KeyboardPrefs.isAutocorrectEnabled(this)) {
            KeyboardPrefs.setAutocorrectEnabled(this, it)
            notifyKeyboardSettingsChanged()
        })
        tools.addView(settingSwitch("تصحيح الهمزات العربية بشكل مستقل", KeyboardPrefs.isArabicHamzaNormalizationEnabled(this)) {
            KeyboardPrefs.setArabicHamzaNormalizationEnabled(this, it)
            notifyKeyboardSettingsChanged()
        })
        tools.addView(infoRow("التصحيح", "التصحيح التلقائي والهمزات خياران منفصلان. التصحيح المحافظ يتجنب الإيميلات والأرقام والكلمات غير المؤكدة."))
        tools.addView(settingSwitch("تعلّم الكلمات التي أكرر كتابتها", KeyboardPrefs.isPersonalLearningEnabled(this)) {
            KeyboardPrefs.setPersonalLearningEnabled(this, it)
        })
        tools.addView(actionButton("إدارة القاموس الشخصي", "📖") { showPersonalDictionaryManager() })
        tools.addView(settingSwitch("تفعيل الحافظة الذكية واستقبال الصور", KeyboardPrefs.isSmartClipboardEnabled(this)) { enabled ->
            KeyboardPrefs.setSmartClipboardEnabled(this, enabled)
            if (enabled && getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
                    .getStringSet("images", emptySet()).isNullOrEmpty()) launchClipboardImagePicker()
        })
        fun retentionLabel(hours: Int): String = when (hours) {
            0 -> "بدون انتهاء تلقائي"
            6 -> "6 ساعات"
            24 -> "24 ساعة"
            72 -> "3 أيام (72 ساعة)"
            168 -> "7 أيام (168 ساعة)"
            720 -> "30 يوم (720 ساعة)"
            else -> "$hours ساعة"
        }
        val retentionHoursOptions = intArrayOf(0, 6, 24, 72, 168, 720)
        val retentionLabels = arrayOf(
            "بدون انتهاء تلقائي", "6 ساعات", "24 ساعة",
            "3 أيام (72 ساعة)", "7 أيام (168 ساعة)", "30 يوم (720 ساعة)"
        )
        fun showRetentionDialog(isText: Boolean) {
            val current = if (isText) KeyboardPrefs.getClipboardTextRetentionHours(this)
            else KeyboardPrefs.getClipboardImageRetentionHours(this)
            val selected = retentionHoursOptions.indexOf(current).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(if (isText) "مدة الاحتفاظ بالنصوص المنسوخة" else "مدة الاحتفاظ بالصور المنسوخة")
                .setSingleChoiceItems(retentionLabels, selected) { dialog, which ->
                    if (isText) KeyboardPrefs.setClipboardTextRetentionHours(this, retentionHoursOptions[which])
                    else KeyboardPrefs.setClipboardImageRetentionHours(this, retentionHoursOptions[which])
                    notifyKeyboardSettingsChanged()
                    dialog.dismiss()
                }
                .setNegativeButton("إغلاق", null)
                .show()
        }
        tools.addView(actionButton(
            "مدة الاحتفاظ بالنصوص المنسوخة: ${retentionLabel(KeyboardPrefs.getClipboardTextRetentionHours(this))}",
            "⏳"
        ) { showRetentionDialog(true) })
        tools.addView(actionButton(
            "مدة الاحتفاظ بالصور المنسوخة: ${retentionLabel(KeyboardPrefs.getClipboardImageRetentionHours(this))}",
            "🖼"
        ) { showRetentionDialog(false) })
        tools.addView(infoRow(
            "تنظيف الحافظة القديمة",
            "المدة تُطبَّق على العناصر الموجودة أيضًا عند القراءة والتنظيف، وليس على العناصر الجديدة فقط. «بدون انتهاء تلقائي» تعني عدم الحذف التلقائي."
        ))
        tools.addView(vectorActionButton("إضافة صورة إلى الحافظة", R.drawable.ic_tool_clipboard) {
            if (!KeyboardPrefs.isSmartClipboardEnabled(this)) {
                android.widget.Toast.makeText(this, "فعّل الحافظة الذكية أولاً.", android.widget.Toast.LENGTH_SHORT).show()
            } else launchClipboardImagePicker()
        })
        // Screenshots → clipboard (user request: grant the photos permission
        // from settings once, then every capture lands in the keyboard panel).
        tools.addView(settingSwitch("لقطات الشاشة داخل الحافظة", KeyboardPrefs.isScreenshotImportEnabled(this)) { enabled ->
            KeyboardPrefs.setScreenshotImportEnabled(this, enabled)
            if (enabled) {
                val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
                    android.Manifest.permission.READ_MEDIA_IMAGES
                else android.Manifest.permission.READ_EXTERNAL_STORAGE
                if (checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(perm), 7712)
                    android.widget.Toast.makeText(
                        this,
                        "اسمح بالصور تظهر في إعدادات النظام — بعدها أي لقطة شاشة هتدخل الحافظة تلقائياً.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        })
        root.addView(tools)

        val smart = section("الصوت والترجمة", "تحكم فعلي في الأدوات والنماذج المستخدمة", "✦")
        smart.addView(settingSwitch("تفعيل الترجمة داخل الكيبورد", KeyboardPrefs.isTranslationEnabled(this)) {
            KeyboardPrefs.setTranslationEnabled(this, it)
        })
        smart.addView(vectorActionButton("إعدادات الترجمة واللغة المستهدفة", R.drawable.ic_tool_translate) {
            showTranslationSettings()
        })
        smart.addView(vectorActionButton("اختيار وتنزيل حزم اللغات", R.drawable.ic_tool_bookmark) {
            showTranslationModelManager()
        })
        smart.addView(settingSwitch("تفعيل الإملاء الصوتي", KeyboardPrefs.isVoiceEnabled(this)) {
            KeyboardPrefs.setVoiceEnabled(this, it)
        })
        smart.addView(vectorActionButton("صلاحية الميكروفون", R.drawable.ic_tool_mic) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                android.widget.Toast.makeText(this, "إذن الميكروفون مفعّل.", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC_SETTINGS)
            }
        })
        root.addView(smart)

        val privacy = section("الخصوصية والتحكم", "حماية الحقول الحساسة وتقليل البيانات المعالجة", "🔒")
        privacy.addView(infoRow("حقول كلمات المرور", "يتم تعطيل اقتراحات الكتابة تلقائيًا في حقول كلمات المرور المعروفة. لا تستخدم الإملاء الصوتي داخل الحقول الحساسة."))
        privacy.addView(settingSwitch("حفظ الإيميلات وأرقام الهاتف في القاموس الشخصي", KeyboardPrefs.isPersonalDataLearningEnabled(this)) {
            KeyboardPrefs.setPersonalDataLearningEnabled(this, it)
        })
        privacy.addView(infoRow("تشفير القاموس الشخصي", "الكلمات والإيميلات وأرقام الهاتف التي تسمح بحفظها تُخزّن مشفّرة على هذا الجهاز فقط، ولا تتم مزامنتها أو إرسالها. إيقاف حفظ البيانات الشخصية يوقف التعلّم؛ البيانات المحفوظة تبقى حتى مسحها صراحة."))
        privacy.addView(actionButton("مسح كل ما تعلّمه MOZERA", "⌫") {
            AlertDialog.Builder(this)
                .setTitle("مسح جميع البيانات المُتعلَّمة")
                .setMessage("سيتم حذف جميع الكلمات والإيميلات وأرقام الهاتف وارتباطات الكلمات التالية التي تعلّمها MOZERA من هذا الجهاز، بما في ذلك الذاكرة المؤقتة وطوابير التعلّم.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("مسح") { _, _ ->
                    val result = LearningDataEraser.eraseAll(this)
                    if (result.success) {
                        android.widget.Toast.makeText(this, "تم مسح جميع البيانات المُتعلَّمة.", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        android.widget.Toast.makeText(this, "فشل مسح بعض البيانات: ${result.failedStores.joinToString()}. حاول مرة أخرى.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                .show()
        })
        privacy.addView(infoRow("التحكم في الاقتراحات", "يمكن إيقاف شريط الاقتراحات من قسم شريط الأدوات والاقتراحات."))
        root.addView(privacy)

        val identity = section("حول MOZERA", "هوية التطبيق وإصدار البناء", "ℹ")
        identity.addView(infoRow("الإصدار", "MOZERA 2.1 • Android Keyboard"))
        identity.addView(infoRow("التصميم", "واجهة داكنة هادئة، تباين واضح، وحركة أقل أثناء الكتابة."))
        identity.addView(actionButton("اختيار أيقونة التطبيق", "◈") {
            val styles = AppIconManager.IconStyle.entries
            val labels = arrayOf("Glass", "Dark", "Wine Accent")
            val selected = AppIconManager.currentIcon(this).ordinal
            AlertDialog.Builder(this).setTitle("أيقونة MOZERA")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    AppIconManager.applyIcon(this, styles[which])
                    android.widget.Toast.makeText(
                        this, "تم اختيار الأيقونة. قد يحتاج اللانشر لحظات لتحديثها.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    dialog.dismiss()
                }.setNegativeButton("إغلاق", null).show()
        })
        root.addView(identity)

        root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, dp(104))
        scroll.addView(root)
        val screen = FrameLayout(this)
        screen.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        previewButton = Button(this).apply {
            text = "⌨  معاينة"
            isAllCaps = false
            textSize = 13f
            setTextColor(textPrimary)
            background = GlassMaterial.surfaceStateDrawable(this@MainActivity, 28, true)
            elevation = dp(12).toFloat()
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setOnClickListener { toggleLiveKeyboardPreview(screen, this) }
        }
        screen.addView(previewButton, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, dp(52), Gravity.BOTTOM or
                if (KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this)).isArabic) Gravity.RIGHT else Gravity.LEFT
        ).apply { setMargins(dp(16), dp(8), dp(16), dp(18)) })
        applyPreviewButtonPlacement()
        setContentView(screen)
        if (intent.getBooleanExtra("request_audio_permission", false)) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                sendBroadcast(Intent(LiquidGlassImeService.ACTION_START_VOICE).setPackage(packageName))
                finish()
            } else {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO_PERMISSION)
            }
        }
        if (intent.getBooleanExtra("open_language_settings", false)) {
            languageStatus.post { showLanguageDialog(languageStatus) }
        }
        if (intent.getBooleanExtra("open_toolbar_customizer", false)) {
            scroll.post { showToolbarCustomizer() }
        }
        if (intent.getBooleanExtra("pick_clipboard_image", false)) {
            scroll.post { launchClipboardImagePicker() }
        }
    }

    private fun showPersonalDictionaryManager() {
        val entries = PersonalLexiconStore.entries(this)
        val labels = entries.map { entry ->
            val type = when (entry.kind) {
                PersonalEntryKind.WORD -> "كلمة"
                PersonalEntryKind.EMAIL -> "إيميل"
                PersonalEntryKind.PHONE -> "رقم"
            }
            "${entry.value}  •  $type"
        }.toTypedArray()
        val builder = AlertDialog.Builder(this)
            .setTitle("القاموس الشخصي")
            .setNegativeButton("إغلاق", null)
            .setNeutralButton("إضافة كلمة") { _, _ -> showAddPersonalWordDialog() }
        if (labels.isEmpty()) {
            builder.setMessage("القاموس فارغ حاليًا. أضف كلمة أو فعّل التعلّم الشخصي.")
        } else {
            builder.setItems(labels) { _, which ->
                val selected = entries.getOrNull(which) ?: return@setItems
                AlertDialog.Builder(this)
                    .setTitle("حذف العنصر")
                    .setMessage("هل تريد حذف ${selected.value} من القاموس الشخصي؟")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("حذف") { _, _ ->
                        PersonalLexiconStore.remove(this, selected.value)
                        notifyKeyboardSettingsChanged()
                        android.widget.Toast.makeText(this, "تم حذف العنصر.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    .show()
            }
        }
        builder.show()
    }

    private fun showAddPersonalWordDialog() {
        val input = EditText(this).apply {
            hint = "اكتب الكلمة التي تريد إضافتها"
            setSingleLine(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("إضافة كلمة للقاموس")
            .setView(input)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("إضافة") { _, _ ->
                val word = input.text?.toString().orEmpty()
                if (PersonalLexiconStore.addWord(this, word)) {
                    notifyKeyboardSettingsChanged()
                    android.widget.Toast.makeText(this, "تمت إضافة الكلمة للقاموس.", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(this, "اكتب كلمة صحيحة من حرفين أو أكثر.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun translationModelCodes(): List<String> {
        val preferred = listOf("ar", "en", "fr", "de", "es", "it", "pt", "ru", "ja", "zh", "hi", "tr", "nl", "pl", "uk", "id", "ko", "th", "vi", "el", "ro", "cs", "da", "fi", "no", "sv", "he", "bn", "ur")
        val supported = com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages().toSet()
        return preferred.filter { it in supported }
    }

    private fun showTranslationSettings() {
        val values = (listOf("auto") + translationModelCodes()).toTypedArray()
        val labels = values.map { code ->
            if (code == "auto") "تلقائي حسب لغة الكتابة"
            else {
                val l = java.util.Locale.forLanguageTag(code)
                val en = l.getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { code }
                val ar = l.getDisplayLanguage(java.util.Locale("ar"))
                if (ar.isBlank() || ar.equals(en, true)) en else "$ar • $en"
            }
        }.toTypedArray()
        val selected = values.indexOf(KeyboardPrefs.getTranslationTarget(this)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("لغة الترجمة المستهدفة")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                KeyboardPrefs.setTranslationTarget(this, values[which])
                dialog.dismiss()
                android.widget.Toast.makeText(this, "تم حفظ لغة الترجمة.", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("إدارة حزم اللغات") { _, _ -> showTranslationModelManager() }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun downloadTranslationModels(selectedCodes: List<String>) {
        val manager = RemoteModelManager.getInstance()
        val conditions = DownloadConditions.Builder().build()
        val supportedCodes = translationModelCodes().toSet()
        val codes = selectedCodes.distinct().filter { it in supportedCodes }
        if (codes.isEmpty()) {
            android.widget.Toast.makeText(this, "اختار لغة واحدة على الأقل.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        var finished = 0
        var failed = 0
        fun finishOne(success: Boolean) {
            if (success) finished++ else failed++
            if (finished + failed == codes.size) {
                val message = if (failed == 0) {
                    "اكتمل تجهيز حزم اللغات المحددة: $finished جاهزة."
                } else {
                    "انتهى التنزيل: $finished نجحت، $failed تعذرت. افحص الإنترنت ثم أعد المحاولة."
                }
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        android.widget.Toast.makeText(
            this, "بدأ تنزيل ${codes.size} حزمة لغة محددة.",
            android.widget.Toast.LENGTH_LONG
        ).show()
        codes.forEach { code ->
            runCatching {
                manager.download(TranslateRemoteModel.Builder(code).build(), conditions)
            }.onSuccess { task ->
                task.addOnSuccessListener { finishOne(true) }
                    .addOnFailureListener { finishOne(false) }
            }.onFailure {
                finishOne(false)
            }
        }
    }

    private fun showTranslationModelManager() {
        val manager = RemoteModelManager.getInstance()
        val codes = translationModelCodes()
        if (codes.isEmpty()) return
        val states = mutableMapOf<String, Boolean>()
        var remaining = codes.size
        codes.forEach { code ->
            val model = TranslateRemoteModel.Builder(code).build()
            runCatching { manager.isModelDownloaded(model) }
                .onSuccess { task ->
                    task.addOnSuccessListener { ready ->
                        states[code] = ready
                        remaining--
                        if (remaining == 0) showTranslationModelStatus(codes, states)
                    }.addOnFailureListener {
                        states[code] = false
                        remaining--
                        if (remaining == 0) showTranslationModelStatus(codes, states)
                    }
                }.onFailure {
                    states[code] = false
                    remaining--
                    if (remaining == 0) showTranslationModelStatus(codes, states)
                }
        }
    }

    private fun showTranslationModelStatus(codes: List<String>, states: Map<String, Boolean>) {
        val labels = codes.map { code ->
            val name = java.util.Locale.forLanguageTag(code)
                .getDisplayLanguage(java.util.Locale("ar"))
            "$name — " + if (states[code] == true) "جاهزة" else "غير محمّلة"
        }.toTypedArray()
        val selected = BooleanArray(codes.size)
        AlertDialog.Builder(this)
            .setTitle("حزم الترجمة — اختر اللغات المطلوبة")
            .setMultiChoiceItems(labels, selected) { _, which, checked ->
                selected[which] = checked
            }
            .setPositiveButton("تنزيل المحدد") { _, _ ->
                downloadTranslationModels(codes.filterIndexed { index, _ -> selected[index] })
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        notifyKeyboardSettingsChanged()
    }

    override fun onPause() {
        // Settings are often changed in dialogs while this Activity stays resumed.
        // Notify the IME as the settings screen leaves the foreground.
        notifyKeyboardSettingsChanged()
        super.onPause()
    }

    private fun notifyKeyboardSettingsChanged() {
        sendBroadcast(Intent(LiquidGlassImeService.ACTION_LAYOUT_CHANGED).setPackage(packageName))
        refreshLiveKeyboardPreview()
    }

    private fun toggleLiveKeyboardPreview(screen: FrameLayout, anchor: View) {
        livePreviewPanel?.let {
            screen.removeView(it)
            livePreviewPanel = null
            livePreviewRows = null
            livePreviewText = null
            livePreviewToolbar = null
            livePreviewToolbarLabel = null
            livePreviewLanguageId = null
            livePreviewHasInput = false
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = cardBackground(22, true)
            elevation = dp(14).toFloat()
        }
        panel.addView(TextView(this).apply {
            text = "معاينة MOZERA المباشرة"
            setTextColor(textPrimary)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        })
        panel.addView(TextView(this).apply {
            text = "غيّر الإعدادات وستظهر النتيجة هنا دون فتح لوحة المفاتيح الفعلية."
            setTextColor(textSecondary)
            textSize = 11f
            setPadding(0, dp(3), 0, dp(7))
        })
        val previewLanguage = KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this))
        val toolbarPreview = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = if (previewLanguage.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        fun previewToolbarIcon(resource: Int, description: String): ImageView =
            ImageView(this).apply {
                setImageResource(resource)
                contentDescription = description
                setColorFilter(textPrimary)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(7), dp(7), dp(7), dp(7))
                background = GlassMaterial.surfaceStateDrawable(this@MainActivity, 10, true)
            }
        toolbarPreview.addView(
            previewToolbarIcon(R.drawable.ic_tool_settings, "الأدوات السريعة"),
            LinearLayout.LayoutParams(dp(34), dp(32)).apply { marginEnd = dp(4) }
        )
        val toolbarLabel = TextView(this).apply {
            text = if (previewLanguage.isArabic) "اقتراحات ذكية" else "Smart suggestions"
            setTextColor(textSecondary)
            textSize = 11f
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        toolbarPreview.addView(toolbarLabel, LinearLayout.LayoutParams(0, dp(32), 1f).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        })
        toolbarPreview.addView(
            previewToolbarIcon(R.drawable.ic_tool_mic, "الإملاء الصوتي"),
            LinearLayout.LayoutParams(dp(34), dp(32)).apply { marginStart = dp(4) }
        )
        panel.addView(toolbarPreview, fullWidth().apply { bottomMargin = dp(7) })
        livePreviewToolbar = toolbarPreview
        livePreviewToolbarLabel = toolbarLabel

        val sample = TextView(this).apply {
            text = "اضغط على المفاتيح لتجربة شكل الكتابة هنا"
            setTextColor(textSecondary)
            textSize = 13f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = cardBackground(14, false)
            minHeight = dp(42)
        }
        panel.addView(sample, fullWidth().apply { bottomMargin = dp(8) })
        livePreviewText = sample
        livePreviewLanguageId = KeyboardPrefs.getLanguageId(this)
        livePreviewHasInput = false
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(rows, fullWidth())
        livePreviewPanel = panel
        livePreviewRows = rows
        screen.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { setMargins(dp(10), dp(8), dp(10), dp(78)) })
        refreshLiveKeyboardPreview()
    }

    private fun refreshLiveKeyboardPreview() {
        val rowsHost = livePreviewRows ?: return
        rowsHost.removeAllViews()
        val language = KeyboardLanguages.find(livePreviewLanguageId ?: KeyboardPrefs.getLanguageId(this))
        livePreviewToolbar?.layoutDirection =
            if (language.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        livePreviewToolbarLabel?.text =
            if (language.isArabic) "اقتراحات ذكية" else "Smart suggestions"
        // Full-size preview (repair group 5): render keys at the real
        // configured height so settings changes show the true result.
        val keyHeight = KeyboardPrefs.getKeyHeightDp(this)
        val opacity = KeyboardPrefs.getGlassOpacity(this)
        val tint = Color.argb((opacity * 1.65f).toInt().coerceIn(28, 165), 241, 238, 243)
        val toolbarTint = Color.argb((opacity * 1.4f).toInt().coerceIn(24, 140), 241, 238, 243)
        for (index in 0 until (livePreviewToolbar?.childCount ?: 0)) {
            livePreviewToolbar?.getChildAt(index)?.backgroundTintList =
                android.content.res.ColorStateList.valueOf(toolbarTint)
        }
        if (KeyboardPrefs.isShowNumRow(this)) {
            // Same policy as the live IME — preview and keyboard cannot drift.
            val digits = KeyboardLayoutPolicy.numberRowDigits(
                isArabic = language.isArabic,
                useArabicIndic = KeyboardPrefs.isArabicDigits(this, false)
            )
            addPreviewKeyRow(rowsHost, digits, keyHeight, tint)
        }
        language.rows.forEachIndexed { index, row ->
            addPreviewKeyRow(rowsHost, KeyboardLanguages.visualKeysForDisplay(language, index, row), keyHeight, tint, index == 2)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        // Mirrors the live IME bottom row (symbols, globe, space, comma,
        // emoji, period, enter) so preview and keyboard never drift.
        val bottomKeys = listOf(
            Triple(KeyboardLayoutPolicy.symbolsKeyLabel(language.isArabic), 1.35f, "symbols"),
            Triple("🌐", 1f, "language"),
            Triple(
                if (KeyboardPrefs.getSpacebarContent(this) == "hidden") "‹   ›"
                else "‹  ${KeyboardLayoutPolicy.spaceKeyLabel(language.isArabic)}  ›",
                3.2f,
                "space"
            ),
            Triple(KeyboardLayoutPolicy.commaKeyLabel(language.isArabic), 0.85f, "comma"),
            Triple("☻", 1f, "emoji"),
            Triple(".", 0.85f, "period"),
            Triple("↵", 1.2f, "enter")
        )
        bottomKeys.forEach { (label, weight, action) ->
            val key = TextView(this).apply {
                text = if (action == "language") {
                    if (language.isArabic) "EN" else "ع"
                } else label
                gravity = Gravity.CENTER
                textSize = if (action == "space") 10f else 12f
                setTextColor(textPrimary)
                background = GlassMaterial.surfaceStateDrawable(
                    this@MainActivity,
                    if (KeyboardPrefs.getKeyboardStyle(this@MainActivity) == "ios") 14 else 10,
                    true
                )
                backgroundTintList = android.content.res.ColorStateList.valueOf(tint)
                isClickable = true
                setOnClickListener {
                    when (action) {
                        "space" -> appendPreviewInput(" ")
                        "comma" -> appendPreviewInput(KeyboardLayoutPolicy.commaKeyOutput(language.isArabic))
                        "period" -> appendPreviewInput(".")
                        "enter" -> appendPreviewInput("\n")
                        "emoji" -> appendPreviewInput("🙂")
                        "language" -> {
                            val currentPreviewLanguageId = livePreviewLanguageId ?: language.id
                            livePreviewLanguageId = KeyboardPrefs.getNextEnabledLanguageId(
                                this@MainActivity,
                                currentPreviewLanguageId
                            )
                            refreshLiveKeyboardPreview()
                        }
                        "symbols" -> android.widget.Toast.makeText(
                            this@MainActivity,
                            "صفحة الرموز غير مفعّلة داخل المعاينة التجريبية.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            bottom.addView(key, LinearLayout.LayoutParams(0, keyHeight, weight).apply {
                setMargins(dp(1), dp(2), dp(1), dp(2))
            })
        }
        rowsHost.addView(bottom)
    }

    private fun addPreviewKeyRow(
        parent: LinearLayout,
        keys: List<String>,
        height: Int,
        tint: Int,
        showDelete: Boolean = false
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        keys.forEach { label ->
            val key = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(textPrimary)
                background = GlassMaterial.surfaceStateDrawable(
                    this@MainActivity,
                    if (KeyboardPrefs.getKeyboardStyle(this@MainActivity) == "ios") 13 else 9,
                    true
                )
                backgroundTintList = android.content.res.ColorStateList.valueOf(tint)
                elevation = dp(1).toFloat()
                isClickable = true
                setOnClickListener { appendPreviewInput(label) }
            }
            row.addView(key, LinearLayout.LayoutParams(0, height, 1f).apply {
                setMargins(dp(1), dp(2), dp(1), dp(2))
            })
        }
        if (showDelete) {
            val delete = TextView(this).apply {
                text = "⌫"
                gravity = Gravity.CENTER
                textSize = 15f
                setTextColor(textPrimary)
                background = GlassMaterial.surfaceStateDrawable(this@MainActivity, 10, true)
                backgroundTintList = android.content.res.ColorStateList.valueOf(tint)
                isClickable = true
                setOnClickListener {
                    val current = livePreviewText?.text?.toString().orEmpty()
                    if (livePreviewHasInput && current.isNotEmpty()) {
                        val next = current.dropLast(1)
                        livePreviewHasInput = next.isNotEmpty()
                        livePreviewText?.text = if (livePreviewHasInput) next
                            else "اضغط على المفاتيح لتجربة شكل الكتابة هنا"
                    }
                }
            }
            row.addView(delete, LinearLayout.LayoutParams(0, height, 1.35f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
        parent.addView(row, fullWidth())
    }

    private fun appendPreviewInput(value: String) {
        val sample = livePreviewText ?: return
        val current = sample.text?.toString().orEmpty()
        if (!livePreviewHasInput) {
            sample.text = value
            livePreviewHasInput = value.isNotEmpty()
        } else {
            sample.append(value)
            livePreviewHasInput = sample.text?.isNotEmpty() == true
        }
    }

    private fun launchClipboardImagePicker() {
        val modern = android.os.Build.VERSION.SDK_INT >= 33
        val picker = if (modern) {
            // Android 13+ system photo picker: works with selected-photo /
            // partial access and needs no media permission (user bug E).
            Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        runCatching { startActivityForResult(picker, REQUEST_CLIPBOARD_IMAGE) }.onFailure {
            val fallback = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { startActivityForResult(fallback, REQUEST_CLIPBOARD_IMAGE) }.onFailure {
                android.widget.Toast.makeText(this, "تعذر فتح منتقي الصور.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Uses the system document picker for Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CLIPBOARD_IMAGE && resultCode == RESULT_OK) {
            if (!KeyboardPrefs.isSmartClipboardEnabled(this)) {
                android.widget.Toast.makeText(this, "الحافظة الذكية متوقفة؛ فعّلها أولاً.", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val uris = mutableListOf<Uri>()
            val clip = data?.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            }
            data?.data?.let { if (uris.isEmpty()) uris.add(it) }
            if (uris.isEmpty()) return
            // Copying, decoding and hashing run on a worker thread so the
            // settings UI never freezes on large camera photos.
            Thread {
                var imported = 0
                var firstError: String? = null
                for (uri in uris) {
                    val error = importClipboardImageFromUri(uri)
                    if (error == null) imported++ else if (firstError == null) firstError = error
                }
                runOnUiThread {
                    val message = when {
                        imported > 0 -> "تمت إضافة $imported صورة إلى الحافظة الذكية"
                        else -> "تعذر حفظ الصورة: " + (firstError ?: "خطأ")
                    }
                    android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
                    if (imported > 0) notifyKeyboardSettingsChanged()
                    if (intent.getBooleanExtra("pick_clipboard_image", false)) finish()
                }
            }.start()
        }
    }

    /**
     * Copies one picked image into app-private storage with a real decode
     * probe and content-hash duplicate check. Returns null on success, or a
     * short error message on failure (user bug E).
     */
    private fun importClipboardImageFromUri(uri: Uri): String? {
        return try {
            synchronized(clipboardImageStorageLock) {
                val imageDirectory = File(filesDir, "clipboard-images").apply { mkdirs() }
                val prefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
                val stamp = System.currentTimeMillis()
                val tempFile = File(imageDirectory, "mozera_${stamp}_${System.nanoTime() % 100000}.tmp")
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                totalBytes += count
                                if (!ClipboardImagePolicy.isWithinSizeLimit(totalBytes)) {
                                    throw IllegalStateException("حجم الصورة أكبر من 20 ميجابايت")
                                }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                        }
                    } ?: throw IllegalStateException("تعذر فتح الصورة المختارة")
                    if (tempFile.length() == 0L) throw IllegalStateException("ملف الصورة فارغ")
                } catch (error: Exception) {
                    tempFile.delete()
                    return error.localizedMessage ?: "تعذر قراءة الصورة"
                }
                // Actual format and integrity come from validated file content
                // (structure check + bounded real decode), never from resolver
                // metadata or a filename extension.
                val detectedMime = validateClipboardImageFile(tempFile)
                if (detectedMime == null) {
                    tempFile.delete()
                    return "صيغة الصورة غير مدعومة أو البيانات تالفة"
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                val dedupeKey = ClipboardImagePolicy.dedupeKey(tempFile.length(), hash)
                val extension = ClipboardImagePolicy.extensionForMime(detectedMime)
                var imageFile = File(imageDirectory, "mozera_${stamp}_${System.nanoTime() % 100000}$extension")
                var suffix = 1
                while (imageFile.exists()) {
                    imageFile = File(imageDirectory, "mozera_${stamp}_${System.nanoTime() % 100000}_${suffix++}$extension")
                }
                if (!tempFile.renameTo(imageFile)) {
                    tempFile.delete()
                    return "تعذر حفظ الصورة"
                }
                // Shared production persistence path: reconcile, deduplicate by
                // content key, commit new state, then delete evicted/orphans.
                val outcome = ClipboardImagePersistence.storeImageFile(
                    prefs, imageDirectory, imageFile, dedupeKey
                )
                if (outcome == ClipboardImagePersistence.StoreOutcome.FAILED) {
                    return "تعذر حفظ بيانات الصورة"
                }
                null
            }
        } catch (error: Exception) {
            error.localizedMessage ?: "خطأ"
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO_PERMISSION) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                sendBroadcast(Intent(LiquidGlassImeService.ACTION_START_VOICE).setPackage(packageName))
            } else {
                android.widget.Toast.makeText(this, "لم يتم منح إذن الميكروفون. يمكنك المحاولة مرة أخرى من زر الميكروفون.", android.widget.Toast.LENGTH_LONG).show()
            }
            finish()
        } else if (requestCode == REQUEST_MIC_SETTINGS) {
            val message = if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
                "إذن الميكروفون مفعّل." else "لم يتم منح إذن الميكروفون."
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun section(title: String, description: String, icon: String = ""): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(17), dp(16), dp(15))
            background = cardBackground(22, false)
            elevation = dp(2).toFloat()
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (icon.isNotEmpty()) {
            titleRow.addView(TextView(this@MainActivity).apply {
                text = icon
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(textPrimary)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(android.graphics.Color.argb(0x26, 0xFF, 0xFF, 0xFF))
                }
            }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) })
        }
        titleRow.addView(TextView(this@MainActivity).apply {
            text = title
            setTextColor(textPrimary)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
        })
        card.addView(titleRow)
        card.addView(TextView(this).apply {
            text = description
            setTextColor(textSecondary)
            textSize = 12f
            setPadding(0, dp(4), 0, dp(13))
        })
        card.addView(android.view.View(this).apply { setBackgroundColor(line) },
            fullWidth().apply { height = dp(1); bottomMargin = dp(10) })
        card.layoutParams = fullWidth().apply { bottomMargin = dp(12) }
        return card
    }

    private fun infoRow(title: String, description: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(10))
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(getColor(R.color.mozera_glass_highlight))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = description
                setTextColor(textSecondary)
                textSize = 12f
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    // --- Gboard-style settings rows (repair group 14) ---------------------
    // Flat rows inside the section cards: leading round icon chip, label,
    // trailing chevron, divider underneath — matching the reference settings
    // screenshots (2026-12-23).

    private fun rowChip(icon: String): TextView = TextView(this).apply {
        text = icon
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(textPrimary)
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(android.graphics.Color.argb(0x26, 0xFF, 0xFF, 0xFF))
        }
    }

    private fun rowDivider(): android.view.View =
        android.view.View(this).apply { setBackgroundColor(line) }

    private fun gboardRowContent(label: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(50)
            setPadding(dp(4), dp(7), dp(4), dp(7))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 14f
                setTextColor(textPrimary)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "›"
                textSize = 19f
                setTextColor(textSecondary)
                setPadding(dp(8), 0, dp(4), 0)
            })
        }
    }

    private fun gboardRow(icon: String, label: String, onClick: () -> Unit): LinearLayout {
        val content = gboardRowContent(label)
        content.setOnClickListener { onClick() }
        content.addView(rowChip(icon), 0, LinearLayout.LayoutParams(dp(30), dp(30)).apply {
            marginEnd = dp(12)
        })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(content, fullWidth())
            addView(rowDivider(), fullWidth())
        }
    }

    private fun actionButton(label: String, icon: String, onClick: () -> Unit): LinearLayout =
        gboardRow(icon, label, onClick)

    private fun vectorActionButton(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout {
        val content = gboardRowContent(label)
        content.setOnClickListener { onClick() }
        content.addView(ImageView(this).apply {
            setImageResource(iconRes)
            contentDescription = label
            scaleType = ImageView.ScaleType.FIT_CENTER
            setColorFilter(textPrimary)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(android.graphics.Color.argb(0x26, 0xFF, 0xFF, 0xFF))
            }
        }, 0, LinearLayout.LayoutParams(dp(30), dp(30)).apply {
            marginEnd = dp(12)
        })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(content, fullWidth())
            addView(rowDivider(), fullWidth())
        }
    }

    private fun settingSwitch(label: String, initial: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(dp(4), dp(5), dp(4), dp(5))
        }
        row.addView(Switch(this).apply {
            text = label
            isChecked = initial
            setTextColor(textPrimary)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, checked ->
                onChange(checked)
                notifyKeyboardSettingsChanged()
            }
        })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row, fullWidth())
            addView(rowDivider(), fullWidth())
        }
    }

    private fun addSlider(parent: LinearLayout, label: String, value: Int, min: Int, max: Int, suffix: String, onChange: (Int) -> Unit) {
        val title = TextView(this).apply {
            setTextColor(textPrimary)
            textSize = 13f
            setPadding(dp(2), dp(10), dp(2), dp(4))
        }
        val seek = SeekBar(this).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, this.max)
            // Refreshed slider look (user feedback: sliders "تعبانة"): tall
            // comfortable hit area, bright accent progress, round thumb with
            // a light rim so the handle is obvious.
            minimumHeight = dp(40)
            setPadding(0, dp(9), 0, dp(9))
            splitTrack = false
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumb = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(accent)
                setStroke(dp(2), android.graphics.Color.WHITE)
                setSize(dp(18), dp(18))
            }
        }
        fun refresh(progress: Int) { title.text = "$label  •  ${progress + min}$suffix" }
        refresh(seek.progress)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                refresh(progress)
                if (fromUser) {
                    onChange(progress + min)
                    notifyKeyboardSettingsChanged()
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        parent.addView(title)
        parent.addView(seek, fullWidth().apply { bottomMargin = dp(8) })
    }

    private fun applyPreviewButtonPlacement() {
        val button = previewButton ?: return
        val isArabic = KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this)).isArabic
        button.layoutDirection = if (isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val params = button.layoutParams as? FrameLayout.LayoutParams ?: return
        params.gravity = Gravity.BOTTOM or if (isArabic) Gravity.RIGHT else Gravity.LEFT
        button.layoutParams = params
    }

    private fun showLanguageDialog(status: TextView) {
        val languages = KeyboardPrefs.getEnabledLanguageIds(this)
            .map { KeyboardLanguages.find(it) }
        val labels = languages.map { it.name }.toTypedArray()
        val selected = languages.indexOfFirst { it.id == KeyboardPrefs.getLanguageId(this) }.coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("اختر لغة الكتابة")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                KeyboardPrefs.setLanguageId(this, languages[which].id)
                status.text = "لغة الكتابة الحالية: ${languages[which].name}"
                applyPreviewButtonPlacement()
                notifyKeyboardSettingsChanged()
                dialog.dismiss()
            }.setNegativeButton("إغلاق", null).show()
    }

    private fun showEnabledLanguagesDialog(status: TextView) {
        val languages = KeyboardLanguages.all
        val labels = languages.map { it.name }.toTypedArray()
        val selectedIds = KeyboardPrefs.getEnabledLanguageIds(this).toMutableSet()
        val checked = BooleanArray(languages.size) { languages[it].id in selectedIds }
        AlertDialog.Builder(this)
            .setTitle("اللغات المتاحة لزر التبديل")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                if (isChecked) selectedIds.add(languages[which].id)
                else selectedIds.remove(languages[which].id)
            }
            .setPositiveButton("حفظ") { _, _ ->
                if (selectedIds.isEmpty()) {
                    android.widget.Toast.makeText(this, "يجب تفعيل لغة واحدة على الأقل.", android.widget.Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                KeyboardPrefs.setEnabledLanguageIds(this, languages.map { it.id }.filter { it in selectedIds })
                val active = KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this))
                status.text = "لغة الكتابة الحالية: ${active.name}"
                applyPreviewButtonPlacement()
                notifyKeyboardSettingsChanged()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showToolbarCustomizer() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        content.addView(TextView(this).apply {
            text = "رتّب الأدوات وحدد ما يظهر في الشريط. التغييرات تحفظ تلقائيًا."
            setTextColor(textSecondary)
            textSize = 13f
        })
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(rows)
        val countLabel = TextView(this).apply { setTextColor(textPrimary); textSize = 13f }
        content.addView(countLabel)
        val countSeek = SeekBar(this).apply {
            max = 4
            progress = KeyboardPrefs.getToolbarVisibleCount(this@MainActivity) - 1
        }
        countLabel.text = "عدد الأدوات الظاهرة: ${countSeek.progress + 1}"
        countSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                countLabel.text = "عدد الأدوات الظاهرة: ${progress + 1}"
                if (fromUser) KeyboardPrefs.setToolbarVisibleCount(this@MainActivity, progress + 1)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        content.addView(countSeek)
        val dialog = AlertDialog.Builder(this).setTitle("تخصيص شريط MOZERA")
            .setView(content).setPositiveButton("تم", null)
            .setNeutralButton("＋ إضافة أداة", null).create()

        fun renderRows() {
            rows.removeAllViews()
            val actions = KeyboardPrefs.getToolbarActions(this)
            actions.forEachIndexed { index, action ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                row.addView(TextView(this).apply {
                    text = toolbarActionName(action)
                    setTextColor(textPrimary)
                    textSize = 13f
                }, LinearLayout.LayoutParams(0, dp(42), 1f))
                fun smallButton(label: String, enabled: Boolean, callback: () -> Unit) {
                    row.addView(Button(this).apply {
                        text = label
                        isEnabled = enabled
                        isAllCaps = false
                        setOnClickListener { callback() }
                    }, LinearLayout.LayoutParams(dp(42), dp(42)))
                }
                smallButton("↑", index > 0) {
                    val updated = actions.toMutableList()
                    val item = updated.removeAt(index)
                    updated.add(index - 1, item)
                    KeyboardPrefs.setToolbarActions(this, updated)
                    renderRows()
                }
                smallButton("↓", index < actions.lastIndex) {
                    val updated = actions.toMutableList()
                    val item = updated.removeAt(index)
                    updated.add(index + 1, item)
                    KeyboardPrefs.setToolbarActions(this, updated)
                    renderRows()
                }
                smallButton("−", true) {
                    KeyboardPrefs.setToolbarActions(this, actions.filterNot { it == action })
                    renderRows()
                }
                rows.addView(row)
            }
        }
        renderRows()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val existing = KeyboardPrefs.getToolbarActions(this)
                val available = KeyboardPrefs.allToolbarActions.filterNot { it in existing }
                if (available.isNotEmpty()) {
                    AlertDialog.Builder(this).setTitle("إضافة أداة")
                        .setItems(available.map { toolbarActionName(it) }.toTypedArray()) { _, which ->
                            KeyboardPrefs.setToolbarActions(this, existing + available[which])
                            renderRows()
                        }.show()
                }
            }
        }
        dialog.setOnDismissListener { notifyKeyboardSettingsChanged() }
        dialog.show()
    }

    private fun showKeyboardPreview() {
        val activeInputMethod = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ).orEmpty()
        val mozeraIsActive = activeInputMethod.startsWith("$packageName/")

        val previewContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val previewStatus = TextView(this).apply {
            text = if (mozeraIsActive) {
                "MOZERA هي لوحة المفاتيح النشطة. اكتب بالأسفل لمعاينة شكلها الفعلي."
            } else {
                "MOZERA ليست لوحة المفاتيح النشطة حاليًا. اختر MOZERA من قائمة لوحات المفاتيح لعرضها هنا."
            }
            setTextColor(textSecondary)
            textSize = 12f
            setPadding(dp(2), 0, dp(2), dp(10))
        }
        val previewInput = EditText(this).apply {
            hint = "اكتب هنا لتجربة لوحة MOZERA..."
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = 17f
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cardBackground(18, false)
        }
        previewContent.addView(previewStatus, fullWidth())
        previewContent.addView(previewInput, fullWidth())
        val dialog = AlertDialog.Builder(this)
            .setTitle("معاينة لوحة المفاتيح")
            .setView(previewContent)
            .setPositiveButton("إغلاق", null)
            .create()
        dialog.setOnShowListener {
            previewInput.requestFocus()
            previewInput.post {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                if (mozeraIsActive) {
                    imm.showSoftInput(previewInput, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    imm.showInputMethodPicker()
                }
            }
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
    }

    private fun toolbarActionName(action: String): String = when (action) {
        "translate" -> "الترجمة"
        "copy" -> "نسخ"
        "cut" -> "قص"
        "paste" -> "لصق"
        "stickers" -> "الملصقات"
        "emoji" -> "الإيموجي"
        "clipboard" -> "الحافظة"
        "text_edit" -> "تعديل النص"
        "voice" -> "الإملاء الصوتي"
        "settings" -> "الإعدادات"
        "save_snippet" -> "حفظ النص المحدد"
        else -> action
    }

    private fun cardBackground(radius: Int, hero: Boolean): LayerDrawable =
        GlassMaterial.surfaceDrawable(this, radius, hero)

    private fun fullWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
