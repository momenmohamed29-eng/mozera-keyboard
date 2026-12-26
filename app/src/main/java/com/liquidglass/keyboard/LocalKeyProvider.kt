package com.liquidglass.keyboard

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal enum class StorageState { ABSENT, OK, FAILED }

internal interface LocalKeyProvider {
    fun getKey(alias: String, allowCreate: Boolean, hasCiphertext: Boolean): SecretKey?
    fun hasKey(alias: String): Boolean
    fun deleteKey(alias: String)
}

internal object AndroidKeyStoreKeyProvider : LocalKeyProvider {
    override fun getKey(alias: String, allowCreate: Boolean, hasCiphertext: Boolean): SecretKey? {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!allowCreate || hasCiphertext) return null
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    override fun hasKey(alias: String): Boolean {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.containsAlias(alias)
    }

    override fun deleteKey(alias: String) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }
}

internal object InMemoryKeyProvider : LocalKeyProvider {
    private val keys = ConcurrentHashMap<String, SecretKey>()

    override fun getKey(alias: String, allowCreate: Boolean, hasCiphertext: Boolean): SecretKey? {
        keys[alias]?.let { return it }
        if (!allowCreate || hasCiphertext) return null
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256)
        val key = generator.generateKey()
        keys[alias] = key
        return key
    }

    override fun hasKey(alias: String): Boolean = keys.containsKey(alias)

    override fun deleteKey(alias: String) {
        keys.remove(alias)
    }

    fun clear() = keys.clear()
}

internal val defaultKeyProvider: LocalKeyProvider = AndroidKeyStoreKeyProvider