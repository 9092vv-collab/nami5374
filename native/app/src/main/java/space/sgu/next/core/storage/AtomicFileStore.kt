package space.sgu.next.core.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Crash-safe, race-free file I/O utility.
 *
 * Every write is serialized per canonical file path and written to a sibling temporary file,
 * fsynced to disk, and atomically moved into place so the target file is never left half-written.
 */
object AtomicFileStore {
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(file: File): Mutex {
        val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        return locks.computeIfAbsent(key) { Mutex() }
    }

    suspend fun readTextOrNull(file: File): String? = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) return@withContext null
        file.readText(Charsets.UTF_8)
    }

    suspend fun writeTextAtomic(file: File, content: String) {
        writeBytesAtomic(file, content.toByteArray(Charsets.UTF_8))
    }

    suspend fun writeBytesAtomic(file: File, bytes: ByteArray) {
        lockFor(file).withLock {
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, "${file.name}.${UUID.randomUUID()}.tmp")
                try {
                    FileOutputStream(tmp).use { fos ->
                        fos.write(bytes)
                        fos.flush()
                        runCatching { fos.fd.sync() }
                    }
                    moveIntoPlace(tmp, file)
                } catch (t: Throwable) {
                    runCatching { tmp.delete() }
                    throw t
                }
            }
        }
    }

    private fun moveIntoPlace(source: File, target: File) {
        val srcPath = source.toPath()
        val dstPath = target.toPath()
        try {
            Files.move(srcPath, dstPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: UnsupportedOperationException) {
            Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
