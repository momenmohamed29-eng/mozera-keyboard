package com.liquidglass.keyboard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted, device-local personal vocabulary. It never syncs or uploads.
 * Ordinary words are learned after repeated use; email addresses and phone
 * numbers are stored only when the user explicitly enables personal-data learning.
 */
internal object PersonalLexiconStore {
    private const val PREFS = "mozera_personal_lexicon"
    private const val KEY_DATA = "encrypted_entries_v1"
    private const val KEY_ALIAS = "MOZERA_PERSONAL_LEXICON_V1"
    private const val MAX_ENTRIES = 500
    private val lock = Any()
    @Volatile private var cached: MutableMap<String, PersonalEntry>? = null
    // Keystore AES + prefs write on every completed word stalled space/enter
    // on the IME main thread — learn in memory, persist in the background.
    private val persistExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "MOZERA-Lexicon-Persist").apply { isDaemon = true }
    }

    fun learnCompletedToken(context: Context, token: String, allowPersonalData: Boolean, allowWords: Boolean = true) {
        val kind = PersonalLexiconPolicy.classify(token, allowPersonalData, allowWords) ?: return
        val snapshot: MutableMap<String, PersonalEntry>
        synchronized(lock) {
            val entries = load(context)
            val key = token.trim()
            val old = entries[key]
            entries[key] = PersonalEntry(key, kind, (old?.count ?: 0) + 1)
            val trimmed = entries.values
                .sortedWith(compareByDescending<PersonalEntry> { it.count }.thenBy { it.value.length })
                .take(MAX_ENTRIES)
                .associateBy { it.value }
                .toMutableMap()
            cached = trimmed
            snapshot = LinkedHashMap(trimmed)
        }
        persistExecutor.execute {
            runCatching { persist(context, snapshot) }
        }
    }

    fun completions(context: Context, prefix: String, limit: Int = 3): List<String> {
        if (prefix.isBlank()) return emptyList()
        return synchronized(lock) {
            load(context).values.asSequence()
                .filter { PersonalLexiconPolicy.shouldSuggest(it) }
                .filter { PersonalLexiconPolicy.matchesPrefix(it, prefix) }
                .sortedWith(compareByDescending<PersonalEntry> { it.count }.thenBy { it.value.length })
                .take(limit.coerceIn(1, 5))
                .map { it.value }
                .toList()
        }
    }

    fun addWord(context: Context, value: String): Boolean {
        val word = value.trim()
        if (PersonalLexiconPolicy.classify(word, allowPersonalData = false) != PersonalEntryKind.WORD) return false
        synchronized(lock) {
            val entries = load(context)
            entries[word] = PersonalEntry(word, PersonalEntryKind.WORD, maxOf(2, entries[word]?.count ?: 0))
            cached = entries
            persist(context, entries)
        }
        return true
    }

    fun entries(context: Context): List<PersonalEntry> = synchronized(lock) {
        load(context).values.sortedWith(compareBy<PersonalEntry> { it.kind.name }.thenBy { it.value })
    }

    fun remove(context: Context, value: String) {
        synchronized(lock) {
            val entries = load(context)
            entries.remove(value)
            cached = entries
            persist(context, entries)
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            cached = mutableMapOf()
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_DATA).apply()
        }
    }

    fun clearPersonalData(context: Context) {
        synchronized(lock) {
            val retained = load(context).filterValues { it.kind == PersonalEntryKind.WORD }.toMutableMap()
            cached = retained
            persist(context, retained)
        }
    }

    private fun load(context: Context): MutableMap<String, PersonalEntry> {
        cached?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY_DATA, null)
        val decoded = encrypted?.let { runCatching { decrypt(it) }.getOrNull() }.orEmpty()
        val entries = decoded.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@mapNotNull null
            val kind = runCatching { PersonalEntryKind.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
            val count = parts[1].toIntOrNull()?.coerceAtLeast(1) ?: return@mapNotNull null
            val value = runCatching {
                String(Base64.decode(parts[2], Base64.NO_WRAP or Base64.URL_SAFE), StandardCharsets.UTF_8)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            value to PersonalEntry(value, kind, count)
        }.toMap().toMutableMap()
        cached = entries
        return entries
    }

    private fun persist(context: Context, entries: Map<String, PersonalEntry>) {
        val plain = entries.values.joinToString("\n") { entry ->
            val encoded = Base64.encodeToString(
                entry.value.toByteArray(StandardCharsets.UTF_8),
                Base64.NO_WRAP or Base64.URL_SAFE
            )
            "${entry.kind.name}\t${entry.count}\t$encoded"
        }
        val encrypted = encrypt(plain)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_DATA, encrypted).apply()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        val payload = cipher.iv + encrypted
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        require(payload.size > 12) { "Invalid encrypted lexicon payload" }
        val iv = payload.copyOfRange(0, 12)
        val ciphertext = payload.copyOfRange(12, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
