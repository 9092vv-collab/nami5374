package space.sgu.next.data.workshop

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class WorkshopFieldSpec(
    val id: String,
    val group: String,
    val kind: String,
    val label: String,
    val aiLabel: String,
    val aiDescription: String,
    val defaultView: Boolean,
    val defaultEdit: Boolean,
)

object WorkshopFields {
    val all: List<WorkshopFieldSpec> = listOf(
        WorkshopFieldSpec("name", "캐릭터", "text", "캐릭터 이름", "Name", "Character name (also used as {{char}} unless nickname is set).", true, true),
        WorkshopFieldSpec("description", "캐릭터", "longtext", "캐릭터 디스크립션", "Description", "Main character definition: personality, appearance, background, speech style, world and rules.", true, true),
        WorkshopFieldSpec("firstMessage", "캐릭터", "longtext", "첫 메세지", "First message", "Opening message the character sends when a chat starts.", true, true),
        WorkshopFieldSpec("alternateGreetings", "캐릭터", "textList", "추가 첫 메세지", "Alternate greetings", "Additional opening messages (string array).", true, true),
        WorkshopFieldSpec("lorebook", "캐릭터", "lorebook", "로어북", "Lorebook", "Keyword-triggered world/character info entries.", true, true),
        WorkshopFieldSpec("loreSettings", "캐릭터", "loreSettings", "로어북 설정", "Lorebook settings", "Lorebook scan depth, token budget, recursive scanning, full word matching.", false, false),
        WorkshopFieldSpec("creatorNotes", "캐릭터", "longtext", "제작자 코멘트", "Creator notes", "Notes shown to users before chatting.", true, true),

        WorkshopFieldSpec("backgroundHTML", "스크립트", "longtext", "백그라운드 임베딩", "Background HTML", "Markdown/HTML inserted into the chat background.", false, false),
        WorkshopFieldSpec("regexScripts", "스크립트", "regexList", "정규식 스크립트", "Regex scripts", "Regex replace rules applied to input/output/display text.", false, false),
        WorkshopFieldSpec("triggerScript", "스크립트", "trigger", "트리거 스크립트 (Lua/V2)", "Trigger script", "Lua or V2 trigger script running on chat events.", false, false),
        WorkshopFieldSpec("defaultVariables", "스크립트", "longtext", "기본 변수", "Default variables", "Initial chat variables (one per line: name=value).", false, false),
        WorkshopFieldSpec("customToggles", "스크립트", "longtext", "커스텀 토글", "Custom toggles", "Custom prompt-template toggle definitions.", false, false),
        WorkshopFieldSpec("onboarding", "스크립트", "onboarding", "온보딩", "Onboarding", "Pre-chat questionnaire configuration.", false, false),
        WorkshopFieldSpec("lowLevelAccess", "스크립트", "toggle", "저수준 접근", "Low level access", "Toggle allowing scripts direct access to model/storage.", false, false),

        WorkshopFieldSpec("genCharacters", "이미지", "gen", "이미지 캐릭터 설정", "Image character setup", "Image characters (id c+3, gender) and flat appearance tag blocks (path -> tags). AI may add/patch only, never delete.", false, false),
        WorkshopFieldSpec("genTemplate", "이미지", "gen", "프리셋 템플릿", "Preset templates", "Image action/pose presets with slotId-matched character slots. AI may add/patch only, never delete.", false, false),
        WorkshopFieldSpec("genFree", "이미지", "gen", "캐릭터 자유 프롬프트", "Image character free prompt", "Per-character free prompt and active blocks for testing/icon images.", false, false),
        WorkshopFieldSpec("largePortrait", "이미지", "toggle", "세로 이미지 체크", "Large portrait toggle", "Shows icon as large portrait in RisuAI.", false, false),

        WorkshopFieldSpec("nickname", "기타", "text", "닉네임", "Nickname", "Optional {{char}} override when title and character name differ.", false, false),
        WorkshopFieldSpec("creator", "기타", "text", "제작자", "Creator", "Name or handle of the card creator.", false, false),
        WorkshopFieldSpec("characterVersion", "기타", "text", "버전", "Character version", "Version string of the card.", false, false),
        WorkshopFieldSpec("exampleMessage", "기타", "longtext", "예시 대화", "Example messages", "Example dialogue formatted with <START>, {{user}}:, {{char}}:.", false, false),
        WorkshopFieldSpec("systemPrompt", "기타", "longtext", "시스템 프롬프트", "System prompt", "Card-level system prompt override.", false, false),
        WorkshopFieldSpec("replaceGlobalNote", "기타", "longtext", "글로벌 노트 덮어쓰기", "Global note override", "Post-history instructions overriding global note.", false, false),
        WorkshopFieldSpec("additionalText", "기타", "longtext", "추가 디스크립션", "Additional description", "Extra description text appended to description.", false, false),
        WorkshopFieldSpec("translatorNote", "기타", "longtext", "번역가의 노트", "Translator note", "Instructions for the translation model.", false, false),
        WorkshopFieldSpec("bias", "기타", "biasList", "Bias", "Logit bias", "List of (text, value) logit bias pairs.", false, false),
        WorkshopFieldSpec("hideChatIcon", "기타", "toggle", "아이콘 UI 숨기기", "Hide chat icon", "Hides character icon in chat UI.", false, false),
        WorkshopFieldSpec("utilityBot", "기타", "toggle", "유틸리티 봇", "Utility bot", "Marks card as utility bot.", false, false),
        WorkshopFieldSpec("escapeOutput", "기타", "toggle", "출력 이스케이프", "Escape output", "Escapes HTML in model output.", false, false),
    )

    val byId: Map<String, WorkshopFieldSpec> = all.associateBy { it.id }

    val defaultViewIds: Set<String> = all.filter { it.defaultView }.map { it.id }.toSet()
    val defaultEditIds: Set<String> = all.filter { it.defaultEdit }.map { it.id }.toSet()

    fun labelOf(id: String): String = byId[id]?.label ?: id
}

data class AttachedImage(
    val id: String,
    val mimeType: String,
    val bytes: ByteArray,
    val label: String = "캡처 이미지",
) {
    val base64: String
        get() = java.util.Base64.getEncoder().encodeToString(bytes)
}

data class WorkshopAppliedEdit(
    val field: String,
    val op: String,
    val summary: String,
    val rejected: Boolean = false,
    val beforeCardSnapshot: JsonElement? = null,
)

data class WorkshopTurn(
    val id: String,
    val command: String,
    val response: String,
    val edits: List<WorkshopAppliedEdit> = emptyList(),
    val status: String = "done",
    val error: String? = null,
    val modelName: String = "",
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cachedTokens: Int? = null,
    val thoughtTokens: Int? = null,
    val costUsd: Double? = null,
    val elapsedMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val imageCount: Int = 0,
)

data class WorkshopSession(
    val presetId: String? = null,
    val viewFields: Set<String> = WorkshopFields.defaultViewIds,
    val editFields: Set<String> = WorkshopFields.defaultEditIds,
    val enabledRefIds: Set<String> = emptySet(),
    val webSearch: Boolean = false,
    val turns: List<WorkshopTurn> = emptyList(),
    val rawRoot: JsonObject = JsonObject(emptyMap()),
)

data class WorkshopLiveState(
    val running: Boolean = false,
    val phase: String = "",
    val activeCommand: String = "",
    val activeImageCount: Int = 0,
    val streamingMessage: String = "",
    val streamingReasoning: String = "",
    val error: String? = null,
)

data class PromptMessage(
    val role: String,
    val text: String,
    val cacheAfter: Boolean = false,
    val images: List<AttachedImage> = emptyList(),
)

data class AssembledPrompt(
    val messages: List<PromptMessage>,
    val prefill: String?,
    val hasOutputFormat: Boolean,
    val estimatedTokens: Int,
) {
    fun previewText(): String = messages.joinToString("\n\n") { m ->
        val cacheTag = if (m.cacheAfter) " [CACHE]" else ""
        val imgTag = if (m.images.isNotEmpty()) " [이미지 ${m.images.size}장]" else ""
        "[${m.role}$cacheTag$imgTag]\n${m.text}"
    }
}
