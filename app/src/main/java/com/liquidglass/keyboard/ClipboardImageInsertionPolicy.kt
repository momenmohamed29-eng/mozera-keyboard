package com.liquidglass.keyboard

/**
 * Pure rules for preventing duplicate image insertion.
 *
 * Pressing a tile (or the suggestion chip) more than once while a previous
 * commitContent call is still in flight must not start a second insertion.
 * The policy operates on the set of file names currently being inserted.
 */
object ClipboardImageInsertionPolicy {
    fun canStart(inserting: Set<String>, fileName: String): Boolean =
        fileName.isNotBlank() && fileName !in inserting

    fun start(inserting: Set<String>, fileName: String): Set<String> =
        if (canStart(inserting, fileName)) inserting + fileName else inserting

    fun finish(inserting: Set<String>, fileName: String): Set<String> =
        inserting - fileName
}
