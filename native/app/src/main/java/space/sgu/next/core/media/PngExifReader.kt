package space.sgu.next.core.media

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.string
import space.sgu.next.data.style.ArtStyleConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

data class ImageExifChar(
    val prompt: String,
    val negative: String = "",
)

data class ImageExifInfo(
    val basePrompt: String,
    val baseNegative: String,
    val chars: List<ImageExifChar>,
    val seed: Long? = null,
    val steps: Int? = null,
    val scale: Double? = null,
    val sampler: String? = null,
) {
    val isEmpty: Boolean
        get() = basePrompt.isBlank() &&
            baseNegative.isBlank() &&
            chars.all { it.prompt.isBlank() && it.negative.isBlank() } &&
            seed == null

    fun toCopyText(): String = buildString {
        if (basePrompt.isNotBlank()) {
            appendLine("[베이스]")
            appendLine(basePrompt)
        }
        chars.forEachIndexed { idx, c ->
            if (c.prompt.isNotBlank()) {
                if (isNotEmpty()) appendLine()
                appendLine("[캐릭터 ${idx + 1}]")
                appendLine(c.prompt)
            }
            if (c.negative.isNotBlank()) {
                appendLine("[캐릭터 ${idx + 1} 네거티브]")
                appendLine(c.negative)
            }
        }
        if (baseNegative.isNotBlank()) {
            if (isNotEmpty()) appendLine()
            appendLine("[네거티브]")
            appendLine(baseNegative)
        }
    }.trim()
}

/**
 * Pure-Kotlin PNG metadata reader for NovelAI (`tEXt`/`iTXt`/`zTXt` `Comment` & `Description`)
 * and WebUI (`parameters`) chunks, with art-style tag stripping.
 */
object PngExifReader {
    private val PNG_SIG = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    fun read(file: File?, stripStyle: ArtStyleConfig? = null): ImageExifInfo? {
        if (file == null || !file.isFile) return null
        val chunks = runCatching { readTextChunks(file) }.getOrNull() ?: return null
        if (chunks.isEmpty()) return null

        val stripPos = listOfNotNull(stripStyle?.prompt, stripStyle?.quality).filter { it.isNotBlank() }
        val stripNeg = listOfNotNull(stripStyle?.negative).filter { it.isNotBlank() }

        val commentJson = chunks["Comment"]?.let { JsonCodec.parseObjectOrNull(it) }
        if (commentJson != null) {
            val v4PosCaption = (commentJson["v4_prompt"] as? JsonObject)?.get("caption") as? JsonObject
            val v4NegCaption = (commentJson["v4_negative_prompt"] as? JsonObject)?.get("caption") as? JsonObject

            val rawBasePos = v4PosCaption?.string("base_caption").orEmpty()
                .ifBlank { commentJson.string("prompt") }
                .ifBlank { chunks["Description"].orEmpty() }
            val rawBaseNeg = v4NegCaption?.string("base_caption").orEmpty()
                .ifBlank { commentJson.string("uc") }

            val posChars = extractV4Chars(v4PosCaption?.get("char_captions") as? JsonArray)
            val negChars = extractV4Chars(v4NegCaption?.get("char_captions") as? JsonArray)
            val charCount = maxOf(posChars.size, negChars.size)
            val chars = (0 until charCount).mapNotNull { i ->
                val p = posChars.getOrNull(i).orEmpty().trim()
                val n = negChars.getOrNull(i).orEmpty().trim()
                if (p.isBlank() && n.isBlank()) null else ImageExifChar(prompt = p, negative = n)
            }

            val info = ImageExifInfo(
                basePrompt = stripTags(rawBasePos, stripPos),
                baseNegative = stripTags(rawBaseNeg, stripNeg),
                chars = chars,
                seed = (commentJson["seed"] as? JsonPrimitive)?.longOrNull,
                steps = (commentJson["steps"] as? JsonPrimitive)?.intOrNull,
                scale = (commentJson["scale"] as? JsonPrimitive)?.doubleOrNull,
                sampler = commentJson.string("sampler").trim().ifEmpty { null },
            )
            return info.takeUnless { it.isEmpty }
        }

        // Fallback: Description-only or A1111 parameters chunk
        val desc = chunks["Description"]?.trim().orEmpty()
        if (desc.isNotBlank()) {
            val info = ImageExifInfo(
                basePrompt = stripTags(desc, stripPos),
                baseNegative = "",
                chars = emptyList(),
            )
            return info.takeUnless { it.isEmpty }
        }

        val params = chunks["parameters"]?.trim().orEmpty()
        if (params.isNotBlank()) {
            val negIdx = params.indexOf("Negative prompt:")
            val rawPos = if (negIdx >= 0) params.substring(0, negIdx).trim() else params
            val rest = if (negIdx >= 0) params.substring(negIdx + "Negative prompt:".length).trim() else ""
            val stepsIdx = rest.indexOf("\nSteps:")
            val rawNeg = if (stepsIdx >= 0) rest.substring(0, stepsIdx).trim() else rest
            val info = ImageExifInfo(
                basePrompt = stripTags(rawPos, stripPos),
                baseNegative = stripTags(rawNeg, stripNeg),
                chars = emptyList(),
            )
            return info.takeUnless { it.isEmpty }
        }

        return null
    }

    internal fun stripTags(rawPrompt: String, styleBlocks: List<String>): String {
        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty() || styleBlocks.isEmpty()) return trimmed

        val styleTagSet = styleBlocks
            .flatMap { it.split(",") }
            .map { normalizeTag(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (styleTagSet.isEmpty()) return trimmed

        return trimmed
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && normalizeTag(it) !in styleTagSet }
            .joinToString(", ")
    }

    private fun normalizeTag(tag: String): String =
        tag.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun extractV4Chars(arr: JsonArray?): List<String> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            (el as? JsonObject)?.string("char_caption")?.trim()
        }
    }

    private fun readTextChunks(file: File): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 8) return emptyMap()
            val sig = ByteArray(8)
            raf.readFully(sig)
            if (!sig.contentEquals(PNG_SIG)) return emptyMap()

            val header = ByteArray(8)
            while (raf.filePointer + 8 <= raf.length()) {
                raf.readFully(header)
                val length = ((header[0].toInt() and 0xFF) shl 24) or
                    ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or
                    (header[3].toInt() and 0xFF)
                if (length < 0 || raf.filePointer + length + 4 > raf.length()) break
                val type = String(header, 4, 4, StandardCharsets.US_ASCII)
                if (type == "IEND") break

                if ((type == "tEXt" || type == "zTXt" || type == "iTXt") && length <= 2 * 1024 * 1024) {
                    val data = ByteArray(length)
                    raf.readFully(data)
                    raf.skipBytes(4) // CRC
                    when (type) {
                        "tEXt" -> parseTEXt(data)?.let { (k, v) -> out[k] = v }
                        "zTXt" -> parseZTXt(data)?.let { (k, v) -> out[k] = v }
                        "iTXt" -> parseITXt(data)?.let { (k, v) -> out[k] = v }
                    }
                } else {
                    raf.seek(raf.filePointer + length.toLong() + 4L)
                }
            }
        }
        return out
    }

    private fun parseTEXt(data: ByteArray): Pair<String, String>? {
        val nul = data.indexOf(0.toByte())
        if (nul <= 0) return null
        val key = String(data, 0, nul, StandardCharsets.ISO_8859_1)
        val value = String(data, nul + 1, data.size - nul - 1, StandardCharsets.UTF_8)
        return key to value
    }

    private fun parseZTXt(data: ByteArray): Pair<String, String>? {
        val nul = data.indexOf(0.toByte())
        if (nul <= 0 || nul + 2 >= data.size) return null
        val key = String(data, 0, nul, StandardCharsets.ISO_8859_1)
        if (data[nul + 1].toInt() != 0) return null // only deflate(0)
        val inflated = inflate(data, nul + 2, data.size - nul - 2) ?: return null
        return key to String(inflated, StandardCharsets.UTF_8)
    }

    private fun parseITXt(data: ByteArray): Pair<String, String>? {
        val nul1 = data.indexOf(0.toByte())
        if (nul1 <= 0 || nul1 + 3 >= data.size) return null
        val key = String(data, 0, nul1, StandardCharsets.ISO_8859_1)
        val compFlag = data[nul1 + 1].toInt()
        val compMethod = data[nul1 + 2].toInt()
        var pos = nul1 + 3
        // skip language tag
        while (pos < data.size && data[pos] != 0.toByte()) pos++
        pos++
        // skip translated keyword
        while (pos < data.size && data[pos] != 0.toByte()) pos++
        pos++
        if (pos > data.size) return null
        val textBytes = if (compFlag == 1) {
            if (compMethod != 0) return null
            inflate(data, pos, data.size - pos) ?: return null
        } else {
            data.copyOfRange(pos, data.size)
        }
        return key to String(textBytes, StandardCharsets.UTF_8)
    }

    private fun inflate(data: ByteArray, offset: Int, length: Int): ByteArray? = runCatching {
        val inflater = Inflater()
        try {
            inflater.setInput(data, offset, length)
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    baos.write(buf, 0, n)
                }
            }
            baos.toByteArray()
        } finally {
            inflater.end()
        }
    }.getOrNull()
}
