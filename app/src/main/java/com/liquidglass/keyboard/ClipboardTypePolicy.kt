package com.liquidglass.keyboard

object ClipboardTypePolicy {
    enum class ContentType { TEXT, IMAGE, OTHER, UNKNOWN }
    enum class DeleteDecision { ALLOWED, UNSUPPORTED_TYPE, INVALID_IDENTIFIER, NOT_STORED }

    fun isImage(mimeType: String?): Boolean = mimeType?.startsWith("image/") == true

    fun isText(mimeType: String?): Boolean =
        mimeType == null || mimeType.startsWith("text/") || mimeType == "application/x-protobuf"

    fun contentTypeOf(mimeType: String?): ContentType = when {
        mimeType.isNullOrBlank() -> ContentType.UNKNOWN
        mimeType.startsWith("image/") -> ContentType.IMAGE
        mimeType.startsWith("text/") || mimeType == "application/x-protobuf" -> ContentType.TEXT
        else -> ContentType.OTHER
    }

    fun typeLabel(type: ClipboardRetentionPolicy.Type): String = when (type) {
        ClipboardRetentionPolicy.Type.TEXT -> "text"
        ClipboardRetentionPolicy.Type.IMAGE -> "image"
        ClipboardRetentionPolicy.Type.OTHER -> "other"
    }

    fun typeLabel(type: ContentType): String = when (type) {
        ContentType.TEXT -> "text"
        ContentType.IMAGE -> "image"
        ContentType.OTHER -> "other"
        ContentType.UNKNOWN -> "unknown"
    }

    /**
     * Image identifiers are plain file names inside the clipboard-images
     * directory. Path separators, parent traversal and control characters are
     * rejected before any file operation can run.
     */
    fun isSafeImageName(name: String?): Boolean {
        if (name.isNullOrBlank() || name.length > 255) return false
        if (name == "." || name == "..") return false
        if (name.contains('/') || name.contains('\\') || name.contains('\u0000')) return false
        return name.none { it.isISOControl() }
    }

    /**
     * Type-aware deletion decision based on the stored entry type and its
     * identifier. The identifier must exist in the store of the requested
     * type. A text identifier that matches a stored image name is rejected so
     * a text delete can never affect an image entry. Unsupported or unknown
     * types are always rejected explicitly.
     */
    fun deleteDecision(
        type: ContentType,
        identifier: String?,
        storedTextEntries: Collection<String>,
        storedImageNames: Collection<String>
    ): DeleteDecision {
        val id = identifier
        return when (type) {
            ContentType.TEXT -> when {
                id == null || id.isBlank() -> DeleteDecision.INVALID_IDENTIFIER
                id in storedImageNames -> DeleteDecision.INVALID_IDENTIFIER
                id in storedTextEntries -> DeleteDecision.ALLOWED
                else -> DeleteDecision.NOT_STORED
            }
            ContentType.IMAGE -> when {
                id == null || !isSafeImageName(id) -> DeleteDecision.INVALID_IDENTIFIER
                id in storedImageNames -> DeleteDecision.ALLOWED
                else -> DeleteDecision.NOT_STORED
            }
            ContentType.OTHER, ContentType.UNKNOWN -> DeleteDecision.UNSUPPORTED_TYPE
        }
    }

    fun deleteKey(name: String, type: ClipboardRetentionPolicy.Type): String = "${typeLabel(type)}:$name"
}
