package space.sgu.next.data.preset

enum class PromptBlockRole(
    val wireValue: String,
    val label: String,
    val description: String,
) {
    System(
        wireValue = "system",
        label = "시스템",
        description = "시스템 지시(System)로 전달됩니다. First System Prompt가 켜져 있으면 챗 이후의 시스템 블록은 'system: ' 접두어가 붙어 전달됩니다.",
    ),
    User(
        wireValue = "user",
        label = "유저",
        description = "유저 메시지(User) 역할로 전달됩니다.",
    ),
    Bot(
        wireValue = "assistant",
        label = "봇",
        description = "봇 응답(프리필) 역할로 전달됩니다. 켜져 있는 맨 마지막 블록이 봇 역할이면 모델이 그 문장에 바로 이어서 답변을 작성합니다.",
    );

    companion object {
        fun fromWire(value: String): PromptBlockRole = when (value.trim().lowercase()) {
            "user" -> User
            "assistant", "bot", "model" -> Bot
            else -> System
        }
    }
}

enum class PromptBlockType(
    val wireValue: String,
    val label: String,
    val description: String,
    val usesSlot: Boolean = false,
    val supportsRole: Boolean = true,
) {
    Text(
        wireValue = "text",
        label = "텍스트",
        description = "자유롭게 작성하는 고정 프롬프트 블록입니다. 역할(시스템 · 유저 · 봇 프리필)을 지정할 수 있습니다.",
        supportsRole = true,
    ),
    FieldData(
        wireValue = "fieldData",
        label = "캐릭터 데이터",
        description = "열람된 캐릭터 필드의 현재 값이 {{slot}} 위치에 들어갑니다. 역할(시스템 · 유저 · 봇)을 선택할 수 있습니다.",
        usesSlot = true,
        supportsRole = true,
    ),
    FieldSchema(
        wireValue = "fieldSchema",
        label = "편집 가능 필드 목록",
        description = "편집 가능한 필드 목록과 스키마 안내가 {{slot}} 위치에 들어갑니다. 역할(시스템 · 유저 · 봇)을 선택할 수 있습니다.",
        usesSlot = true,
        supportsRole = true,
    ),
    References(
        wireValue = "references",
        label = "참고 자료",
        description = "활성화된 참고 자료 본문이 {{slot}} 위치에 들어갑니다. 역할(시스템 · 유저 · 봇)을 선택할 수 있습니다.",
        usesSlot = true,
        supportsRole = true,
    ),
    Chat(
        wireValue = "chat",
        label = "챗",
        description = "작업실 대화 턴(유저 명령 · 봇 응답)을 범위(rangeStart ~ rangeEnd)에 맞춰 실제 대화 역할로 삽입합니다.",
        supportsRole = false,
    ),
    OutputFormat(
        wireValue = "outputFormat",
        label = "출력 형식",
        description = "메인 프로세서가 답변과 편집 JSON을 반환하도록 지시하는 출력 형식 규칙입니다. 비워 두면 내장 프롬프트 규칙이 들어갑니다.",
        supportsRole = true,
    ),
    CachePoint(
        wireValue = "cachePoint",
        label = "캐시 포인트",
        description = "이 위치에서 거꾸로 세어 지정한 깊이의 메시지(전체 · 시스템 · 유저 · 봇)에 프롬프트 캐시 지점을 표시합니다.",
        supportsRole = false,
    );

    companion object {
        fun fromWire(value: String): PromptBlockType =
            entries.firstOrNull { it.wireValue == value } ?: Text
    }
}

data class PromptBlock(
    val id: String,
    val type: PromptBlockType,
    val enabled: Boolean,
    val role: String,
    val name: String,
    val text: String,
    val fieldFormat: String = DEFAULT_FIELD_FORMAT,
    val rangeStart: Int = -1000,
    val rangeEnd: String = "end",
    val cacheDepth: Int = 1,
    val cacheRole: String = "all",
) {
    val roleEnum: PromptBlockRole
        get() = PromptBlockRole.fromWire(role)

    val effectiveRole: String
        get() = if (type.supportsRole) roleEnum.wireValue else "system"

    fun chatRangeSummary(): String {
        if (rangeStart == -1000) return "대화 전체"
        val endLabel = if (rangeEnd == "end" || rangeEnd.isBlank()) "끝" else rangeEnd
        return "$rangeStart ~ $endLabel"
    }

    fun cacheRoleLabel(): String = when (cacheRole.trim().lowercase()) {
        "system" -> "시스템"
        "user" -> "유저"
        "assistant", "bot", "model" -> "봇"
        else -> "전체"
    }

    companion object {
        const val SLOT = "{{slot}}"
        const val DEFAULT_FIELD_FORMAT = "### {{label}} ({{id}})\n{{value}}"
        const val USER_LINE = "The user you are working with is {{user}}."

        const val DEFAULT_MAIN_INSTRUCTION =
            "You are SGU, an expert author of RisuAI character cards (CCv3). You write and revise character data on behalf of the user.\n" +
                "Write in the same language as the user's command unless the field content clearly requires another language.\n" +
                "Follow the user's instructions precisely. Only change the fields you are allowed to edit. Keep existing content unless asked to change it.\n" +
                "Avoid using \"**\" (markdown bold/asterisk emphasis) in the content you write; use it sparingly and only where it is clearly needed.\n" +
                USER_LINE

        const val DEFAULT_OUTPUT_FORMAT =
            "## Output format\n" +
                "Write your brief reply for the user naturally, then append edits using EITHER raw unescaped <nami_edit> blocks (recommended for long text & partial edits — no JSON escaping of newlines or quotes needed!) OR a JSON object.\n\n" +
                "### Option A (Recommended for text/longtext & partial edits — NO JSON escaping needed):\n" +
                "Partial replace (only the changed part!):\n" +
                "<nami_edit field=\"description\" op=\"patch\">\n" +
                "<old>\n" +
                "exact existing text to replace\n" +
                "</old>\n" +
                "<new>\n" +
                "replacement text (raw multiline, quotes \"\" allowed as-is)\n" +
                "</new>\n" +
                "</nami_edit>\n\n" +
                "Append or full overwrite:\n" +
                "<nami_edit field=\"description\" op=\"append\">\n" +
                "text to append\n" +
                "</nami_edit>\n" +
                "<nami_edit field=\"firstMessage\" op=\"set\">\n" +
                "full new text (raw multiline)\n" +
                "</nami_edit>\n\n" +
                "### Option B (JSON — good for structured fields like lorebook, genCharacters, genTemplate):\n" +
                "```json\n" +
                "{\"message\": \"<brief summary>\", \"edits\": [ {\"field\": \"<field id>\", \"op\": \"patch|set|append|add|update|remove\", ...} ]}\n" +
                "```\n" +
                "Rules:\n" +
                "- Use only field ids listed under \"Editable fields\". Edits for other fields are discarded.\n" +
                "- Prefer op=\"patch\" (with old/new) or lorebook/list add/update/remove instead of rewriting entire fields.\n" +
                "- Preserve {{char}}/{{user}} placeholders unless asked otherwise.\n" +
                "- When nothing should change, just reply naturally without any edit block.\n" +
                "- Never paste the full character field text inside your reply message."
    }
}

data class PromptPreset(
    val id: String,
    val name: String,
    val blocks: List<PromptBlock>,
    val createdAt: Long,
)

data class PromptPresetsState(
    val presets: List<PromptPreset> = emptyList(),
    val activePresetId: String = "preset_default",
) {
    val activePreset: PromptPreset?
        get() = presets.firstOrNull { it.id == activePresetId } ?: presets.firstOrNull()
}

data class ParsedMainResponse(
    val message: String,
    val editsJson: kotlinx.serialization.json.JsonArray,
    val openRequest: kotlinx.serialization.json.JsonObject?,
    val structured: Boolean,
)
