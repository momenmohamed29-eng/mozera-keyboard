package com.liquidglass.keyboard

/** Emoji grid panel (v26 split from LiquidGlassImeService). */

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.text.Editable
import android.text.TextWatcher

    internal fun LiquidGlassImeService.createEmojiPanel(targetHeightPx: Int = 0): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(5), dp(2), dp(4))
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heading.addView(makeActionButton("ABC") {
            val previous = emojiPreviousLanguageId
            if (!previous.isNullOrBlank()) {
                KeyboardPrefs.setLanguageId(this@createEmojiPanel, previous)
            }
            emojiPreviousLanguageId = null
            isEmojiPanelVisible = false
            setInputView(onCreateInputView())
        }.apply { textSize = 12f }, LinearLayout.LayoutParams(dp(44), dp(40)))
        heading.addView(TextView(this).apply {
            text = "الإيموجي"
            textSize = 16f
            setTextColor(getColor(R.color.mozera_text_primary))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))

        // Search field (repair group 8): filter emojis by Arabic/English keywords.
        val search = EditText(this).apply {
            hint = "ابحث عن إيموجي…"
            setSingleLine(true)
            setText(emojiSearchQuery)
            setSelection(emojiSearchQuery.length)
            setTextColor(getColor(R.color.mozera_text_primary))
            setHintTextColor(getColor(R.color.mozera_text_secondary))
            textSize = 13f
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = glassKeyDrawable(false, false)
            layoutDirection = if (currentLanguage.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        panel.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
            leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(2); bottomMargin = dp(2)
        })

        heading.addView(makeActionButton("★") {
            selectedEmojiCategory = "المفضلة"
            setInputView(onCreateInputView())
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
        panel.addView(heading)

        val prefs = getSharedPreferences("mozera_emoji", Context.MODE_PRIVATE)
        val recentsRaw = prefs.getString("recent", "").orEmpty()
        // Frequency-tracked recents: store "emoji:count" pairs.
        val freqMap = LinkedHashMap(EmojiFrequencyPolicy.decode(recentsRaw))
        val recents = EmojiFrequencyPolicy.sortedByFrequency(freqMap)
        val frequentlyUsed = EmojiFrequencyPolicy.topN(freqMap, 32)
        val favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toList().sorted()
        val recentsHeading = EmojiHeadingPolicy.recents(currentLanguage.isArabic)
        val frequentlyUsedHeading = EmojiHeadingPolicy.frequentlyUsed(currentLanguage.isArabic)
        val categories = LinkedHashMap<String, List<String>>().apply {
            put(frequentlyUsedHeading, frequentlyUsed)
            put(recentsHeading, recents)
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
            recentsHeading to "🕘", frequentlyUsedHeading to "🔥", "المفضلة" to "⭐", "الوجوه" to "😀",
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
                leftMargin = dp(2); rightMargin = dp(2)
            })
        }
        categoryScroll.addView(categoryRow)
        panel.addView(categoryScroll)

        val gridScroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = if (targetHeightPx > 0) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(224))
            }
            minimumHeight = dp(1)
        }
        val grid = GridLayout(this).apply {
            columnCount = 8
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
            setPadding(dp(2), dp(3), dp(2), dp(3))
        }

        // Search filter: when query is non-blank, search across all categories using
        // EmojiSearchPolicy (multilingual keyword matching).
        val keywordMap = EmojiSearchPolicy.defaultKeywords()
        fun matchesQuery(emoji: String, query: String): Boolean {
            if (EmojiSearchPolicy.isBlankQuery(query)) return true
            val results = EmojiSearchPolicy.search(query, keywordMap)
            return emoji in results
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                emojiSearchQuery = s?.toString().orEmpty()
                handler.post { setInputView(onCreateInputView()) }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val currentQuery = emojiSearchQuery
        val sourceList = if (currentQuery.isNotBlank()) {
            categories.values.flatten().distinct()
        } else {
            categories[selectedEmojiCategory].orEmpty()
        }
        sourceList.filter { matchesQuery(it, currentQuery) }.forEach { emoji ->
            val item = TextView(this).apply {
                text = emoji
                textSize = 27f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.mozera_text_primary))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    currentInputConnection?.commitText(emoji, 1)
                    lastInsertedEmoji = emoji
                    // Track frequency for recents once per selection.
                    val updated = EmojiFrequencyPolicy.increment(freqMap, emoji)
                    val encoded = EmojiFrequencyPolicy.encode(updated)
                    prefs.edit().putString("recent", encoded).apply()
                }
                setOnLongClickListener {
                    // Delete: remove from recents/favorites.
                    val updatedCounts = EmojiFrequencyPolicy.decode(prefs.getString("recent", "").orEmpty())
                        .toMutableMap().apply { remove(emoji) }
                    prefs.edit().putString("recent", EmojiFrequencyPolicy.encode(updatedCounts)).apply()
                    val favs = prefs.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
                    favs.remove(emoji)
                    prefs.edit().putStringSet("favorites", favs).apply()
                    showToolbarMessage("تم حذف $emoji")
                    selectedEmojiCategory = selectedEmojiCategory // keep category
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
        val repeatRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(2))
        }
        EmojiRepeatPolicy.REPEAT_COUNTS.forEach { count ->
            repeatRow.addView(makeActionButton(EmojiRepeatPolicy.label(count)) {
                val emoji = lastInsertedEmoji ?: return@makeActionButton
                currentInputConnection?.commitText(EmojiRepeatPolicy.repeat(emoji, count), 1)
                // Count one insertion event, not [count] events.
                val updated = EmojiFrequencyPolicy.increment(freqMap, emoji)
                prefs.edit().putString("recent", EmojiFrequencyPolicy.encode(updated)).apply()
            }.apply { textSize = 12f }, LinearLayout.LayoutParams(dp(44), dp(32)).apply {
                leftMargin = dp(3); rightMargin = dp(3)
            })
        }
        panel.addView(repeatRow)

        panel.addView(TextView(this).apply {
            text = "اضغط لإدراج • اضغط مطولًا للحذف • ابحث أعلاه"
            textSize = 10f
            setTextColor(getColor(R.color.mozera_text_primary))
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(2))
        })
        return panel
    }