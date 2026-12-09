package space.sgu.next.data.workshop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.character.CardCodec
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.image.ImageGenDocument
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptBlock
import space.sgu.next.data.preset.PromptBlockType

data class LoadedReferenceContent(
    val id: String,
    val name: String,
    val kind: String,
    val note: String,
    val text: String,
)

/**
 * Serializes card `data` fields for the AI prompt and applies full-overwrite (`op = "set"`) edits
 * back into `card.data` while preserving all unknown CCv3/RisuAI fields.
 */
object CardWorkshopBridge {
    private val simplePaths: Map<String, List<String>> = mapOf(
        "name" to CardFields.NAME,
        "nickname" to CardFields.NICKNAME,
        "description" to CardFields.DESCRIPTION,
        "firstMessage" to CardFields.FIRST_MESSAGE,
        "creatorNotes" to CardFields.CREATOR_NOTES,
        "creator" to CardFields.CREATOR,
        "characterVersion" to CardFields.VERSION,
        "exampleMessage" to CardFields.EXAMPLE_MESSAGE,
        "systemPrompt" to CardFields.SYSTEM_PROMPT,
        "replaceGlobalNote" to CardFields.REPLACE_GLOBAL_NOTE,
        "additionalText" to CardFields.ADDITIONAL_TEXT,
        "translatorNote" to CardFields.TRANSLATOR_NOTE,
        "backgroundHTML" to CardFields.BACKGROUND_HTML,
        "defaultVariables" to CardFields.DEFAULT_VARIABLES,
        "customToggles" to CardFields.CUSTOM_TOGGLES,
        "largePortrait" to listOf("extensions", "risuai", "largePortrait"),
        "lowLevelAccess" to CardFields.LOW_LEVEL_ACCESS,
        "hideChatIcon" to CardFields.HIDE_CHAT_ICON,
        "utilityBot" to CardFields.UTILITY_BOT,
        "escapeOutput" to CardFields.ESCAPE_OUTPUT,
    )

    fun dataOf(card: JsonObject): JsonObject = (card["data"] as? JsonObject) ?: card

    fun serializeField(card: JsonObject, fieldId: String): String =
        serializeDataField(dataOf(card), fieldId)

    fun serializeDataField(data: JsonObject, fieldId: String): String {
        val spec = WorkshopFields.byId[fieldId] ?: return ""
        return when (spec.kind) {
            "text", "longtext" -> {
                val path = simplePaths[fieldId] ?: return ""
                CardCodec.getString(data, path)
            }
            "toggle" -> {
                val path = simplePaths[fieldId] ?: return "false"
                CardCodec.getBool(data, path).toString()
            }
            "textList" -> {
                val list = CardFields.alternateGreetings(data)
                JsonCodec.encode(JsonArray(list.map(::JsonPrimitive)))
            }
            "lorebook" -> {
                val entries = CardFields.loreEntries(data).mapIndexed { idx, e ->
                    buildJsonObject {
                        put("id", "lore$idx")
                        put("comment", CardFields.loreName(e))
                        put("key", if (CardFields.isLoreFolder(e)) CardFields.loreFolderKey(e) else CardFields.loreKeysText(e))
                        val sec = CardFields.loreKeysText(e, "secondary_keys")
                        if (sec.isNotBlank()) put("secondKey", sec)
                        put("content", CardFields.str(e, "content"))
                        if (CardFields.isLoreFolder(e)) put("mode", "folder")
                        val folder = CardFields.str(e, "folder")
                        if (folder.isNotBlank()) put("folder", folder)
                        val order = CardFields.loreInsertOrder(e)
                        if (order != 100) put("insertOrder", order)
                        if (CardFields.bool(e, "constant")) put("alwaysActive", true)
                        if (CardFields.bool(e, "selective")) put("selective", true)
                        if (CardFields.bool(e, "use_regex")) put("useRegex", true)
                    }
                }
                JsonCodec.encode(JsonArray(entries))
            }
            "loreSettings" -> {
                val book = CardCodec.getAt(data, CardFields.LORE_BOOK) as? JsonObject
                JsonCodec.encode(
                    buildJsonObject {
                        (book?.get("scan_depth") as? JsonPrimitive)?.intOrNull?.let { put("scanDepth", it) }
                        (book?.get("token_budget") as? JsonPrimitive)?.intOrNull?.let { put("tokenBudget", it) }
                        (book?.get("recursive_scanning") as? JsonPrimitive)?.booleanOrNull?.let { put("recursiveScanning", it) }
                        val ext = book?.get("extensions") as? JsonObject
                        (ext?.get("risu_fullWordMatching") as? JsonPrimitive)?.booleanOrNull?.let { put("fullWordMatching", it) }
                    },
                )
            }
            "regexList" -> {
                val list = CardFields.regexList(data).mapIndexed { idx, r ->
                    buildJsonObject {
                        put("id", "rx$idx")
                        put("comment", CardFields.str(r, "comment"))
                        put("in", CardFields.str(r, "in"))
                        put("out", CardFields.str(r, "out"))
                        put("type", CardFields.str(r, "type").ifBlank { "editdisplay" })
                        put("flag", CardFields.str(r, "flag").ifBlank { "g" })
                        if (CardFields.bool(r, "ableFlag")) put("ableFlag", true)
                    }
                }
                JsonCodec.encode(JsonArray(list))
            }
            "trigger" -> {
                val t = CardFields.readTrigger(data)
                "mode: ${if (t.mode == CardFields.TriggerMode.V2) "v2" else "lua"}\n${t.code}"
            }
            "biasList" -> {
                val list = CardFields.readBias(data).mapIndexed { idx, b ->
                    buildJsonObject {
                        put("id", "bias$idx")
                        put("text", b.text)
                        put("value", b.value)
                    }
                }
                JsonCodec.encode(JsonArray(list))
            }
            "onboarding" -> JsonCodec.encode(CardFields.readOnboarding(data))
            else -> ""
        }
    }

    fun snapshotDataField(data: JsonObject, fieldId: String): JsonElement {
        val path = simplePaths[fieldId]
        if (path != null) return CardCodec.getAt(data, path) ?: JsonNull
        return when (fieldId) {
            "alternateGreetings" -> data["alternate_greetings"] ?: JsonNull
            "lorebook" -> CardCodec.getAt(data, CardFields.LORE_ENTRIES) ?: JsonNull
            "loreSettings" -> CardCodec.getAt(data, CardFields.LORE_BOOK) ?: JsonNull
            "regexScripts" -> CardCodec.getAt(data, CardFields.REGEX_SCRIPTS) ?: JsonNull
            "triggerScript" -> CardCodec.getAt(data, CardFields.TRIGGER_SCRIPT) ?: JsonNull
            "bias" -> CardCodec.getAt(data, CardFields.BIAS) ?: JsonNull
            "onboarding" -> CardCodec.getAt(data, CardFields.ONBOARDING) ?: JsonNull
            else -> JsonNull
        }
    }

    fun restoreDataSnapshot(data: JsonObject, fieldId: String, snapshot: JsonElement): JsonObject = when {
        fieldId in simplePaths -> CardCodec.setAt(data, simplePaths.getValue(fieldId), snapshot)
        fieldId == "alternateGreetings" -> CardCodec.setAt(data, CardFields.ALTERNATE_GREETINGS, snapshot)
        fieldId == "lorebook" -> CardCodec.setAt(data, CardFields.LORE_ENTRIES, snapshot)
        fieldId == "loreSettings" -> CardCodec.setAt(data, CardFields.LORE_BOOK, snapshot)
        fieldId == "regexScripts" -> CardCodec.setAt(data, CardFields.REGEX_SCRIPTS, snapshot)
        fieldId == "triggerScript" -> CardCodec.setAt(data, CardFields.TRIGGER_SCRIPT, snapshot)
        fieldId == "bias" -> CardCodec.setAt(data, CardFields.BIAS, snapshot)
        fieldId == "onboarding" -> CardCodec.setAt(data, CardFields.ONBOARDING, snapshot)
        else -> data
    }

    /**
     * Applies a card edit (`set`, `patch`, `append`, `add`, `update`, `remove`) directly to `card.data`.
     */
    fun applyDataEdit(
        data: JsonObject,
        fieldId: String,
        value: JsonElement?,
        op: String = "set",
        editObj: JsonObject? = null,
    ): JsonObject {
        val spec = WorkshopFields.byId[fieldId] ?: return data
        val normOp = op.trim().lowercase().ifEmpty { "set" }
        return when (spec.kind) {
            "text", "longtext" -> {
                val path = simplePaths[fieldId] ?: return data
                val current = CardCodec.getString(data, path)
                when (normOp) {
                    "patch" -> {
                        val patchObj = (value as? JsonObject) ?: editObj
                        val oldStr = patchObj?.string("old") ?: ""
                        val newStr = patchObj?.string("new") ?: ""
                        if (oldStr.isEmpty()) return data
                        val updated = when {
                            oldStr in current -> current.replaceFirst(oldStr, newStr)
                            oldStr.replace("\r\n", "\n") in current.replace("\r\n", "\n") ->
                                current.replace("\r\n", "\n").replaceFirst(oldStr.replace("\r\n", "\n"), newStr)
                            else -> return data
                        }
                        CardCodec.setAt(data, path, JsonPrimitive(updated))
                    }
                    "append" -> {
                        val addition = when (value) {
                            null, is JsonNull -> editObj?.string("new").orEmpty()
                            is JsonPrimitive -> value.contentOrNull ?: ""
                            else -> JsonCodec.encode(value)
                        }
                        if (addition.isEmpty()) return data
                        val combined = if (current.isBlank()) addition else "$current\n$addition"
                        CardCodec.setAt(data, path, JsonPrimitive(combined))
                    }
                    else -> {
                        val text = when (value) {
                            null, is JsonNull -> ""
                            is JsonPrimitive -> value.contentOrNull ?: ""
                            else -> JsonCodec.encode(value)
                        }
                        CardCodec.setAt(data, path, JsonPrimitive(text))
                    }
                }
            }
            "toggle" -> {
                val path = simplePaths[fieldId] ?: return data
                val flag = (value as? JsonPrimitive)?.let {
                    it.booleanOrNull ?: it.contentOrNull?.equals("true", ignoreCase = true)
                } == true
                CardCodec.setAt(data, path, JsonPrimitive(flag))
            }
            "textList" -> {
                val existing = CardFields.alternateGreetings(data).toMutableList()
                when (normOp) {
                    "add" -> {
                        val text = (value as? JsonPrimitive)?.contentOrNull ?: return data
                        existing.add(text)
                        CardFields.setAlternateGreetings(data, existing)
                    }
                    "update" -> {
                        val idx = (editObj?.get("index") as? JsonPrimitive)?.intOrNull ?: return data
                        val text = (value as? JsonPrimitive)?.contentOrNull ?: return data
                        if (idx in existing.indices) existing[idx] = text
                        CardFields.setAlternateGreetings(data, existing)
                    }
                    "remove" -> {
                        val idx = (editObj?.get("index") as? JsonPrimitive)?.intOrNull ?: return data
                        if (idx in existing.indices) existing.removeAt(idx)
                        CardFields.setAlternateGreetings(data, existing)
                    }
                    else -> {
                        val arr = (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
                        CardFields.setAlternateGreetings(data, arr)
                    }
                }
            }
            "lorebook" -> {
                fun buildEntryFrom(e: JsonObject, base: JsonObject? = null): JsonObject {
                    val isFolder = CardFields.str(e, "mode") == "folder"
                    val origin = base ?: if (isFolder) CardFields.newLoreFolder(CardFields.str(e, "comment")) else CardFields.newLoreEntry()
                    return CardFields.buildLoreEntry(
                        base = origin,
                        name = if ("comment" in e) CardFields.str(e, "comment") else CardFields.str(origin, "comment"),
                        keys = if ("key" in e) CardFields.str(e, "key") else CardFields.str(origin, "key"),
                        secondKeys = if ("secondKey" in e) CardFields.str(e, "secondKey") else CardFields.str(origin, "secondkey"),
                        folderKey = if ("folder" in e) CardFields.str(e, "folder").ifBlank { null } else CardFields.str(origin, "folder").ifBlank { null },
                        alwaysActive = if ("alwaysActive" in e) CardFields.bool(e, "alwaysActive") else CardFields.bool(origin, "alwaysActive"),
                        selective = if ("selective" in e) CardFields.bool(e, "selective") else CardFields.bool(origin, "selective"),
                        useRegex = if ("useRegex" in e) CardFields.bool(e, "useRegex") else CardFields.bool(origin, "useRegex"),
                        caseSensitive = if ("caseSensitive" in e) CardFields.bool(e, "caseSensitive") else CardFields.bool(origin, "caseSensitive"),
                        insertOrder = (e["insertOrder"] as? JsonPrimitive)?.intOrNull
                            ?: (origin["insertorder"] as? JsonPrimitive)?.intOrNull ?: 100,
                        content = if ("content" in e) CardFields.str(e, "content") else CardFields.str(origin, "content"),
                    )
                }

                val existing = CardFields.loreEntries(data).toMutableList()
                val targetId = editObj?.stringOrNull("id")?.takeIf(String::isNotBlank)
                when (normOp) {
                    "add" -> {
                        val e = value as? JsonObject ?: return data
                        existing.add(buildEntryFrom(e))
                        CardCodec.setAt(data, CardFields.LORE_ENTRIES, JsonArray(CardFields.syncLoreFolders(existing)))
                    }
                    "update" -> {
                        val e = value as? JsonObject ?: return data
                        val idx = existing.indexOfFirst { cur ->
                            val curKey = CardFields.str(cur, "key")
                            val curComment = CardFields.str(cur, "comment")
                            val curId = CardFields.str(cur, "id")
                            targetId != null && (curId == targetId || curComment == targetId || curKey == targetId)
                        }
                        if (idx >= 0) {
                            existing[idx] = buildEntryFrom(e, existing[idx])
                            CardCodec.setAt(data, CardFields.LORE_ENTRIES, JsonArray(CardFields.syncLoreFolders(existing)))
                        } else data
                    }
                    "remove" -> {
                        val idx = existing.indexOfFirst { cur ->
                            targetId != null && (CardFields.str(cur, "id") == targetId || CardFields.str(cur, "comment") == targetId)
                        }
                        if (idx >= 0) {
                            existing.removeAt(idx)
                            CardCodec.setAt(data, CardFields.LORE_ENTRIES, JsonArray(CardFields.syncLoreFolders(existing)))
                        } else data
                    }
                    else -> {
                        val list = (value as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty().map { buildEntryFrom(it) }
                        CardCodec.setAt(data, CardFields.LORE_ENTRIES, JsonArray(CardFields.syncLoreFolders(list)))
                    }
                }
            }
            "loreSettings" -> {
                val o = value as? JsonObject ?: return data
                val book = (CardCodec.getAt(data, CardFields.LORE_BOOK) as? JsonObject)?.toMutableMap() ?: mutableMapOf()
                (o["scanDepth"] as? JsonPrimitive)?.intOrNull?.let { book["scan_depth"] = JsonPrimitive(it) }
                (o["tokenBudget"] as? JsonPrimitive)?.intOrNull?.let { book["token_budget"] = JsonPrimitive(it) }
                (o["recursiveScanning"] as? JsonPrimitive)?.booleanOrNull?.let { book["recursive_scanning"] = JsonPrimitive(it) }
                (o["fullWordMatching"] as? JsonPrimitive)?.booleanOrNull?.let { fwm ->
                    val ext = (book["extensions"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
                    ext["risu_fullWordMatching"] = JsonPrimitive(fwm)
                    book["extensions"] = JsonObject(ext)
                }
                CardCodec.setAt(data, CardFields.LORE_BOOK, JsonObject(book))
            }
            "regexList" -> {
                val list = (value as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty().map { r ->
                    CardFields.buildRegex(
                        base = CardFields.newRegex(),
                        comment = CardFields.str(r, "comment"),
                        inPattern = CardFields.str(r, "in"),
                        outReplace = CardFields.str(r, "out"),
                        type = CardFields.str(r, "type").ifBlank { "editdisplay" },
                        flag = CardFields.str(r, "flag").ifBlank { "g" },
                        ableFlag = CardFields.bool(r, "ableFlag"),
                        disabled = CardFields.bool(r, "disabled"),
                    )
                }
                CardCodec.setAt(data, CardFields.REGEX_SCRIPTS, JsonArray(list))
            }
            "trigger" -> {
                val o = value as? JsonObject ?: return data
                val mode = if (CardFields.str(o, "mode").equals("v2", ignoreCase = true)) {
                    CardFields.TriggerMode.V2
                } else {
                    CardFields.TriggerMode.Lua
                }
                val code = CardFields.str(o, "code")
                val lowLevel = CardCodec.getBool(data, CardFields.LOW_LEVEL_ACCESS)
                CardCodec.setAt(data, CardFields.TRIGGER_SCRIPT, CardFields.buildTriggerJson(CardFields.TriggerData(mode, code), lowLevel))
            }
            "biasList" -> {
                val rows = (value as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty().map { b ->
                    CardFields.BiasRow(
                        text = CardFields.str(b, "text"),
                        value = (b["value"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    )
                }
                CardFields.setBias(data, rows)
            }
            "onboarding" -> {
                val o = value as? JsonObject ?: return data
                CardCodec.setAt(data, CardFields.ONBOARDING, o)
            }
            else -> data
        }
    }
}

object PromptAssembler {
    data class Input(
        val blocks: List<PromptBlock>,
        val card: JsonObject,
        val imageDoc: ImageGenDocument,
        val hideImageNegative: Boolean,
        val viewFields: Set<String>,
        val editFields: Set<String>,
        val references: List<LoadedReferenceContent>,
        val turns: List<WorkshopTurn>,
        val currentCommand: String,
        val currentImages: List<AttachedImage> = emptyList(),
        val userName: String,
        val builtin: BuiltinPromptsRepository,
    )

    fun assemble(input: Input): AssembledPrompt {
        val allChat = buildChatMessages(input.turns, input.currentCommand, input.currentImages)
        val out = mutableListOf<PromptMessage>()
        var nowIncluded = false
        var hasOutputFormat = false
        val userDisplay = input.userName.trim().ifEmpty { "the user" }

        for (block in input.blocks) {
            if (!block.enabled) continue
            when (block.type) {
                PromptBlockType.Text -> {
                    val text = block.text.replace("{{user}}", userDisplay)
                    if (text.isNotBlank()) appendMessage(out, block.effectiveRole, text)
                }
                PromptBlockType.References -> {
                    if (input.references.isEmpty()) continue
                    val chunks = input.references.map { ref ->
                        if (ref.kind == "persona") {
                            buildString {
                                append(input.builtin.format("main.refPersona", "name" to ref.name))
                                if (ref.note.isNotBlank()) {
                                    append("\n")
                                    append(input.builtin.format("main.refNote", "note" to ref.note))
                                }
                                if (ref.text.isNotBlank()) {
                                    append("\n")
                                    append(ref.text)
                                }
                            }
                        } else {
                            buildString {
                                append("### ${ref.name}")
                                if (ref.note.isNotBlank()) append(" — ${ref.note}")
                                if (ref.text.isNotBlank()) {
                                    append("\n")
                                    append(ref.text)
                                }
                            }
                        }
                    }
                    val rendered = applySlot(block.text, chunks.joinToString("\n\n"))
                    if (rendered.isNotBlank()) appendMessage(out, block.effectiveRole, rendered)
                }
                PromptBlockType.FieldData -> {
                    val fmt = block.fieldFormat.ifBlank { PromptBlock.DEFAULT_FIELD_FORMAT }
                    val showGenChars = "genCharacters" in input.viewFields
                    val rows = mutableListOf<String>()
                    for (spec in WorkshopFields.all) {
                        if (spec.id !in input.viewFields) continue
                        val value = if (spec.kind == "gen") {
                            ImageGenRepository.serializeForAi(
                                doc = input.imageDoc,
                                field = spec.id,
                                hideNegative = input.hideImageNegative,
                                includeAvailableCharacters = !(spec.id == "genTemplate" && showGenChars),
                                compactViewOnly = (spec.id == "genTemplate" && spec.id !in input.editFields),
                            )
                        } else {
                            CardWorkshopBridge.serializeField(input.card, spec.id)
                        }
                        val isEmptyVal = value.isBlank() || value.trim() == "[]" || value.trim() == "{}"
                        val label = input.builtin.fieldLabel(spec.id).ifBlank { spec.aiLabel }
                        val formatted = if (isEmptyVal && fmt == PromptBlock.DEFAULT_FIELD_FORMAT) {
                            val emptyLabel = value.ifBlank { input.builtin.get("main.emptyValue") }
                            "### $label (${spec.id}): $emptyLabel"
                        } else {
                            fmt
                                .replace("{{label}}", label)
                                .replace("{{id}}", spec.id)
                                .replace("{{value}}", value.ifBlank { input.builtin.get("main.emptyValue") })
                        }
                        rows.add(formatted)
                    }
                    val body = if (rows.isNotEmpty()) rows.joinToString("\n") else input.builtin.get("main.noFields")
                    val rendered = applySlot(block.text, body)
                    if (rendered.isNotBlank()) appendMessage(out, block.effectiveRole, rendered)
                }
                PromptBlockType.FieldSchema -> {
                    val body = buildEditableSchema(input.editFields, input.hideImageNegative, input.builtin)
                    val rendered = applySlot(block.text, body)
                    if (rendered.isNotBlank()) appendMessage(out, block.effectiveRole, rendered)
                }
                PromptBlockType.OutputFormat -> {
                    hasOutputFormat = true
                    val text = block.text.ifBlank { input.builtin.get("main.outputFormat") }
                    if (text.isNotBlank()) appendMessage(out, block.effectiveRole, text)
                }
                PromptBlockType.Chat -> {
                    val range = sliceChatRange(allChat.size, block.rangeStart, block.rangeEnd) ?: continue
                    if (allChat.lastIndex in range) nowIncluded = true
                    for (idx in range) {
                        out.add(allChat[idx])
                    }
                }
                PromptBlockType.CachePoint -> {
                    var remaining = block.cacheDepth.coerceAtLeast(1)
                    val targetRole = block.cacheRole.trim().lowercase().ifBlank { "all" }
                    var i = out.lastIndex
                    while (i >= 0 && remaining > 0) {
                        if (targetRole == "all" || out[i].role == targetRole) {
                            out[i] = out[i].copy(cacheAfter = true)
                            remaining--
                        }
                        i--
                    }
                }
            }
        }

        // Always ensure current user command is present even if Chat block was removed/disabled
        if (!nowIncluded && allChat.isNotEmpty()) {
            out.add(allChat.last())
        }

        // Trailing assistant block acts as Bot Prefill (trim trailing whitespace for API compatibility)
        val prefillText = out.lastOrNull()?.takeIf { it.role == "assistant" }?.text?.trimEnd()
        if (prefillText != null) {
            out[out.lastIndex] = out.last().copy(text = prefillText)
        }

        val estTokens = out.sumOf { (it.text.length / 3).coerceAtLeast(1) + it.images.size * 258 }
        return AssembledPrompt(
            messages = out,
            prefill = prefillText,
            hasOutputFormat = hasOutputFormat,
            estimatedTokens = estTokens,
        )
    }

    /**
     * Applies Vertex/RisuAI provider flags:
     * - [firstSystem]: keeps only leading `system` messages as `system`; later `system` blocks
     *   become `user` messages prefixed with `"system: "`.
     * - [alternateRole]: merges consecutive messages with the same role separated by `\n`.
     */
    fun applyProviderFlags(
        messages: List<PromptMessage>,
        firstSystem: Boolean,
        alternateRole: Boolean,
    ): List<PromptMessage> {
        var list = messages
        if (firstSystem) {
            var leading = true
            list = list.map { m ->
                if (m.role != "system") {
                    leading = false
                    m
                } else if (leading) {
                    m
                } else {
                    m.copy(role = "user", text = "system: ${m.text}")
                }
            }
        }
        if (alternateRole) {
            val merged = mutableListOf<PromptMessage>()
            for (m in list) {
                val last = merged.lastOrNull()
                if (last != null && last.role == m.role) {
                    merged[merged.lastIndex] = last.copy(
                        text = "${last.text}\n${m.text}",
                        cacheAfter = last.cacheAfter || m.cacheAfter,
                        images = last.images + m.images,
                    )
                } else {
                    merged.add(m)
                }
            }
            list = merged
        }
        return list
    }

    private fun buildChatMessages(
        turns: List<WorkshopTurn>,
        currentCommand: String,
        currentImages: List<AttachedImage>,
    ): List<PromptMessage> {
        val out = mutableListOf<PromptMessage>()
        for (t in turns) {
            if (t.status != "done" || t.command.isBlank()) continue
            out.add(PromptMessage(role = "user", text = t.command))
            val applied = t.edits.filterNot { it.rejected }
            val editNote = applied.takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { "${it.field}:${it.op}" }
            val reply = listOfNotNull(
                t.response.trim().takeIf { it.isNotEmpty() },
                editNote?.let { "[Edited fields: $it]" },
            ).joinToString("\n").ifEmpty { "(no reply)" }
            out.add(PromptMessage(role = "assistant", text = reply))
        }
        out.add(PromptMessage(role = "user", text = currentCommand, images = currentImages))
        return out
    }

    fun sliceChatRange(size: Int, rangeStart: Int, rangeEnd: String): IntRange? {
        if (size <= 0) return null
        if (rangeStart == -1000) return 0 until size
        var st = rangeStart
        var end = if (rangeEnd.isBlank() || rangeEnd.equals("end", ignoreCase = true)) {
            size
        } else {
            rangeEnd.toIntOrNull() ?: size
        }
        if (st < 0) st = (size + st).coerceAtLeast(0)
        if (end < 0) end = (size + end).coerceAtLeast(0)
        end = end.coerceAtMost(size)
        return if (st >= end) null else st until end
    }

    private fun appendMessage(out: MutableList<PromptMessage>, role: String, text: String) {
        val last = out.lastOrNull()
        if (last != null && !last.cacheAfter && last.role == "system" && role == "system") {
            out[out.lastIndex] = last.copy(text = "${last.text}\n\n$text")
        } else {
            out.add(PromptMessage(role = role, text = text))
        }
    }

    private fun applySlot(template: String, content: String): String {
        if (PromptBlock.SLOT in template) {
            return template.replace(PromptBlock.SLOT, content)
        }
        return if (template.isNotBlank()) "$template\n\n$content" else content
    }

    private fun buildEditableSchema(
        editFields: Set<String>,
        hideImageNegative: Boolean,
        builtin: BuiltinPromptsRepository,
    ): String {
        val active = WorkshopFields.all.filter { it.id in editFields }
        if (active.isEmpty()) return "(none — reply naturally without edit blocks)"

        val lines = mutableListOf<String>()
        for (f in active) {
            val lbl = builtin.fieldLabel(f.id).ifBlank { f.aiLabel }
            when (f.id) {
                "genCharacters" -> {
                    val negHint = if (hideImageNegative) "" else ", negative?:{\"배제 태그\":\"...\"}"
                    lines.add("- ${f.id} ($lbl): op \"add\" value:{name, gender:\"girl\"|\"boy\", outfit?, blocks?:{\"경로\":\"태그\"}} | op \"patch\" id:\"c...\" value:{name?, outfit?, blocks?:{\"경로\":\"태그\"}$negHint} (AI cannot delete)")
                }
                "genTemplate" -> {
                    lines.add("- ${f.id} ($lbl): op \"add\" value:{name, note?:short scene ref in Korean or English (<=80 chars), assetPrompt, chars:[{gender, characterId, blocks:[\"경로\"], prompt, pos?:\"col,row\"}]} | op \"patch\" id:\"p...\" value:{note?, ...} (chars merge by slotId; no delete)")
                }
                "genFree" -> {
                    lines.add("- ${f.id} ($lbl): op \"patch\" id:\"c...\" value:{freePrompt?, activeBlocks?:[\"경로\"]}")
                }
                else -> {
                    val ops = when (f.kind) {
                        "text", "longtext" -> "patch (<old>/<new>, preferred) | append | set"
                        "toggle" -> "set (boolean)"
                        "textList" -> "add (string) | update(index, string) | remove(index) | set (string[])"
                        "lorebook" -> "add ({comment, key, secondKey?, content, mode?:normal|folder, folder?, insertOrder?, alwaysActive?, selective?, useRegex?}) | update(id/comment, partial) | remove(id/comment) | set (entry[])"
                        "loreSettings" -> "set ({scanDepth?, tokenBudget?, recursiveScanning?, fullWordMatching?})"
                        "regexList" -> "set ([{comment, in, out, type, flag?, ableFlag?}])"
                        "trigger" -> "set ({mode:\"lua\"|\"v2\", code})"
                        "biasList" -> "set ([{text, value}])"
                        "onboarding" -> "set (onboarding object)"
                        else -> "set (string)"
                    }
                    lines.add("- ${f.id} ($lbl) — ${f.aiDescription} | ops: $ops")
                }
            }
        }
        if (active.any { it.kind == "gen" }) {
            lines.add("")
            lines.add(builtin.get("guide.image"))
        }
        return lines.joinToString("\n")
    }
}
