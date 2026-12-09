package space.sgu.next.data.workshop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.api.ApiConnectionClient
import space.sgu.next.data.api.ModelConfig
import space.sgu.next.data.api.ProviderConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

data class VertexChatResult(
    val text: String,
    val reasoning: String?,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val cachedTokens: Int? = null,
    val thoughtTokens: Int? = null,
    val finishReason: String?,
)

class VertexChatException(
    override val message: String,
    val statusCode: Int? = null,
) : RuntimeException(message)

/**
 * Vertex AI Gemini chat transport supporting both SSE streaming (`:streamGenerateContent?alt=sse`)
 * and single-shot (`:generateContent`) modes with immediate coroutine cancellation.
 */
class VertexChatClient(
    private val connectionClient: ApiConnectionClient,
) {
    suspend fun chat(
        provider: ProviderConfig,
        model: ModelConfig,
        messages: List<PromptMessage>,
        jsonMode: Boolean,
        webSearch: Boolean = false,
        onDelta: (String) -> Unit = {},
        onReasoning: (String) -> Unit = {},
    ): VertexChatResult {
        val (baseUrl, token) = connectionClient.resolveVertexAuth(provider)
        val normalized = PromptAssembler.applyProviderFlags(
            messages = messages,
            firstSystem = provider.firstSystem,
            alternateRole = provider.altRole,
        )
        val body = buildRequestBody(model = model, messages = normalized, jsonMode = jsonMode, webSearch = webSearch)
        val encodedModel = URLEncoder.encode(model.modelId, "UTF-8")
        val streaming = provider.stream
        val url = if (streaming) {
            "$baseUrl/models/$encodedModel:streamGenerateContent?alt=sse"
        } else {
            "$baseUrl/models/$encodedModel:generateContent"
        }

        return executeRequest(
            url = url,
            accessToken = token,
            bodyJson = JsonCodec.encode(body),
            streaming = streaming,
            onDelta = onDelta,
            onReasoning = onReasoning,
        )
    }

    internal fun buildRequestBody(
        model: ModelConfig,
        messages: List<PromptMessage>,
        jsonMode: Boolean,
        webSearch: Boolean = false,
    ): JsonObject {
        val systemParts = mutableListOf<String>()
        data class ContentTurn(val role: String, val parts: MutableList<JsonObject>)
        val contents = mutableListOf<ContentTurn>()

        for (m in messages) {
            if (m.text.isBlank() && m.images.isEmpty()) continue
            if (m.role == "system") {
                if (m.text.isNotBlank()) systemParts.add(m.text)
                continue
            }
            val apiRole = if (m.role == "assistant") "model" else "user"
            val partsToAdd = mutableListOf<JsonObject>()
            if (m.text.isNotBlank()) {
                partsToAdd.add(buildJsonObject { put("text", m.text) })
            }
            for (img in m.images) {
                partsToAdd.add(
                    buildJsonObject {
                        put(
                            "inlineData",
                            buildJsonObject {
                                put("mimeType", img.mimeType)
                                put("data", img.base64)
                            },
                        )
                    },
                )
            }
            val last = contents.lastOrNull()
            if (last != null && last.role == apiRole) {
                last.parts.addAll(partsToAdd)
            } else {
                contents.add(ContentTurn(apiRole, partsToAdd))
            }
        }
        if (contents.isEmpty()) {
            contents.add(ContentTurn("user", mutableListOf(buildJsonObject { put("text", "(start)") })))
        }

        val genConfig = mutableMapOf<String, JsonElement>()
        genConfig["maxOutputTokens"] = JsonPrimitive(model.maxTokens.coerceIn(64, 65536))
        model.temperature?.let { genConfig["temperature"] = JsonPrimitive(it) }
        model.topP?.let { genConfig["topP"] = JsonPrimitive(it) }
        model.topK?.let { genConfig["topK"] = JsonPrimitive(it) }
        if (jsonMode) {
            genConfig["responseMimeType"] = JsonPrimitive("application/json")
        }
        if (model.thinkingEnabled) {
            genConfig["thinkingConfig"] = buildJsonObject {
                put("includeThoughts", true)
                val effort = model.thinkingEffort?.lowercase()
                    ?.takeIf { it in setOf("minimal", "low", "medium", "high") }
                    ?: model.thinkingBudget?.let { b ->
                        when {
                            b <= 0 -> "minimal"
                            b <= 2048 -> "low"
                            b <= 8192 -> "medium"
                            else -> "high"
                        }
                    }
                    ?: "medium"
                put("thinkingLevel", effort)
            }
        }

        val root = mutableMapOf<String, JsonElement>()
        if (systemParts.isNotEmpty()) {
            root["systemInstruction"] = buildJsonObject {
                put(
                    "parts",
                    buildJsonArray {
                        add(buildJsonObject { put("text", systemParts.joinToString("\n\n")) })
                    },
                )
            }
        }
        root["contents"] = buildJsonArray {
            contents.forEach { turn ->
                add(
                    buildJsonObject {
                        put("role", turn.role)
                        put("parts", JsonArray(turn.parts))
                    },
                )
            }
        }
        root["generationConfig"] = JsonObject(genConfig)
        if (webSearch) {
            root["tools"] = buildJsonArray {
                add(buildJsonObject { put("googleSearch", buildJsonObject {}) })
            }
        }
        return JsonObject(root)
    }

    private suspend fun executeRequest(
        url: String,
        accessToken: String,
        bodyJson: String,
        streaming: Boolean,
        onDelta: (String) -> Unit,
        onReasoning: (String) -> Unit,
    ): VertexChatResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val conn = (URI.create(url).toURL().openConnection() as HttpURLConnection)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 25_000
            conn.readTimeout = 240_000
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("Accept", if (streaming) "text/event-stream, application/json" else "application/json")
            conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw VertexChatException(formatApiError(code, errText), statusCode = code)
            }

            if (!streaming) {
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val obj = JsonCodec.parseObjectOrNull(raw)
                    ?: throw VertexChatException("응답 JSON을 해석하지 못했어요.")
                return@withContext extractSingleResponse(obj)
            }

            val textOut = StringBuilder()
            val thoughtOut = StringBuilder()
            var inTokens: Int? = null
            var outTokens: Int? = null
            var cachedTokens: Int? = null
            var thoughtTokens: Int? = null
            var finishReason: String? = null

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val dataBuf = StringBuilder()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data:")) {
                        if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                        dataBuf.append(line.removePrefix("data:").trimStart())
                    } else if (line.isBlank() && dataBuf.isNotEmpty()) {
                        val chunkStr = dataBuf.toString().trim()
                        dataBuf.clear()
                        if (chunkStr == "[DONE]") break
                        val chunk = JsonCodec.parseObjectOrNull(chunkStr) ?: continue
                        chunk.obj("error")?.let { err ->
                            throw VertexChatException(err.string("message").ifBlank { err.toString() })
                        }
                        val cand = chunk.objList("candidates").firstOrNull()
                        cand?.stringOrNull("finishReason")?.let { finishReason = it }
                        cand?.obj("content")?.objList("parts")?.forEach { part ->
                            val t = part.string("text")
                            if (t.isNotEmpty()) {
                                if (part.boolean("thought")) {
                                    thoughtOut.append(t)
                                    onReasoning(t)
                                } else {
                                    textOut.append(t)
                                    onDelta(t)
                                }
                            }
                        }
                        chunk.obj("usageMetadata")?.let { u ->
                            (u["promptTokenCount"] as? JsonPrimitive)?.intOrNull?.let { inTokens = it }
                            (u["candidatesTokenCount"] as? JsonPrimitive)?.intOrNull?.let { outTokens = it }
                            (u["cachedContentTokenCount"] as? JsonPrimitive)?.intOrNull?.let { cachedTokens = it }
                            (u["thoughtsTokenCount"] as? JsonPrimitive)?.intOrNull?.let { thoughtTokens = it }
                        }
                    }
                }
            }

            VertexChatResult(
                text = textOut.toString(),
                reasoning = thoughtOut.toString().ifBlank { null },
                inputTokens = inTokens,
                outputTokens = outTokens,
                cachedTokens = cachedTokens,
                thoughtTokens = thoughtTokens,
                finishReason = finishReason,
            )
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    private fun extractSingleResponse(obj: JsonObject): VertexChatResult {
        obj.obj("error")?.let { err ->
            throw VertexChatException(err.string("message").ifBlank { err.toString() })
        }
        val cand = obj.objList("candidates").firstOrNull()
        val text = StringBuilder()
        val thought = StringBuilder()
        cand?.obj("content")?.objList("parts")?.forEach { part ->
            val t = part.string("text")
            if (t.isNotEmpty()) {
                if (part.boolean("thought")) thought.append(t) else text.append(t)
            }
        }
        val usage = obj.obj("usageMetadata")
        return VertexChatResult(
            text = text.toString(),
            reasoning = thought.toString().ifBlank { null },
            inputTokens = (usage?.get("promptTokenCount") as? JsonPrimitive)?.intOrNull,
            outputTokens = (usage?.get("candidatesTokenCount") as? JsonPrimitive)?.intOrNull,
            cachedTokens = (usage?.get("cachedContentTokenCount") as? JsonPrimitive)?.intOrNull,
            thoughtTokens = (usage?.get("thoughtsTokenCount") as? JsonPrimitive)?.intOrNull,
            finishReason = cand?.stringOrNull("finishReason"),
        )
    }

    private fun formatApiError(code: Int, raw: String): String {
        val obj = JsonCodec.parseObjectOrNull(raw)
        val msg = obj?.obj("error")?.string("message")?.takeIf(String::isNotBlank)
            ?: raw.trim().take(240).ifBlank { "HTTP $code" }
        return "Vertex AI 오류 ($code): $msg"
    }
}
