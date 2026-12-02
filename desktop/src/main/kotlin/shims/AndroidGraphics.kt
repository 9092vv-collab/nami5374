package android.graphics

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import java.io.OutputStream

/** Skia 그림 하나를 감싼 Bitmap 흉내. */
class Bitmap internal constructor(internal var image: Image) {
    val width: Int get() = image.width
    val height: Int get() = image.height
    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val f = when (format) { CompressFormat.PNG -> EncodedImageFormat.PNG; CompressFormat.JPEG -> EncodedImageFormat.JPEG; else -> EncodedImageFormat.WEBP }
        val data = image.encodeToData(f, quality.coerceIn(0, 100)) ?: image.encodeToData(EncodedImageFormat.PNG, 100) ?: return false
        out.write(data.bytes); return true
    }
    fun recycle() {}
    fun hasAlpha(): Boolean = image.imageInfo.colorAlphaType != org.jetbrains.skia.ColorAlphaType.OPAQUE
    private var rawFor: Image? = null
    private var raw: IntArray = IntArray(0)
    /** ARGB (premultiply 안 한 값) 전체를 한 번 읽어 둠. */
    private fun argb(): IntArray {
        if (rawFor === image) return raw
        val bm = org.jetbrains.skia.Bitmap()
        bm.allocPixels(org.jetbrains.skia.ImageInfo(width, height, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.UNPREMUL))
        image.readPixels(bm, 0, 0)
        val b = bm.readPixels() ?: ByteArray(0)
        raw = IntArray(width * height) { i ->
            val k = i * 4
            if (k + 3 >= b.size) 0 else ((b[k + 3].toInt() and 0xFF) shl 24) or ((b[k + 2].toInt() and 0xFF) shl 16) or ((b[k + 1].toInt() and 0xFF) shl 8) or (b[k].toInt() and 0xFF)
        }
        rawFor = image; bm.close()
        return raw
    }
    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val a = argb()
        for (row in 0 until h) for (col in 0 until w) pixels[offset + row * stride + col] = a[(y + row) * width + (x + col)]
    }
    enum class CompressFormat { JPEG, PNG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }
    enum class Config { ARGB_8888, RGB_565 }
    companion object {
        fun createScaledBitmap(src: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap {
            val s = Surface.makeRasterN32Premul(w.coerceAtLeast(1), h.coerceAtLeast(1))
            s.canvas.drawImageRect(src.image, Rect.makeWH(src.width.toFloat(), src.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()),
                SamplingMode.LINEAR, null, true)
            return Bitmap(s.makeImageSnapshot())
        }
        fun createBitmap(w: Int, h: Int, config: Config): Bitmap = Bitmap(Surface.makeRasterN32Premul(w.coerceAtLeast(1), h.coerceAtLeast(1)).makeImageSnapshot())
    }
}

object BitmapFactory {
    class Options {
        @JvmField var inJustDecodeBounds = false
        @JvmField var inSampleSize = 1
        @JvmField var outWidth = -1
        @JvmField var outHeight = -1
        @JvmField var inPremultiplied = true
        @JvmField var inPreferredConfig: Bitmap.Config? = null
    }
    private fun decode(bytes: ByteArray, opts: Options?): Bitmap? {
        val img = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return null
        if (opts != null) { opts.outWidth = img.width; opts.outHeight = img.height; if (opts.inJustDecodeBounds) return null }
        val k = (opts?.inSampleSize ?: 1).coerceAtLeast(1)
        val b = Bitmap(img)
        return if (k > 1) Bitmap.createScaledBitmap(b, img.width / k, img.height / k, true) else b
    }
    fun decodeFile(path: String): Bitmap? = decodeFile(path, null)
    fun decodeFile(path: String, opts: Options?): Bitmap? = runCatching { java.io.File(path).readBytes() }.getOrNull()?.let { decode(it, opts) }
    fun decodeByteArray(b: ByteArray, off: Int, len: Int): Bitmap? = decode(b.copyOfRange(off, off + len), null)
    fun decodeByteArray(b: ByteArray, off: Int, len: Int, opts: Options?): Bitmap? = decode(b.copyOfRange(off, off + len), opts)
    fun decodeStream(s: java.io.InputStream?): Bitmap? = s?.readBytes()?.let { decode(it, null) }
}

class Canvas(private val target: Bitmap) {
    private val surface = Surface.makeRasterN32Premul(target.width, target.height).also { it.canvas.drawImage(target.image, 0f, 0f) }
    private fun flush() { target.image = surface.makeImageSnapshot() }
    fun drawColor(color: Int) { surface.canvas.clear(color); flush() }
    fun drawBitmap(b: Bitmap, left: Float, top: Float, paint: Any?) { surface.canvas.drawImage(b.image, left, top); flush() }
}

object Color {
    const val WHITE = -0x1
    const val BLACK = -0x1000000
    const val TRANSPARENT = 0
}
