package com.liquidglass.keyboard

/** How the IME must present the requested clipboard panel. */
internal enum class ClipboardPanelPresentation {
    /** Exact keyboard height is known: show the clipboard panel at that fixed height. */
    EXACT_PANEL,
    /** No valid keyboard measurement yet: keep the normal keyboard visible and defer the open. */
    KEEP_KEYBOARD
}

/**
 * Pure production decision for clipboard-panel presentation. The clipboard
 * panel never falls back to WRAP_CONTENT/content-sized height: without an
 * exact measured keyboard height the open is deferred until the normal
 * keyboard reports one.
 */
internal object ClipboardPanelPresentationPolicy {
    fun decide(resolvedPanelHeightPx: Int): ClipboardPanelPresentation =
        if (KeyboardHeightPolicy.hasExactPanelHeight(resolvedPanelHeightPx)) {
            ClipboardPanelPresentation.EXACT_PANEL
        } else {
            ClipboardPanelPresentation.KEEP_KEYBOARD
        }

    /**
     * True only when a deferred clipboard open should now request one rebuild:
     * the panel is requested, the open is still deferred, no rebuild is already
     * pending (coalescing prevents loops), and an exact height exists.
     */
    fun shouldScheduleDeferredOpen(
        panelRequested: Boolean,
        deferred: Boolean,
        rebuildScheduled: Boolean,
        resolvedPanelHeightPx: Int
    ): Boolean =
        panelRequested && deferred && !rebuildScheduled &&
            KeyboardHeightPolicy.hasExactPanelHeight(resolvedPanelHeightPx)
}
