package space.sgu.next.core.media

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Downsampling byte-budgeted LRU cache for character icons and local image thumbnails. */
class ThumbnailCache(
    private val maxBytes: Long = 24L * 1024L * 1024L,
) {
    private val lock = Any()
    private val map = LinkedHashMap<String, ImageBitmap>(32, 0.75f, true)
    private var currentBytes: Long = 0L

    suspend fun load(file: File, maxPx: Int = 512): ImageBitmap? {
        if (!file.exists() || !file.isFile) return null
        val key = "${file.path}:${file.lastModified()}:${file.length()}:$maxPx"
        synchronized(lock) {
            map[key]?.let { return it }
        }

        return withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()?.also { bmp ->
                    put(key, bmp)
                }
            }.getOrNull()
        }
    }

    private fun put(key: String, bitmap: ImageBitmap) {
        val size = bitmap.width.toLong() * bitmap.height.toLong() * 4L
        if (size <= 0L || size > maxBytes) return
        synchronized(lock) {
            map.remove(key)?.let { old ->
                currentBytes -= old.width.toLong() * old.height.toLong() * 4L
            }
            map[key] = bitmap
            currentBytes += size
            val it = map.entries.iterator()
            while (currentBytes > maxBytes && it.hasNext()) {
                val evicted = it.next().value
                it.remove()
                currentBytes -= evicted.width.toLong() * evicted.height.toLong() * 4L
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            map.clear()
            currentBytes = 0L
        }
    }
}
