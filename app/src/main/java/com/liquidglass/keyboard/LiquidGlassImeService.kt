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

    internal val handler = Handler(Looper.getMainLooper())
    internal val clipboardManager by lazy { getSystemService(CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipboardChangeListener = ClipboardManager.OnPrimaryClipChangedListener {
        // Clipboard work is offloaded to clipboardExecutor inside capture;
        // the main thread only grabs the ClipData reference.
        captureClipboardTextHistory(showFeedback = false, isNewCopy = true)
    }
    private var clipboardListenerRegistered = false
    /** Clipboard text preprocessing is off the main thread; stale results drop. */
    internal val clipboardExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Clipboard").apply { isDaemon = true }
    }
    @Volatile internal var clipboardCaptureRequestId = 0
    /** In-memory clipboard history so typing never Base64-decodes prefs on main. */
    @Volatile internal var clipboardEntriesCache: List<ClipboardEntry>? = null
    /** Monotonic token for the most recent clipboard cache write (guards stale overwrites). */
    @Volatile internal var clipboardCacheWriteToken = 0
    /** Monotonic token for in-flight background decode of clipboard history. */
    @Volatile internal var clipboardEntriesLoadRequestId = 0
    /** Cached primary-clip text so the panel never reads ClipboardManager on the main thread. */
    @Volatile internal var clipboardPrimaryClipCache: String? = null
    @Volatile internal var clipboardPrimaryClipRequestId = 0
    @Volatile internal var clipboardPrimaryClipLoading = false
    /** Coalesces background clipboard retention cleanups (no repeated scans). */
    @Volatile internal var clipboardTextCleanupScheduled = false
    internal val clipboardImageCleanupScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Cached SHA-256 clipboard chip keys (hashing a huge prompt is not a key-path cost). */
    internal val clipboardTextKeyCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    /**
     * Captured height (in pixels) of the standard keyboard view. Read once
     * from the IME window's decor view after the first layout and reused by
     * the clipboard panel and emoji panel so they fill the same area without
     * resizing the IME window. Zero until the first successful measurement.
     */
    @Volatile internal var capturedKeyboardHeightPx = 0
    /** Root view of the currently displayed clipboard panel (height sync only). */
    private var clipboardPanelRootRef: java.lang.ref.WeakReference<View>? = null
    /** Exact height in px currently applied to the clipboard panel root (0 when hidden). */
    @Volatile private var clipboardPanelAppliedHeightPx = 0
    /** Last available IME content height seen while the clipboard panel was open. */
    private var clipboardPanelLastAvailableHeightPx = 0
    // DEBUG-only: global layout observation state (no production effect).
    @Volatile private var heightDebugGlobalLayoutRegistered = false
    @Volatile private var heightDebugLastLoggedHeight = -1
    private var keyboardHeightCaptureListenerRegistered = false
    private var keyboardHeightGlobalLayoutListener: android.view.ViewTreeObserver.OnGlobalLayoutListener? = null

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
                    scheduleInputViewRebuild()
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
        // The keyboard ALWAYS opens on the letters page with no transient
        // panel left open. Only UI session state resets; language and all
        // persistent settings stay untouched.
        if (resetTransientInputState()) {
            scheduleInputViewRebuild()
        }
        // Adaptive labels: resume cross-layer colour sampling on the live
        // keyboard (stopped when the input view finished last time).
        inputRootRef?.get()?.let { HonorGlassBridge.resume(it) }
        // Screenshot → clipboard (opt-in from settings): watch the gallery's
        // Screenshots folder and import each new capture into the panel.
        isImeSessionActive = true
        maybeObserveScreenshots()
        scheduleClipboardImageCleanup()
        if (!clipboardListenerRegistered) {
            clipboardManager.addPrimaryClipChangedListener(clipboardChangeListener)
            clipboardListenerRegistered = true
        }
        // Snapshot the existing primary clip on every keyboard open. The
        // snapshot bypasses the isInputViewShown check because this callback
        // runs BEFORE the view is shown (that check made screenshots copied
        // while the keyboard was closed invisible on open). It still obeys
        // the Smart Clipboard opt-in and refuses sensitive editors.
        captureClipboardTextHistory(
            showFeedback = false,
            forceImageImport = false,
            isNewCopy = false,
            fromOpenSnapshot = true
        )
        // IME focus / clipboard access can become ready a moment after the
        // view is shown; retry once (snapshot mode keeps stored timestamps).
        handler.postDelayed({
            if (isInputViewShown) {
                captureClipboardTextHistory(
                    showFeedback = false,
                    forceImageImport = false,
                    isNewCopy = false
                )
            }
        }, 250L)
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
            scheduleInputViewRebuild()
        }
    }
    override fun onWindowShown() {
        super.onWindowShown()
        isImeSessionActive = true
        if (HeightDebug.enabled()) HeightDebug.log("onWindowShown.begin", this)
        // Capture the keyboard height once after the window is shown (the
        // decor view is measured by then). Reused by clipboard/emoji panels.
        if (HeightDebug.enabled()) HeightDebug.log("onWindowShown.scheduleCapture (site=onWindowShown)", this)
        handler.post { requestKeyboardHeightCapture() }
        if (HeightDebug.enabled()) HeightDebug.log("onWindowShown.end", this, HeightDebug.windowSnapshot(this, window?.window, inputRootRef?.get()))
        // DEBUG-only: observe first layout completion (observation only).
        if (HeightDebug.enabled() && !heightDebugGlobalLayoutRegistered) {
            heightDebugGlobalLayoutRegistered = true
            val dv = window?.window?.decorView
            dv?.viewTreeObserver?.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    if (!HeightDebug.enabled()) return
                    val h = dv.height
                    if (h > 0 && h != heightDebugLastLoggedHeight) {
                        heightDebugLastLoggedHeight = h
                        HeightDebug.log(
                            "globalLayout (height changed or first)",
                            this@LiquidGlassImeService,
                            HeightDebug.windowSnapshot(this@LiquidGlassImeService, this@LiquidGlassImeService.window?.window, inputRootRef?.get())
                        )
                    }
                }
            })
        }
        // Re-evaluate eligible image sources on every window show and refresh
        // the strip once the views exist (an early import may have finished
        // before onCreateInputView created the suggestion strip).
        maybeObserveScreenshots()
        updateSmartSuggestions()
    }

    override fun onWindowHidden() {
        isImeSessionActive = false
        super.onWindowHidden()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        dismissKeyPreview()
        HonorGlassBridge.stop()
        if (isTranslationPanelVisible) {
            finishLiveTranslation()
            liveTranslationController?.close()
            liveTranslationController = null
        }
        // Reset transient UI so a reopen always starts on the letters page.
        resetTransientInputState()
        // No background monitoring or delayed retries while the keyboard is closed.
        isImeSessionActive = false
        removeKeyboardHeightCaptureListener()
        handler.removeCallbacks(screenshotRetryShort)
        handler.removeCallbacks(screenshotRetryLong)
        screenshotObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        screenshotObserver = null
        clipboardCaptureRequestId += 1
        if (clipboardListenerRegistered) {
            runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardChangeListener) }
            clipboardListenerRegistered = false
        }
        super.onFinishInputView(finishingInput)
    }

    /**
     * Clears transient UI session state for a fresh keyboard open. Returns
     * true when a panel/layout was open and the view must be rebuilt.
     * Persistent settings and the last used language are never touched.
     */
    private fun resetTransientInputState(): Boolean {
        val hadOpenUi = isSymbolsLayout || isSymbolsSecondPage ||
            isClipboardPanelVisible || isTranslationPanelVisible ||
            isTranslationLangSheetVisible || isEmojiPanelVisible ||
            isStickerPanelVisible || isQuickSettingsVisible ||
            isVoicePanelVisible || isTextEditSheetVisible
        if (isTranslationPanelVisible) finishLiveTranslation()
        isSymbolsLayout = false
        isSymbolsSecondPage = false
        isClipboardPanelVisible = false
        clipboardPanelDeferred = false
        isTranslationPanelVisible = false
        isTranslationLangSheetVisible = false
        isEmojiPanelVisible = false
        isStickerPanelVisible = false
        isQuickSettingsVisible = false
        isVoicePanelVisible = false
        isTextEditSheetVisible = false
        isShiftActive = false
        isCapsLock = false
        resetSuggestionGestureState()
        translationInputField = null
        translationStatusView = null
        translationStatusLabel = null
        translationDraft = ""
        clipboardSearchQuery = null
        clipboardSearchField = null
        emojiSearchQuery = ""
        emojiPreviousLanguageId = null
        lastInsertedEmoji = EmojiRepeatStatePolicy.onPanelClosed()
        clipboardSearchRebuild = null
        clipboardPendingMove = null
        clipboardEditingSnippet = null
        clipboardClearArmed = false
        clipboardManageFolders = false
        clipboardAddingFolder = false
        stopInlineVoice(cancel = true)
        return hadOpenUi
    }

    /**
     * True only when the clipboard panel is requested AND an exact keyboard
     * height exists. A deferred open keeps the normal keyboard displayed.
     */
    private fun isClipboardPanelDisplayed(): Boolean =
        isClipboardPanelVisible && !clipboardPanelDeferred

    /** True when the docked normal keyboard content (not a panel) is displayed. */
    private fun isNormalKeyboardContentDisplayed(): Boolean =
        !isClipboardPanelDisplayed() && !isEmojiPanelVisible &&
            !isTranslationPanelVisible && !isTranslationLangSheetVisible &&
            !isVoicePanelVisible && !isQuickSettingsVisible &&
            !isStickerPanelVisible && !isTextEditSheetVisible

    private fun resetSuggestionGestureState() {
        suggestionScrollInProgress = false
        suggestionScrollDistancePx = 0
        suggestionScrollLastX = 0
        suggestionScrollStartX = 0
        suggestionScrollStartY = 0
        suggestionScrollVerticalDistancePx = 0
        suggestionSuppressNextClick = false
        suggestionDragOccurred = false
        suggestionMultiTouchOccurred = false
        suggestionGestureActive = false
    }

    /** Current available IME window content height in px (system bars excluded), or 0 if unknown. */
    private fun availableImeContentHeightPx(): Int {
        val imeWindow = getWindow()?.window ?: return 0
        val frame = android.graphics.Rect()
        val ok = try {
            imeWindow.decorView.getWindowVisibleDisplayFrame(frame)
            true
        } catch (t: Throwable) {
            false
        }
        return if (ok && frame.height() > 0) frame.height() else 0
    }

    /**
     * Records the measured content-height of the displayed view as the
     * keyboard height source of truth, but only while the docked normal
     * keyboard is shown. Clipboard/other panel, floating and one-handed
     * measurements never overwrite it, and the saved key-height preference is
     * never written here.
     */
    private fun recordMeasuredKeyboardHeight() {
        val displayed = inputRootRef?.get()
        // Measure the displayed keyboard content view itself (not window decor,
        // which may include window insets), falling back to the decor only when
        // no content view reference exists yet.
        val measured = when {
            displayed != null -> displayed.height
            else -> getWindow()?.window?.decorView?.height ?: 0
        }
        val recordable = KeyboardHeightPolicy.isRecordableMeasurement(
            heightPx = measured,
            normalKeyboardVisible = isNormalKeyboardContentDisplayed(),
            floating = KeyboardPrefs.isFloatingMode(this),
            oneHandActive = KeyboardPrefs.getOneHandMode(this) != OneHandModePolicy.OFF
        )
        val next = KeyboardHeightPolicy.recordKeyboardHeight(
            capturedKeyboardHeightPx,
            measured,
            recordable
        )
        if (HeightDebug.enabled()) {
            HeightDebug.log(
                "capture.execute measured=$measured recordable=$recordable next=$next",
                this,
                HeightDebug.windowSnapshot(this, getWindow()?.window, displayed)
            )
        }
        if (next != capturedKeyboardHeightPx) capturedKeyboardHeightPx = next
        // A clipboard open requested before the first valid measurement stays
        // deferred (normal keyboard visible) and opens once a height exists.
        if (recordable) maybeScheduleDeferredClipboardPanelOpen()
    }

    /**
     * Schedules at most one rebuild for a deferred clipboard open. Rebuild
     * coalescing (inputViewRebuildScheduled) and clearing the deferred flag
     * when the panel is actually built prevent repeated rebuild loops.
     */
    private fun maybeScheduleDeferredClipboardPanelOpen() {
        val resolved = KeyboardHeightPolicy.clipboardPanelHeightPx(
            capturedKeyboardHeightPx,
            availableImeContentHeightPx()
        )
        if (!ClipboardPanelPresentationPolicy.shouldScheduleDeferredOpen(
                panelRequested = isClipboardPanelVisible,
                deferred = clipboardPanelDeferred,
                rebuildScheduled = inputViewRebuildScheduled,
                resolvedPanelHeightPx = resolved
            )
        ) return
        scheduleInputViewRebuild()
    }

    /**
     * Reconciles the live clipboard panel height after a layout pass: if the
     * system laid the panel out shorter than requested, follow the real
     * clamped content height exactly.
     */
    private fun onClipboardPanelLayoutChanged(root: View) {
        if (!isClipboardPanelDisplayed()) return
        val laidOut = root.height
        if (laidOut <= 0) return
        val requested = clipboardPanelAppliedHeightPx
        if (requested <= 0) return
        val clamped = KeyboardHeightPolicy.clampedPanelHeightPx(requested, laidOut)
        if (clamped != requested) {
            clipboardPanelAppliedHeightPx = clamped
            clipboardPanelLastAvailableHeightPx = availableImeContentHeightPx()
            val lp = root.layoutParams
            lp.height = clamped
            root.layoutParams = lp
        }
    }

    /**
     * Re-evaluates the clipboard panel height when the available window bounds
     * change (orientation, insets, navigation mode, window resize) while the
     * panel is open, without rebuilding the panel.
     */
    private fun refreshClipboardPanelHeight() {
        if (!isClipboardPanelDisplayed()) return
        val available = availableImeContentHeightPx()
        if (available <= 0 || available == clipboardPanelLastAvailableHeightPx) return
        clipboardPanelLastAvailableHeightPx = available
        val target = KeyboardHeightPolicy.clipboardPanelHeightPx(
            capturedKeyboardHeightPx,
            available
        )
        if (target <= 0 || target == clipboardPanelAppliedHeightPx) return
        val root = clipboardPanelRootRef?.get() ?: return
        clipboardPanelAppliedHeightPx = target
        val lp = root.layoutParams
        lp.height = target
        root.layoutParams = lp
    }

    /**
     * Starts tracking keyboard height and keeps it fresh on every layout pass
     * (no one-shot stale capture). While the clipboard panel is open the same
     * listener follows available window-bound changes instead.
     */
    private fun requestKeyboardHeightCapture() {
        recordMeasuredKeyboardHeight()
        if (keyboardHeightCaptureListenerRegistered) return
        val dv = window?.window?.decorView ?: return
        val listener = object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (!isImeSessionActive) return
                if (isClipboardPanelDisplayed()) refreshClipboardPanelHeight()
                else recordMeasuredKeyboardHeight()
            }
        }
        keyboardHeightCaptureListenerRegistered = true
        keyboardHeightGlobalLayoutListener = listener
        runCatching { dv.viewTreeObserver.addOnGlobalLayoutListener(listener) }
    }

    private fun removeKeyboardHeightCaptureListener() {
        if (!keyboardHeightCaptureListenerRegistered) return
        keyboardHeightCaptureListenerRegistered = false
        val listener = keyboardHeightGlobalLayoutListener ?: return
        keyboardHeightGlobalLayoutListener = null
        val dv = window?.window?.decorView ?: return
        runCatching { dv.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.post {
            if (!isImeSessionActive) return@post
            if (isClipboardPanelDisplayed()) refreshClipboardPanelHeight()
            else recordMeasuredKeyboardHeight()
        }
    }

    /** Schedule a single, coalesced full-view rebuild. Returns true if a
     *  rebuild was actually scheduled (false if one is already pending or
     *  the handler is no longer able to post). */
    internal fun scheduleInputViewRebuild(): Boolean {
        if (inputViewRebuildScheduled) return false
        inputViewRebuildScheduled = true
        val posted = handler.post {
            inputViewRebuildScheduled = false
            setInputView(onCreateInputView())
        }
        if (!posted) {
            // The handler is dead (e.g. during teardown). Reset the flag so
            // a future request on a live handler is not permanently blocked.
            inputViewRebuildScheduled = false
        }
        return posted
    }

    /** Refresh letter-key case in place (without full rebuild) when shift
     *  state changes. When no letter keys are tracked (Arabic, symbols, or
     *  a panel transition) there is nothing to refresh; the view is already
     *  rebuilt on layout/mode transitions, so no full rebuild is needed here. */
    internal fun refreshLetterCase() {
        val upper = !currentLanguage.isArabic && !isSymbolsLayout &&
            (isShiftActive || isCapsLock)
        letterKeyButtons.forEach { view ->
            if (view is TextView) {
                val original = view.tag?.toString()
                if (original != null) {
                    view.text = if (upper) original.uppercase() else original
                }
            }
        }
        // Keep the shift key's own label in sync with caps-lock state.
        shiftKeyButton?.let { btn ->
            if (btn is TextView) btn.text = if (isCapsLock) "⇪" else "⇧"
        }
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onCreate() {
        super.onCreate()
        // Warm the heavy indexes BEFORE the first keystroke ever needs them
        // (typing smoothness: no lazy build on the IME main thread).
        clipboardExecutor.execute {
            runCatching {
                val prefs = getSharedPreferences(CLIPBOARD_PREFS, Context.MODE_PRIVATE)
                val entries = readClipboardEntries(prefs)
                entries.take(5).forEach { entry ->
                    clipboardTextKeyCache[entry.text] = ClipboardSuggestionPolicy.textKey(entry.text)
                }
            }
        }
        warmupExecutor.execute {
            runCatching {
                KeyboardDictionary.preload(this@LiquidGlassImeService)
                SmartSuggestionEngine.warmUp()
                PhraseStore.warmUp()
            }
            // ML Kit language packs used to download on FIRST translation
            // open → "بينزل الحزم… مرة تشتغل ومرة لا". Warm both chat pairs
            // now so translation is ready the instant he opens it.
            if (KeyboardPrefs.isTranslationEnabled(this@LiquidGlassImeService)) {
                runCatching {
                    listOf("ar" to "en", "en" to "ar").forEach { (src, tgt) ->
                        com.google.mlkit.nl.translate.Translation.getClient(
                            com.google.mlkit.nl.translate.TranslatorOptions.Builder()
                                .setSourceLanguage(src)
                                .setTargetLanguage(tgt)
                                .build()
                        ).downloadModelIfNeeded()
                    }
                }
            }
            // Never auto-delete stored clipboard images at startup: the old
            // self-heal treated mostly-flat screenshots as "stale" and removed
            // real user images. Broken tiles now show an explicit placeholder
            // instead of a blank white square (user bug E).
        }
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
    internal var isEmojiPanelVisible = false
    internal var emojiPreviousLanguageId: String? = null
    internal var lastInsertedEmoji: String? = null
    internal var selectedEmojiCategory = "الوجوه"
    internal var emojiSearchQuery: String = ""
    internal var isStickerPanelVisible = false
    internal var isQuickSettingsVisible = false
    internal var isClipboardPanelVisible = false
    /** True while a clipboard open waits for a valid keyboard height measurement. */
    internal var clipboardPanelDeferred = false
    // Clipboard panel transient UI state (inline flows — AlertDialog never
    // opens from an IME window, so search/move/edit/add all live in-panel).
    internal var clipboardSearchQuery: String? = null
    internal var clipboardSearchField: EditText? = null
    internal var clipboardSearchRebuild: Runnable? = null
    internal var clipboardPendingMove: String? = null
    internal var clipboardEditingSnippet: String? = null
    internal var clipboardClearArmed = false
    internal var clipboardSortNewest = true
    internal var clipboardManageFolders = false
    internal var clipboardAddingFolder = false
    // Clipboard suggestion chip lifecycle (review notes 2/3): a fresh copy sets
    // Active + time + image name. Consumption is key-based and persisted ONLY
    // after a successful paste or an explicit X dismiss — never while the
    // suggestion is being prepared.
    internal var clipboardChipActive = false
    internal var clipboardChipAtMs = 0L
    internal var clipboardChipImageName: String? = null
    /** Chip shown in the current strip; survives async word-suggestion updates. */
    internal var pendingClipboardChip: KeyboardSuggestion? = null
    /** Real thumbnail for the image clipboard chip (decoded off main thread). */
    internal var clipboardChipThumbnail: android.graphics.Bitmap? = null
    internal var clipboardChipThumbnailName: String? = null
    /**
     * Clipboard keys whose last attempt left text in the editor (partial/full
     * insert or unknown editor state). A full retry would duplicate text, so
     * these keys are blocked from automatic re-paste for this process.
     * Android InputConnection offers no rollback; see
     * docs/engineering/CLIPBOARD_PASTE_LIMITS.md.
     */
    private val clipboardChipRetryBlocked = LinkedHashSet<String>()
    /** Explicit X dismiss control rendered beside the clipboard chip. */
    internal var clipboardDismissView: TextView? = null
    private val IMAGE_CHIP_TEXT = ClipboardSuggestionPolicy.IMAGE_CHIP_TEXT
    private val CLIPBOARD_PREFS = "mozera_smart_clipboard"
    private val CONSUMED_CHIP_KEYS = "consumed_chip_keys"
    internal var screenshotObserver: android.database.ContentObserver? = null
    internal var translationDraft: String = ""
    internal var translationSourceLanguage: String = "auto"
    internal var translationTargetLanguage: String = "en"
    internal var translationInputField: EditText? = null
    internal var translationStatusView: TextView? = null
    internal var translationStatusLabel: TextView? = null
    internal var translationErrorNotified = false
    internal var liveTranslationController: LiveTranslationController? = null
    internal var translationInputConnection: InputConnection? = null
    internal var activeTranslator: Translator? = null
    internal var isTranslationPanelVisible = false
    internal var isTranslationLangSheetVisible = false
    internal var translationLangSheetSource = true
    internal var isVoicePanelVisible = false
    internal var isTextEditSheetVisible = false
    internal var voiceRecognitionController: VoiceRecognitionController? = null
    internal var voiceIsListening = false
    private var pendingVoiceStart = false
    internal var needsInputViewRefresh = false
    /** Coalesces duplicate rebuild requests so a single rebuild never stacks
     *  behind a previous one. Set true before posting and cleared inside the
     *  runnable; while true, further posts are skipped. */
    @Volatile private var inputViewRebuildScheduled = false
    /** Tracks letter-key buttons created during onCreateInputView so the
     *  shift auto-off path can refresh their case without rebuilding the
     *  whole keyboard view. */
    private val letterKeyButtons = mutableListOf<View>()
    private var shiftKeyButton: View? = null
    internal var voiceTranscript = ""
    internal var voiceStatus = "جاهز للاستماع"
    internal var voiceHasComposingText = false
    internal var voiceStopRequested = false
    internal var voiceInputConnection: InputConnection? = null
    internal var voiceStatusView: TextView? = null
    internal var voiceTranscriptView: TextView? = null
    internal var voiceStartButton: TextView? = null
    internal val currentLanguage: KeyboardLanguage
        get() = KeyboardLanguages.find(KeyboardPrefs.getLanguageId(this))
    private var isDeleting = false
    private var toolbarView: LinearLayout? = null
    private var suggestionStrip: LinearLayout? = null
    private var suggestionContainer: HorizontalScrollView? = null
    private val suggestionViews = mutableListOf<TextView>()
    /** Clipboard thumbnails decode off the main thread — a panel full of
     *  screenshots used to jank (and fail silently into blank tiles). */
    internal val imageExecutor = java.util.concurrent.Executors.newFixedThreadPool(2)
    /** Dedicated single lane for screenshot discovery so previews stay responsive. */
    internal val screenshotExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Screenshot").apply { isDaemon = true }
    }
    internal val screenshotDiscoveryGate = CoalescingWorkGate()
    @Volatile internal var isImeSessionActive = false
    internal val screenshotRetryShort = Runnable { if (isImeSessionActive) requestScreenshotImport() }
    internal val screenshotRetryLong = Runnable { if (isImeSessionActive) requestScreenshotImport() }
    /** Dedicated lane for startup warmup/model downloads; never image work. */
    private val warmupExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Warmup").apply { isDaemon = true }
    }
    /** Race-safe single-flight preview decode/cache orchestration (bounded caches). */
    internal val clipboardPreviewOrchestrator: PreviewDecodeOrchestrator<android.graphics.Bitmap> by lazy {
        PreviewDecodeOrchestrator(
            executor = { task -> imageExecutor.execute(task) },
            probe = { name ->
                val file = File(File(filesDir, "clipboard-images"), name)
                val exists = file.isFile
                PreviewFileIdentity(
                    exists = exists,
                    sizeBytes = if (exists) file.length() else 0L,
                    lastModifiedMs = if (exists) file.lastModified() else 0L
                )
            },
            decoder = { name, edge ->
                decodeValidatedClipboardPreview(File(File(filesDir, "clipboard-images"), name), edge)
            },
            releaser = { bitmap ->
                if (!bitmap.isRecycled) runCatching { bitmap.recycle() }
            },
            isUsable = { bitmap -> ClipboardThumbnailDecodePolicy.isValid(bitmap) },
            deliver = { action -> handler.post(action) }
        )
    }
    /** File names of clipboard images currently being inserted (duplicate guard). */
    internal val clipboardImageInserting = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** Last accepted insertion time per image for accidental double-tap protection. */
    internal val clipboardImageLastInsertMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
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

    private val extraSymbolRows = KeyboardSymbolLayouts.secondary
    private var isSymbolsSecondPage = false

    override fun onCreateInputView(): View {
        if (HeightDebug.enabled()) HeightDebug.log("onCreateInputView.begin", this)
        suggestionViews.clear()
        letterKeyButtons.clear()
        shiftKeyButton = null
        lastRenderedSuggestions = emptyList()
        suggestionStripWidthPx = 0
        lastRenderedStripWidthPx = -1
        // Emoji repeat state lives only inside an open emoji panel session.
        // Ordinary rebuilds while the panel is visible keep the current emoji.
        if (!isEmojiPanelVisible) {
            emojiPreviousLanguageId = null
            lastInsertedEmoji = EmojiRepeatStatePolicy.onPanelClosed()
        } else {
            lastInsertedEmoji = EmojiRepeatStatePolicy.onPanelRebuilt(lastInsertedEmoji)
        }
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

        // Clipboard panel height: exact measured height of the docked normal
        // keyboard, clamped only to the real available IME content bounds.
        // Never estimated from dp and never derived from panel content.
        // Emoji keeps using the stored keyboard height as before.
        val requestedClipboardHeightPx = if (isClipboardPanelVisible) {
            KeyboardHeightPolicy.clipboardPanelHeightPx(
                capturedKeyboardHeightPx,
                availableImeContentHeightPx()
            )
        } else 0
        // Without an exact keyboard height the clipboard panel is never shown
        // content-sized: the open is deferred and the normal keyboard stays.
        clipboardPanelDeferred = isClipboardPanelVisible &&
            ClipboardPanelPresentationPolicy.decide(requestedClipboardHeightPx) ==
            ClipboardPanelPresentation.KEEP_KEYBOARD
        val showingClipboardPanel = isClipboardPanelVisible && !clipboardPanelDeferred
        val clipboardPanelHeightPx = if (showingClipboardPanel) requestedClipboardHeightPx else 0
        clipboardPanelAppliedHeightPx = clipboardPanelHeightPx
        clipboardPanelLastAvailableHeightPx = if (showingClipboardPanel) {
            availableImeContentHeightPx()
        } else 0
        val fixedHeightPx = when {
            showingClipboardPanel -> clipboardPanelHeightPx
            isEmojiPanelVisible && capturedKeyboardHeightPx > 0 -> capturedKeyboardHeightPx
            else -> 0
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (fixedHeightPx > 0) {
                    fixedHeightPx
                } else {
                    ViewGroup.LayoutParams.WRAP_CONTENT
                }
            )
            if (fixedHeightPx > 0) {
                setPadding(0, 0, 0, 0)
            } else {
                setPadding(dp(6), dp(6), dp(6), dp(8))
            }
            // Honor liquid glass: the HnLiquidGlassMaterial on this root IS
            // the surface (real backdrop refraction through layerBackdrop) —
            // keep the window clear so the material shows instead of being
            // painted over by flat glass (user feedback: "no liquid glass").
            background = if (HonorGlassBridge.isAvailable()) ColorDrawable(Color.TRANSPARENT)
            else glassKeyboardSurface()
            elevation = dp(8).toFloat()
        }

        if (HeightDebug.enabled()) HeightDebug.log("onCreateInputView.rootSetup", this, "rootHeight=${root.height} measuredHeight=${root.measuredHeight} padding=(${root.paddingLeft},${root.paddingTop},${root.paddingRight},${root.paddingBottom})")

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
        val suggestionScroll = SuggestionStripScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            clipChildren = false
            visibility = View.GONE
        }
        val suggestions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipToPadding = false
            clipChildren = false
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        // Explicit X to hide the clipboard suggestion (review note 3). Lives
        // next to the first slot and is visible only with a clipboard chip.
        val dismissChip = makeActionButton("✕") { dismissClipboardSuggestion() }.apply {
            visibility = View.GONE
            textSize = 12f
            contentDescription = "إخفاء اقتراح الحافظة"
            setPadding(dp(8), dp(7), dp(8), dp(7))
            maxLines = 1
            includeFontPadding = false
            gravity = Gravity.CENTER
        }
        suggestions.addView(
            dismissChip,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).apply { leftMargin = dp(2); rightMargin = dp(2) }
        )
        clipboardDismissView = dismissChip
        repeat(8) {
            val chip = makeActionButton("") { }
            chip.visibility = View.GONE
            // Real glass pill for the suggestion chip: a layered gradient on
            // every device plus the Honor liquid-glass material (refraction)
            // on MagicOS. The fill is visible enough that the chip never reads
            // as plain text on a transparent strip.
            chip.background = if (HonorGlassBridge.isAvailable()) {
                android.graphics.drawable.StateListDrawable().apply {
                    val radius = dp(16).toFloat()
                    val normal = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = radius
                        setColor(android.graphics.Color.argb(0x18, 0xFF, 0xFF, 0xFF))
                        setStroke(dp(1), android.graphics.Color.argb(0x44, 0xFF, 0xFF, 0xFF))
                    }
                    val pressed = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = radius
                        setColor(android.graphics.Color.argb(0x34, 0xFF, 0xFF, 0xFF))
                        setStroke(dp(1), android.graphics.Color.argb(0x78, 0xFF, 0xFF, 0xFF))
                    }
                    addState(intArrayOf(android.R.attr.state_pressed), pressed)
                    addState(intArrayOf(), normal)
                }
            } else {
                GlassMaterial.surfaceStateDrawable(this@LiquidGlassImeService, 16, true)
            }
            HonorGlassBridge.applyKeyMaterial(chip, 16)
            chip.elevation = dp(2).toFloat()
            chip.textSize = 15.5f
            chip.setTextColor(getColor(R.color.mozera_text_primary))
            chip.setPadding(dp(12), dp(8), dp(12), dp(8))
            // One line, ellipsized, tall enough box — the strip must never
            // clip glyphs again ("نصه بس اللي ظاهر").
            chip.maxLines = 1
            chip.ellipsize = android.text.TextUtils.TruncateAt.END
            chip.includeFontPadding = false
            chip.gravity = Gravity.CENTER
            suggestions.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)).apply { leftMargin = dp(3); rightMargin = dp(3) })
            suggestionViews.add(chip)
        }
        suggestionScroll.addView(suggestions)
        suggestionStrip = suggestions
        suggestionContainer = suggestionScroll
        // Track horizontal drags so a scroll that ends over a chip cannot be
        // mistaken for a tap (accidental suggestion selection). State is keyed
        // to the initial down position (displacement, not total travel) and is
        // reset on every new gesture, cancel, pointer change and rebuild.
        suggestionTouchSlopPx = android.view.ViewConfiguration.get(this@LiquidGlassImeService).scaledTouchSlop
        resetSuggestionGestureState()
        // Observe the full touch stream through the view's dispatchTouchEvent so
        // the original DOWN is never missed, even when a child chip consumes it.
        suggestionScroll.slopPx = suggestionTouchSlopPx
        suggestionScroll.gestureCallback = object : SuggestionStripScrollView.SuggestionGestureCallback {
            override fun onDown(x: Int, y: Int) {
                resetSuggestionGestureState()
                suggestionGestureActive = true
                suggestionScrollStartX = x
                suggestionScrollStartY = y
                suggestionScrollLastX = x
            }
            override fun onMove(dx: Int, dy: Int, dragOccurred: Boolean) {
                suggestionScrollDistancePx = kotlin.math.abs(dx)
                suggestionScrollVerticalDistancePx = kotlin.math.abs(dy)
                suggestionScrollLastX = suggestionScrollStartX + dx
                if (dragOccurred) {
                    suggestionScrollInProgress = true
                    suggestionSuppressNextClick = true
                    suggestionDragOccurred = true
                }
            }
            override fun onMultiTouch() {
                suggestionMultiTouchOccurred = true
                suggestionScrollInProgress = true
                suggestionSuppressNextClick = true
                suggestionDragOccurred = true
            }
            override fun onRebase(x: Int, y: Int, dragOccurred: Boolean) {
                suggestionScrollStartX = x
                suggestionScrollStartY = y
                suggestionScrollLastX = x
                if (dragOccurred) {
                    suggestionScrollInProgress = true
                    suggestionSuppressNextClick = true
                    suggestionDragOccurred = true
                }
            }
            override fun onUp(x: Int, y: Int, dragOccurred: Boolean) {
                val dx = x - suggestionScrollStartX
                val dy = y - suggestionScrollStartY
                val wasDrag = dragOccurred || suggestionDragOccurred ||
                    SuggestionTouchPolicy.shouldSuppressClick(dx, dy, suggestionTouchSlopPx)
                if (wasDrag) {
                    suggestionScrollInProgress = true
                    suggestionSuppressNextClick = true
                    suggestionDragOccurred = true
                    suggestionScrollDistancePx = kotlin.math.abs(dx).coerceAtLeast(suggestionScrollDistancePx)
                    suggestionScrollVerticalDistancePx = kotlin.math.abs(dy).coerceAtLeast(suggestionScrollVerticalDistancePx)
                } else {
                    suggestionScrollInProgress = false
                    suggestionSuppressNextClick = false
                    suggestionDragOccurred = false
                    suggestionScrollDistancePx = 0
                    suggestionScrollVerticalDistancePx = 0
                }
                suggestionGestureActive = false
                // Apply any suggestion update that was deferred during the gesture.
                val pending = pendingSuggestions
                if (pending != null) {
                    pendingSuggestions = null
                    handler.post { renderSuggestions(pending) }
                }
            }
            override fun onCancel() {
                resetSuggestionGestureState()
                suggestionGestureActive = false
                val pending = pendingSuggestions
                if (pending != null) {
                    pendingSuggestions = null
                    handler.post { renderSuggestions(pending) }
                }
            }
        }
        // Measured strip width arrives after the first layout pass. Re-render
        // once with the real width (no per-keystroke estimate or layout loop).
        suggestionScroll.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = (right - left).coerceAtLeast(0)
            if (width > 0 && width != suggestionStripWidthPx) {
                suggestionStripWidthPx = width
                renderSuggestions(lastRenderedSuggestions)
            }
        }
        // BACK inside the toolbar — his explicit position ("تحط لي الاقتراحات
        // في النص ما بين شريط التول بار"). A separate row changed the keyboard
        // height on every panel toggle → the up/down jumping + translation
        // flicker he reported. The bar height is fixed → zero movement.
        topBar.addView(suggestionScroll, LinearLayout.LayoutParams(0, dp(50), 1f).apply {
            leftMargin = dp(4)
            rightMargin = dp(4)
        })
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
        if (!showingClipboardPanel) {
            if (isTranslationLangSheetVisible) {
                root.addView(createTranslationLanguageSheet())
            } else if (isTranslationPanelVisible) {
                root.addView(createTranslationPanel())
            }
            root.addView(topBar)
        }

        if (isTextEditSheetVisible && !showingClipboardPanel &&
            !isTranslationPanelVisible && !isTranslationLangSheetVisible &&
            !isQuickSettingsVisible && !isVoicePanelVisible &&
            !isEmojiPanelVisible && !isStickerPanelVisible
        ) {
            root.addView(createTextEditSheet())
        }

        if (isQuickSettingsVisible && !showingClipboardPanel) {
            root.addView(createQuickSettingsPanel())
        }
        if (showingClipboardPanel) {
            // The clipboard panel replaces the whole keyboard (Gboard-style)
            // and exists only when an exact measured keyboard height is
            // available: the root is locked to that exact px height (see
            // above) and weight=1f makes the panel fill it without resizing
            // the IME window. There is deliberately no WRAP_CONTENT fallback;
            // a deferred open keeps the normal keyboard until a height exists.
            root.addView(
                createClipboardPanel(),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
            )
        }
        if (!showingClipboardPanel) {
            if (isVoicePanelVisible) {
                root.addView(createVoicePanel())
            }
            if (isEmojiPanelVisible) {
                // The emoji panel keeps the top bar and fills the remaining
                // keyboard area. When a captured height is available the root
                // is locked to that height and weight=1f distributes the
                // leftover space after the top bar, so the IME window does not
                // resize. Inside, the grid uses weight=1f (targetHeightPx > 0)
                // to fill the leftover after heading/category/footer. Before
                // the first measurement fall back to WRAP_CONTENT and dp(224).
                if (capturedKeyboardHeightPx > 0) {
                    root.addView(
                        createEmojiPanel(capturedKeyboardHeightPx),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                        )
                    )
                } else {
                    root.addView(
                        createEmojiPanel(0),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                }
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
            if (isSymbolsSecondPage) extraSymbolRows
            else KeyboardSymbolLayouts.primaryFor(currentLanguage.isArabic)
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
                val shiftKey = makeUtilityKey(if (isCapsLock) "⇪" else "⇧") {
                    if (isShiftActive) {
                        isCapsLock = !isCapsLock
                        isShiftActive = isCapsLock
                    } else {
                        isShiftActive = true
                    }
                    // Refresh labels in place instead of rebuilding the whole
                    // keyboard view.
                    refreshLetterCase()
                }
                shiftKeyButton = shiftKey
                rowLayout.addView(shiftKey, weightedKey(KeyboardLayoutPolicy.SHIFT_WEIGHT))
            }

            val visualKeys = KeyboardLanguages.visualKeysForDisplay(currentLanguage, rowIndex, row)
            visualKeys.forEach { key ->
                val label = if (!currentLanguage.isArabic && !isSymbolsLayout && (isShiftActive || isCapsLock)) {
                    key.uppercase()
                } else key
                val btn = makeKeyButton(label) {
                    // Compute label at tap time so shift auto-off is reflected.
                    val tapLabel = if (!currentLanguage.isArabic && !isSymbolsLayout &&
                            (isShiftActive || isCapsLock)) key.uppercase() else key
                    commitKeyboardText(tapLabel)
                    if (isShiftActive && !isCapsLock && !currentLanguage.isArabic) {
                        isShiftActive = false
                        refreshLetterCase()
                    }
                }
                // Track letter keys so shift auto-off can refresh their case
                // without rebuilding the whole keyboard view.
                if (!currentLanguage.isArabic && !isSymbolsLayout) {
                    btn.tag = key
                    letterKeyButtons.add(btn)
                }
                rowLayout.addView(btn, weightedKey(1f))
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

        if (!isEmojiPanelVisible && !showingClipboardPanel) root.addView(keysContainer)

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
            // Gboard-exact, crash-proof: newline is a TEXT commit (never key
            // injection — injected ENTER made WhatsApp close the keyboard),
            // editor actions run first and fall back to newline if refused.
            runCatching {
                val ic = currentInputConnection ?: return@runCatching
                val info = currentInputEditorInfo
                val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: 0
                val multiline = ((info?.inputType ?: 0) and
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                // Multiline fields (WhatsApp chat) ALWAYS get a text newline —
                // never an editor action, never key injection.
                if (multiline || action == EditorInfo.IME_ACTION_NONE ||
                    action == EditorInfo.IME_ACTION_UNSPECIFIED
                ) {
                    ic.commitText("\n", 1)
                } else if (ic.performEditorAction(action) != true) {
                    ic.commitText("\n", 1)
                }
            }.onFailure {
                runCatching { currentInputConnection?.commitText("\n", 1) }
            }
        }.apply {
            textSize = 23f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.mozera_text_primary))
            includeFontPadding = false
            gravity = Gravity.CENTER
            // One identity with every other key — never a wine slab
            // (v25 audit: the last wine leftover in the whole keyboard).
            background = if (HonorGlassBridge.isAvailable()) clearGlassKeyDrawable(false)
                else glassKeyDrawable(false, false)
            elevation = dp(1).toFloat()
            HonorGlassBridge.applyKeyMaterial(this, 14)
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
                openEmojiPanel()
            }
        ).apply { contentDescription = "فاصلة — مطولاً لإيموجي"; textSize = 18f }
        // Gboard #9: the emoji mark is drawn ON the comma key itself — small
        // emoji on top, the comma below it (long-press still opens emoji).
        commaEmojiButton.text = android.text.SpannableStringBuilder(
            "\u263A\n" + KeyboardLayoutPolicy.commaKeyLabel(currentLanguage.isArabic)
        ).apply {
            setSpan(
                android.text.style.RelativeSizeSpan(0.58f), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        commaEmojiButton.setLineSpacing(dp(1).toFloat(), 1f)
        val periodButton = makeKeyButton(".") {
            commitKeyboardText(".")
        }.apply { contentDescription = "نقطة"; textSize = 18f }
        // Comfortable gaps: every key keeps a >=32dp touch width with clear
        // space between neighbours, and Space keeps the largest share.
        bottomRow.addView(symbolsButton, LinearLayout.LayoutParams(dp(50), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(2); rightMargin = dp(2) })
        bottomRow.addView(commaEmojiButton, LinearLayout.LayoutParams(dp(38), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(2); rightMargin = dp(2) })
        bottomRow.addView(languageButton, LinearLayout.LayoutParams(dp(38), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(2); rightMargin = dp(2) })
        bottomRow.addView(spaceBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3.4f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        bottomRow.addView(periodButton, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(2); rightMargin = dp(2) })
        bottomRow.addView(
            enterBtn,
            LinearLayout.LayoutParams(dp(KeyboardLayoutPolicy.ENTER_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = dp(KeyboardLayoutPolicy.ENTER_GAP_DP)
            }
        )
        if (!isEmojiPanelVisible && !showingClipboardPanel) root.addView(bottomRow)
        if (KeyboardPrefs.isFloatingMode(this) && !showingClipboardPanel) {
            root.addView(createFloatingBottomBar())
        }
        updateSmartSuggestions()

        // Capture the keyboard's actual available height once, after the
        // first layout pass. This value is used by the clipboard panel and
        // emoji panel so they fill the same area without resizing the IME
        // window.
        if (HeightDebug.enabled()) HeightDebug.log("onCreateInputView.scheduleCapture (site=onCreateInputView)", this)
        handler.post { requestKeyboardHeightCapture() }

        // One-handed dock (repair group 4): shrink the keyboard to a screen
        // side with a chevron to restore full width — Gboard-style.
        val oneHandMode = KeyboardPrefs.getOneHandMode(this)
        if (oneHandMode == OneHandModePolicy.OFF || KeyboardPrefs.isFloatingMode(this) ||
            showingClipboardPanel
        ) {
            if (HeightDebug.enabled()) HeightDebug.log("onCreateInputView.return (oneHandOff/float/clipboard)", this, HeightDebug.windowSnapshot(this, window?.window, root))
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
        if (HeightDebug.enabled()) HeightDebug.log("onCreateInputView.return (oneHandDocked)", this, HeightDebug.windowSnapshot(this, window?.window, wrapper))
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
        clipboardPanelRootRef = if (isClipboardPanelDisplayed()) java.lang.ref.WeakReference(v) else null
        // Keep the keyboard height fresh on every layout pass of the displayed
        // content; the clipboard panel follows real window clamps instead.
        v.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val widthChanged = (right - left) != (oldRight - oldLeft)
            val heightChanged = (bottom - top) != (oldBottom - oldTop)
            if (widthChanged || heightChanged) {
                if (isClipboardPanelDisplayed()) onClipboardPanelLayoutChanged(v)
                else recordMeasuredKeyboardHeight()
            }
        }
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
        val learningOrigin = when {
            clipboardPasteInProgress -> LearningOrigin.CLIPBOARD_PASTE
            systemPasteInProgress -> LearningOrigin.SYSTEM_PASTE
            voiceInsertInProgress -> LearningOrigin.VOICE
            else -> LearningOrigin.TYPED
        }
        if (newSelStart > oldSelStart && !isSensitiveEditor()) {
            val learnWords = KeyboardPrefs.isPersonalLearningEnabled(this)
            val learnPersonalData = KeyboardPrefs.isPersonalDataLearningEnabled(this)
            if (learnWords || learnPersonalData) {
                val before = currentInputConnection?.getTextBeforeCursor(160, 0)?.toString().orEmpty()
                val boundary = before.lastOrNull()
                if (boundary != null && (boundary.isWhitespace() || boundary in ".,;:!?؟،")) {
                    val editorInfoSnapshot = currentInputEditorInfo
                    val originSnapshot = learningOrigin
                    learningExecutor.execute {
                        runCatching {
                        PersonalLexiconPolicy.completedToken(before)?.let { token ->
                            val tokenCategory = PersonalLexiconPolicy.classify(token, learnPersonalData, learnWords)
                            if (tokenCategory != null) {
                                val category = when (tokenCategory) {
                                    PersonalEntryKind.EMAIL -> LearningCategory.EMAIL
                                    PersonalEntryKind.PHONE -> LearningCategory.PHONE
                                    PersonalEntryKind.WORD -> LearningCategory.WORD
                                }
                                if (LearningEligibilityPolicy.canLearn(
                                        editorInfo = editorInfoSnapshot,
                                        masterEnabled = learnWords,
                                        personalDataEnabled = learnPersonalData,
                                        origin = originSnapshot,
                                        category = category
                                    )
                                ) {
                                    PersonalLexiconStore.learnCompletedToken(
                                        this@LiquidGlassImeService,
                                        token,
                                        allowPersonalData = learnPersonalData,
                                        allowWords = learnWords
                                    )
                                }
                            }
                            if (learnWords && LearningEligibilityPolicy.canLearn(
                                                                        editorInfo = editorInfoSnapshot,
                                    masterEnabled = learnWords,
                                        personalDataEnabled = learnPersonalData,
                                        origin = originSnapshot,
                                        category = LearningCategory.PHRASE
                                )
                            ) {
                                // Multi-word names/expressions (e.g. «محمد عبد الرحيم»)
                                // are learned as one unit after one valid use.
                                PersonalLexiconPolicy.completedPhrase(before)?.let { phrase ->
                                    PersonalLexiconStore.learnCompletedPhrase(this@LiquidGlassImeService, phrase, allowWords = true)
                                }
                            }
                            if (learnWords) {
                                val prevWord = before.dropLast(token.length).trimEnd()
                                    .split(whitespacePattern).lastOrNull()
                                if (prevWord != null && LearningEligibilityPolicy.canLearn(
                                        editorInfo = editorInfoSnapshot,
                                        masterEnabled = learnWords,
                                        personalDataEnabled = learnPersonalData,
                                        origin = originSnapshot,
                                        category = LearningCategory.NEXT_WORD
                                    )
                                ) {
                                    NextWordStore.learn(this@LiquidGlassImeService, prevWord, token)
                                }
                            }
                        }
                    }
                    }  // close learningExecutor.execute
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
                    if (isInputViewShown) applyLanguageSwitch(targetId)
                    else KeyboardPrefs.setLanguageId(this, targetId)
                }
            }
            .addOnFailureListener {
                // Language detection is optional; typing must remain unaffected on failure.
            }
    }

    internal fun isPasswordField(): Boolean {
        val editor = currentInputEditorInfo ?: return false
        val variation = editor.inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    internal fun isSensitiveEditor(): Boolean {
        val editor = currentInputEditorInfo ?: return true
        val noPersonalizedLearning =
            editor.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return isPasswordField() || noPersonalizedLearning
    }

    private var suggestionsDebouncePending = false

    /** Undo stack for automatic corrections (user bug B). Main thread only. */
    private val correctionHistory = CorrectionHistory()
    @Volatile private var clipboardPasteInProgress = false
    @Volatile private var systemPasteInProgress = false
    @Volatile internal var voiceInsertInProgress = false
    /** Correction math never blocks the space key (user bug A). */
    private val correctionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Autocorrect").apply { isDaemon = true }
    }
    /** Personal-learning writes never block the IME main thread. */
    private val learningExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Learning").apply { isDaemon = true }
    }
    /** Suggestion ranking/prediction never blocks key input (user bug A). */
    private val suggestionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Suggestions").apply { isDaemon = true }
    }
    private var correctionRequestId = 0
    /** Precomputed corrections for the word being typed (main-thread map). */
    private val correctionPrefetch = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val correctionPrefetchInFlight: MutableSet<String> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val activeWordBuffer = StringBuilder()

    private fun correctionCacheKey(word: String, isArabic: Boolean): String =
        (if (isArabic) "ar:" else "en:") + word

    /**
     * Computes the correction for the word being typed on the autocorrect
     * executor. On Space the result is already cached, so the word+boundary
     * are committed together and never get rewritten later (the old async
     * delete+recommit after Space could be reverted by the target app).
     */
    private fun prefetchCorrection(word: String) {
        if (word.length < 3) return
        if (isAutocorrectExcludedEditor() || !KeyboardPrefs.isAutocorrectEnabled(this)) return
        if (word.any { it.isDigit() || it in "@._%+'-/" }) return
        val isArabic = currentLanguage.isArabic
        val key = correctionCacheKey(word, isArabic)
        if (correctionPrefetch.containsKey(key) || !correctionPrefetchInFlight.add(key)) return
        val appContext = applicationContext
        correctionExecutor.execute {
            runCatching {
                // Do NOT cache when the dictionary is not ready yet: otherwise a
                // transient not-ready state would permanently disable autocorrect
                // for this word. Leave the key uncached so a later prefetch
                // (after warmup) can compute it.
                if (!AutocorrectCommitPolicy.shouldCachePrefetch(KeyboardDictionary.isReady(isArabic))) {
                    correctionPrefetchInFlight.remove(key)
                    return@runCatching
                }
                val learned = PersonalLexiconStore.wordCandidatesNear(appContext, word)
                val corrected = KeyboardDictionary.correctCached(word, isArabic, learned).orEmpty()
                if (correctionPrefetch.size > 512) correctionPrefetch.clear()
                correctionPrefetch[key] = corrected
            }
            correctionPrefetchInFlight.remove(key)
        }
    }

    private val wordAtEndPattern = Regex("[\\p{L}\\p{M}\\p{N}._%+'@-]+$")
    private val whitespacePattern = Regex("\\s+")

    /**
     * Coalesce suggestion refreshes: fast typing fires this on every commit
     * and the synchronous prefix pass + IPC caused visible lag (user
     * feedback 2026-12-23: "the space key hangs / typing feels broken").
     * One delayed run per burst keeps the strip fresh without blocking keys.
     */
    internal fun updateSmartSuggestions() {
        if (suggestionsDebouncePending) return
        suggestionsDebouncePending = true
        handler.postDelayed({
            suggestionsDebouncePending = false
            updateSmartSuggestionsNow()
        }, 45)
    }

    private fun updateSmartSuggestionsNow() {
        val strip = suggestionStrip ?: return
        suggestionRequestId += 1
        val requestId = suggestionRequestId
        val editor = currentInputEditorInfo
        val isSensitive = isSensitiveEditor()
        val translationEditor = translationInputField?.takeIf { isTranslationPanelVisible }
        val before = if (isSensitive) null else if (translationEditor != null) {
            translationEditor.text?.toString()
        } else currentInputConnection?.getTextBeforeCursor(100, 0)?.toString()
        // Sensitive fields, disabled suggestions and unreadable editor state
        // hide everything, including the clipboard chip. A BLANK field is
        // NOT hidden: copied text/image paste is most useful there.
        if (isSensitive || !KeyboardPrefs.isShowSuggestionsEnabled(this) || before == null) {
            pendingClipboardChip = null
            clipboardChipThumbnail = null
            renderSuggestions(emptyList())
            return
        }
        // Gboard hides the strip on emoji/voice/quick/clipboard surfaces.
        if (isEmojiPanelVisible || isVoicePanelVisible || isQuickSettingsVisible ||
            isClipboardPanelDisplayed()
        ) {
            pendingClipboardChip = null
            clipboardChipThumbnail = null
            renderSuggestions(emptyList())
            return
        }
        // Empty field (review fix 2): show the clipboard chip alone. Word
        // suggestions need text, so no background work is scheduled.
        if (before.isEmpty()) {
            pendingClipboardChip = currentClipboardSuggestion("")
            renderSuggestions(composeStrip(emptyList()))
            return
        }

        val prefix = SmartSuggestionEngine.lastWordPrefix(before)
        val wordHasArabic = prefix.any { it in '؀'..'ۿ' }
        val wordHasLatin = prefix.any { it in 'a'..'z' || it in 'A'..'Z' }
        val isArabic = when {
            wordHasArabic && !wordHasLatin -> true
            wordHasLatin && !wordHasArabic -> false
            else -> currentLanguage.isArabic
        }
        val lastWord = before.trim().split(whitespacePattern).lastOrNull().orEmpty()
        val lastWordLatin = lastWord.any { it in 'a'..'z' || it in 'A'..'Z' }
        val lastWordArabic = lastWord.any { it in '؀'..'ۿ' }
        val contextForeign = prefix.isEmpty() &&
            ((currentLanguage.isArabic && lastWordLatin) || (!currentLanguage.isArabic && lastWordArabic))
        val afterSpace = before.lastOrNull()?.isWhitespace() == true

        // The clipboard chip is ALWAYS the first slot and is computed WITHOUT
        // changing its lifecycle state (review note 2). It is merged again on
        // every render so async word suggestions never hide it (review note 1).
        pendingClipboardChip = currentClipboardSuggestion(before)

        // Everything below is pure/offline work. It runs on a background
        // executor so key input and the space key never wait for suggestion
        // ranking, phrase matching or correction candidates (user bug A).
        val appContext = applicationContext
        suggestionExecutor.execute {
            val immediate = runCatching {
                computeImmediateSuggestions(appContext, before, isArabic, afterSpace)
            }.getOrDefault(emptyList())
            handler.post {
                if (requestId != suggestionRequestId) return@post
                renderSuggestions(composeStrip(immediate))
            }

            // Dictionary indexing remains off the IME main thread. Personal
            // completions are prepended so frequently used user terms rank first.
            if (!contextForeign && prefix.isNotEmpty() && !afterSpace) {
                KeyboardDictionary.completionsAsync(appContext, prefix, isArabic) { candidates ->
                    suggestionExecutor.execute {
                        val latest = if (requestId != suggestionRequestId) null else before
                        if (latest == null) return@execute
                        val merged = runCatching {
                            val personal = PersonalLexiconStore.completionsForContext(appContext, before)
                                .map { it.first }
                            (personal + candidates).distinct()
                        }.getOrDefault(candidates)
                        val suggestions = runCatching {
                            SmartSuggestionEngine.suggest(before, isArabic, merged)
                        }.getOrDefault(emptyList())
                        handler.post {
                            if (requestId != suggestionRequestId) return@post
                            val latestText = if (isTranslationPanelVisible) {
                                translationInputField?.text?.toString()
                            } else currentInputConnection?.getTextBeforeCursor(100, 0)?.toString()
                            if (latestText != before) return@post
                            // Late dictionary results keep the clipboard chip.
                            renderSuggestions(composeStrip(suggestions))
                        }
                    }
                }
            }
        }
    }

    /** Pure/offline suggestion assembly — safe to run off the main thread. */
    private fun computeImmediateSuggestions(
        appContext: Context,
        before: String,
        isArabic: Boolean,
        afterSpace: Boolean
    ): List<KeyboardSuggestion> {
        if (afterSpace) {
            val lastWord = before.trim().split(whitespacePattern).lastOrNull().orEmpty()
            val learned = runCatching {
                NextWordStore.next(appContext, lastWord)
            }.getOrDefault(emptyList())
            val base = runCatching {
                SmartSuggestionEngine.suggest(before, isArabic, emptyList())
            }.getOrDefault(emptyList())
            val merged = (base + learned.map { KeyboardSuggestion(it, 0) })
                .distinctBy { it.text }
            // NEVER blank after a space: fall back to high-frequency continuations.
            if (merged.isNotEmpty()) return merged.take(4)
            return (if (isArabic) {
                listOf("اللي", "في", "من", "على", "تمام", "بس", "لو", "حتى")
            } else {
                listOf("the", "to", "and", "you", "a", "in", "of", "for")
            }).map { KeyboardSuggestion(it, 0) }
        }
        val personal = runCatching {
            PersonalLexiconStore.completionsForContext(appContext, before)
        }.getOrDefault(emptyList())
        val personalValues = personal.map { it.first }
        val engine = runCatching {
            SmartSuggestionEngine.suggest(before, isArabic, personalValues)
        }.getOrDefault(emptyList())
        // Learned personal words/names rank first, then the engine's strip.
        val result = ArrayList<KeyboardSuggestion>(5)
        personal.forEach { (value, replace) ->
            if (result.none { KeyboardTextNormalizer.normalize(it.text) == KeyboardTextNormalizer.normalize(value) }) {
                result.add(KeyboardSuggestion(value, replace))
            }
        }
        engine.forEach { suggestion ->
            if (result.none { it.text == suggestion.text } && result.size < 4) result.add(suggestion)
        }
        return result.take(4)
    }

    /**
     * Current clipboard chip candidate (text OR image) with a short preview.
     * PURE read: it never marks the chip consumed — that happens only after a
     * verified paste or an explicit X dismiss (review notes 2/3).
     */
    private fun currentClipboardSuggestion(before: String): KeyboardSuggestion? {
        if (!KeyboardPrefs.isSmartClipboardEnabled(this)) return null
        if (!clipboardChipActive) return null
        val now = android.os.SystemClock.elapsedRealtime()
        val withinWindow = ClipboardSuggestionPolicy.withinWindow(clipboardChipAtMs, now)
        val consumed = consumedClipboardKeys()
        val imageName = clipboardChipImageName
        if (imageName != null) {
            val key = ClipboardSuggestionPolicy.imageKey(imageName)
            if (!ClipboardSuggestionPolicy.shouldOffer(
                    key, consumed, smartClipboardEnabled = true,
                    active = clipboardChipActive, withinWindow = withinWindow
                )
            ) return null
            val file = File(File(filesDir, "clipboard-images"), imageName)
            if (!file.isFile || file.length() <= 0L) return null
            val cachedThumb = cachedClipboardPreview(file)
            if (ClipboardThumbnailDecodePolicy.isValid(cachedThumb) && cachedThumb != null) {
                clipboardChipThumbnail = cachedThumb
                clipboardChipThumbnailName = imageName
            } else {
                val previewState = clipboardPreviewState(file)
                if (!ClipboardImagePreviewPolicy.canRequestPreview(previewState)) {
                    if (clipboardChipThumbnailName == imageName) {
                        clipboardChipThumbnail = null
                        clipboardChipThumbnailName = null
                    }
                    return null
                }
                // No text placeholder: the image chip appears only after a real
                // validated preview decodes. Failures are cached and suppress it.
                requestClipboardPreview(file) { bitmap ->
                    if (clipboardChipImageName != imageName) return@requestClipboardPreview
                    if (ClipboardThumbnailDecodePolicy.isValid(bitmap) && bitmap != null) {
                        clipboardChipThumbnail = bitmap
                        clipboardChipThumbnailName = imageName
                    } else if (clipboardChipThumbnailName == imageName) {
                        clipboardChipThumbnail = null
                        clipboardChipThumbnailName = null
                    }
                    updateSmartSuggestions()
                }
                return null
            }
            return KeyboardSuggestion(
                text = ClipboardSuggestionPolicy.imageChipLabel(true),
                replaceLength = 0,
                clipboardKey = key,
                clipboardImageName = imageName
            )
        }
        val prefs = getSharedPreferences(CLIPBOARD_PREFS, MODE_PRIVATE)
        val latest = readClipboardEntries(prefs)
            .map { it.text }
            .firstOrNull { it.isNotBlank() && !before.trimEnd().endsWith(it.take(20)) }
            ?: return null
        val key = clipboardTextKeyCache[latest] ?: ClipboardSuggestionPolicy.textKey(latest)
        if (!ClipboardSuggestionPolicy.shouldOffer(
                key, consumed, smartClipboardEnabled = true,
                active = clipboardChipActive, withinWindow = withinWindow
            )
        ) return null
        // replaceLength 0: the chip inserts the snippet without deleting text.
        return KeyboardSuggestion(
            text = ClipboardSuggestionPolicy.previewText(latest),
            replaceLength = 0,
            clipboardKey = key,
            clipboardPayload = latest
        )
    }

    internal fun consumedClipboardKeys(): Set<String> =
        getSharedPreferences(CLIPBOARD_PREFS, MODE_PRIVATE)
            .getStringSet(CONSUMED_CHIP_KEYS, emptySet()) ?: emptySet()

    /** Marks one clipboard chip as consumed/hidden (persisted across restarts). */
    internal fun markClipboardSuggestionConsumed(key: String) {
        val prefs = getSharedPreferences(CLIPBOARD_PREFS, MODE_PRIVATE)
        val updated = ClipboardSuggestionPolicy.addConsumed(consumedClipboardKeys(), key)
        prefs.edit().putStringSet(CONSUMED_CHIP_KEYS, updated).apply()
        clipboardChipActive = false
        clipboardChipRetryBlocked.remove(key)
        if (pendingClipboardChip?.clipboardKey == key) {
            pendingClipboardChip = null
            clipboardChipThumbnail = null
            clipboardChipThumbnailName = null
        }
    }

    /** Explicit X on the clipboard chip: hide it now and never re-offer it. */
    internal fun dismissClipboardSuggestion() {
        val key = pendingClipboardChip?.clipboardKey
            ?: clipboardChipImageName?.let { ClipboardSuggestionPolicy.imageKey(it) }
        if (key != null) {
            markClipboardSuggestionConsumed(key)
        } else {
            clipboardChipActive = false
            pendingClipboardChip = null
        }
        // Immediate UI removal, then recalculate the row.
        val filtered = lastRenderedSuggestions.filterNot { it.isClipboard() }.toList()
        renderSuggestions(composeStrip(filtered))
        updateSmartSuggestions()
    }

    /** Final strip = clipboard chip first + current suggestions, bounded by slots. */
    private fun composeStrip(suggestions: List<KeyboardSuggestion>): List<KeyboardSuggestion> =
        ClipboardSuggestionPolicy.mergeIntoStrip(
            pendingClipboardChip,
            suggestions,
            suggestionViews.size.coerceAtLeast(1)
        )

    /**
     * Cursor-anchored paste verification (review fix 4): compares the text
     * before the cursor with the exact expected post-paste state. No
     * `contains` search; editors that cannot expose surrounding text are
     * reported UNVERIFIABLE by the pure policy.
     */
    /** Pre-paste read window; reaching it means older text may exist. */
    private val beforeReadWindow = 200

    private fun evaluateClipboardPaste(
        connection: InputConnection,
        beforeCursor: String,
        plan: SuggestionCommitPlan
    ): PasteVerificationResult {
        val expected = ClipboardPasteVerificationPolicy.expectedBeforeCursor(
            beforeCursor = beforeCursor,
            deleteBeforeCursor = plan.deleteBeforeCursor,
            insertedText = plan.textToCommit,
            appendSpace = plan.appendSpace
        )
        val suffix = ClipboardPasteVerificationPolicy.expectedSuffix(expected)
        val observed = runCatching {
            connection.getTextBeforeCursor(suffix.length + 16, 0)?.toString()
        }.getOrNull()
        return ClipboardPasteVerificationPolicy.evaluate(suffix, observed)
    }

    private var suggestionStripWidthPx = 0
    private var suggestionScrollInProgress = false
    private var suggestionScrollDistancePx = 0
    private var suggestionScrollLastX = 0
    private var suggestionScrollStartX = 0
    private var suggestionScrollStartY = 0
    private var suggestionScrollVerticalDistancePx = 0
    private var suggestionSuppressNextClick = false
    private var suggestionDragOccurred = false
    private var suggestionMultiTouchOccurred = false
    private var suggestionGestureActive = false
    private var pendingSuggestions: List<KeyboardSuggestion>? = null
    private var suggestionTouchSlopPx = android.view.ViewConfiguration.get(this).scaledTouchSlop
    private var lastRenderedStripWidthPx = -1

    private fun renderSuggestions(suggestions: List<KeyboardSuggestion>) {
        val strip = suggestionStrip ?: return
        // Defer rebinding while a finger is still pressing the strip so an
        // asynchronous suggestion update cannot retarget a live press.
        if (suggestionGestureActive) {
            pendingSuggestions = suggestions
            return
        }
        val measuredWidth = (suggestionContainer?.width ?: 0).coerceAtLeast(0)
        if (measuredWidth > 0) suggestionStripWidthPx = measuredWidth
        if (suggestions == lastRenderedSuggestions && suggestionStripWidthPx == lastRenderedStripWidthPx) return
        lastRenderedSuggestions = suggestions
        lastRenderedStripWidthPx = suggestionStripWidthPx
        if (suggestions.isEmpty()) {
            // Hiding the strip terminates any in-flight gesture so stale state
            // cannot survive a rebuild/hide.
            pendingSuggestions = null
            if (suggestionGestureActive) {
                resetSuggestionGestureState()
            }
            suggestionContainer?.visibility = View.GONE
        } else {
            suggestionContainer?.visibility = View.VISIBLE
        }
        clipboardDismissView?.visibility =
            if (suggestions.any { it.isClipboard() }) View.VISIBLE else View.GONE
        // Measured strip width bounds each chip so one long suggestion cannot
        // stretch the row; every suggestion stays reachable via horizontal swipe.
        val chipMaxWidth = SuggestionBarLayoutPolicy.chipMaxWidthPx(suggestionStripWidthPx, dp(16))
        // Gboard styling: the main candidate (first word suggestion, or the
        // first next-word after a space) is bold and a step larger; the
        // clipboard chip and weaker alternates stay regular weight.
        val mainIndex = suggestions.indexOfFirst { it.replaceLength > 0 }
            .let { if (it >= 0) it else if (suggestions.isNotEmpty()) 0 else -1 }
        suggestionViews.forEachIndexed { index, chip ->
            val suggestion = suggestions.getOrNull(index)
            val imageName = suggestion?.clipboardImageName
            val thumb = if (imageName != null) {
                clipboardChipThumbnail?.takeIf {
                    clipboardChipThumbnailName == imageName && !it.isRecycled
                }
            } else null
            chip.text = if (imageName != null && thumb != null) {
                ClipboardSuggestionPolicy.imageChipLabel(true)
            } else suggestion?.text.orEmpty()
            // Real thumbnail inside the suggestion chip (review fix 3); the
            // bitmap is decoded on imageExecutor, never on the main thread.
            if (imageName != null && thumb != null) {
                runCatching {
                    val side = dp(28)
                    val rounded = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                        .create(resources, thumb)
                        .apply {
                            isCircular = true
                            setBounds(0, 0, side, side)
                        }
                    chip.setCompoundDrawables(rounded, null, null, null)
                    chip.compoundDrawablePadding = dp(5)
                }.onFailure { chip.setCompoundDrawables(null, null, null, null) }
            } else {
                chip.setCompoundDrawables(null, null, null, null)
            }
            chip.maxWidth = if (chipMaxWidth > 0) chipMaxWidth else Int.MAX_VALUE
            // Never render an image chip without its actual preview (no text
            // placeholder such as "صورة من الحافظة" where a thumbnail belongs).
            // Width never hides a chip: extra chips stay reachable by swipe.
            val canShow = suggestion != null && (imageName == null || thumb != null)
            chip.visibility = if (canShow) View.VISIBLE else View.GONE
            if (index == mainIndex) {
                chip.typeface = android.graphics.Typeface.DEFAULT_BOLD
                chip.textSize = 17f
            } else {
                chip.typeface = android.graphics.Typeface.DEFAULT
                chip.textSize = 15.5f
            }
            // Lightweight tactile feedback on suggestion selection (user §6B).
            chip.setOnTouchListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                    !KeyboardPrefs.isReducedMotionEnabled(this@LiquidGlassImeService)
                ) {
                    view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(60L)
                        .withEndAction {
                            view.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                        }.start()
                }
                false
            }
            chip.setOnClickListener {
                // Suppress accidental selection after a horizontal drag/scroll.
                // The touch listener owns the lifecycle; this only consumes the
                // pending suppression flag and resets accumulators.
                if (suggestionSuppressNextClick ||
                    suggestionScrollInProgress ||
                    suggestionDragOccurred ||
                    suggestionMultiTouchOccurred ||
                    SuggestionTouchPolicy.shouldSuppressClick(
                        suggestionScrollDistancePx,
                        suggestionScrollVerticalDistancePx,
                        suggestionTouchSlopPx
                    )
                ) {
                    suggestionSuppressNextClick = false
                    suggestionScrollInProgress = false
                    suggestionDragOccurred = false
                    suggestionMultiTouchOccurred = false
                    suggestionScrollDistancePx = 0
                    suggestionScrollVerticalDistancePx = 0
                    return@setOnClickListener
                }
                val selected = suggestions.getOrNull(index) ?: return@setOnClickListener
                val translationEditor = translationInputField?.takeIf { isTranslationPanelVisible }
                if (translationEditor != null) {
                    val end = translationEditor.selectionEnd.coerceAtLeast(0)
                    val text = translationEditor.text
                    val isClipboardChip = selected.isClipboard()
                    val insertValue = if (isClipboardChip) {
                        selected.clipboardPayload ?: selected.text
                    } else selected.text
                    val plan = SuggestionCommitPolicy.plan(
                        suggestion = insertValue,
                        replaceLength = selected.replaceLength,
                        beforeCursor = text?.substring(0, end).orEmpty(),
                        afterCursor = text?.let { if (end < it.length) it.substring(end) else "" }.orEmpty(),
                        isClipboardChip = isClipboardChip
                    )
                    val deleteStart = (end - plan.deleteBeforeCursor).coerceAtLeast(0)
                    runCatching {
                        text?.replace(deleteStart, end, plan.textToCommit)
                        var cursor = deleteStart + plan.textToCommit.length
                        if (plan.appendSpace) {
                            text?.insert(cursor.coerceAtMost(text.length), " ")
                            cursor += 1
                        }
                        translationEditor.setSelection(cursor.coerceAtMost(text?.length ?: cursor))
                    }.onSuccess {
                        if (isClipboardChip) {
                            selected.clipboardKey?.let { markClipboardSuggestionConsumed(it) }
                            updateSmartSuggestions()
                        } else if (plan.textToCommit.contains(' ') && KeyboardPrefs.isPersonalLearningEnabled(this@LiquidGlassImeService)) {
                            PhraseStore.recordUsage(plan.textToCommit)
                        }
                    }
                } else if (selected.clipboardImageName != null) {
                    // Image chip: consume only when the target app accepted it.
                    if (insertClipboardImage(selected.clipboardImageName)) {
                        selected.clipboardKey?.let { markClipboardSuggestionConsumed(it) }
                        updateSmartSuggestions()
                    }
                } else {
                    val connection = currentInputConnection ?: return@setOnClickListener
                    activeWordBuffer.setLength(0)
                    val isClipboardChip = selected.isClipboard()
                    val clipboardKey = selected.clipboardKey
                    // Retry guard: a previous failed attempt left part (or all)
                    // of the text in the editor, or its state is unknown. Do
                    // not run the edits again; ask the user to check the field.
                    if (isClipboardChip && clipboardKey != null &&
                        clipboardKey in clipboardChipRetryBlocked
                    ) {
                        showToolbarMessage("تم إدراج جزء من النص بالفعل. راجع الحقل، وانسخ النص من جديد للمحاولة مرة أخرى.")
                        return@setOnClickListener
                    }
                    val payload = if (isClipboardChip) {
                        selected.clipboardPayload ?: selected.text
                    } else selected.text
                    // User bug C: tapping a suggestion inserts it and exactly
                    // one trailing space (no duplicates, no space after
                    // clipboard snippets, emoji or terminal punctuation).
                    // Keep null (read unavailable) separate from "" (a
                    // successfully read empty field); insertionState needs it.
                    val beforeRead = runCatching {
                        connection.getTextBeforeCursor(beforeReadWindow, 0)?.toString()
                    }.getOrNull()
                    val before = beforeRead.orEmpty()
                    val beforeWindowFull = beforeRead != null &&
                        beforeRead.length >= beforeReadWindow
                    val after = runCatching {
                        connection.getTextAfterCursor(60, 0)?.toString().orEmpty()
                    }.getOrDefault("")
                    val plan = SuggestionCommitPolicy.plan(
                        suggestion = payload,
                        replaceLength = selected.replaceLength,
                        beforeCursor = before,
                        afterCursor = after,
                        isClipboardChip = isClipboardChip
                    )
                    correctionRequestId += 1
                    if (isClipboardChip) clipboardPasteInProgress = true
                    // Every InputConnection edit returns Boolean (review fix):
                    // record each result, stop on a `false`, and never consume
                    // the clipboard chip when a delete/commit was refused.
                    val operationResults = ArrayList<Boolean?>(2)
                    val executed = runCatching {
                        if (plan.deleteBeforeCursor > 0) {
                            operationResults.add(
                                connection.deleteSurroundingText(plan.deleteBeforeCursor, 0)
                            )
                        }
                        if (operationResults.none { it == false } && plan.textToCommit.isNotEmpty()) {
                            operationResults.add(connection.commitText(plan.textToCommit, 1))
                        }
                        if (operationResults.none { it == false } && plan.appendSpace) {
                            operationResults.add(connection.commitText(" ", 1))
                        }
                        true
                    }.getOrDefault(false)
                    val operationsOk = executed &&
                        ClipboardPasteVerificationPolicy.operationsSucceeded(operationResults)
                    if (isClipboardChip) {
                        // Lifecycle: consume ONLY after every edit returned true
                        // AND the cursor verification did not fail. UNVERIFIABLE
                        // cannot override a refused edit result.
                        val verification = if (operationsOk) {
                            evaluateClipboardPaste(connection, before, plan)
                        } else PasteVerificationResult.FAILED
                        val pasted = executed && ClipboardPasteVerificationPolicy.pasteSucceeded(
                            operationResults, verification
                        )
                        if (pasted) {
                            selected.clipboardKey?.let { markClipboardSuggestionConsumed(it) }
                            updateSmartSuggestions()
                        } else {
                            // Partial failure handling: only READ the editor to
                            // learn what landed. Never delete or re-insert text
                            // (InputConnection has no rollback).
                            val observed = runCatching {
                                connection.getTextBeforeCursor(
                                    before.length + plan.textToCommit.length + 16, 0
                                )?.toString()
                            }.getOrNull()
                            val state = ClipboardPasteVerificationPolicy.insertionState(
                                beforeCursor = beforeRead,
                                beforeWindowFull = beforeWindowFull,
                                insertedText = plan.textToCommit,
                                observedBeforeCursor = observed
                            )
                            if (clipboardKey != null &&
                                !ClipboardPasteVerificationPolicy.retryFullPasteAllowed(state)
                            ) {
                                clipboardChipRetryBlocked.add(clipboardKey)
                                // Bound memory: keep only the most recent keys.
                                while (clipboardChipRetryBlocked.size > 32) {
                                    clipboardChipRetryBlocked.remove(clipboardChipRetryBlocked.first())
                                }
                            }
                            showToolbarMessage("تعذر لصق النص من الحافظة. جرّب مرة أخرى.")
                        }
                    } else if (!operationsOk) {
                        // Word suggestion failed midway (for example the word
                        // was inserted but the space failed). Refresh the strip
                        // from the real editor text so a retry never reuses a
                        // stale replaceLength. No compensating edits.
                        updateSmartSuggestions()
                    }
                    if (isClipboardChip) clipboardPasteInProgress = false
                    if (!isClipboardChip && operationsOk && plan.textToCommit.isNotEmpty()) {
                        val normalized = KeyboardTextNormalizer.normalize(plan.textToCommit)
                        if (plan.textToCommit.contains(' ') && KeyboardPrefs.isPersonalLearningEnabled(this@LiquidGlassImeService)) PhraseStore.recordUsage(plan.textToCommit)
                        if (normalized.isNotEmpty()) {
                            val lastBefore = before.dropLast(selected.replaceLength.coerceAtMost(before.length))
                                .trimEnd().substringAfterLast(' ')
                            if (lastBefore.isNotEmpty() && LearningEligibilityPolicy.canLearn(
                                    editorInfo = currentInputEditorInfo,
                                    masterEnabled = KeyboardPrefs.isPersonalLearningEnabled(this@LiquidGlassImeService),
                                    personalDataEnabled = KeyboardPrefs.isPersonalDataLearningEnabled(this@LiquidGlassImeService),
                                    origin = LearningOrigin.ACCEPTED_SUGGESTION,
                                    category = LearningCategory.NEXT_WORD
                                )) {
                                NextWordStore.learn(this@LiquidGlassImeService, lastBefore, plan.textToCommit.substringAfterLast(' '))
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun String.takeWhileFromEnd(predicate: (Char) -> Boolean): String {
        var index = length
        while (index > 0 && predicate(this[index - 1])) index--
        return substring(index)
    }

    internal fun toolbarIconResource(action: String): Int = when (action) {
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

    internal fun toolbarLabel(action: String): String = when (action) {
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
        val learnedWords = PersonalLexiconStore.wordCandidatesNear(this, word)
        return KeyboardDictionary.correctCached(word, isArabic, learnedWords) ?: word
    }


    /** A rejected correction teaches the keyboard to keep the user's word. */
    private fun learnRejectedCorrection(edit: CorrectionEdit) {
        runCatching {
            if (edit.typedWord.isNotBlank() && !isSensitiveEditor() &&
                LearningEligibilityPolicy.canLearn(
                    editorInfo = currentInputEditorInfo,
                    masterEnabled = KeyboardPrefs.isPersonalLearningEnabled(this),
                    personalDataEnabled = KeyboardPrefs.isPersonalDataLearningEnabled(this),
                    origin = LearningOrigin.UNDO,
                    category = LearningCategory.WORD
                )
            ) {
                PersonalLexiconStore.addWord(this, edit.typedWord)
            }
        }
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
        // Any new key press cancels a pending async correction so an older
        // result can never rewrite newer text.
        correctionRequestId += 1
        if (value.any { it.isLetter() }) {
            clipboardChipActive = false
            // Typing dismisses the visible text chip (image chips stay until
            // used/dismissed); lifecycle state is still only changed by paste/X.
            if (pendingClipboardChip?.clipboardImageName == null) pendingClipboardChip = null
        }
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
            val match = wordAtEndPattern.find(before)
            if (match != null) {
                val typed = match.value
                // Explicit hamza table: deterministic O(1) lookup.
                val hamza = if (currentLanguage.isArabic &&
                    KeyboardPrefs.isArabicHamzaNormalizationEnabled(this)
                ) ArabicHamzaNormalizer.normalizeWord(typed) else typed
                if (hamza != typed) {
                    activeWordBuffer.setLength(0)
                    // Non-atomic: delete then commit. Never claim atomicity.
                    // If the commit fails, restore the original typed word +
                    // boundary so no text is lost (prefer original over risk).
                    val deleted = runCatching {
                        connection.deleteSurroundingText(typed.length, 0)
                    }.getOrDefault(false)
                    if (deleted) {
                        val committed = runCatching {
                            connection.commitText(hamza + value, 1)
                        }.getOrDefault(false)
                        if (committed) {
                            correctionHistory.record(CorrectionEdit(typed, hamza, value))
                        } else {
                            runCatching { connection.commitText(typed + value, 1) }
                        }
                    } else {
                        // Delete refused: keep the original word, append boundary.
                        connection.commitText(value, 1)
                    }
                    return
                }
                if (KeyboardPrefs.isAutocorrectEnabled(this)) {
                    val isArabic = currentLanguage.isArabic
                    val key = correctionCacheKey(typed, isArabic)
                    val cached = correctionPrefetch.remove(key)
                    activeWordBuffer.setLength(0)
                    if (cached != null) {
                        // Cache hit: apply word + boundary in ONE pass before
                        // returning, so the boundary key never restores the
                        // original typed word afterwards. A failed commit never
                        // leaves the deleted word missing: the original word is
                        // restored together with the boundary.
                        // Guard: re-read the word at the cursor; if the user has
                        // already moved on (word changed), do NOT touch text —
                        // only commit the boundary. Non-atomic delete+commit.
                        val currentBefore = connection.getTextBeforeCursor(typed.length + 4, 0)?.toString().orEmpty()
                        val wordStillMatches = currentBefore.endsWith(typed)
                        if (AutocorrectCommitPolicy.shouldApplyCorrection(cached, typed, wordStillMatches)) {
                            correctionRequestId += 1
                            val deleted = runCatching {
                                connection.deleteSurroundingText(typed.length, 0)
                            }.getOrDefault(false)
                            if (deleted) {
                                val committed = runCatching {
                                    connection.commitText(cached + value, 1)
                                }.getOrDefault(false)
                                if (committed) {
                                    correctionHistory.record(CorrectionEdit(typed, cached, value))
                                    updateSmartSuggestions()
                                } else {
                                    runCatching { connection.commitText(typed + value, 1) }
                                }
                            } else {
                                runCatching { connection.commitText(value, 1) }
                            }
                            return
                        }
                        connection.commitText(value, 1)
                        return
                    }
                    // Cache miss: never rewrite text after the user has started
                    // the next word. Keep the original word and commit the
                    // boundary now; the prefetch may help a later identical word.
                    connection.commitText(value, 1)
                    return
                }
            }
        }
        connection.commitText(value, 1)
        if (value.length == 1 && value[0].isLetter()) {
            if (activeWordBuffer.length > 64) activeWordBuffer.setLength(0)
            activeWordBuffer.append(value[0])
            prefetchCorrection(activeWordBuffer.toString())
        } else if (value.any { it.isWhitespace() || it in ".,!?؟،;:" }) {
            activeWordBuffer.setLength(0)
        }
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
        // Backspace immediately after an automatic correction restores the
        // original typed word (user bug B).
        val connection = currentInputConnection
        if (connection != null && !isSensitiveEditor()) {
            val before = runCatching {
                connection.getTextBeforeCursor(160, 0)?.toString().orEmpty()
            }.getOrDefault("")
            val undo = correctionHistory.undo(before)
            if (undo != null) {
                correctionRequestId += 1
                runCatching {
                    connection.deleteSurroundingText(undo.deleteChars, 0)
                    connection.commitText(undo.restoreText, 1)
                }.onSuccess {
                    learnRejectedCorrection(undo.edit)
                    updateSmartSuggestions()
                }
                return
            }
        } else {
            correctionHistory.clear()
        }
        correctionRequestId += 1
        if (activeWordBuffer.isNotEmpty()) {
            activeWordBuffer.setLength(activeWordBuffer.length - 1)
            if (activeWordBuffer.length >= 3 && !isAutocorrectExcludedEditor()) {
                // Refresh the cache for the shortened word.
                prefetchCorrection(activeWordBuffer.toString())
            }
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun createTextEditSheet(): View {
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = panelSurface(14, true)
        }
        HonorGlassBridge.applyBodyMaterial(sheet, 14)
        fun action(label: String, id: Int) = makeActionButton(label) {
            if (isSensitiveEditor()) {
                showToolbarMessage("أدوات النص متوقفة داخل الحقول الحساسة.")
                return@makeActionButton
            }
            if (id == android.R.id.paste) {
                systemPasteInProgress = true
                handler.postDelayed({ systemPasteInProgress = false }, 500)
            }
            currentInputConnection?.performContextMenuAction(id)
        }
        sheet.addView(action("نسخ", android.R.id.copy),
            LinearLayout.LayoutParams(0, dp(38), 1f))
        sheet.addView(action("قص", android.R.id.cut),
            LinearLayout.LayoutParams(0, dp(38), 1f))
        sheet.addView(action("لصق", android.R.id.paste),
            LinearLayout.LayoutParams(0, dp(38), 1f))
        sheet.addView(action("تحديد الكل", android.R.id.selectAll),
            LinearLayout.LayoutParams(0, dp(46), 1.3f))
        sheet.addView(makeActionButton("×") {
            isTextEditSheetVisible = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(40), dp(38)))
        return sheet
    }

    internal fun showToolbarMessage(message: String) {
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
            // Comma stays the emoji key he confirmed (hold = emoji). Every
            // OTHER long-press set below is transcribed from VERIFIED sources:
            //   • AOSP LatinIME KeyboardTextsTable (TEXTS_en / TEXTS_default)
            //   • Gboard-patches repo quotes of live Gboard popups
            //   • light-keyboard Arabic.kt (documented Gboard Arabic mirror)
            // No invented entries, no invented order.
            "," -> return null
            // ---------------- Arabic letters (Gboard mirror, exact) ----------------
            "ا" -> listOf("أ", "إ", "آ", "ٱ", "ء")
            "ء" -> listOf("أ", "إ", "ؤ", "ئ")
            "ي" -> listOf("ئ", "ى")
            "ى" -> listOf("ي", "ئ")
            "و" -> listOf("ؤ")
            "ه" -> listOf("ة")
            "ة" -> listOf("ه")
            "ج" -> listOf("چ")
            "ك" -> listOf("گ")
            "ق" -> listOf("گ")
            "ف" -> listOf("ڤ")
            "ب" -> listOf("پ")
            "ل" -> listOf("لا", "لأ", "لإ", "لآ")
            // ---------------- Latin letters (AOSP TEXTS_en = Gboard sets) ----------------
            "a" -> listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā")
            "o" -> listOf("ó", "ô", "ö", "ò", "œ", "ø", "ō", "õ")
            "e" -> listOf("é", "è", "ê", "ë", "ē")
            "u" -> listOf("ú", "û", "ü", "ù", "ū")
            "i" -> listOf("í", "î", "ï", "ī", "ì")
            "n" -> listOf("ñ")
            "c" -> listOf("ç")
            "s" -> listOf("ß")
            // Gboard shows a wide accent set on the remaining Latin letters
            // (verified: Gboard-patches issue #184 "fixed, wide set… every
            // letter"); these sets were transcribed from Gboard's popup XML.
            "b" -> listOf("ḃ", "ɓ")
            "d" -> listOf("ď", "đ", "ð")
            "f" -> listOf("ƒ", "ḟ")
            "g" -> listOf("ĝ", "ğ", "ġ", "ģ")
            "h" -> listOf("ĥ", "ħ", "ḧ")
            "j" -> listOf("ĵ", "ǰ")
            "k" -> listOf("ķ", "ǩ")
            "l" -> listOf("ĺ", "ļ", "ľ", "ł")
            "m" -> listOf("ḿ", "ṁ")
            "p" -> listOf("ṕ", "ṗ", "þ")
            "q" -> listOf("ɋ")
            "r" -> listOf("ŕ", "ř", "ŗ")
            "t" -> listOf("ţ", "ť", "ț", "ŧ")
            "v" -> listOf("ṽ", "ṿ")
            "w" -> listOf("ŵ", "ẅ", "ẃ", "ẁ")
            "x" -> listOf("ẋ", "ẍ")
            "y" -> listOf("ý", "ÿ", "ŷ")
            "z" -> listOf("ź", "ż", "ž")
            // ---------------- digits: layout-aware (AOSP / Gboard Arabic) ----------------
            "0" -> if (currentLanguage.isArabic) listOf("٠") else listOf("ⁿ", "∅")
            "1" -> if (currentLanguage.isArabic) listOf("١") else listOf("¹", "½", "⅓", "¼", "⅛")
            "2" -> if (currentLanguage.isArabic) listOf("٢") else listOf("²", "⅔")
            "3" -> if (currentLanguage.isArabic) listOf("٣") else listOf("³", "¾", "⅜")
            "4" -> if (currentLanguage.isArabic) listOf("٤") else listOf("⁴")
            "5" -> if (currentLanguage.isArabic) listOf("٥") else listOf("⅝")
            "6" -> if (currentLanguage.isArabic) listOf("٦") else emptyList()
            "7" -> if (currentLanguage.isArabic) listOf("٧") else listOf("⅞")
            "8" -> if (currentLanguage.isArabic) listOf("٨") else emptyList()
            "9" -> if (currentLanguage.isArabic) listOf("٩") else emptyList()
            // ---------------- punctuation (AOSP TEXTS_default / Gboard) ----------------
            // Gboard's long-press strip on the period key — AOSP identical.
            "." -> listOf(",", "?", "!", "#", ")", "(", "/", ";", "'", "@", ":", "-", "\\")
            "؟" -> if (currentLanguage.isArabic) listOf("?") else emptyList()
            "،" -> if (currentLanguage.isArabic) listOf(",") else emptyList()
            "؛" -> if (currentLanguage.isArabic) listOf(";") else emptyList()
            "!" -> listOf("¡")
            "?" -> listOf("؟", "¿")
            "-" -> if (currentLanguage.isArabic) listOf("_", "–", "—") else listOf("–", "—")
            "*" -> listOf("†", "‡", "★")
            "+" -> listOf("±")
            "%" -> if (currentLanguage.isArabic) listOf("٪", "‰") else listOf("‰")
            "=" -> listOf("≠", "≈", "≤", "≥")
            "$" -> listOf("₹", "€", "£", "¥", "₩", "₪", "₦")
            "/" -> if (currentLanguage.isArabic) listOf("\\", "|") else emptyList()
            "(" -> if (currentLanguage.isArabic) listOf("<") else emptyList()
            ")" -> if (currentLanguage.isArabic) listOf(">") else emptyList()
            "'" -> listOf("'", "'", "‚")
            "\"" -> listOf("\u201C", "\u201D", "\u201E", "\u00AB", "\u00BB")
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
                textSize = 18f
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
        // Gboard hugs its options: the popup is only as wide as the choices
        // (a fixed 360dp slab read as a cheap floating bar).
        val popupWidth = minOf(availableWidth, candidates.size * dp(46) + dp(16))
            .coerceAtLeast(dp(110))
        val popupHeight = dp(64)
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
    internal fun glassKeyDrawable(utility: Boolean, pressed: Boolean): LayerDrawable =
        GlassMaterial.keyDrawable(this, utility, keyCornerRadiusDp(utility), pressed)

    private fun glassKeyStateDrawable(utility: Boolean): android.graphics.drawable.StateListDrawable =
        GlassMaterial.keyStateDrawable(this, utility, keyCornerRadiusDp(utility))

    /** Clear key cap used while Honor's liquid-glass material carries the look. */
    internal fun clearGlassKeyDrawable(utility: Boolean): android.graphics.drawable.StateListDrawable =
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
    internal fun panelSurface(radiusDp: Int, accent: Boolean): android.graphics.drawable.Drawable =
        if (HonorGlassBridge.isAvailable()) ColorDrawable(Color.TRANSPARENT)
        else glassPanelDrawable(radiusDp, accent)

    private fun glassPanelDrawable(radiusDp: Int, accent: Boolean): LayerDrawable =
        GlassMaterial.surfaceDrawable(this, radiusDp, accent)

    internal fun makeActionButton(text: String, onClick: () -> Unit): TextView =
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
    internal fun makeIconActionButton(iconRes: Int, description: String, onClick: () -> Unit): FrameLayout =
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

    internal fun vibrateKey() {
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
        applyLanguageSwitch(nextId)
    }

    /**
     * Switches language and plays the short directional layout transition
     * (user request §6A): the incoming layout slides in from the side that
     * matches the new layout direction. Skipped when reduced motion is on and
     * never blocks key input — the view tree is already ready when it starts.
     */
    private fun applyLanguageSwitch(nextId: String) {
        val wasArabic = currentLanguage.isArabic
        KeyboardPrefs.setLanguageId(this, nextId)
        lastInsertedEmoji = EmojiRepeatStatePolicy.onLanguageSwitched()
        isShiftActive = false
        isCapsLock = false
        isSymbolsLayout = false
        val incoming = onCreateInputView()
        setInputView(incoming)
        val incomingArabic = KeyboardLanguages.find(nextId).isArabic
        if (wasArabic == incomingArabic || KeyboardPrefs.isReducedMotionEnabled(this)) return
        // Entering RTL arrives from the left, LTR arrives from the right.
        val fromDp = if (incomingArabic) -22f else 22f
        incoming.translationX = dp(1) * fromDp
        incoming.alpha = 0.86f
        incoming.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(140L)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    private fun showLanguagePicker() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("open_language_settings", true)
        }
        startActivity(intent)
    }

    internal fun launchVoiceInput() {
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
        correctionRequestId += 1
        suggestionRequestId += 1
        clipboardCaptureRequestId += 1
        correctionExecutor.shutdownNow()
        learningExecutor.shutdownNow()
        suggestionExecutor.shutdownNow()
        clipboardExecutor.shutdownNow()
        imageExecutor.shutdownNow()
        screenshotExecutor.shutdownNow()
        screenshotDiscoveryGate.reset()
        warmupExecutor.shutdownNow()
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

    internal fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
