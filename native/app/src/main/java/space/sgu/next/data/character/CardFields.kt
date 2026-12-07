package space.sgu.next.data.character

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import space.sgu.next.core.storage.JsonCodec
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

/**
 * Exact RisuAI Character Card V3 field paths and structured helpers for:
 * - Basic text fields & alternate greetings
 * - Lorebook entries, folders, and settings
 * - Regex scripts, Lua/V2 trigger scripts, Bias, and Onboarding
 *
 * Every mutation preserves unknown fields in the stored JSON object.
 */
object CardFields {
    private val RISU = listOf("extensions", "risuai")
    private fun risu(key: String) = RISU + key

    // Character basic paths
    val NAME = listOf("name")
    val NICKNAME = listOf("nickname")
    val CREATOR = listOf("creator")
    val VERSION = listOf("character_version")
    val CREATOR_NOTES = listOf("creator_notes")
    val DESCRIPTION = listOf("description")
    val FIRST_MESSAGE = listOf("first_mes")
    val ALTERNATE_GREETINGS = listOf("alternate_greetings")
    val LORE_BOOK = listOf("character_book")
    val LORE_ENTRIES = listOf("character_book", "entries")

    // Script paths
    val BACKGROUND_HTML = risu("backgroundHTML")
    val REGEX_SCRIPTS = risu("customScripts")
    val TRIGGER_SCRIPT = risu("triggerscript")
    val DEFAULT_VARIABLES = risu("defaultVariables")
    val CUSTOM_TOGGLES = risu("toggles")
    val ONBOARDING = risu("onboarding")
    val LOW_LEVEL_ACCESS = risu("lowLevelAccess")

    // Etc paths
    val BIAS = risu("bias")
    val EXAMPLE_MESSAGE = listOf("mes_example")
    val SYSTEM_PROMPT = listOf("system_prompt")
    val REPLACE_GLOBAL_NOTE = listOf("post_history_instructions")
    val ADDITIONAL_TEXT = risu("additionalText")
    val TRANSLATOR_NOTE = risu("translatorNote")
    val HIDE_CHAT_ICON = risu("hideChatIcon")
    val UTILITY_BOT = risu("utilityBot")
    val ESCAPE_OUTPUT = risu("escapeOutput")

    fun str(obj: JsonObject?, key: String): String =
        (obj?.get(key) as? JsonPrimitive)?.contentOrNull ?: ""

    fun bool(obj: JsonObject?, key: String): Boolean {
        val p = obj?.get(key) as? JsonPrimitive ?: return false
        return p.booleanOrNull ?: (p.contentOrNull?.equals("true", ignoreCase = true) == true)
    }

    fun num(obj: JsonObject?, key: String): Double? =
        (obj?.get(key) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }

    fun objList(data: JsonObject?, path: List<String>): List<JsonObject> =
        (CardCodec.getAt(data, path) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    fun alternateGreetings(data: JsonObject?): List<String> =
        (CardCodec.getAt(data, ALTERNATE_GREETINGS) as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: emptyList()

    fun setAlternateGreetings(data: JsonObject, list: List<String>): JsonObject =
        CardCodec.setAt(data, ALTERNATE_GREETINGS, JsonArray(list.map(::JsonPrimitive)))

    fun newId(prefix: String): String =
        "${prefix}_${System.currentTimeMillis().toString(36)}${Random.nextInt(1000, 9999).toString(36)}"

    private const val ID_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"

    /** 짧은 id: [prefix] + 3자리(숫자·영문 소문자, 46,656가지). [taken]에 있으면 다시 뽑음. */
    fun shortId(prefix: String, taken: Collection<String> = emptyList()): String {
        val takenSet = if (taken is Set<String>) taken else taken.toHashSet()
        val buf = CharArray(prefix.length + 3)
        for (i in prefix.indices) buf[i] = prefix[i]
        while (true) {
            buf[prefix.length] = ID_CHARS[Random.nextInt(ID_CHARS.length)]
            buf[prefix.length + 1] = ID_CHARS[Random.nextInt(ID_CHARS.length)]
            buf[prefix.length + 2] = ID_CHARS[Random.nextInt(ID_CHARS.length)]
            val id = String(buf)
            if (id !in takenSet) return id
        }
    }

    private fun JsonObject.patch(vararg pairs: Pair<String, JsonElement?>): JsonObject {
        val m = toMutableMap()
        for ((k, v) in pairs) {
            if (v == null) m.remove(k) else m[k] = v
        }
        return JsonObject(m)
    }

    // ---------- Lorebook ----------

    fun loreEntries(data: JsonObject?): List<JsonObject> = objList(data, LORE_ENTRIES)
    fun isLoreFolder(entry: JsonObject): Boolean = str(entry, "mode") == "folder"
    fun loreFolderKey(entry: JsonObject): String =
        ((entry["keys"] as? JsonArray)?.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: ""

    fun loreName(entry: JsonObject): String = str(entry, "comment").ifBlank { str(entry, "name") }

    fun loreKeysText(entry: JsonObject, key: String = "keys"): String =
        (entry[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString(", ") ?: ""

    fun loreCaseSensitive(entry: JsonObject): Boolean =
        bool(entry, "case_sensitive") || bool(entry["extensions"] as? JsonObject, "risu_case_sensitive")

    fun loreInsertOrder(entry: JsonObject): Int = num(entry, "insertion_order")?.toInt() ?: 100

    fun loreChildren(list: List<JsonObject>, folder: JsonObject): List<JsonObject> {
        val fKey = loreFolderKey(folder)
        return list.filter { !isLoreFolder(it) && str(it, "folder") == fKey }
    }

    private fun splitCsv(text: String): JsonArray =
        JsonArray(text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map(::JsonPrimitive))

    fun newLoreEntry(folderKey: String? = null): JsonObject = JsonObject(
        buildMap {
            put("keys", JsonArray(emptyList()))
            put("content", JsonPrimitive(""))
            put("extensions", JsonObject(mapOf("risu_case_sensitive" to JsonPrimitive(false))))
            put("enabled", JsonPrimitive(true))
            put("insertion_order", JsonPrimitive(100))
            put("constant", JsonPrimitive(false))
            put("selective", JsonPrimitive(false))
            put("name", JsonPrimitive(""))
            put("comment", JsonPrimitive(""))
            put("case_sensitive", JsonPrimitive(false))
            put("use_regex", JsonPrimitive(false))
            put("mode", JsonPrimitive("normal"))
            if (!folderKey.isNullOrBlank()) put("folder", JsonPrimitive(folderKey))
        },
    )

    fun newLoreFolder(name: String = "새 폴더"): JsonObject {
        val key = "folder:${newId("lore")}"
        return newLoreEntry().patch(
            "keys" to JsonArray(listOf(JsonPrimitive(key))),
            "name" to JsonPrimitive(name),
            "comment" to JsonPrimitive(name),
            "mode" to JsonPrimitive("folder"),
        )
    }

    fun buildLoreEntry(
        base: JsonObject,
        name: String,
        keys: String,
        secondKeys: String,
        content: String,
        folderKey: String?,
        alwaysActive: Boolean,
        selective: Boolean,
        useRegex: Boolean,
        caseSensitive: Boolean,
        insertOrder: Int,
    ): JsonObject {
        val folderMode = isLoreFolder(base)
        val ext = (base["extensions"] as? JsonObject ?: JsonObject(emptyMap()))
            .patch("risu_case_sensitive" to JsonPrimitive(caseSensitive))
        return base.patch(
            "keys" to if (folderMode) (base["keys"] ?: JsonArray(emptyList())) else splitCsv(keys),
            "secondary_keys" to if (selective && !folderMode) splitCsv(secondKeys) else null,
            "content" to if (folderMode) JsonPrimitive("") else JsonPrimitive(content),
            "extensions" to ext,
            "enabled" to (base["enabled"] ?: JsonPrimitive(true)),
            "insertion_order" to JsonPrimitive(insertOrder),
            "constant" to JsonPrimitive(alwaysActive),
            "selective" to JsonPrimitive(selective),
            "name" to JsonPrimitive(name),
            "comment" to JsonPrimitive(name),
            "case_sensitive" to JsonPrimitive(caseSensitive),
            "use_regex" to JsonPrimitive(useRegex),
            "mode" to JsonPrimitive(if (folderMode) "folder" else "normal"),
            "folder" to if (!folderMode && !folderKey.isNullOrBlank()) JsonPrimitive(folderKey) else null,
        )
    }

    fun syncLoreFolders(list: List<JsonObject>): List<JsonObject> = list.map { entry ->
        if (!isLoreFolder(entry)) return@map entry
        val kids = loreChildren(list, entry)
        if (kids.isEmpty()) {
            entry
        } else {
            val allConstant = kids.all { bool(it, "constant") }
            if (allConstant == bool(entry, "constant")) entry else entry.patch("constant" to JsonPrimitive(allConstant))
        }
    }

    fun addLore(data: JsonObject, entry: JsonObject): Pair<JsonObject, Int> {
        val next = syncLoreFolders(loreEntries(data) + entry)
        return CardCodec.setAt(data, LORE_ENTRIES, JsonArray(next)) to (next.size - 1)
    }

    fun saveLore(data: JsonObject, index: Int, entry: JsonObject): JsonObject {
        val list = loreEntries(data).toMutableList()
        if (index !in list.indices) return data
        val old = list[index]
        list[index] = entry
        var out: List<JsonObject> = list
        if (isLoreFolder(entry) && bool(old, "constant") != bool(entry, "constant")) {
            val key = loreFolderKey(entry)
            val on = bool(entry, "constant")
            out = out.map { if (!isLoreFolder(it) && str(it, "folder") == key) it.patch("constant" to JsonPrimitive(on)) else it }
        }
        return CardCodec.setAt(data, LORE_ENTRIES, JsonArray(syncLoreFolders(out)))
    }

    fun removeLore(data: JsonObject, index: Int): JsonObject {
        val list = loreEntries(data)
        val gone = list.getOrNull(index) ?: return data
        val goneFolderKey = if (isLoreFolder(gone)) loreFolderKey(gone) else null
        val rest = list.filterIndexed { i, _ -> i != index }.map { item ->
            if (goneFolderKey != null && str(item, "folder") == goneFolderKey) item.patch("folder" to null) else item
        }
        return CardCodec.setAt(data, LORE_ENTRIES, JsonArray(syncLoreFolders(rest)))
    }

    fun setLoreFolderAlways(data: JsonObject, index: Int, alwaysOn: Boolean): JsonObject {
        val entry = loreEntries(data).getOrNull(index) ?: return data
        return saveLore(data, index, entry.patch("constant" to JsonPrimitive(alwaysOn)))
    }

    // ---------- Regex Scripts ----------

    val REGEX_TYPES: List<Pair<String, String>> = listOf(
        "editinput" to "입력문 수정",
        "editoutput" to "출력문 수정",
        "editprocess" to "리퀘스트 데이터 수정",
        "editdisplay" to "디스플레이 수정",
        "edittrans" to "번역문 수정",
        "disabled" to "비활성화됨",
    )

    fun regexTypeLabel(type: String): String =
        REGEX_TYPES.firstOrNull { it.first == type }?.second ?: type

    fun regexList(data: JsonObject?): List<JsonObject> = objList(data, REGEX_SCRIPTS)

    fun newRegex(): JsonObject = JsonObject(
        mapOf(
            "comment" to JsonPrimitive(""),
            "in" to JsonPrimitive(""),
            "out" to JsonPrimitive(""),
            "type" to JsonPrimitive("editdisplay"),
            "flag" to JsonPrimitive("g"),
            "ableFlag" to JsonPrimitive(false),
        ),
    )

    fun buildRegex(
        base: JsonObject,
        comment: String,
        inPattern: String,
        outReplace: String,
        type: String,
        flag: String,
        ableFlag: Boolean,
        disabled: Boolean,
    ): JsonObject = base.patch(
        "comment" to JsonPrimitive(comment),
        "in" to JsonPrimitive(inPattern),
        "out" to JsonPrimitive(outReplace),
        "type" to JsonPrimitive(type),
        "flag" to JsonPrimitive(flag),
        "ableFlag" to JsonPrimitive(ableFlag),
        "disabled" to if (disabled) JsonPrimitive(true) else null,
    )

    fun setListAt(data: JsonObject, path: List<String>, index: Int, item: JsonObject?): JsonObject {
        val list = objList(data, path).toMutableList()
        if (index !in list.indices) return data
        if (item == null) list.removeAt(index) else list[index] = item
        return CardCodec.setAt(data, path, JsonArray(list))
    }

    fun appendList(data: JsonObject, path: List<String>, item: JsonObject): Pair<JsonObject, Int> {
        val list = objList(data, path) + item
        return CardCodec.setAt(data, path, JsonArray(list)) to (list.size - 1)
    }

    // ---------- Trigger Script (Lua / V2) ----------

    enum class TriggerMode { Lua, V2 }
    data class TriggerData(val mode: TriggerMode, val code: String)

    fun readTrigger(data: JsonObject?): TriggerData {
        val list = (CardCodec.getAt(data, TRIGGER_SCRIPT) as? JsonArray)?.toList()
            ?: return TriggerData(TriggerMode.Lua, "")
        if (list.isEmpty()) return TriggerData(TriggerMode.Lua, "")
        val first = list[0] as? JsonObject
        val firstEffect = (first?.get("effect") as? JsonArray)?.getOrNull(0) as? JsonObject
        if (str(firstEffect, "type") == "v2Header" && str(firstEffect, "code").isBlank() &&
            list.drop(1).all { ((it as? JsonObject)?.get("effect") as? JsonArray).isNullOrEmpty() }
        ) {
            return TriggerData(TriggerMode.V2, "")
        }
        val allLua = list.all { t ->
            val eff = (t as? JsonObject)?.get("effect") as? JsonArray
            eff != null && eff.isNotEmpty() && eff.all {
                str(it as? JsonObject, "type").let { ty -> ty == "triggerlua" || ty == "triggercode" }
            }
        }
        if (allLua) {
            val joined = list.flatMap { t ->
                ((t as JsonObject)["effect"] as JsonArray).map { str(it as? JsonObject, "code") }
            }.joinToString("\n\n")
            return TriggerData(TriggerMode.Lua, joined)
        }
        return TriggerData(TriggerMode.V2, CardCodec.prettyEncode(JsonArray(list)))
    }

    fun parseTriggerV2(code: String): JsonArray? = runCatching {
        when (val elem = JsonCodec.json.parseToJsonElement(code)) {
            is JsonArray -> elem
            is JsonObject -> JsonArray(listOf(elem))
            else -> null
        }
    }.getOrNull()

    fun buildTriggerJson(trigger: TriggerData, lowLevel: Boolean): JsonArray {
        fun obj(vararg p: Pair<String, JsonElement>) = JsonObject(mapOf(*p))
        if (trigger.code.isBlank()) {
            return if (trigger.mode == TriggerMode.Lua) {
                JsonArray(
                    listOf(
                        obj(
                            "comment" to JsonPrimitive(""),
                            "type" to JsonPrimitive("start"),
                            "conditions" to JsonArray(emptyList()),
                            "effect" to JsonArray(listOf(obj("type" to JsonPrimitive("triggerlua"), "code" to JsonPrimitive("")))),
                        ),
                    ),
                )
            } else {
                JsonArray(
                    listOf(
                        obj(
                            "comment" to JsonPrimitive(""),
                            "type" to JsonPrimitive("manual"),
                            "conditions" to JsonArray(emptyList()),
                            "effect" to JsonArray(listOf(obj("type" to JsonPrimitive("v2Header"), "code" to JsonPrimitive(""), "indent" to JsonPrimitive(0)))),
                        ),
                        obj(
                            "comment" to JsonPrimitive("New Event"),
                            "type" to JsonPrimitive("manual"),
                            "conditions" to JsonArray(emptyList()),
                            "effect" to JsonArray(emptyList()),
                        ),
                    ),
                )
            }
        }
        if (trigger.mode == TriggerMode.Lua) {
            val m = mutableMapOf<String, JsonElement>(
                "comment" to JsonPrimitive(""),
                "type" to JsonPrimitive("start"),
                "conditions" to JsonArray(emptyList()),
                "effect" to JsonArray(listOf(obj("type" to JsonPrimitive("triggerlua"), "code" to JsonPrimitive(trigger.code)))),
            )
            if (lowLevel) m["lowLevelAccess"] = JsonPrimitive(true)
            return JsonArray(listOf(JsonObject(m)))
        }
        return parseTriggerV2(trigger.code) ?: error("V2 트리거 JSON 형식이 올바르지 않아요.")
    }

    // ---------- Bias ----------

    data class BiasRow(val text: String, val value: Double)

    fun readBias(data: JsonObject?): List<BiasRow> =
        (CardCodec.getAt(data, BIAS) as? JsonArray)?.mapNotNull { elem ->
            val pair = elem as? JsonArray ?: return@mapNotNull null
            val text = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: ""
            val v = (pair.getOrNull(1) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: 0.0
            BiasRow(text, v)
        } ?: emptyList()

    fun setBias(data: JsonObject, rows: List<BiasRow>): JsonObject {
        fun numJson(v: Double): JsonPrimitive =
            if (v == floor(v) && abs(v) < 1e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
        return CardCodec.setAt(
            data,
            BIAS,
            JsonArray(rows.map { JsonArray(listOf(JsonPrimitive(it.text), numJson(it.value))) }),
        )
    }

    // ---------- Onboarding ----------

    fun readOnboarding(data: JsonObject?): JsonObject {
        val cur = CardCodec.getAt(data, ONBOARDING) as? JsonObject
        val defaults = JsonObject(
            mapOf(
                "enabled" to JsonPrimitive(false),
                "mode" to JsonPrimitive("form"),
                "title" to JsonPrimitive(""),
                "description" to JsonPrimitive(""),
                "questions" to JsonArray(emptyList()),
                "html" to JsonPrimitive(""),
                "floatingButton" to JsonPrimitive(false),
            ),
        )
        return if (cur == null) defaults else JsonObject(defaults + cur)
    }

    fun hasOnboarding(data: JsonObject?): Boolean =
        CardCodec.getAt(data, ONBOARDING).let { it != null && it !is JsonNull }

    fun newOnboardingQuestion(number: Int, taken: Collection<String> = emptyList()): JsonObject = JsonObject(
        mapOf(
            "id" to JsonPrimitive(shortId("q", taken)),
            "title" to JsonPrimitive(""),
            "type" to JsonPrimitive("single"),
            "varName" to JsonPrimitive("q$number"),
            "options" to JsonArray(emptyList()),
            "required" to JsonPrimitive(false),
        ),
    )

    fun onboardingOptionsText(question: JsonObject): String =
        (question["options"] as? JsonArray)?.joinToString(", ") { str(it as? JsonObject, "label") } ?: ""

    fun withOnboardingOptions(question: JsonObject, csv: String): JsonObject {
        val old = (question["options"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
        val taken = old.map { str(it, "id") }.toMutableSet()
        val options = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { i, label ->
            old.getOrNull(i)?.takeIf { str(it, "label") == label }
                ?: JsonObject(mapOf("id" to JsonPrimitive(shortId("o", taken).also { taken += it }), "label" to JsonPrimitive(label), "value" to JsonPrimitive(label)))
        }
        return question.patch("options" to JsonArray(options))
    }
}
