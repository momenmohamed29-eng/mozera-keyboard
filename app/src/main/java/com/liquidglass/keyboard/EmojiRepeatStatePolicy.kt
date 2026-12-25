package com.liquidglass.keyboard

/**
 * Lifecycle rules for the emoji repeat buttons.
 *
 * `lastInsertedEmoji` is valid only while the SAME emoji panel session is
 * visible and the input session is active. Opening a panel or closing it
 * clears the state, so repeat can never reuse an emoji from an ended session.
 * Ordinary panel rebuilds (category switch, search typing, recents refresh)
 * keep the valid current emoji.
 */
object EmojiRepeatStatePolicy {
    /** One repeat tap is one insertion event, not [count] independent selections. */
    const val REPEAT_FREQUENCY_INCREMENT = 1

    fun onPanelOpened(): String? = null

    fun onEmojiSelected(emoji: String?): String? = emoji?.takeIf { it.isNotBlank() }

    fun onPanelClosed(): String? = null

    fun onLanguageSwitched(): String? = null

    fun onPanelRebuilt(lastEmoji: String?): String? = lastEmoji?.takeIf { it.isNotBlank() }

    fun canRepeat(lastEmoji: String?, panelVisible: Boolean, inputSessionActive: Boolean): Boolean =
        panelVisible && inputSessionActive && !lastEmoji.isNullOrBlank()

    fun repeatPayload(
        lastEmoji: String?,
        panelVisible: Boolean,
        inputSessionActive: Boolean,
        count: Int
    ): String? {
        if (!canRepeat(lastEmoji, panelVisible, inputSessionActive)) return null
        val emoji = lastEmoji ?: return null
        return EmojiRepeatPolicy.repeat(emoji, count)
    }

    fun repeatFrequencyIncrement(): Int = REPEAT_FREQUENCY_INCREMENT
}
