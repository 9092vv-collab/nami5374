package space.sgu.next.data.preset

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.string
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin RisuAI standalone preset codec (`.risup` / `.risupreset` / `.json`).
 *
 * Strictly standalone editor codec — does NOT import RisuAI presets into SGU workshop presets.
 * Preserves unknown settings, binary `$bin`, and msgpack `$ext` fields losslessly on round-trip.
 */
object RisuPresetCodec {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private val ENC = hex(
        "c40d1e0bbd2b3f55fc456ef566534f1ae0bb309486ba6bbf41506f9befdeb710611720df3289a89d6dabc990000c5dafd2c156e516649182657497ca23d652d1ffb4a0e82f8a58385a60199649dbd7c83b3e434ba56347aa6a2992f415cf623478d31d3ce2058e2a570e1bcd4c2df2402c2579480fb27ab5a76c37e69c7b547efe87dc9a02e433a2ebb12e03dd99a6b0e7d58818837cf6bee15c9fc321461f084ed076125feefd8f44eaa35e8b2809359e69cc0ac78507ad4af377e967d4da848093b64d73fa27267f04c6fbf1723951c236a968acf8edc5b9cbce75a43d81d942701c9511bcd88c98f959a113f7147db3ec71c0e38df001ae5b310624223ab8",
    )
    private val DEC = hex(
        "2cf7848bc965fbb69faeb3032d0169741fe4a3ecee5c3421934a0f6ae262029e229cfd3cfc71c7c6ad596705706d8a4412fa24865fafd17a47cefe5063dd51066f18e052a8099d56734cb8536cc3a00e19cf3e0d7e07326846ea48f9992eaba449205e5535380cbcd3b1581679280a1ae1f2cdc439dba2ba6072767d95ef7fc8c0de3794bfb51481922545ace7f566a72b365ac113e34b3ae88d831b7c27b09a42eb87aadc548e7826d25729d4b7f82f8f8975f04177c21effd81511e5049717f331d09b00d7cab44f2a3bd9b26bda5da13f3061bd913d4ee6dfbe4d828c1d23109864f485337b9043bba988f1d6a51cf6cc6eb95b0b96edd5e9c5cb08a68040",
    )

    private val prettyJson = Json { prettyPrint = true; prettyPrintIndent = "  " }

    val TEXT_TYPES = setOf("plain", "jailbreak", "cot", "chatML")
    val FORMAT_TYPES = setOf("persona", "description", "lorebook", "postEverything", "memory", "authornote")

    val TYPES: List<Pair<String, String>> = listOf(
        "plain" to "순수 프롬프트",
        "jailbreak" to "탈옥 프롬프트",
        "chat" to "챗",
        "persona" to "페르소나 프롬프트",
        "description" to "캐릭터 설명",
        "authornote" to "작가의 노트",
        "lorebook" to "로어북",
        "memory" to "장기 기억",
        "postEverything" to "최종 삽입 프롬프트",
        "chatML" to "chatML",
        "cache" to "캐시 포인트",
    )

    val SPECIAL: List<Pair<String, String>> = listOf(
        "normal" to "없음",
        "main" to "메인 프롬프트",
        "globalNote" to "글로벌 노트",
    )

    private fun rpack(bytes: ByteArray, table: ByteArray) =
        ByteArray(bytes.size) { table[bytes[it].toInt() and 0xFF] }

    private fun aesKey(): SecretKeySpec =
        SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("risupreset".toByteArray(Charsets.UTF_8)), "AES")

    private fun aes(mode: Int, bytes: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, aesKey(), GCMParameterSpec(128, ByteArray(12)))
            doFinal(bytes)
        }

    private fun inflate(bytes: ByteArray): ByteArray = when {
        bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte() ->
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        bytes.isNotEmpty() && bytes[0] == 0x78.toByte() ->
            InflaterInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        else ->
            InflaterInputStream(ByteArrayInputStream(bytes), Inflater(true)).use { it.readBytes() }
    }

    fun decode(bytes: ByteArray, fileName: String): JsonObject {
        val lower = fileName.lowercase()
        val obj: JsonObject = if (lower.endsWith(".risup") || lower.endsWith(".risupreset")) {
            val raw = if (lower.endsWith(".risup")) rpack(bytes, DEC) else bytes
            val outer = MsgPack.read(inflate(raw)) as? JsonObject ?: error("RisuAI 프리셋 파일이 아니에요.")
            val ver = (outer["presetVersion"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt()
            if ((ver != 0 && ver != 2) || outer.string("type") != "preset") {
                error("지원하지 않는 RisuAI 프리셋 버전이에요.")
            }
            val encrypted = binOf(outer["preset"] ?: outer["pres"]) ?: error("프리셋 본문이 비어 있어요.")
            MsgPack.read(aes(Cipher.DECRYPT_MODE, encrypted)) as? JsonObject ?: error("프리셋 복호화에 실패했어요.")
        } else {
            JsonCodec.parseObjectOrNull(bytes.toString(Charsets.UTF_8)) ?: error("올바른 JSON 파일이 아니에요.")
        }

        if (obj["promptTemplate"] !is JsonArray && obj["mainPrompt"] == null && obj["jailbreak"] == null) {
            error("RisuAI 프롬프트 프리셋 형식이 아니에요.")
        }
        return obj
    }

    fun encodeRisup(preset0: JsonObject, packed: Boolean = true): ByteArray {
        val cleaned = scrubSecrets(preset0)
        val inner = aes(Cipher.ENCRYPT_MODE, MsgPack.write(cleaned))
        val outer = MsgPack.write(
            JsonObject(
                mapOf(
                    "presetVersion" to JsonPrimitive(2),
                    "type" to JsonPrimitive("preset"),
                    "preset" to bin(inner),
                ),
            ),
        )
        val gz = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(outer) }
        }.toByteArray()
        return if (packed) rpack(gz, ENC) else gz
    }

    fun encodeJson(preset0: JsonObject): ByteArray =
        prettyJson.encodeToString(JsonElement.serializer(), scrubSecrets(preset0)).toByteArray(Charsets.UTF_8)

    private fun scrubSecrets(preset: JsonObject): JsonObject {
        val sensitive = listOf(
            "openAIKey", "forceReplaceUrl", "forceReplaceUrl2",
            "proxyKey", "textgenWebUIStreamURL", "textgenWebUIBlockingURL",
        )
        val cleared = sensitive.filter { preset.containsKey(it) }.associateWith { JsonPrimitive("") }
        return JsonObject(preset + cleared)
    }

    fun items(preset: JsonObject): List<JsonObject> =
        (preset["promptTemplate"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    fun withItems(preset: JsonObject, items: List<JsonObject>): JsonObject =
        JsonObject(preset + ("promptTemplate" to JsonArray(items)))

    fun typeLabel(item: JsonObject): String = when (item.string("type")) {
        "plain" -> when (item.string("type2")) {
            "main" -> "메인 프롬프트"
            "globalNote" -> "글로벌 노트"
            else -> "순수 프롬프트"
        }
        "cot" -> "생각의 사슬 (CoT)"
        else -> TYPES.firstOrNull { it.first == item.string("type") }?.second ?: item.string("type")
    }

    fun roleLabel(role: String): String = when (role) {
        "user" -> "유저"
        "bot" -> "봇"
        "system" -> "시스템"
        "assistant" -> "어시스턴트"
        "all" -> "전체"
        else -> role.ifBlank { "시스템" }
    }

    fun textKey(item: JsonObject): String? = when (item.string("type")) {
        in TEXT_TYPES -> "text"
        in FORMAT_TYPES -> "innerFormat"
        else -> null
    }

    fun newPlainBlock(): JsonObject = JsonObject(
        mapOf(
            "name" to JsonPrimitive("새 프롬프트"),
            "type" to JsonPrimitive("plain"),
            "type2" to JsonPrimitive("normal"),
            "text" to JsonPrimitive(""),
            "role" to JsonPrimitive("system"),
        ),
    )

    fun retype(item: JsonObject, name: String, type: String, type2: String, role: String): JsonObject {
        val m = item.toMutableMap()
        m["name"] = JsonPrimitive(name)
        val changed = item.string("type") != type
        m["type"] = JsonPrimitive(type)
        when (type) {
            "plain", "jailbreak", "cot" -> {
                if (m["text"] !is JsonPrimitive) m["text"] = JsonPrimitive("")
                m["role"] = JsonPrimitive(role.ifBlank { "system" })
                m["type2"] = JsonPrimitive(type2)
            }
            "chatML" -> if (m["text"] !is JsonPrimitive) m["text"] = JsonPrimitive("")
            "cache" -> if (changed) {
                m["depth"] = JsonPrimitive(1)
                m["role"] = JsonPrimitive("all")
            }
            "chat" -> if (changed) {
                m["rangeStart"] = JsonPrimitive(-1000)
                m["rangeEnd"] = JsonPrimitive("end")
            }
            "persona", "description", "authornote", "memory" -> {
                if (item.string("role2") !in setOf("user", "bot", "system", "assistant")) {
                    m["role2"] = JsonPrimitive("system")
                }
            }
        }
        return JsonObject(m)
    }

    private fun bin(bytes: ByteArray): JsonObject =
        JsonObject(mapOf("\$bin" to JsonPrimitive(Base64.getEncoder().encodeToString(bytes))))

    private fun binOf(elem: JsonElement?): ByteArray? =
        (elem as? JsonObject)?.string("\$bin")?.takeIf(String::isNotBlank)?.let { Base64.getMimeDecoder().decode(it) }

    // ---------- Standard MessagePack reader/writer ----------

    private object MsgPack {
        fun read(bytes: ByteArray): JsonElement = Reader(bytes).value()
        fun write(elem: JsonElement): ByteArray = ByteArrayOutputStream().also { encodeTo(it, elem) }.toByteArray()

        private class Reader(val b: ByteArray) {
            var i = 0
            fun u8() = b[i++].toInt() and 0xFF
            fun u16() = (u8() shl 8) or u8()
            fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()
            fun i64(): Long {
                var v = 0L
                repeat(8) { v = (v shl 8) or u8().toLong() }
                return v
            }
            fun bytes(n: Int) = b.copyOfRange(i, i + n).also { i += n }
            fun str(n: Int) = String(bytes(n), Charsets.UTF_8)
            fun arr(n: Int) = JsonArray(List(n) { value() })
            fun map(n: Int): JsonObject {
                val m = LinkedHashMap<String, JsonElement>()
                repeat(n) {
                    val k = value()
                    m[(k as? JsonPrimitive)?.contentOrNull ?: k.toString()] = value()
                }
                return JsonObject(m)
            }
            fun ext(n: Int): JsonElement {
                val t = b[i++].toInt()
                return JsonObject(
                    mapOf(
                        "\$ext" to JsonPrimitive(t),
                        "\$data" to JsonPrimitive(Base64.getEncoder().encodeToString(bytes(n))),
                    ),
                )
            }

            fun value(): JsonElement {
                val c = u8()
                return when {
                    c <= 0x7f -> JsonPrimitive(c)
                    c in 0x80..0x8f -> map(c and 0x0f)
                    c in 0x90..0x9f -> arr(c and 0x0f)
                    c in 0xa0..0xbf -> JsonPrimitive(str(c and 0x1f))
                    c >= 0xe0 -> JsonPrimitive(c - 256)
                    else -> when (c) {
                        0xc0 -> JsonNull
                        0xc2 -> JsonPrimitive(false)
                        0xc3 -> JsonPrimitive(true)
                        0xc4 -> bin(bytes(u8()))
                        0xc5 -> bin(bytes(u16()))
                        0xc6 -> bin(bytes(u32().toInt()))
                        0xc7 -> ext(u8())
                        0xc8 -> ext(u16())
                        0xc9 -> ext(u32().toInt())
                        0xca -> JsonPrimitive(java.lang.Float.intBitsToFloat(u32().toInt()).toDouble())
                        0xcb -> JsonPrimitive(java.lang.Double.longBitsToDouble(i64()))
                        0xcc -> JsonPrimitive(u8())
                        0xcd -> JsonPrimitive(u16())
                        0xce -> JsonPrimitive(u32())
                        0xcf -> BigInteger(1, bytes(8)).let { bi ->
                            if (bi <= BigInteger.valueOf(Long.MAX_VALUE)) JsonPrimitive(bi.toLong()) else JsonPrimitive(bi.toDouble())
                        }
                        0xd0 -> JsonPrimitive(b[i++].toInt())
                        0xd1 -> JsonPrimitive(u16().toShort().toInt())
                        0xd2 -> JsonPrimitive(u32().toInt())
                        0xd3 -> JsonPrimitive(i64())
                        0xd4 -> ext(1)
                        0xd5 -> ext(2)
                        0xd6 -> ext(4)
                        0xd7 -> ext(8)
                        0xd8 -> ext(16)
                        0xd9 -> JsonPrimitive(str(u8()))
                        0xda -> JsonPrimitive(str(u16()))
                        0xdb -> JsonPrimitive(str(u32().toInt()))
                        0xdc -> arr(u16())
                        0xdd -> arr(u32().toInt())
                        0xde -> map(u16())
                        0xdf -> map(u32().toInt())
                        else -> error("MessagePack 형식 오류 (0x${c.toString(16)})")
                    }
                }
            }
        }

        private fun be(out: ByteArrayOutputStream, v: Long, bytes: Int) {
            for (k in bytes - 1 downTo 0) out.write(((v ushr (8 * k)) and 0xFF).toInt())
        }

        private fun writeLen(out: ByteArrayOutputStream, n: Int, fix: Int?, fixMax: Int, c8: Int?, c16: Int, c32: Int) = when {
            fix != null && n <= fixMax -> out.write(fix or n)
            c8 != null && n <= 0xff -> { out.write(c8); out.write(n) }
            n <= 0xffff -> { out.write(c16); be(out, n.toLong(), 2) }
            else -> { out.write(c32); be(out, n.toLong(), 4) }
        }

        private fun encodeTo(out: ByteArrayOutputStream, elem: JsonElement) {
            when (elem) {
                is JsonNull -> out.write(0xc0)
                is JsonObject -> {
                    binOf(elem)?.takeIf { elem.size == 1 }?.let { d ->
                        writeLen(out, d.size, null, 0, 0xc4, 0xc5, 0xc6)
                        out.write(d)
                        return
                    }
                    if (elem.size == 2 && elem.containsKey("\$ext") && elem.containsKey("\$data")) {
                        val d = Base64.getMimeDecoder().decode(elem.string("\$data"))
                        val t = elem.string("\$ext").toInt()
                        when (d.size) {
                            1 -> out.write(0xd4); 2 -> out.write(0xd5); 4 -> out.write(0xd6); 8 -> out.write(0xd7); 16 -> out.write(0xd8)
                            else -> writeLen(out, d.size, null, 0, 0xc7, 0xc8, 0xc9)
                        }
                        out.write(t and 0xFF)
                        out.write(d)
                        return
                    }
                    writeLen(out, elem.size, 0x80, 15, null, 0xde, 0xdf)
                    elem.forEach { (k, v) ->
                        encodeTo(out, JsonPrimitive(k))
                        encodeTo(out, v)
                    }
                }
                is JsonArray -> {
                    writeLen(out, elem.size, 0x90, 15, null, 0xdc, 0xdd)
                    elem.forEach { encodeTo(out, it) }
                }
                is JsonPrimitive -> {
                    if (elem.isString) {
                        val d = elem.content.toByteArray(Charsets.UTF_8)
                        writeLen(out, d.size, 0xa0, 31, 0xd9, 0xda, 0xdb)
                        out.write(d)
                        return
                    }
                    elem.booleanOrNull?.let {
                        out.write(if (it) 0xc3 else 0xc2)
                        return
                    }
                    val t = elem.content
                    val l = if (t.none { it == '.' || it == 'e' || it == 'E' }) t.toLongOrNull() else null
                    when {
                        l == null -> { out.write(0xcb); be(out, java.lang.Double.doubleToLongBits(t.toDouble()), 8) }
                        l in 0L..0x7fL -> out.write(l.toInt())
                        l in -32L..-1L -> out.write((l + 256).toInt())
                        l in 0L..0xffL -> { out.write(0xcc); be(out, l, 1) }
                        l in 0L..0xffffL -> { out.write(0xcd); be(out, l, 2) }
                        l in 0L..0xffffffffL -> { out.write(0xce); be(out, l, 4) }
                        l in -128L..127L -> { out.write(0xd0); be(out, l, 1) }
                        l in -32768L..32767L -> { out.write(0xd1); be(out, l, 2) }
                        l in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() -> { out.write(0xd2); be(out, l, 4) }
                        else -> { out.write(0xd3); be(out, l, 8) }
                    }
                }
            }
        }
    }
}
