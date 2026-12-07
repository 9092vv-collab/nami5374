package space.sgu.next.data.image

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.style.ArtStyleConfig
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.ZipInputStream
import kotlin.random.Random

data class NaiCharPrompt(
    val prompt: String,
    val negative: String = "",
    /** Normalized center `(x, y)` in `[0.0, 1.0]`, or null for AI's choice. */
    val center: Pair<Double, Double>? = null,
)

data class NaiGenerateJob(
    val basePrompt: String,
    val baseNegative: String,
    val width: Int = 832,
    val height: Int = 1216,
    val chars: List<NaiCharPrompt> = emptyList(),
)

/**
 * NovelAI Image Generation client (V5 Full & V5 Full Medium / V5M).
 */
class NovelAiImageClient(
    private val apiRepository: ApiRepository,
    private val secretVault: SecretVault,
) {
    suspend fun generate(
        style: ArtStyleConfig,
        job: NaiGenerateJob,
        seed: Long = Random.nextLong(1L, 4_294_967_295L),
    ): ByteArray = withContext(Dispatchers.IO) {
        val api = apiRepository.state.value
        val provider = style.providerId?.let { api.provider(it) }?.takeIf { it.isNovelAiImage }
            ?: api.providers.firstOrNull { it.isNovelAiImage }
            ?: error("NovelAI(image) 프로바이더가 없어요. 설정 › 프로바이더에서 NovelAI를 추가해 주세요.")
        val token = secretVault.get(provider.keyId)?.trim()
            ?.takeIf(String::isNotEmpty)
            ?: error("NovelAI Persistent API Token이 저장되지 않았어요. 설정 › 프로바이더에서 키를 입력해 주세요.")

        if (job.basePrompt.isBlank() && job.chars.all { it.prompt.isBlank() }) {
            error("프롬프트가 비어 있어요. 그림체 프롬프트나 캐릭터 태그 블록을 입력해 주세요.")
        }

        val bodyJson = JsonCodec.encode(buildRequestBody(style, job, seed))
        val baseUrl = provider.baseUrl.trimEnd('/').ifBlank { "https://image.novelai.net" }
        val url = "$baseUrl/ai/generate-image"

        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val conn = (URI.create(url).toURL().openConnection() as HttpURLConnection)
            val curJob = currentCoroutineContext()[Job]
            val cancelHandle = curJob?.invokeOnCompletion { cause ->
                if (cause != null) runCatching { conn.disconnect() }
            }
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 20_000
                conn.readTimeout = 120_000
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/zip, application/x-zip-compressed, image/png, */*")
                conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if ((code == 429 || code >= 500) && attempt < 2) {
                        attempt++
                        delay(1500L * attempt)
                        continue
                    }
                    error(
                        when (code) {
                            401 -> "NovelAI 인증 실패(401): Persistent API Token을 확인해 주세요."
                            402 -> "Anlas가 부족하거나 현재 구독 등급에서 허용되지 않는 크기/스텝입니다(402)."
                            429 -> "NovelAI 동시 요청 제한(429): 잠시 후 다시 시도해 주세요."
                            else -> "NovelAI 오류 ($code): ${err.take(200)}"
                        },
                    )
                }
                val bytes = conn.inputStream.use { it.readBytes() }
                return@withContext extractPngBytes(bytes)
            } catch (e: java.io.IOException) {
                currentCoroutineContext().ensureActive()
                if (attempt >= 2) throw e
                attempt++
                delay(1500L * attempt)
            } finally {
                cancelHandle?.dispose()
                runCatching { conn.disconnect() }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        ByteArray(0)
    }

    internal fun buildRequestBody(style: ArtStyleConfig, job: NaiGenerateJob, seed: Long): JsonObject {
        val medium = style.isV5Medium
        val steps = if (medium) 14 else style.steps.coerceIn(1, 50)
        val sampler = if (medium) "k_euler_ancestral" else style.sampler.ifBlank { "k_euler_ancestral" }
        val baseNeg = if (medium) "" else job.baseNegative
        val chars = job.chars.map { if (medium) it.copy(negative = "") else it }
        val useCoords = chars.any { it.center != null }

        fun centerObj(c: NaiCharPrompt) = buildJsonObject {
            put("x", c.center?.first ?: 0.5)
            put("y", c.center?.second ?: 0.5)
        }

        return buildJsonObject {
            put("input", job.basePrompt)
            put("model", style.model.ifBlank { ArtStyleConfig.MODEL_V5_FULL })
            put("action", "generate")
            put(
                "parameters",
                buildJsonObject {
                    put("params_version", 3)
                    put("width", clamp64(job.width))
                    put("height", clamp64(job.height))
                    put("scale", style.guidance)
                    if (!medium) put("cfg_rescale", style.rescale)
                    put("sampler", sampler)
                    put("steps", steps)
                    put("seed", seed)
                    put("extra_noise_seed", seed)
                    put("n_samples", 1)
                    put("ucPreset", if (medium) 0 else 3)
                    put("qualityToggle", false)
                    put("autoSmea", false)
                    put("deliberate_euler_ancestral_bug", false)
                    put("prefer_brownian", true)
                    put("normalize_reference_strength_multiple", true)
                    put("inpaintImg2ImgStrength", 1)
                    put("skip_cfg_above_sigma", JsonNull)
                    put("image_format", "png")
                    put("dynamic_thresholding", false)
                    put("controlnet_strength", 1)
                    put("legacy", false)
                    put("legacy_uc", false)
                    put("add_original_image", false)
                    put("noise_schedule", "karras")
                    put("legacy_v3_extend", false)
                    put("uncond_scale", 1)
                    put("prompt", job.basePrompt)
                    put("negative_prompt", baseNeg)
                    put("reference_image_multiple", JsonArray(emptyList()))
                    put("reference_information_extracted_multiple", JsonArray(emptyList()))
                    put("reference_strength_multiple", JsonArray(emptyList()))
                    put(
                        "characterPrompts",
                        buildJsonArray {
                            chars.forEach { c ->
                                add(
                                    buildJsonObject {
                                        put("prompt", c.prompt)
                                        put("uc", c.negative)
                                        put("center", centerObj(c))
                                        put("enabled", true)
                                    },
                                )
                            }
                        },
                    )
                    put(
                        "v4_prompt",
                        buildJsonObject {
                            put("use_coords", useCoords)
                            put("use_order", true)
                            put(
                                "caption",
                                buildJsonObject {
                                    put("base_caption", job.basePrompt)
                                    put(
                                        "char_captions",
                                        buildJsonArray {
                                            chars.forEach { c ->
                                                add(
                                                    buildJsonObject {
                                                        put("char_caption", c.prompt)
                                                        put("centers", buildJsonArray { add(centerObj(c)) })
                                                    },
                                                )
                                            }
                                        },
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "v4_negative_prompt",
                        buildJsonObject {
                            put("legacy_uc", false)
                            put(
                                "caption",
                                buildJsonObject {
                                    put("base_caption", baseNeg)
                                    put(
                                        "char_captions",
                                        buildJsonArray {
                                            chars.forEach { c ->
                                                add(
                                                    buildJsonObject {
                                                        put("char_caption", c.negative)
                                                        put("centers", buildJsonArray { add(centerObj(c)) })
                                                    },
                                                )
                                            }
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
    }

    private fun extractPngBytes(bytes: ByteArray): ByteArray {
        if (bytes.size > 1 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) return bytes
        if (bytes.size < 2 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            error("NovelAI 응답이 PNG 또는 ZIP 형식이 아닙니다.")
        }
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (Regex("\\.(png|webp|jpe?g)$", RegexOption.IGNORE_CASE).containsMatchIn(entry.name)) {
                    return zis.readBytes()
                }
            }
        }
        error("NovelAI 응답 ZIP 안에 이미지 파일이 없습니다.")
    }

    companion object {
        fun clamp64(v: Int): Int = ((v + 32) / 64 * 64).coerceIn(64, 2048)

        fun joinTags(vararg parts: String): String = parts
            .map { it.trim().trim(',') }
            .filter { it.isNotEmpty() }
            .joinToString(", ")

        fun slotCenter(pos: ImageSlotPos): Pair<Double, Double>? {
            if (pos.mode != "custom") return null
            val x = (pos.col.coerceIn(0, 4) + 0.5) / 5.0
            val y = (pos.row.coerceIn(0, 4) + 0.5) / 5.0
            return x to y
        }
    }
}
