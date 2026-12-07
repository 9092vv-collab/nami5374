package space.sgu.next.data.preset

enum class PromptBlockType(
    val wireValue: String,
    val label: String,
    val description: String,
    val usesSlot: Boolean = false,
) {
    Text(
        wireValue = "text",
        label = "텍스트",
        description = "자유롭게 작성하는 고정 프롬프트 블록입니다. 역할(system / user / assistant)을 지정할 수 있습니다.",
    ),
    FieldData(
        wireValue = "fieldData",
        label = "캐릭터 데이터",
        description = "열람된 캐릭터 필드의 현재 값이 {{slot}} 위치에 들어갑니다.",
        usesSlot = true,
    ),
    FieldSchema(
        wireValue = "fieldSchema",
        label = "편집 가능 필드 목록",
        description = "편집 가능한 필드 목록과 스키마 안내가 {{slot}} 위치에 들어갑니다.",
        usesSlot = true,
    ),
    References(
        wireValue = "references",
        label = "참고 자료",
        description = "활성화된 참고 자료 본문이 {{slot}} 위치에 들어갑니다.",
        usesSlot = true,
    ),
    Chat(
        wireValue = "chat",
        label = "챗",
        description = "작업실 대화 턴(유저 명령·AI 응답)을 범위(rangeStart ~ rangeEnd)에 맞춰 삽입합니다.",
    ),
    OutputFormat(
        wireValue = "outputFormat",
        label = "출력 형식",
        description = "메인 프로세서가 답변과 편집 JSON을 반환하도록 지시하는 출력 형식 규칙입니다. 비워 두면 기본 규칙이 들어갑니다.",
    ),
    CachePoint(
        wireValue = "cachePoint",
        label = "캐시 포인트",
        description = "이 위치에서 거꾸로 세어 지정한 깊이의 메시지에 프롬프트 캐시 지점을 표시합니다.",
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
    val effectiveRole: String
        get() = if (type == PromptBlockType.Text) role.ifBlank { "system" } else "system"

    fun chatRangeSummary(): String {
        if (rangeStart == -1000) return "대화 전체"
        val endLabel = if (rangeEnd == "end" || rangeEnd.isBlank()) "끝" else rangeEnd
        return "$rangeStart ~ $endLabel"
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
                "Respond with ONE JSON object and nothing else (no markdown fences, no prose outside the JSON):\n" +
                "{\"message\": \"<brief summary for the user>\", \"edits\": [ {\"field\": \"<field id>\", \"op\": \"set\", \"value\": <complete new value>} ]}\n" +
                "Rules:\n" +
                "- Use only field ids listed under \"Editable fields\". Edits for other fields are discarded.\n" +
                "- Overwrite the target field with the complete new value (\"op\": \"set\"). Preserve formatting ({{char}}/{{user}} placeholders) unless asked otherwise.\n" +
                "- When nothing should change, send \"edits\": [] and reply naturally in \"message\".\n" +
                "- Never paste the full character field text inside \"message\"."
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
