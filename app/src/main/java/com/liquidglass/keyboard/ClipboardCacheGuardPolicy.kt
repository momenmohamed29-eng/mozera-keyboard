package com.liquidglass.keyboard

/**
 * Pure guards for clipboard cache concurrency:
 *  - stale request ids must not overwrite newer results;
 *  - a background decode must not clobber a cache already populated by a
 *    capture (or a user action).
 */
object ClipboardCacheGuardPolicy {
    fun isStale(requestId: Int, currentRequestId: Int): Boolean =
        requestId != currentRequestId

    fun shouldWriteCacheOnLoad(existingCache: List<*>?): Boolean =
        existingCache == null
}
