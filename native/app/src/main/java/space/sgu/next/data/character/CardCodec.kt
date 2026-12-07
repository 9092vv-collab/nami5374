package space.sgu.next.data.character

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import space.sgu.next.core.storage.JsonCodec
import java.io.File
import java.io.InputStream
import java.util.Base64
import java.util.zip.ZipInputStream

/**
 * Pure-Kotlin RisuAI Character Card V3 / PNG / CHARX / module.risum codec.
 *
 * Always preserves unknown fields inside `card` and `card.data` so RisuAI extensions stay intact.
 */
object CardCodec {
    private val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

    private val RISUM_ENC = intArrayOf(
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
    private val RISUM_DEC = IntArray(256).also { dec ->
        for (i in 0 until 256) dec[RISUM_ENC[i]] = i
    }

    fun normalize(raw: JsonObject): JsonObject {
        val dataObj = (raw["data"] as? JsonObject) ?: raw
        val top = raw.toMutableMap()
        if (top["spec"] == null) top["spec"] = JsonPrimitive("chara_card_v3")
        if (top["spec_version"] == null) top["spec_version"] = JsonPrimitive("3.0")
        top["data"] = dataObj
        return JsonObject(top)
    }

    fun parseJson(text: String): JsonObject {
        val parsed = JsonCodec.parseObjectOrNull(text) ?: error("올바른 캐릭터 카드 JSON이 아니에요.")
        return normalize(parsed)
    }

    fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()

    fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())

    /** Extracts CCv3 (`ccv3`) or CCv2 (`chara`) JSON from PNG `tEXt` chunks. */
    fun readPngCard(bytes: ByteArray): JsonObject {
        if (!isPng(bytes)) error("PNG 파일이 아니에요.")
        var pos = 8
        var v3: String? = null
        var v2: String? = null
        while (pos + 12 <= bytes.size) {
            val len = ((bytes[pos].toInt() and 0xFF) shl 24) or
                ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            val type = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            val start = pos + 8
            if (len < 0 || start + len > bytes.size) break
            if (type == "tEXt") {
                val chunk = bytes.copyOfRange(start, start + len)
                val zero = chunk.indexOf(0.toByte())
                if (zero > 0) {
                    val key = String(chunk, 0, zero, Charsets.ISO_8859_1)
                    val value = String(chunk, zero + 1, chunk.size - zero - 1, Charsets.ISO_8859_1)
                    if (key.equals("ccv3", ignoreCase = true)) v3 = value
                    if (key.equals("chara", ignoreCase = true)) v2 = value
                }
            }
            if (type == "IEND") break
            pos = start + len + 4
        }
        val b64 = v3 ?: v2 ?: error("이 PNG에는 캐릭터 카드 정보(ccv3/chara)가 없어요.")
        val decoded = Base64.getMimeDecoder().decode(b64.trim())
        return parseJson(String(decoded, Charsets.UTF_8))
    }

    /** Zip-slip safe CHARX extraction; merges module.risum triggers/regex into card.data.extensions.risuai. */
    fun unzipCharx(input: InputStream, dest: File): JsonObject {
        dest.mkdirs()
        val base = dest.canonicalPath + File.separator
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = File(dest, entry.name)
                if (!out.canonicalPath.startsWith(base)) continue
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        val cardFile = File(dest, "card.json")
        if (!cardFile.isFile) error("CHARX 안에 card.json이 없어요.")
        val raw = parseJson(cardFile.readText(Charsets.UTF_8))
        return mergeRisum(raw, dest)
    }

    fun readRisum(bytes: ByteArray): JsonObject? {
        if (bytes.size < 6 || (bytes[0].toInt() and 0xFF) != 111 || bytes[1].toInt() != 0) return null
        val len = (bytes[2].toInt() and 0xFF) or
            ((bytes[3].toInt() and 0xFF) shl 8) or
            ((bytes[4].toInt() and 0xFF) shl 16) or
            ((bytes[5].toInt() and 0xFF) shl 24)
        if (len < 0 || 6 + len > bytes.size) return null
        val decoded = ByteArray(len) { i -> RISUM_DEC[bytes[6 + i].toInt() and 0xFF].toByte() }
        val root = JsonCodec.parseObjectOrNull(String(decoded, Charsets.UTF_8)) ?: return null
        val type = (root["type"] as? JsonPrimitive)?.contentOrNull
        return if (type == "risuModule") root["module"] as? JsonObject else null
    }

    fun mergeRisum(card: JsonObject, xDir: File): JsonObject {
        val risumFile = File(xDir, "module.risum")
        if (!risumFile.isFile) return card
        val module = readRisum(risumFile.readBytes()) ?: return card
        val data = card["data"] as? JsonObject ?: return card
        val ext = data["extensions"] as? JsonObject ?: JsonObject(emptyMap())
        val risu = ext["risuai"] as? JsonObject ?: JsonObject(emptyMap())
        val mergedRisu = JsonObject(
            risu + mapOf(
                "triggerscript" to (module["trigger"] ?: JsonArray(emptyList())),
                "customScripts" to (module["regex"] ?: JsonArray(emptyList())),
            ),
        )
        return JsonObject(
            card + ("data" to JsonObject(data + ("extensions" to JsonObject(ext + ("risuai" to mergedRisu))))),
        )
    }

    fun findMainIconInCharx(card: JsonObject, xDir: File): File? {
        val assets = ((card["data"] as? JsonObject)?.get("assets") as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
        val mainAsset = assets.firstOrNull {
            (it["type"] as? JsonPrimitive)?.contentOrNull == "icon" &&
                (it["name"] as? JsonPrimitive)?.contentOrNull == "main"
        } ?: assets.firstOrNull { (it["type"] as? JsonPrimitive)?.contentOrNull == "icon" }
        val uri = (mainAsset?.get("uri") as? JsonPrimitive)?.contentOrNull ?: return null
        val rel = when {
            uri.startsWith("embeded://") -> uri.removePrefix("embeded://")
            uri.startsWith("embedded://") -> uri.removePrefix("embedded://")
            else -> return null
        }
        return File(xDir, rel).takeIf { it.isFile }
    }

    // ---------- Nested JSON path helpers (preserve unknown sibling fields) ----------

    fun getAt(data: JsonObject?, path: List<String>): JsonElement? {
        var cur: JsonElement? = data
        for (segment in path) {
            cur = (cur as? JsonObject)?.get(segment) ?: return null
        }
        return cur
    }

    fun getString(data: JsonObject?, path: List<String>): String =
        (getAt(data, path) as? JsonPrimitive)?.contentOrNull ?: ""

    fun getBool(data: JsonObject?, path: List<String>): Boolean =
        (getAt(data, path) as? JsonPrimitive)?.booleanOrNull ?: false

    fun setAt(data: JsonObject, path: List<String>, value: JsonElement): JsonObject {
        if (path.size == 1) return JsonObject(data + (path[0] to value))
        val child = data[path[0]] as? JsonObject ?: JsonObject(emptyMap())
        return JsonObject(data + (path[0] to setAt(child, path.drop(1), value)))
    }

    fun removeAt(data: JsonObject, path: List<String>): JsonObject {
        if (path.size == 1) return JsonObject(data - path[0])
        val child = data[path[0]] as? JsonObject ?: return data
        return JsonObject(data + (path[0] to removeAt(child, path.drop(1))))
    }

    fun prettyEncode(element: JsonElement): String =
        prettyJson.encodeToString(JsonElement.serializer(), element)

    fun blankCard(name: String, creator: String): JsonObject = normalize(
        buildJsonObject {
            put(
                "data",
                buildJsonObject {
                    put("name", JsonPrimitive(name))
                    put("nickname", JsonPrimitive(""))
                    put("creator", JsonPrimitive(creator))
                    put("character_version", JsonPrimitive("1.0"))
                    put("creator_notes", JsonPrimitive(""))
                    put("description", JsonPrimitive(""))
                    put("first_mes", JsonPrimitive(""))
                    put("mes_example", JsonPrimitive(""))
                    put("system_prompt", JsonPrimitive(""))
                    put("post_history_instructions", JsonPrimitive(""))
                    put("scenario", JsonPrimitive(""))
                    put("personality", JsonPrimitive(""))
                    put("alternate_greetings", JsonArray(emptyList()))
                    put("tags", JsonArray(emptyList()))
                },
            )
        },
    )
}
