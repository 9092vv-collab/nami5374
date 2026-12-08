package space.sgu.next.data.preset

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.core.storage.obj
import space.sgu.next.data.settings.SettingsRepository

data class BuiltinPromptItem(
    val key: String,
    val group: String,
    val title: String,
    val where: String,
    val defaultText: String,
    val warn: String? = null,
)

data class BuiltinPromptsState(
    val overrides: Map<String, String> = emptyMap(),
) {
    fun get(key: String): String {
        val custom = overrides[key]?.takeIf { it.isNotBlank() }
        return custom ?: BuiltinPromptsCatalog.defaultText(key)
    }

    fun isOverridden(key: String): Boolean {
        val custom = overrides[key] ?: return false
        return custom.isNotBlank() && custom != BuiltinPromptsCatalog.defaultText(key)
    }

    val overriddenCount: Int
        get() = BuiltinPromptsCatalog.items.count { isOverridden(it.key) }
}

/**
 * Manages app-embedded built-in prompt templates (`settings.json["builtinPrompts"]`),
 * 100% compatible with legacy SGU / Nami next settings while omitting removed sub-processor items.
 */
class BuiltinPromptsRepository(
    private val settingsRepository: SettingsRepository,
    scope: CoroutineScope,
) {
    val state: StateFlow<BuiltinPromptsState> = settingsRepository.raw
        .map(::parseState)
        .stateIn(scope, SharingStarted.Eagerly, parseState(settingsRepository.raw.value))

    fun get(key: String): String = state.value.get(key)

    fun isOverridden(key: String): Boolean = state.value.isOverridden(key)

    /** Replaces `[[placeholder]]` tokens inside the prompt template for [key]. */
    fun format(key: String, vararg pairs: Pair<String, String>): String {
        var out = get(key)
        for ((k, v) in pairs) {
            out = out.replace("[[$k]]", v)
        }
        return out
    }

    fun fieldLabel(fieldId: String): String = get("label.$fieldId")

    suspend fun set(key: String, value: String) {
        val defaultVal = BuiltinPromptsCatalog.defaultText(key)
        settingsRepository.update { root ->
            val current = (root["builtinPrompts"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            if (value.isBlank() || value == defaultVal) {
                current.remove(key)
            } else {
                current[key] = JsonPrimitive(value)
            }
            if (current.isEmpty()) {
                root.remove("builtinPrompts")
            } else {
                root["builtinPrompts"] = JsonObject(current)
            }
        }
    }

    suspend fun reset(key: String) = set(key, "")

    suspend fun resetAll() {
        settingsRepository.update { root ->
            val current = (root["builtinPrompts"] as? JsonObject)?.toMutableMap() ?: return@update
            BuiltinPromptsCatalog.items.forEach { current.remove(it.key) }
            if (current.isEmpty()) {
                root.remove("builtinPrompts")
            } else {
                root["builtinPrompts"] = JsonObject(current)
            }
        }
    }

    private fun parseState(root: JsonObject): BuiltinPromptsState {
        val obj = root.obj("builtinPrompts") ?: return BuiltinPromptsState()
        val map = LinkedHashMap<String, String>()
        for ((k, v) in obj) {
            val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
            if (s.isNotBlank()) map[k] = s
        }
        return BuiltinPromptsState(overrides = map)
    }
}

object BuiltinPromptsCatalog {
    private const val POS_RULE =
        "pos: {mode:\"auto\"} or {mode:\"custom\",col:0-4,row:0-4}. If any character of a preset is custom, all are (cells are unique)"

    private val fieldEnglishLabels: List<Triple<String, String, String>> = listOf(
        Triple("characterVersion", "캐릭터 버전", "Character version"),
        Triple("creator", "제작자", "Creator"),
        Triple("creatorNotes", "제작자 코멘트", "Creator notes"),
        Triple("name", "캐릭터 이름", "Name"),
        Triple("nickname", "닉네임", "Nickname"),
        Triple("description", "캐릭터 디스크립션", "Description"),
        Triple("firstMessage", "첫 메세지", "First message"),
        Triple("alternateGreetings", "추가 첫 메세지", "Alternate greetings"),
        Triple("lorebook", "로어북", "Lorebook"),
        Triple("loreSettings", "로어북 설정", "Lorebook settings"),
        Triple("genTemplate", "프리셋 템플릿", "Preset templates (pose / action presets)"),
        Triple("genCharacters", "이미지 캐릭터 설정", "Image character setup"),
        Triple("genFree", "캐릭터 자유 프롬프트", "Image character free prompt"),
        Triple("genFreeRun", "자유 프롬프트 실행", "Run image character free prompt"),
        Triple("genCompress", "이미지 압축", "Image template compression"),
        Triple("largePortrait", "세로 이미지 체크", "Large portrait toggle"),
        Triple("backgroundHTML", "백그라운드 임베딩", "Background HTML"),
        Triple("regexScripts", "정규식 스크립트", "Regex scripts"),
        Triple("triggerScript", "트리거 스크립트 (Lua/V2)", "Trigger script"),
        Triple("defaultVariables", "기본 변수", "Default variables"),
        Triple("customToggles", "커스텀 토글", "Custom toggles"),
        Triple("onboarding", "온보딩", "Onboarding"),
        Triple("lowLevelAccess", "저수준 접근", "Low level access"),
        Triple("bias", "Bias", "Logit bias"),
        Triple("exampleMessage", "예시 대화", "Example messages"),
        Triple("systemPrompt", "시스템 프롬프트", "System prompt"),
        Triple("replaceGlobalNote", "글로벌 노트 덮어쓰기", "Global note override"),
        Triple("additionalText", "추가 디스크립션", "Additional description"),
        Triple("translatorNote", "번역가의 노트", "Translator note"),
        Triple("hideChatIcon", "아이콘 UI 숨기기", "Hide chat icon"),
        Triple("utilityBot", "유틸리티 봇", "Utility bot"),
        Triple("escapeOutput", "출력 이스케이프", "Escape output"),
    )

    private val kindNames = mapOf(
        "text" to "글 항목",
        "toggle" to "스위치 항목",
        "textList" to "추가 첫 메세지",
        "lorebook" to "로어북",
        "regexList" to "정규식 스크립트",
        "trigger" to "트리거 스크립트",
        "biasList" to "Bias",
        "loreSettings" to "로어북 설정",
        "onboarding" to "온보딩",
        "genFree" to "캐릭터 자유 프롬프트",
        "genFreeRun" to "자유 프롬프트 실행",
        "genCompress" to "이미지 압축",
        "genTemplate" to "프리셋 템플릿",
        "genCharacters" to "이미지 캐릭터 설정",
    )

    private fun defaultOpsFor(kind: String): List<Pair<String, String>> = when (kind) {
        "text" -> listOf(
            "patch" to "{old: string, new: string} (preferred: replace only the matching part; also supports <nami_edit field=\"...\" op=\"patch\"><old>...</old><new>...</new></nami_edit> without JSON escaping)",
            "append" to "string (append to end of existing text)",
            "set" to "string (full new text; supports <nami_edit field=\"...\" op=\"set\">...</nami_edit>)",
        )
        "toggle" -> listOf("set" to "boolean")
        "textList" -> listOf(
            "set" to "string[] (entire list)",
            "add" to "string",
            "update" to "string, with index",
            "remove" to "none, with index",
        )
        "lorebook" -> listOf(
            "set" to "entry[] (entire list)",
            "add" to "{comment, key, secondKey?, content, mode?: normal|folder, folder?: <id of a folder entry, or empty string for none>, insertOrder?, alwaysActive?, selective?, useRegex?}. A folder entry only has comment (its name) and alwaysActive",
            "update" to "partial entry object, with id",
            "remove" to "none, with id",
        )
        "regexList" -> listOf(
            "set" to "object[] (entire list)",
            "add" to "{comment, in, out, type: editinput|editoutput|editprocess|editdisplay|edittrans|disabled, flag?}",
            "update" to "partial object, with id",
            "remove" to "none, with id",
        )
        "trigger" -> listOf("set" to "{mode: lua|v2, code: string}")
        "biasList" -> listOf(
            "set" to "object[] (entire list)",
            "add" to "{text, value:number}",
            "update" to "partial object, with id",
            "remove" to "none, with id",
        )
        "loreSettings" -> listOf(
            "set" to "{tokenBudget?: number|null, scanDepth?: number|null, recursiveScanning?: boolean|null, fullWordMatching?: boolean|null}; null means use the global setting",
        )
        "onboarding" -> listOf(
            "set" to "onboarding object {enabled?, mode?, title?, description?, questions?, html?, floatingButton?}",
        )
        "genFree" -> listOf(
            "patch" to "with id (character id); {freePrompt?: string, activeBlocks?: string[] (block/folder names to turn on)}",
        )
        "genTemplate" -> listOf(
            "add" to "{name, assetPrompt, chars:[{gender:\"girl\"|\"boy\", characterId, blocks:[\"경로\"|\"상반신\"|\"하반신\"], prompt, pos?:\"col,row\"|\"auto\"}]}",
            "patch" to "with id (preset id); partial preset; chars[] merges by slotId (existing slots cannot be deleted by AI)",
        )
        "genCharacters" -> listOf(
            "add" to "{name, gender:\"girl\"|\"boy\", outfit?, blocks?:{\"경로\":\"태그\"}} (creates character + flat blocks; missing folders auto-created)",
            "patch" to "with id (character id); {name?, outfit?, blocks?:{\"경로\":\"태그\"}, negative?:{\"배제 태그\":\"...\"}} (updates/creates listed paths; untouched blocks stay; AI cannot delete)",
        )
        else -> emptyList()
    }

    val items: List<BuiltinPromptItem> by lazy {
        val opWarn = "op 이름(patch, append, set, add …)은 앱이 알아보는 식별자이므로 그대로 두고, 설명 문구만 수정하세요."

        val opItems = listOf(
            "text", "toggle", "textList", "lorebook", "regexList",
            "trigger", "biasList", "loreSettings", "onboarding",
            "genFree", "genTemplate", "genCharacters",
        ).flatMap { kind ->
            defaultOpsFor(kind).map { (op, desc) ->
                BuiltinPromptItem(
                    key = "op.$kind.$op",
                    group = "편집 방법 (AI가 보는 값 형식)",
                    title = "${kindNames[kind] ?: kind} · $op",
                    where = "AI가 '${kindNames[kind] ?: kind}'을(를) 고칠 때 op \"$op\"의 값(value) 형식 설명으로 들어갑니다.",
                    defaultText = desc,
                    warn = opWarn,
                )
            }
        }

        val labelItems = fieldEnglishLabels.map { (id, kor, eng) ->
            BuiltinPromptItem(
                key = "label.$id",
                group = "항목 영어 이름",
                title = kor,
                where = "AI에게 '$kor' 항목을 가리킬 때 쓰는 영어 이름 (id: $id).",
                defaultText = eng,
            )
        }

        listOf(
            // ---- 메인 프로세서 ----
            BuiltinPromptItem(
                key = "main.outputFormat",
                group = "메인 프로세서",
                title = "출력 형식 내장 규칙",
                where = "프롬프트 프리셋의 '출력 형식' 블록 본문이 비어 있을 때 대신 들어갑니다.",
                defaultText = PromptBlock.DEFAULT_OUTPUT_FORMAT,
                warn = "<nami_edit> 태그와 edits 키 이름을 바꾸면 앱이 편집 결과를 읽지 못할 수 있어요.",
            ),
            BuiltinPromptItem(
                key = "main.openTable",
                group = "메인 프로세서",
                title = "필드 열기 안내 (메인이 직접 열람·편집 필드를 판단할 때)",
                where = "[[fields]] = 열 수 있는 필드 목록, [[refs]] = 열 수 있는 참고 자료 목록(없으면 빈칸).",
                defaultText = "## Fields you can open\n" +
                    "Only part of the character is shown above. The fields below can be opened for this request. " +
                    "read / edit: \"open\" = already open, \"yes\" = opens when requested, \"ask\" = the user is asked to approve first, \"no\" = closed by the user, \"-\" = has no readable content. " +
                    "Fields that are already fully open or never allowed are omitted; do not invent field ids.\n" +
                    "[[fields]][[refs]]\n\n" +
                    "To open fields, reply with ONLY this JSON and nothing else: {\"open\": {\"view\": [field ids to read], \"edit\": [field ids to change; their content and edit ops come back with the result], \"refs\": [reference ids to read]}}. " +
                    "Put everything this request needs into ONE open. A field whose edit is \"open\" can be edited right away without opening; edits to any other field are discarded. " +
                    "If the request needs nothing more, answer right away in the normal output format.",
            ),
            BuiltinPromptItem(
                key = "main.openRefs",
                group = "메인 프로세서",
                title = "필드 열기 안내: 참고 자료 머리말",
                where = "열 수 있는 참고 자료가 있을 때 목록 앞에 붙습니다.",
                defaultText = "\nReference materials you can open (refs):",
            ),
            BuiltinPromptItem(
                key = "main.openNoneYet",
                group = "메인 프로세서",
                title = "필드 열기: 아직 편집할 수 있는 필드가 없을 때",
                where = "편집 가능 필드 블록에서 아직 열린 편집 필드가 없을 때 들어갑니다.",
                defaultText = "(none yet — open the fields you need to change with \"edit\" below)",
            ),
            BuiltinPromptItem(
                key = "main.chatNote",
                group = "메인 프로세서",
                title = "잡담 안내문",
                where = "지시가 아니라 일반 대화일 때 유저 명령 뒤에 붙습니다.",
                defaultText = "[Note: ordinary conversation, not an edit instruction. Reply naturally in plain text without any <nami_edit> or JSON edit block.]",
            ),
            BuiltinPromptItem(
                key = "main.noFields",
                group = "메인 프로세서",
                title = "보이는 항목이 없을 때",
                where = "'캐릭터 데이터' 블록에 표시할 필드가 하나도 없을 때 들어갑니다.",
                defaultText = "(no fields are visible this turn)",
            ),
            BuiltinPromptItem(
                key = "main.emptyValue",
                group = "메인 프로세서",
                title = "항목 값이 비었을 때",
                where = "'캐릭터 데이터' 블록에서 비어 있는 필드의 값 자리에 들어갑니다.",
                defaultText = "(empty)",
            ),
            BuiltinPromptItem(
                key = "main.historySummary",
                group = "메인 프로세서",
                title = "세션 기록: 요약 머리말",
                where = "이전 턴 요약이 있을 때. [[summary]] = 요약 본문.",
                defaultText = "Summary of earlier turns in this session:\n[[summary]]",
            ),
            BuiltinPromptItem(
                key = "main.historyRecent",
                group = "메인 프로세서",
                title = "세션 기록: 최근 턴 머리말",
                where = "요약 뒤에 최근 턴이 이어질 때. [[turns]] = 최근 턴 목록.",
                defaultText = "Recent turns:\n[[turns]]",
            ),
            BuiltinPromptItem(
                key = "main.turnLine",
                group = "메인 프로세서",
                title = "턴 한 줄 포맷",
                where = "세션 요약 등에서 턴 하나를 표현할 때. [[n]] 번호, [[command]] 유저 명령, [[response]] 답 요약, [[edits]] 고친 항목.",
                defaultText = "[[n]]. User: [[command]]\n   Result: [[response]] [[[edits]]]",
            ),
            BuiltinPromptItem(
                key = "main.noEdits",
                group = "메인 프로세서",
                title = "고친 항목이 없을 때",
                where = "위 [[edits]] 자리에 들어갑니다.",
                defaultText = "no edits",
            ),
            BuiltinPromptItem(
                key = "main.refPersona",
                group = "메인 프로세서",
                title = "참고 자료: 페르소나 제목",
                where = "[[name]] = 페르소나 이름.",
                defaultText = "### Persona of {{user}} ([[name]]) — information about the user, who is {{user}}",
            ),
            BuiltinPromptItem(
                key = "main.refNote",
                group = "메인 프로세서",
                title = "참고 자료: 메모 줄",
                where = "[[note]] = 참고 자료 메모.",
                defaultText = "Note: [[note]]",
            ),
            BuiltinPromptItem(
                key = "main.refImage",
                group = "메인 프로세서",
                title = "참고 자료: 이미지 안내",
                where = "이미지 참고 자료가 있을 때 텍스트 본문 자리에 들어갑니다.",
                defaultText = "(Image attached to the user's message below.)",
            ),
            BuiltinPromptItem(
                key = "main.personaImage",
                group = "메인 프로세서",
                title = "페르소나 이미지 이름표",
                where = "[[name]] = 페르소나 이름.",
                defaultText = "persona image of {{user}} ([[name]])",
            ),
            BuiltinPromptItem(
                key = "main.imageLabel",
                group = "메인 프로세서",
                title = "첨부 이미지 표시 (이름 있음)",
                where = "[[label]] = 이미지 이름.",
                defaultText = "[Attached image: [[label]]]",
            ),
            BuiltinPromptItem(
                key = "main.image",
                group = "메인 프로세서",
                title = "첨부 이미지 표시",
                where = "유저가 첨부한 이미지 앞에 붙습니다.",
                defaultText = "[Attached image]",
            ),
            BuiltinPromptItem(
                key = "main.imagesMsg",
                group = "메인 프로세서",
                title = "이미지 묶음 안내",
                where = "시스템 블록 뒤에 참고 자료 이미지를 별도 유저 메시지로 묶어 보낼 때 들어갑니다.",
                defaultText = "(Images attached by the user)",
            ),
            BuiltinPromptItem(
                key = "main.prefillContinue",
                group = "메인 프로세서",
                title = "프리필 뒤에 붙이는 유저 메시지",
                where = "봇(프리필)로 끝나는 대화를 거부하는 모델에 보낼 때, 봇 프리필 뒤에 이어 쓰기용으로 붙이는 유저 메시지입니다.",
                defaultText = "(Continue from exactly where the assistant message above left off.)",
            ),

            // ---- 세션 요약 ----
            BuiltinPromptItem(
                key = "summary.system",
                group = "세션 요약",
                title = "요약 지시문",
                where = "대화가 길어져 이전 턴을 메인 모델로 요약할 때의 시스템 프롬프트.",
                defaultText = "You keep a running summary of a session in which a user edits a RisuAI character card with an AI assistant.\n" +
                    "Merge the previous summary (if any) with the new turns into ONE short summary.\n" +
                    "Keep only what later turns need: the user's goals, decisions, preferences and constraints, and which fields were changed and how.\n" +
                    "Do not copy field contents (the card itself is always sent separately). Drop small talk.\n" +
                    "At most 10 short bullet points, under 1,200 characters. Write in the language the user writes in. Output only the summary.",
            ),
            BuiltinPromptItem(
                key = "summary.previous",
                group = "세션 요약",
                title = "이전 요약 머리말",
                where = "이전 요약이 있을 때. [[summary]] = 이전 요약.",
                defaultText = "Previous summary:\n[[summary]]\n\n",
            ),
            BuiltinPromptItem(
                key = "summary.turns",
                group = "세션 요약",
                title = "새 턴 머리말",
                where = "[[turns]] = 요약할 턴 목록.",
                defaultText = "New turns:\n[[turns]]",
            ),

            // ---- 이미지 작성 규칙 ----
            BuiltinPromptItem(
                key = "guide.image",
                group = "이미지 작성 규칙",
                title = "이미지 탭 작성 규칙 (그림체 · 캐릭터 블록 · 프리셋 템플릿의 경계)",
                where = "AI가 프리셋 템플릿·이미지 캐릭터 설정·자유 프롬프트 중 하나라도 편집할 수 있는 턴에 자동으로 덧붙습니다.",
                defaultText = "## Image prompt rules (SGU image tab)\n" +
                    "The app builds the final NovelAI prompt from three layers. Each kind of tag has exactly one home; never repeat a tag in another layer.\n\n" +
                    "1. Art style (그림체 설정) — you cannot see or edit it. It already adds the quality tags, the art-style/artist tags and the general-purpose negative prompt to EVERY image. So NEVER write quality tags (masterpiece, best quality, very aesthetic, absurdres, highres ...), art-style or artist tags, or general-purpose negatives (lowres, worst quality, bad anatomy, bad hands, jpeg artifacts, watermark, text ...) anywhere: not in character blocks, free prompts, presets, or any negative field.\n" +
                    "2. Character blocks (genCharacters) — APPEARANCE ONLY: gender, hair, face, eyes, body, and outfit or state variants as separate blocks/folders. No pose, action, expression, camera or background here.\n" +
                    "   - Folders are shown nested as blocks: [...], but to edit or delete an individual block inside a folder, do NOT overwrite the whole folder; target just that block's short ID (b...) with update/remove.\n" +
                    "3. Preset templates (genTemplate) — ACTION ONLY: pose, gesture, action, expression, camera angle/framing, scene/background, interaction between characters. A preset NEVER describes appearance (no hair, eyes, body, outfit tags in assetPrompt or chars[].prompt).\n" +
                    "   - Appearance enters a preset only by attaching a character (chars[].characterId) and listing that character's EXISTING blocks in chars[].blockIds. Choose the blocks that fit the scene; when unsure, use the character's basic appearance blocks and leave optional variant blocks/folders out.\n" +
                    "   - assetPrompt = what is shared by the whole picture (head count such as 1girl / 2girls / solo unless a character block already carries it, composition, background). chars[].prompt = only that character's own pose/action/expression.\n" +
                    "   - Negative fields of a preset hold only what is specific to that pose (e.g. a wrong pose to avoid), never general negatives.\n" +
                    "   - If the scene needs an appearance block that does not exist (e.g. an outfit), do NOT write that appearance into the preset and do NOT create the block yourself: finish the preset with the existing blocks and tell the user in \"message\" which block is missing.\n" +
                    "   - Serialized presets omit default fields (imageName = name, imageType = asset, size = default size, empty images/negative, pos = auto, block type = prompt).\n\n" +
                    "Protecting the user's existing work:\n" +
                    "- \"Make a template / preset\" means genTemplate ONLY. While making or editing presets, do not add, change, rename, move or remove character blocks or folders, and do not touch free prompts, unless the user explicitly asked for that.\n" +
                    "- You cannot restore overwritten text (the session history keeps no previous text). Never rewrite the text of an existing block or an existing preset unless the user explicitly told you to change that specific one. When in doubt, add a new one instead of overwriting, or ask in \"message\".\n" +
                    "- The free prompt (genFree) follows the same rules: no quality/style tags, no general negatives.",
            ),

            // ---- 참고 자료 설명 ----
            BuiltinPromptItem(
                key = "ref.line",
                group = "참고 자료 설명",
                title = "열 수 있는 참고 자료 한 줄",
                where = "메인 프로세서가 열람할 참고 자료를 고를 때 표시되는 한 줄. [[id]] id, [[name]] 이름, [[memo]] 메모, [[bits]] 종류·앞부분.",
                defaultText = "ref:[[id]] — name: \"[[name]]\"; memo: [[memo]] ([[bits]])",
                warn = "ref:[[id]] 부분을 지우면 메인이 참고 자료 id를 식별하지 못해요.",
            ),
            BuiltinPromptItem(
                key = "ref.memo",
                group = "참고 자료 설명",
                title = "메모가 있을 때 [[memo]] 자리",
                where = "[[note]] = 메모 내용.",
                defaultText = "\"[[note]]\"",
            ),
            BuiltinPromptItem(
                key = "ref.memoNone",
                group = "참고 자료 설명",
                title = "메모가 없을 때 [[memo]] 자리",
                where = "",
                defaultText = "(none)",
            ),
            BuiltinPromptItem(
                key = "ref.starts",
                group = "참고 자료 설명",
                title = "글 자료의 앞부분 표시",
                where = "텍스트·페르소나 자료의 앞 160자 미리보기. [[text]] = 앞부분.",
                defaultText = "starts with: \"[[text]]\"",
            ),

            // ---- 이미지 생성 규칙 ----
            BuiltinPromptItem(
                key = "guide.image",
                group = "이미지 생성 규칙",
                title = "이미지 태그 · 프리셋 편집 규칙",
                where = "편집 가능 필드에 이미지 항목(genCharacters/genTemplate/genFree)이 포함될 때 자동으로 붙습니다.",
                defaultText = "## Image tag rules\n" +
                    "- Write NovelAI Danbooru-style English tags separated by commas.\n" +
                    "- Outfit folders (e.g. 기본의상 -> 상의, 하의): only one outfit folder is active at a time. In presets, \"상반신\"/\"하반신\" automatically map to the active outfit folder's 상의/하의.\n" +
                    "- Priority: \"상반신(탈의)\" overrides clothed top; \"하반신(탈의)\" overrides clothed bottom.\n" +
                    "- Never delete characters, tag blocks, folders, presets, or preset slots (user-only).",
            ),

            // ---- 모델 테스트 ----
            BuiltinPromptItem(
                key = "test.prompt",
                group = "모델 테스트",
                title = "모델 연결 테스트 문장",
                where = "설정 › 모델에서 '연결 테스트'를 누를 때 전송하는 문장입니다.",
                defaultText = "Reply with the single word: OK",
            ),
        ) + labelItems + opItems
    }

    private val byKey: Map<String, BuiltinPromptItem> by lazy {
        items.associateBy { it.key }
    }

    fun defaultText(key: String): String = byKey[key]?.defaultText ?: ""
}
