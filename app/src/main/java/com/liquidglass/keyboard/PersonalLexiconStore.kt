package com.liquidglass.keyboard

import android.content.Context
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object PersonalLexiconStore {
    private const val PREFS = "mozera_personal_lexicon"
    private const val KEY_DATA = "encrypted_entries_v1"
    private const val KEY_ALIAS = "MOZERA_PERSONAL_LEXICON_V1"
    private const val MAX_ENTRIES = 500

    private val lock = Any()
    @Volatile private var storageState: StorageState = StorageState.ABSENT
    @Volatile private var cachedEntries: MutableMap<String, PersonalEntry>? = null
    @Volatile private var cachedCipher: String? = null
    @Volatile private var dataGeneration = 0
    internal var keyProvider: LocalKeyProvider = defaultKeyProvider

    // Keystore AES + prefs write on every completed word stalled space/enter
    // on the IME main thread — learn in memory, persist in the background.
    private val persistExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Lexicon-Persist").apply { isDaemon = true }
    }

    fun invalidatePendingWrites() {
        synchronized(lock) { dataGeneration++ }
    }

    fun learnCompletedToken(context: Context, token: String, allowPersonalData: Boolean, allowWords: Boolean = true) {
        val kind = PersonalLexiconPolicy.classify(token, allowPersonalData, allowWords) ?: return
        storeEntry(context, token.trim(), kind)
    }

    fun learnCompletedPhrase(context: Context, phrase: String, allowWords: Boolean = true) {
        if (!allowWords) return
        val kind = PersonalLexiconPolicy.classifyManualEntry(phrase) ?: return
        storeEntry(context, phrase.trim().replace(Regex("\\s+"), " "), kind)
    }

    private fun storeEntry(context: Context, key: String, kind: PersonalEntryKind) {
        val ctx = context.applicationContext
        val capturedGeneration = dataGeneration
        if (capturedGeneration != dataGeneration) return
        if (!KeyboardPrefs.isPersonalLearningEnabled(ctx)) return
        val previousEntries: Map<String, PersonalEntry>
        val previousCipher: String?
        val snapshot: MutableMap<String, PersonalEntry>
        synchronized(lock) {
            if (capturedGeneration != dataGeneration) return
            if (!KeyboardPrefs.isPersonalLearningEnabled(ctx)) return
            val entries = loadLocked(ctx)
            if (storageState == StorageState.FAILED) return
            previousEntries = LinkedHashMap(cachedEntries ?: entries)
            previousCipher = cachedCipher
            val mutable = LinkedHashMap(entries)
            val old = mutable[key]
            mutable[key] = PersonalEntry(key, kind, (old?.count ?: 0) + 1)
            val trimmed = if (mutable.size > MAX_ENTRIES) {
                mutable.values
                    .sortedWith(compareByDescending<PersonalEntry> { it.count }.thenBy { it.value.length })
                    .take(MAX_ENTRIES)
                    .associateBy { it.value }
                    .toMutableMap()
            } else mutable
            cachedEntries = trimmed
            snapshot = LinkedHashMap(trimmed)
        }
        persistExecutor.execute {
            if (capturedGeneration != dataGeneration) return@execute
            val ok = persistLocked(ctx, snapshot, capturedGeneration)
            synchronized(lock) {
                if (!ok) {
                    cachedEntries = LinkedHashMap(previousEntries).toMutableMap()
                    cachedCipher = previousCipher
                    storageState = StorageState.FAILED
                }
            }
        }
    }

    fun completions(context: Context, prefix: String, limit: Int = 3): List<String> {
        if (prefix.isBlank()) return emptyList()
        return synchronized(lock) {
            val best = ArrayList<PersonalEntry>(limit.coerceIn(1, 5))
            for (entry in loadLocked(context.applicationContext).values) {
                if (!PersonalLexiconPolicy.shouldSuggest(entry)) continue
                if (!PersonalLexiconPolicy.matchesPrefix(entry, prefix)) continue
                var inserted = false
                for (i in best.indices) {
                    val incumbent = best[i]
                    if (entry.count > incumbent.count ||
                        (entry.count == incumbent.count && entry.value.length < incumbent.value.length)
                    ) {
                        best.add(i, entry)
                        inserted = true
                        break
                    }
                }
                if (!inserted && best.size < limit.coerceIn(1, 5)) best.add(entry)
                if (best.size > limit.coerceIn(1, 5)) best.removeAt(best.size - 1)
            }
            best.map { it.value }
        }
    }

    fun completionsForContext(
        context: Context,
        textBeforeCursor: String,
        limit: Int = 3
    ): List<Pair<String, Int>> {
        val trimmed = textBeforeCursor.trimEnd()
        if (trimmed.isEmpty()) return emptyList()
        val prefix = SmartSuggestionEngine.lastWordPrefix(trimmed)
        val result = ArrayList<Pair<String, Int>>(limit.coerceIn(1, 5))
        synchronized(lock) {
            for (entry in loadLocked(context.applicationContext).values) {
                if (!PersonalLexiconPolicy.shouldSuggest(entry)) continue
                if (PersonalLexiconPolicy.isMultiWord(entry.value)) {
                    val replace = PersonalLexiconPolicy.matchMultiWord(entry, trimmed)
                    if (replace > 0) result.add(entry.value to replace)
                    continue
                }
                if (PersonalLexiconPolicy.matchesPrefix(entry, prefix)) {
                    result.add(entry.value to prefix.length)
                }
            }
        }
        return result
            .distinctBy { KeyboardTextNormalizer.normalize(it.first) }
            .sortedByDescending { (value, _) ->
                synchronized(lock) { loadLocked(context.applicationContext)[value]?.count ?: 0 }
            }
            .take(limit.coerceIn(1, 5))
    }

    fun wordCandidatesNear(context: Context, word: String, limit: Int = 60): List<String> {
        if (word.isBlank()) return emptyList()
        val n = word.length
        val bound = limit.coerceIn(1, 60)
        return synchronized(lock) {
            val best = ArrayList<PersonalEntry>(bound)
            for (entry in loadLocked(context.applicationContext).values) {
                if (entry.kind != PersonalEntryKind.WORD || entry.value == word) continue
                if (entry.value.any { it.isWhitespace() }) continue
                if (kotlin.math.abs(entry.value.length - n) > 2) continue
                if (entry.count < 1) continue
                var position = best.size
                for (i in best.indices) {
                    if (entry.count > best[i].count) {
                        position = i
                        break
                    }
                }
                best.add(position, entry)
                if (best.size > bound) best.removeAt(best.size - 1)
            }
            best.map { it.value }
        }
    }

    fun addWord(context: Context, value: String): Boolean {
        val word = value.trim().replace(Regex("\\s+"), " ")
        if (PersonalLexiconPolicy.classifyManualEntry(word) != PersonalEntryKind.WORD) return false
        val ctx = context.applicationContext
        val capturedGeneration = dataGeneration
        val previousEntries: Map<String, PersonalEntry>
        val previousCipher: String?
        val snapshot: Map<String, PersonalEntry>
        synchronized(lock) {
            if (capturedGeneration != dataGeneration) return false
            val entries = loadLocked(ctx)
            if (storageState == StorageState.FAILED) return false
            previousEntries = LinkedHashMap(cachedEntries ?: entries)
            previousCipher = cachedCipher
            val mutable = LinkedHashMap(entries)
            mutable[word] = PersonalEntry(word, PersonalEntryKind.WORD, maxOf(2, mutable[word]?.count ?: 0))
            cachedEntries = mutable
            snapshot = LinkedHashMap(mutable)
        }
        persistExecutor.execute {
            if (capturedGeneration != dataGeneration) return@execute
            val ok = persistLocked(ctx, snapshot, capturedGeneration)
            synchronized(lock) {
                if (!ok) {
                    cachedEntries = LinkedHashMap(previousEntries).toMutableMap()
                    cachedCipher = previousCipher
                    storageState = StorageState.FAILED
                }
            }
        }
        return true
    }

    fun entries(context: Context): List<PersonalEntry> = synchronized(lock) {
        loadLocked(context.applicationContext).values
            .sortedWith(compareBy<PersonalEntry> { it.kind.name }.thenBy { it.value })
    }

    fun remove(context: Context, value: String) {
        val ctx = context.applicationContext
        val capturedGeneration = dataGeneration
        val previousEntries: Map<String, PersonalEntry>
        val previousCipher: String?
        val snapshot: Map<String, PersonalEntry>
        synchronized(lock) {
            if (capturedGeneration != dataGeneration) return
            val entries = loadLocked(ctx)
            if (storageState == StorageState.FAILED) return
            previousEntries = LinkedHashMap(cachedEntries ?: entries)
            previousCipher = cachedCipher
            val mutable = LinkedHashMap(entries)
            mutable.remove(value)
            cachedEntries = mutable
            snapshot = LinkedHashMap(mutable)
        }
        persistExecutor.execute {
            if (capturedGeneration != dataGeneration) return@execute
            val ok = persistLocked(ctx, snapshot, capturedGeneration)
            synchronized(lock) {
                if (!ok) {
                    cachedEntries = LinkedHashMap(previousEntries).toMutableMap()
                    cachedCipher = previousCipher
                    storageState = StorageState.FAILED
                }
            }
        }
    }

    fun clear(context: Context): Boolean {
        invalidatePendingWrites()
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val commitOk = prefs.edit().remove(KEY_DATA).commit()
        val readBack = prefs.getString(KEY_DATA, null)
        val dataRemoved = commitOk && readBack == null
        if (dataRemoved) {
            try { keyProvider.deleteKey(KEY_ALIAS) } catch (t: Throwable) { }
        }
        synchronized(lock) {
            cachedEntries = mutableMapOf()
            cachedCipher = null
            storageState = StorageState.ABSENT
        }
        return dataRemoved
    }

    fun clearPersonalData(context: Context) {
        val ctx = context.applicationContext
        val capturedGeneration = dataGeneration
        val previousEntries: Map<String, PersonalEntry>
        val previousCipher: String?
        val snapshot: Map<String, PersonalEntry>
        synchronized(lock) {
            if (capturedGeneration != dataGeneration) return
            val entries = loadLocked(ctx)
            if (storageState == StorageState.FAILED) return
            previousEntries = LinkedHashMap(cachedEntries ?: entries)
            previousCipher = cachedCipher
            val retained = entries.filterValues { it.kind == PersonalEntryKind.WORD }.toMutableMap()
            cachedEntries = retained
            snapshot = LinkedHashMap(retained)
        }
        persistExecutor.execute {
            if (capturedGeneration != dataGeneration) return@execute
            val ok = persistLocked(ctx, snapshot, capturedGeneration)
            synchronized(lock) {
                if (!ok) {
                    cachedEntries = LinkedHashMap(previousEntries).toMutableMap()
                    cachedCipher = previousCipher
                    storageState = StorageState.FAILED
                }
            }
        }
    }

    private fun loadLocked(context: Context): MutableMap<String, PersonalEntry> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY_DATA, null)
        if (encrypted.isNullOrBlank()) {
            storageState = StorageState.ABSENT
            cachedEntries = mutableMapOf()
            cachedCipher = null
            return cachedEntries!!
        }
        if (encrypted == cachedCipher && cachedEntries != null) return cachedEntries!!
        val key = try { keyProvider.getKey(KEY_ALIAS, allowCreate = false, hasCiphertext = true) } catch (t: Throwable) { null }
        if (key == null) {
            storageState = StorageState.FAILED
            cachedCipher = encrypted
            cachedEntries = null
            return mutableMapOf()
        }
        val decrypted = try {
            decrypt(encrypted, key)
        } catch (t: Throwable) {
            storageState = StorageState.FAILED
            cachedCipher = encrypted
            cachedEntries = null
            return mutableMapOf()
        }
        val parsed = runCatching {
            val result = LinkedHashMap<String, PersonalEntry>()
            val seen = HashSet<String>()
            for (line in decrypted.lineSequence()) {
                if (line.isEmpty()) continue
                val parts = line.split('\t')
                if (parts.size != 3) return@runCatching null
                val kind = runCatching { PersonalEntryKind.valueOf(parts[0]) }.getOrNull() ?: return@runCatching null
                val countRaw = parts[1].toIntOrNull() ?: return@runCatching null
                if (countRaw < 1 || countRaw > 1_000_000) return@runCatching null
                val value = runCatching {
                    String(Base64.decode(parts[2], Base64.NO_WRAP or Base64.URL_SAFE), StandardCharsets.UTF_8)
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                if (value.length > 60) return@runCatching null
                if (value in seen) return@runCatching null
                seen.add(value)
                result[value] = PersonalEntry(value, kind, countRaw)
            }
            if (result.size > MAX_ENTRIES) return@runCatching null
            result
        }.getOrNull()
        if (parsed == null) {
            storageState = StorageState.FAILED
            cachedCipher = encrypted
            cachedEntries = null
            return mutableMapOf()
        }
        val entries = parsed
        storageState = StorageState.OK
        cachedEntries = entries
        cachedCipher = encrypted
        return entries
    }

    private fun persistLocked(context: Context, entries: Map<String, PersonalEntry>, capturedGeneration: Int): Boolean {
        if (capturedGeneration != dataGeneration) return false
        if (!KeyboardPrefs.isPersonalLearningEnabled(context)) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hasCipher = cachedCipher != null || prefs.contains(KEY_DATA)
        val key = try { keyProvider.getKey(KEY_ALIAS, allowCreate = !hasCipher, hasCiphertext = hasCipher) } catch (t: Throwable) { null }
            ?: run {
                storageState = StorageState.FAILED
                return false
            }
        val plain = entries.values.joinToString("\n") { entry ->
            val encoded = Base64.encodeToString(
                entry.value.toByteArray(StandardCharsets.UTF_8),
                Base64.NO_WRAP or Base64.URL_SAFE
            )
            "${entry.kind.name}\t${entry.count}\t$encoded"
        }
        val encrypted = try {
            encrypt(plain, key)
        } catch (t: Throwable) {
            storageState = StorageState.FAILED
            return false
        }
        val commitOk = prefs.edit().putString(KEY_DATA, encrypted).commit()
        if (!commitOk) {
            storageState = StorageState.FAILED
            return false
        }
        val readBack = prefs.getString(KEY_DATA, null)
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
        cachedCipher = encrypted
        storageState = StorageState.OK
        return true
    }

    private fun encrypt(plain: String, key: SecretKey): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        val payload = cipher.iv + encrypted
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String, key: SecretKey): String {
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        require(payload.size > 12) { "Invalid encrypted lexicon payload" }
        val iv = payload.copyOfRange(0, 12)
        val ciphertext = payload.copyOfRange(12, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }
}