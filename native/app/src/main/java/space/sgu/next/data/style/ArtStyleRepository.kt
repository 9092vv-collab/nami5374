package space.sgu.next.data.style

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.settings.SettingsRepository
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

/**
 * Manages the app-wide art style (`settings.json["imageStyle"]`) and saved art-style presets
 * (`files/settings/art-styles.json`, wrapped as `{"items":[...]}` for legacy compatibility).
 *
 * Read-only during refresh; every mutation writes atomically via [AtomicFileStore].
 */
class ArtStyleRepository(
    private val libraryFile: File,
    private val settingsRepository: SettingsRepository,
    scope: CoroutineScope,
) {
    private val mutex = Mutex()

    val currentStyle: StateFlow<ArtStyleConfig> = settingsRepository.raw
        .map { root -> parseImageStyle(root.obj("imageStyle")) }
        .stateIn(scope, SharingStarted.Eagerly, parseImageStyle(settingsRepository.raw.value.obj("imageStyle")))

    private val _library = MutableStateFlow(ArtStyleLibraryState(loading = true))
    val library: StateFlow<ArtStyleLibraryState> = _library.asStateFlow()

    suspend fun refresh() {
        val loaded = mutex.withLock {
            withContext(Dispatchers.IO) {
                val rawItems = readRawItems()
                ArtStyleLibraryState(
                    loading = false,
                    presets = rawItems.mapNotNull(::parseSavedPreset),
                )
            }
        }
        _library.value = loaded
    }

    suspend fun saveCurrentStyle(style: ArtStyleConfig) {
        settingsRepository.update { root ->
            val prev = (root["imageStyle"] as? JsonObject).orEmpty()
            val merged = prev.toMutableMap().apply {
                put("providerId", style.providerId?.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
                put("model", JsonPrimitive(style.model.ifBlank { ArtStyleConfig.DEFAULT_MODEL }))
                put("steps", JsonPrimitive(style.steps.coerceIn(1, 50)))
                put("guidance", numJson(style.guidance.coerceIn(0.0, 20.0)))
                put("rescale", numJson(style.rescale.coerceIn(0.0, 1.0)))
                put("sampler", JsonPrimitive(style.sampler.ifBlank { ArtStyleConfig.DEFAULT_SAMPLER }))
                put("prompt", JsonPrimitive(style.prompt))
                put("negative", JsonPrimitive(style.negative))
                put("quality", JsonPrimitive(style.quality))
            }
            root["imageStyle"] = JsonObject(merged)
        }
    }

    suspend fun savePresetAs(name: String, style: ArtStyleConfig) {
        val cleanName = name.trim().ifBlank { "그림체" }
        val dataObj = toLegacyPresetData(style)
        mutex.withLock {
            val list = readRawItems().toMutableList()
            val idx = list.indexOfFirst { it.string("name") == cleanName }
            if (idx >= 0) {
                list[idx] = JsonObject(list[idx] + ("data" to dataObj))
            } else {
                list.add(
                    buildJsonObject {
                        put("id", newId())
                        put("name", cleanName)
                        put("data", dataObj)
                    },
                )
            }
            writeRawItemsLocked(list)
        }
        refresh()
    }

    suspend fun applyPreset(presetId: String) {
        val preset = _library.value.presets.firstOrNull { it.id == presetId } ?: return
        val cur = currentStyle.value
        saveCurrentStyle(preset.style.copy(providerId = cur.providerId))
    }

    suspend fun toggleFavorite(presetId: String) {
        mutex.withLock {
            val list = readRawItems()
            val wasFav = list.firstOrNull { it.string("id") == presetId }?.boolean("favorite") == true
            val updated = list.map { item ->
                if (item.string("id") == presetId && !wasFav) {
                    JsonObject(item + ("favorite" to JsonPrimitive(true)))
                } else {
                    JsonObject(item - "favorite")
                }
            }
            writeRawItemsLocked(updated)
        }
        refresh()
    }

    suspend fun deletePreset(presetId: String) {
        mutex.withLock {
            val list = readRawItems().filter { it.string("id") != presetId }
            writeRawItemsLocked(list)
        }
        refresh()
    }

    private suspend fun readRawItems(): List<JsonObject> {
        val raw = AtomicFileStore.readTextOrNull(libraryFile) ?: return emptyList()
        val obj = JsonCodec.parseObjectOrNull(raw)
        if (obj != null) return obj.objList("items")
        val arr = JsonCodec.parseArrayOrNull(raw) ?: return emptyList()
        return arr.mapNotNull { it as? JsonObject }
    }

    private suspend fun writeRawItemsLocked(items: List<JsonObject>) {
        val wrapped = JsonObject(mapOf("items" to JsonArray(items)))
        AtomicFileStore.writeTextAtomic(libraryFile, JsonCodec.encode(wrapped))
    }

    private fun parseImageStyle(obj: JsonObject?): ArtStyleConfig {
        if (obj == null) return ArtStyleConfig()
        val rawModel = obj.string("model")
        val model = when (rawModel) {
            ArtStyleConfig.MODEL_V5_FULL, ArtStyleConfig.MODEL_V5_MEDIUM -> rawModel
            else -> rawModel.ifBlank { ArtStyleConfig.DEFAULT_MODEL }
        }
        return ArtStyleConfig(
            providerId = obj.stringOrNull("providerId")?.takeIf(String::isNotBlank),
            model = model,
            steps = obj.doubleVal("steps")?.toInt() ?: 28,
            guidance = obj.doubleVal("guidance") ?: 5.0,
            rescale = obj.doubleVal("rescale") ?: 0.0,
            sampler = obj.string("sampler").ifBlank { ArtStyleConfig.DEFAULT_SAMPLER },
            prompt = obj.string("prompt"),
            negative = if (obj.containsKey("negative")) obj.string("negative") else ArtStyleConfig.DEFAULT_NEGATIVE,
            quality = if (obj.containsKey("quality")) obj.string("quality") else ArtStyleConfig.DEFAULT_QUALITY,
        )
    }

    private fun parseSavedPreset(obj: JsonObject): SavedArtStyle? {
        val id = obj.string("id")
        if (id.isBlank()) return null
        val data = obj.obj("data") ?: return null
        val model = data.string("model name").ifBlank { ArtStyleConfig.DEFAULT_MODEL }
        val sampler = data.string("Sampler").takeIf { s -> ArtStyleConfig.samplers.any { it.first == s } }
            ?: ArtStyleConfig.DEFAULT_SAMPLER
        val style = ArtStyleConfig(
            model = model,
            steps = data.doubleVal("Steps")?.toInt() ?: 28,
            guidance = data.doubleVal("Prompt Guidance") ?: 5.0,
            rescale = data.doubleVal("Prompt Guidance Rescale") ?: 0.0,
            sampler = sampler,
            prompt = data.string("Art style prompt"),
            negative = if (data.containsKey("Art style negative")) data.string("Art style negative") else ArtStyleConfig.DEFAULT_NEGATIVE,
            quality = if (data.containsKey("Quality tags")) data.string("Quality tags") else ArtStyleConfig.DEFAULT_QUALITY,
        )
        return SavedArtStyle(
            id = id,
            name = obj.string("name").ifBlank { "그림체" },
            favorite = obj.boolean("favorite"),
            style = style,
        )
    }

    private fun toLegacyPresetData(style: ArtStyleConfig): JsonObject = buildJsonObject {
        put("model name", style.model)
        put("Steps", style.steps)
        put("Prompt Guidance", numJson(style.guidance))
        put("Prompt Guidance Rescale", numJson(style.rescale))
        put("Sampler", style.sampler)
        put("Art style prompt", style.prompt)
        put("Art style negative", style.negative)
        put("Quality tags", style.quality)
    }

    private fun JsonObject?.doubleVal(key: String): Double? =
        (this?.get(key) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }

    private fun numJson(v: Double): JsonElement =
        if (v == floor(v) && abs(v) < 1e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)

    private fun newId(): String =
        "sty_${System.currentTimeMillis().toString(36)}${Random.nextInt(1000, 9999).toString(36)}"
}
