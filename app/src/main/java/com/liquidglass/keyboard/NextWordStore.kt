package com.liquidglass.keyboard

import android.content.Context
import java.util.concurrent.Executors
import javax.crypto.SecretKey

internal object NextWordStore {
    private const val PREFS = "mozera_next_words"
    private const val KEY_LEGACY = "pairs"
    private const val KEY_ENCRYPTED = "pairs_encrypted_v2"
    private const val KEY_ALIAS = "MOZERA_NEXT_WORDS_V2"
    private const val MAX_PAIRS = 2000
    private const val MAX_PER_KEY = 4

    private val lock = Any()
    @Volatile private var storageState: StorageState = StorageState.ABSENT
    @Volatile private var cachedCounts: Map<String, Int>? = null
    @Volatile private var cachedGrouped: Map<String, List<String>>? = null
    @Volatile private var cachedCipher: String? = null
    @Volatile private var dataGeneration = 0

    internal var keyProvider: LocalKeyProvider = defaultKeyProvider

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mozera-next-words").apply { isDaemon = true }
    }

    fun invalidatePendingWrites() {
        synchronized(lock) { dataGeneration++ }
    }

    fun learn(context: Context, previous: String, word: String) {
        val prev = KeyboardTextNormalizer.normalize(previous)
        val next = KeyboardTextNormalizer.normalize(word)
        if (prev.isEmpty() || next.isEmpty() || prev == next) return
        if (prev.length > 24 || next.length > 24) return
        val key = "$prev\t$next"
        val capturedGeneration = synchronized(lock) { dataGeneration }
        executor.execute {
            learnBlocking(context.applicationContext, key, capturedGeneration)
        }
    }

    private fun learnBlocking(context: Context, pairKey: String, capturedGeneration: Int) {
        // Re-check generation and consent at execution time.
        if (capturedGeneration != dataGeneration) return
        if (!KeyboardPrefs.isPersonalLearningEnabled(context)) return
        synchronized(lock) {
            if (capturedGeneration != dataGeneration) return
            if (!KeyboardPrefs.isPersonalLearningEnabled(context)) return
            loadCountsLocked(context)
            if (storageState == StorageState.FAILED) return
            if (storageState == StorageState.ABSENT) {
                if (!migrateCountsLocked(context, emptyMap(), capturedGeneration)) {
                    // Only mark failed on genuine persistence failure, not stale/revoked.
                    if (capturedGeneration == dataGeneration && KeyboardPrefs.isPersonalLearningEnabled(context)) {
                        storageState = StorageState.FAILED
                    }
                    return
                }
            }
            val counts = (cachedCounts ?: emptyMap()).toMutableMap()
            counts[pairKey] = (counts[pairKey] ?: 0) + 1
            val trimmed = if (counts.size > MAX_PAIRS) {
                counts.entries.sortedByDescending { it.value }
                    .take(MAX_PAIRS).associate { it.key to it.value }
            } else counts

            val ok = persistCountsLocked(context, trimmed, capturedGeneration)
            if (!ok) {
                if (capturedGeneration == dataGeneration) storageState = StorageState.FAILED
                return
            }
            cachedCounts = trimmed
            cachedGrouped = null
        }
    }

    fun next(context: Context, previous: String, limit: Int = 4): List<String> {
        val prev = KeyboardTextNormalizer.normalize(previous)
        if (prev.isEmpty()) return emptyList()
        val grouped = synchronized(lock) {
            cachedGrouped ?: run {
                val counts = loadCountsLocked(context.applicationContext)
                val result = counts.entries.groupBy(
                    { it.key.substringBefore('\t') },
                    { it.key.substringAfter('\t') to it.value }
                ).mapValues { (_, list) ->
                    list.sortedByDescending { it.second }
                        .take(MAX_PER_KEY)
                        .map { it.first }
                }
                cachedGrouped = result
                result
            }
        }
        return grouped[prev].orEmpty().take(limit.coerceIn(1, 5))
    }

    fun clear(context: Context): Boolean {
        // Invalidate queued writes first so no stale writer can repopulate.
        invalidatePendingWrites()
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val commitOk = prefs.edit().remove(KEY_ENCRYPTED).remove(KEY_LEGACY).commit()
        val readBack = prefs.getString(KEY_ENCRYPTED, null)
        val legacyBack = prefs.getString(KEY_LEGACY, null)
        val dataRemoved = commitOk && readBack == null && legacyBack == null
        if (dataRemoved) {
            try { keyProvider.deleteKey(KEY_ALIAS) } catch (t: Throwable) { /* keep ciphertext already gone */ }
        }
        synchronized(lock) {
            cachedCounts = emptyMap()
            cachedGrouped = emptyMap()
            cachedCipher = null
            storageState = StorageState.ABSENT
        }
        return dataRemoved
    }

    private fun loadCountsLocked(context: Context): Map<String, Int> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY_ENCRYPTED, null)
        if (!encrypted.isNullOrBlank()) {
            if (encrypted == cachedCipher && cachedCounts != null) return cachedCounts!!
            val key = try { keyProvider.getKey(KEY_ALIAS, allowCreate = false, hasCiphertext = true) } catch (t: Throwable) { null }
            if (key == null) {
                storageState = StorageState.FAILED
                cachedCipher = encrypted
                cachedCounts = null
                return emptyMap()
            }
            val decrypted = try {
                decrypt(encrypted, key)
            } catch (t: Throwable) {
                storageState = StorageState.FAILED
                cachedCipher = encrypted
                cachedCounts = null
                return emptyMap()
            }
            val counts = decode(decrypted)
            if (counts == null) {
                storageState = StorageState.FAILED
                cachedCipher = encrypted
                cachedCounts = null
                return emptyMap()
            }
            storageState = StorageState.OK
            cachedCounts = counts
            cachedCipher = encrypted
            prefs.edit().remove(KEY_LEGACY).apply()
            return counts
        }

        val legacy = prefs.getString(KEY_LEGACY, null).orEmpty()
        if (legacy.isNotBlank()) {
            val counts = decode(legacy)
            if (counts == null) {
                storageState = StorageState.FAILED
                cachedCounts = null
                return emptyMap()
            }
            val migrated = migrateCountsLocked(context, counts, dataGeneration)
            return if (migrated) {
                storageState = StorageState.OK
                cachedCounts = counts
                cachedCipher = prefs.getString(KEY_ENCRYPTED, null)
                cachedGrouped = null
                counts
            } else {
                if (KeyboardPrefs.isPersonalLearningEnabled(context)) {
                    storageState = StorageState.FAILED
                }
                cachedCounts = counts
                counts
            }
        }

        storageState = StorageState.ABSENT
        cachedCounts = emptyMap()
        cachedCipher = null
        return emptyMap()
    }

    private fun migrateCountsLocked(context: Context, counts: Map<String, Int>, generation: Int): Boolean {
        if (generation != dataGeneration) return false
        if (!KeyboardPrefs.isPersonalLearningEnabled(context)) return false
        val key = try { keyProvider.getKey(KEY_ALIAS, allowCreate = true, hasCiphertext = false) } catch (t: Throwable) { null } ?: return false
        val plain = encode(counts)
        val encrypted = try {
            encrypt(plain, key)
        } catch (t: Throwable) {
            return false
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val commitOk = prefs.edit().putString(KEY_ENCRYPTED, encrypted).commit()
        if (!commitOk) return false
        val readBack = prefs.getString(KEY_ENCRYPTED, null)
        if (readBack != encrypted) return false
        val decrypted = try {
            decrypt(readBack, key)
        } catch (t: Throwable) {
            return false
        }
        if (decrypted != plain) return false
        prefs.edit().remove(KEY_LEGACY).commit()
        cachedCipher = encrypted
        return true
    }

    private fun persistCountsLocked(context: Context, counts: Map<String, Int>, generation: Int): Boolean {
        if (generation != dataGeneration) return false
        if (!KeyboardPrefs.isPersonalLearningEnabled(context)) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hasCipher = cachedCipher != null || prefs.contains(KEY_ENCRYPTED)
        val key = try { keyProvider.getKey(KEY_ALIAS, allowCreate = !hasCipher, hasCiphertext = hasCipher) } catch (t: Throwable) { null }
            ?: run {
                storageState = StorageState.FAILED
                return false
            }
        val plain = encode(counts)
        val encrypted = try {
            encrypt(plain, key)
        } catch (t: Throwable) {
            storageState = StorageState.FAILED
            return false
        }
        val commitOk = prefs.edit().putString(KEY_ENCRYPTED, encrypted).commit()
        if (!commitOk) {
            storageState = StorageState.FAILED
            return false
        }
        val readBack = prefs.getString(KEY_ENCRYPTED, null)
        if (readBack != encrypted) {
            storageState = StorageState.FAILED
            return false
        }
        val decrypted = try {
            decrypt(readBack, key)
        } catch (t: Throwable) {
            storageState = StorageState.FAILED
            return false
        }
        if (decrypted != plain) {
            storageState = StorageState.FAILED
            return false
        }
        prefs.edit().remove(KEY_LEGACY).commit()
        cachedCipher = encrypted
        storageState = StorageState.OK
        return true
    }

    private fun encrypt(plain: String, key: SecretKey): String {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + encrypted
        return android.util.Base64.encodeToString(payload, android.util.Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String, key: SecretKey): String {
        val payload = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
        require(payload.size > 12) { "Invalid encrypted next-word payload" }
        val iv = payload.copyOfRange(0, 12)
        val ciphertext = payload.copyOfRange(12, payload.size)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun decode(raw: String): Map<String, Int>? {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, Int>()
        val seen = HashSet<String>()
        for (line in raw.lineSequence()) {
            if (line.isEmpty()) continue
            val parts = line.split('\t')
            if (parts.size != 3) return null
            val prev = parts[0]
            val next = parts[1]
            if (prev.isEmpty() || next.isEmpty() || prev.length > 24 || next.length > 24) return null
            val count = parts[2].toIntOrNull() ?: return null
            if (count < 1 || count > 1_000_000) return null
            val key = "$prev\t$next"
            if (key in seen) return null
            seen.add(key)
            result[key] = count
        }
        if (result.size > MAX_PAIRS) return null
        return result
    }

    private fun encode(counts: Map<String, Int>): String =
        counts.entries.joinToString("\n") { (key, count) ->
            "${key.substringBefore('\t')}\t${key.substringAfter('\t')}\t$count"
        }
}