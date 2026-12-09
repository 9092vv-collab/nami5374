package space.sgu.next.data.workshop

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringList
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.api.ApiCatalog
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.api.ModelConfig
import space.sgu.next.data.api.ProviderConfig
import space.sgu.next.data.background.BackgroundWorkRepository
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.reference.ReferenceActivation
import space.sgu.next.data.reference.ReferenceKind
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.settings.SettingsRepository
import space.sgu.next.data.style.ArtStyleRepository
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-character workshop AI chat orchestrator (`files/characters/<id>/workshop.json`).
 *
 * Uses the active main processor (Vertex AI + optional fallback), assembles the active prompt preset
 * with 3-way roles, chat ranges, cache points, active references, and field permissions, then parses
 * and applies full-overwrite card edits (`op: "set"`) and image `add`/`patch` edits.
 */
class WorkshopRepository(
    private val charactersRoot: File,
    private val characterRepository: CharacterRepository,
    private val imageGenRepository: ImageGenRepository,
    private val referenceRepository: ReferenceRepository,
    private val settingsRepository: SettingsRepository,
    private val apiRepository: ApiRepository,
    private val promptPresetRepository: PromptPresetRepository,
    private val builtinPromptsRepository: BuiltinPromptsRepository,
    private val artStyleRepository: ArtStyleRepository,
    private val backgroundWorkRepository: BackgroundWorkRepository,
    private val vertexChatClient: VertexChatClient,
    private val scope: CoroutineScope,
    private val requestLogRepository: RequestLogRepository? = null,
    private val vertexBillingRepository: VertexBillingRepository? = null,
) {
    private val sessionFlows = ConcurrentHashMap<String, MutableStateFlow<WorkshopSession>>()
    private val liveFlows = ConcurrentHashMap<String, MutableStateFlow<WorkshopLiveState>>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(characterId: String): Mutex =
        locks.computeIfAbsent(characterId) { Mutex() }

    private fun workshopFile(characterId: String): File =
        File(File(charactersRoot, characterId), "workshop.json")

    fun sessionFor(characterId: String): StateFlow<WorkshopSession> =
        sessionFlows.computeIfAbsent(characterId) { MutableStateFlow(WorkshopSession()) }.asStateFlow()

    fun liveFor(characterId: String): StateFlow<WorkshopLiveState> =
        liveFlows.computeIfAbsent(characterId) { MutableStateFlow(WorkshopLiveState()) }.asStateFlow()

    suspend fun load(characterId: String): WorkshopSession = mutexFor(characterId).withLock {
        val raw = AtomicFileStore.readTextOrNull(workshopFile(characterId))
        val root = JsonCodec.parseObjectOrNull(raw) ?: JsonObject(emptyMap())
        val session = parseSession(root)
        sessionFlows.computeIfAbsent(characterId) { MutableStateFlow(session) }.value = session
        session
    }

    suspend fun setPresetId(characterId: String, presetId: String?) {
        mutateSession(characterId) { it.copy(presetId = presetId) }
    }

    suspend fun toggleViewField(characterId: String, fieldId: String) {
        mutateSession(characterId) { s ->
            val next = if (fieldId in s.viewFields) s.viewFields - fieldId else s.viewFields + fieldId
            s.copy(viewFields = next)
        }
    }

    suspend fun toggleEditField(characterId: String, fieldId: String) {
        mutateSession(characterId) { s ->
            val next = if (fieldId in s.editFields) s.editFields - fieldId else s.editFields + fieldId
            val nextView = if (fieldId in next) s.viewFields + fieldId else s.viewFields
            s.copy(viewFields = nextView, editFields = next)
        }
    }

    suspend fun toggleReference(characterId: String, refId: String) {
        mutateSession(characterId) { s ->
            val next = if (refId in s.enabledRefIds) s.enabledRefIds - refId else s.enabledRefIds + refId
            s.copy(enabledRefIds = next)
        }
    }

    suspend fun toggleWebSearch(characterId: String) {
        mutateSession(characterId) { s -> s.copy(webSearch = !s.webSearch) }
    }

    suspend fun clearTurns(characterId: String) {
        mutateSession(characterId) { it.copy(turns = emptyList()) }
    }

    /**
     * Deletes a user+AI turn.
     * - [deleteFollowing] == false: removes only [turnId]
     * - [deleteFollowing] == true: removes [turnId] and all subsequent turns
     */
    suspend fun deleteTurn(characterId: String, turnId: String, deleteFollowing: Boolean) {
        mutateSession(characterId) { s ->
            val idx = s.turns.indexOfFirst { it.id == turnId }
            if (idx < 0) s
            else if (deleteFollowing) s.copy(turns = s.turns.take(idx))
            else s.copy(turns = s.turns.filterIndexed { i, _ -> i != idx })
        }
    }

    /** Updates the user command text of an existing turn without re-sending. */
    suspend fun editTurnCommand(characterId: String, turnId: String, newCommand: String) {
        val clean = newCommand.trim()
        if (clean.isEmpty()) return
        mutateSession(characterId) { s ->
            s.copy(
                turns = s.turns.map { t ->
                    if (t.id == turnId) t.copy(command = clean) else t
                },
            )
        }
    }

    suspend fun undoTurn(characterId: String, turnId: String): Boolean {
        val session = load(characterId)
        val turn = session.turns.firstOrNull { it.id == turnId } ?: return false
        val restorable = turn.edits.filter { !it.rejected && it.beforeCardSnapshot != null }
        if (restorable.isEmpty()) return false

        characterRepository.updateCardData(characterId) { data ->
            var cur = data
            for (edit in restorable.asReversed()) {
                val snap = edit.beforeCardSnapshot ?: continue
                cur = CardWorkshopBridge.restoreDataSnapshot(cur, edit.field, snap)
            }
            cur
        }

        mutateSession(characterId) { s ->
            s.copy(
                turns = s.turns.map { t ->
                    if (t.id != turnId) t
                    else t.copy(edits = t.edits.map { it.copy(rejected = true) })
                },
            )
        }
        return true
    }

    suspend fun previewPrompt(
        characterId: String,
        draftCommand: String,
        images: List<AttachedImage> = emptyList(),
    ): AssembledPrompt {
        val session = load(characterId)
        val assembled = assembleForTurn(
            characterId = characterId,
            session = session,
            historyTurns = session.turns,
            command = draftCommand.ifBlank { "(미리보기 입력)" },
            images = images,
        )
        val api = apiRepository.state.value
        val model = api.model(api.processors.mainModelId)
        val provider = model?.let { api.provider(it.providerId) }
        return if (provider != null) {
            assembled.copy(
                messages = PromptAssembler.applyProviderFlags(
                    messages = assembled.messages,
                    firstSystem = provider.firstSystem,
                    alternateRole = provider.altRole,
                ),
            )
        } else {
            assembled
        }
    }

    fun cancel(characterId: String) {
        activeJobs.remove(characterId)?.cancel()
        setLive(characterId, WorkshopLiveState())
    }

    fun sendCommand(
        characterId: String,
        rawCommand: String,
        images: List<AttachedImage> = emptyList(),
    ) {
        val command = rawCommand.trim()
        if (command.isEmpty() && images.isEmpty()) return
        launchTurnJob(
            characterId = characterId,
            command = command.ifEmpty { "(이미지 첨부)" },
            images = images,
            replaceTurnId = null,
        )
    }

    /**
     * Re-sends an existing turn (reroll / retry) using the conversation history before that turn.
     * If [overrideCommand] is given (from Edit), updates the turn's prompt and regenerates its reply.
     */
    fun rerollTurn(
        characterId: String,
        turnId: String,
        overrideCommand: String? = null,
        images: List<AttachedImage> = emptyList(),
    ) {
        val currentSession = sessionFor(characterId).value
        val target = currentSession.turns.firstOrNull { it.id == turnId } ?: return
        val cmd = (overrideCommand?.trim()?.takeIf(String::isNotEmpty) ?: target.command).trim()
        if (cmd.isEmpty() && images.isEmpty()) return
        launchTurnJob(
            characterId = characterId,
            command = cmd,
            images = images,
            replaceTurnId = turnId,
        )
    }

    private fun launchTurnJob(
        characterId: String,
        command: String,
        images: List<AttachedImage>,
        replaceTurnId: String?,
    ) {
        if (activeJobs[characterId]?.isActive == true) return

        val job = scope.launch {
            val startedAt = System.currentTimeMillis()
            val charName = characterRepository.state.value.items.firstOrNull { it.id == characterId }?.name ?: "캐릭터"
            try {
                if (replaceTurnId != null) {
                    // Revert previous card edits from the turn being rerolled before applying fresh edits
                    undoTurn(characterId, replaceTurnId)
                }

                setLive(
                    characterId,
                    WorkshopLiveState(
                        running = true,
                        phase = if (replaceTurnId != null) "리롤 준비 중" else "프롬프트 조립 중",
                        activeCommand = command,
                        activeImageCount = images.size,
                    ),
                )

                val api = apiRepository.state.value
                val primaryModel = api.model(api.processors.mainModelId)
                    ?: error("메인 프로세서 모델이 지정되지 않았습니다. 설정 › 프로세서 배정에서 모델을 선택해 주세요.")
                val primaryProvider = api.provider(primaryModel.providerId)
                    ?: error("메인 모델에 연결된 프로바이더를 찾을 수 없습니다.")

                val session = load(characterId)
                val historyTurns = if (replaceTurnId != null) {
                    val idx = session.turns.indexOfFirst { it.id == replaceTurnId }
                    if (idx >= 0) session.turns.take(idx) else session.turns
                } else {
                    session.turns
                }
                val assembled = assembleForTurn(
                    characterId = characterId,
                    session = session,
                    historyTurns = historyTurns,
                    command = command,
                    images = images,
                )

                val (usedModel, chatResult, effectivePrefill) = backgroundWorkRepository.withJob(
                    id = "ws_$characterId",
                    title = "$charName 작업실 응답 중",
                    detail = primaryModel.name,
                ) {
                    setLive(
                        characterId,
                        WorkshopLiveState(
                            running = true,
                            phase = "${primaryModel.name} 응답 수신 중",
                            activeCommand = command,
                            activeImageCount = images.size,
                        ),
                    )
                    runWithFallback(
                        characterId = characterId,
                        command = command,
                        imageCount = images.size,
                        assembled = assembled,
                        primary = primaryProvider to primaryModel,
                        fallback = null,
                        webSearch = session.webSearch,
                    )
                }

                val parsed = PromptPresetRepository.parseMainOutput(chatResult.text, effectivePrefill)
                val appliedEdits = applyParsedEdits(characterId, session.editFields, parsed.editsJson)

                val turnCostUsd = vertexBillingRepository?.recordUsage(
                    modelId = usedModel.modelId,
                    modelLabel = usedModel.name,
                    inputTokens = chatResult.inputTokens,
                    cachedTokens = chatResult.cachedTokens,
                    outputTokens = chatResult.outputTokens,
                    thoughtTokens = chatResult.thoughtTokens,
                ) ?: if (chatResult.inputTokens != null || chatResult.outputTokens != null) {
                    VertexPricing.computeCostUsd(
                        modelId = usedModel.modelId,
                        inputTokens = chatResult.inputTokens ?: 0,
                        cachedTokens = chatResult.cachedTokens ?: 0,
                        outputTokens = chatResult.outputTokens ?: 0,
                        thoughtTokens = chatResult.thoughtTokens ?: 0,
                    )
                } else {
                    null
                }

                val nextTurn = WorkshopTurn(
                    id = replaceTurnId ?: CardFields.shortId("t", session.turns.map { it.id }),
                    command = command,
                    response = parsed.message.ifBlank { chatResult.text.trim() },
                    edits = appliedEdits,
                    status = "done",
                    modelName = usedModel.name,
                    inputTokens = chatResult.inputTokens,
                    outputTokens = chatResult.outputTokens,
                    cachedTokens = chatResult.cachedTokens,
                    thoughtTokens = chatResult.thoughtTokens,
                    costUsd = turnCostUsd,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    createdAt = System.currentTimeMillis(),
                    imageCount = images.size,
                )
                mutateSession(characterId) { s ->
                    if (replaceTurnId != null && s.turns.any { it.id == replaceTurnId }) {
                        s.copy(turns = s.turns.map { if (it.id == replaceTurnId) nextTurn else it })
                    } else {
                        s.copy(turns = s.turns + nextTurn)
                    }
                }
                setLive(characterId, WorkshopLiveState())
            } catch (ce: CancellationException) {
                setLive(characterId, WorkshopLiveState())
                throw ce
            } catch (t: Throwable) {
                val errMsg = t.message ?: t.javaClass.simpleName
                val errTurn = WorkshopTurn(
                    id = replaceTurnId ?: CardFields.shortId("t"),
                    command = command,
                    response = "",
                    status = "error",
                    error = errMsg,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    createdAt = System.currentTimeMillis(),
                    imageCount = images.size,
                )
                runCatching {
                    mutateSession(characterId) { s ->
                        if (replaceTurnId != null && s.turns.any { it.id == replaceTurnId }) {
                            s.copy(turns = s.turns.map { if (it.id == replaceTurnId) errTurn else it })
                        } else {
                            s.copy(turns = s.turns + errTurn)
                        }
                    }
                }
                setLive(characterId, WorkshopLiveState(error = errMsg))
            } finally {
                activeJobs.remove(characterId)
            }
        }
        activeJobs[characterId] = job
    }

    private suspend fun runWithFallback(
        characterId: String,
        command: String,
        imageCount: Int,
        assembled: AssembledPrompt,
        primary: Pair<ProviderConfig, ModelConfig>,
        fallback: Pair<ProviderConfig, ModelConfig>?,
        webSearch: Boolean = false,
    ): Triple<ModelConfig, VertexChatResult, String?> {
        suspend fun invokeModel(provider: ProviderConfig, model: ModelConfig): Pair<VertexChatResult, String?> {
            var msgs = assembled.messages
            var prefill = assembled.prefill
            // Never force Vertex responseMimeType="application/json": natural prose + unescaped <nami_edit>
            // (and optional fenced JSON for structured fields) streams cleanly and avoids JSON escaping errors.
            val jsonMode = false
            val rawBuf = StringBuilder()
            val thoughtBuf = StringBuilder()

            fun onDelta(chunk: String) {
                rawBuf.append(chunk)
                val display = PromptPresetRepository.extractStreamingMessage(rawBuf.toString(), prefill)
                setLive(
                    characterId,
                    WorkshopLiveState(
                        running = true,
                        phase = "${model.name} 스트리밍 중",
                        activeCommand = command,
                        activeImageCount = imageCount,
                        streamingMessage = display.ifEmpty { rawBuf.toString().take(400) },
                        streamingReasoning = thoughtBuf.toString(),
                    ),
                )
            }

            fun onThought(chunk: String) {
                thoughtBuf.append(chunk)
                setLive(
                    characterId,
                    liveFor(characterId).value.copy(streamingReasoning = thoughtBuf.toString()),
                )
            }

            val callStart = System.currentTimeMillis()
            val formattedReq = RequestLogRepository.formatMessagesPayload(msgs, model.name, provider.name, jsonMode)

            return try {
                val res = vertexChatClient.chat(
                    provider = provider,
                    model = model,
                    messages = msgs,
                    jsonMode = jsonMode,
                    webSearch = webSearch,
                    onDelta = ::onDelta,
                    onReasoning = ::onThought,
                )
                val cName = characterRepository.state.value.items.firstOrNull { it.id == characterId }?.name ?: characterId
                requestLogRepository?.append(
                    RequestLogEntry(
                        characterId = characterId,
                        characterName = cName,
                        modelName = model.name,
                        providerName = provider.name,
                        requestPayload = formattedReq,
                        responseText = res.text,
                        durationMs = System.currentTimeMillis() - callStart,
                    ),
                )
                res to prefill
            } catch (e: VertexChatException) {
                // Retry once if the model rejects ending on a bot prefill message
                if (prefill != null && (e.statusCode == 400 || e.message.contains("prefill", ignoreCase = true))) {
                    rawBuf.clear()
                    thoughtBuf.clear()
                    msgs = msgs + PromptMessage("user", builtinPromptsRepository.get("main.prefillContinue"))
                    prefill = null
                    val retryReq = RequestLogRepository.formatMessagesPayload(msgs, model.name, provider.name, false)
                    val res = vertexChatClient.chat(
                        provider = provider,
                        model = model,
                        messages = msgs,
                        jsonMode = false,
                        onDelta = ::onDelta,
                        onReasoning = ::onThought,
                    )
                    val cName = characterRepository.state.value.items.firstOrNull { it.id == characterId }?.name ?: characterId
                    requestLogRepository?.append(
                        RequestLogEntry(
                            characterId = characterId,
                            characterName = cName,
                            modelName = model.name,
                            providerName = provider.name,
                            requestPayload = retryReq,
                            responseText = res.text,
                            durationMs = System.currentTimeMillis() - callStart,
                        ),
                    )
                    res to null
                } else {
                    val cName = characterRepository.state.value.items.firstOrNull { it.id == characterId }?.name ?: characterId
                    requestLogRepository?.append(
                        RequestLogEntry(
                            characterId = characterId,
                            characterName = cName,
                            modelName = model.name,
                            providerName = provider.name,
                            requestPayload = formattedReq,
                            responseText = rawBuf.toString(),
                            error = e.message,
                            durationMs = System.currentTimeMillis() - callStart,
                        ),
                    )
                    throw e
                }
            } catch (t: Throwable) {
                if (t !is CancellationException) {
                    val cName = characterRepository.state.value.items.firstOrNull { it.id == characterId }?.name ?: characterId
                    requestLogRepository?.append(
                        RequestLogEntry(
                            characterId = characterId,
                            characterName = cName,
                            modelName = model.name,
                            providerName = provider.name,
                            requestPayload = formattedReq,
                            responseText = rawBuf.toString(),
                            error = t.message ?: t.javaClass.simpleName,
                            durationMs = System.currentTimeMillis() - callStart,
                        ),
                    )
                }
                throw t
            }
        }

        return try {
            val (res, pre) = invokeModel(primary.first, primary.second)
            Triple(primary.second, res, pre)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (fallback == null) throw t
            setLive(
                characterId,
                WorkshopLiveState(
                    running = true,
                    phase = "폴백 모델(${fallback.second.name}) 재시도 중",
                    activeCommand = command,
                    activeImageCount = imageCount,
                ),
            )
            val (res, pre) = invokeModel(fallback.first, fallback.second)
            Triple(fallback.second, res, pre)
        }
    }

    private suspend fun assembleForTurn(
        characterId: String,
        session: WorkshopSession,
        historyTurns: List<WorkshopTurn>,
        command: String,
        images: List<AttachedImage>,
    ): AssembledPrompt {
        val card = characterRepository.readCard(characterId) ?: JsonObject(emptyMap())
        val imageDoc = imageGenRepository.load(characterId)
        val presetsState = promptPresetRepository.state.value
        val preset = session.presetId?.let { id -> presetsState.presets.firstOrNull { it.id == id } }
            ?: presetsState.activePreset
        val blocks = preset?.blocks ?: PromptPresetRepository.defaultBlocks()

        val hideNegative = artStyleRepository.currentStyle.value.model == "nai-diffusion-5-full-medium"
        val userName = settingsRepository.raw.value.string("userName")

        // Active references = always-on global references + character-enabled references
        val refItems = referenceRepository.state.value.items
        val activeRefs = refItems.filter { item ->
            (item.kind == ReferenceKind.Text || item.kind == ReferenceKind.Persona) &&
                (item.activation == ReferenceActivation.Always || item.id in session.enabledRefIds)
        }.map { item ->
            LoadedReferenceContent(
                id = item.id,
                name = item.name,
                kind = item.kind.wireValue,
                note = item.note,
                text = referenceRepository.readTextContent(item.id),
            )
        }

        return PromptAssembler.assemble(
            PromptAssembler.Input(
                blocks = blocks,
                card = card,
                imageDoc = imageDoc,
                hideImageNegative = hideNegative,
                viewFields = session.viewFields,
                editFields = session.editFields,
                references = activeRefs,
                turns = historyTurns,
                currentCommand = command,
                currentImages = images,
                userName = userName,
                builtin = builtinPromptsRepository,
            ),
        )
    }

    private suspend fun applyParsedEdits(
        characterId: String,
        allowedEditFields: Set<String>,
        editsJson: JsonArray,
    ): List<WorkshopAppliedEdit> {
        if (editsJson.isEmpty()) return emptyList()
        val applied = mutableListOf<WorkshopAppliedEdit>()
        val cardEdits = mutableListOf<Triple<String, String, JsonObject>>()
        val snapshots = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()

        for (el in editsJson) {
            val obj = el as? JsonObject ?: continue
            val field = obj.string("field")
            val op = obj.string("op").ifBlank { "set" }
            if (field.isBlank() || field !in allowedEditFields) continue
            val spec = WorkshopFields.byId[field] ?: continue

            if (spec.kind == "gen") {
                val payload: JsonObject = (obj["value"] as? JsonObject)
                    ?: (obj["patch"] as? JsonObject)
                    ?: (obj["data"] as? JsonObject)
                    ?: JsonObject(obj.filterKeys { it !in setOf("field", "op", "id", "targetId") })
                val targetId = obj.stringOrNull("id")
                    ?: obj.stringOrNull("targetId")
                    ?: obj.stringOrNull("characterId")
                    ?: payload.stringOrNull("id")
                    ?: payload.stringOrNull("characterId")
                val res = imageGenRepository.applyAiEdit(
                    characterId = characterId,
                    field = field,
                    op = op,
                    targetId = targetId,
                    value = payload,
                )
                res.onSuccess { summary ->
                    applied.add(WorkshopAppliedEdit(field = field, op = op, summary = summary))
                }
            } else {
                cardEdits.add(Triple(field, op, obj))
            }
        }

        if (cardEdits.isNotEmpty()) {
            characterRepository.updateCardData(characterId) { initialData ->
                var cur = initialData
                for ((field, op, obj) in cardEdits) {
                    if (field !in snapshots) {
                        snapshots[field] = CardWorkshopBridge.snapshotDataField(cur, field)
                    }
                    cur = CardWorkshopBridge.applyDataEdit(cur, field, obj["value"], op, obj)
                }
                cur
            }
            for ((field, op, _) in cardEdits) {
                val opLabel = when (op.lowercase()) {
                    "patch" -> "부분 수정"
                    "append" -> "내용 추가"
                    "add" -> "항목 추가"
                    "update" -> "항목 수정"
                    "remove" -> "항목 삭제"
                    else -> "덮어쓰기"
                }
                applied.add(
                    WorkshopAppliedEdit(
                        field = field,
                        op = op,
                        summary = "${WorkshopFields.labelOf(field)} $opLabel",
                        beforeCardSnapshot = snapshots[field],
                    ),
                )
            }
        }

        return applied
    }

    private fun setLive(characterId: String, state: WorkshopLiveState) {
        liveFlows.computeIfAbsent(characterId) { MutableStateFlow(state) }.value = state
    }

    private suspend fun mutateSession(
        characterId: String,
        transform: (WorkshopSession) -> WorkshopSession,
    ): WorkshopSession = mutexFor(characterId).withLock {
        val file = workshopFile(characterId)
        val current = sessionFlows[characterId]?.value ?: run {
            val raw = AtomicFileStore.readTextOrNull(file)
            parseSession(JsonCodec.parseObjectOrNull(raw) ?: JsonObject(emptyMap()))
        }
        val next = transform(current)
        val encoded = serializeSession(next)
        AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(encoded))
        val saved = next.copy(rawRoot = encoded)
        sessionFlows.computeIfAbsent(characterId) { MutableStateFlow(saved) }.value = saved
        saved
    }

    private fun parseSession(root: JsonObject): WorkshopSession {
        val viewFields = if ("viewFields" in root) {
            root.stringList("viewFields").toSet()
        } else {
            WorkshopFields.defaultViewIds
        }
        val editFields = if ("editFields" in root) {
            root.stringList("editFields").toSet()
        } else {
            WorkshopFields.defaultEditIds
        }
        val enabledRefs = root.stringList("enabledRefIds").toSet()
        val turns = root.objList("turns").map { to ->
            val edits = to.objList("edits").map { eo ->
                WorkshopAppliedEdit(
                    field = eo.string("field"),
                    op = eo.string("op").ifBlank { "set" },
                    summary = eo.string("summary").ifBlank { WorkshopFields.labelOf(eo.string("field")) },
                    rejected = eo.boolean("rejected"),
                    beforeCardSnapshot = eo["before"]?.takeUnless { it is JsonNull },
                )
            }
            WorkshopTurn(
                id = to.string("id").ifBlank { CardFields.shortId("t") },
                command = to.string("command"),
                response = to.string("response"),
                edits = edits,
                status = to.string("status").ifBlank { "done" },
                error = to.stringOrNull("error"),
                modelName = to.string("modelName"),
                inputTokens = (to["inputTokens"] as? JsonPrimitive)?.intOrNull,
                outputTokens = (to["outputTokens"] as? JsonPrimitive)?.intOrNull,
                cachedTokens = (to["cachedTokens"] as? JsonPrimitive)?.intOrNull,
                thoughtTokens = (to["thoughtTokens"] as? JsonPrimitive)?.intOrNull,
                costUsd = (to["costUsd"] as? JsonPrimitive)?.doubleOrNull,
                elapsedMs = to.longOrNull("elapsedMs") ?: 0L,
                createdAt = to.longOrNull("createdAt") ?: 0L,
                imageCount = (to["imageCount"] as? JsonPrimitive)?.intOrNull ?: 0,
            )
        }
        return WorkshopSession(
            presetId = root.stringOrNull("presetId")?.takeIf(String::isNotBlank),
            viewFields = viewFields,
            editFields = editFields,
            enabledRefIds = enabledRefs,
            webSearch = root.boolean("webSearch"),
            turns = turns,
            rawRoot = root,
        )
    }

    private fun serializeSession(session: WorkshopSession): JsonObject {
        val root = session.rawRoot.toMutableMap()
        if (session.presetId != null) {
            root["presetId"] = JsonPrimitive(session.presetId)
        } else {
            root.remove("presetId")
        }
        root["viewFields"] = JsonArray(session.viewFields.map(::JsonPrimitive))
        root["editFields"] = JsonArray(session.editFields.map(::JsonPrimitive))
        root["enabledRefIds"] = JsonArray(session.enabledRefIds.map(::JsonPrimitive))
        root["webSearch"] = JsonPrimitive(session.webSearch)
        root["turns"] = JsonArray(
            session.turns.map { t ->
                buildJsonObject {
                    put("id", t.id)
                    put("command", t.command)
                    put("response", t.response)
                    put("status", t.status)
                    t.error?.let { put("error", it) }
                    if (t.modelName.isNotBlank()) put("modelName", t.modelName)
                    t.inputTokens?.let { put("inputTokens", it) }
                    t.outputTokens?.let { put("outputTokens", it) }
                    t.cachedTokens?.let { put("cachedTokens", it) }
                    t.thoughtTokens?.let { put("thoughtTokens", it) }
                    t.costUsd?.let { put("costUsd", it) }
                    if (t.elapsedMs > 0L) put("elapsedMs", t.elapsedMs)
                    if (t.imageCount > 0) put("imageCount", t.imageCount)
                    put("createdAt", t.createdAt)
                    put(
                        "edits",
                        JsonArray(
                            t.edits.map { e ->
                                buildJsonObject {
                                    put("field", e.field)
                                    put("op", e.op)
                                    put("summary", e.summary)
                                    if (e.rejected) put("rejected", true)
                                    e.beforeCardSnapshot?.let { put("before", it) }
                                }
                            },
                        ),
                    )
                }
            },
        )
        return JsonObject(root)
    }
}
