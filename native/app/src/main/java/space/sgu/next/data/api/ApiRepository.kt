package space.sgu.next.data.api

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.settings.SettingsRepository
import kotlin.random.Random

/**
 * Typed API settings repository for providers, models, and processors.
 *
 * Reads and updates `files/settings.json` via [SettingsRepository] while preserving all unknown keys
 * and storing API keys / Vertex private keys encrypted in [SecretVault].
 */
class ApiRepository(
    private val settingsRepository: SettingsRepository,
    private val secretVault: SecretVault,
    scope: CoroutineScope,
) {
    val state: StateFlow<ApiSettingsState> = settingsRepository.raw
        .map(::parseState)
        .stateIn(scope, SharingStarted.Eagerly, parseState(settingsRepository.raw.value))

    suspend fun addProvider(preset: ProviderPreset): String {
        val id = newId("pv")
        val sameCount = state.value.providers.count { it.preset == preset.id }
        val name = if (sameCount > 0) "${preset.displayName} ${sameCount + 1}" else preset.displayName

        val obj = buildJsonObject {
            put("id", id)
            put("name", name)
            put("preset", preset.id)
            put("format", preset.format)
            put("baseUrl", preset.baseUrl)
            put("auth", preset.auth)
            put("keyId", JsonNull)
            put("headersJson", "")
            put("bodyJson", "")
            if (preset == ProviderPreset.Vertex) {
                put(
                    "vertex",
                    buildJsonObject {
                        put("projectId", "")
                        put("clientEmail", "")
                        put("location", "global")
                    },
                )
                put("stream", true)
                put("streamAtOnce", false)
                put("firstSystem", false)
                put("altRole", false)
            }
            put("createdAt", System.currentTimeMillis())
        }

        editList("providers") { it.add(obj) }
        return id
    }

    suspend fun renameProvider(providerId: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        patchItem("providers", providerId, "name" to JsonPrimitive(clean))
    }

    suspend fun updateVertexLocation(providerId: String, location: String) {
        val loc = location.trim().ifEmpty { "global" }
        editList("providers") { list ->
            val idx = list.indexOfFirst { it.string("id") == providerId }
            if (idx >= 0) {
                val cur = list[idx]
                val v = cur.obj("vertex").orEmpty()
                list[idx] = JsonObject(cur + ("vertex" to JsonObject(v + ("location" to JsonPrimitive(loc)))))
            }
        }
    }

    suspend fun updateProviderFlags(
        providerId: String,
        stream: Boolean? = null,
        streamAtOnce: Boolean? = null,
        firstSystem: Boolean? = null,
        altRole: Boolean? = null,
    ) {
        val patches = buildList<Pair<String, JsonElement>> {
            stream?.let { add("stream" to JsonPrimitive(it)) }
            streamAtOnce?.let { add("streamAtOnce" to JsonPrimitive(it)) }
            firstSystem?.let { add("firstSystem" to JsonPrimitive(it)) }
            altRole?.let { add("altRole" to JsonPrimitive(it)) }
        }
        if (patches.isNotEmpty()) {
            patchItem("providers", providerId, *patches.toTypedArray())
        }
    }

    /**
     * Parses a full Google Cloud Vertex AI service-account JSON and stores:
     * - projectId, clientEmail (and preserves location, default "global") in provider.vertex
     * - private_key encrypted in SecretVault
     */
    suspend fun setVertexServiceAccountJson(providerId: String, rawJson: String): VertexServiceAccount {
        val parsed = parseVertexServiceAccountJson(rawJson)
            ?: error("올바른 Vertex AI 서비스 계정 JSON이 아니에요. project_id, client_email, private_key가 모두 포함되어야 합니다.")

        val keyId = upsertSecretKey(providerId, parsed.privateKey, hint = parsed.clientEmail.take(18))

        editList("providers") { list ->
            val idx = list.indexOfFirst { it.string("id") == providerId }
            if (idx >= 0) {
                val cur = list[idx]
                val oldVertex = cur.obj("vertex").orEmpty()
                val loc = oldVertex["location"]?.let { cur.obj("vertex").string("location") }.orEmpty().ifBlank { "global" }
                val newVertex = JsonObject(
                    oldVertex + mapOf(
                        "projectId" to JsonPrimitive(parsed.projectId),
                        "clientEmail" to JsonPrimitive(parsed.clientEmail),
                        "location" to JsonPrimitive(loc),
                    ),
                )
                list[idx] = JsonObject(
                    cur + mapOf(
                        "vertex" to newVertex,
                        "keyId" to JsonPrimitive(keyId),
                    ),
                )
            }
        }
        return parsed
    }

    suspend fun buildVertexServiceAccountJson(providerId: String): String? {
        val provider = state.value.provider(providerId) ?: return null
        val privateKey = secretVault.get(provider.keyId) ?: return null
        if (provider.vertexProjectId.isBlank() || provider.vertexClientEmail.isBlank()) return null
        val obj = buildJsonObject {
            put("type", "service_account")
            put("project_id", provider.vertexProjectId)
            put("client_email", provider.vertexClientEmail)
            put("private_key", privateKey)
        }
        return JsonCodec.encode(obj)
    }

    suspend fun setApiKey(providerId: String, rawKey: String) {
        val clean = rawKey.trim()
        require(clean.isNotEmpty()) { "API 키를 입력해 주세요." }
        val keyId = upsertSecretKey(providerId, clean, hint = clean.takeLast(4))
        patchItem("providers", providerId, "keyId" to JsonPrimitive(keyId))
    }

    suspend fun getApiKey(providerId: String): String? {
        val keyId = state.value.provider(providerId)?.keyId ?: return null
        return secretVault.get(keyId)
    }

    suspend fun removeApiKey(providerId: String) {
        val provider = state.value.provider(providerId) ?: return
        val keyId = provider.keyId
        if (!keyId.isNullOrBlank()) {
            val sharedElsewhere = state.value.providers.any { it.id != providerId && it.keyId == keyId }
            if (!sharedElsewhere) {
                secretVault.remove(keyId)
                editList("keys") { list -> list.removeAll { it.string("id") == keyId } }
            }
        }
        editList("providers") { list ->
            val idx = list.indexOfFirst { it.string("id") == providerId }
            if (idx >= 0) {
                val cur = list[idx]
                val updated = cur.toMutableMap().apply {
                    put("keyId", JsonNull)
                    if (provider.isVertex) {
                        val oldV = cur.obj("vertex").orEmpty()
                        put(
                            "vertex",
                            JsonObject(
                                oldV + mapOf(
                                    "projectId" to JsonPrimitive(""),
                                    "clientEmail" to JsonPrimitive(""),
                                ),
                            ),
                        )
                    }
                }
                list[idx] = JsonObject(updated)
            }
        }
    }

    suspend fun removeProvider(providerId: String) {
        val snapshot = state.value
        val provider = snapshot.provider(providerId) ?: return
        val keyId = provider.keyId
        val shouldDeleteKey = !keyId.isNullOrBlank() && snapshot.providers.none { it.id != providerId && it.keyId == keyId }
        if (shouldDeleteKey && keyId != null) {
            secretVault.remove(keyId)
        }

        val goneModelIds = snapshot.models.filter { it.providerId == providerId }.map { it.id }.toSet()
        settingsRepository.update { root ->
            val curProviders = JsonObject(root).objList("providers").filter { it.string("id") != providerId }
            val curModels = JsonObject(root).objList("models").filter { it.string("providerId") != providerId }
            root["providers"] = JsonArray(curProviders)
            root["models"] = JsonArray(curModels)
            if (shouldDeleteKey && keyId != null) {
                val curKeys = JsonObject(root).objList("keys").filter { it.string("id") != keyId }
                root["keys"] = JsonArray(curKeys)
            }
            root["processors"] = clearModelsFromProcessors(JsonObject(root).obj("processors"), goneModelIds)
        }
    }

    suspend fun addModel(providerId: String, modelId: String, displayName: String? = null): String {
        val cleanModelId = modelId.trim()
        require(cleanModelId.isNotEmpty()) { "모델 ID가 비어 있어요." }
        val existing = state.value.models.firstOrNull { it.providerId == providerId && it.modelId == cleanModelId }
        if (existing != null) return existing.id

        val id = newId("md")
        val label = displayName?.trim()?.takeIf(String::isNotEmpty) ?: ApiCatalog.vertexLabel(cleanModelId)
        val obj = buildJsonObject {
            put("id", id)
            put("providerId", providerId)
            put("modelId", cleanModelId)
            put("name", label)
            put(
                "params",
                buildJsonObject {
                    put("maxContext", 150000)
                    put("maxTokens", 50000)
                    put("temperature", JsonNull)
                    put("topP", JsonNull)
                    put("topK", JsonNull)
                    put("frequencyPenalty", JsonNull)
                    put("presencePenalty", JsonNull)
                },
            )
            put(
                "thinking",
                buildJsonObject {
                    put("enabled", false)
                    put("budget", JsonNull)
                    put("effort", JsonNull)
                },
            )
            put("structuredOutput", "auto")
            put("createdAt", System.currentTimeMillis())
        }
        editList("models") { it.add(obj) }
        return id
    }

    suspend fun updateModel(
        id: String,
        name: String? = null,
        modelId: String? = null,
        maxContext: Int? = null,
        maxTokens: Int? = null,
        temperature: Double? = null,
        clearTemperature: Boolean = false,
        topP: Double? = null,
        clearTopP: Boolean = false,
        topK: Int? = null,
        clearTopK: Boolean = false,
        frequencyPenalty: Double? = null,
        clearFrequencyPenalty: Boolean = false,
        presencePenalty: Double? = null,
        clearPresencePenalty: Boolean = false,
        thinkingEnabled: Boolean? = null,
        thinkingBudget: Int? = null,
        clearThinkingBudget: Boolean = false,
        thinkingEffort: String? = null,
        clearThinkingEffort: Boolean = false,
        structuredOutput: String? = null,
    ) {
        editList("models") { list ->
            val idx = list.indexOfFirst { it.string("id") == id }
            if (idx < 0) return@editList
            val cur = list[idx]
            val m = cur.toMutableMap()
            name?.trim()?.takeIf(String::isNotEmpty)?.let { m["name"] = JsonPrimitive(it) }
            modelId?.trim()?.takeIf(String::isNotEmpty)?.let { m["modelId"] = JsonPrimitive(it) }
            structuredOutput?.let { m["structuredOutput"] = JsonPrimitive(it) }

            val params = (cur.obj("params") ?: JsonObject(emptyMap())).toMutableMap()
            maxContext?.let { params["maxContext"] = JsonPrimitive(it.coerceAtLeast(1024)) }
            maxTokens?.let { params["maxTokens"] = JsonPrimitive(it.coerceAtLeast(1)) }
            if (clearTemperature) params["temperature"] = JsonNull else temperature?.let { params["temperature"] = JsonPrimitive(it) }
            if (clearTopP) params["topP"] = JsonNull else topP?.let { params["topP"] = JsonPrimitive(it) }
            if (clearTopK) params["topK"] = JsonNull else topK?.let { params["topK"] = JsonPrimitive(it) }
            if (clearFrequencyPenalty) params["frequencyPenalty"] = JsonNull else frequencyPenalty?.let { params["frequencyPenalty"] = JsonPrimitive(it) }
            if (clearPresencePenalty) params["presencePenalty"] = JsonNull else presencePenalty?.let { params["presencePenalty"] = JsonPrimitive(it) }
            m["params"] = JsonObject(params)

            val thinking = (cur.obj("thinking") ?: JsonObject(emptyMap())).toMutableMap()
            thinkingEnabled?.let { thinking["enabled"] = JsonPrimitive(it) }
            if (clearThinkingBudget) thinking["budget"] = JsonNull else thinkingBudget?.let { thinking["budget"] = JsonPrimitive(it) }
            if (clearThinkingEffort) thinking["effort"] = JsonNull else thinkingEffort?.let { thinking["effort"] = JsonPrimitive(it) }
            m["thinking"] = JsonObject(thinking)

            list[idx] = JsonObject(m)
        }
    }

    suspend fun removeModel(id: String) {
        settingsRepository.update { root ->
            val curModels = JsonObject(root).objList("models").filter { it.string("id") != id }
            root["models"] = JsonArray(curModels)
            root["processors"] = clearModelsFromProcessors(JsonObject(root).obj("processors"), setOf(id))
        }
    }

    suspend fun setProcessorField(role: String, key: String, value: JsonElement) {
        settingsRepository.update { root ->
            val procs = (JsonObject(root).obj("processors") ?: JsonObject(emptyMap())).toMutableMap()
            val roleObj = (procs[role] as? JsonObject ?: JsonObject(emptyMap())).toMutableMap()
            roleObj[key] = value
            procs[role] = JsonObject(roleObj)
            root["processors"] = JsonObject(procs)
        }
    }

    suspend fun updateNetwork(timeoutSec: Long? = null, retries: Int? = null) {
        settingsRepository.update { root ->
            timeoutSec?.let { root["requestTimeoutMs"] = JsonPrimitive((it.coerceIn(5L, 600L)) * 1000L) }
            retries?.let { root["retries"] = JsonPrimitive(it.coerceIn(0, 5)) }
        }
    }

    private suspend fun upsertSecretKey(providerId: String, secretValue: String, hint: String): String {
        val rawRoot = settingsRepository.raw.value
        val provider = rawRoot.objList("providers").firstOrNull { it.string("id") == providerId }
        val existingKeyId = provider?.stringOrNull("keyId")?.takeIf { kid ->
            rawRoot.objList("keys").any { it.string("id") == kid }
        }
        val keyId = existingKeyId ?: newId("key")
        secretVault.put(keyId, secretValue)

        editList("keys") { list ->
            val idx = list.indexOfFirst { it.string("id") == keyId }
            if (idx >= 0) {
                list[idx] = JsonObject(list[idx] + ("hint" to JsonPrimitive(hint)))
            } else {
                list.add(
                    buildJsonObject {
                        put("id", keyId)
                        put("label", "${provider?.string("name").orEmpty().ifBlank { "API" }} 키")
                        put("hint", hint)
                        put("createdAt", System.currentTimeMillis())
                    },
                )
            }
        }
        return keyId
    }

    private suspend fun editList(listKey: String, transform: (MutableList<JsonObject>) -> Unit) {
        settingsRepository.update { root ->
            val list = JsonObject(root).objList(listKey).toMutableList()
            transform(list)
            root[listKey] = JsonArray(list)
        }
    }

    private suspend fun patchItem(listKey: String, id: String, vararg pairs: Pair<String, JsonElement>) {
        editList(listKey) { list ->
            val idx = list.indexOfFirst { it.string("id") == id }
            if (idx >= 0) {
                list[idx] = JsonObject(list[idx] + pairs)
            }
        }
    }

    private fun clearModelsFromProcessors(procs: JsonObject?, goneIds: Set<String>): JsonObject {
        if (procs == null) return JsonObject(emptyMap())
        fun cleanRole(roleObj: JsonObject?): JsonObject {
            val map = (roleObj ?: JsonObject(emptyMap())).toMutableMap()
            for (k in listOf("modelId", "fallbackModelId")) {
                val cur = (map[k] as? JsonPrimitive)?.content
                if (cur != null && cur in goneIds) map[k] = JsonNull
            }
            return JsonObject(map)
        }
        return JsonObject(
            procs + mapOf(
                "main" to cleanRole(procs.obj("main")),
                "sub" to cleanRole(procs.obj("sub")),
            ),
        )
    }

    private fun parseState(root: JsonObject): ApiSettingsState {
        val keysById = root.objList("keys").associateBy { it.string("id") }

        val providers = root.objList("providers").mapNotNull { obj ->
            val id = obj.string("id")
            if (id.isBlank()) return@mapNotNull null
            val keyId = obj.stringOrNull("keyId")?.takeIf(String::isNotBlank)
            val keyHint = keyId?.let { keysById[it]?.stringOrNull("hint") }
            val vertex = obj.obj("vertex")
            ProviderConfig(
                id = id,
                name = obj.string("name").ifBlank { "프로바이더" },
                preset = obj.string("preset"),
                format = obj.string("format"),
                baseUrl = obj.string("baseUrl"),
                auth = obj.string("auth"),
                keyId = keyId,
                keyHint = keyHint,
                vertexProjectId = vertex.string("projectId"),
                vertexClientEmail = vertex.string("clientEmail"),
                vertexLocation = vertex.string("location").ifBlank { "global" },
                stream = obj.boolean("stream", default = true),
                streamAtOnce = obj.boolean("streamAtOnce", default = false),
                firstSystem = obj.boolean("firstSystem", default = false),
                altRole = obj.boolean("altRole", default = false),
            )
        }

        val models = root.objList("models").mapNotNull { obj ->
            val id = obj.string("id")
            if (id.isBlank()) return@mapNotNull null
            val params = obj.obj("params")
            val thinking = obj.obj("thinking")
            ModelConfig(
                id = id,
                providerId = obj.string("providerId"),
                modelId = obj.string("modelId"),
                name = obj.string("name").ifBlank { obj.string("modelId") },
                maxContext = params.doubleVal("maxContext")?.toInt() ?: 150000,
                maxTokens = params.doubleVal("maxTokens")?.toInt() ?: 50000,
                temperature = params.doubleVal("temperature"),
                topP = params.doubleVal("topP"),
                topK = params.doubleVal("topK")?.toInt(),
                frequencyPenalty = params.doubleVal("frequencyPenalty"),
                presencePenalty = params.doubleVal("presencePenalty"),
                thinkingEnabled = thinking.boolean("enabled", default = false),
                thinkingBudget = thinking.doubleVal("budget")?.toInt(),
                thinkingEffort = thinking.stringOrNull("effort")?.takeIf(String::isNotBlank),
                structuredOutput = obj.stringOrNull("structuredOutput")?.takeIf(String::isNotBlank) ?: "auto",
            )
        }

        val procs = root.obj("processors")
        val main = procs.obj("main")
        val sub = procs.obj("sub")
        val processors = ProcessorConfig(
            mainModelId = main.stringOrNull("modelId")?.takeIf(String::isNotBlank),
            mainFallbackModelId = main.stringOrNull("fallbackModelId")?.takeIf(String::isNotBlank),
            subDisabled = sub.boolean("disabled", default = false),
            subModelId = sub.stringOrNull("modelId")?.takeIf(String::isNotBlank),
            subFallbackModelId = sub.stringOrNull("fallbackModelId")?.takeIf(String::isNotBlank),
            subChatRange = sub.doubleVal("chatRange")?.toInt() ?: 2,
            requestTimeoutMs = root.longOrNull("requestTimeoutMs") ?: 180_000L,
            retries = root.doubleVal("retries")?.toInt() ?: 2,
        )

        return ApiSettingsState(
            providers = providers,
            models = models,
            processors = processors,
        )
    }

    private fun JsonObject?.doubleVal(key: String): Double? =
        (this?.get(key) as? JsonPrimitive)?.doubleOrNull

    private fun newId(prefix: String): String =
        "${prefix}_${System.currentTimeMillis().toString(36)}${Random.nextInt(1000, 9999).toString(36)}"

    companion object {
        fun normalizePrivateKey(raw: String): String = raw.replace("\\n", "\n").trim()

        fun parseVertexServiceAccountJson(text: String): VertexServiceAccount? {
            val obj = JsonCodec.parseObjectOrNull(text) ?: return null
            val projectId = obj.string("project_id").trim()
            val clientEmail = obj.string("client_email").trim()
            val privateKey = normalizePrivateKey(obj.string("private_key"))
            if (projectId.isBlank() || clientEmail.isBlank() || privateKey.isBlank()) return null
            return VertexServiceAccount(
                projectId = projectId,
                clientEmail = clientEmail,
                privateKey = privateKey,
            )
        }
    }
}
