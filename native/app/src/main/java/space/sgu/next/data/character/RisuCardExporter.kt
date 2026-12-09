package space.sgu.next.data.character

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.string
import space.sgu.next.data.image.ImageGenDocument
import space.sgu.next.data.image.ImageGenRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class RisuExportFormat(
    val id: String,
    val label: String,
    val ext: String,
    val hint: String,
) {
    Charx(
        id = "charx",
        label = "CHARX (.charx)",
        ext = "charx",
        hint = "RisuAI 표준. 모든 에셋과 스크립트(module.risum)가 ZIP 안에 포함됩니다.",
    ),
    CharxJpeg(
        id = "charx-jpeg",
        label = "CHARX JPEG 임베디드 (.jpeg)",
        ext = "jpeg",
        hint = "아이콘 JPEG 뒤에 CHARX를 붙인 파일. 이미지 뷰어에선 사진으로, RisuAI에선 카드로 열립니다.",
    ),
    Png(
        id = "png",
        label = "PNG 카드 (.png)",
        ext = "png",
        hint = "아이콘 PNG에 카드 데이터(ccv3/chara 청크)와 에셋을 심은 전통적 형식.",
    ),
    Json(
        id = "json",
        label = "JSON (_export.json)",
        ext = "json",
        hint = "CCv3 JSON. 모든 에셋이 base64로 인라인됩니다.",
    ),
}

data class RisuExportResult(
    val fileName: String,
    val bytes: ByteArray,
    val assetCount: Int,
)

private data class ExportAsset(
    val type: String,   // "icon", "emotion", "x-risu-asset"
    val name: String,
    val ext: String,
    val bytes: ByteArray,
    val isMainIcon: Boolean = false,
)

/**
 * 100% RisuAI-compatible CCv3 / CHARX / CHARX-JPEG / PNG / JSON exporter,
 * matching the original SGU export specification (including `module.risum` encoding).
 */
object RisuCardExporter {

    private val FALLBACK_PNG_B64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII="
    private val FALLBACK_JPEG_B64 =
        "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAAMCAgICAgMCAgIDAwMDBAYEBAQEBAgGBgUGCQgKCgkICQkKDA8MCgsOCwkJDRENDg8QEBEQCgwSExIQEw8QEBD/yQALCAABAAEBAREA/8wABgAQEAX/2gAIAQEAAD8A0s8g/9k="

    private val PNG_SIG = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    /** Exact RisuAI `.risum` byte substitution table. */
    private val RISUM_ENCODE_TABLE = intArrayOf(
        196, 13, 30, 11, 189, 43, 63, 85, 252, 69, 110, 245, 102, 83, 79, 26,
        224, 187, 48, 148, 134, 186, 107, 191, 65, 80, 111, 155, 239, 222, 183, 16,
        97, 23, 32, 223, 50, 137, 168, 157, 109, 171, 201, 144, 0, 12, 93, 175,
        210, 193, 86, 229, 22, 100, 145, 130, 101, 116, 151, 202, 35, 214, 82, 209,
        255, 180, 160, 232, 47, 138, 88, 56, 90, 96, 25, 150, 73, 219, 215, 200,
        59, 62, 67, 75, 165, 99, 71, 170, 106, 41, 146, 244, 21, 207, 98, 52,
        120, 211, 29, 60, 226, 5, 142, 42, 87, 14, 27, 205, 76, 45, 242, 64,
        44, 37, 121, 72, 15, 178, 122, 181, 167, 108, 55, 230, 156, 123, 84, 126,
        254, 135, 220, 154, 2, 228, 51, 162, 235, 177, 46, 3, 221, 153, 166, 176,
        231, 213, 136, 24, 131, 124, 246, 190, 225, 92, 159, 195, 33, 70, 31, 8,
        78, 208, 118, 18, 95, 238, 253, 143, 68, 234, 163, 94, 139, 40, 9, 53,
        158, 105, 204, 10, 199, 133, 7, 173, 74, 243, 119, 233, 103, 212, 218, 132,
        128, 147, 182, 77, 115, 250, 39, 38, 127, 4, 198, 251, 241, 114, 57, 81,
        194, 54, 169, 104, 172, 248, 237, 197, 185, 203, 206, 117, 164, 61, 129, 217,
        66, 112, 28, 149, 17, 188, 216, 140, 152, 249, 89, 161, 19, 247, 20, 125,
        179, 236, 113, 192, 227, 141, 240, 1, 174, 91, 49, 6, 36, 34, 58, 184,
    )

    fun export(
        characterId: String,
        card: JsonObject,
        characterDir: File,
        imageDoc: ImageGenDocument?,
        imageGenRepository: ImageGenRepository?,
        format: RisuExportFormat,
    ): RisuExportResult {
        val normalized = CardCodec.normalize(card)
        val data = (normalized["data"] as? JsonObject) ?: JsonObject(emptyMap())
        val charName = CardCodec.getString(data, CardFields.NAME).ifBlank { "character" }
        val safeBase = safeFileName(charName)

        val iconFile = File(characterDir, "icon.png").takeIf { it.isFile }
        val iconBytes = iconFile?.readBytes()

        val collected = collectAssets(
            characterId = characterId,
            data = data,
            charxDir = File(characterDir, "charx"),
            iconBytes = iconBytes,
            imageDoc = imageDoc,
            imageGenRepository = imageGenRepository,
        )

        val nonMainCount = collected.count { !it.isMainIcon }

        return when (format) {
            RisuExportFormat.Charx -> {
                val zipBytes = buildCharxZip(normalized, data, collected)
                RisuExportResult(
                    fileName = "$safeBase.charx",
                    bytes = zipBytes,
                    assetCount = nonMainCount,
                )
            }
            RisuExportFormat.CharxJpeg -> {
                val zipBytes = buildCharxZip(normalized, data, collected)
                val jpegBytes = toJpegBytes(iconBytes)
                val combined = ByteArray(jpegBytes.size + zipBytes.size)
                System.arraycopy(jpegBytes, 0, combined, 0, jpegBytes.size)
                System.arraycopy(zipBytes, 0, combined, jpegBytes.size, zipBytes.size)
                RisuExportResult(
                    fileName = "$safeBase.jpeg",
                    bytes = combined,
                    assetCount = nonMainCount,
                )
            }
            RisuExportFormat.Png -> {
                val pngBase = toPngBytes(iconBytes)
                val chunks = mutableListOf<Pair<String, String>>()
                val assetJsonList = mutableListOf<JsonObject>()
                var extIdx = 0
                for (a in collected) {
                    if (a.isMainIcon) {
                        assetJsonList.add(
                            buildJsonObject {
                                put("type", "icon")
                                put("uri", "ccdefault:")
                                put("name", "main")
                                put("ext", a.ext)
                            },
                        )
                    } else {
                        extIdx += 1
                        assetJsonList.add(
                            buildJsonObject {
                                put("type", a.type)
                                put("uri", "__asset:$extIdx")
                                put("name", a.name)
                                put("ext", a.ext)
                            },
                        )
                        chunks.add("chara-ext-asset_:$extIdx" to Base64.getEncoder().encodeToString(a.bytes))
                    }
                }
                if (assetJsonList.none { it.string("type") == "icon" && it.string("name") == "main" }) {
                    assetJsonList.add(
                        buildJsonObject {
                            put("type", "icon")
                            put("uri", "ccdefault:")
                            put("name", "main")
                            put("ext", "png")
                        },
                    )
                }
                val finalCard = buildFinalCardObject(normalized, data, assetJsonList, hasEmotions = collected.any { it.type == "emotion" })
                val cardJsonB64 = Base64.getEncoder().encodeToString(JsonCodec.encode(finalCard).toByteArray(StandardCharsets.UTF_8))
                chunks.add("chara" to cardJsonB64)
                chunks.add("ccv3" to cardJsonB64)
                val outPng = writePngTextChunks(pngBase, chunks)
                RisuExportResult(
                    fileName = "$safeBase.png",
                    bytes = outPng,
                    assetCount = nonMainCount,
                )
            }
            RisuExportFormat.Json -> {
                val assetJsonList = collected.map { a ->
                    val b = if (a.isMainIcon) toPngBytes(a.bytes) else a.bytes
                    buildJsonObject {
                        put("type", a.type)
                        put("uri", "data:application/octet-stream;base64,${Base64.getEncoder().encodeToString(b)}")
                        put("name", a.name)
                        put("ext", a.ext)
                    }
                }
                val finalCard = buildFinalCardObject(normalized, data, assetJsonList, hasEmotions = collected.any { it.type == "emotion" })
                val pretty = CardCodec.prettyEncode(finalCard).toByteArray(StandardCharsets.UTF_8)
                RisuExportResult(
                    fileName = "${safeBase}_export.json",
                    bytes = pretty,
                    assetCount = nonMainCount,
                )
            }
        }
    }

    private fun collectAssets(
        characterId: String,
        data: JsonObject,
        charxDir: File,
        iconBytes: ByteArray?,
        imageDoc: ImageGenDocument?,
        imageGenRepository: ImageGenRepository?,
    ): List<ExportAsset> {
        val out = mutableListOf<ExportAsset>()
        val seenKeys = mutableSetOf<String>()

        // 1. Selected generated preset images from Image Tab (이미지 선별 -> RisuAI 추가 에셋)
        if (imageDoc != null && imageGenRepository != null) {
            for (preset in imageDoc.presets) {
                val selectedImgs = preset.images.filter { it.selected }
                if (selectedImgs.isEmpty()) continue
                val assetType = when (preset.imageType.lowercase()) {
                    "emotion" -> "emotion"
                    "icon" -> "icon"
                    else -> "x-risu-asset"
                }
                val baseName = preset.imageName.trim().ifBlank { preset.name.trim() }.ifBlank { preset.id }
                selectedImgs.forEachIndexed { idx, picked ->
                    val file = imageGenRepository.imageFile(characterId, picked.file)
                    if (!file.isFile) return@forEachIndexed
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@forEachIndexed
                    val assetName = if (selectedImgs.size == 1) baseName else "${baseName}_${idx + 1}"
                    val ext = detectExt(bytes, file.extension.ifBlank { "png" })
                    val key = "$assetType:${assetName.lowercase()}"
                    if (seenKeys.add(key)) {
                        out.add(ExportAsset(type = assetType, name = assetName, ext = ext, bytes = bytes))
                    }
                }
            }
        }

        // 2. Existing charx assets referenced in card.data.assets (skip main icon & duplicates)
        val existingAssets = (data["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        for (a in existingAssets) {
            val type = a.string("type").ifBlank { "x-risu-asset" }
            val name = a.string("name")
            if (type == "icon" && name == "main") continue
            val uri = a.string("uri")
            val resolvedBytes = resolveExistingAssetBytes(uri, charxDir) ?: continue
            val ext = detectExt(resolvedBytes, a.string("ext").ifBlank { "png" })
            val finalName = name.ifBlank { "asset_${out.size}" }
            val key = "$type:${finalName.lowercase()}"
            if (seenKeys.add(key)) {
                out.add(ExportAsset(type = type, name = finalName, ext = ext, bytes = resolvedBytes))
            }
        }

        // 3. Main icon
        if (iconBytes != null && iconBytes.isNotEmpty()) {
            out.add(
                ExportAsset(
                    type = "icon",
                    name = "main",
                    ext = detectExt(iconBytes, "png"),
                    bytes = iconBytes,
                    isMainIcon = true,
                ),
            )
        }

        return out
    }

    private fun resolveExistingAssetBytes(uri: String, charxDir: File): ByteArray? {
        if (uri.isBlank() || uri == "ccdefault:") return null
        if (uri.startsWith("data:")) {
            val comma = uri.indexOf(',')
            if (comma > 0) {
                return runCatching { Base64.getDecoder().decode(uri.substring(comma + 1)) }.getOrNull()
            }
            return null
        }
        if (uri.startsWith("embeded://") || uri.startsWith("embedded://")) {
            val rel = uri.substringAfter("://").trimStart('/')
            val file = File(charxDir, rel)
            if (file.isFile) return runCatching { file.readBytes() }.getOrNull()
        }
        return null
    }

    private fun buildCharxZip(
        normalized: JsonObject,
        data: JsonObject,
        assets: List<ExportAsset>,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val usedPaths = mutableSetOf<String>()
        val assetJsonList = mutableListOf<JsonObject>()
        val zipAssetPayloads = mutableListOf<Pair<String, ByteArray>>()

        for ((idx, a) in assets.withIndex()) {
            val kind = when (a.type) {
                "emotion" -> "emotion"
                "icon" -> "icon"
                else -> "other"
            }
            val normExt = if (a.ext.equals("jpeg", ignoreCase = true)) "jpg" else a.ext.lowercase()
            val dir = "assets/$kind/${assetItype(normExt)}"
            val baseName = safeAssetPathSegment(a.name.ifBlank { "asset_$idx" }).take(100)
            var candidate = baseName
            var dup = 0
            while ("$dir/$candidate.$normExt" in usedPaths) {
                dup += 1
                candidate = "${baseName}_$dup"
            }
            val zipPath = "$dir/$candidate.$normExt"
            usedPaths.add(zipPath)
            zipAssetPayloads.add(zipPath to a.bytes)
            assetJsonList.add(
                buildJsonObject {
                    put("type", a.type)
                    put("uri", "embeded://$zipPath")
                    put("name", a.name)
                    put("ext", normExt)
                },
            )
        }

        if (assetJsonList.none { it.string("type") == "icon" && it.string("name") == "main" }) {
            assetJsonList.add(
                buildJsonObject {
                    put("type", "icon")
                    put("uri", "ccdefault:")
                    put("name", "main")
                    put("ext", "png")
                },
            )
        }

        val fullCard = buildFinalCardObject(normalized, data, assetJsonList, hasEmotions = assets.any { it.type == "emotion" })

        // Extract triggerscript & customScripts into module.risum and remove from card.json (RisuAI CHARX spec)
        val fullData = fullCard.obj("data") ?: JsonObject(emptyMap())
        val exts = fullData.obj("extensions")
        val risuai = exts?.obj("risuai")
        val risumBytes: ByteArray?
        val cardForZip: JsonObject

        if (risuai != null) {
            val charName = fullData.string("name").ifBlank { "Character" }
            val triggerArr = (risuai["triggerscript"] as? JsonArray) ?: JsonArray(emptyList())
            val regexArr = (risuai["customScripts"] as? JsonArray) ?: JsonArray(emptyList())
            risumBytes = buildRisum(
                name = "$charName Module",
                description = "Module for $charName",
                id = UUID.randomUUID().toString(),
                trigger = triggerArr,
                regex = regexArr,
            )
            val strippedRisu = JsonObject(risuai.filterKeys { it != "triggerscript" && it != "customScripts" })
            val nextExts = JsonObject(exts + ("risuai" to strippedRisu))
            val nextData = JsonObject(fullData + ("extensions" to nextExts))
            cardForZip = JsonObject(fullCard + ("data" to nextData))
        } else {
            risumBytes = null
            cardForZip = fullCard
        }

        ZipOutputStream(baos).use { zos ->
            for ((path, bytes) in zipAssetPayloads) {
                putStoredEntry(zos, path, bytes)
            }
            if (risumBytes != null) {
                putStoredEntry(zos, "module.risum", risumBytes)
            }
            val cardBytes = CardCodec.prettyEncode(cardForZip).toByteArray(StandardCharsets.UTF_8)
            val cardEntry = ZipEntry("card.json").apply {
                method = ZipEntry.DEFLATED
            }
            zos.putNextEntry(cardEntry)
            zos.write(cardBytes)
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    private fun putStoredEntry(zos: ZipOutputStream, path: String, bytes: ByteArray) {
        val crc = CRC32().apply { update(bytes) }.value
        val entry = ZipEntry(path).apply {
            method = ZipEntry.STORED
            size = bytes.size.toLong()
            compressedSize = bytes.size.toLong()
            this.crc = crc
        }
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun buildFinalCardObject(
        normalized: JsonObject,
        data: JsonObject,
        assets: List<JsonObject>,
        hasEmotions: Boolean,
    ): JsonObject {
        val nowSec = System.currentTimeMillis() / 1000L
        val exts = (data["extensions"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        val risuai = (exts["risuai"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        if (hasEmotions) {
            risuai["viewScreen"] = JsonPrimitive("emotion")
        } else if ("viewScreen" !in risuai) {
            risuai["viewScreen"] = JsonPrimitive("none")
        }
        exts["risuai"] = JsonObject(risuai)

        val nextData = data.toMutableMap()
        nextData["assets"] = JsonArray(assets)
        nextData["modification_date"] = JsonPrimitive(nowSec)
        if ("creation_date" !in nextData) {
            nextData["creation_date"] = JsonPrimitive(nowSec)
        }
        nextData["extensions"] = JsonObject(exts)

        val nextRoot = normalized.toMutableMap()
        nextRoot["spec"] = JsonPrimitive("chara_card_v3")
        nextRoot["spec_version"] = JsonPrimitive("3.0")
        nextRoot["data"] = JsonObject(nextData)
        return JsonObject(nextRoot)
    }

    /** Encodes a RisuAI `module.risum` binary matching RisuAI's exact wire format. */
    internal fun buildRisum(
        name: String,
        description: String,
        id: String,
        trigger: JsonArray,
        regex: JsonArray,
    ): ByteArray {
        val root = buildJsonObject {
            put(
                "module",
                buildJsonObject {
                    put("name", name)
                    put("description", description)
                    put("id", id)
                    put("trigger", trigger)
                    put("regex", regex)
                    put("assets", JsonArray(emptyList()))
                },
            )
            put("type", "risuModule")
        }
        val raw = CardCodec.prettyEncode(root).toByteArray(StandardCharsets.UTF_8)
        val encoded = ByteArray(raw.size)
        for (i in raw.indices) {
            encoded[i] = RISUM_ENCODE_TABLE[raw[i].toInt() and 0xFF].toByte()
        }
        val out = ByteArray(6 + encoded.size + 1)
        out[0] = 111
        out[1] = 0
        ByteBuffer.wrap(out, 2, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(encoded.size)
        System.arraycopy(encoded, 0, out, 6, encoded.size)
        out[6 + encoded.size] = 0
        return out
    }

    private fun toPngBytes(iconBytes: ByteArray?): ByteArray {
        if (iconBytes == null || iconBytes.isEmpty()) {
            return Base64.getDecoder().decode(FALLBACK_PNG_B64)
        }
        if (CardCodec.isPng(iconBytes)) return iconBytes
        val bmp = runCatching { BitmapFactory.decodeByteArray(iconBytes, 0, iconBytes.size) }.getOrNull()
        if (bmp != null) {
            val out = ByteArrayOutputStream()
            if (bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                return out.toByteArray()
            }
        }
        return Base64.getDecoder().decode(FALLBACK_PNG_B64)
    }

    private fun toJpegBytes(iconBytes: ByteArray?): ByteArray {
        if (iconBytes == null || iconBytes.isEmpty()) {
            return Base64.getDecoder().decode(FALLBACK_JPEG_B64)
        }
        if (iconBytes.size >= 3 &&
            iconBytes[0] == 0xFF.toByte() &&
            iconBytes[1] == 0xD8.toByte() &&
            iconBytes[2] == 0xFF.toByte()
        ) {
            return iconBytes
        }
        val bmp = runCatching { BitmapFactory.decodeByteArray(iconBytes, 0, iconBytes.size) }.getOrNull()
        if (bmp != null) {
            val out = ByteArrayOutputStream()
            if (bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                return out.toByteArray()
            }
        }
        return Base64.getDecoder().decode(FALLBACK_JPEG_B64)
    }

    /** Strips old `tEXt` chunks and inserts new `tEXt` chunks right before `IEND`. */
    internal fun writePngTextChunks(pngBytes: ByteArray, textChunks: List<Pair<String, String>>): ByteArray {
        require(CardCodec.isPng(pngBytes)) { "PNG 파일이 아닙니다." }
        val out = ByteArrayOutputStream(pngBytes.size + 4096)
        out.write(PNG_SIG)

        var pos = 8
        while (pos + 8 <= pngBytes.size) {
            val len = ByteBuffer.wrap(pngBytes, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            if (len < 0 || pos + 12 + len > pngBytes.size) break
            val type = String(pngBytes, pos + 4, 4, StandardCharsets.US_ASCII)
            val dataStart = pos + 8
            if (type == "IEND") {
                for ((k, v) in textChunks) {
                    val keyBytes = k.toByteArray(StandardCharsets.ISO_8859_1)
                    val valBytes = v.toByteArray(StandardCharsets.ISO_8859_1)
                    val payload = ByteArray(keyBytes.size + 1 + valBytes.size)
                    System.arraycopy(keyBytes, 0, payload, 0, keyBytes.size)
                    payload[keyBytes.size] = 0
                    System.arraycopy(valBytes, 0, payload, keyBytes.size + 1, valBytes.size)
                    writeChunk(out, "tEXt", payload)
                }
                writeChunk(out, type, pngBytes.copyOfRange(dataStart, dataStart + len))
                break
            } else if (type != "tEXt") {
                writeChunk(out, type, pngBytes.copyOfRange(dataStart, dataStart + len))
            }
            pos += 12 + len
        }
        return out.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
        val header = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        out.write(header)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value.toInt()
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc).array())
    }

    private fun detectExt(bytes: ByteArray, fallback: String): String = when {
        CardCodec.isPng(bytes) -> "png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
        bytes.size >= 12 &&
            String(bytes, 0, 4, StandardCharsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, StandardCharsets.US_ASCII) == "WEBP" -> "webp"
        bytes.size >= 6 && String(bytes, 0, 3, StandardCharsets.US_ASCII) == "GIF" -> "gif"
        else -> fallback.lowercase().ifBlank { "png" }
    }

    private fun assetItype(ext: String): String = when (ext.lowercase()) {
        "png", "jpg", "jpeg", "gif", "webp", "avif" -> "image"
        "mp3", "wav", "ogg", "flac" -> "audio"
        "mp4", "webm", "mov", "avi", "mkv" -> "video"
        "mmd", "obj" -> "model"
        "safetensors", "cpkt", "onnx" -> "ai"
        "otf", "ttf", "woff", "woff2" -> "fonts"
        "js", "ts", "lua" -> "code"
        else -> "other"
    }

    private fun safeFileName(name: String): String =
        name.replace(Regex("[<>:\"/\\\\|?*.,]"), "").trim().ifEmpty { "character" }

    private fun safeAssetPathSegment(name: String): String =
        name.replace(Regex("[<>:\"/\\\\|?*]"), "_").trim().ifEmpty { "asset" }
}
