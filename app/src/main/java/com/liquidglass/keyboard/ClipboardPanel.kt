package com.liquidglass.keyboard

/**
 * Clipboard brain + panel (v26 split): extracted from LiquidGlassImeService
 * (a4,100+ line monolith — user: "ملف حجمه كبير جدا بدون سبب"). The service
 * keeps lifecycle/wiring; shared surface members are `internal` so these
 * top-level extensions can reach them.
 */
import android.Manifest
import android.content.ClipDescription
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

    internal fun LiquidGlassImeService.saveSelectedSnippet() {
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
        val prefs = getSharedPreferences("mozera_saved_snippets", Context.MODE_PRIVATE)
        val items = (prefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
        items.add(selected)
        prefs.edit().putStringSet("items", items).apply()
        ensureSnippetFolder(selected)
        showToolbarMessage("تم حفظ النص في الحافظة الذكية")
    }

    internal fun LiquidGlassImeService.ensurePrimaryClipCacheLoaded() {
        if (clipboardPrimaryClipCache != null) return
        if (clipboardPrimaryClipLoading) return
        clipboardPrimaryClipLoading = true
        val req = ++clipboardPrimaryClipRequestId
        val service = this
        clipboardExecutor.execute {
            val text = runCatching {
                if (clipboardManager.hasPrimaryClip()) {
                    clipboardManager.primaryClip?.getItemAt(0)
                        ?.coerceToText(service)?.toString().orEmpty()
                } else ""
            }.getOrDefault("")
            handler.post {
                if (req != clipboardPrimaryClipRequestId) {
                    clipboardPrimaryClipLoading = false
                    return@post
                }
                clipboardPrimaryClipCache = text
                clipboardPrimaryClipLoading = false
                if (isClipboardPanelVisible && isInputViewShown) {
                    setInputView(onCreateInputView())
                }
            }
        }
    }

    internal fun LiquidGlassImeService.readClipboardEntries(
        prefs: android.content.SharedPreferences
    ): List<ClipboardEntry> {
        clipboardEntriesCache?.let { return it }
        // Never decode SharedPreferences/Base64 on the IME main thread.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            val loadId = ++clipboardEntriesLoadRequestId
            clipboardExecutor.execute {
                runCatching {
                    val decoded = cleanupExpiredClipboardText(prefs)
                    // Do not overwrite a cache populated by a newer capture.
                    if (ClipboardCacheGuardPolicy.shouldWriteCacheOnLoad(clipboardEntriesCache)) {
                        clipboardEntriesCache = decoded
                    }
                }
                handler.post {
                    if (loadId != clipboardEntriesLoadRequestId) return@post
                    if (isClipboardPanelVisible && isInputViewShown) {
                        setInputView(onCreateInputView())
                    }
                }
            }
            return emptyList()
        }
        val decoded = cleanupExpiredClipboardText(prefs)
        if (clipboardEntriesCache == null) clipboardEntriesCache = decoded
        return clipboardEntriesCache ?: decoded
    }

    /**
     * Reads all stored text history formats and applies the configured text
     * retention. Corrupt preference values (wrong stored type) are treated as
     * missing instead of crashing. Legacy entries without timestamps get the
     * current time so they expire normally instead of living forever.
     */
    internal fun LiquidGlassImeService.decodeClipboardEntriesFromPrefs(
        prefs: android.content.SharedPreferences
    ): List<ClipboardEntry> {
        val now = System.currentTimeMillis()
        val hours = KeyboardPrefs.getClipboardTextRetentionHours(this)
        return ClipboardTextHistoryPolicy.retain(
            readRawClipboardTextEntries(prefs),
            now,
            hours
        )
    }

    private fun LiquidGlassImeService.readRawClipboardTextEntries(
        prefs: android.content.SharedPreferences
    ): List<ClipboardEntry> {
        val v3 = runCatching { prefs.getString(ClipboardTextHistoryPolicy.KEY_V3, null) }.getOrNull()
        val v2 = runCatching { prefs.getString(ClipboardTextHistoryPolicy.KEY_V2, null) }.getOrNull()
        val legacy = runCatching { prefs.getString(ClipboardTextHistoryPolicy.KEY_LEGACY, null) }.getOrNull()
        return ClipboardTextHistoryPolicy.rawEntries(v3, v2, legacy)
    }

    private fun LiquidGlassImeService.writeClipboardTextHistory(
        prefs: android.content.SharedPreferences,
        entries: List<ClipboardEntry>
    ) {
        prefs.edit()
            .putString(ClipboardTextHistoryPolicy.KEY_V3, ClipboardTextHistoryPolicy.v3Value(entries))
            .putString(ClipboardTextHistoryPolicy.KEY_V2, ClipboardTextHistoryPolicy.v2Value(entries))
            .remove(ClipboardTextHistoryPolicy.KEY_LEGACY)
            .apply()
    }

    /**
     * Applies configured text retention and persists the cleaned history to all
     * formats (v3 + v2) while removing the obsolete legacy key. Writes only when
     * expired entries were dropped or legacy timestamps were migrated, so a
     * no-op cleanup performs no disk write. Must run on a background executor.
     */
    internal fun LiquidGlassImeService.cleanupExpiredClipboardText(
        prefs: android.content.SharedPreferences
    ): List<ClipboardEntry> {
        val now = System.currentTimeMillis()
        val hours = KeyboardPrefs.getClipboardTextRetentionHours(this)
        val raw = readRawClipboardTextEntries(prefs)
        val retained = ClipboardTextHistoryPolicy.retain(raw, now, hours)
        if (ClipboardTextHistoryPolicy.requiresRewrite(raw, retained)) {
            writeClipboardTextHistory(prefs, retained)
        }
        return retained
    }

    /** Coalesced background re-cleanup when a cached history is shown again. */
    internal fun LiquidGlassImeService.scheduleClipboardTextCleanup() {
        if (clipboardTextCleanupScheduled) return
        clipboardTextCleanupScheduled = true
        val prefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
        clipboardExecutor.execute {
            try {
                val before = clipboardEntriesCache
                val cleaned = cleanupExpiredClipboardText(prefs)
                if (before != null && before != cleaned) {
                    clipboardEntriesCache = cleaned
                    handler.post {
                        if (isClipboardPanelVisible && isInputViewShown) {
                            setInputView(onCreateInputView())
                        }
                    }
                }
            } finally {
                clipboardTextCleanupScheduled = false
            }
        }
    }

    /**
     * Background cleanup of expired clipboard images: removes expired/missing
     * names from images, hash bindings, hashes and pinned_images, deletes the
     * expired files, and invalidates their preview/chip state on the main
     * thread. Files currently being inserted are protected for this pass.
     */
    internal fun LiquidGlassImeService.scheduleClipboardImageCleanup() {
        if (!KeyboardPrefs.isSmartClipboardEnabled(this)) return
        if (!clipboardImageCleanupScheduled.compareAndSet(false, true)) return
        val prefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
        val service = this
        imageExecutor.execute {
            try {
                val directory = File(filesDir, "clipboard-images")
                val nowElapsed = android.os.SystemClock.elapsedRealtime()
                val recentlyInserted = clipboardImageLastInsertMs.entries
                    .filter { (_, acceptedAt) ->
                        acceptedAt > 0L && nowElapsed >= acceptedAt &&
                            nowElapsed - acceptedAt < ClipboardImageInsertionPolicy.CLEANUP_PROTECTION_MS
                    }
                    .map { it.key }
                    .toSet()
                val protectedNames = clipboardImageInserting.toSet() +
                    recentlyInserted +
                    clipboardPreviewOrchestrator.activeFileNames()
                val outcome = runCatching {
                    ClipboardImagePersistence.cleanupExpired(
                        prefs = prefs,
                        directory = directory,
                        nowMs = System.currentTimeMillis(),
                        durationHours = KeyboardPrefs.getClipboardImageRetentionHours(service),
                        protectedNames = protectedNames
                    )
                }.getOrNull()
                val removed = outcome?.removedImages.orEmpty()
                if (removed.isNotEmpty()) {
                    handler.post {
                        removed.forEach { name ->
                            invalidateClipboardPreviewState(name)
                            clipboardImageLastInsertMs.remove(name)
                            if (clipboardChipImageName == name) {
                                clipboardChipActive = false
                                clipboardChipImageName = null
                                clipboardChipThumbnail = null
                                clipboardChipThumbnailName = null
                            }
                        }
                        updateSmartSuggestions()
                        if (isClipboardPanelVisible && isInputViewShown) {
                            setInputView(onCreateInputView())
                        }
                    }
                }
            } finally {
                clipboardImageCleanupScheduled.set(false)
            }
        }
    }

    internal fun LiquidGlassImeService.captureClipboardTextHistory(
        showFeedback: Boolean = true,
        forceImageImport: Boolean = false,
        isNewCopy: Boolean = true,
        fromOpenSnapshot: Boolean = false
    ) {
        if (!KeyboardPrefs.isSmartClipboardEnabled(this) ||
            (!isInputViewShown && !fromOpenSnapshot) || isSensitiveEditor()
        ) return
        // All clipboard reading and data processing run on a background lane;
        // the IME main thread only schedules this work and increments the id.
        val requestId = ++clipboardCaptureRequestId
        clipboardExecutor.execute {
            val clip = runCatching { clipboardManager.primaryClip }.getOrNull() ?: return@execute
            val mimeTypes = (0 until (clip.description?.mimeTypeCount ?: 0))
                .mapNotNull { index -> runCatching { clip.description?.getMimeType(index) }.getOrNull() }
            val hasImageMime = mimeTypes.any { it.startsWith("image/") }
            val imageUri = runCatching { clip.getItemAt(0)?.uri }.getOrNull()
            if (hasImageMime && imageUri != null) {
                // Already stored (same URI and not forced): stay silent instead of
                // showing a false "could not save" toast on every keyboard open.
                if (!forceImageImport) {
                    val uriKey = imageUri.toString()
                    val previousUri = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
                        .getString("last_clipboard_image_uri", null)
                    if (!ClipboardImageCapturePolicy.shouldCapture(uriKey, previousUri, false)) return@execute
                }
                imageExecutor.execute {
                    val saved = runCatching {
                        saveClipboardImage(imageUri, showFeedback, forceImageImport)
                    }.getOrDefault(false)
                    handler.post {
                        if (requestId != clipboardCaptureRequestId) return@post
                        if (!saved) {
                            showToolbarMessage("تعذر حفظ الصورة — امنح الكيبورد إذن الصور من الإعدادات.")
                        } else if (isClipboardPanelVisible && isInputViewShown) {
                            setInputView(onCreateInputView())
                        }
                    }
                }
                return@execute
            }

            val captureContext = this
            // Drop stale captures (keyboard closed/reopened) before mutating cache.
            if (requestId != clipboardCaptureRequestId) return@execute
            val captured = (0 until clip.itemCount.coerceAtMost(8)).mapNotNull { index ->
                runCatching {
                    clip.getItemAt(index).coerceToText(captureContext)?.toString()
                }.getOrNull()?.takeIf { it.isNotBlank() }
            }
            if (captured.isEmpty()) return@execute
            val prefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val hours = KeyboardPrefs.getClipboardTextRetentionHours(captureContext)
            val previous = ClipboardTextHistoryPolicy.retain(
                readClipboardEntries(prefs),
                now,
                hours
            )
            val updated = ClipboardTextHistoryPolicy.retain(
                ClipboardHistoryCodec.mergeLatestEntries(
                    captured = captured,
                    previous = previous,
                    nowMs = now,
                    isNewCopy = isNewCopy
                ),
                now,
                hours
            )
            if (updated.isEmpty()) return@execute
            writeClipboardTextHistory(prefs, updated)
            if (requestId != clipboardCaptureRequestId) return@execute
            clipboardCacheWriteToken = requestId
            clipboardEntriesCache = updated
            clipboardPrimaryClipCache = captured.firstOrNull().orEmpty()
            clipboardTextKeyCache[updated.first().text] = ClipboardSuggestionPolicy.textKey(updated.first().text)
            handler.post {
                if (requestId != clipboardCaptureRequestId) return@post
                clipboardChipActive = true
                clipboardChipAtMs = android.os.SystemClock.elapsedRealtime()
                clipboardChipImageName = null
                // New copy event / open snapshot: refresh the strip so the
                // clipboard chip (including long text) appears.
                updateSmartSuggestions()
                if (isClipboardPanelVisible && isInputViewShown) {
                    setInputView(onCreateInputView())
                }
            }
        }
    }

    internal fun LiquidGlassImeService.createClipboardPanel(): View {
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
        fun iconBtn(res: Int, desc: String, highlighted: Boolean = false, onClick: () -> Unit): ImageView =
            ImageView(this).apply {
                setImageResource(res)
                imageTintList = android.content.res.ColorStateList.valueOf(
                    getColor(if (highlighted) R.color.mozera_accent_soft else R.color.mozera_text_secondary)
                )
                setPadding(dp(7), dp(7), dp(7), dp(7))
                contentDescription = desc
                setOnClickListener { vibrateKey(); onClick() }
            }
        fun mini(glyph: String, desc: String = glyph, onClick: () -> Unit): TextView =
            makeActionButton(glyph) { onClick() }.apply {
                contentDescription = desc
                textSize = 11f
                maxLines = 1
                setPadding(dp(7), dp(4), dp(7), dp(4))
            }

        val snippetPrefs = getSharedPreferences("mozera_saved_snippets", Context.MODE_PRIVATE)
        val smartOn = KeyboardPrefs.isSmartClipboardEnabled(this)
        // Background retention cleanup: coalesced, never blocks the main thread.
        scheduleClipboardImageCleanup()
        if (clipboardEntriesCache != null) scheduleClipboardTextCleanup()
        val query = clipboardSearchQuery?.trim().orEmpty()
        fun matches(text: String): Boolean =
            query.isEmpty() || text.contains(query, ignoreCase = true)

        // ---------- header: title + the four top-right icon shapes ----------
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // Back to the keyboard (user: "مفيش زرار فوق الشمال ارجع منه") +
        // Keyboard Pro's thin outline icon set — never text glyphs.
        header.addView(mini("←", "رجوع إلى الكيبورد", onClick =  {
            isClipboardPanelVisible = false
            clipboardSearchQuery = null
            setInputView(onCreateInputView())
        }), LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(2) })
        header.addView(TextView(this).apply {
            text = "الحافظة"
            setTextColor(getColor(R.color.mozera_text_primary))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(makeIconActionButton(R.drawable.ic_clip_search, "البحث في الحافظة") {
            clipboardSearchQuery = if (clipboardSearchQuery == null) "" else null
            clipboardPendingMove = null
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(36)).apply { rightMargin = dp(2) })
        header.addView(makeIconActionButton(
            R.drawable.ic_clip_sort,
            if (clipboardSortNewest) "الأحدث أولاً" else "الأقدم أولاً"
        ) {
            clipboardSortNewest = !clipboardSortNewest
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(36)).apply { rightMargin = dp(2) })
        header.addView(makeIconActionButton(R.drawable.ic_clip_folders, "المجلدات") {
            clipboardManageFolders = !clipboardManageFolders
            clipboardAddingFolder = false
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(38), dp(36)).apply { rightMargin = dp(2) })
        header.addView(makeIconActionButton(R.drawable.ic_clip_delete, "مسح النسخ الحديثة") {
            if (!clipboardClearArmed) {
                clipboardClearArmed = true
                showToolbarMessage("اضغط مرة أخرى لتأكيد مسح النسخ الحديثة.")
                setInputView(onCreateInputView())
            } else {
                clipboardCaptureRequestId += 1
                val historyPrefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
                clipboardEntriesCache = emptyList()
                clipboardTextKeyCache.clear()
                clipboardExecutor.execute {
                    writeClipboardTextHistory(historyPrefs, emptyList())
                }
                clipboardClearArmed = false
                showToolbarMessage("تم مسح النسخ الحديثة. المحفوظة كما هي.")
                setInputView(onCreateInputView())
            }
        }, LinearLayout.LayoutParams(dp(38), dp(36)))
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
                        val text = s?.toString().orEmpty()
                        // Guard: the initial setText after a rebuild equals the
                        // stored query — without it the field reschedules itself
                        // forever (rebuild loop).
                        if (text == clipboardSearchQuery) return
                        clipboardSearchQuery = text
                        clipboardSearchRebuild?.let { handler.removeCallbacks(it) }
                        val rebuild = Runnable {
                            if (isClipboardPanelVisible) setInputView(onCreateInputView())
                        }
                        clipboardSearchRebuild = rebuild
                        handler.postDelayed(rebuild, 350)
                    }
                    override fun afterTextChanged(s: android.text.Editable?) = Unit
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
        folderRow.addView(mini("＋ جديد", onClick =  {
            clipboardAddingFolder = true
            setInputView(onCreateInputView())
        }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
            leftMargin = dp(2)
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
            }
        }

        if (!smartOn) {
            panel.addView(sectionLabel("الحفظ الذكي مطفأ — فعّله من الإعدادات ليعمل كل شيء هنا"))
        }

        val historyPrefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)

        // ---------- الأحدث: only the fresh stuff, card style ----------
        panel.addView(sectionLabel(if (query.isEmpty()) "الأحدث" else "نتائج البحث"))
        // Never read ClipboardManager / coerceToText on the main thread while
        // building the panel. Use the cached primary-clip text (populated by
        // captureClipboardTextHistory on a background lane); trigger a
        // background load + rebuild when it is not ready yet.
        ensurePrimaryClipCacheLoaded()
        val currentClip = clipboardPrimaryClipCache.orEmpty()
        val nowMs = System.currentTimeMillis()
        val historyAllEntries = ClipboardTextHistoryPolicy.retain(
            readClipboardEntries(historyPrefs),
            nowMs,
            KeyboardPrefs.getClipboardTextRetentionHours(this)
        )
        fun timeLabel(copiedAtMs: Long): TextView = TextView(this).apply {
            val formatted = ClipboardTimeFormatter.format(copiedAtMs, nowMs)
            text = formatted
            visibility = if (formatted.isEmpty()) View.GONE else View.VISIBLE
            setTextColor(getColor(R.color.mozera_text_secondary))
            textSize = 9.5f
            maxLines = 1
            gravity = Gravity.END
            setPadding(dp(9), 0, dp(9), dp(4))
            contentDescription = if (formatted.isEmpty()) null else "وقت النسخ: $formatted"
        }
        var newestRendered = false
        if (currentClip.isNotBlank() && matches(currentClip)) {
            newestRendered = true
            val currentTime = historyAllEntries.firstOrNull { it.text == currentClip }?.copiedAtMs ?: 0L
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
            actions.addView(iconBtn(R.drawable.ic_clip_pin, "حفظ في المحفوظة", onClick =  {
                val items = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
                items.add(currentClip)
                snippetPrefs.edit().putStringSet("items", items).apply()
                ensureSnippetFolder(currentClip)
                showToolbarMessage("تم حفظ النص في المحفوظة.")
                setInputView(onCreateInputView())
            }), LinearLayout.LayoutParams(dp(32), dp(32)))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(body)
                addView(actions)
                addView(timeLabel(currentTime), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
            panel.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val historyEntries = historyAllEntries
            .filter { item -> matches(item.text) && item.text != currentClip }
            .let { list -> if (clipboardSortNewest) list else list.reversed() }
            .take(if (query.isEmpty()) 6 else 20)
        historyEntries.forEach { historyItem ->
            val entry = historyItem.text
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
            actions.addView(iconBtn(R.drawable.ic_clip_pin, "حفظ في المحفوظة", onClick =  {
                val items = (snippetPrefs.getStringSet("items", emptySet()) ?: emptySet()).toMutableSet()
                items.add(entry)
                snippetPrefs.edit().putStringSet("items", items).apply()
                ensureSnippetFolder(entry)
                showToolbarMessage("تم حفظ النص في المحفوظة.")
                setInputView(onCreateInputView())
            }), LinearLayout.LayoutParams(dp(32), dp(32)))
            actions.addView(iconBtn(R.drawable.ic_clip_delete, "إزالة من النسخ الحديثة", onClick =  {
                val storedTexts = historyAllEntries.map { it.text }
                val storedImages = historyPrefs.getStringSet(
                    ClipboardImagePersistence.KEY_IMAGES, emptySet()
                ) ?: emptySet()
                if (ClipboardTypePolicy.deleteDecision(
                        ClipboardTypePolicy.ContentType.TEXT,
                        entry,
                        storedTexts,
                        storedImages
                    ) != ClipboardTypePolicy.DeleteDecision.ALLOWED
                ) return@iconBtn
                clipboardCaptureRequestId += 1
                val keptEntries = ClipboardTextHistoryPolicy.delete(historyAllEntries, entry)
                clipboardEntriesCache = keptEntries
                clipboardTextKeyCache.remove(entry)
                // Serialize the persisted rewrite with background capture/cleanup.
                clipboardExecutor.execute {
                    writeClipboardTextHistory(historyPrefs, keptEntries)
                    handler.post {
                        if (isClipboardPanelVisible && isInputViewShown) {
                            setInputView(onCreateInputView())
                        }
                    }
                }
            }), LinearLayout.LayoutParams(dp(32), dp(32)))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(body)
                addView(actions)
                addView(timeLabel(historyItem.copiedAtMs), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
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
            val imageDir = java.io.File(filesDir, "clipboard-images")
            // No arbitrary 1 KB filter: small valid images must still preview.
            // Missing/empty files are excluded; damaged files show a broken
            // placeholder and cannot be inserted until a valid preview exists.
            val imageNow = System.currentTimeMillis()
            val imageMaxAgeHours = KeyboardPrefs.getClipboardImageRetentionHours(this)
            val imageNames = (historyPrefs.getStringSet("images", emptySet()) ?: emptySet())
                .filter { name ->
                    if (!ClipboardTypePolicy.isSafeImageName(name)) return@filter false
                    val candidate = java.io.File(imageDir, name)
                    if (!candidate.isFile || candidate.length() <= 0L) return@filter false
                    val normalizedModified = ClipboardRetentionPolicy.normalizeTimestamp(
                        candidate.lastModified(),
                        imageNow
                    )
                    !ClipboardRetentionPolicy.isExpired(normalizedModified, imageNow, imageMaxAgeHours)
                }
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
                imageNames.forEach { name ->
                    val file = java.io.File(imageDir, name)
                    if (!file.exists()) return@forEach
                    val thumb = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        // Opaque dark plate: a decode failure must read as a
                        // deliberate placeholder, never a blank white square.
                        background = GradientDrawable().apply {
                            cornerRadius = dp(9).toFloat()
                            setColor(Color.rgb(22, 23, 28))
                            setStroke(dp(1), Color.argb(0x40, 0xFF, 0xFF, 0xFF))
                        }
                        setImageResource(android.R.drawable.ic_menu_gallery)
                        imageTintList = android.content.res.ColorStateList.valueOf(
                            getColor(R.color.mozera_text_secondary)
                        )
                        contentDescription = "جاري تحميل صورة من الحافظة"
                        tag = name
                        setOnClickListener { insertClipboardImage(name) }
                        // Real content thumbnail: keep its own colours. The Honor
                        // adaptive label recolour applies a SRC_IN filter to
                        // plain ImageViews and would turn the whole tile into a
                        // solid label-coloured (white/blank) block.
                        HonorGlassBridge.keepOwnColors(this)
                    }
                    fun applyBitmap(bitmap: android.graphics.Bitmap) {
                        thumb.colorFilter = null
                        thumb.imageTintList = null
                        thumb.setPadding(0, 0, 0, 0)
                        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
                        thumb.setImageBitmap(bitmap)
                        thumb.contentDescription = "صورة من الحافظة"
                    }
                    fun showBrokenPlaceholder() {
                        // Explicit error state: dark plate + gallery icon + red
                        // mark — clearly "cannot preview", never blank white.
                        // Reset any layout/tint left from a previously bound image.
                        thumb.colorFilter = null
                        thumb.scaleType = ImageView.ScaleType.FIT_CENTER
                        thumb.setPadding(dp(12), dp(12), dp(12), dp(12))
                        thumb.setImageResource(android.R.drawable.ic_menu_gallery)
                        thumb.imageTintList = android.content.res.ColorStateList.valueOf(
                            getColor(R.color.mozera_accent_soft)
                        )
                        thumb.contentDescription = "تعذر عرض هذه الصورة"
                        thumb.background = GradientDrawable().apply {
                            cornerRadius = dp(9).toFloat()
                            setColor(Color.rgb(34, 22, 26))
                            setStroke(dp(1), Color.argb(0x88, 0xFF, 0x6E, 0x7A))
                        }
                    }
                    // Shared single-flight validated preview path: binds only
                    // a real decoded image for this exact file metadata, and
                    // shows the broken placeholder on missing/damaged content.
                    requestClipboardPreview(file) { bm ->
                        // Never bind a late decode to a recycled/other tile.
                        if (ClipboardThumbnailDecodePolicy.isStaleBinding(thumb.tag, name)) {
                            return@requestClipboardPreview
                        }
                        if (ClipboardThumbnailDecodePolicy.isValid(bm) && bm != null) {
                            applyBitmap(bm)
                        } else {
                            showBrokenPlaceholder()
                        }
                    }
                    val pinned = historyPrefs.getStringSet("pinned_images", emptySet()) ?: emptySet()
                    val tileActions = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    tileActions.addView(iconBtn(R.drawable.ic_clip_pin,
                        if (name in pinned) "إلغاء التثبيت" else "تثبيت",
                        highlighted = name in pinned, onClick =  {
                            val updated = (historyPrefs.getStringSet("pinned_images", emptySet()) ?: emptySet()).toMutableSet()
                            if (!updated.add(name)) updated.remove(name)
                            historyPrefs.edit().putStringSet("pinned_images", updated).apply()
                            setInputView(onCreateInputView())
                        }), LinearLayout.LayoutParams(0, dp(30), 1f))
                    tileActions.addView(iconBtn(R.drawable.ic_clip_insert, "إدراج الصورة", onClick =  {
                        insertClipboardImage(name)
                    }), LinearLayout.LayoutParams(0, dp(30), 1f))
                    tileActions.addView(iconBtn(R.drawable.ic_clip_delete, "حذف الصورة", onClick =  {
                        deleteClipboardImage(name)
                    }), LinearLayout.LayoutParams(0, dp(30), 1f))
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(2), dp(2), dp(2), dp(2))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(10).toFloat()
                            setColor(Color.rgb(26, 27, 32))
                            setStroke(dp(1), Color.argb(0x38, 0xFF, 0xFF, 0xFF))
                        }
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
                imageExecutor.execute {
                    val clipUri = runCatching { clipboardManager.primaryClip?.getItemAt(0)?.uri }.getOrNull()
                    if (clipUri == null) {
                        handler.post { showToolbarMessage("انسخ صورة أولاً، أو اختر صورة من الجهاز.") }
                        return@execute
                    }
                    val saved = runCatching {
                        saveClipboardImage(clipUri, forceImport = true)
                    }.getOrDefault(false)
                    if (saved) handler.post {
                        if (isClipboardPanelVisible) setInputView(onCreateInputView())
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
            actions.addView(iconBtn(R.drawable.ic_clip_pin,
                if (item in pinnedSnippets) "إلغاء التثبيت" else "تثبيت",
                highlighted = item in pinnedSnippets, onClick =  {
                    val updated = pinnedSnippets.toMutableSet()
                    if (!updated.add(item)) updated.remove(item)
                    snippetPrefs.edit().putStringSet("pinned", updated).apply()
                    setInputView(onCreateInputView())
                }), LinearLayout.LayoutParams(dp(32), dp(32)))
            actions.addView(iconBtn(R.drawable.ic_clip_edit, "تعديل", onClick =  {
                clipboardEditingSnippet = item
                setInputView(onCreateInputView())
            }), LinearLayout.LayoutParams(dp(32), dp(32)))
            if (activeFolder != "*" || clipboardPendingMove != null) {
                actions.addView(mini("⇄", onClick =  {
                    clipboardPendingMove = if (clipboardPendingMove == item) null else item
                    setInputView(onCreateInputView())
                }))
            }
            actions.addView(iconBtn(R.drawable.ic_clip_delete, "حذف", onClick =  {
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
            }), LinearLayout.LayoutParams(dp(32), dp(32)))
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

    internal fun LiquidGlassImeService.getSnippetFolderAssignments(): Map<String, String> {
        val prefs = getSharedPreferences("mozera_saved_snippets", Context.MODE_PRIVATE)
        return ClipboardFolderPolicy.decodeAssignments(
            prefs.getStringSet("folder_assignments", emptySet()) ?: emptySet()
        )
    }

    internal fun LiquidGlassImeService.ensureSnippetFolder(snippet: String) {
        val prefs = getSharedPreferences("mozera_saved_snippets", Context.MODE_PRIVATE)
        val folders = ClipboardFolderPolicy.sanitizeFolders(
            prefs.getStringSet("folders", emptySet()) ?: emptySet()
        )
        val assignments = ClipboardFolderPolicy.assign(
            getSnippetFolderAssignments(), snippet, ClipboardFolderPolicy.DEFAULT_FOLDER
        )
        prefs.edit().putStringSet("folders", folders)
            .putStringSet("folder_assignments", ClipboardFolderPolicy.encodeAssignments(assignments)).apply()
    }

    internal fun LiquidGlassImeService.loadClipboardThumbnail(file: File): android.graphics.Bitmap? {
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 240 || bounds.outHeight / sample > 240) {
                sample *= 2
            }
            val options = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
    }


    internal fun LiquidGlassImeService.hasScreenshotPermission(): Boolean {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
            android.Manifest.permission.READ_MEDIA_IMAGES
        else android.Manifest.permission.READ_EXTERNAL_STORAGE
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    internal fun LiquidGlassImeService.maybeObserveScreenshots() {
        if (!KeyboardPrefs.isScreenshotImportEnabled(this) || !hasScreenshotPermission()) {
            if (KeyboardPrefs.isScreenshotImportEnabled(this) && !hasScreenshotPermission()) {
                showToolbarMessage("لقطات الشاشة تحتاج إذن الصور — فعّله من إعدادات الكيبورد.")
            }
            handler.removeCallbacks(screenshotRetryShort)
            handler.removeCallbacks(screenshotRetryLong)
            screenshotObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
            screenshotObserver = null
            return
        }
        if (screenshotObserver == null) {
            val observer = object : android.database.ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    // Coalesced discovery on its own executor; never on main.
                    requestScreenshotImport()
                }
            }
            runCatching {
                contentResolver.registerContentObserver(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer
                )
            }
            screenshotObserver = observer
        }
        // Always re-evaluate on open/reopen even when the observer is already
        // registered: catches captures made while the keyboard was closed and
        // any missed observer event without continuous background monitoring.
        requestScreenshotImport()
        handler.removeCallbacks(screenshotRetryShort)
        handler.removeCallbacks(screenshotRetryLong)
        // Bounded lifecycle-tied retries catch MediaStore indexing lag shortly
        // after a capture. Both are cancelled when the keyboard closes.
        handler.postDelayed(screenshotRetryShort, 600L)
        handler.postDelayed(screenshotRetryLong, 1800L)
    }

    internal fun LiquidGlassImeService.requestScreenshotImport() {
        if (!isImeSessionActive) return
        if (!ScreenshotImportPolicy.shouldRun(
                KeyboardPrefs.isScreenshotImportEnabled(this), hasScreenshotPermission()
            )
        ) return
        if (!screenshotDiscoveryGate.begin()) return
        screenshotExecutor.execute {
            while (true) {
                runCatching { importLatestScreenshot() }
                val again = screenshotDiscoveryGate.end()
                if (!again || !isImeSessionActive) {
                    if (again) screenshotDiscoveryGate.reset()
                    break
                }
            }
        }
    }

    /**
     * Imports every NEW screenshot added since the last import (not only the
     * single newest one — user audit risk 1). Uses RELATIVE_PATH on Android
     * 10+ instead of the deprecated MediaStore.DATA column, with a DATA
     * fallback only for older supported versions.
     */
    internal fun LiquidGlassImeService.importLatestScreenshot() {
        if (!ScreenshotImportPolicy.shouldRun(KeyboardPrefs.isScreenshotImportEnabled(this), hasScreenshotPermission())) return
        try {
            val clipPrefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
            val uri = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val pathColumn = if (modern) {
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH
            } else {
                @Suppress("DEPRECATION")
                android.provider.MediaStore.MediaColumns.DATA
            }
            val dateAddedColumn = android.provider.MediaStore.Images.Media.DATE_ADDED
            val idColumn = android.provider.MediaStore.Images.Media._ID
            val projection = arrayOf(idColumn, dateAddedColumn, pathColumn)
            val selection = "$pathColumn LIKE ? OR $pathColumn LIKE ?"
            val baseArgs = arrayOf("%Screenshot%", "%screenshot%")

            fun queryRows(
                querySelection: String,
                queryArgs: Array<String>,
                sortOrder: String,
                maxRows: Int
            ): ScreenshotQueryResult = readScreenshotQuery(dateAddedColumn, idColumn, maxRows) {
                val cursor = contentResolver.query(
                    uri, projection, querySelection, queryArgs, sortOrder
                ) ?: return@readScreenshotQuery null
                object : ScreenshotRowCursor {
                    override fun columnIndexOrThrow(columnName: String): Int =
                        cursor.getColumnIndexOrThrow(columnName)
                    override fun moveToNext(): Boolean = cursor.moveToNext()
                    override fun getLong(columnIndex: Int): Long = cursor.getLong(columnIndex)
                    override fun close() {
                        runCatching { cursor.close() }
                    }
                }
            }

            val mediaQuery = object : ScreenshotMediaQuery {
                override fun queryNewest(limit: Int): ScreenshotQueryResult =
                    queryRows(selection, baseArgs, "$dateAddedColumn DESC, $idColumn DESC", limit)

                override fun queryNewer(
                    cursorMs: Long,
                    cursorId: Long,
                    scanLimit: Int
                ): ScreenshotQueryResult {
                    var scanSelection = "($selection)"
                    val scanArgs = baseArgs.toMutableList()
                    if (cursorMs > 0L || cursorId > 0L) {
                        val cursorSeconds = cursorMs / 1000L
                        scanSelection += " AND ($dateAddedColumn > ? OR ($dateAddedColumn = ? AND $idColumn > ?))"
                        scanArgs += cursorSeconds.toString()
                        scanArgs += cursorSeconds.toString()
                        scanArgs += cursorId.toString()
                    }
                    return queryRows(
                        scanSelection,
                        scanArgs.toTypedArray(),
                        "$dateAddedColumn ASC, $idColumn ASC",
                        scanLimit
                    )
                }
            }

            val store = object : ScreenshotDiscoveryStore {
                override fun load(): ScreenshotDiscoveryState = ScreenshotDiscoveryState(
                    cursorMs = clipPrefs.getLong("last_screenshot_import", 0L),
                    cursorId = clipPrefs.getLong("last_screenshot_import_id", 0L),
                    schemaVersion = clipPrefs.getInt("screenshot_discovery_schema", 0),
                    failedEntries = clipPrefs.getStringSet("screenshot_failed_imports", emptySet())
                        ?: emptySet()
                )

                override fun save(state: ScreenshotDiscoveryState): Boolean = clipPrefs.edit()
                    .putLong("last_screenshot_import", state.cursorMs)
                    .putLong("last_screenshot_import_id", state.cursorId)
                    .putStringSet("screenshot_failed_imports", state.failedEntries)
                    .putInt("screenshot_discovery_schema", state.schemaVersion)
                    .commit()
            }

            val importer: (Long, Long) -> Boolean = { _, id ->
                val imageUri = android.content.ContentUris.withAppendedId(uri, id)
                saveClipboardImage(imageUri, showFeedback = false, forceImport = true)
            }

            // Explicit query results distinguish query failure from an empty
            // gallery; persistence only happens inside the runner after a
            // complete valid query snapshot.
            ScreenshotDiscoveryRunner(mediaQuery, store, importer).run()
        } catch (t: Throwable) {
            // Gallery unreadable: keep the keyboard alive and state untouched.
        }
    }

    /**
     * A tile that decodes to a single flat color is a broken/blank source —
     * never render it (the user saw solid white squares: "مشكلة الصور زي ما
     * هي"). Real photos always have variance across sampled pixels.
     */
    internal fun LiquidGlassImeService.isUniformBitmap(bm: android.graphics.Bitmap?): Boolean {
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

    /**
     * Display thumbnail loader: decodes a downsampled bitmap for the grid.
     * Uniform (flat white/blank) bitmaps are returned as null so the tile
     * shows the explicit broken placeholder instead of a white rectangle.
     */
    internal fun LiquidGlassImeService.decodeSampledBitmapForDisplay(
        path: String,
        reqW: Int,
        reqH: Int
    ): android.graphics.Bitmap? =
        decodeValidatedClipboardPreview(java.io.File(path), maxOf(reqW, reqH))

    /** Downsampled thumbnail loader for the clipboard image row. */
    internal fun LiquidGlassImeService.decodeSampledBitmap(path: String, reqW: Int, reqH: Int): android.graphics.Bitmap? = try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
            sample *= 2
        }
        android.graphics.BitmapFactory.decodeFile(
            path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        )
    } catch (t: Throwable) { null }

    /** Shared implementation for both insertion overloads. */
    internal fun LiquidGlassImeService.insertClipboardImage(file: java.io.File): Boolean {
        if (isSensitiveEditor()) {
            showToolbarMessage("إدراج الصور متوقف داخل الحقول الحساسة.")
            return false
        }
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N_MR1) {
            showToolbarMessage("إدراج الصور يحتاج Android 7.1 أو أحدث.")
            return false
        }
        if (!file.isFile || !file.canRead() || file.length() <= 0L) {
            showToolbarMessage("ملف الصورة لم يعد موجودًا. أعد إضافته إلى الحافظة.")
            return false
        }
        // Only the file whose current bytes produced the shown preview may be
        // inserted. Failed/corrupt files never reach commitContent; a still
        // decoding preview is requested and the tap is safely rejected.
        val previewState = clipboardPreviewState(file)
        if (previewState == ClipboardImagePreviewPolicy.PreviewState.MISSING) {
            showToolbarMessage("ملف الصورة لم يعد موجودًا. أعد إضافته إلى الحافظة.")
            return false
        }
        if (previewState == ClipboardImagePreviewPolicy.PreviewState.FAILED) {
            showToolbarMessage("تعذر إدراج الصورة: الملف تالف أو غير مكتمل.")
            return false
        }
        if (previewState == ClipboardImagePreviewPolicy.PreviewState.LOADING) {
            requestClipboardPreview(file) { _ -> }
            showToolbarMessage("جاري تجهيز الصورة…")
            return false
        }
        // Actual format comes from validated file content; the extension is
        // never trusted and image/* is never sent as a detected type.
        val mime = ClipboardImageFormatPolicy.detect(readClipboardImageHeader(file))
        if (mime == null || !ClipboardImagePolicy.isSupportedImageMime(mime)) {
            showToolbarMessage("صيغة الصورة غير مدعومة.")
            return false
        }
        val editorMimes = currentInputEditorInfo?.contentMimeTypes
        if (ClipboardImageMimePolicy.editorDecision(mime, editorMimes) ==
            ClipboardImageMimePolicy.EditorMimeDecision.DECLARED_INCOMPATIBLE
        ) {
            showToolbarMessage("التطبيق المفتوح لا يدعم استقبال الصور من لوحة المفاتيح.")
            return false
        }
        val connection = currentInputConnection
        if (connection == null) {
            showToolbarMessage("لا يوجد حقل كتابة نشط لإدراج الصورة.")
            return false
        }
        if (file.name.isBlank() || !clipboardImageInserting.add(file.name)) {
            showToolbarMessage("جاري إدراج الصورة…")
            return false
        }
        try {
            val now = android.os.SystemClock.elapsedRealtime()
            if (ClipboardImageInsertionPolicy.isDuplicateTap(
                    clipboardImageLastInsertMs[file.name] ?: 0L, now
                )
            ) {
                showToolbarMessage("تم إدراج الصورة بالفعل.")
                return false
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, "$packageName.fileprovider", file
            )
            val info = android.view.inputmethod.InputContentInfo(
                uri, android.content.ClipDescription("MOZERA clipboard image", arrayOf(mime)), null
            )
            val flags = android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
            val inserted = connection.commitContent(info, flags, null)
            if (inserted) {
                if (clipboardImageLastInsertMs.size > 64) clipboardImageLastInsertMs.clear()
                clipboardImageLastInsertMs[file.name] = now
                clipboardChipActive = false
                clipboardChipImageName = null
                clipboardChipThumbnail = null
                clipboardChipThumbnailName = null
            } else {
                // commitContent false only means the editor refused the request;
                // the card stays available for another app or a safe retry.
                showToolbarMessage("التطبيق المفتوح لم يقبل إدراج الصورة.")
            }
            return inserted
        } catch (t: Throwable) {
            showToolbarMessage("تعذر إدراج الصورة: " + (t.localizedMessage ?: "خطأ غير معروف"))
            return false
        } finally {
            clipboardImageInserting.remove(file.name)
        }
    }

    internal fun LiquidGlassImeService.deleteClipboardImage(name: String) {
        // Reject unsafe identifiers immediately; the stored-entry check runs off main.
        if (!ClipboardTypePolicy.isSafeImageName(name)) return
        val prefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
        imageExecutor.execute {
            val storedImages = prefs.getStringSet(
                ClipboardImagePersistence.KEY_IMAGES, emptySet()
            ) ?: emptySet()
            val storedTexts = runCatching {
                readRawClipboardTextEntries(prefs).map { it.text }
            }.getOrDefault(emptyList())
            if (ClipboardTypePolicy.deleteDecision(
                    ClipboardTypePolicy.ContentType.IMAGE,
                    name,
                    storedTexts,
                    storedImages
                ) != ClipboardTypePolicy.DeleteDecision.ALLOWED
            ) return@execute
            val directory = File(filesDir, "clipboard-images")
            val file = File(directory, name)
            val thumbKey = ClipboardThumbnailCachePolicy.key(name, file.length(), file.lastModified())
            val deleted = ClipboardImagePersistence.deleteImage(prefs, directory, name)
            if (!deleted) return@execute
            invalidateClipboardPreviewState(name, thumbKey)
            clipboardImageLastInsertMs.remove(name)
            handler.post {
                if (clipboardChipImageName == name) {
                    clipboardChipActive = false
                    clipboardChipImageName = null
                    clipboardChipThumbnail = null
                    clipboardChipThumbnailName = null
                    updateSmartSuggestions()
                }
                if (isClipboardPanelVisible && isInputViewShown) setInputView(onCreateInputView())
            }
        }
    }

    internal fun LiquidGlassImeService.saveClipboardImage(source: Uri, showFeedback: Boolean = true, forceImport: Boolean = false): Boolean {
        var destination: File? = null
        var temp: File? = null
        return try {
            synchronized(clipboardImageStorageLock) {
                val directory = File(filesDir, "clipboard-images").apply { mkdirs() }
                val prefs = getSharedPreferences("mozera_smart_clipboard", Context.MODE_PRIVATE)
                val previousUri = prefs.getString("last_clipboard_image_uri", null)
                if (!ClipboardImageCapturePolicy.shouldCapture(source.toString(), previousUri, forceImport)) {
                    return false
                }
                val stamp = System.currentTimeMillis()
                val tmp = File(directory, "mozera_${stamp}_${System.nanoTime() % 100000}.tmp")
                temp = tmp
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                contentResolver.openInputStream(source)?.use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            totalBytes += count
                            if (!ClipboardImagePolicy.isWithinSizeLimit(totalBytes)) {
                                throw IllegalStateException("حجم الصورة أكبر من الحد المسموح (20 ميجابايت)")
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: throw IllegalStateException("تعذر قراءة الصورة المنسوخة")
                if (tmp.length() == 0L) throw IllegalStateException("ملف الصورة فارغ")
                // Actual format and integrity come from validated file content
                // (structure check + bounded real decode), never from metadata
                // or a filename extension.
                val detectedMime = validateClipboardImageFile(tmp)
                    ?: throw IllegalArgumentException("صيغة الصورة غير مدعومة أو البيانات تالفة")
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                val dedupeKey = ClipboardImagePolicy.dedupeKey(tmp.length(), hash)
                val extension = ClipboardImagePolicy.extensionForMime(detectedMime)
                var finalFile = File(directory, "mozera_${stamp}_${System.nanoTime() % 100000}$extension")
                var suffix = 1
                while (finalFile.exists()) {
                    finalFile = File(directory, "mozera_${stamp}_${System.nanoTime() % 100000}_${suffix++}$extension")
                }
                if (!tmp.renameTo(finalFile)) {
                    throw IllegalStateException("تعذر حفظ الصورة")
                }
                temp = null
                destination = finalFile
                // Shared production persistence path: reconcile, deduplicate by
                // content key, commit new state, then delete evicted/orphans.
                val outcome = ClipboardImagePersistence.storeImageFile(
                    prefs, directory, finalFile, dedupeKey, lastUri = source.toString()
                )
                destination = null
                if (outcome == ClipboardImagePersistence.StoreOutcome.DUPLICATE) return true
                if (outcome == ClipboardImagePersistence.StoreOutcome.FAILED) return false
                handler.post {
                    clipboardChipActive = true
                    clipboardChipAtMs = android.os.SystemClock.elapsedRealtime()
                    clipboardChipImageName = finalFile.name
                    updateSmartSuggestions()
                    if (isClipboardPanelVisible && isInputViewShown) {
                        setInputView(onCreateInputView())
                    }
                }
                if (showFeedback) showToolbarMessage("تم استيراد الصورة إلى الحافظة الذكية")
                true
            }
        } catch (error: Exception) {
            temp?.delete()
            destination?.delete()
            if (showFeedback) {
                showToolbarMessage("تعذر استيراد الصورة: " + (error.localizedMessage ?: "تحقق من صلاحية الوصول"))
            }
            false
        }
    }

    internal fun LiquidGlassImeService.insertClipboardImage(fileName: String): Boolean {
        val imageFile = File(File(filesDir, "clipboard-images"), fileName)
        return insertClipboardImage(imageFile)
    }

    /**
     * Inline text-edit row (v25): the old AlertDialog never opened inside an
     * IME window — copy/cut/paste/select-all now live in this glass strip.
     */
