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

    enum class EditorMimeDecision { DECLARED_COMPATIBLE, DECLARED_INCOMPATIBLE, UNDECLARED }

    /**
     * Many editors accept commitContent without declaring contentMimeTypes.
     * Only an explicit, valid declaration that excludes the image is treated
     * as incompatible; null/empty declarations still allow an attempt and let
     * the editor's commitContent result decide.
     */
    fun editorDecision(actualMime: String?, editorMimes: Array<String>?): EditorMimeDecision {
        val declared = editorMimes?.filter { it.isNotBlank() } ?: emptyList()
        if (declared.isEmpty()) return EditorMimeDecision.UNDECLARED
        if (isCompatible(actualMime, declared.toTypedArray())) {
            return EditorMimeDecision.DECLARED_COMPATIBLE
        }
        val validImageDeclarations = declared.filter { isValidDeclaration(it) }
        val hasNonImageMimeDeclaration = declared.any { raw ->
            val normalized = raw.trim().lowercase()
            concreteAnyMime.matches(normalized) && !normalized.startsWith("image/")
        }
        // Malformed-only declarations are ignored (attempt commitContent); a
        // concrete non-image declaration is an explicit refusal of images.
        return if (validImageDeclarations.isEmpty() && !hasNonImageMimeDeclaration) {
            EditorMimeDecision.UNDECLARED
        } else {
            EditorMimeDecision.DECLARED_INCOMPATIBLE
        }
    }

    private val concreteAnyMime = Regex("^[a-z0-9][a-z0-9.+-]*/[a-z0-9][a-z0-9.+-]*$")
}
