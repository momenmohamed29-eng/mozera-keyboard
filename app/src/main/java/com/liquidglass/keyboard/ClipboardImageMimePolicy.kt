package com.liquidglass.keyboard

object ClipboardImageMimePolicy {
    fun isCompatible(actualMime: String, editorMimes: Array<String>?): Boolean {
        if (editorMimes == null || editorMimes.isEmpty()) return false
        return editorMimes.any { declared ->
            declared == actualMime || declared == "image/*" ||
                (declared.endsWith("/*") && actualMime.startsWith(declared.substringBefore("*")))
        }
    }
}