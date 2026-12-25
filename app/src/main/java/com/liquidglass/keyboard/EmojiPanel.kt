package com.liquidglass.keyboard

/**
 * Emoji grid panel (v26 split from LiquidGlassImeService — the4,100-line monolith
 * the user flagged: "ملف حجمه كبير جدا بدون سبب").
 */
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

    internal fun LiquidGlassImeService.createEmojiPanel(targetHeightPx: Int = 0): View {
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

        val prefs = getSharedPreferences("mozera_emoji", Context.MODE_PRIVATE)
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
            // Fill the remaining height after the heading, category row and
            // footer. When a captured keyboard height is available the panel
            // root's height is fixed by the caller, so weight=1f distributes
            // the leftover space. Otherwise fall back to the original dp(224)
            // so the panel still renders before the first measurement.
            layoutParams = if (targetHeightPx > 0) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(224))
            }
            // Safety floor: never let the grid area collapse to zero or
            // negative when the captured keyboard height is small (e.g. a
            // large key-height preference). weight=1f normally derives this,
            // but the floor guards the edge case.
            minimumHeight = dp(1)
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
