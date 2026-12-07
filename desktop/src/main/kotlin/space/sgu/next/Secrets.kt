package space.sgu.next.core.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Desktop AES-GCM secret store compatible with existing PC Nami next files:
 * - %APPDATA%/Nami next/secrets.json
 * - %APPDATA%/Nami next/secrets.key
 *
 * Strictly read-only on load; only creates secrets.key or writes secrets.json on explicit put/remove.
 */
class SecretVault(
    private val file: File,
) {
    private val keyFile: File = File(file.parentFile, "secrets.key")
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
            if (!keyFile.isFile) return@withContext null
            runCatching {
                val (ivB64, dataB64) = encoded.split(":", limit = 2)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, readExistingKey(), GCMParameterSpec(GCM_TAG_BITS, decodeB64(ivB64)))
                String(cipher.doFinal(decodeB64(dataB64)), Charsets.UTF_8)
            }.getOrNull()
        }
    }

    suspend fun put(id: String, value: String) {
        loadIfNeeded()
        val encoded = withContext(Dispatchers.IO) {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            "${encodeB64(iv)}:${encodeB64(cipher.doFinal(value.toByteArray(Charsets.UTF_8)))}"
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

    private fun readExistingKey(): SecretKeySpec = SecretKeySpec(keyFile.readBytes(), "AES")

    private suspend fun getOrCreateKey(): SecretKeySpec {
        if (!keyFile.isFile) {
            val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            AtomicFileStore.writeBytesAtomic(keyFile, keyBytes)
        }
        return readExistingKey()
    }

    private fun encodeB64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    private fun decodeB64(text: String): ByteArray = Base64.getDecoder().decode(text)

    companion object {
        const val INTERNAL_PREFIX = "_nami_internal_"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
