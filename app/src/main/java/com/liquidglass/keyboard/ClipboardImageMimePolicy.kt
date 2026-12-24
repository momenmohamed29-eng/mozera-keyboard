package com.liquidglass.keyboard

/**
 * Matches an actually detected concrete image MIME type against the editor's
 * declared `contentMimeTypes`.
 *
 * Accepted declarations: an exact concrete type such as image/png, or the
 * valid image wildcard declaration. Malformed or non-image declarations
 * (empty, full wildcard, bare type, trailing slash, parameters) are ignored.
 */
object ClipboardImageMimePolicy {
    private val concreteMime = Regex("^image/[a-z0-9][a-z0-9.+-]*$")

    fun isConcreteImageMime(mime: String?): Boolean {
        val normalized = mime?.trim()?.lowercase() ?: return false
        return concreteMime.matches(normalized)
    }

    fun isValidDeclaration(declared: String?): Boolean {
        val normalized = declared?.trim()?.lowercase() ?: return false
        return normalized == "image/*" || isConcreteImageMime(normalized)
    }

    fun isCompatible(actualMime: String?, editorMimes: Array<String>?): Boolean {
        val actual = actualMime?.trim()?.lowercase() ?: return false
        if (!isConcreteImageMime(actual)) return false
        if (editorMimes == null || editorMimes.isEmpty()) return false
        return editorMimes.any { declaredRaw ->
            val declared = declaredRaw.trim().lowercase()
            if (!isValidDeclaration(declared)) return@any false
            declared == actual || declared == "image/*"
        }
    }
}
