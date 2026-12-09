package space.sgu.next.data.preset

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.settings.SettingsRepository
import kotlin.random.Random

/**
 * Manages SGU workshop prompt presets (`settings.json["promptPresets"]` and `activePromptPresetId`)
 * and provides the lenient dual-mode response parser (`{"message","edits"}` + prose-plus-JSON).
 */
class PromptPresetRepository(
    private val settingsRepository: SettingsRepository,
    scope: CoroutineScope,
) {
    val state: StateFlow<PromptPresetsState> = settingsRepository.raw
        .map(::parseState)
        .stateIn(scope, SharingStarted.Eagerly, parseState(settingsRepository.raw.value))

    suspend fun setActivePreset(id: String) {
        settingsRepository.update { root ->
            root["activePromptPresetId"] = JsonPrimitive(id)
        }
    }

    suspend fun addPreset(name: String, blocks: List<PromptBlock> = defaultBlocks()): String {
        val id = newId("preset")
        val cleanName = name.trim().ifEmpty { "새 프리셋" }
        val newObj = buildJsonObject {
            put("id", id)
            put("name", cleanName)
            put("blocks", JsonArray(blocks.map(::blockToJson)))
            put("createdAt", System.currentTimeMillis())
        }
        editPresets { list -> list.add(newObj) }
        return id
    }

    suspend fun duplicatePreset(sourceId: String): String? {
        val src = state.value.presets.firstOrNull { it.id == sourceId } ?: return null
        val clonedBlocks = src.blocks.map { it.copy(id = newId("blk")) }
        return addPreset("${src.name} 사본", clonedBlocks)
    }

    suspend fun renamePreset(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        editPresets { list ->
            val idx = list.indexOfFirst { it.string("id") == id }
            if (idx >= 0) {
                list[idx] = JsonObject(list[idx] + ("name" to JsonPrimitive(clean)))
            }
        }
    }

    suspend fun deletePreset(id: String) {
        if (state.value.presets.size <= 1) return
        settingsRepository.update { root ->
            val list = ensurePresetsJson(JsonObject(root)).filter { it.string("id") != id }
            val safeList = list.ifEmpty { listOf(defaultPresetJson()) }
            root["promptPresets"] = JsonArray(safeList)
            val curActive = (root["activePromptPresetId"] as? JsonPrimitive)?.content
            if (curActive == id || safeList.none { it.string("id") == curActive }) {
                root["activePromptPresetId"] = JsonPrimitive(safeList.first().string("id"))
            }
        }
    }

    suspend fun replaceBlocks(presetId: String, blocks: List<PromptBlock>) {
        editPresets { list ->
            val idx = list.indexOfFirst { it.string("id") == presetId }
            if (idx >= 0) {
                list[idx] = JsonObject(list[idx] + ("blocks" to JsonArray(blocks.map(::blockToJson))))
            }
        }
    }

    suspend fun resetBlocksToDefault(presetId: String) {
        replaceBlocks(presetId, defaultBlocks())
    }

    fun exportPresetsJson(presets: List<PromptPreset>): String {
        val payload = buildJsonObject {
            put("format", EXPORT_FORMAT)
            put("version", 1)
            put(
                "presets",
                buildJsonArray {
                    presets.forEach { p ->
                        add(
                            buildJsonObject {
                                put("name", p.name)
                                put("blocks", JsonArray(p.blocks.map(::blockToJson)))
                            },
                        )
                    }
                },
            )
        }
        return JsonCodec.encode(payload)
    }

    suspend fun importPresetsJson(rawJson: String): List<String> {
        val obj = JsonCodec.parseObjectOrNull(rawJson) ?: error("올바른 프리셋 JSON 파일이 아니에요.")
        val found = mutableListOf<Pair<String, List<PromptBlock>>>()
        val list = obj.objList("presets")
        if (list.isNotEmpty()) {
            for (item in list) {
                val blocks = item.objList("blocks").mapNotNull(::parseBlock)
                if (blocks.isNotEmpty()) {
                    found.add(item.string("name").ifBlank { "가져온 프리셋" } to blocks)
                }
            }
        } else {
            val singleBlocks = obj.objList("blocks").mapNotNull(::parseBlock)
            if (singleBlocks.isNotEmpty()) {
                found.add(obj.string("name").ifBlank { "가져온 프리셋" } to singleBlocks)
            }
        }
        if (found.isEmpty()) error("가져올 블록 목록(blocks)을 찾지 못했어요.")

        val addedIds = mutableListOf<String>()
        for ((name, blocks) in found) {
            addedIds.add(addPreset(name, blocks.map { it.copy(id = newId("blk")) }))
        }
        return addedIds
    }

    private suspend fun editPresets(transform: (MutableList<JsonObject>) -> Unit) {
        settingsRepository.update { root ->
            val list = ensurePresetsJson(JsonObject(root)).toMutableList()
            transform(list)
            root["promptPresets"] = JsonArray(list)
            if ((root["activePromptPresetId"] as? JsonPrimitive)?.content.isNullOrBlank()) {
                root["activePromptPresetId"] = JsonPrimitive(list.first().string("id"))
            }
        }
    }

    private fun ensurePresetsJson(root: JsonObject): List<JsonObject> {
        val raw = root.objList("promptPresets")
        return raw.ifEmpty { listOf(defaultPresetJson()) }
    }

    private fun parseState(root: JsonObject): PromptPresetsState {
        val rawList = root.objList("promptPresets")
        val presets = if (rawList.isEmpty()) {
            listOf(
                PromptPreset(
                    id = "preset_default",
                    name = "기본",
                    blocks = defaultBlocks(),
                    createdAt = 0L,
                ),
            )
        } else {
            rawList.mapIndexedNotNull { index, obj ->
                val id = obj.string("id").ifBlank { "preset_$index" }
                val blocks = obj.objList("blocks").mapNotNull(::parseBlock).ifEmpty { defaultBlocks() }
                PromptPreset(
                    id = id,
                    name = obj.string("name").ifBlank { "프리셋 ${index + 1}" },
                    blocks = blocks,
                    createdAt = obj.longOrNull("createdAt") ?: 0L,
                )
            }
        }
        val activeId = root.stringOrNull("activePromptPresetId")
            ?.takeIf { id -> presets.any { it.id == id } }
            ?: presets.first().id
        return PromptPresetsState(
            presets = presets,
            activePresetId = activeId,
        )
    }

    private fun parseBlock(obj: JsonObject): PromptBlock? {
        val rawType = obj.string("type")
        if (rawType.isBlank() || rawType == "risu") return null
        // Legacy block migration (history / command -> chat)
        val normalizedType = when (rawType) {
            "history" -> PromptBlockType.Chat
            "command" -> PromptBlockType.Chat
            else -> PromptBlockType.fromWire(rawType)
        }
        val rangeStart = when (rawType) {
            "history" -> 0
            "command" -> -1
            else -> (obj["rangeStart"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: -1000
        }
        val rangeEnd = when (rawType) {
            "history" -> "-1"
            "command" -> "end"
            else -> (obj["rangeEnd"] as? JsonPrimitive)?.content ?: "end"
        }
        val rawRole = when (rawType) {
            "command" -> "user"
            else -> obj.string("role").ifBlank { defaultRoleFor(normalizedType) }
        }
        return PromptBlock(
            id = obj.string("id").ifBlank { newId("blk") },
            type = normalizedType,
            enabled = obj.boolean("enabled", default = true),
            role = PromptBlockRole.fromWire(rawRole).wireValue,
            name = obj.string("name").ifBlank { normalizedType.label },
            text = obj.string("text"),
            fieldFormat = obj.string("fieldFormat").ifBlank { PromptBlock.DEFAULT_FIELD_FORMAT },
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            cacheDepth = (obj["depth"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 1,
            cacheRole = obj.string("cacheRole").ifBlank { "all" },
        )
    }

    private fun blockToJson(block: PromptBlock): JsonObject = buildJsonObject {
        put("id", block.id)
        put("type", block.type.wireValue)
        put("enabled", block.enabled)
        put("role", block.effectiveRole)
        put("name", block.name)
        put("text", block.text)
        if (block.type == PromptBlockType.FieldData) {
            put("fieldFormat", block.fieldFormat)
        }
        if (block.type == PromptBlockType.Chat) {
            put("rangeStart", block.rangeStart)
            val endInt = block.rangeEnd.toIntOrNull()
            if (endInt != null) put("rangeEnd", endInt) else put("rangeEnd", "end")
        }
        if (block.type == PromptBlockType.CachePoint) {
            put("depth", block.cacheDepth)
            put("cacheRole", block.cacheRole)
        }
    }

    private fun defaultPresetJson(): JsonObject = buildJsonObject {
        put("id", "preset_default")
        put("name", "기본")
        put("blocks", JsonArray(defaultBlocks().map(::blockToJson)))
        put("createdAt", System.currentTimeMillis())
    }

    companion object {
        const val EXPORT_FORMAT = "sgu-prompt-presets"

        private fun newId(prefix: String): String =
            "${prefix}_${System.currentTimeMillis().toString(36)}${Random.nextInt(1000, 9999).toString(36)}"

        fun defaultRoleFor(type: PromptBlockType): String = when (type) {
            PromptBlockType.FieldData, PromptBlockType.FieldSchema -> PromptBlockRole.User.wireValue
            else -> PromptBlockRole.System.wireValue
        }

        fun newBlockOf(
            type: PromptBlockType,
            roleOverride: PromptBlockRole? = null,
            nameOverride: String? = null,
        ): PromptBlock = PromptBlock(
            id = newId("blk"),
            type = type,
            enabled = true,
            role = roleOverride?.wireValue ?: defaultRoleFor(type),
            name = nameOverride ?: type.label,
            text = if (type.usesSlot) PromptBlock.SLOT else "",
        )

        /** Exact default 10-block SGU layout (0.9.50+). */
        fun defaultBlocks(): List<PromptBlock> = listOf(
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.Text,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "메인 지시",
                text = PromptBlock.DEFAULT_MAIN_INSTRUCTION,
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.References,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "참고 자료",
                text = "## Reference materials\nUse the following materials as reference when writing.\n\n{{slot}}",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.OutputFormat,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "출력 형식",
                text = "",
            ),
            PromptBlock(
                id = "blk_cache_static",
                type = PromptBlockType.CachePoint,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "고정 캐시",
                text = "",
                cacheDepth = 1,
                cacheRole = "all",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.Chat,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "과거 챗",
                text = "",
                rangeStart = 0,
                rangeEnd = "-10",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.CachePoint,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "캐시 포인트",
                text = "",
                cacheDepth = 1,
                cacheRole = "all",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.Chat,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "최근 챗",
                text = "",
                rangeStart = -10,
                rangeEnd = "-1",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.FieldData,
                enabled = true,
                role = PromptBlockRole.User.wireValue,
                name = "캐릭터 데이터",
                text = "## Current character data\nThe following fields are the character's current content. Fields not listed are hidden from you.\n\n{{slot}}",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.FieldSchema,
                enabled = true,
                role = PromptBlockRole.User.wireValue,
                name = "편집 가능 필드",
                text = "## Editable fields\nYou may edit only these fields in this turn:\n\n{{slot}}",
            ),
            PromptBlock(
                id = newId("blk"),
                type = PromptBlockType.Chat,
                enabled = true,
                role = PromptBlockRole.System.wireValue,
                name = "Last Chat",
                text = "",
                rangeStart = -1,
                rangeEnd = "end",
            ),
        )

        /**
         * Extracts the live display message while an LLM response is still streaming.
         * Supports both `{"message": "..."}` JSON streaming, prefill continuation, and prose-before-JSON streaming.
         */
        fun extractStreamingMessage(partial: String, prefill: String? = null): String {
            val effective = if (!prefill.isNullOrBlank() && prefill.trimStart().startsWith("{") && !partial.trimStart().startsWith("{")) {
                prefill.trimEnd() + partial
            } else {
                partial
            }
            val trimmed = effective.trimStart()
            if (trimmed.isEmpty()) return ""
            val msgMatch = Regex("\"message\"\\s*:\\s*\"").find(trimmed)
            if (msgMatch != null) {
                val sb = StringBuilder()
                var i = msgMatch.range.last + 1
                while (i < trimmed.length) {
                    val c = trimmed[i]
                    if (c == '"') break
                    if (c == '\\') {
                        val next = trimmed.getOrNull(i + 1) ?: break
                        if (next == 'u') {
                            val hex = trimmed.substring(i + 2, minOf(trimmed.length, i + 6))
                            if (hex.length < 4) break
                            sb.append(hex.toIntOrNull(16)?.toChar() ?: '?')
                            i += 6
                            continue
                        }
                        sb.append(when (next) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; else -> next })
                        i += 2
                        continue
                    }
                    sb.append(c)
                    i++
                }
                return sb.toString()
            }
            if (trimmed.startsWith("{") || trimmed.startsWith("```json", ignoreCase = true) || trimmed.startsWith("<nami_edit", ignoreCase = true)) return ""
            // Prose + trailing edit block: hide trailing code fence, <sgu_json>, or <nami_edit> once it starts
            val cutIdx = listOf(
                trimmed.indexOf("<nami_edit", ignoreCase = true),
                trimmed.indexOf("```json", ignoreCase = true),
                trimmed.indexOf("<sgu_json>", ignoreCase = true),
            ).filter { it >= 0 }.minOrNull()
            return (if (cutIdx != null) trimmed.substring(0, cutIdx) else trimmed).trim()
        }

        /**
         * Parses a completed main-processor output.
         * Handles:
         * 1) Pure SGU JSON: `{"message": "...", "edits": [...]}` or `{"open": {...}}`
         * 2) Bot prefill continuation (`prefill + rawText` forming valid JSON)
         * 3) Prose reply followed by a fenced/tagged/trailing `{"edits": [...]}` JSON object
         * 4) Plain conversational reply with no JSON (`edits = []`)
         */
        fun parseMainOutput(rawText: String, prefill: String? = null): ParsedMainResponse {
            val direct = parseMainOutputSingle(rawText)
            if (direct.structured || prefill.isNullOrBlank()) return direct
            val combined = parseMainOutputSingle(prefill.trimEnd() + rawText)
            return if (combined.structured) combined else direct
        }

        private fun parseMainOutputSingle(rawText: String): ParsedMainResponse {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) {
                return ParsedMainResponse("", JsonArray(emptyList()), null, structured = false)
            }

            // 0. Extract unescaped <nami_edit field="..." op="...">...</nami_edit> blocks (can coexist with JSON)
            val namiEditRegex = Regex(
                "<nami_edit\\s+([^>]+)>([\\s\\S]*?)</nami_edit>",
                RegexOption.IGNORE_CASE,
            )
            val attrRegex = Regex("(\\w+)\\s*=\\s*\"([^\"]*)\"")
            val oldTagRegex = Regex("<old>([\\s\\S]*?)</old>", RegexOption.IGNORE_CASE)
            val newTagRegex = Regex("<new>([\\s\\S]*?)</new>", RegexOption.IGNORE_CASE)

            val blockEdits = mutableListOf<JsonObject>()
            val withoutNamiBlocks = namiEditRegex.replace(trimmed) { m ->
                val attrs = attrRegex.findAll(m.groupValues[1]).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                val field = attrs["field"].orEmpty().trim()
                val op = attrs["op"].orEmpty().trim().ifEmpty { "set" }.lowercase()
                val idAttr = attrs["id"]?.takeIf(String::isNotBlank)
                val body = m.groupValues[2].trim('\r', '\n')
                if (field.isNotEmpty()) {
                    val hasOldNew = oldTagRegex.containsMatchIn(body) || newTagRegex.containsMatchIn(body)
                    val parsedJson: kotlinx.serialization.json.JsonElement? = if (!hasOldNew && (body.startsWith("{") || body.startsWith("["))) {
                        JsonCodec.parseObjectOrNull(body) ?: JsonCodec.parseArrayOrNull(body)
                    } else null
                    val obj = if (op == "patch" && hasOldNew) {
                        val oldText = oldTagRegex.find(body)?.groupValues?.get(1)?.trim('\r', '\n') ?: ""
                        val newText = newTagRegex.find(body)?.groupValues?.get(1)?.trim('\r', '\n') ?: ""
                        buildJsonObject {
                            put("field", field)
                            put("op", "patch")
                            idAttr?.let { put("id", it) }
                            put("old", oldText)
                            put("new", newText)
                        }
                    } else if (parsedJson != null) {
                        buildJsonObject {
                            put("field", field)
                            put("op", op)
                            idAttr?.let { put("id", it) }
                            put("value", parsedJson)
                        }
                    } else {
                        buildJsonObject {
                            put("field", field)
                            put("op", op)
                            idAttr?.let { put("id", it) }
                            put("value", body)
                        }
                    }
                    blockEdits.add(obj)
                }
                ""
            }.trim()

            fun mergeEdits(jsonEdits: JsonArray?): JsonArray {
                if (blockEdits.isEmpty()) return jsonEdits ?: JsonArray(emptyList())
                val merged = ArrayList<kotlinx.serialization.json.JsonElement>(blockEdits.size + (jsonEdits?.size ?: 0))
                merged.addAll(blockEdits)
                if (jsonEdits != null) merged.addAll(jsonEdits)
                return JsonArray(merged)
            }

            // 1. Check explicit <sgu_json>...</sgu_json> tag first
            val tagRegex = Regex("<sgu_json>([\\s\\S]*?)</sgu_json>", RegexOption.IGNORE_CASE)
            val tagMatch = tagRegex.find(withoutNamiBlocks)
            if (tagMatch != null) {
                val jsonObj = extractJsonObject(tagMatch.groupValues[1])
                if (jsonObj != null) {
                    val prose = withoutNamiBlocks.removeRange(tagMatch.range).trim()
                    val msg = jsonObj.stringOrNull("message")?.takeIf(String::isNotBlank) ?: prose
                    return ParsedMainResponse(
                        message = msg,
                        editsJson = mergeEdits(jsonObj["edits"] as? JsonArray),
                        openRequest = jsonObj["open"] as? JsonObject,
                        structured = true,
                    )
                }
            }

            // 2. Check trailing ```json ... ``` fence
            val fenceRegex = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
            val lastFence = fenceRegex.findAll(withoutNamiBlocks).lastOrNull()
            if (lastFence != null) {
                val jsonObj = extractJsonObject(lastFence.groupValues[1])
                if (jsonObj != null && ("edits" in jsonObj || "message" in jsonObj || "open" in jsonObj)) {
                    val prose = withoutNamiBlocks.removeRange(lastFence.range).trim()
                    val msg = jsonObj.stringOrNull("message")?.takeIf(String::isNotBlank) ?: prose
                    return ParsedMainResponse(
                        message = msg,
                        editsJson = mergeEdits(jsonObj["edits"] as? JsonArray),
                        openRequest = jsonObj["open"] as? JsonObject,
                        structured = true,
                    )
                }
            }

            // 3. Direct JSON object or trailing balanced `{ ... }`
            val foundSpan = findLastBalancedJsonObject(withoutNamiBlocks)
            if (foundSpan != null) {
                val (range, jsonObj) = foundSpan
                if ("edits" in jsonObj || "message" in jsonObj || "open" in jsonObj) {
                    val proseBefore = withoutNamiBlocks.substring(0, range.first).trim()
                    val msg = jsonObj.stringOrNull("message")?.takeIf(String::isNotBlank) ?: proseBefore
                    return ParsedMainResponse(
                        message = msg,
                        editsJson = mergeEdits(jsonObj["edits"] as? JsonArray),
                        openRequest = jsonObj["open"] as? JsonObject,
                        structured = true,
                    )
                }
            }

            if (blockEdits.isNotEmpty()) {
                return ParsedMainResponse(
                    message = withoutNamiBlocks,
                    editsJson = JsonArray(blockEdits),
                    openRequest = null,
                    structured = true,
                )
            }

            return ParsedMainResponse(
                message = trimmed,
                editsJson = JsonArray(emptyList()),
                openRequest = null,
                structured = false,
            )
        }

        fun extractJsonObject(text: String): JsonObject? {
            val clean = text.replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "").trim()
            JsonCodec.parseObjectOrNull(clean)?.let { return it }
            return findLastBalancedJsonObject(clean)?.second
        }

        private fun findLastBalancedJsonObject(text: String): Pair<IntRange, JsonObject>? {
            var searchFrom = 0
            var lastValid: Pair<IntRange, JsonObject>? = null
            while (searchFrom < text.length) {
                val start = text.indexOf('{', searchFrom)
                if (start < 0) break
                var depth = 0
                var inStr = false
                var esc = false
                var matchedEnd = -1
                for (i in start until text.length) {
                    val c = text[i]
                    if (inStr) {
                        if (esc) esc = false
                        else if (c == '\\') esc = true
                        else if (c == '"') inStr = false
                    } else {
                        when (c) {
                            '"' -> inStr = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    matchedEnd = i
                                    break
                                }
                            }
                        }
                    }
                }
                if (matchedEnd >= start) {
                    val candidate = text.substring(start, matchedEnd + 1)
                    JsonCodec.parseObjectOrNull(candidate)?.let { parsed ->
                        lastValid = (start..matchedEnd) to parsed
                    }
                    searchFrom = matchedEnd + 1
                } else {
                    break
                }
            }
            return lastValid
        }
    }
}
