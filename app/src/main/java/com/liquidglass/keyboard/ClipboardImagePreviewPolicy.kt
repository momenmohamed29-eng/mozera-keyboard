package com.liquidglass.keyboard

/**
 * Pure rules for clipboard image preview validity and insertion gating.
 *
 * A preview is tied to the exact file metadata (size + last-modified) it was
 * decoded from. If the file is missing, empty, changed or failed to decode,
 * the preview must never be shown or inserted as a valid image.
 */
object ClipboardImagePreviewPolicy {
    enum class PreviewState { MISSING, FAILED, LOADING, READY }

    fun fingerprint(sizeBytes: Long, lastModifiedMs: Long): String =
        "$sizeBytes:$lastModifiedMs"

    fun state(
        fileExists: Boolean,
        fileLength: Long,
        validatedFingerprint: String?,
        currentFingerprint: String?,
        failedFingerprint: String?
    ): PreviewState {
        if (!fileExists || fileLength <= 0L) return PreviewState.MISSING
        if (currentFingerprint.isNullOrBlank()) return PreviewState.MISSING
        if (validatedFingerprint != null && validatedFingerprint == currentFingerprint) {
            return PreviewState.READY
        }
        if (failedFingerprint != null && failedFingerprint == currentFingerprint) {
            return PreviewState.FAILED
        }
        return PreviewState.LOADING
    }

    /** Only a decoded and validated preview may be inserted. */
    fun canInsert(state: PreviewState): Boolean = state == PreviewState.READY

    /** Only a not-yet-decoded preview should start background decode work. */
    fun canRequestPreview(state: PreviewState): Boolean = state == PreviewState.LOADING

    /** A failure is cached for the current fingerprint so decode is not retried in a loop. */
    fun shouldRememberFailure(fingerprint: String?): Boolean = !fingerprint.isNullOrBlank()
}
