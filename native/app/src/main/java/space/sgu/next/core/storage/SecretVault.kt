package space.sgu.next.core.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES-GCM secret store.
 *
 * Compatible with existing Nami next installations:
 * - Keystore alias: "sgu_next_secrets"
 * - File path: filesDir/secrets.json ({ "<keyId>": "<ivB64>:<cipherB64>" })
 *
 * Never mutates secrets.json unless [put] or [remove] is explicitly invoked.
 */
class SecretVault(
    private val file: File,
) {
    private val mutex = Mutex()
    private val encrypted = mutableMapOf<String, String>()
    private var loaded = false

    suspend fun loadIfNeeded() {
        mutex.withLock {
            if (loaded) return
            val raw = AtomicFileStore.readTextOrNull(file)
            JsonCodec.parseObjectOrNull(raw)?.forEach { (k, v) ->
                (v as? JsonPrimitive)?.contentOrNull?.let { encrypted[k] = it }
            }
            loaded = true
        }
    }

    suspend fun get(id: String?): String? {
        if (id.isNullOrBlank()) return null
        loadIfNeeded()
        val encoded = mutex.withLock { encrypted[id] } ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val (ivB64, dataB64) = encoded.split(":", limit = 2)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, decodeB64(ivB64)))
                String(cipher.doFinal(decodeB64(dataB64)), Charsets.UTF_8)
            }.getOrNull()
        }
    }

    suspend fun put(id: String, value: String) {
        loadIfNeeded()
        val encoded = withContext(Dispatchers.IO) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = encodeB64(cipher.iv)
            val ct = encodeB64(cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
            "$iv:$ct"
        }
        val snapshot = mutex.withLock {
            encrypted[id] = encoded
            JsonObject(encrypted.mapValues { JsonPrimitive(it.value) })
        }
        AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(snapshot))
    }

    suspend fun remove(id: String) {
        loadIfNeeded()
        val snapshot = mutex.withLock {
            if (encrypted.remove(id) == null) return
            JsonObject(encrypted.mapValues { JsonPrimitive(it.value) })
        }
        AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(snapshot))
    }

    suspend fun count(): Int {
        loadIfNeeded()
        return mutex.withLock { encrypted.keys.count { !it.startsWith(INTERNAL_PREFIX) } }
    }

    suspend fun allIds(): Set<String> {
        loadIfNeeded()
        return mutex.withLock { encrypted.keys.toSet() }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encodeB64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decodeB64(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    companion object {
        const val KEY_ALIAS = "sgu_next_secrets"
        const val INTERNAL_PREFIX = "_nami_internal_"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
