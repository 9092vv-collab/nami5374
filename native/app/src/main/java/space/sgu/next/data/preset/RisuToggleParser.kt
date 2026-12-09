package space.sgu.next.data.preset

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.core.storage.string

data class RisuToggleDef(
    val key: String,
    val label: String,
    /** Option labels indexed from 0 (e.g. ["OFF", "ON"] for boolean, or ["User", "Char", ...]). */
    val options: List<String>,
    val isSelect: Boolean,
)

data class RisuToggleMatch(
    /** Index inside `promptTemplate`, or -1 for legacy top-level field. */
    val blockIndex: Int,
    /** JSON key holding the text (`text` or `innerFormat`, or legacy field name). */
    val fieldKey: String,
    /** Human-readable block name (e.g. "Session Config"). */
    val blockName: String,
    /** Exact start..end (exclusive) character range of the `{{#if_pure ...}}...{{/if_pure}}` block. */
    val startIndex: Int,
    val endIndex: Int,
    /** Condition header inside `{{#if_pure <condition>}}`. */
    val condition: String,
    /** Full raw `{{#if_pure ...}}...{{/if_pure}}` snippet. */
    val rawText: String,
    /** All `toggle_<key>` names referenced in [condition]. */
    val referencedToggles: Set<String>,
)

/**
 * Parses RisuAI `customPromptTemplateToggle` definitions and scans `{{#if_pure ...}}...{{/if_pure}}`
 * blocks across a preset so users can inspect, filter by toggle value, edit, and delete snippets in place.
 */
object RisuToggleParser {
    private val TOGGLE_VAR_REGEX = Regex("\\{\\{\\s*getglobalvar::toggle_([^}\\s]+)\\s*\\}\\}")
    private val IF_PURE_OPEN = "{{#if_pure"
    private val IF_PURE_CLOSE = "{{/if_pure}}"

    /** Parses `customPromptTemplateToggle` text and merges any auto-discovered `toggle_<name>` keys from blocks. */
    fun parseToggles(preset: JsonObject): List<RisuToggleDef> {
        val defs = LinkedHashMap<String, RisuToggleDef>()
        val raw = preset.string("customPromptTemplateToggle")
        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("=") || line.startsWith("#")) continue
            val parts = line.split("=")
            val key = parts.getOrNull(0)?.trim().orEmpty()
            if (key.isEmpty()) continue
            val label = parts.getOrNull(1)?.trim().orEmpty().ifEmpty { key }
            val kind = parts.getOrNull(2)?.trim()?.lowercase().orEmpty()
            val def = when (kind) {
                "select" -> {
                    val opts = parts.drop(3).joinToString("=").split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    RisuToggleDef(
                        key = key,
                        label = label,
                        options = opts.ifEmpty { listOf("0", "1") },
                        isSelect = true,
                    )
                }
                "text" -> RisuToggleDef(key = key, label = label, options = listOf("비어있음", "입력됨"), isSelect = false)
                else -> RisuToggleDef(key = key, label = label, options = listOf("OFF", "ON"), isSelect = false)
            }
            defs[key] = def
        }

        // Auto-discover any toggle_<name> referenced in {{#if_pure ...}} blocks
        val allMatches = scanAllMatches(preset)
        for (m in allMatches) {
            for (tKey in m.referencedToggles) {
                if (tKey !in defs) {
                    val maxNum = inferMaxNumericOption(allMatches, tKey)
                    val opts = if (maxNum >= 2) {
                        (0..maxNum).map { it.toString() }
                    } else {
                        listOf("OFF", "ON")
                    }
                    defs[tKey] = RisuToggleDef(
                        key = tKey,
                        label = tKey,
                        options = opts,
                        isSelect = maxNum >= 2,
                    )
                }
            }
        }
        return defs.values.toList()
    }

    private fun inferMaxNumericOption(matches: List<RisuToggleMatch>, toggleKey: String): Int {
        val escaped = Regex.escape(toggleKey)
        val numRegex = Regex("toggle_$escaped\\s*\\}\\}\\s*={1,2}\\s*(\\d+)")
        var max = 1
        for (m in matches) {
            if (toggleKey !in m.referencedToggles) continue
            for (hit in numRegex.findAll(m.condition)) {
                val n = hit.groupValues[1].toIntOrNull() ?: continue
                if (n > max) max = n
            }
        }
        return max
    }

    /** Scans all `{{#if_pure ...}}...{{/if_pure}}` blocks across the preset. */
    fun scanAllMatches(preset: JsonObject): List<RisuToggleMatch> {
        val result = mutableListOf<RisuToggleMatch>()
        val items = RisuPresetCodec.items(preset)
        if (items.isNotEmpty()) {
            items.forEachIndexed { idx, item ->
                val key = RisuPresetCodec.textKey(item) ?: return@forEachIndexed
                val text = item.string(key)
                if (text.isEmpty() || !text.contains(IF_PURE_OPEN)) return@forEachIndexed
                val blockName = item.string("name").ifBlank { RisuPresetCodec.typeLabel(item) }
                extractIfPureBlocks(text, idx, key, blockName, result)
            }
        } else {
            listOf("mainPrompt" to "메인 프롬프트", "jailbreak" to "탈옥 프롬프트", "globalNote" to "글로벌 노트").forEach { (field, title) ->
                val text = preset.string(field)
                if (text.contains(IF_PURE_OPEN)) {
                    extractIfPureBlocks(text, -1, field, title, result)
                }
            }
        }
        return result
    }

    fun matchesForToggle(allMatches: List<RisuToggleMatch>, toggleKey: String): List<RisuToggleMatch> =
        allMatches.filter { toggleKey in it.referencedToggles }

    private fun extractIfPureBlocks(
        text: String,
        blockIndex: Int,
        fieldKey: String,
        blockName: String,
        out: MutableList<RisuToggleMatch>,
    ) {
        var pos = 0
        while (pos < text.length) {
            val start = text.indexOf(IF_PURE_OPEN, pos)
            if (start < 0) break

            // Find matching `}}` closing the `{{#if_pure ...}}` header (handling nested `{{ ... }}`)
            val headerEnd = findClosingDoubleBrace(text, start)
            if (headerEnd < 0) {
                pos = start + IF_PURE_OPEN.length
                continue
            }
            val condition = text.substring(start + IF_PURE_OPEN.length, headerEnd - 2).trim()

            // Find matching `{{/if_pure}}` accounting for nested `{{#if_pure`
            val blockEnd = findMatchingCloseTag(text, headerEnd)
            if (blockEnd < 0) {
                pos = headerEnd
                continue
            }

            val refs = TOGGLE_VAR_REGEX.findAll(condition).map { it.groupValues[1].trim() }.toSet()
            if (refs.isNotEmpty()) {
                out.add(
                    RisuToggleMatch(
                        blockIndex = blockIndex,
                        fieldKey = fieldKey,
                        blockName = blockName,
                        startIndex = start,
                        endIndex = blockEnd,
                        condition = condition,
                        rawText = text.substring(start, blockEnd),
                        referencedToggles = refs,
                    ),
                )
            }
            // Advance past header so nested `{{#if_pure}}` inside the body are also discovered!
            pos = headerEnd
        }
    }

    private fun findClosingDoubleBrace(text: String, openStart: Int): Int {
        var i = openStart
        var depth = 0
        while (i < text.length - 1) {
            if (text[i] == '{' && text[i + 1] == '{') {
                depth++
                i += 2
            } else if (text[i] == '}' && text[i + 1] == '}') {
                depth--
                i += 2
                if (depth == 0) return i
            } else {
                i++
            }
        }
        return -1
    }

    private fun findMatchingCloseTag(text: String, searchFrom: Int): Int {
        var i = searchFrom
        var depth = 1
        while (i < text.length) {
            val nextOpen = text.indexOf(IF_PURE_OPEN, i)
            val nextClose = text.indexOf(IF_PURE_CLOSE, i)
            if (nextClose < 0) return -1
            if (nextOpen in 0 until nextClose) {
                depth++
                i = nextOpen + IF_PURE_OPEN.length
            } else {
                depth--
                i = nextClose + IF_PURE_CLOSE.length
                if (depth == 0) return i
            }
        }
        return -1
    }

    /**
     * Evaluates a RisuAI `{{#if_pure <condition>}}` header against current preview [toggleValues].
     * Supports:
     * - `{{getglobalvar::toggle_X}}` (truthy: != 0)
     * - `{{? {{getglobalvar::toggle_X}}=N}}` / `==` / `!=` / `>=` / `<=` / `>` / `<`
     * - `{{equal::{{getglobalvar::toggle_X}}::N}}` / `{{not_equal::...}}`
     * - Logical `{{and::A::B}}`, `{{or::A::B}}`, `{{not::A}}`, `&&`, `||`
     */
    fun evaluateCondition(condition: String, toggleValues: Map<String, Int>): Boolean {
        var expr = TOGGLE_VAR_REGEX.replace(condition) { m ->
            val key = m.groupValues[1].trim()
            (toggleValues[key] ?: 0).toString()
        }.trim()

        // Iteratively reduce innermost CBS helpers: {{? ...}}, {{equal::a::b}}, {{not_equal::a::b}}, {{and::a::b}}, {{or::a::b}}, {{not::a}}
        val innerRegex = Regex("\\{\\{([^{}]+)\\}\\}")
        repeat(16) {
            val next = innerRegex.replace(expr) { m ->
                val inner = m.groupValues[1].trim()
                evalInnerCbs(inner)
            }
            if (next == expr) return@repeat
            expr = next.trim()
        }
        return isTruthy(expr)
    }

    private fun evalInnerCbs(inner: String): String {
        if (inner.startsWith("?")) {
            return if (evalMathOrCompare(inner.removePrefix("?").trim())) "1" else "0"
        }
        val parts = inner.split("::")
        val fn = parts.firstOrNull()?.trim()?.lowercase() ?: return inner
        return when (fn) {
            "equal" -> if (parts.getOrNull(1)?.trim() == parts.getOrNull(2)?.trim()) "1" else "0"
            "not_equal", "notequal" -> if (parts.getOrNull(1)?.trim() != parts.getOrNull(2)?.trim()) "1" else "0"
            "greater" -> if ((parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0) > (parts.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0)) "1" else "0"
            "less" -> if ((parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0) < (parts.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0)) "1" else "0"
            "greater_equal" -> if ((parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0) >= (parts.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0)) "1" else "0"
            "less_equal" -> if ((parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0) <= (parts.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0)) "1" else "0"
            "and" -> if (parts.drop(1).all { isTruthy(it) }) "1" else "0"
            "or" -> if (parts.drop(1).any { isTruthy(it) }) "1" else "0"
            "not" -> if (!isTruthy(parts.getOrNull(1).orEmpty())) "1" else "0"
            else -> inner
        }
    }

    private fun evalMathOrCompare(raw: String): Boolean {
        val s = raw.trim()
        if ("||" in s) return s.split("||").any { evalMathOrCompare(it) }
        if ("&&" in s) return s.split("&&").all { evalMathOrCompare(it) }
        val opRegex = Regex("^(.+?)(!=|==|>=|<=|=|>|<)(.+)$")
        val m = opRegex.matchEntire(s) ?: return isTruthy(s)
        val lhsStr = m.groupValues[1].trim()
        val op = m.groupValues[2]
        val rhsStr = m.groupValues[3].trim()
        val lhsNum = lhsStr.toDoubleOrNull()
        val rhsNum = rhsStr.toDoubleOrNull()
        return if (lhsNum != null && rhsNum != null) {
            when (op) {
                "=", "==" -> lhsNum == rhsNum
                "!=" -> lhsNum != rhsNum
                ">" -> lhsNum > rhsNum
                "<" -> lhsNum < rhsNum
                ">=" -> lhsNum >= rhsNum
                "<=" -> lhsNum <= rhsNum
                else -> false
            }
        } else {
            when (op) {
                "=", "==" -> lhsStr == rhsStr
                "!=" -> lhsStr != rhsStr
                else -> false
            }
        }
    }

    private fun isTruthy(v: String): Boolean {
        val t = v.trim().lowercase()
        if (t.isEmpty() || t == "0" || t == "false" || t == "null" || t == "undefined") return false
        val num = t.toDoubleOrNull()
        return num == null || num != 0.0
    }

    /** Replaces or deletes a single [match] snippet inside [preset], returning the updated [JsonObject]. */
    fun replaceMatch(preset: JsonObject, match: RisuToggleMatch, replacement: String): JsonObject {
        if (match.blockIndex >= 0) {
            val items = RisuPresetCodec.items(preset).toMutableList()
            val item = items.getOrNull(match.blockIndex) ?: return preset
            val text = item.string(match.fieldKey)
            if (match.startIndex < 0 || match.endIndex > text.length || match.startIndex > match.endIndex) return preset
            val nextText = text.substring(0, match.startIndex) + replacement + text.substring(match.endIndex)
            items[match.blockIndex] = JsonObject(item + (match.fieldKey to JsonPrimitive(nextText)))
            return RisuPresetCodec.withItems(preset, items)
        } else {
            val text = preset.string(match.fieldKey)
            if (match.startIndex < 0 || match.endIndex > text.length || match.startIndex > match.endIndex) return preset
            val nextText = text.substring(0, match.startIndex) + replacement + text.substring(match.endIndex)
            return JsonObject(preset + (match.fieldKey to JsonPrimitive(nextText)))
        }
    }

    /**
     * Evaluates toggle-dependent `{{#if_pure ...}}...{{/if_pure}}`, `{{#if ...}}...{{/if}}`,
     * and `{{#when::...}}...{{/when}}` blocks in [text] using [toggleValues].
     * Non-toggle runtime CBS blocks (e.g. `{{char}}`, `{{user}}`) are preserved verbatim.
     */
    fun evaluateText(text: String, toggleValues: Map<String, Int>): String {
        if (text.isEmpty()) return text
        var cur = text
        cur = evaluateBlockTag(cur, "{{#if_pure", "{{/if_pure}}", toggleValues)
        cur = evaluateBlockTag(cur, "{{#if ", "{{/if}}", toggleValues)
        cur = evaluateWhenBlocks(cur, toggleValues)
        return cur.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun evaluateBlockTag(
        text: String,
        openTag: String,
        closeTag: String,
        toggleValues: Map<String, Int>,
    ): String {
        if (!text.contains(openTag)) return text
        val sb = StringBuilder(text.length)
        var pos = 0
        while (pos < text.length) {
            val start = text.indexOf(openTag, pos)
            if (start < 0) {
                sb.append(text, pos, text.length)
                break
            }
            sb.append(text, pos, start)
            val headerEnd = findClosingDoubleBrace(text, start)
            if (headerEnd < 0) {
                sb.append(text, start, text.length)
                break
            }
            val blockEnd = findMatchingCloseTagGeneric(text, headerEnd, openTag, closeTag)
            if (blockEnd < 0) {
                sb.append(text, start, headerEnd)
                pos = headerEnd
                continue
            }
            val condition = text.substring(start + openTag.length, headerEnd - 2).trim()
            val body = text.substring(headerEnd, blockEnd - closeTag.length)
            if (TOGGLE_VAR_REGEX.containsMatchIn(condition)) {
                if (evaluateCondition(condition, toggleValues)) {
                    sb.append(evaluateBlockTag(body, openTag, closeTag, toggleValues))
                }
            } else {
                // Keep non-toggle conditional intact, but still evaluate any nested toggle blocks inside its body
                sb.append(text, start, headerEnd)
                sb.append(evaluateBlockTag(body, openTag, closeTag, toggleValues))
                sb.append(closeTag)
            }
            pos = blockEnd
        }
        return sb.toString()
    }

    private fun evaluateWhenBlocks(text: String, toggleValues: Map<String, Int>): String {
        val openTag = "{{#when::"
        val closeTag = "{{/when}}"
        if (!text.contains(openTag)) return text
        val sb = StringBuilder(text.length)
        var pos = 0
        while (pos < text.length) {
            val start = text.indexOf(openTag, pos)
            if (start < 0) {
                sb.append(text, pos, text.length)
                break
            }
            sb.append(text, pos, start)
            val headerEnd = findClosingDoubleBrace(text, start)
            if (headerEnd < 0) {
                sb.append(text, start, text.length)
                break
            }
            val blockEnd = findMatchingCloseTagGeneric(text, headerEnd, openTag, closeTag)
            if (blockEnd < 0) {
                sb.append(text, start, headerEnd)
                pos = headerEnd
                continue
            }
            val headerBody = text.substring(start + openTag.length, headerEnd - 2).trim()
            val body = text.substring(headerEnd, blockEnd - closeTag.length)
            val parts = headerBody.split("::")
            val evaluated: Boolean? = when {
                parts.size >= 2 && parts[0].equals("toggle", ignoreCase = true) -> {
                    val key = parts[1].trim()
                    val v = toggleValues[key] ?: 0
                    when {
                        parts.size >= 4 && parts[2].equals("is", ignoreCase = true) -> v.toString() == parts[3].trim()
                        parts.size >= 4 && parts[2].equals("isnot", ignoreCase = true) -> v.toString() != parts[3].trim()
                        else -> v != 0
                    }
                }
                TOGGLE_VAR_REGEX.containsMatchIn(headerBody) -> evaluateCondition(headerBody, toggleValues)
                else -> null
            }
            if (evaluated != null) {
                if (evaluated) sb.append(evaluateWhenBlocks(body, toggleValues))
            } else {
                sb.append(text, start, headerEnd)
                sb.append(evaluateWhenBlocks(body, toggleValues))
                sb.append(closeTag)
            }
            pos = blockEnd
        }
        return sb.toString()
    }

    private fun findMatchingCloseTagGeneric(
        text: String,
        searchFrom: Int,
        openTag: String,
        closeTag: String,
    ): Int {
        var i = searchFrom
        var depth = 1
        while (i < text.length) {
            val nextOpen = text.indexOf(openTag, i)
            val nextClose = text.indexOf(closeTag, i)
            if (nextClose < 0) return -1
            if (nextOpen in 0 until nextClose) {
                depth++
                i = nextOpen + openTag.length
            } else {
                depth--
                i = nextClose + closeTag.length
                if (depth == 0) return i
            }
        }
        return -1
    }

    /** Returns true if [item] is a text-bearing template block whose content is blank (raw, or after toggle evaluation). */
    fun isEmptyBlock(item: JsonObject, toggleValues: Map<String, Int>? = null): Boolean {
        val key = RisuPresetCodec.textKey(item) ?: return false
        val raw = item.string(key)
        if (raw.isBlank()) return true
        if (toggleValues != null) {
            return evaluateText(raw, toggleValues).isBlank()
        }
        return false
    }

    fun countEmptyBlocks(preset: JsonObject, toggleValues: Map<String, Int>? = null): Int =
        RisuPresetCodec.items(preset).count { isEmptyBlock(it, toggleValues) }

    /** Removes all empty text-bearing blocks from `promptTemplate`, returning `(updatedPreset, removedCount)`. */
    fun removeEmptyBlocks(preset: JsonObject, toggleValues: Map<String, Int>? = null): Pair<JsonObject, Int> {
        val items = RisuPresetCodec.items(preset)
        val kept = items.filterNot { isEmptyBlock(it, toggleValues) }
        val removed = items.size - kept.size
        if (removed == 0) return preset to 0
        return RisuPresetCodec.withItems(preset, kept) to removed
    }
}

