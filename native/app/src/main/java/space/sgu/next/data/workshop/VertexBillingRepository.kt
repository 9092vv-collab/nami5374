package space.sgu.next.data.workshop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.string
import space.sgu.next.data.settings.SettingsRepository
import java.util.Locale
import kotlin.math.roundToLong

data class VertexModelPrice(
    val inputPer1M: Double,
    val outputPer1M: Double,
    val cachedInputPer1M: Double = inputPer1M * 0.1,
    val longInputPer1M: Double? = null,
    val longOutputPer1M: Double? = null,
)

data class VertexModelUsage(
    val modelId: String,
    val modelLabel: String,
    val requests: Int = 0,
    val inputTokens: Long = 0L,
    val cachedTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val thoughtTokens: Long = 0L,
    val costUsd: Double = 0.0,
)

data class VertexBillingState(
    val creditBudgetUsd: Double = 300.0,
    val krwPerUsd: Double = 1450.0,
    val usedUsd: Double = 0.0,
    val totalInputTokens: Long = 0L,
    val totalCachedTokens: Long = 0L,
    val totalOutputTokens: Long = 0L,
    val totalThoughtTokens: Long = 0L,
    val requestCount: Int = 0,
    val byModel: Map<String, VertexModelUsage> = emptyMap(),
    val customPrices: Map<String, VertexModelPrice> = emptyMap(),
) {
    val remainingUsd: Double
        get() = (creditBudgetUsd - usedUsd).coerceAtLeast(0.0)

    val usedRatio: Float
        get() = if (creditBudgetUsd <= 0.0) 0f else (usedUsd / creditBudgetUsd).toFloat().coerceIn(0f, 1f)
}

object VertexPricing {
    private const val LONG_CONTEXT_THRESHOLD = 200_000

    fun defaultPriceFor(modelId: String): VertexModelPrice {
        val m = modelId.lowercase(Locale.ROOT)
        return when {
            "flash-lite" in m -> VertexModelPrice(inputPer1M = 0.10, outputPer1M = 0.40)
            "2.0-flash" in m -> VertexModelPrice(inputPer1M = 0.10, outputPer1M = 0.40)
            "2.5-flash" in m -> VertexModelPrice(inputPer1M = 0.30, outputPer1M = 2.50)
            "3-flash" in m || "3.0-flash" in m || "3.1-flash" in m -> VertexModelPrice(inputPer1M = 0.50, outputPer1M = 3.00)
            "2.5-pro" in m -> VertexModelPrice(
                inputPer1M = 1.25,
                outputPer1M = 10.00,
                cachedInputPer1M = 0.125,
                longInputPer1M = 2.50,
                longOutputPer1M = 15.00,
            )
            "3-pro" in m || "3.0-pro" in m || "3.1-pro" in m -> VertexModelPrice(
                inputPer1M = 2.00,
                outputPer1M = 12.00,
                cachedInputPer1M = 0.20,
                longInputPer1M = 4.00,
                longOutputPer1M = 18.00,
            )
            // Gemini 4 catalog models (Hydrogen/Neon/Argon/Carbon — user-editable in Settings)
            "hydrogen" in m -> VertexModelPrice(inputPer1M = 0.30, outputPer1M = 2.50)
            "neon" in m -> VertexModelPrice(inputPer1M = 1.25, outputPer1M = 10.00, longInputPer1M = 2.50, longOutputPer1M = 15.00)
            "argon" in m -> VertexModelPrice(inputPer1M = 2.00, outputPer1M = 12.00, longInputPer1M = 4.00, longOutputPer1M = 18.00)
            "carbon" in m -> VertexModelPrice(inputPer1M = 2.00, outputPer1M = 12.00, longInputPer1M = 4.00, longOutputPer1M = 18.00)
            "flash" in m -> VertexModelPrice(inputPer1M = 0.30, outputPer1M = 2.50)
            else -> VertexModelPrice(inputPer1M = 1.25, outputPer1M = 10.00, longInputPer1M = 2.50, longOutputPer1M = 15.00)
        }
    }

    fun resolvePrice(modelId: String, customPrices: Map<String, VertexModelPrice>): VertexModelPrice =
        customPrices[modelId] ?: defaultPriceFor(modelId)

    fun computeCostUsd(
        modelId: String,
        inputTokens: Int,
        cachedTokens: Int = 0,
        outputTokens: Int,
        thoughtTokens: Int = 0,
        customPrices: Map<String, VertexModelPrice> = emptyMap(),
    ): Double {
        val price = resolvePrice(modelId, customPrices)
        val isLong = inputTokens > LONG_CONTEXT_THRESHOLD
        val inRate = if (isLong && price.longInputPer1M != null) price.longInputPer1M else price.inputPer1M
        val outRate = if (isLong && price.longOutputPer1M != null) price.longOutputPer1M else price.outputPer1M
        val cachedRate = if (isLong && price.longInputPer1M != null) price.longInputPer1M * 0.1 else price.cachedInputPer1M

        val clampedCached = cachedTokens.coerceIn(0, inputTokens.coerceAtLeast(0))
        val billableInput = (inputTokens - clampedCached).coerceAtLeast(0)
        val billableOutput = (outputTokens + thoughtTokens).coerceAtLeast(0)

        return (billableInput / 1_000_000.0) * inRate +
            (clampedCached / 1_000_000.0) * cachedRate +
            (billableOutput / 1_000_000.0) * outRate
    }

    fun formatUsd(usd: Double): String {
        val v = usd.coerceAtLeast(0.0)
        return when {
            v == 0.0 -> "$0.00"
            v < 0.01 -> String.format(Locale.US, "$%.4f", v)
            v < 1.0 -> String.format(Locale.US, "$%.3f", v)
            else -> String.format(Locale.US, "$%.2f", v)
        }
    }

    fun formatKrw(usd: Double, krwPerUsd: Double): String {
        val won = (usd.coerceAtLeast(0.0) * krwPerUsd.coerceAtLeast(1.0)).roundToLong()
        return String.format(Locale.US, "₩%,d", won)
    }

    fun formatTokens(n: Long): String = String.format(Locale.US, "%,d", n)
}

/**
 * Tracks Vertex AI token usage, estimated USD/KRW cost, and remaining credit balance.
 * Persisted inside `settings.json["vertexBilling"]` so Google Drive backup includes it automatically.
 */
class VertexBillingRepository(
    private val settingsRepository: SettingsRepository,
    scope: CoroutineScope,
) {
    val state: StateFlow<VertexBillingState> = settingsRepository.raw
        .map { root -> parse(root.obj("vertexBilling")) }
        .stateIn(scope, SharingStarted.Eagerly, parse(settingsRepository.raw.value.obj("vertexBilling")))

    suspend fun recordUsage(
        modelId: String,
        modelLabel: String,
        inputTokens: Int?,
        cachedTokens: Int?,
        outputTokens: Int?,
        thoughtTokens: Int?,
    ): Double? {
        val inTok = inputTokens ?: 0
        val cachedTok = cachedTokens ?: 0
        val outTok = outputTokens ?: 0
        val thoughtTok = thoughtTokens ?: 0
        if (inTok <= 0 && outTok <= 0 && thoughtTok <= 0) return null

        val cur = state.value
        val cost = VertexPricing.computeCostUsd(
            modelId = modelId,
            inputTokens = inTok,
            cachedTokens = cachedTok,
            outputTokens = outTok,
            thoughtTokens = thoughtTok,
            customPrices = cur.customPrices,
        )

        settingsRepository.update { root ->
            val prev = parse(root["vertexBilling"] as? JsonObject)
            val prevModel = prev.byModel[modelId]
            val nextModel = VertexModelUsage(
                modelId = modelId,
                modelLabel = modelLabel.ifBlank { prevModel?.modelLabel ?: modelId },
                requests = (prevModel?.requests ?: 0) + 1,
                inputTokens = (prevModel?.inputTokens ?: 0L) + inTok.toLong(),
                cachedTokens = (prevModel?.cachedTokens ?: 0L) + cachedTok.toLong(),
                outputTokens = (prevModel?.outputTokens ?: 0L) + outTok.toLong(),
                thoughtTokens = (prevModel?.thoughtTokens ?: 0L) + thoughtTok.toLong(),
                costUsd = (prevModel?.costUsd ?: 0.0) + cost,
            )
            val next = prev.copy(
                usedUsd = prev.usedUsd + cost,
                totalInputTokens = prev.totalInputTokens + inTok.toLong(),
                totalCachedTokens = prev.totalCachedTokens + cachedTok.toLong(),
                totalOutputTokens = prev.totalOutputTokens + outTok.toLong(),
                totalThoughtTokens = prev.totalThoughtTokens + thoughtTok.toLong(),
                requestCount = prev.requestCount + 1,
                byModel = prev.byModel + (modelId to nextModel),
            )
            root["vertexBilling"] = serialize(next)
        }
        return cost
    }

    suspend fun setCreditBudget(budgetUsd: Double, krwPerUsd: Double? = null) {
        settingsRepository.update { root ->
            val prev = parse(root["vertexBilling"] as? JsonObject)
            val next = prev.copy(
                creditBudgetUsd = budgetUsd.coerceAtLeast(0.0),
                krwPerUsd = krwPerUsd?.coerceAtLeast(1.0) ?: prev.krwPerUsd,
            )
            root["vertexBilling"] = serialize(next)
        }
    }

    suspend fun setUsedUsdOverride(usedUsd: Double) {
        settingsRepository.update { root ->
            val prev = parse(root["vertexBilling"] as? JsonObject)
            root["vertexBilling"] = serialize(prev.copy(usedUsd = usedUsd.coerceAtLeast(0.0)))
        }
    }

    suspend fun setCustomPrice(modelId: String, inputPer1M: Double, outputPer1M: Double) {
        settingsRepository.update { root ->
            val prev = parse(root["vertexBilling"] as? JsonObject)
            val p = VertexModelPrice(
                inputPer1M = inputPer1M.coerceAtLeast(0.0),
                outputPer1M = outputPer1M.coerceAtLeast(0.0),
            )
            root["vertexBilling"] = serialize(prev.copy(customPrices = prev.customPrices + (modelId to p)))
        }
    }

    suspend fun clearCustomPrice(modelId: String) {
        settingsRepository.update { root ->
            val prev = parse(root["vertexBilling"] as? JsonObject)
            root["vertexBilling"] = serialize(prev.copy(customPrices = prev.customPrices - modelId))
        }
    }

    suspend fun resetUsage() {
        settingsRepository.update { root ->
            val prev = parse(root["vertexBilling"] as? JsonObject)
            val next = prev.copy(
                usedUsd = 0.0,
                totalInputTokens = 0L,
                totalCachedTokens = 0L,
                totalOutputTokens = 0L,
                totalThoughtTokens = 0L,
                requestCount = 0,
                byModel = emptyMap(),
            )
            root["vertexBilling"] = serialize(next)
        }
    }

    private fun parse(obj: JsonObject?): VertexBillingState {
        if (obj == null) return VertexBillingState()
        val byModel = buildMap {
            obj.obj("byModel")?.forEach { (id, el) ->
                val mo = el as? JsonObject ?: return@forEach
                put(
                    id,
                    VertexModelUsage(
                        modelId = id,
                        modelLabel = mo.string("modelLabel").ifBlank { id },
                        requests = (mo["requests"] as? JsonPrimitive)?.intOrNull ?: 0,
                        inputTokens = (mo["inputTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
                        cachedTokens = (mo["cachedTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
                        outputTokens = (mo["outputTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
                        thoughtTokens = (mo["thoughtTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
                        costUsd = (mo["costUsd"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    ),
                )
            }
        }
        val customPrices = buildMap {
            obj.obj("customPrices")?.forEach { (id, el) ->
                val po = el as? JsonObject ?: return@forEach
                val inP = (po["inputPer1M"] as? JsonPrimitive)?.doubleOrNull ?: return@forEach
                val outP = (po["outputPer1M"] as? JsonPrimitive)?.doubleOrNull ?: return@forEach
                put(id, VertexModelPrice(inputPer1M = inP, outputPer1M = outP))
            }
        }
        return VertexBillingState(
            creditBudgetUsd = (obj["creditBudgetUsd"] as? JsonPrimitive)?.doubleOrNull ?: 300.0,
            krwPerUsd = (obj["krwPerUsd"] as? JsonPrimitive)?.doubleOrNull ?: 1450.0,
            usedUsd = (obj["usedUsd"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            totalInputTokens = (obj["totalInputTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
            totalCachedTokens = (obj["totalCachedTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
            totalOutputTokens = (obj["totalOutputTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
            totalThoughtTokens = (obj["totalThoughtTokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
            requestCount = (obj["requestCount"] as? JsonPrimitive)?.intOrNull ?: 0,
            byModel = byModel,
            customPrices = customPrices,
        )
    }

    private fun serialize(s: VertexBillingState): JsonObject = buildJsonObject {
        put("creditBudgetUsd", s.creditBudgetUsd)
        put("krwPerUsd", s.krwPerUsd)
        put("usedUsd", s.usedUsd)
        put("totalInputTokens", s.totalInputTokens)
        put("totalCachedTokens", s.totalCachedTokens)
        put("totalOutputTokens", s.totalOutputTokens)
        put("totalThoughtTokens", s.totalThoughtTokens)
        put("requestCount", s.requestCount)
        if (s.byModel.isNotEmpty()) {
            put(
                "byModel",
                buildJsonObject {
                    s.byModel.forEach { (id, u) ->
                        put(
                            id,
                            buildJsonObject {
                                put("modelLabel", u.modelLabel)
                                put("requests", u.requests)
                                put("inputTokens", u.inputTokens)
                                put("cachedTokens", u.cachedTokens)
                                put("outputTokens", u.outputTokens)
                                put("thoughtTokens", u.thoughtTokens)
                                put("costUsd", u.costUsd)
                            },
                        )
                    }
                },
            )
        }
        if (s.customPrices.isNotEmpty()) {
            put(
                "customPrices",
                buildJsonObject {
                    s.customPrices.forEach { (id, p) ->
                        put(
                            id,
                            buildJsonObject {
                                put("inputPer1M", p.inputPer1M)
                                put("outputPer1M", p.outputPer1M)
                            },
                        )
                    }
                },
            )
        }
    }
}
