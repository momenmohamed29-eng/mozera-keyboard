package com.liquidglass.keyboard

object ClipboardTypePolicy {
    fun isImage(mimeType: String?): Boolean = mimeType?.startsWith("image/") == true

    fun isText(mimeType: String?): Boolean =
        mimeType == null || mimeType.startsWith("text/") || mimeType == "application/x-protobuf"

    fun typeLabel(type: ClipboardRetentionPolicy.Type): String = when (type) {
        ClipboardRetentionPolicy.Type.TEXT -> "text"
        ClipboardRetentionPolicy.Type.IMAGE -> "image"
        ClipboardRetentionPolicy.Type.OTHER -> "other"
    }

    fun canDelete(type: ClipboardRetentionPolicy.Type): Boolean = when (type) {
        ClipboardRetentionPolicy.Type.TEXT,
        ClipboardRetentionPolicy.Type.IMAGE,
        ClipboardRetentionPolicy.Type.OTHER -> true
    }

    fun deleteKey(name: String, type: ClipboardRetentionPolicy.Type): String = "${typeLabel(type)}:$name"
}
