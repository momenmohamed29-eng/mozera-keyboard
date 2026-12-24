package com.liquidglass.keyboard

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import android.content.ClipboardManager
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.SpeechRecognizer
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import android.widget.EditText
import java.util.Locale
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.HorizontalScrollView
import android.widget.GridLayout
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import android.widget.ScrollView
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable

class LiquidGlassImeService : InputMethodService() {

    companion object {
        const val ACTION_LAYOUT_CHANGED = "com.liquidglass.keyboard.ACTION_LAYOUT_CHANGED"
        const val ACTION_START_VOICE = "com.liquidglass.keyboard.ACTION_START_VOICE"
    }

    private val blurStateListener = java.util.function.Consumer<Boolean> { enabled ->
        handler.post {
            val imeWindow = getWindow()?.window ?: return@post
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { imeWindow.setBackgroundBlurRadius(if (enabled) dp(42) else 0) }
            }
        }
    }
    private var blurListenerRegistered = false

    private val handler = Handler(Looper.getMainLooper())
    private val clipboardManager by lazy { getSystemService(CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipboardChangeListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureClipboardTextHistory()
    }
    private var clipboardListenerRegistered = false
    private val layoutChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_START_VOICE) {
                pendingVoiceStart = true
                isVoicePanelVisible = true
                if (isInputViewShown && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    pendingVoiceStart = false
                    isVoicePanelVisible = false
                    startInlineVoice()
                }
            } else if (intent?.action == ACTION_LAYOUT_CHANGED) {
                needsInputViewRefresh = true
                if (isInputViewShown) {
                    needsInputViewRefresh = false
                    setInputView(onCreateInputView())
                }
            }
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        languageDetectionRequestId += 1
        super.onStartInput(attribute, restarting)
    }

    override fun onFinishInput() {
        languageDetectionRequestId += 1
        super.onFinishInput()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // Refresh the enter/search glyph from the LIVE editor — a stale
        // "search" key from a previous field caused crashes/confusion
        // ("بدل ما يجيب لي زرار الانتر الاقيه جايب لي زرار البحث").
        runCatching {
            val action = (info?.imeOptions ?: currentInputEditorInfo?.imeOptions ?: 0) and
                EditorInfo.IME_MASK_ACTION
            val label = KeyboardLayoutPolicy.enterKeyLabel(action)
            enterButton?.let { button ->
                if (button.text != label) button.text = label
            }
        }
        // The keyboard must ALWAYS open on the letters page (user feedback
        // 2026-12-23: resuming on ?123 or a leftover panel is unacceptable).
        if (isSymbolsLayout || isSymbolsSecondPage || isClipboardPanelVisible ||
            isTranslationLangSheetVisible || isEmojiPanelVisible
        ) {
            isSymbolsLayout = false
            isSymbolsSecondPage = false
            isClipboardPanelVisible = false
            isTranslationLangSheetVisible = false
            isEmojiPanelVisible = false
            handler.post { setInputView(onCreateInputView()) }
        }
        // Adaptive labels: resume cross-layer colour sampling on the live
        // keyboard (stopped when the input view finished last time).
        inputRootRef?.get()?.let { HonorGlassBridge.resume(it) }
        // Screenshot → clipboard (opt-in from settings): watch the gallery's
        // Screenshots folder and import each new capture into the panel.
        maybeObserveScreenshots()
        if (!clipboardListenerRegistered) {
            clipboardManager.addPrimaryClipChangedListener(clipboardChangeListener)
            clipboardListenerRegistered = true
        }
        // Snapshot the existing primary clip on every keyboard open. The
        // capture method enforces the explicit Smart Clipboard opt-in and
        // refuses sensitive editor fields; the listener alone only sees future changes.
        captureClipboardTextHistory(showFeedback = false, forceImageImport = false)
        if (pendingVoiceStart && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pendingVoiceStart = false
            isVoicePanelVisible = false
            handler.post { startInlineVoice() }
        }
        else if (needsInputViewRefresh) {
            // Rebuild only after an explicit settings/picker change, never on
            // every keyboard open. Full view reconstruction on each focus was
            // causing avoidable jank and input latency.
            needsInputViewRefresh = false
            handler.post { setInputView(onCreateInputView()) }
        }
    }
    override fun onFinishInputView(finishingInput: Boolean) {
        dismissKeyPreview()
        HonorGlassBridge.stop()
        if (isTranslationPanelVisible) finishLiveTranslation()
        if (clipboardListenerRegistered) {
            runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardChangeListener) }
            clipboardListenerRegistered = false
        }
        super.onFinishInputView(finishingInput)
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply { addAction(ACTION_LAYOUT_CHANGED); addAction(ACTION_START_VOICE) }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(layoutChangeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(layoutChangeReceiver, filter)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                getSystemService(android.view.WindowManager::class.java)
                    .addCrossWindowBlurEnabledListener(blurStateListener)
                blurListenerRegistered = true
            }
        }
    }
    private var isShiftActive = false
    private var isCapsLock = false
    private var isSymbolsLayout = false
    private var isEmojiPanelVisible = false
    private var selectedEmojiCategory = "الوجوه"
    private var isStickerPanelVisible = false
    private var isQuickSettingsVisible = false
    private var isClipboardPanelVisible = false
    // Clipboard panel transient UI state (inline flows — AlertDialog never
    // opens from an IME window, so search/move/edit/add all live in-panel).
    private var clipboardSearchQuery: String? = null
    private var clipboardSearchField: EditText? = null
    private var clipboardSearchRebuild: Runnable? = null
    private var clipboardPendingMove: String? = null
    private var clipboardEditingSnippet: String? = null
    private var clipboardClearArmed = false
    private var clipboardSortNewest = true
    private var clipboardManageFolders = false
    private var clipboardAddingFolder = false
    private var translationDraft: String = ""
    private var translationSourceLanguage: String = "auto"
    private var translationTargetLanguage: String = "en"
    private var translationInputField: EditText? = null
    private var translationStatusView: TextView? = null
    private var translationStatusLabel: TextView? = null
    private var translationErrorNotified = false
    private var liveTranslationController: LiveTranslationController? = null
    private var translationInputConnection: InputConnection? = null
    private var isTranslationPanelVisible = false
    private var isTranslationLangSheetVisible = false
    private var translationLangSheetSource = true
    private var isVoicePanelVisible = false
    private var voiceRecognitionController: VoiceRecognitionController? = null
    private var voiceIsListening = false
    private var pendingVoiceStart = false
    private var needsInputViewRefresh = false
    private var voiceTranscript = ""
    private var voiceStatus = "جاهز للاستماع"
    private var voiceHasComposingText = false
    private var voiceStopRequested = false
    private var voiceInputConnection: InputConnection? = null
    private var voiceStatusView: TextView? = null
    private var voiceTranscriptView: TextView? = null
    private var voiceStartButton: TextView? = null
    private val currentLanguage: KeyboardLanguage
        get() = KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this))
    private var isDeleting = false
    private var toolbarView: LinearLayout? = null
    private var suggestionStrip: LinearLayout? = null
    private var suggestionContainer: HorizontalScrollView? = null
    private val suggestionViews = mutableListOf<TextView>()
    /** Clipboard thumbnails decode off the main thread — a panel full of
     *  screenshots used to jank (and fail silently into blank tiles). */
    private val imageExecutor = java.util.concurrent.Executors.newFixedThreadPool(2)
    /** Live enter/search key — the label is refreshed on every input start so
     *  a stale search glyph never shows in a chat (and vice versa). */
    private var enterButton: TextView? = null
    private var lastRenderedSuggestions: List<KeyboardSuggestion> = emptyList()
    private var suggestionRequestId = 0
    private var languageIdentifier: LanguageIdentifier? = null
    private var languageDetectionRequestId = 0

    private val deleteRunnable = object : Runnable {
        override fun run() {
            if (!isDeleting) return
            deleteKeyboardText()
            handler.postDelayed(this, 65L)
        }
    }

    private val symbolRows = KeyboardSymbolLayouts.primary
    private val extraSymbolRows = KeyboardSymbolLayouts.secondary
    private var isSymbolsSecondPage = false

    override fun onCreateInputView(): View {
        suggestionViews.clear()
        lastRenderedSuggestions = emptyList()
        // Leaving the clipboard resets its inline flows.
        if (!isClipboardPanelVisible) {
            clipboardSearchQuery = null
            clipboardSearchField = null
            clipboardSearchRebuild = null
            clipboardPendingMove = null
            clipboardEditingSnippet = null
            clipboardClearArmed = false
            clipboardManageFolders = false
            clipboardAddingFolder = false
        }
        // No harsh black strip under the keyboard: the nav bar takes the
        // keyboard's own dark glass tone (Gboard-style continuity).
        runCatching {
            val imeWindow = getWindow()?.window ?: return@runCatching
            imeWindow.navigationBarColor = Color.rgb(22, 24, 30)
            imeWindow.setBackgroundDrawable(ColorDrawable(Color.rgb(22, 24, 30)))
        }
        applyPreferredRefreshRate()
        applyGlassWindowEffect()
        applyFloatingWindow()
        val keyHeightDp = KeyboardPrefs.getKeyHeightDp(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(6), dp(6), dp(6), dp(8))
            // Honor liquid glass: the HnLiquidGlassMaterial on this root IS
            // the surface (real backdrop refraction through layerBackdrop) —
            // keep the window clear so the material shows instead of being
            // painted over by flat glass (user feedback: "no liquid glass").
            background = if (HonorGlassBridge.isAvailable()) ColorDrawable(Color.TRANSPARENT)
            else glassKeyboardSurface()
            elevation = dp(8).toFloat()
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            // Toolbar and keys share one continuous glass body.
            background = ColorDrawable(Color.TRANSPARENT)
            elevation = 0f
        }
        // Floating mode exposes a drag grip and a dock button first in the bar.
        floatingToolbarControls().forEach { control ->
            topBar.addView(control, LinearLayout.LayoutParams(dp(34), dp(40)))
        }
        val quickButton = makeIconActionButton(R.drawable.ic_tool_sparkle, "الأدوات السريعة") {
            isQuickSettingsVisible = !isQuickSettingsVisible
            setInputView(onCreateInputView())
        }
        topBar.addView(quickButton, LinearLayout.LayoutParams(dp(42), dp(40)))
        val suggestionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            visibility = View.GONE
        }
        val suggestions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        repeat(3) {
            val chip = makeActionButton("") { }
            chip.visibility = View.GONE
            chip.textSize = 12f
            // One line, ellipsized, tall enough box — the strip must never
            // clip glyphs again ("نصه بس اللي ظاهر").
            chip.maxLines = 1
            chip.ellipsize = android.text.TextUtils.TruncateAt.END
            chip.includeFontPadding = false
            chip.gravity = Gravity.CENTER
            suggestions.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { leftMargin = dp(2); rightMargin = dp(2) })
            suggestionViews.add(chip)
        }
        suggestionScroll.addView(suggestions)
        suggestionStrip = suggestions
        suggestionContainer = suggestionScroll
        topBar.addView(suggestionScroll, LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(4); rightMargin = dp(4) })
        // Keep the mic pinned to the far end even when the suggestion strip
        // is hidden: a weight-1 spacer preserves the gap so the mic and the
        // quick-settings button never sit stuck together (user feedback
        // 2026-12-23). Layout direction flips the pair per language:
        // Arabic → mic left / quick right, English → quick left / mic right.
        topBar.addView(View(this), LinearLayout.LayoutParams(0, dp(40), 1f))
        val microphoneButton = makeIconActionButton(R.drawable.ic_tool_mic, "الإملاء الصوتي") { launchVoiceInput() }
        topBar.addView(microphoneButton, LinearLayout.LayoutParams(dp(42), dp(40)))
        topBar.layoutDirection = if (currentLanguage.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        toolbarView = topBar

        // The clipboard REPLACES the whole keyboard, Gboard-style: while it
        // is open the composer, toolbar and key rows stay hidden and the
        // panel fills the entire input area (user feedback: the old strip
        // was too small to read or use).
        if (isTranslationLangSheetVisible && !isTranslationPanelVisible) {
            isTranslationLangSheetVisible = false
        }
        if (!isClipboardPanelVisible) {
            if (isTranslationLangSheetVisible) {
                root.addView(createTranslationLanguageSheet())
            } else if (isTranslationPanelVisible) {
                root.addView(createTranslationPanel())
            }
            root.addView(topBar)
        }

        if (isQuickSettingsVisible && !isClipboardPanelVisible) {
            root.addView(createQuickSettingsPanel())
        }
        if (isClipboardPanelVisible) {
            root.addView(
                createClipboardPanel(),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
            )
        }
        if (!isClipboardPanelVisible) {
            if (isVoicePanelVisible) {
                root.addView(createVoicePanel())
            }
            if (isEmojiPanelVisible) {
                root.addView(createEmojiPanel())
            } else if (isStickerPanelVisible) {
            val stickerPanel = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(7), 0, dp(7))
            }
            listOf("🌟", "💎", "🎉", "❤️", "🔥", "👏", "😍", "😂").forEach { sticker ->
                val item = makeActionButton(sticker) {
                    currentInputConnection?.commitText(sticker, 1)
                    isStickerPanelVisible = false
                    setInputView(onCreateInputView())
                }
                stickerPanel.addView(item, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    leftMargin = dp(2)
                    rightMargin = dp(2)
                })
            }
            root.addView(stickerPanel)
            }
        }

        val keysContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (currentLanguage.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val activeRows = if (isSymbolsLayout) {
            if (isSymbolsSecondPage) extraSymbolRows else symbolRows
        } else KeyboardLanguages.rowsForStyle(currentLanguage, KeyboardPrefs.getKeyboardStyle(this))

        // Apply numeric-row and Arabic-digit preferences to the live keyboard.
        if (!isSymbolsLayout && KeyboardPrefs.isShowNumRow(this)) {
            val numberRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(keyHeightDp)
                ).apply {
                    topMargin = dp(3)
                    bottomMargin = dp(3)
                }
            }
            // Arabic is read right-to-left, so reverse the physical row to keep 1..0
            // in the same visual reading order as Gboard. Requirements §2 orders
            // live in KeyboardLayoutPolicy so tests can lock them without a device.
            val digits = KeyboardLayoutPolicy.numberRowDigits(
                isArabic = currentLanguage.isArabic,
                useArabicIndic = KeyboardPrefs.isArabicDigits(this, false)
            )
            digits.forEach { digit ->
                numberRow.addView(makeKeyButton(digit) {
                    commitKeyboardText(digit)
                }, weightedKey(1f))
            }
            applySplitGap(numberRow)
            keysContainer.addView(numberRow)
        }

        activeRows.forEachIndexed { rowIndex, row ->
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(keyHeightDp)
                ).apply {
                    topMargin = dp(3)
                    bottomMargin = dp(3)
                }
            }

            // Center the nine-key home row instead of stretching its keys.
            if (rowIndex == 1 && !isSymbolsLayout && !currentLanguage.isArabic) {
                rowLayout.addView(spacer(0), LinearLayout.LayoutParams(0, 1, 0.5f))
            }

            // Shift is meaningful only for English letters.
            if (rowIndex == 2 && !isSymbolsLayout && !currentLanguage.isArabic) {
                rowLayout.addView(makeUtilityKey(if (isCapsLock) "⇪" else "⇧") {
                    if (isShiftActive) {
                        isCapsLock = !isCapsLock
                        isShiftActive = isCapsLock
                    } else {
                        isShiftActive = true
                    }
                    setInputView(onCreateInputView())
                }, weightedKey(KeyboardLayoutPolicy.SHIFT_WEIGHT))
            }

            val visualKeys = KeyboardLanguages.visualKeysForDisplay(currentLanguage, rowIndex, row)
            visualKeys.forEach { key ->
                val label = if (!currentLanguage.isArabic && !isSymbolsLayout && (isShiftActive || isCapsLock)) {
                    key.uppercase()
                } else key
                rowLayout.addView(makeKeyButton(label) {
                    commitKeyboardText(label)
                    if (isShiftActive && !isCapsLock && !currentLanguage.isArabic) {
                        isShiftActive = false
                        setInputView(onCreateInputView())
                    }
                }, weightedKey(1f))
            }

            if (rowIndex == 1 && !isSymbolsLayout && !currentLanguage.isArabic) {
                rowLayout.addView(spacer(0), LinearLayout.LayoutParams(0, 1, 0.5f))
            }

            if (rowIndex == 2) {
                // One fixed gap between the last letter and Backspace on both
                // Arabic and English — the physical side never changes.
                rowLayout.addView(spacer(dp(KeyboardLayoutPolicy.BACKSPACE_GAP_DP)))
                val deleteKey = makeUtilityKey("⌫") {
                    deleteKeyboardText()
                }
                deleteKey.setOnLongClickListener {
                    isDeleting = true
                    handler.post(deleteRunnable)
                    true
                }
                deleteKey.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_UP ||
                        event.action == MotionEvent.ACTION_CANCEL
                    ) {
                        isDeleting = false
                        handler.removeCallbacks(deleteRunnable)
                    }
                    false
                }
                rowLayout.addView(deleteKey, weightedKey(KeyboardLayoutPolicy.BACKSPACE_WEIGHT))
            }

            applySplitGap(rowLayout)
            keysContainer.addView(rowLayout)
        }

        if (!isEmojiPanelVisible && !isClipboardPanelVisible) root.addView(keysContainer)

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply { topMargin = dp(4) }
        }

        val fallbackSpaceLabel = KeyboardLayoutPolicy.spaceKeyLabel(currentLanguage.isArabic)
        val spacebarContent = if (KeyboardPrefs.getSpacebarContent(this) == "hidden") "‹     ›" else "‹   $fallbackSpaceLabel   ›"
        val spaceBtn = makeKeyButton(spacebarContent) {
            commitKeyboardText(" ")
        }.apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            contentDescription = "Space"
        }
        var spaceDownX = 0f
        var spacePointerId = MotionEvent.INVALID_POINTER_ID
        spaceBtn.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    spaceDownX = event.rawX
                    spacePointerId = event.getPointerId(0)
                    view.isPressed = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (spacePointerId != MotionEvent.INVALID_POINTER_ID &&
                        KeyboardPrefs.isSpaceSwipeLanguageEnabled(this)
                    ) {
                        val distance = event.rawX - spaceDownX
                        if (kotlin.math.abs(distance) >= dp(18)) {
                            val swipeLeft = distance < 0f
                            val targetId = EnabledLanguagePolicy.swipeTarget(
                                currentLanguage.id,
                                KeyboardPrefs.getEnabledLanguageIds(this),
                                swipeLeft
                            )
                            val localeHint = KeyboardLanguages.find(targetId).localeTag.uppercase(Locale.ROOT)
                            spaceBtn.text = if (swipeLeft) "$localeHint ←" else "→ $localeHint"
                            spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
                        } else {
                            spaceBtn.text = spacebarContent
                            spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Multi-touch gestures must not accidentally insert a space.
                    spacePointerId = MotionEvent.INVALID_POINTER_ID
                    spaceBtn.text = spacebarContent
                    spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                    view.isPressed = false
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val activePointer = spacePointerId
                    val distance = event.rawX - spaceDownX
                    val insideKey = event.x >= 0f && event.x <= view.width &&
                        event.y >= 0f && event.y <= view.height
                    spacePointerId = MotionEvent.INVALID_POINTER_ID
                    view.isPressed = false
                    if (activePointer != MotionEvent.INVALID_POINTER_ID &&
                        event.getPointerId(event.actionIndex) == activePointer
                    ) {
                        if (KeyboardPrefs.isSpaceSwipeLanguageEnabled(this) &&
                            kotlin.math.abs(distance) >= dp(42)
                        ) {
                            // Left advances; right moves back through enabled languages.
                            switchPrimaryLanguage(swipeLeft = distance < 0f)
                        } else if (insideKey) {
                            spaceBtn.text = spacebarContent
                            spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                            // Route ordinary taps through the key's click handler.
                            // This preserves one consistent path for haptics,
                            // translation-composer input, and the real editor.
                            view.performClick()
                        } else {
                            spaceBtn.text = spacebarContent
                            spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                        }
                    } else {
                        spaceBtn.text = spacebarContent
                        spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    spacePointerId = MotionEvent.INVALID_POINTER_ID
                    spaceBtn.text = spacebarContent
                    spaceBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                    view.isPressed = false
                    true
                }
                else -> true
            }
        }
        val enterLabel = KeyboardLayoutPolicy.enterKeyLabel(
            currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                ?: EditorInfo.IME_ACTION_UNSPECIFIED
        )
        val enterBtn = makeActionButton(enterLabel) {
            runCatching {
                val ic = currentInputConnection ?: return@runCatching
                val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: 0
                if (action != 0 && action != EditorInfo.IME_ACTION_NONE) {
                    ic.performEditorAction(action)
                } else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            }.onFailure {
                runCatching { sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER) }
            }
        }.apply {
            textSize = 23f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.mozera_text_primary))
            includeFontPadding = false
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(getColor(R.color.mozera_wine), getColor(R.color.mozera_wine_deep))).apply {
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), getColor(R.color.mozera_accent_soft))
            }
            elevation = dp(4).toFloat()
            contentDescription = "إدخال أو إرسال"
            enterButton = this
        }
        bottomRow.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val symbolsLabel = when {
            !isSymbolsLayout -> KeyboardLayoutPolicy.symbolsKeyLabel(currentLanguage.isArabic)
            // Gboard labels the letters key with the language's own script
            // (ABC on English, أ ب ج on Arabic).
            isSymbolsSecondPage -> if (currentLanguage.isArabic) "أ ب ج" else "ABC"
            else -> "=\\<"
        }
        val symbolsButton = makeActionButton(symbolsLabel) {
            if (!isSymbolsLayout) {
                isSymbolsLayout = true
                isSymbolsSecondPage = false
            } else if (!isSymbolsSecondPage) {
                isSymbolsSecondPage = true
            } else {
                isSymbolsLayout = false
                isSymbolsSecondPage = false
            }
            setInputView(onCreateInputView())
        }.apply {
            contentDescription = "الأرقام والرموز"
            textSize = 12f
            // Never stack the ؟١٢٣ glyphs vertically (user feedback: the
            // label wrapped into a column).
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(4), 0, dp(4), 0)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            // FIRST_STRONG would read ؟ (Arabic question mark) as the
            // paragraph's RTL signal and MIRROR the whole label — the exact
            // "؟١٢٣ looks flipped" bug. Force an LTR paragraph like Gboard.
            textDirection = View.TEXT_DIRECTION_LTR
        }
        symbolsButton.setOnLongClickListener {
            if (isSymbolsLayout) { isSymbolsSecondPage = !isSymbolsSecondPage; setInputView(onCreateInputView()) }
            true
        }
        val languageButton = makeIconActionButton(R.drawable.ic_tool_language, "تبديل اللغة") {
            if (KeyboardPrefs.getLanguageButtonAction(this) == "picker") showLanguagePicker()
            else switchPrimaryLanguage()
        }
        // Gboard bottom row (user feedback 2026-12-23): the comma and emoji
        // live in ONE key on the LEFT — a short tap types the comma, holding
        // it opens the emoji panel — followed by the globe, space, period
        // and the action key. The standalone right-side emoji key is gone.
        val commaEmojiButton = makeKeyButton(
            KeyboardLayoutPolicy.commaKeyLabel(currentLanguage.isArabic),
            onClick = {
                commitKeyboardText(KeyboardLayoutPolicy.commaKeyOutput(currentLanguage.isArabic))
            },
            onLongPress = {
                isEmojiPanelVisible = true
                setInputView(onCreateInputView())
            }
        ).apply { contentDescription = "فاصلة — مطولاً لإيموجي"; textSize = 18f }
        val periodButton = makeKeyButton(".") {
            commitKeyboardText(".")
        }.apply { contentDescription = "نقطة"; textSize = 18f }
        bottomRow.addView(symbolsButton, LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.MATCH_PARENT))
        bottomRow.addView(commaEmojiButton, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT))
        bottomRow.addView(languageButton, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT))
        bottomRow.addView(spaceBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3.2f))
        bottomRow.addView(periodButton, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT))
        bottomRow.addView(
            enterBtn,
            LinearLayout.LayoutParams(dp(KeyboardLayoutPolicy.ENTER_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = dp(KeyboardLayoutPolicy.ENTER_GAP_DP)
            }
        )
        if (!isEmojiPanelVisible && !isClipboardPanelVisible) root.addView(bottomRow)
        if (KeyboardPrefs.isFloatingMode(this) && !isClipboardPanelVisible) {
            root.addView(createFloatingBottomBar())
        }
        updateSmartSuggestions()

        // One-handed dock (repair group 4): shrink the keyboard to a screen
        // side with a chevron to restore full width — Gboard-style.
        val oneHandMode = KeyboardPrefs.getOneHandMode(this)
        if (oneHandMode == OneHandModePolicy.OFF || KeyboardPrefs.isFloatingMode(this) ||
            isClipboardPanelVisible
        ) {
            return bindHonorGlass(root)
        }
        val wrapper = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val dockedWidth =
            (resources.displayMetrics.widthPixels * OneHandModePolicy.widthFraction(oneHandMode)).toInt()
        val contentParams = FrameLayout.LayoutParams(dockedWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = if (oneHandMode == OneHandModePolicy.RIGHT) Gravity.END else Gravity.START
        }
        wrapper.addView(root, contentParams)
        val restore = makeActionButton(
            if (oneHandMode == OneHandModePolicy.RIGHT) "›" else "‹"
        ) {
            KeyboardPrefs.setOneHandMode(this, OneHandModePolicy.OFF)
            setInputView(onCreateInputView())
        }.apply {
            textSize = 20f
            contentDescription = "إلغاء وضع اليد الواحدة"
        }
        wrapper.addView(
            restore,
            FrameLayout.LayoutParams(dp(30), dp(72)).apply {
                gravity = if (oneHandMode == OneHandModePolicy.RIGHT) {
                    Gravity.START or Gravity.CENTER_VERTICAL
                } else {
                    Gravity.END or Gravity.CENTER_VERTICAL
                }
            }
        )
        return bindHonorGlass(wrapper)
    }

    private var inputRootRef: java.lang.ref.WeakReference<View>? = null

    /**
     * Real MagicOS liquid glass (LiquidGboard's HonorGlass recipe): window
     * blur behind the keyboard, body material with edge light, per-key
     * lens materials, and the cross-layer colour picker that glides the
     * labels white↔black with the app behind. No-ops on non-Honor firmware.
     */
    private fun bindHonorGlass(v: View): View {
        inputRootRef = java.lang.ref.WeakReference(v)
        HonorGlassBridge.applyWindowMaterial(v, 18f)
        HonorGlassBridge.onKeyboardRebuilt(v)
        return v
    }

    /**
     * Floating-mode control strip below the space row (user feedback
     * 2026-12-23): drag anywhere on the wide handle to move the window,
     * cycle the size with the size button, or dock with ▼.
     */
    private fun createFloatingBottomBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = glassPanelDrawable(dp(12), true)
        }
        val drag = makeActionButton("⇄ اسحب للتحريك") {
            // Tap does nothing; dragging on the handle moves the window.
        }.apply {
            contentDescription = "سحب لتحريك اللوحة العائمة"
            textSize = 12f
        }
        attachFloatingDrag(drag)
        bar.addView(drag, LinearLayout.LayoutParams(0, dp(34), 1f))
        val size = makeActionButton("الحجم") {
            val steps = floatArrayOf(0.55f, 0.65f, 0.78f, 0.92f)
            val current = KeyboardPrefs.getFloatingScale(this)
            val idx = steps.indexOfFirst { kotlin.math.abs(it - current) < 0.01f }
                .let { if (it < 0) 2 else it }
            val next = steps[(idx + 1) % steps.size]
            KeyboardPrefs.setFloatingScale(this, next)
            applyFloatingWindow()
            setInputView(onCreateInputView())
        }.apply {
            textSize = 12f
            contentDescription = "تغيير حجم اللوحة العائمة"
        }
        bar.addView(size, LinearLayout.LayoutParams(dp(64), dp(34)))
        val dock = makeActionButton("▼") {
            KeyboardPrefs.setFloatingMode(this, false)
            KeyboardPrefs.setFloatingOffset(this, 0, 0)
            applyFloatingWindow()
            setInputView(onCreateInputView())
        }.apply {
            textSize = 14f
            contentDescription = "إرجاع اللوحة إلى أسفل الشاشة"
        }
        bar.addView(dock, LinearLayout.LayoutParams(dp(44), dp(34)))
        return bar
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)

        if (newSelStart > oldSelStart && !isTranslationPanelVisible &&
            KeyboardPrefs.isAutomaticLanguageDetectionEnabled(this) &&
            !isLanguageDetectionExcludedEditor()
        ) {
            val before = currentInputConnection?.getTextBeforeCursor(160, 0)?.toString().orEmpty()
            val boundary = before.lastOrNull()
            if (boundary != null && (boundary.isWhitespace() || boundary in ".,;:!?؟،")) {
                LanguageDetectionPolicy.completedWord(before)?.let { word ->
                    requestAutomaticLanguageDetection(word, before)
                }
            }
        }

        // Learn only after a completed token boundary. Password and no-learning
        // fields are excluded by isSensitiveEditor(); personal identifiers have
        // their own explicit opt-in, separate from ordinary vocabulary learning.
        if (newSelStart > oldSelStart && !isSensitiveEditor()) {
            val learnWords = KeyboardPrefs.isPersonalLearningEnabled(this)
            val learnPersonalData = KeyboardPrefs.isPersonalDataLearningEnabled(this)
            if (learnWords || learnPersonalData) {
                val before = currentInputConnection?.getTextBeforeCursor(160, 0)?.toString().orEmpty()
                val boundary = before.lastOrNull()
                if (boundary != null && (boundary.isWhitespace() || boundary in ".,;:!?؟،")) {
                    runCatching {
                        PersonalLexiconPolicy.completedToken(before)?.let { token ->
                            PersonalLexiconStore.learnCompletedToken(
                                this,
                                token,
                                allowPersonalData = learnPersonalData,
                                allowWords = learnWords
                            )
                        }
                    }
                }
            }
        }
        updateSmartSuggestions()
    }

    private fun isLanguageDetectionExcludedEditor(): Boolean {
        if (isAutocorrectExcludedEditor()) return true
        val inputType = currentInputEditorInfo?.inputType ?: return true
        return (inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
    }

    private fun requestAutomaticLanguageDetection(word: String, expectedBefore: String) {
        if (word.length < LanguageDetectionPolicy.MIN_WORD_LENGTH) return
        val connection = currentInputConnection ?: return
        val editor = currentInputEditorInfo ?: return
        val requestId = ++languageDetectionRequestId
        val identifier = languageIdentifier ?: LanguageIdentification.getClient().also {
            languageIdentifier = it
        }
        identifier.identifyPossibleLanguages(word)
            .addOnSuccessListener { identified ->
                handler.post {
                    if (requestId != languageDetectionRequestId ||
                        currentInputConnection !== connection ||
                        currentInputEditorInfo !== editor ||
                        isTranslationPanelVisible ||
                        isLanguageDetectionExcludedEditor()
                    ) return@post
                    val latestBefore = connection.getTextBeforeCursor(160, 0)?.toString().orEmpty()
                    if (latestBefore != expectedBefore) return@post
                    val targetId = LanguageDetectionPolicy.targetLanguageId(
                        identified.map { LanguageDetectionCandidate(it.languageTag, it.confidence) },
                        word,
                        KeyboardPrefs.getEnabledLanguageIds(this),
                        currentLanguage.id,
                        KeyboardLanguages.all
                    ) ?: return@post
                    if (targetId == currentLanguage.id) return@post
                    KeyboardPrefs.setLanguageId(this, targetId)
                    isShiftActive = false
                    isCapsLock = false
                    isSymbolsLayout = false
                    if (isInputViewShown) setInputView(onCreateInputView())
                }
            }
            .addOnFailureListener {
                // Language detection is optional; typing must remain unaffected on failure.
            }
    }

    private fun isPasswordField(): Boolean {
        val editor = currentInputEditorInfo ?: return false
        val variation = editor.inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun isSensitiveEditor(): Boolean {
        val editor = currentInputEditorInfo ?: return true
        val noPersonalizedLearning =
            editor.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return isPasswordField() || noPersonalizedLearning
    }

    private var suggestionsDebouncePending = false

    /**
     * Coalesce suggestion refreshes: fast typing fires this on every commit
     * and the synchronous prefix pass + IPC caused visible lag (user
     * feedback 2026-12-23: "the space key hangs / typing feels broken").
     * One delayed run per burst keeps the strip fresh without blocking keys.
     */
    private fun updateSmartSuggestions() {
        if (suggestionsDebouncePending) return
        suggestionsDebouncePending = true
        handler.postDelayed({
            suggestionsDebouncePending = false
            updateSmartSuggestionsNow()
        }, 45)
    }

    private fun updateSmartSuggestionsNow() {
        val strip = suggestionStrip ?: return
        val toolbar = toolbarView ?: return
        suggestionRequestId += 1
        val requestId = suggestionRequestId
        val editor = currentInputEditorInfo
        val isSensitive = isSensitiveEditor()
        val translationEditor = translationInputField?.takeIf { isTranslationPanelVisible }
        val before = if (isSensitive) null else if (translationEditor != null) {
            translationEditor.text?.toString()
        } else currentInputConnection?.getTextBeforeCursor(100, 0)?.toString()
        if (isSensitive || !KeyboardPrefs.isShowSuggestionsEnabled(this) || before.isNullOrBlank()) {
            renderSuggestions(emptyList())
            return
        }

        val prefix = SmartSuggestionEngine.lastWordPrefix(before)
        // Follow the language of the word being typed, not just the keyboard
        // mode: English words in the Arabic layout get English suggestions and
        // vice versa (user feedback 2026-12-23: "English/Arabic gets mixed
        // up"). Mixed script falls back to the active layout.
        val wordHasArabic = prefix.any { it in '؀'..'ۿ' }
        val wordHasLatin = prefix.any { it in 'a'..'z' || it in 'A'..'Z' }
        val isArabic = when {
            wordHasArabic && !wordHasLatin -> true
            wordHasLatin && !wordHasArabic -> false
            else -> currentLanguage.isArabic
        }
        // Gboard strip rules (user feedback: "typing Arabic, it suggests
        // French/English"): predictions follow the word being typed, and the
        // cursor sitting AFTER foreign text (empty prefix, foreign context)
        // must never leak that foreign context into this keyboard — only the
        // clipboard chip may show in that state.
        val lastWord = before.trim().split(Regex("\\s+")).lastOrNull().orEmpty()
        val lastWordLatin = lastWord.any { it in 'a'..'z' || it in 'A'..'Z' }
        val lastWordArabic = lastWord.any { it in '؀'..'ۿ' }
        val contextForeign = prefix.isEmpty() &&
            ((currentLanguage.isArabic && lastWordLatin) || (!currentLanguage.isArabic && lastWordArabic))
        val personalCandidates = if (prefix.isNotEmpty()) {
            runCatching { PersonalLexiconStore.completions(this, prefix) }.getOrDefault(emptyList())
        } else emptyList()
        // Stable first paint: mid-word shows the personal candidates only and
        // the async dictionary pass upgrades the row once — no more chips
        // flickering in and out ("اقتراح كل شوية بيقعد يظهر لي").
        val afterSpace = before.lastOrNull()?.isWhitespace() == true
        val immediate = when {
            contextForeign -> emptyList()
            afterSpace -> runCatching {
                SmartSuggestionEngine.suggest(before, isArabic, emptyList())
            }.getOrDefault(emptyList())
            personalCandidates.isNotEmpty() -> personalCandidates.map {
                KeyboardSuggestion(it, lastWord.length)
            }
            else -> runCatching {
                SmartSuggestionEngine.suggest(before, isArabic, emptyList())
            }.getOrDefault(emptyList())
        }
        // The clipboard chip is ALWAYS the first slot (Gboard): copied text
        // surfaces in the strip even while word suggestions exist — it used
        // to appear only when nothing else matched, i.e. never.
        val clipChip = clipboardFallbackSuggestion(before).firstOrNull()
        val mergedStrip = (listOfNotNull(clipChip) + immediate)
            .distinctBy { it.text }
            .take(suggestionViews.size.coerceAtLeast(1))
        renderSuggestions(mergedStrip)

        // Dictionary indexing remains off the IME main thread. Personal
        // completions are prepended so frequently used user terms rank first.
        if (!contextForeign && prefix.isNotEmpty() && before.lastOrNull()?.isWhitespace() != true) {
            KeyboardDictionary.completionsAsync(this, prefix, isArabic) { candidates ->
                if (requestId != suggestionRequestId) return@completionsAsync
                val latest = if (isTranslationPanelVisible) {
                    translationInputField?.text?.toString()
                } else currentInputConnection?.getTextBeforeCursor(100, 0)?.toString()
                if (latest != before) return@completionsAsync
                val merged = (personalCandidates + candidates).distinct()
                renderSuggestions(runCatching {
                    SmartSuggestionEngine.suggest(before, isArabic, merged)
                }.getOrDefault(emptyList()))
            }
        }
    }

    private fun clipboardFallbackSuggestion(before: String): List<KeyboardSuggestion> {
        if (!KeyboardPrefs.isSmartClipboardEnabled(this)) return emptyList()
        val prefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
        val latest = ClipboardHistoryCodec.decode(prefs.getString("text_history_v2", null).orEmpty())
            .firstOrNull { it.isNotBlank() && !before.trimEnd().endsWith(it.take(20)) }
            ?: return emptyList()
        // replaceLength 0: the chip inserts the snippet without deleting text.
        return listOf(KeyboardSuggestion(latest, 0))
    }

    private fun renderSuggestions(suggestions: List<KeyboardSuggestion>) {
        val strip = suggestionStrip ?: return
        if (suggestions == lastRenderedSuggestions) return
        lastRenderedSuggestions = suggestions
        suggestionContainer?.visibility = if (suggestions.isEmpty()) View.GONE else View.VISIBLE
        // Gboard styling: the main candidate (first word suggestion, or the
        // first next-word after a space) is bold and a step larger; the
        // clipboard chip and weaker alternates stay regular weight.
        val mainIndex = suggestions.indexOfFirst { it.replaceLength > 0 }
            .let { if (it >= 0) it else if (suggestions.isNotEmpty()) 0 else -1 }
        suggestionViews.forEachIndexed { index, chip ->
            val suggestion = suggestions.getOrNull(index)
            chip.text = suggestion?.text.orEmpty()
            chip.visibility = if (suggestion == null) View.GONE else View.VISIBLE
            if (index == mainIndex) {
                chip.typeface = android.graphics.Typeface.DEFAULT_BOLD
                chip.textSize = 13f
            } else {
                chip.typeface = android.graphics.Typeface.DEFAULT
                chip.textSize = 12f
            }
            chip.setOnClickListener {
                val selected = suggestions.getOrNull(index) ?: return@setOnClickListener
                val translationEditor = translationInputField?.takeIf { isTranslationPanelVisible }
                if (translationEditor != null) {
                    val end = translationEditor.selectionEnd.coerceAtLeast(0)
                    val start = (end - selected.replaceLength).coerceAtLeast(0)
                    translationEditor.text?.replace(start, end, selected.text)
                    translationEditor.setSelection(start + selected.text.length)
                } else {
                    val connection = currentInputConnection ?: return@setOnClickListener
                    connection.deleteSurroundingText(selected.replaceLength, 0)
                    connection.commitText(selected.text, 1)
                }
            }
        }
    }

    private fun createEmojiPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(5), dp(2), dp(4))
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heading.addView(makeActionButton("‹") {
            isEmojiPanelVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
        heading.addView(TextView(this).apply {
            text = "الإيموجي"
            textSize = 16f
            setTextColor(getColor(R.color.mozera_text_primary))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        heading.addView(makeActionButton("★") {
            selectedEmojiCategory = "المفضلة"
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
        panel.addView(heading)

        val prefs = getSharedPreferences("mozera_emoji", MODE_PRIVATE)
        val recents = prefs.getString("recent", "").orEmpty().split("|").filter { it.isNotBlank() }
        val favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toList().sorted()
        val categories = LinkedHashMap<String, List<String>>().apply {
            put("الأخيرة", recents)
            put("المفضلة", favorites)
            putAll(EmojiCatalog.categories)
        }
        if (selectedEmojiCategory !in categories) selectedEmojiCategory = "الوجوه"

        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
        }
        val categoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val categoryIcons = mapOf(
            "الأخيرة" to "🕘", "المفضلة" to "⭐", "الوجوه" to "😀",
            "الحب" to "❤️", "الإشارات" to "👋", "الحيوانات" to "🐻",
            "الطعام" to "🍔", "الأنشطة" to "⚽", "السفر" to "🚗",
            "الأشياء" to "💡", "الرموز" to "🔣"
        )
        categories.keys.forEach { category ->
            val tab = makeActionButton(categoryIcons[category] ?: "•") {
                selectedEmojiCategory = category
                setInputView(onCreateInputView())
            }.apply {
                textSize = 20f
                background = glassKeyDrawable(selectedEmojiCategory == category, false)
                contentDescription = category
            }
            categoryRow.addView(tab, LinearLayout.LayoutParams(dp(46), dp(40)).apply {
                leftMargin = dp(2)
                rightMargin = dp(2)
            })
        }
        categoryScroll.addView(categoryRow)
        panel.addView(categoryScroll)

        val gridScroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(224))
        }
        val grid = GridLayout(this).apply {
            columnCount = 8
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
            setPadding(dp(2), dp(3), dp(2), dp(3))
        }
        categories[selectedEmojiCategory].orEmpty().forEach { emoji ->
            val item = TextView(this).apply {
                text = emoji
                textSize = 27f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.mozera_text_primary))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    currentInputConnection?.commitText(emoji, 1)
                    val updated = (listOf(emoji) + recents.filterNot { it == emoji }).take(40)
                    prefs.edit().putString("recent", updated.joinToString("|")).apply()
                }
                setOnLongClickListener {
                    val updated = prefs.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
                    if (!updated.add(emoji)) updated.remove(emoji)
                    prefs.edit().putStringSet("favorites", updated).apply()
                    selectedEmojiCategory = "المفضلة"
                    setInputView(onCreateInputView())
                    true
                }
                background = glassKeyDrawable(false, false)
            }
            val cell = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                height = dp(48)
                setMargins(dp(1), dp(1), dp(1), dp(1))
            }
            grid.addView(item, cell)
        }
        gridScroll.addView(grid)
        panel.addView(gridScroll)
        panel.addView(TextView(this).apply {
            text = "اضغط لإدراج الإيموجي • اضغط مطولًا لإضافته أو إزالته من المفضلة"
            textSize = 10f
            setTextColor(getColor(R.color.mozera_text_primary))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(2))
        })
        return panel
    }

    private fun String.takeWhileFromEnd(predicate: (Char) -> Boolean): String {
        var index = length
        while (index > 0 && predicate(this[index - 1])) index--
        return substring(index)
    }

    private fun toolbarIconResource(action: String): Int = when (action) {
        "translate" -> R.drawable.ic_tool_translate
        "clipboard" -> R.drawable.ic_tool_clipboard
        "copy" -> R.drawable.ic_tool_copy
        "cut" -> R.drawable.ic_tool_cut
        "paste" -> R.drawable.ic_tool_paste
        "text_edit" -> R.drawable.ic_tool_edit
        "save_snippet" -> R.drawable.ic_tool_bookmark
        "voice" -> R.drawable.ic_tool_mic
        "settings" -> R.drawable.ic_tool_settings
        "emoji" -> R.drawable.ic_tool_emoji
        "stickers" -> R.drawable.ic_tool_sparkle
        else -> R.drawable.ic_tool_sparkle
    }

    private fun toolbarIcon(action: String): String = when (action) {
        "translate" -> "文"
        "stickers" -> "✦"
        "emoji" -> "☺"
        "clipboard" -> "▣"
        "text_edit" -> "✂"
        "voice" -> "🎤"
        "settings" -> "⚙"
        "save_snippet" -> "▤"
        else -> "•"
    }

    private fun toolbarLabel(action: String): String = when (action) {
        "translate" -> "ترجمة"
        "copy" -> "نسخ"
        "cut" -> "قص"
        "paste" -> "لصق"
        "stickers" -> "ملصقات"
        "emoji" -> "إيموجي"
        "clipboard" -> "الحافظة"
        "text_edit" -> "تعديل النص"
        "voice" -> "إملاء صوتي"
        "settings" -> "الإعدادات"
        "save_snippet" -> "حفظ المحدد"
        else -> action
    }

    private fun createQuickSettingsPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = panelSurface(16, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "الأدوات السريعة"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        titleRow.addView(makeActionButton("تعديل") {
            isQuickSettingsVisible = false
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra("open_toolbar_customizer", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }, LinearLayout.LayoutParams(dp(68), dp(38)))
        titleRow.addView(makeActionButton("×") {
            isQuickSettingsVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(40), dp(38)))
        panel.addView(titleRow)

        // Gboard-style toggle chips: functional one-tap controls with state
        // (user feedback 2026-12-23: quick settings like Gboard).
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }
        fun chip(label: String, onClick: () -> Unit): TextView = makeActionButton(label, onClick).apply {
            textSize = 11f
            maxLines = 1
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = if (HonorGlassBridge.isAvailable()) clearGlassKeyDrawable(true)
                else glassKeyDrawable(true, false)
            contentDescription = label
        }
        val oneHandMode = KeyboardPrefs.getOneHandMode(this)
        chipRow.addView(
            chip("✋ يد واحدة: ${OneHandModePolicy.stateLabel(oneHandMode)}") {
                KeyboardPrefs.setOneHandMode(
                    this,
                    OneHandModePolicy.cycle(oneHandMode)
                )
                setInputView(onCreateInputView())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        val hapticOn = KeyboardPrefs.isHapticEnabled(this)
        val splitOn = KeyboardPrefs.isSplitMode(this)
        chipRow.addView(
            chip(if (splitOn) "تقسيم: تشغيل" else "تقسيم: إيقاف") {
                KeyboardPrefs.setSplitMode(this, !splitOn)
                setInputView(onCreateInputView())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip(if (hapticOn) "اهتزاز: تشغيل" else "اهتزاز: إيقاف") {
                KeyboardPrefs.setHapticEnabled(this, !hapticOn)
                isQuickSettingsVisible = false
                setInputView(onCreateInputView())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip(if (isTranslationPanelVisible) "文 ترجمة: تشغيل" else "文 ترجمة") {
                runToolbarAction("translate")
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip(if (isClipboardPanelVisible) "▣ حافظة: تشغيل" else "▣ حافظة") {
                runToolbarAction("clipboard")
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip("🎤 صوت") {
                isQuickSettingsVisible = false
                setInputView(onCreateInputView())
                launchVoiceInput()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(4) }
        )
        chipRow.addView(
            chip("⚙ إعدادات") {
                runToolbarAction("settings")
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chipRow)
        }
        panel.addView(chipScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val actionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // The toggle chips above already own translate/clipboard/voice/
        // settings — showing them again in the actions row was the
        // "translation appears twice" complaint (2026-12-23).
        val chipOwned = setOf("translate", "clipboard", "voice", "settings")
        val visibleActions = KeyboardPrefs.getToolbarActions(this)
            .filter { it !in chipOwned }
            .take(KeyboardPrefs.getToolbarVisibleCount(this))
        visibleActions.forEach { action ->
            val label = toolbarLabel(action)
            actions.addView(makeActionButton(label) {
                runToolbarAction(action)
            }.apply {
                textSize = 10f
                gravity = Gravity.CENTER
                compoundDrawablePadding = dp(4)
                setCompoundDrawablesWithIntrinsicBounds(0, toolbarIconResource(action), 0, 0)
                setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.mozera_text_primary)))
                contentDescription = label
            }, LinearLayout.LayoutParams(dp(76), dp(58)).apply {
                leftMargin = dp(2)
                rightMargin = dp(2)
            })
        }
        actionScroll.addView(actions)
        panel.addView(actionScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(62)
        ))
        return panel
    }

    private fun translationLanguageCodes(source: Boolean): List<String> {
        val supported = runCatching {
            com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages().sorted()
        }.getOrDefault(
            listOf(
                "ar", "en", "fr", "es", "de", "it", "pt", "tr", "ru", "zh", "ja", "ko",
                "hi", "ur", "fa", "ms", "id", "bn", "sw", "nl", "sv", "pl", "uk", "th",
                "vi", "fil", "cs", "el", "he", "ro", "bg", "da", "fi", "hu", "no"
            )
        )
        return if (source) listOf("auto") + supported else supported
    }

    /**
     * In-keyboard language sheet (user feedback 2026-12-23): the old
     * AlertDialog from the IME service never appeared — the picker must live
     * INSIDE the keyboard like Gboard's "Translate from" list.
     */
    private fun openTranslationLanguageSheet(source: Boolean) {
        translationLangSheetSource = source
        isTranslationLangSheetVisible = true
        isTranslationPanelVisible = true
        setInputView(onCreateInputView())
    }

    private fun translationSheetLabel(code: String): String {
        if (code == "auto") return "كشف اللغة تلقائيًا"
        return runCatching {
            val locale = Locale.forLanguageTag(code)
            val en = locale.getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
            val ar = locale.getDisplayLanguage(Locale("ar"))
            if (ar.isBlank() || ar.equals(en, true)) en else "$ar • $en"
        }.getOrDefault(code)
    }

    private fun createTranslationLanguageSheet(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(9))
            background = panelSurface(16, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = if (translationLangSheetSource) "ترجمة من" else "ترجمة إلى"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(makeActionButton("×") {
            isTranslationLangSheetVisible = false
            setInputView(onCreateInputView())
        }.apply { textSize = 16f }, LinearLayout.LayoutParams(dp(40), dp(40)))
        panel.addView(header)

        val source = translationLangSheetSource
        val current = if (source) translationSourceLanguage else translationTargetLanguage
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        translationLanguageCodes(source).forEach { code ->
            val selected = code == current
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(46)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                isClickable = true
                isFocusable = true
                background = glassKeyDrawable(false, false)
                setOnClickListener {
                    clearLiveComposition()
                    if (source) {
                        translationSourceLanguage = code
                        KeyboardPrefs.setTranslationSource(this@LiquidGlassImeService, code)
                    } else {
                        translationTargetLanguage = code
                        KeyboardPrefs.setTranslationTarget(this@LiquidGlassImeService, code)
                    }
                    isTranslationLangSheetVisible = false
                    setInputView(onCreateInputView())
                }
            }
            row.addView(TextView(this).apply {
                text = if (selected) "✓" else "  "
                textSize = 15f
                setTextColor(getColor(R.color.mozera_accent_soft))
            }, LinearLayout.LayoutParams(dp(28), dp(32)))
            row.addView(TextView(this).apply {
                text = translationSheetLabel(code)
                textSize = 14f
                setTextColor(getColor(R.color.mozera_text_primary))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
            list.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(2) })
        }
        scroll.addView(list)
        panel.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320))
        )
        return panel
    }

    private fun createTranslationPanel(): View {
        // Gboard-style composer: [source pill] ⇄ [target pill] on top, live
        // translate field below (reference screenshots 182030/182037).
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(4), dp(7), dp(5))
            background = panelSurface(14, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)

        val languageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun languageButton(label: String, onClick: () -> Unit): TextView =
            makeActionButton(label, onClick).apply {
                textSize = 10.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        languageRow.addView(languageButton(translationLanguageLabel(translationSourceLanguage)) {
            openTranslationLanguageSheet(source = true)
        }.apply {
            background = glassKeyDrawable(true, false)
            minHeight = dp(34)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        languageRow.addView(languageButton("⇄") {
            clearLiveComposition()
            val oldSource = translationSourceLanguage
            val oldTarget = translationTargetLanguage
            translationSourceLanguage = if (oldTarget == "auto") "en" else oldTarget
            translationTargetLanguage = if (oldSource == "auto") {
                if (oldTarget == "en") "ar" else "en"
            } else oldSource
            KeyboardPrefs.setTranslationTarget(this, translationTargetLanguage)
            KeyboardPrefs.setTranslationSource(this, translationSourceLanguage)
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(34)))
        languageRow.addView(languageButton(translationLanguageLabel(translationTargetLanguage)) {
            openTranslationLanguageSheet(source = false)
        }.apply {
            background = glassKeyDrawable(true, false)
            minHeight = dp(34)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        val status = TextView(this).apply {
            text = "●"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.mozera_text_secondary))
            contentDescription = "حالة الترجمة: جاهزة"
        }
        translationStatusView = status
        languageRow.addView(status, LinearLayout.LayoutParams(dp(20), dp(32)))
        val statusLabel = TextView(this).apply {
            text = ""
            textSize = 9f
            maxLines = 1
            visibility = View.GONE
            setTextColor(getColor(R.color.mozera_accent_soft))
            gravity = Gravity.CENTER_VERTICAL
        }
        translationStatusLabel = statusLabel
        statusLabel.setOnClickListener {
            val text = translationDraft
            if (text.isNotBlank()) {
                translationErrorNotified = false
                statusLabel.text = "إعادة المحاولة"
                statusLabel.setTextColor(getColor(R.color.mozera_accent_soft))
                val source = resolveTranslationSource(text)
                liveTranslationController?.retry(text, source, resolveTranslationTarget(text))
                    ?: requestLiveTranslation(text)
            }
        }
        languageRow.addView(statusLabel, LinearLayout.LayoutParams(dp(62), dp(32)))
        languageRow.addView(languageButton("×") {
            finishLiveTranslation()
            isTranslationPanelVisible = false
            translationStatusView = null
            translationStatusLabel = null
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        panel.addView(languageRow)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val editor = EditText(this).apply {
            setText(translationDraft)
            setTextColor(getColor(R.color.mozera_text_primary))
            setHintTextColor(getColor(R.color.mozera_text_secondary))
            hint = "اكتب… والترجمة تدخل المحادثة مباشرة"
            textSize = 13f
            minLines = 1
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(8), 0, dp(8), 0)
            background = glassKeyDrawable(false, false)
            showSoftInputOnFocus = false
            isFocusable = true
            isFocusableInTouchMode = true
            setOnFocusChangeListener { _, hasFocus -> if (hasFocus) translationInputField = this }
            setSelection(text?.length ?: 0)
        }
        translationInputField = editor
        inputRow.addView(editor, LinearLayout.LayoutParams(0, dp(40), 1f))
        panel.addView(inputRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
        ).apply { topMargin = dp(3) })

        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                translationDraft = s?.toString().orEmpty()
                translationStatusView?.apply {
                    // Live translation (user 2026-12-23: text must flow into
                    // the chat automatically — no translate button).
                    text = if (translationDraft.isBlank()) "●" else "…"
                    setTextColor(
                        if (translationDraft.isBlank()) getColor(R.color.mozera_text_secondary)
                        else getColor(R.color.mozera_accent_soft)
                    )
                    contentDescription = if (translationDraft.isBlank()) "جاهزة" else "جارٍ الترجمة"
                }
                requestLiveTranslation(translationDraft)
                updateSmartSuggestions()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        editor.post {
            if (translationDraft.isNotBlank()) requestLiveTranslation(translationDraft)
        }
        return panel
    }

    private fun requestLiveTranslation(source: String) {
        if (!isTranslationPanelVisible || source.isBlank()) {
            if (source.isBlank()) clearLiveComposition()
            return
        }
        // Never block on the NO_PERSONALIZED_LEARNING flag: search boxes
        // (Honor AI search, browser bars) set it, and Gboard still translates
        // there — that gate made live translation dead in every search field
        // (user feedback: "no translation works at all").
        if (isPasswordField() || !KeyboardPrefs.isTranslationEnabled(this)) return
        val connection = translationInputConnection ?: currentInputConnection ?: return
        translationInputConnection = connection
        val resolvedSource = resolveTranslationSource(source)
        val resolvedTarget = resolveTranslationTarget(source)
        // Gboard pass-through: translating into the same language is identity,
        // not an error — no red dot, no model call, no flicker.
        if (resolvedTarget == resolvedSource || resolvedTarget == "auto") {
            runCatching { connection.setComposingText(source, 1) }
            translationStatusView?.apply {
                text = "●"
                setTextColor(getColor(R.color.mozera_status_success))
                contentDescription = "الترجمة تعمل"
            }
            translationStatusLabel?.apply {
                text = ""
                visibility = View.GONE
            }
            return
        }
        // Gboard-style: the chat field only ever shows the TRANSLATED text —
        // never flash the source in and out while the engine is thinking
        // (that was the stutter: source → translation → source on every key).
        val controller = liveTranslationController ?: LiveTranslationController(
            this,
            onResult = { translated ->
                if (isTranslationPanelVisible && currentInputConnection === connection &&
                    translationInputConnection === connection
                ) {
                    translationStatusView?.apply {
                        text = "●"
                        setTextColor(getColor(R.color.mozera_status_success))
                        contentDescription = "الترجمة تعمل"
                    }
                    translationStatusLabel?.apply {
                        text = ""
                        visibility = View.GONE
                    }
                    translationErrorNotified = false
                    runCatching { connection.setComposingText(translated, 1) }
                }
            },
            onError = { message ->
                if (isTranslationPanelVisible) {
                    translationStatusView?.apply {
                        text = "●"
                        setTextColor(getColor(R.color.mozera_accent))
                        contentDescription = "تعذر تنفيذ الترجمة"
                    }
                    translationStatusLabel?.apply {
                        text = "إعادة المحاولة"
                        visibility = View.VISIBLE
                        isClickable = true
                        setTextColor(getColor(R.color.mozera_accent_soft))
                    }
                    if (!translationErrorNotified) {
                        translationErrorNotified = true
                        showToolbarMessage("تعذرت الترجمة. افحص الإنترنت أو أعد تنزيل حزمة اللغة.")
                    }
                }
            },
            onStatus = { state ->
                if (isTranslationPanelVisible) {
                    translationStatusView?.apply {
                        text = "●"
                        setTextColor(getColor(R.color.mozera_accent_soft))
                        contentDescription = if (state == "downloading") {
                            "جارٍ تجهيز حزمة اللغة"
                        } else "جارٍ تنفيذ الترجمة"
                    }
                    translationStatusLabel?.apply {
                        text = if (state == "downloading") "تجهيز اللغة" else ""
                        visibility = if (state == "downloading") View.VISIBLE else View.GONE
                        isClickable = false
                        setTextColor(getColor(R.color.mozera_accent_soft))
                    }
                }
            }
        ).also { liveTranslationController = it }
        controller.request(source, resolvedSource, resolvedTarget)
    }

    /**
     * The stored target defaults to "auto", which ML Kit cannot translate to.
     * Until the user picks a language, auto means "the other side": Arabic
     * input translates to English and everything else to Arabic — the same
     * out-of-the-box behaviour as Gboard.
     */
    private fun resolveTranslationTarget(source: String): String {
        val pref = translationTargetLanguage
        if (pref != "auto") return pref
        return if (resolveTranslationSource(source) == "ar") "en" else "ar"
    }

    private fun resolveTranslationSource(source: String): String {
        if (translationSourceLanguage != "auto") return translationSourceLanguage
        val supported = com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages()
        return when {
            source.any { it in '\u0600'..'\u06FF' } -> {
                currentLanguage.localeTag.substringBefore('-')
                    .takeIf { it in setOf("ar", "fa", "ur") && it in supported } ?: "ar"
            }
            source.any { it in '\u0400'..'\u04FF' } -> {
                currentLanguage.localeTag.substringBefore('-')
                    .takeIf { it in setOf("ru", "uk") && it in supported } ?: "ru"
            }
            source.any { it in '\u0900'..'\u097F' } -> "hi"
            else -> currentLanguage.localeTag.substringBefore('-')
                .takeIf { it in supported } ?: "en"
        }
    }

    private fun clearLiveComposition() {
        liveTranslationController?.cancelPending()
        runCatching { translationInputConnection?.setComposingText("", 1) }
    }

    private fun finishLiveTranslation() {
        liveTranslationController?.cancelPending()
        runCatching { translationInputConnection?.finishComposingText() }
    }

    private fun runToolbarAction(action: String) {
        when (action) {
            "copy" -> performClipboardEdit("copy")
            "cut" -> performClipboardEdit("cut")
            "paste" -> performClipboardEdit("paste")
            "translate" -> {
                if (isSensitiveEditor()) {
                    showToolbarMessage("الترجمة متوقفة داخل الحقول الحساسة لحماية النص.")
                    return
                }
                if (!KeyboardPrefs.isTranslationEnabled(this)) {
                    showToolbarMessage("الترجمة متوقفة. فعّلها من إعدادات MOZERA.")
                    return
                }
                val connection = currentInputConnection ?: return
                val selected = connection.getSelectedText(0)?.toString().orEmpty()
                translationInputConnection = connection
                translationDraft = selected
                // Restore BOTH languages every open — the sheet's source pick
                // used to vanish on close (user feedback: "I pick the language
                // and it's gone when I come back").
                translationSourceLanguage = KeyboardPrefs.getTranslationSource(this)
                val savedTarget = KeyboardPrefs.getTranslationTarget(this)
                translationTargetLanguage = if (savedTarget == "auto") {
                    if (currentLanguage.isArabic) "en" else "ar"
                } else savedTarget
                translationErrorNotified = false
                isQuickSettingsVisible = false
                isClipboardPanelVisible = false
                isTranslationPanelVisible = true
                setInputView(onCreateInputView())
            }
            "stickers" -> {
                isStickerPanelVisible = true
                isEmojiPanelVisible = false
                setInputView(onCreateInputView())
            }
            "emoji" -> {
                isEmojiPanelVisible = true
                isStickerPanelVisible = false
                setInputView(onCreateInputView())
            }
            "clipboard" -> {
                isQuickSettingsVisible = false
                isClipboardPanelVisible = true
                setInputView(onCreateInputView())
            }
            "text_edit" -> showTextEditDialog()
            "voice" -> launchVoiceInput()
            "settings" -> {
                isQuickSettingsVisible = false
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            "save_snippet" -> saveSelectedSnippet()
        }
    }

    private fun performClipboardEdit(action: String) {
        if (isSensitiveEditor()) {
            showToolbarMessage("أدوات الحافظة متوقفة داخل الحقول الحساسة.")
            return
        }
        val editor = if (isTranslationPanelVisible) translationInputField else null
        if (editor != null && editor.hasFocus()) {
            val start = editor.selectionStart.coerceAtLeast(0)
            val end = editor.selectionEnd.coerceAtLeast(0)
            when (action) {
                "copy", "cut" -> {
                    if (start == end) {
                        showToolbarMessage("حدد نصًا أولاً.")
                        return
                    }
                    val selected = editor.text.substring(minOf(start, end), maxOf(start, end))
                    clipboardManager.setPrimaryClip(ClipData.newPlainText("MOZERA", selected))
                    if (action == "cut") editor.text?.delete(minOf(start, end), maxOf(start, end))
                    showToolbarMessage(if (action == "cut") "تم القص" else "تم النسخ")
                }
                "paste" -> {
                    val clip = clipboardManager.primaryClip?.getItemAt(0)
                        ?.coerceToText(this)?.toString().orEmpty()
                    if (clip.isBlank()) showToolbarMessage("الحافظة فارغة.")
                    else editor.text?.replace(minOf(start, end), maxOf(start, end), clip)
                }
            }
            translationDraft = editor.text?.toString().orEmpty()
            return
        }
        val connection = currentInputConnection ?: return
        when (action) {
            "copy", "cut" -> {
                val selected = connection.getSelectedText(0)?.toString().orEmpty()
                if (selected.isBlank()) {
                    showToolbarMessage("حدد نصًا أولاً.")
                    return
                }
                clipboardManager.setPrimaryClip(ClipData.newPlainText("MOZERA", selected))
                if (action == "cut") connection.commitText("", 1)
                showToolbarMessage(if (action == "cut") "تم القص" else "تم النسخ")
            }
            "paste" -> {
                val clip = clipboardManager.primaryClip?.getItemAt(0)
                    ?.coerceToText(this)?.toString().orEmpty()
                if (clip.isBlank()) showToolbarMessage("الحافظة فارغة.")
                else connection.commitText(clip, 1)
            }
        }
    }

    private var activeTranslator: Translator? = null

    private fun translationLanguageLabel(code: String): String {
        if (code == "auto") return "تلقائي"
        val locale = Locale.forLanguageTag(code)
        val name = locale.getDisplayLanguage(Locale("ar")).ifBlank { code }
        return "$name (${code})"
    }

    private fun showTranslationLanguagePicker(source: Boolean) {
        runCatching {
            val supported = com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages().sorted()
            val codes = if (source) listOf("auto") + supported else supported
            val labels = codes.map { translationLanguageLabel(it) }.toTypedArray()
            val current = if (source) translationSourceLanguage else translationTargetLanguage
            val selected = codes.indexOf(current).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(if (source) "لغة النص الأصلي" else "لغة الترجمة")
                .setSingleChoiceItems(labels, selected) { dialog, which ->
                    if (which in codes.indices) {
                        clearLiveComposition()
                        if (source) translationSourceLanguage = codes[which]
                        else {
                            translationTargetLanguage = codes[which]
                            KeyboardPrefs.setTranslationTarget(this, translationTargetLanguage)
                        }
                        dialog.dismiss()
                        handler.post {
                            if (isInputViewShown) setInputView(onCreateInputView())
                        }
                    } else {
                        dialog.dismiss()
                    }
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }.onFailure {
            showToolbarMessage("تعذر فتح قائمة اللغات. حاول مرة أخرى.")
        }
    }

    private fun isWordBoundary(value: String): Boolean =
        value.length == 1 && (value[0].isWhitespace() || value[0] in ".,!?؟،;:")

    private fun isAutocorrectExcludedEditor(): Boolean {
        if (isSensitiveEditor()) return true
        val inputType = currentInputEditorInfo?.inputType ?: return true
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return inputClass == InputType.TYPE_CLASS_NUMBER ||
            inputClass == InputType.TYPE_CLASS_PHONE ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI
    }

    private fun correctedWord(word: String): String {
        if (word.any { it.isDigit() || it in "@._%+'-/" }) return word
        val isArabic = currentLanguage.isArabic
        val normalized = if (isArabic && KeyboardPrefs.isArabicHamzaNormalizationEnabled(this)) {
            ArabicHamzaNormalizer.normalizeWord(word)
        } else word
        if (normalized != word) return normalized
        if (!KeyboardPrefs.isAutocorrectEnabled(this)) return word
        val learnedWords = PersonalLexiconStore.entries(this)
            .filter { it.kind == PersonalEntryKind.WORD }
            .map { it.value }
        return KeyboardDictionary.correctCached(word, isArabic, learnedWords) ?: word
    }

    private fun correctEditableWordBeforeBoundary(field: EditText) {
        if (isAutocorrectExcludedEditor()) return
        val start = field.selectionStart.coerceAtLeast(0)
        val end = field.selectionEnd.coerceAtLeast(0)
        if (start != end) return
        val before = field.text?.substring(0, start).orEmpty()
        val match = Regex("[\\p{L}\\p{M}\\p{N}._%+'@-]+$").find(before) ?: return
        val corrected = correctedWord(match.value)
        if (corrected == match.value) return
        field.text?.replace(match.range.first, start, corrected)
        field.setSelection(match.range.first + corrected.length)
    }

    private fun commitKeyboardText(value: String) {
        if (isTranslationPanelVisible) {
            val field = translationInputField
            if (field != null) {
                if (isWordBoundary(value)) correctEditableWordBeforeBoundary(field)
                val start = field.selectionStart.coerceAtLeast(0)
                val end = field.selectionEnd.coerceAtLeast(0)
                val editable = field.text
                editable.replace(minOf(start, end), maxOf(start, end), value)
                field.setSelection(minOf(start, end) + value.length)
                translationDraft = editable.toString()
                return
            }
        }
        val connection = currentInputConnection ?: return
        if (isWordBoundary(value) && !isAutocorrectExcludedEditor()) {
            val before = connection.getTextBeforeCursor(100, 0)?.toString().orEmpty()
            val match = Regex("[\\p{L}\\p{M}\\p{N}._%+'@-]+$").find(before)
            if (match != null) {
                val corrected = correctedWord(match.value)
                if (corrected != match.value) {
                    connection.deleteSurroundingText(match.value.length, 0)
                    connection.commitText(corrected + value, 1)
                    return
                }
            }
        }
        connection.commitText(value, 1)
    }

    private fun deleteKeyboardText() {
        if (isTranslationPanelVisible) {
            val field = translationInputField
            if (field != null) {
                val start = field.selectionStart.coerceAtLeast(0)
                val end = field.selectionEnd.coerceAtLeast(0)
                val editable = field.text
                if (start != end) {
                    editable.delete(minOf(start, end), maxOf(start, end))
                    field.setSelection(minOf(start, end))
                } else if (start > 0) {
                    editable.delete(start - 1, start)
                    field.setSelection(start - 1)
                }
                translationDraft = editable.toString()
                return
            }
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun saveSelectedSnippet() {
        if (isSensitiveEditor()) {
            showToolbarMessage("الحفظ متوقف داخل الحقول الحساسة لحماية النص.")
            return
        }
        val connection = currentInputConnection
        val selectedText = connection?.getSelectedText(0)?.toString().orEmpty().trim()
        val selected = if (selectedText.isNotBlank()) selectedText else {
            val before = connection?.getTextBeforeCursor(500, 0)?.toString().orEmpty().trim()
            val lastBoundary = Regex("""[\n.!؟?]""").findAll(before).lastOrNull()?.range?.last
            if (lastBoundary == null) before else before.substring(lastBoundary + 1).trim().ifBlank { before }
        }
        if (selected.isBlank()) {
            showToolbarMessage("اكتب نصًا أو حدّد جزءًا منه أولًا")
            return
        }
        val prefs = getSharedPreferences("mozera_saved_snippets", MODE_PRIVATE)
        val items = (prefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
        items.add(selected)
        prefs.edit().putStringSet("items", items).apply()
        ensureSnippetFolder(selected)
        showToolbarMessage("تم حفظ النص في الحافظة الذكية")
    }

    private fun captureClipboardTextHistory(showFeedback: Boolean = true, forceImageImport: Boolean = false) {
        if (!KeyboardPrefs.isSmartClipboardEnabled(this) || !isInputViewShown || isSensitiveEditor()) return
        val clip = runCatching { clipboardManager.primaryClip }.getOrNull() ?: return
        val firstItem = runCatching { clip.getItemAt(0) }.getOrNull()
        val hasImageMime = (0 until (clip.description?.mimeTypeCount ?: 0)).any { index ->
            clip.description?.getMimeType(index)?.startsWith("image/") == true
        }
        val imageUri = firstItem?.uri
        if (hasImageMime && imageUri != null) {
            // Copying an image can read megabytes — off the main thread.
            imageExecutor.execute {
                val saved = runCatching {
                    saveClipboardImage(imageUri, showFeedback, forceImageImport)
                }.getOrDefault(false)
                if (saved) {
                    needsInputViewRefresh = true
                    handler.post {
                        if (isClipboardPanelVisible && isInputViewShown) {
                            needsInputViewRefresh = false
                            setInputView(onCreateInputView())
                        }
                    }
                }
            }
            return
        }

        val captured = (0 until clip.itemCount.coerceAtMost(8)).mapNotNull { index ->
            runCatching { clip.getItemAt(index).coerceToText(this)?.toString()?.trim() }.getOrNull()
                ?.takeIf { it.isNotBlank() && it.length <= 4000 }
        }
        if (captured.isEmpty()) return
        val prefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
        val encodedHistory = prefs.getString("text_history_v2", null)
        val previous = if (encodedHistory != null) {
            ClipboardHistoryCodec.decode(encodedHistory)
        } else {
            // One-time best-effort migration from the old delimiter-based history.
            prefs.getString("text_history", "").orEmpty().split('|').filter { it.isNotBlank() }
        }
        val updated = ClipboardHistoryCodec.mergeLatest(captured, previous, limit = 30)
        prefs.edit().putString("text_history_v2", ClipboardHistoryCodec.encode(updated)).apply()
        if (isClipboardPanelVisible) {
            needsInputViewRefresh = true
            handler.post {
                if (isClipboardPanelVisible && isInputViewShown) {
                    needsInputViewRefresh = false
                    setInputView(onCreateInputView())
                }
            }
        }
    }

    private fun createClipboardPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            // One continuous sheet with the keyboard: on Honor the panel is
            // clear so the SAME window glass reads through — nothing stacked.
            background = panelSurface(16, false)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        fun sectionLabel(label: String) = TextView(this).apply {
            text = label
            setTextColor(getColor(R.color.mozera_accent_soft))
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(3), dp(7), dp(3), dp(3))
        }
        fun mini(glyph: String, desc: String = glyph, onClick: () -> Unit): TextView =
            makeActionButton(glyph) { onClick() }.apply {
                contentDescription = desc
                textSize = 11f
                maxLines = 1
                setPadding(dp(7), dp(4), dp(7), dp(4))
            }

        val snippetPrefs = getSharedPreferences("mozera_saved_snippets", MODE_PRIVATE)
        val smartOn = KeyboardPrefs.isSmartClipboardEnabled(this)
        val query = clipboardSearchQuery?.trim().orEmpty()
        fun matches(text: String): Boolean =
            query.isEmpty() || text.contains(query, ignoreCase = true)

        // ---------- header: title + the four top-right icon shapes ----------
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "الحافظة"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(mini("⌕", "البحث في الحافظة", onClick =  {
            clipboardSearchQuery = if (clipboardSearchQuery == null) "" else null
            clipboardPendingMove = null
            setInputView(onCreateInputView())
        }), LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(3) })
        header.addView(mini(if (clipboardSortNewest) "⇅" else "⇵", "ترتيب العناصر", onClick =  {
            clipboardSortNewest = !clipboardSortNewest
            setInputView(onCreateInputView())
        }), LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(3) })
        header.addView(mini("▤", "المجلدات", onClick =  {
            clipboardManageFolders = !clipboardManageFolders
            clipboardAddingFolder = false
            setInputView(onCreateInputView())
        }), LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(3) })
        header.addView(mini(if (clipboardClearArmed) "تأكيد؟" else "🗑", "مسح النسخ الحديثة", onClick =  {
            if (!clipboardClearArmed) {
                clipboardClearArmed = true
                setInputView(onCreateInputView())
            } else {
                val historyPrefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
                historyPrefs.edit().putString("text_history_v2", "").apply()
                clipboardClearArmed = false
                showToolbarMessage("تم مسح النسخ الحديثة. المحفوظة كما هي.")
                setInputView(onCreateInputView())
            }
        }), LinearLayout.LayoutParams(if (clipboardClearArmed) dp(64) else dp(34), dp(34)))
        panel.addView(header)

        // ---------- inline search (no dialogs — AlertDialog never opens in IME) ----------
        if (clipboardSearchQuery != null) {
            val field = EditText(this).apply {
                hint = "ابحث في النصوص والصور…"
                setSingleLine(true)
                setText(clipboardSearchQuery)
                setTextColor(getColor(R.color.mozera_text_primary))
                setHintTextColor(getColor(R.color.mozera_text_secondary))
                textSize = 13f
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = glassKeyDrawable(false, false)
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                        clipboardSearchQuery = s?.toString().orEmpty()
                    }
                    override fun afterTextChanged(s: android.text.Editable?) {
                        clipboardSearchRebuild?.let { handler.removeCallbacks(it) }
                        val rebuild = Runnable {
                            if (isClipboardPanelVisible) setInputView(onCreateInputView())
                        }
                        clipboardSearchRebuild = rebuild
                        handler.postDelayed(rebuild, 350)
                    }
                })
            }
            clipboardSearchField = field
            panel.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        }

        // ---------- folders strip: standalone at the very top ----------
        val folders = ClipboardFolderPolicy.sanitizeFolders(
            snippetPrefs.getStringSet("folders", emptySet()) ?: emptySet()
        ).toList()
        val assignments = getSnippetFolderAssignments()
        val activeFolder = snippetPrefs.getString("active_folder", "*") ?: "*"
        val folderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        (listOf("*") + folders).forEach { folder ->
            val label = if (folder == "*") "الكل" else folder
            folderRow.addView(mini((if (activeFolder == folder) "✓ " else "") + label, onClick =  {
                snippetPrefs.edit().putString("active_folder", folder).apply()
                clipboardPendingMove = null
                clipboardEditingSnippet = null
                setInputView(onCreateInputView())
            }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                leftMargin = dp(2)
                rightMargin = dp(2)
            })
        }
        folderRow.addView(mini("＋ حفظ المحدد", onClick =  { saveSelectedSnippet() }),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                leftMargin = dp(4)
                rightMargin = dp(2)
            })
        panel.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(folderRow)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))

        // ---------- folder manage / add row (inline, replaces dead dialogs) ----------
        if (clipboardManageFolders || clipboardAddingFolder) {
            val addRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val nameField = EditText(this).apply {
                hint = "اسم مجلد جديد"
                setSingleLine(true)
                setTextColor(getColor(R.color.mozera_text_primary))
                setHintTextColor(getColor(R.color.mozera_text_secondary))
                textSize = 13f
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = glassKeyDrawable(false, false)
            }
            addRow.addView(nameField, LinearLayout.LayoutParams(0, dp(34), 1f))
            addRow.addView(mini("إضافة", onClick =  {
                val name = ClipboardFolderPolicy.normalizeFolder(nameField.text?.toString().orEmpty())
                if (name.isBlank()) {
                    showToolbarMessage("اكتب اسمًا صالحًا للمجلد.")
                } else {
                    val updated = ClipboardFolderPolicy.sanitizeFolders(
                        (snippetPrefs.getStringSet("folders", emptySet()) ?: emptySet()) + name
                    )
                    snippetPrefs.edit().putStringSet("folders", updated).apply()
                    clipboardAddingFolder = false
                    showToolbarMessage("تمت إضافة مجلد «$name».")
                    setInputView(onCreateInputView())
                }
            }), LinearLayout.LayoutParams(dp(64), dp(34)).apply { leftMargin = dp(4) })
            panel.addView(addRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
            if (clipboardManageFolders) {
                val manageRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                folders.filter { it != ClipboardFolderPolicy.DEFAULT_FOLDER }.forEach { folder ->
                    manageRow.addView(mini("✕ $folder", onClick =  {
                        val remaining = folders.toMutableSet().apply { remove(folder) }
                        val moved = getSnippetFolderAssignments().mapValues { (_, value) ->
                            if (value == folder) ClipboardFolderPolicy.DEFAULT_FOLDER else value
                        }
                        snippetPrefs.edit()
                            .putStringSet("folders", ClipboardFolderPolicy.sanitizeFolders(remaining))
                            .putStringSet("folder_assignments", ClipboardFolderPolicy.encodeAssignments(moved))
                            .apply()
                        if (activeFolder == folder) {
                            snippetPrefs.edit().putString("active_folder", "*").apply()
                        }
                        showToolbarMessage("حُذف مجلد «$folder» ونُقلت نصوصه إلى عام.")
                        setInputView(onCreateInputView())
                    }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                        leftMargin = dp(2)
                        rightMargin = dp(2)
                    })
                }
                panel.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(manageRow)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
            } else {
                panel.addView(mini("＋ مجلد جديد", onClick =  {
                    clipboardAddingFolder = true
                    setInputView(onCreateInputView())
                }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)))
            }
        } else if (clipboardAddingFolder.not() && !clipboardManageFolders) {
            // quick affordance when manage is off: long strip already has ＋
        }

        if (!smartOn) {
            panel.addView(sectionLabel("الحفظ الذكي مطفأ — فعّله من الإعدادات ليعمل كل شيء هنا"))
        }

        val historyPrefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)

        // ---------- الأحدث: only the fresh stuff, card style ----------
        panel.addView(sectionLabel(if (query.isEmpty()) "الأحدث" else "نتائج البحث"))
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val currentClip = if (clipboard.hasPrimaryClip()) {
            clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } else ""
        var newestRendered = false
        if (currentClip.isNotBlank() && matches(currentClip)) {
            newestRendered = true
            val body = TextView(this).apply {
                text = currentClip.take(160)
                setTextColor(getColor(R.color.mozera_text_primary))
                textSize = 12.5f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(9), dp(7), dp(9), dp(7))
                background = glassKeyDrawable(false, false)
                setOnClickListener { currentInputConnection?.commitText(currentClip, 1) }
            }
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(3), 0, dp(6))
            }
            actions.addView(mini("📌 حفظ", onClick =  {
                val items = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
                items.add(currentClip.take(4000))
                snippetPrefs.edit().putStringSet("items", items).apply()
                ensureSnippetFolder(currentClip.take(4000))
                showToolbarMessage("تم حفظ النص في المحفوظة.")
                setInputView(onCreateInputView())
            }))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(body)
                addView(actions)
            }
            panel.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val historyAll = ClipboardHistoryCodec.decode(
            historyPrefs.getString("text_history_v2", "").orEmpty()
        )
        val history = historyAll.filter { matches(it) }
            .let { if (clipboardSortNewest) it else it.reversed() }
            .take(if (query.isEmpty()) 6 else 20)
        history.forEach { entry ->
            newestRendered = true
            val body = TextView(this).apply {
                text = entry.take(160)
                setTextColor(getColor(R.color.mozera_text_primary))
                textSize = 12.5f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(9), dp(7), dp(9), dp(7))
                background = glassKeyDrawable(false, false)
                setOnClickListener { currentInputConnection?.commitText(entry, 1) }
            }
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(3), 0, dp(6))
            }
            actions.addView(mini("📌 حفظ", onClick =  {
                val items = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
                items.add(entry)
                snippetPrefs.edit().putStringSet("items", items).apply()
                ensureSnippetFolder(entry)
                showToolbarMessage("تم حفظ النص في المحفوظة.")
                setInputView(onCreateInputView())
            }))
            actions.addView(mini("🗑", onClick =  {
                val kept = historyAll.filterNot { it == entry }
                historyPrefs.edit()
                    .putString("text_history_v2", ClipboardHistoryCodec.encode(kept))
                    .apply()
                setInputView(onCreateInputView())
            }))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(body)
                addView(actions)
            }
            panel.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (!newestRendered && query.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "ستظهر هنا النصوص التي تنسخها."
                setTextColor(getColor(R.color.mozera_text_secondary))
                textSize = 11f
                setPadding(dp(4), dp(2), dp(4), dp(6))
            })
        }

        // ---------- الصور: every tile carries pin / insert / delete ----------
        if (smartOn) {
            val imageNames = (historyPrefs.getStringSet("images", emptySet()) ?: emptySet())
                .filter { java.io.File(java.io.File(filesDir, "clipboard-images"), it).length() > 1024 }
                .let { names ->
                    val pinned = historyPrefs.getStringSet("pinned_images", emptySet()) ?: emptySet()
                    names.sortedWith(compareByDescending<String> { it in pinned }.thenByDescending { it })
                }
                .take(6)
            if (imageNames.isNotEmpty()) {
                panel.addView(sectionLabel("الصور"))
                val grid = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }
                val imageDir = java.io.File(filesDir, "clipboard-images")
                imageNames.forEach { name ->
                    val file = java.io.File(imageDir, name)
                    if (!file.exists()) return@forEach
                    val thumb = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(9).toFloat()
                            setColor(Color.argb(0x30, 0x10, 0x12, 0x18))
                            setStroke(dp(1), Color.argb(0x55, 0xFF, 0xFF, 0xFF))
                        }
                        setImageResource(android.R.drawable.ic_menu_gallery)
                        imageTintList = android.content.res.ColorStateList.valueOf(
                            getColor(R.color.mozera_accent_soft)
                        )
                        contentDescription = "صورة من الحافظة"
                        setOnClickListener { insertClipboardImage(file) }
                    }
                    imageExecutor.execute {
                        val bm = decodeSampledBitmap(file.absolutePath, dp(56), dp(56))
                        thumb.post {
                            if (bm != null) {
                                thumb.imageTintList = null
                                thumb.setPadding(0, 0, 0, 0)
                                thumb.scaleType = ImageView.ScaleType.CENTER_CROP
                                thumb.setImageBitmap(bm)
                            }
                        }
                    }
                    val pinned = historyPrefs.getStringSet("pinned_images", emptySet()) ?: emptySet()
                    val tileActions = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    tileActions.addView(mini(if (name in pinned) "★" else "☆", onClick =  {
                        val updated = (historyPrefs.getStringSet("pinned_images", emptySet()) ?: emptySet()).toMutableSet()
                        if (!updated.add(name)) updated.remove(name)
                        historyPrefs.edit().putStringSet("pinned_images", updated).apply()
                        setInputView(onCreateInputView())
                    }), LinearLayout.LayoutParams(0, dp(28), 1f))
                    tileActions.addView(mini("⧉", onClick =  {
                        insertClipboardImage(file)
                    }), LinearLayout.LayoutParams(0, dp(28), 1f))
                    tileActions.addView(mini("🗑", onClick =  {
                        val remaining = (historyPrefs.getStringSet("images", emptySet()) ?: emptySet())
                            .toMutableSet().apply { remove(name) }
                        val remainingPinned = (historyPrefs.getStringSet("pinned_images", emptySet()) ?: emptySet())
                            .toMutableSet().apply { remove(name) }
                        historyPrefs.edit().putStringSet("images", remaining)
                            .putStringSet("pinned_images", remainingPinned).apply()
                        file.delete()
                        setInputView(onCreateInputView())
                    }), LinearLayout.LayoutParams(0, dp(28), 1f))
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(2), dp(2), dp(2), dp(2))
                        background = glassKeyDrawable(false, false)
                        addView(thumb, LinearLayout.LayoutParams(dp(58), dp(58)))
                        addView(tileActions, LinearLayout.LayoutParams(dp(64), dp(30)))
                    }
                    grid.addView(tile, LinearLayout.LayoutParams(dp(68), dp(94)).apply {
                        leftMargin = dp(3)
                        rightMargin = dp(3)
                    })
                }
                panel.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    addView(grid)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100)))
            }
            val importRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            importRow.addView(mini("＋ استيراد من الحافظة", onClick =  {
                val clipUri = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .primaryClip?.getItemAt(0)?.uri
                if (clipUri == null) showToolbarMessage("انسخ صورة أولاً، أو اختر صورة من الجهاز.")
                else {
                    imageExecutor.execute {
                        val saved = runCatching {
                            saveClipboardImage(clipUri, forceImport = true)
                        }.getOrDefault(false)
                        if (saved) handler.post {
                            if (isClipboardPanelVisible) setInputView(onCreateInputView())
                        }
                    }
                }
            }), LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(3) })
            importRow.addView(mini("＋ من الجهاز", onClick =  {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra("pick_clipboard_image", true)
                })
            }), LinearLayout.LayoutParams(0, dp(34), 1f))
            panel.addView(importRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        }

        // ---------- المحفوظة: pin / edit / delete (+ move inside folders) ----------
        val pinnedSnippets = snippetPrefs.getStringSet("pinned", emptySet()) ?: emptySet()
        val allSaved = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toList()
        val saved = ClipboardFolderPolicy.filterByFolder(
            allSaved, assignments, activeFolder.takeUnless { it == "*" }
        ).filter { matches(it) }
            .sortedWith(
                compareByDescending<String> { it in pinnedSnippets }.let { base ->
                    if (clipboardSortNewest) base.thenByDescending { it } else base.thenBy { it }
                }
            )
        if (smartOn || allSaved.isNotEmpty()) {
            panel.addView(sectionLabel(
                if (activeFolder != "*") "المحفوظة في «$activeFolder»" else "المحفوظة"
            ))
        }
        if (saved.isEmpty() && allSaved.isNotEmpty() && activeFolder != "*") {
            panel.addView(TextView(this).apply {
                text = "لا عناصر في هذا المجلد بعد — استخدم ⇄ لنقل العناصر إليه."
                setTextColor(getColor(R.color.mozera_text_secondary))
                textSize = 11f
                setPadding(dp(4), dp(2), dp(4), dp(6))
            })
        }
        saved.forEach { item ->
            if (clipboardEditingSnippet == item) {
                val editor = EditText(this).apply {
                    setText(item)
                    setTextColor(getColor(R.color.mozera_text_primary))
                    textSize = 12.5f
                    maxLines = 4
                    setPadding(dp(9), dp(6), dp(9), dp(6))
                    background = glassKeyDrawable(false, false)
                }
                val editActions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(0, dp(3), 0, dp(6))
                }
                editActions.addView(mini("حفظ", onClick =  {
                    val newText = editor.text?.toString()?.trim().orEmpty()
                    if (newText.isBlank()) {
                        showToolbarMessage("النص فارغ.")
                        return@mini
                    }
                    val items = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
                    val wasPinned = item in pinnedSnippets
                    val folderOf = ClipboardFolderPolicy.folderFor(assignments, item)
                    items.remove(item)
                    items.add(newText)
                    val nextAssignments = ClipboardFolderPolicy.assign(
                        getSnippetFolderAssignments().minus(item), newText, folderOf
                    )
                    val nextPinned = pinnedSnippets.toMutableSet().apply {
                        remove(item)
                        if (wasPinned) add(newText)
                    }
                    snippetPrefs.edit()
                        .putStringSet("items", items)
                        .putStringSet("folder_assignments", ClipboardFolderPolicy.encodeAssignments(nextAssignments))
                        .putStringSet("pinned", nextPinned)
                        .apply()
                    clipboardEditingSnippet = null
                    showToolbarMessage("تم تعديل النص.")
                    setInputView(onCreateInputView())
                }))
                editActions.addView(mini("إلغاء", onClick =  {
                    clipboardEditingSnippet = null
                    setInputView(onCreateInputView())
                }))
                val editCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(editor)
                    addView(editActions)
                }
                panel.addView(editCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                return@forEach
            }

            val body = TextView(this).apply {
                text = item.take(160)
                setTextColor(getColor(R.color.mozera_text_primary))
                textSize = 12.5f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(9), dp(7), dp(9), dp(7))
                background = glassKeyDrawable(false, false)
                setOnClickListener { currentInputConnection?.commitText(item, 1) }
            }
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(3), 0, dp(6))
            }
            actions.addView(mini(if (item in pinnedSnippets) "★" else "☆", onClick =  {
                val updated = pinnedSnippets.toMutableSet()
                if (!updated.add(item)) updated.remove(item)
                snippetPrefs.edit().putStringSet("pinned", updated).apply()
                setInputView(onCreateInputView())
            }))
            actions.addView(mini("✎", onClick =  {
                clipboardEditingSnippet = item
                setInputView(onCreateInputView())
            }))
            if (activeFolder != "*" || clipboardPendingMove != null) {
                actions.addView(mini("⇄", onClick =  {
                    clipboardPendingMove = if (clipboardPendingMove == item) null else item
                    setInputView(onCreateInputView())
                }))
            }
            actions.addView(mini("🗑", onClick =  {
                val items = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
                items.remove(item)
                snippetPrefs.edit()
                    .putStringSet("items", items)
                    .putStringSet("pinned", pinnedSnippets.toMutableSet().apply { remove(item) })
                    .putStringSet(
                        "folder_assignments",
                        ClipboardFolderPolicy.encodeAssignments(getSnippetFolderAssignments().minus(item))
                    )
                    .apply()
                setInputView(onCreateInputView())
            }))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(body)
                addView(actions)
            }
            panel.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            // Inline move: pick the destination folder right under the card.
            if (clipboardPendingMove == item) {
                val moveRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), 0, dp(4), dp(6))
                }
                moveRow.addView(TextView(this).apply {
                    text = "نقل إلى:"
                    setTextColor(getColor(R.color.mozera_accent_soft))
                    textSize = 11f
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)))
                folders.forEach { folder ->
                    moveRow.addView(mini(folder, onClick =  {
                        snippetPrefs.edit().putStringSet(
                            "folder_assignments",
                            ClipboardFolderPolicy.encodeAssignments(
                                ClipboardFolderPolicy.assign(getSnippetFolderAssignments(), item, folder)
                            )
                        ).apply()
                        clipboardPendingMove = null
                        showToolbarMessage("تم النقل إلى «$folder».")
                        setInputView(onCreateInputView())
                    }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)).apply {
                        leftMargin = dp(2)
                        rightMargin = dp(2)
                    })
                }
                panel.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(moveRow)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
            }
        }
        if (saved.isEmpty() && activeFolder == "*" && allSaved.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "اضغط 📌 على أي نص لحفظه هنا."
                setTextColor(getColor(R.color.mozera_text_secondary))
                textSize = 11f
                setPadding(dp(4), dp(2), dp(4), dp(6))
            })
        }

        // Refocus the live search field after a rebuild so typing continues.
        clipboardSearchField?.let { field ->
            field.post {
                field.requestFocus()
                field.setSelection(field.text?.length ?: 0)
            }
        }

        return ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(panel, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
    }

    private fun getSnippetFolderAssignments(): Map<String, String> {
        val prefs = getSharedPreferences("mozera_saved_snippets", MODE_PRIVATE)
        return ClipboardFolderPolicy.decodeAssignments(
            prefs.getStringSet("folder_assignments", emptySet()) ?: emptySet()
        )
    }

    private fun ensureSnippetFolder(snippet: String) {
        val prefs = getSharedPreferences("mozera_saved_snippets", MODE_PRIVATE)
        val folders = ClipboardFolderPolicy.sanitizeFolders(
            prefs.getStringSet("folders", emptySet()) ?: emptySet()
        )
        val assignments = ClipboardFolderPolicy.assign(
            getSnippetFolderAssignments(), snippet, ClipboardFolderPolicy.DEFAULT_FOLDER
        )
        prefs.edit().putStringSet("folders", folders)
            .putStringSet("folder_assignments", ClipboardFolderPolicy.encodeAssignments(assignments)).apply()
    }

    private fun loadClipboardThumbnail(file: File): android.graphics.Bitmap? {
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 240 || bounds.outHeight / sample > 240) {
                sample *= 2
            }
            val options = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
                ?.takeUnless { isUniformBitmap(it) }
        }.getOrNull()
    }

    private var screenshotObserver: android.database.ContentObserver? = null

    private fun hasScreenshotPermission(): Boolean {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
            android.Manifest.permission.READ_MEDIA_IMAGES
        else android.Manifest.permission.READ_EXTERNAL_STORAGE
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun maybeObserveScreenshots() {
        if (!KeyboardPrefs.isScreenshotImportEnabled(this) || !hasScreenshotPermission()) {
            screenshotObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
            screenshotObserver = null
            return
        }
        if (screenshotObserver != null) return
        val observer = object : android.database.ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                // MediaStore query + file copy NEVER on the IME main thread —
                // this was freezing typing ("مفيش حاجه بتتكتب اصلا").
                imageExecutor.execute { runCatching { importLatestScreenshot() } }
            }
        }
        runCatching {
            contentResolver.registerContentObserver(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer
            )
        }
        screenshotObserver = observer
        imageExecutor.execute { runCatching { importLatestScreenshot() } }
    }

    private fun importLatestScreenshot() {
        if (!KeyboardPrefs.isScreenshotImportEnabled(this) || !hasScreenshotPermission()) return
        try {
            val clipPrefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
            val lastImported = clipPrefs.getLong("last_screenshot_import", 0L)
            val uri = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                android.provider.MediaStore.Images.Media._ID,
                android.provider.MediaStore.Images.Media.DATE_ADDED,
                android.provider.MediaStore.MediaColumns.DATA
            )
            val selection = "${android.provider.MediaStore.MediaColumns.DATA} LIKE ? OR " +
                "${android.provider.MediaStore.MediaColumns.DATA} LIKE ?"
            val args = arrayOf("%Screenshot%", "%screenshot%")
            val sort = "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC"
            contentResolver.query(uri, projection, selection, args, sort)?.use { cursor ->
                if (!cursor.moveToFirst()) return
                val dateIndex = cursor.getColumnIndexOrThrow(
                    android.provider.MediaStore.Images.Media.DATE_ADDED
                )
                val idIndex = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID)
                val dateAdded = cursor.getLong(dateIndex) * 1000L
                if (dateAdded <= lastImported) return
                val id = cursor.getLong(idIndex)
                val imageUri = android.content.ContentUris.withAppendedId(uri, id)
                if (saveClipboardImage(imageUri, showFeedback = false, forceImport = true)) {
                    clipPrefs.edit().putLong("last_screenshot_import", dateAdded).apply()
                }
            }
        } catch (t: Throwable) { /* gallery unreadable: keep keyboard alive */ }
    }

    /**
     * A tile that decodes to a single flat color is a broken/blank source —
     * never render it (the user saw solid white squares: "مشكلة الصور زي ما
     * هي"). Real photos always have variance across sampled pixels.
     */
    private fun isUniformBitmap(bm: android.graphics.Bitmap?): Boolean {
        if (bm == null || bm.width < 4 || bm.height < 4) return true
        return try {
            val w = bm.width
            val h = bm.height
            val first = bm.getPixel(1, 1)
            intArrayOf(
                bm.getPixel(w - 2, 1), bm.getPixel(1, h - 2), bm.getPixel(w - 2, h - 2),
                bm.getPixel(w / 2, h / 2), bm.getPixel(w / 4, h / 4), bm.getPixel(w * 3 / 4, h * 3 / 4),
                bm.getPixel(w / 2, h / 4), bm.getPixel(w / 2, h * 3 / 4)
            ).all { it == first }
        } catch (t: Throwable) { true }
    }

    /** Downsampled thumbnail loader for the clipboard image row. */
    private fun decodeSampledBitmap(path: String, reqW: Int, reqH: Int): android.graphics.Bitmap? = try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
            sample *= 2
        }
        android.graphics.BitmapFactory.decodeFile(
            path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        )?.takeUnless { isUniformBitmap(it) }
    } catch (t: Throwable) { null }

    /** Insert a stored clipboard image into the focused field (FileProvider URI + commitContent). */
    private fun insertClipboardImage(file: java.io.File) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, "$packageName.fileprovider", file
            )
            val mime = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(file.extension.lowercase()) ?: "image/*"
            val info = android.view.inputmethod.InputContentInfo(
                uri, android.content.ClipDescription("image", arrayOf(mime)), null
            )
            val flags = android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
            val inserted = currentInputConnection?.commitContent(info, flags, null) == true
            if (!inserted) {
                android.widget.Toast.makeText(
                    this, "التطبيق لا يدعم إدراج الصور مباشرة.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        } catch (t: Throwable) {
            android.widget.Toast.makeText(
                this, "تعذر إدراج الصورة.",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun saveClipboardImage(source: Uri, showFeedback: Boolean = true, forceImport: Boolean = false): Boolean {
        var destination: File? = null
        return try {
            val mimeType = contentResolver.getType(source) ?: "image/jpeg"
            if (!mimeType.startsWith("image/")) {
                throw IllegalArgumentException("الملف المحدد ليس صورة")
            }
            val extension = when (mimeType.substringAfter('/').lowercase()) {
                "jpeg", "jpg" -> ".jpg"
                "png" -> ".png"
                "webp" -> ".webp"
                "gif" -> ".gif"
                else -> ".img"
            }
            val directory = File(filesDir, "clipboard-images").apply { mkdirs() }
            val prefs = getSharedPreferences("mozera_smart_clipboard", MODE_PRIVATE)
            val previousUri = prefs.getString("last_clipboard_image_uri", null)
            if (!ClipboardImageCapturePolicy.shouldCapture(source.toString(), previousUri, forceImport)) {
                return false
            }
            val file = File(directory, "mozera_${System.currentTimeMillis()}$extension")
            destination = file
            contentResolver.openInputStream(source)?.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(8192)
                    var totalBytes = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > 20L * 1024L * 1024L) {
                            throw IllegalStateException("حجم الصورة أكبر من الحد المسموح (20 ميجابايت)")
                        }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw IllegalStateException("تعذر قراءة الصورة المنسوخة")
            if (file.length() == 0L) throw IllegalStateException("ملف الصورة فارغ")
            // Probe the saved pixels: a blank/flat source must never enter the
            // grid (this is what produced the solid white tiles).
            val probe = decodeSampledBitmap(file.absolutePath, 96, 96)
            if (probe == null) {
                file.delete()
                throw IllegalStateException("تعذر قراءة الصورة المنسوخة")
            }
            val images = (prefs.getStringSet("images", emptySet()) ?: emptySet()).toMutableSet()
            images.add(file.name)
            val pinned = prefs.getStringSet("pinned_images", emptySet()) ?: emptySet()
            val excess = (images.size - 50).coerceAtLeast(0)
            val removable = images.filterNot { it in pinned }.sorted().take(excess)
            removable.forEach { File(directory, it).delete(); images.remove(it) }
            prefs.edit()
                .putStringSet("images", images)
                .putString("last_clipboard_image_uri", source.toString())
                                .apply()
            if (showFeedback) showToolbarMessage("تم استيراد الصورة إلى الحافظة الذكية")
            true
        } catch (error: Exception) {
            destination?.delete()
            if (showFeedback) {
                showToolbarMessage("تعذر استيراد الصورة: " + (error.localizedMessage ?: "تحقق من صلاحية الوصول"))
            }
            false
        }
    }

    private fun insertClipboardImage(fileName: String) {
        if (isSensitiveEditor()) {
            showToolbarMessage("إدراج الصور متوقف داخل الحقول الحساسة.")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            showToolbarMessage("إدراج الصور يحتاج Android 7.1 أو أحدث.")
            return
        }
        val imageFile = File(File(filesDir, "clipboard-images"), fileName)
        if (!imageFile.exists()) {
            showToolbarMessage("ملف الصورة لم يعد موجودًا. أعد إضافته إلى الحافظة.")
            return
        }
        val supported = currentInputEditorInfo?.contentMimeTypes?.any {
            it == "image/*" || it.startsWith("image/")
        } == true
        if (!supported) {
            showToolbarMessage("التطبيق المفتوح لا يدعم استقبال الصور من لوحة المفاتيح.")
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", imageFile)
            val mimeType = when (imageFile.extension.lowercase()) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "image/*"
            }
            val description = ClipDescription("MOZERA clipboard image", arrayOf(mimeType))
            val content = InputContentInfo(uri, description, null)
            val accepted = currentInputConnection?.commitContent(
                content,
                InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                Bundle()
            ) == true
            if (!accepted) showToolbarMessage("التطبيق رفض إدراج الصورة.")
        } catch (error: Exception) {
            showToolbarMessage("تعذر إدراج الصورة: " + (error.localizedMessage ?: "خطأ غير معروف"))
        }
    }

    private fun showClipboardDialog() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val text = if (clipboard.hasPrimaryClip()) {
            clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } else ""
        val options = if (text.isBlank()) arrayOf("لا يوجد نص حالي في الحافظة") else arrayOf("لصق النص الحالي", "نسخ النص المحدد")
        AlertDialog.Builder(this)
            .setTitle("الحافظة")
            .setItems(options) { _, which ->
                if (text.isNotBlank() && which == 0) currentInputConnection?.commitText(text, 1)
                else if (which == 1) copySelectedText()
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showTextEditDialog() {
        val actions = arrayOf("نسخ", "قص", "لصق", "تحديد الكل")
        val ids = intArrayOf(android.R.id.copy, android.R.id.cut, android.R.id.paste, android.R.id.selectAll)
        AlertDialog.Builder(this)
            .setTitle("تعديل النص")
            .setItems(actions) { _, which ->
                currentInputConnection?.performContextMenuAction(ids[which])
            }
            .show()
    }

    private fun copySelectedText() {
        currentInputConnection?.performContextMenuAction(android.R.id.copy)
    }

    private fun showToolbarMessage(message: String) {
        // Toasts must run on the main thread — saves/imports now report
        // from the background image executor.
        handler.post {
            runCatching {
                android.widget.Toast.makeText(
                    this@LiquidGlassImeService, message, android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // TextView avoids Android Button's per-label minimum widths and built-in insets.
    // Every letter key now uses the same fixed height, weight, and drawable bounds.
    /** Inserts the split-mode center gap into a finished row (group4). */
    private fun applySplitGap(row: LinearLayout) {
        if (!KeyboardPrefs.isSplitMode(this)) return
        if (row.childCount < 4) return
        row.addView(
            View(this),
            row.childCount / 2,
            LinearLayout.LayoutParams(dp(28), 1)
        )
    }

    // onLongPress comes BEFORE onClick so existing trailing-lambda calls
    // (makeKeyButton(x) { ... }) keep binding to onClick.
    private fun makeKeyButton(text: String, onLongPress: (() -> Unit)? = null, onClick: () -> Unit): TextView =
        makeGlassKey(text, false, onClick, onLongPress)

    private fun makeUtilityKey(text: String, onClick: () -> Unit): TextView =
        makeGlassKey(text, true, onClick, null)

    private fun makeGlassKey(text: String, utility: Boolean, onClick: () -> Unit, onLongPress: (() -> Unit)?): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = if (utility) 19f else 19f
            setTextColor(getColor(R.color.mozera_text_primary))
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = 0
            minHeight = 0
            setPadding(0, 0, 0, 0)
            // Honor glass: the key cap is CLEAR so the HnLiquidGlassMaterial
            // lens (refraction + lift mask) is what you see — painted glass
            // was hiding the material entirely (user feedback: "that has
            // nothing to do with Honor's liquid glass").
            background = if (HonorGlassBridge.isAvailable()) clearGlassKeyDrawable(utility)
            else glassKeyStateDrawable(utility)
            elevation = dp(1).toFloat()
            isClickable = true
            isFocusable = true
            // MagicOS: the key becomes a real glass lens (backdrop refraction).
            HonorGlassBridge.applyKeyMaterial(this, 12)

            val touchSlop = ViewConfiguration.get(this@LiquidGlassImeService).scaledTouchSlop
            var downRawX = 0f
            var downRawY = 0f
            var lastRawX = 0f
            var lastRawY = 0f
            var longPressTriggered = false
            var touchCancelled = false
            var alternativePopup: KeyAlternativesPopup? = null
            val longPressAction = Runnable {
                if (isPressed && !touchCancelled) {
                    dismissKeyPreview()
                    if (onLongPress != null) {
                        // Custom hold behaviour (Gboard: holding the comma
                        // key opens emoji) — consume the press so no
                        // character is committed on release.
                        longPressTriggered = true
                        onLongPress()
                    } else {
                        val popup = showKeyAlternatives(this, text.toString())
                        if (popup != null) {
                            longPressTriggered = true
                            alternativePopup = popup
                            popup.selectAt(lastRawX, lastRawY)
                        }
                    }
                }
            }

            setOnClickListener {
                vibrateKey()
                onClick()
            }
            setOnTouchListener { view, event ->
                lastRawX = event.rawX
                lastRawY = event.rawY
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        longPressTriggered = false
                        touchCancelled = false
                        alternativePopup = null
                        view.isPressed = true
                        HonorGlassBridge.lastTouchAt = android.os.SystemClock.uptimeMillis()
                        // Gboard-style key preview: the pressed character
                        // floats directly above its own key from the very
                        // first touch (user feedback: single tap must show
                        // the letter above the letter).
                        showKeyPreview(view, text.toString())
                        // LiquidGboard-style spring press: the key dips while
                        // held (skipped when reduced motion is on).
                        if (!KeyboardPrefs.isReducedMotionEnabled(this@LiquidGlassImeService)) {
                            view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).start()
                        }
                        handler.removeCallbacks(longPressAction)
                        val configuredDuration = KeyboardPrefs.getLongPressDurationMs(this@LiquidGlassImeService)
                        val effectiveDuration = if (configuredDuration == LongPressDurationPolicy.USE_SYSTEM_DEFAULT) {
                            ViewConfiguration.getLongPressTimeout()
                        } else {
                            configuredDuration
                        }
                        handler.postDelayed(longPressAction, effectiveDuration.toLong())
                        true
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        handler.removeCallbacks(longPressAction)
                        dismissKeyPreview()
                        alternativePopup?.finish(commitSelection = false)
                        alternativePopup = null
                        touchCancelled = true
                        view.isPressed = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (touchCancelled) {
                            true
                        } else if (longPressTriggered) {
                            alternativePopup?.selectAt(event.rawX, event.rawY)
                        } else if (
                            kotlin.math.abs(event.rawX - downRawX) > touchSlop ||
                            kotlin.math.abs(event.rawY - downRawY) > touchSlop
                        ) {
                            handler.removeCallbacks(longPressAction)
                            dismissKeyPreview()
                            view.isPressed = false
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(longPressAction)
                        dismissKeyPreview()
                        view.isPressed = false
                        view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                        if (touchCancelled) {
                            touchCancelled = false
                            true
                        } else if (longPressTriggered) {
                            // Include the final finger position; ACTION_UP may be the first
                            // event received over an alternative after the last MOVE.
                            alternativePopup?.selectAt(event.rawX, event.rawY)
                            alternativePopup?.finish(commitSelection = true)
                            alternativePopup = null
                        } else {
                            // Fast taps often slide a few pixels. Gboard still
                            // registers the key when the finger lifts over it,
                            // so drop the slop requirement and accept any
                            // release inside the key's bounds (with a small
                            // padding for imprecise rapid typing).
                            val pad = view.height / 4
                            val inBounds = event.x >= -pad && event.x <= view.width + pad &&
                                event.y >= -pad && event.y <= view.height + pad
                            if (inBounds) {
                                view.performClick()
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longPressAction)
                        touchCancelled = false
                        view.isPressed = false
                        view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                        alternativePopup?.finish(commitSelection = false)
                        alternativePopup = null
                        true
                    }
                    else -> true
                }
            }
        }
    }

    /**
     * Place an anchored popup directly above its key using SCREEN coordinates
     * and the LOCALE direction. The window gravity is mirrored by the locale,
     * and rootView.layoutDirection can disagree with it — that mismatch (plus
     * width=0 before the first layout) put the long-press popup on the far
     * opposite side (user feedback: "press د on the right, popup shows far
     * left, in Arabic and English alike").
     */
    private fun showAnchoredPopup(anchor: View, popup: PopupWindow, popupWidth: Int, popupHeight: Int) {
        val parent = anchor.rootView
        val screen = IntArray(2)
        anchor.getLocationOnScreen(screen)
        val decor = IntArray(2)
        parent.getLocationOnScreen(decor)
        val relX = screen[0] - decor[0]
        val relY = screen[1] - decor[1]
        val parentWidth = parent.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val parentHeight = parent.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val (x, y) = KeyboardLayoutPolicy.popupPosition(
            anchorLeft = relX,
            anchorTop = relY,
            anchorWidth = anchor.width,
            anchorHeight = anchor.height,
            popupWidth = popupWidth,
            popupHeight = popupHeight,
            parentWidth = parentWidth,
            parentHeight = parentHeight,
            margin = dp(KeyboardLayoutPolicy.POPUP_MARGIN_DP),
            gap = dp(KeyboardLayoutPolicy.POPUP_GAP_DP)
        )
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val xFinal = if (rtl) parentWidth - x - popupWidth else x
        val gravity = if (rtl) Gravity.TOP or Gravity.RIGHT else Gravity.TOP or Gravity.LEFT
        popup.showAtLocation(parent, gravity, xFinal, y)
    }

    private var keyPreviewPopup: PopupWindow? = null

    /**
     * Gboard-style single-tap preview: the pressed character floats in a
     * small dark chip directly above its own key the moment the finger
     * lands (user feedback: the preview must sit ABOVE the letter, never
     * beside it, and must not require a long press).
     */
    private fun showKeyPreview(anchor: View, label: String) {
        dismissKeyPreview()
        if (label.isBlank() || label.length > 3) return
        val chip = TextView(this).apply {
            text = label
            textSize = 22f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(getColor(R.color.mozera_text_primary))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.argb(0xF2, 0x14, 0x14, 0x18))
                setStroke(dp(1), Color.argb(0x66, 0xFF, 0xFF, 0xFF))
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        chip.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popupWidth = chip.measuredWidth.coerceAtLeast(dp(44))
        val popupHeight = chip.measuredHeight.coerceAtLeast(dp(44))
        val parent = anchor.rootView
        val popup = PopupWindow(chip, popupWidth, popupHeight, false).apply {
            isTouchable = false
            isOutsideTouchable = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dp(14).toFloat()
            isClippingEnabled = true
        }
        showAnchoredPopup(anchor, popup, popupWidth, popupHeight)
        keyPreviewPopup = popup
    }

    private fun dismissKeyPreview() {
        val popup = keyPreviewPopup ?: return
        keyPreviewPopup = null
        runCatching { popup.dismiss() }
    }

    private fun showKeyAlternatives(anchor: View, key: String): KeyAlternativesPopup? {
        val alternatives = when (key.lowercase()) {
            // Comma and period are plain keys — no long-press popup
            // (user feedback 2026-12-23: "the comma key should be only a
            // comma key").
            ",", "." -> return null
            "ا" -> listOf("أ", "إ", "آ", "ٱ", "ء")
            "و" -> listOf("ؤ")
            // Gboard pre-selects the first entry as the default: for yā that
            // is yā-with-hamza (ئ), so a long-press release commits it without
            // sliding the finger (user feedback 2026-12-23).
            "ي" -> listOf("ئ", "ى", "ی")
            "ه" -> listOf("ة", "ۀ")
            "ك" -> listOf("ک", "گ")
            "ة" -> listOf("ه", "ۀ")
            "ء" -> listOf("أ", "ؤ", "ئ", "إ")
            "ب" -> listOf("پ", "ٻ")
            "ت" -> listOf("ة", "ث")
            "ج" -> listOf("چ", "ژ")
            "د" -> listOf("ذ")
            "ر" -> listOf("ز", "ڑ")
            "س" -> listOf("ش")
            "ص" -> listOf("ض")
            "ط" -> listOf("ظ")
            "ع" -> listOf("غ")
            "ف" -> listOf("ڤ")
            "ق" -> listOf("ڨ")
            "ن" -> listOf("ں")
            "ح" -> listOf("خ")
            "خ" -> listOf("ح")
            "ض" -> listOf("ص")
            "غ" -> listOf("ع")
            "ظ" -> listOf("ط")
            "ذ" -> listOf("د", "ث")
            "ش" -> listOf("س")
            "ل" -> listOf("لا", "لأ", "لإ", "لآ")
            "ث" -> listOf("ذ")
            "ز" -> listOf("ژ")
            // Gboard's exact Latin long-press sets — accents only, no extra
            // digits or symbols bolted on (user feedback: "copy Gboard's
            // popup characters exactly, add nothing of your own").
            "a" -> listOf("à", "á", "â", "ã", "ä", "å", "ā", "ă", "ą")
            "b" -> listOf("ḃ", "ɓ")
            "c" -> listOf("ç", "ć", "č", "ĉ", "ċ")
            "d" -> listOf("ď", "đ", "ð")
            "e" -> listOf("è", "é", "ê", "ë", "ē", "ė", "ę")
            "f" -> listOf("ƒ", "ḟ")
            "g" -> listOf("ĝ", "ğ", "ġ", "ģ")
            "h" -> listOf("ĥ", "ħ", "ḧ")
            "i" -> listOf("ì", "í", "î", "ï", "ī", "į", "ı")
            "j" -> listOf("ĵ", "ǰ")
            "k" -> listOf("ķ", "ǩ")
            "l" -> listOf("ĺ", "ļ", "ľ", "ł")
            "m" -> listOf("ḿ", "ṁ")
            "n" -> listOf("ñ", "ń", "ň", "ņ", "ŋ")
            "o" -> listOf("ò", "ó", "ô", "õ", "ö", "ø", "ō", "ő", "œ")
            "p" -> listOf("ṕ", "ṗ", "þ")
            "q" -> listOf("ɋ")
            "r" -> listOf("ŕ", "ř", "ŗ")
            "s" -> listOf("ß", "ś", "ŝ", "š", "ş")
            "t" -> listOf("ţ", "ť", "ț", "ŧ")
            "u" -> listOf("ù", "ú", "û", "ü", "ū", "ů", "ű", "ų")
            "v" -> listOf("ṽ", "ṿ")
            "w" -> listOf("ŵ", "ẅ", "ẃ", "ẁ")
            "x" -> listOf("ẋ", "ẍ")
            "y" -> listOf("ý", "ÿ", "ŷ")
            "z" -> listOf("ź", "ż", "ž")
            "?" -> listOf("؟", "¿")
            "!" -> listOf("¡")
            "-" -> listOf("–", "—")
            "$" -> listOf("₹", "€", "£", "¥", "₩", "₪", "₦")
            "'" -> listOf("'", "'", "‚")
            "\"" -> listOf("\u201C", "\u201D", "\u201E", "\u00AB", "\u00BB")
            "1" -> listOf("¹", "½", "¼")
            "2" -> listOf("²", "⅔", "¾")
            "3" -> listOf("³", "⅓", "⅔")
            "+" -> listOf("±")
            "=" -> listOf("≠", "≈", "≤", "≥")
            "%" -> listOf("‰")
            else -> emptyList()
        }.distinct()
        val candidates = alternatives
        if (candidates.isEmpty()) return null
        // The original touch stream stays on the key after long-press. The popup
        // therefore tracks that same finger in screen coordinates instead of
        // waiting for a second tap on a popup button.
        val choices = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            // Readable long-press popup: user feedback (2026-12-23) said the
            // previous glass panel was too transparent to read. A near-solid
            // dark chip matches Gboard's popup contrast.
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(0xF2, 0x14, 0x14, 0x18))
                setStroke(dp(1), Color.argb(0x66, 0xFF, 0xFF, 0xFF))
            }
        }
        val optionViews = candidates.map { alternative ->
            TextView(this).apply {
                text = alternative
                textSize = 16f
                setTextColor(getColor(R.color.mozera_text_primary))
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = false
                // Semi-opaque cell so the glyph stays readable on the dark
                // popup chip (previous glass cell was see-through).
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.argb(0x40, 0xFF, 0xFF, 0xFF))
                    setStroke(dp(1), Color.argb(0x33, 0xFF, 0xFF, 0xFF))
                }
                choices.addView(this, LinearLayout.LayoutParams(dp(42), dp(KeyboardLayoutPolicy.POPUP_OPTION_HEIGHT_DP)).apply {
                    leftMargin = dp(2)
                    rightMargin = dp(2)
                })
            }
        }
        val choiceScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(choices, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        val parent = anchor.rootView
        val availableWidth = (parent.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - dp(8)
        val popupWidth = minOf(dp(360), availableWidth).coerceAtLeast(dp(120))
        val popupHeight = dp(58)
        val popup = PopupWindow(choiceScroll, popupWidth, popupHeight, false).apply {
            isTouchable = false
            isOutsideTouchable = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dp(12).toFloat()
            isClippingEnabled = true
        }
        // Force LTR on the popup content: an RTL window would otherwise flip
        // the strip's internal layout (user feedback 2026-12-23).
        choiceScroll.layoutDirection = View.LAYOUT_DIRECTION_LTR
        if (!KeyboardPrefs.isReducedMotionEnabled(this)) {
            // reduced_motion pref gates the popup fade (dead-option wiring).
            choiceScroll.alpha = 0f
            choiceScroll.animate().alpha(1f).setDuration(130).start()
        }
        showAnchoredPopup(anchor, popup, popupWidth, popupHeight)
        return KeyAlternativesPopup(popup, choiceScroll, optionViews) { selected ->
            commitKeyboardText(selected)
            vibrateKey()
        }
    }

    /** Latin transliteration offered as the last popup candidate (Gboard-style). */
    private fun arabicLatinEquivalent(key: String): String? = when (key) {
        "ا", "أ", "إ", "آ" -> "a"
        "ب" -> "b"; "ت" -> "t"; "ث" -> "th"; "ج" -> "j"; "ح" -> "h"; "خ" -> "kh"
        "د" -> "d"; "ذ" -> "dh"; "ر" -> "r"; "ز" -> "z"; "س" -> "s"; "ش" -> "sh"
        "ص" -> "s"; "ض" -> "d"; "ط" -> "t"; "ظ" -> "z"; "ع" -> "a"; "غ" -> "gh"
        "ف" -> "f"; "ق" -> "q"; "ك" -> "k"; "ل" -> "l"; "م" -> "m"; "ن" -> "n"
        "ه" -> "h"; "ة" -> "h"; "و" -> "w"; "ي" -> "y"; "ى" -> "y"
        else -> null
    }

    private class KeyAlternativesPopup(
        private val popup: PopupWindow,
        private val scrollView: HorizontalScrollView,
        private val options: List<TextView>,
        private val onCommit: (String) -> Unit
    ) {
        // Gboard pre-selects the first candidate as the default (ا → أ,
        // ي → ئ …): releasing without sliding commits it (user feedback
        // 2026-12-23 — "no need to drag my finger to the choice").
        private var selectedIndex = 0
        private var finished = false
        private var releasePending = false
        private var pendingRawX = 0f
        private var pendingRawY = 0f
        private var layoutListener: android.view.ViewTreeObserver.OnGlobalLayoutListener? = null

        private fun hasPopupLayout(): Boolean =
            scrollView.width > 0 && options.all { it.width > 0 && it.height > 0 }

        private fun waitForPopupLayout(rawX: Float, rawY: Float) {
            pendingRawX = rawX
            pendingRawY = rawY
            if (layoutListener != null) return

            val listener = object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    if (finished || !popup.isShowing) {
                        removeLayoutListener()
                        return
                    }
                    if (hasPopupLayout()) {
                        removeLayoutListener()
                        selectAt(pendingRawX, pendingRawY)
                        if (releasePending) completeFinish(commitSelection = true)
                    }
                }
            }
            layoutListener = listener
            val observer = scrollView.viewTreeObserver
            if (observer.isAlive) {
                observer.addOnGlobalLayoutListener(listener)
                // Cover the case where layout completed immediately before listener registration.
                listener.onGlobalLayout()
            } else {
                layoutListener = null
                scrollView.post {
                    if (!finished && popup.isShowing) {
                        selectAt(pendingRawX, pendingRawY)
                        if (releasePending && hasPopupLayout()) completeFinish(commitSelection = true)
                    }
                }
            }
        }

        private fun removeLayoutListener() {
            val listener = layoutListener ?: return
            layoutListener = null
            val observer = scrollView.viewTreeObserver
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(listener)
        }

        fun selectAt(rawX: Float, rawY: Float) {
            if (finished || !popup.isShowing) return

            // PopupWindow may receive the long-press stream before its children
            // have completed layout. Keep tracking the latest finger position
            // until all option bounds are measurable; a single posted retry is
            // not sufficient when the first layout pass is still pending.
            if (scrollView.width <= 0 || options.any { it.width <= 0 || it.height <= 0 }) {
                waitForPopupLayout(rawX, rawY)
                return
            }

            val location = IntArray(2)
            scrollView.getLocationOnScreen(location)
            val viewportX = rawX - location[0]
            if (viewportX > scrollView.width - 18) scrollView.scrollBy(14, 0)
            else if (viewportX < 18) scrollView.scrollBy(-14, 0)
            val localX = viewportX + scrollView.scrollX
            val localY = rawY - location[1]
            // A finger that is not over any cell (still resting on the key
            // below the popup) keeps the current selection instead of
            // clearing it — releasing then commits the pre-selected default.
            val overIndex = options.indexOfFirst { option ->
                localX >= option.left && localX < option.right &&
                    localY >= option.top && localY < option.bottom
            }
            val nextIndex = if (overIndex >= 0) overIndex else selectedIndex
            val alreadyStyled = nextIndex == selectedIndex &&
                options.getOrNull(nextIndex)?.scaleX == 1.12f
            if (alreadyStyled) return
            if (selectedIndex in options.indices && selectedIndex != nextIndex) {
                options[selectedIndex].alpha = 0.72f
                options[selectedIndex].scaleX = 1f
                options[selectedIndex].scaleY = 1f
            }
            selectedIndex = nextIndex
            if (selectedIndex in options.indices) {
                options[selectedIndex].alpha = 1f
                options[selectedIndex].scaleX = 1.12f
                options[selectedIndex].scaleY = 1.12f
            }
        }

        fun finish(commitSelection: Boolean) {
            if (finished) return
            if (commitSelection && !hasPopupLayout()) {
                // ACTION_UP can arrive in the same frame that the popup opens.
                // Do not discard the finger's final position before its children
                // are measurable; commit (or dismiss without a selection) after layout.
                releasePending = true
                waitForPopupLayout(pendingRawX, pendingRawY)
                return
            }
            completeFinish(commitSelection)
        }

        private fun completeFinish(commitSelection: Boolean) {
            if (finished) return
            finished = true
            releasePending = false
            removeLayoutListener()
            val selected = options.getOrNull(selectedIndex)?.text?.toString()
            runCatching { popup.dismiss() }
            if (commitSelection && !selected.isNullOrEmpty()) onCommit(selected)
        }
    }

    // Layered gradients create a glass-like body, a soft top reflection,
    // and a fine luminous rim without pretending to provide live backdrop blur.
    private fun glassKeyDrawable(utility: Boolean, pressed: Boolean): LayerDrawable =
        GlassMaterial.keyDrawable(this, utility, keyCornerRadiusDp(utility), pressed)

    private fun glassKeyStateDrawable(utility: Boolean): android.graphics.drawable.StateListDrawable =
        GlassMaterial.keyStateDrawable(this, utility, keyCornerRadiusDp(utility))

    /** Clear key cap used while Honor's liquid-glass material carries the look. */
    private fun clearGlassKeyDrawable(utility: Boolean): android.graphics.drawable.StateListDrawable =
        android.graphics.drawable.StateListDrawable().apply {
            val radius = dp(keyCornerRadiusDp(utility)).toFloat()
            val normal = GradientDrawable().apply {
                cornerRadius = radius
                setColor(Color.argb(if (utility) 0x16 else 0x0c, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x2b, 0xFF, 0xFF, 0xFF))
            }
            val pressed = GradientDrawable().apply {
                cornerRadius = radius
                setColor(Color.argb(0x33, 0xFF, 0xFF, 0xFF))
                setStroke(dp(1), Color.argb(0x66, 0xFF, 0xFF, 0xFF))
            }
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }

    private fun keyCornerRadiusDp(utility: Boolean): Int {
        val style = KeyboardPrefs.getKeyboardStyle(this)
        return when (style) {
            "ios" -> if (utility) 16 else 14
            "samsung" -> if (utility) 10 else 8
            else -> if (utility) 13 else 11
        }
    }

    private fun glassColor(color: Int): Int = GlassMaterial.color(this, color)

    private fun brandTint(colorRes: Int, alpha: Int): Int {
        val color = getColor(colorRes)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun glassKeyboardSurface(): LayerDrawable =
        GlassMaterial.keyboardSurfaceDrawable(this)

    /**
     * Panel surfaces share the keyboard's own glass body: on Honor the panel
     * is CLEAR so the window material reads through — one continuous sheet,
     * never a card stacked on top of another card (user: "حاجة متركبة فوق
     * حاجة" rejected; everything must feel molded from one glass slab).
     */
    private fun panelSurface(radiusDp: Int, accent: Boolean): android.graphics.drawable.Drawable =
        if (HonorGlassBridge.isAvailable()) ColorDrawable(Color.TRANSPARENT)
        else glassPanelDrawable(radiusDp, accent)

    private fun glassPanelDrawable(radiusDp: Int, accent: Boolean): LayerDrawable =
        GlassMaterial.surfaceDrawable(this, radiusDp, accent)

    private fun makeActionButton(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(getColor(R.color.mozera_text_primary))
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = 0
            setPadding(dp(8), dp(5), dp(8), dp(5))
            // One identity everywhere (user: "كل حاجة في التطبيق لازم نفس
            // الهوية"): buttons are real Honor glass lenses on MagicOS and
            // the unified glass surface everywhere else — never flat silver.
            background = if (HonorGlassBridge.isAvailable()) clearGlassKeyDrawable(false)
                else GlassMaterial.surfaceStateDrawable(this@LiquidGlassImeService, 12, true)
            elevation = dp(1).toFloat()
            HonorGlassBridge.applyKeyMaterial(this, 12)
            setOnClickListener {
                vibrateKey()
                onClick()
            }
        }

    // Centered icon button: a FrameLayout with a padded ImageView is the only
    // layout that stays perfectly centered in BOTH RTL and LTR (compound
    // drawables drifted to one side — user feedback 2026-12-23: mic/quick/
    // emoji buttons "thrown to the side, clipped").
    private fun makeIconActionButton(iconRes: Int, description: String, onClick: () -> Unit): FrameLayout =
        FrameLayout(this).apply {
            contentDescription = description
            isClickable = true
            isFocusable = true
            // Same identity as every other control — no lone silver buttons
            // (mic / sparkle complained about as "سيلفر متفرق").
            background = if (HonorGlassBridge.isAvailable()) clearGlassKeyDrawable(true)
                else GlassMaterial.surfaceStateDrawable(this@LiquidGlassImeService, 12, true)
            elevation = dp(3).toFloat()
            HonorGlassBridge.applyKeyMaterial(this, 12)
            setOnClickListener {
                vibrateKey()
                onClick()
            }
            addView(ImageView(this@LiquidGlassImeService).apply {
                setImageResource(iconRes)
                contentDescription = description
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(7), dp(7), dp(7), dp(7))
                setColorFilter(getColor(R.color.mozera_text_primary))
            }, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }

    private fun weightedKey(weight: Float): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
            leftMargin = dp(2)
            rightMargin = dp(2)
        }

    private fun spacer(width: Int): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(width, 1)
        }

    private fun vibrateKey() {
        if (!KeyboardPrefs.isHapticEnabled(this)) return
        try {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(14L)
            }
        } catch (_: Exception) {
        }
    }

    private fun switchPrimaryLanguage(swipeLeft: Boolean? = null) {
        val enabledIds = KeyboardPrefs.getEnabledLanguageIds(this)
        val nextId = if (swipeLeft == null) {
            KeyboardPrefs.getNextEnabledLanguageId(this, currentLanguage.id)
        } else {
            EnabledLanguagePolicy.swipeTarget(currentLanguage.id, enabledIds, swipeLeft)
        }
        KeyboardPrefs.setLanguageId(this, nextId)
        isShiftActive = false
        isCapsLock = false
        isSymbolsLayout = false
        setInputView(onCreateInputView())
    }

    private fun showLanguagePicker() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("open_language_settings", true)
        }
        startActivity(intent)
    }

    private fun launchVoiceInput() {
        // Voice is blocked only for password fields. IME_FLAG_NO_PERSONALIZED_
        // LEARNING (common in search boxes) must NOT disable the mic — Gboard
        // keeps voice available there (user feedback 2026-12-23: "the mic
        // stopped working").
        if (isPasswordField()) {
            showToolbarMessage("الإملاء الصوتي غير متاح داخل كلمات المرور.")
            return
        }
        if (!KeyboardPrefs.isVoiceEnabled(this)) {
            showToolbarMessage("الإملاء الصوتي متوقف من الإعدادات.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showToolbarMessage("سيظهر إذن الميكروفون من النظام لأول مرة فقط.")
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("request_audio_permission", true)
            })
            return
        }
        if (voiceIsListening) {
            stopInlineVoice(cancel = false)
        } else {
            isVoicePanelVisible = false
            startInlineVoice()
        }
    }

    private fun createVoicePanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = panelSurface(16, true)
        }
        HonorGlassBridge.applyBodyMaterial(panel, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = if (currentLanguage.isArabic) "الإملاء الصوتي" else "Voice typing"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(makeActionButton("×") {
            stopInlineVoice(cancel = true)
            isVoicePanelVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(34)))
        panel.addView(header)
        voiceStatusView = TextView(this).apply {
            text = voiceStatus
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 12f
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        panel.addView(voiceStatusView)
        voiceTranscriptView = TextView(this).apply {
            text = voiceTranscript.ifBlank { if (currentLanguage.isArabic) "اضغط بدء وابدأ الكلام…" else "Tap start and speak…" }
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 15f
            minHeight = dp(48)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = glassKeyDrawable(false, false)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        panel.addView(voiceTranscriptView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        voiceStartButton = makeActionButton(if (voiceIsListening) "■ إيقاف" else "● بدء الاستماع") {
            if (voiceIsListening) stopInlineVoice(cancel = false) else startInlineVoice()
        }
        controls.addView(voiceStartButton, LinearLayout.LayoutParams(0, dp(40), 1f))
        controls.addView(makeActionButton("تنسيق") {
            voiceTranscript = VoiceTextFormatter.normalize(voiceTranscript)
            refreshVoicePanel()
        }, LinearLayout.LayoutParams(dp(76), dp(40)))
        controls.addView(makeActionButton("إدراج") {
            val text = voiceTranscript.trim()
            if (text.isNotEmpty()) currentInputConnection?.commitText(text, 1)
            stopInlineVoice(cancel = true)
            isVoicePanelVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(76), dp(40)))
        panel.addView(controls)
        return panel
    }

    private fun refreshVoicePanel() {
        voiceStatusView?.text = voiceStatus
        voiceTranscriptView?.text = voiceTranscript.ifBlank { if (currentLanguage.isArabic) "اضغط بدء وابدأ الكلام…" else "Tap start and speak…" }
        voiceStartButton?.text = if (voiceIsListening) "■ إيقاف" else "● بدء الاستماع"
    }

    private fun startInlineVoice() {
        // Password-only gate (same rule as launchVoiceInput): search boxes
        // set IME_FLAG_NO_PERSONALIZED_LEARNING and must keep the mic alive
        // (user feedback 2026-12-23: "the mic stopped working").
        if (isPasswordField()) {
            showToolbarMessage("الإملاء الصوتي غير متاح داخل كلمات المرور.")
            return
        }
        if (!KeyboardPrefs.isVoiceEnabled(this)) {
            showToolbarMessage("الإملاء الصوتي متوقف من الإعدادات.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showToolbarMessage("إذن الميكروفون غير متاح.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showToolbarMessage("خدمة التعرف على الكلام غير متاحة على الجهاز.")
            return
        }
        val connection = currentInputConnection ?: return
        voiceRecognitionController?.destroy()
        voiceInputConnection = connection
        voiceHasComposingText = false
        voiceStopRequested = false
        voiceTranscript = ""
        voiceIsListening = true

        val controller = VoiceRecognitionController(this, object : VoiceRecognitionController.Listener {
            override fun onReadyForSpeech() {
                showToolbarMessage("اتكلم الآن…")
            }

            override fun onEndOfSpeech() {
                showToolbarMessage("جاري معالجة الكلام…")
            }

            override fun onError() {
                voiceIsListening = false
                voiceStopRequested = false
                if (voiceHasComposingText) voiceInputConnection?.finishComposingText()
                voiceHasComposingText = false
                voiceInputConnection = null
                voiceRecognitionController = null
                showToolbarMessage("تعذر التعرف على الكلام. حاول مرة أخرى.")
            }

            override fun onResults(results: List<String>) {
                voiceIsListening = false
                voiceStopRequested = false
                val finalText = results.firstOrNull().orEmpty().trim()
                if (finalText.isNotEmpty() && currentInputConnection === voiceInputConnection) {
                    voiceInputConnection?.commitText(finalText, 1)
                    showToolbarMessage("تم إدراج النص الصوتي.")
                } else {
                    if (voiceHasComposingText) voiceInputConnection?.finishComposingText()
                    showToolbarMessage("لم يتم التعرف على كلام.")
                }
                voiceHasComposingText = false
                voiceInputConnection = null
                voiceRecognitionController = null
            }

            override fun onPartialResult(text: String) {
                val partial = text.trim()
                if (partial.isNotEmpty() && currentInputConnection === voiceInputConnection) {
                    voiceTranscript = partial
                    voiceHasComposingText = voiceInputConnection?.setComposingText(partial, 1) == true
                }
            }
        })
        voiceRecognitionController = controller
        showToolbarMessage("الميكروفون يعمل…")
        if (!controller.start(currentLanguage.localeTag)) {
            voiceIsListening = false
            voiceInputConnection = null
            voiceRecognitionController = null
            showToolbarMessage("تعذر بدء الاستماع. حاول مرة أخرى.")
        }
    }

    private fun stopInlineVoice(cancel: Boolean) {
        if (cancel) {
            if (voiceHasComposingText) voiceInputConnection?.setComposingText("", 1)
            voiceIsListening = false
            voiceStopRequested = false
            voiceHasComposingText = false
            voiceInputConnection = null
            voiceRecognitionController?.cancel()
            voiceRecognitionController = null
            return
        }
        if (voiceIsListening && !voiceStopRequested) {
            // Keep the composing region alive until the recognizer returns its
            // final result; otherwise the final phrase would be inserted twice.
            voiceStopRequested = true
            voiceRecognitionController?.stopListening()
            showToolbarMessage("جاري إنهاء الإملاء…")
        }
    }

    override fun onDestroy() {
        isDeleting = false
        handler.removeCallbacks(deleteRunnable)
        // Drops the suggestion debounce and any other pending posts (group15
        // lifecycle hygiene).
        handler.removeCallbacksAndMessages(null)
        activeTranslator?.close()
        activeTranslator = null
        languageIdentifier?.close()
        languageIdentifier = null
        languageDetectionRequestId += 1
        liveTranslationController?.close()
        liveTranslationController = null
        stopInlineVoice(cancel = true)
        suggestionViews.clear()
        if (clipboardListenerRegistered) {
            runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardChangeListener) }
            clipboardListenerRegistered = false
        }
        try {
            unregisterReceiver(layoutChangeReceiver)
        } catch (_: Exception) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurListenerRegistered) {
            runCatching {
                getSystemService(android.view.WindowManager::class.java)
                    .removeCrossWindowBlurEnabledListener(blurStateListener)
            }
            blurListenerRegistered = false
        }
        super.onDestroy()
    }

    /**
     * Requests Android native background blur on the translucent IME surface.
     * Do not use BLUR_BEHIND: that blurs the underlying app screen, not just
     * the keyboard's glass material. The OS/OEM can disable blur at runtime.
     */
    @android.annotation.SuppressLint("NewApi")
    private fun applyGlassWindowEffect() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val imeWindow = getWindow()?.window ?: return
        runCatching {
            imeWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val blurAvailable = getSystemService(android.view.WindowManager::class.java).isCrossWindowBlurEnabled
            // glass_blur pref (0-80) is the live blur radius;0 disables the
            // background blur entirely (dead-option wiring, 2026-12-23).
            val blurRadius = if (blurAvailable) dp(KeyboardPrefs.getGlassBlur(this)) else 0
            imeWindow.setBackgroundBlurRadius(blurRadius)
            imeWindow.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            imeWindow.setDimAmount(0f)
        }
    }

    private fun applyPreferredRefreshRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val requestedRate = KeyboardPrefs.getPreferredRefreshRate(this)
        val imeWindow = getWindow()?.window ?: return
        val params = imeWindow.attributes
        // This is a compositor preference hint, not a promise of rendered FPS.
        params.preferredRefreshRate = requestedRate.toFloat()
        imeWindow.attributes = params
    }

    // --- Floating keyboard window (repair group3) -------------------------

    // Captured once while the window still has its docked system shape so
    // docking restores exactly the original width/height/gravity/offset.
    private var dockedWidth: Int = Int.MIN_VALUE
    private var dockedHeight: Int = Int.MIN_VALUE
    private var dockedGravity: Int = 0
    private var dockedX: Int = 0
    private var dockedY: Int = 0

    /**
     * Resize/move the IME's own window between the docked system shape and
     * the floating shape (smaller width, gravity TOP or CENTER_HORIZONTAL,
     * persisted x/y offsets). Always re-clamps through
     * [FloatingKeyboardPolicy] so the window cannot land off screen.
     */
    private fun applyFloatingWindow() {
        val imeWindow = window?.window ?: return
        val attrs = imeWindow.attributes
        if (dockedWidth == Int.MIN_VALUE) {
            dockedWidth = attrs.width
            dockedHeight = attrs.height
            dockedGravity = attrs.gravity
            dockedX = attrs.x
            dockedY = attrs.y
        }
        val dm = resources.displayMetrics
        if (KeyboardPrefs.isFloatingMode(this)) {
            val width = FloatingKeyboardPolicy.windowWidthPx(
                dm.widthPixels,
                minPx = dp(260),
                fraction = KeyboardPrefs.getFloatingScale(this)
            )
            val (savedX, savedY) = KeyboardPrefs.getFloatingOffset(this)
            val (x, y) = FloatingKeyboardPolicy.clampOffset(
                x = savedX,
                y = savedY,
                windowWidth = width,
                windowHeight = imeWindow.decorView.height.takeIf { it > 0 } ?: dm.heightPixels / 3,
                screenWidth = dm.widthPixels,
                screenHeight = dm.heightPixels,
                margin = dp(8)
            )
            attrs.width = width
            attrs.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT
            attrs.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            attrs.x = x
            attrs.y = y
        } else {
            attrs.width = dockedWidth
            attrs.height = dockedHeight
            attrs.gravity = dockedGravity
            attrs.x = dockedX
            attrs.y = dockedY
        }
        imeWindow.attributes = attrs
    }

    /** Grip + dock controls inserted at the start of the toolbar when floating. */
    private fun floatingToolbarControls(): List<View> {
        // Drag and dock moved to the dedicated bottom strip below the space
        // row (user feedback 2026-12-23: drag from under the space bar, and
        // the toolbar ends must stay free for the mic / quick-settings pair).
        return emptyList()
    }

    /**
     * Drag the whole floating window by moving the grip. Offsets are clamped
     * live through [FloatingKeyboardPolicy] and persisted on release.
     */
    private fun attachFloatingDrag(handle: View) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        handle.setOnTouchListener { _, event ->
            val imeWindow = window?.window ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = imeWindow.attributes.x
                    startY = imeWindow.attributes.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) {
                        false
                    } else {
                        val dm = resources.displayMetrics
                        val attrs = imeWindow.attributes
                        val (x, y) = FloatingKeyboardPolicy.clampOffset(
                            x = startX + (event.rawX - startRawX).toInt(),
                            y = startY + (event.rawY - startRawY).toInt(),
                            windowWidth = attrs.width,
                            windowHeight = imeWindow.decorView.height.takeIf { it > 0 }
                                ?: dm.heightPixels / 3,
                            screenWidth = dm.widthPixels,
                            screenHeight = dm.heightPixels,
                            margin = dp(8)
                        )
                        attrs.x = x
                        attrs.y = y
                        imeWindow.attributes = attrs
                        true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        KeyboardPrefs.setFloatingOffset(
                            this,
                            imeWindow.attributes.x,
                            imeWindow.attributes.y
                        )
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
