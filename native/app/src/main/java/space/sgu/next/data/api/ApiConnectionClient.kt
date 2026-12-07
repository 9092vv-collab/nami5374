package space.sgu.next.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * Pure-Kotlin HTTP & authentication client for Vertex AI (RS256 service account) and NovelAI Image.
 */
class ApiConnectionClient(
    private val secretVault: SecretVault,
) {
    private val tokenMutex = Mutex()
    private val vertexTokenCache = mutableMapOf<String, Pair<String, Long>>()

    suspend fun testProviderConnection(provider: ProviderConfig): ConnectionCheckResult {
        val start = System.currentTimeMillis()
        return try {
            when {
                provider.isVertex -> {
                    val privateKey = secretVault.get(provider.keyId)
                        ?: error("Vertex AI 서비스 계정 JSON을 먼저 저장해 주세요.")
                    if (provider.vertexProjectId.isBlank() || provider.vertexClientEmail.isBlank()) {
                        error("서비스 계정 JSON에 project_id / client_email이 없어요.")
                    }
                    getVertexAccessToken(provider.vertexClientEmail, privateKey)
                    ConnectionCheckResult(
                        ok = true,
                        message = "연결됨 · ${provider.vertexProjectId} (${provider.vertexLocation})",
                        elapsedMs = System.currentTimeMillis() - start,
                    )
                }

                provider.isNovelAiImage -> {
                    val token = secretVault.get(provider.keyId)?.trim().orEmpty()
                    if (token.isEmpty()) error("NovelAI API 키(pst-…)를 먼저 저장해 주세요.")
                    val base = provider.baseUrl.ifBlank { ProviderPreset.NovelAiImage.baseUrl }.trimEnd('/')
                    val json = httpJson(
                        method = "GET",
                        url = "$base/user/subscription",
                        headers = mapOf("Authorization" to "Bearer $token"),
                        body = null,
                        timeoutMs = 20_000,
                    )
                    val tier = json.stringOrNull("tier") ?: "?"
                    val steps = json.obj("trainingStepsLeft")
                    val anlas = steps?.let {
                        val fixed = (it["fixedTrainingStepsLeft"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                        val purchased = (it["purchasedTrainingSteps"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                        (fixed + purchased).toLong()
                    }
                    val suffix = anlas?.let { " · Anlas $it" }.orEmpty()
                    ConnectionCheckResult(
                        ok = true,
                        message = "연결됨 · 구독 등급 $tier$suffix",
                        elapsedMs = System.currentTimeMillis() - start,
                    )
                }

                else -> ConnectionCheckResult(
                    ok = false,
                    message = "현재 버전에서는 Vertex AI와 NovelAI 연결 확인을 지원합니다.",
                    elapsedMs = System.currentTimeMillis() - start,
                )
            }
        } catch (t: Throwable) {
            ConnectionCheckResult(
                ok = false,
                message = t.message ?: t.javaClass.simpleName,
                elapsedMs = System.currentTimeMillis() - start,
            )
        }
    }

    suspend fun testModel(
        model: ModelConfig,
        provider: ProviderConfig,
        prompt: String = "Reply with the single word: OK",
    ): ConnectionCheckResult {
        val start = System.currentTimeMillis()
        return try {
            if (!provider.isVertex) {
                error("Vertex AI 모델만 텍스트 연결 테스트를 지원합니다.")
            }
            val privateKey = secretVault.get(provider.keyId)
                ?: error("Vertex AI 서비스 계정 JSON을 먼저 저장해 주세요.")
            val token = getVertexAccessToken(provider.vertexClientEmail, privateKey)
            val base = vertexBaseUrl(provider.vertexProjectId, provider.vertexLocation)
            val url = "$base/models/${URLEncoder.encode(model.modelId, "UTF-8")}:generateContent"

            val body = buildJsonObject {
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put(
                                    "parts",
                                    buildJsonArray {
                                        add(buildJsonObject { put("text", prompt.ifBlank { "Reply with the single word: OK" }) })
                                    },
                                )
                            },
                        )
                    },
                )
                put(
                    "generationConfig",
                    buildJsonObject {
                        put("maxOutputTokens", model.maxTokens.coerceIn(16, 256))
                    },
                )
            }

            val response = httpJson(
                method = "POST",
                url = url,
                headers = mapOf("Authorization" to "Bearer $token"),
                body = JsonCodec.encode(body),
                timeoutMs = 45_000,
            )
            val reply = response.objList("candidates")
                .firstOrNull()
                ?.obj("content")
                ?.objList("parts")
                ?.filter { !it.boolean("thought") }
                ?.joinToString("") { it.string("text") }
                ?.trim()
                ?.take(80)
                .orEmpty()

            ConnectionCheckResult(
                ok = true,
                message = "응답 \"${reply.ifBlank { "(빈 응답)" }}\"",
                elapsedMs = System.currentTimeMillis() - start,
            )
        } catch (t: Throwable) {
            ConnectionCheckResult(
                ok = false,
                message = t.message ?: t.javaClass.simpleName,
                elapsedMs = System.currentTimeMillis() - start,
            )
        }
    }

    suspend fun resolveVertexAuth(provider: ProviderConfig): Pair<String, String> {
        if (!provider.isVertex) error("Vertex AI 프로바이더만 텍스트 채팅을 지원합니다.")
        val privateKey = secretVault.get(provider.keyId)
            ?: error("'${provider.name}'의 서비스 계정 JSON이 저장되지 않았어요.")
        val token = getVertexAccessToken(provider.vertexClientEmail, privateKey)
        val base = vertexBaseUrl(provider.vertexProjectId, provider.vertexLocation)
        return base to token
    }

    suspend fun getVertexAccessToken(clientEmail: String, privateKey: String): String {
        if (clientEmail.isBlank() || privateKey.isBlank()) {
            error("Vertex AI: 서비스 계정 JSON에 client_email과 private_key가 필요합니다.")
        }
        val cacheKey = "$clientEmail|${privateKey.hashCode()}"
        tokenMutex.withLock {
            vertexTokenCache[cacheKey]?.let { (tok, exp) ->
                if (exp - 60_000L > System.currentTimeMillis()) return tok
            }
        }

        val jwt = createSignedJwt(clientEmail, privateKey)
        val form = "grant_type=${URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", "UTF-8")}" +
            "&assertion=${URLEncoder.encode(jwt, "UTF-8")}"

        val res = withContext(Dispatchers.IO) {
            val conn = (URL("https://oauth2.googleapis.com/token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty("Accept", "application/json")
            }
            try {
                conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                if (code !in 200..299) {
                    val err = JsonCodec.parseObjectOrNull(text)
                    val msg = "${err.string("error")} ${err.string("error_description")}".trim().ifEmpty { text.take(200) }
                    error("Vertex AI 토큰 발급 실패 ($code): $msg")
                }
                JsonCodec.parseObjectOrNull(text) ?: error("Vertex AI 토큰 응답이 비어 있어요.")
            } finally {
                conn.disconnect()
            }
        }

        val token = res.string("access_token")
        if (token.isBlank()) error("Vertex AI access_token을 받지 못했어요.")
        val expiresIn = (res["expires_in"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 3600L
        tokenMutex.withLock {
            vertexTokenCache[cacheKey] = token to (System.currentTimeMillis() + expiresIn * 1000L)
        }
        return token
    }

    private fun createSignedJwt(clientEmail: String, privateKeyPem: String): String {
        val now = System.currentTimeMillis() / 1000L
        val header = """{"alg":"RS256","typ":"JWT"}"""
        val claims = JsonCodec.encode(
            buildJsonObject {
                put("iss", clientEmail)
                put("scope", "https://www.googleapis.com/auth/cloud-platform")
                put("aud", "https://oauth2.googleapis.com/token")
                put("iat", now)
                put("exp", now + 3600L)
            },
        )
        val unsigned = "${b64Url(header.toByteArray(Charsets.UTF_8))}.${b64Url(claims.toByteArray(Charsets.UTF_8))}"
        return try {
            val cleanedPem = ApiRepository.normalizePrivateKey(privateKeyPem)
                .replace(Regex("-----[A-Z ]+-----"), "")
                .replace(Regex("\\s"), "")
            val keyBytes = Base64.getDecoder().decode(cleanedPem)
            val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
            val sig = Signature.getInstance("SHA256withRSA").apply {
                initSign(privateKey)
                update(unsigned.toByteArray(Charsets.UTF_8))
            }.sign()
            "$unsigned.${b64Url(sig)}"
        } catch (t: Throwable) {
            error("Vertex AI: Private Key 서명 실패 (${t.message}). 서비스 계정 JSON 전체가 올바른지 확인하세요.")
        }
    }

    private suspend fun httpJson(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int,
    ): JsonObject = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (body != null) setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()
            if (code !in 200..299) {
                error(explainError(code, text))
            }
            JsonCodec.parseObjectOrNull(text) ?: JsonObject(emptyMap())
        } finally {
            conn.disconnect()
        }
    }

    private fun explainError(code: Int, text: String): String {
        val parsed = JsonCodec.parseObjectOrNull(text)
        val err = parsed?.get("error")
        val msg = when (err) {
            is JsonObject -> err.string("message").ifBlank { err.toString() }
            is JsonPrimitive -> err.content
            else -> parsed.string("message").ifBlank { text.take(240) }
        }
        val hint = when (code) {
            401, 403 -> " (API 키나 권한을 확인하세요)"
            404 -> " (모델 ID나 리전을 확인하세요)"
            429 -> " (요청 한도를 초과했어요)"
            else -> ""
        }
        return "HTTP $code: ${msg.trim()}$hint"
    }

    private fun b64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    companion object {
        fun vertexBaseUrl(projectId: String, location: String): String {
            val loc = location.trim().ifEmpty { "global" }
            val host = if (loc == "global") "aiplatform.googleapis.com" else "$loc-aiplatform.googleapis.com"
            return "https://$host/v1/projects/${URLEncoder.encode(projectId.trim(), "UTF-8")}/locations/$loc/publishers/google"
        }
    }
}
